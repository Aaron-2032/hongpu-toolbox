package com.hongpu.autosilent.features.marquee

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/**
 * 把一個跑馬燈畫成圖片（小工具的 RemoteViews 不能跑 TextView 跑馬燈，只能推圖片）。
 * 全彩繪製：表情符號是彩色的。
 *
 * 跟原 App 比的優化：
 *  - 字型、量測、背景、整條文字只在設定或尺寸改變時準備一次（原本每一格都重新量、重新畫整串文字）
 *  - 文字先畫成一條「長圖」，每一格只是把長圖貼到對的位置（便宜很多）
 *  - 邊緣淡出用固定的圖層，不必每格配置新記憶體；兩張畫面輪流使用
 *  - 小工具很大時自動降低解析度，避免傳輸過大
 */
class MarqueeRenderer(private val c: Context, val cfg: MqConfig, val wPx: Int, val hPx: Int) {
    val scale = MqMath.frameScale(wPx, hPx)
    val w = (wPx * scale).toInt().coerceAtLeast(1)
    val h = (hPx * scale).toInt().coerceAtLeast(1)
    private val pad = dp(cfg.paddingDp.toFloat())
    val paint: TextPaint = paintFor(c, cfg, scale)
    private val line = MqText.singleLine(cfg.text, cfg.separator)
    private val textWidth = if (cfg.scroll && line.isNotEmpty()) paint.measureText(line) else 0f
    val cycle = MqMath.cycle(cfg.scroll, textWidth, w - 2 * pad, dp(cfg.gapDp.toFloat()))
    val scrolls get() = cycle > 0f
    val speedPx = dp(cfg.speedDp.toFloat())
    private val fade = if (cfg.edgeFade) min(dp(20f), w * 0.12f) else 0f
    private val baseline = h / 2f - (paint.fontMetrics.ascent + paint.fontMetrics.descent) / 2f

    private val bg: Bitmap by lazy { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { drawBg(Canvas(it)) } }
    private val frames = arrayOfNulls<Bitmap>(2)
    private var frameIdx = 0
    private var layer: Bitmap? = null
    private val fadePaint by lazy {
        Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    }
    private val leftFade by lazy { LinearGradient(0f, 0f, fade, 0f, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP) }
    private val rightFade by lazy { LinearGradient(w - fade, 0f, w.toFloat(), 0f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP) }

    // 整條文字的長圖（太長時不做，改成每格直接畫）
    private val shadowPad = if (cfg.shadow) dp(4f) else 0f
    private val strip: Bitmap? by lazy {
        if (!scrolls) return@lazy null
        val sw = ceil(textWidth + 2 * shadowPad).toInt()
        if (sw <= 0 || sw > 16_384 || sw.toLong() * h > 3_000_000L) return@lazy null
        try {
            Bitmap.createBitmap(sw, h, Bitmap.Config.ARGB_8888).also { Canvas(it).drawText(line, shadowPad, baseline, paint) }
        } catch (_: OutOfMemoryError) { null }
    }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.resources.displayMetrics) * scale

    private fun drawBg(cv: Canvas) {
        if (cfg.bgAlpha <= 0) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (cfg.bgColor and 0x00FFFFFF) or (cfg.bgAlpha shl 24) }
        val r = dp(cfg.cornerDp.toFloat()).coerceAtMost(min(w, h) / 2f)
        cv.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, p)
    }

    /** 小工具用：畫出這個位移的畫面（回傳的圖下一次呼叫後仍有效一格）。 */
    fun frame(offset: Float): Bitmap {
        val bmp = frames[frameIdx] ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { frames[frameIdx] = it }
        frameIdx = 1 - frameIdx
        bmp.eraseColor(Color.TRANSPARENT)
        val cv = Canvas(bmp)
        cv.drawBitmap(bg, 0f, 0f, null)
        if (!scrolls) { drawStill(cv); return bmp }
        if (fade > 0f) {
            val l = layer ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { layer = it }
            l.eraseColor(Color.TRANSPARENT)
            val lc = Canvas(l)
            drawMoving(lc, offset)
            applyFade(lc)
            cv.drawBitmap(l, 0f, 0f, null)
        } else drawMoving(cv, offset)
        return bmp
    }

    /** App 內預覽用：直接畫在 View 的畫布上。 */
    fun drawTo(cv: Canvas, offset: Float) {
        cv.drawBitmap(bg, 0f, 0f, null)
        if (!scrolls) { drawStill(cv); return }
        if (fade > 0f) {
            val save = cv.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
            drawMoving(cv, offset); applyFade(cv)
            cv.restoreToCount(save)
        } else drawMoving(cv, offset)
    }

    private fun applyFade(cv: Canvas) {
        fadePaint.shader = leftFade; cv.drawRect(0f, 0f, fade, h.toFloat(), fadePaint)
        fadePaint.shader = rightFade; cv.drawRect(w - fade, 0f, w.toFloat(), h.toFloat(), fadePaint)
    }

    private fun drawMoving(cv: Canvas, offset: Float) {
        val s = strip
        for (x in MqMath.drawPositions(pad, offset, cycle, w.toFloat())) {
            if (x + textWidth + shadowPad < 0f) continue
            if (s != null) cv.drawBitmap(s, x - shadowPad, 0f, null) else cv.drawText(line, x, baseline, paint)
        }
    }

    /** 不捲動：單行（塞得下）依對齊擺好；靜態模式保留換行，依高度決定行數，塞不下用「…」。 */
    private fun drawStill(cv: Canvas) {
        if (cfg.scroll) {
            if (line.isEmpty()) return
            val tw = paint.measureText(line)
            cv.drawText(line, MqMath.alignX(cfg.align, pad, w.toFloat(), tw), baseline, paint)
            return
        }
        val text = cfg.text
        if (text.isEmpty()) return
        val inner = (w - 2 * pad).toInt().coerceAtLeast(1)
        val fm = paint.fontMetrics
        val lineH = ((fm.descent - fm.ascent) * cfg.lineSpacing).coerceAtLeast(1f)
        val maxLines = floor((h - 2 * pad).coerceAtLeast(1f) / lineH).toInt().coerceAtLeast(1)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, inner)
            .setAlignment(when (cfg.align) { 0 -> Layout.Alignment.ALIGN_NORMAL; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_CENTER })
            .setLineSpacing(0f, cfg.lineSpacing).setIncludePad(false)
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).build()
        cv.save()
        cv.translate(pad, (h - layout.height) / 2f)
        layout.draw(cv)
        cv.restore()
    }

    fun recycle() {
        frames.forEach { it?.recycle() }; layer?.recycle()
        frames[0] = null; frames[1] = null; layer = null
    }

    companion object {
        fun paintFor(c: Context, cfg: MqConfig, scale: Float = 1f) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cfg.textColor
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, cfg.textSizeSp.toFloat(), c.resources.displayMetrics) * scale
            val family = when (cfg.font) { 1 -> "serif"; 2 -> "monospace"; else -> "sans-serif" }
            typeface = Typeface.create(family, if (cfg.bold) Typeface.BOLD else Typeface.NORMAL)
            val d = c.resources.displayMetrics.density * scale
            if (cfg.shadow) setShadowLayer(2.5f * d, 0f, 1f * d, 0xB3000000.toInt())
        }
    }
}
