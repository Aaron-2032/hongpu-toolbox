package com.hongpu.autosilent.features.marquee

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.text.TextPaint
import com.hongpu.autosilent.R

/** 跑馬燈的樣式設定（存在手機上）。 */
data class MarqueeStyle(
    val text: String,
    val textColor: Int,
    val bgColor: Int,
    val bgAlpha: Int,      // 0..100
    val radius: Int,       // 0,8,16,28,99
    val sizeSp: Int,       // 12..40
    val bold: Boolean,
    val speed: String,     // slow/normal/fast
)

object Marquee {
    const val DEFAULT_TEXT = "✨ 今天也要加油！點一下可以修改這段文字"
    val RADII = listOf(0, 8, 16, 28, 99)
    val SPEEDS = listOf("slow" to "慢", "normal" to "中", "fast" to "快")
    val TEXT_COLORS = listOf(Color.WHITE, Color.rgb(255, 213, 79), Color.rgb(129, 212, 250),
        Color.rgb(165, 214, 167), Color.rgb(239, 154, 154), Color.BLACK)
    val BG_COLORS = listOf(Color.BLACK, Color.rgb(26, 28, 44), Color.rgb(146, 20, 12),
        Color.rgb(25, 118, 210), Color.rgb(46, 125, 50), Color.WHITE)

    private fun sp(c: Context) = c.getSharedPreferences("marquee", Context.MODE_PRIVATE)

    fun load(c: Context): MarqueeStyle {
        val p = sp(c)
        return MarqueeStyle(
            text = p.getString("text", DEFAULT_TEXT) ?: DEFAULT_TEXT,
            textColor = p.getInt("textColor", Color.WHITE),
            bgColor = p.getInt("bgColor", Color.rgb(26, 28, 44)),
            bgAlpha = p.getInt("bgAlpha", 80),
            radius = p.getInt("radius", 16),
            sizeSp = p.getInt("sizeSp", 18),
            bold = p.getBoolean("bold", true),
            speed = p.getString("speed", "normal") ?: "normal",
        )
    }

    fun save(c: Context, s: MarqueeStyle) {
        sp(c).edit().putString("text", s.text).putInt("textColor", s.textColor).putInt("bgColor", s.bgColor)
            .putInt("bgAlpha", s.bgAlpha).putInt("radius", s.radius).putInt("sizeSp", s.sizeSp)
            .putBoolean("bold", s.bold).putString("speed", s.speed).apply()
    }

    fun cleanText(raw: String) = raw.replace(Regex("\\s+"), " ").trim().take(300).ifEmpty { " " }

    fun widgetIds(c: Context): IntArray =
        AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, MarqueeWidgetProvider::class.java))

    fun summary(c: Context): String {
        val n = widgetIds(c).size
        return if (n > 0) "✅ 桌面上有 $n 個跑馬燈" else "尚未放到桌面"
    }

    fun layoutFor(speed: String) = when (speed) {
        "slow" -> R.layout.widget_marquee_slow
        "fast" -> R.layout.widget_marquee_fast
        else -> R.layout.widget_marquee_normal
    }

    fun bgDrawable(radius: Int) = when (radius) {
        0 -> R.drawable.mq_bg_r0
        8 -> R.drawable.mq_bg_r8
        28 -> R.drawable.mq_bg_r28
        99 -> R.drawable.mq_bg_r99
        else -> R.drawable.mq_bg_r16
    }

    fun paint(c: Context, s: MarqueeStyle, scale: Float = 1f) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = s.sizeSp * c.resources.displayMetrics.scaledDensity * scale
        typeface = if (s.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        color = Color.BLACK // ALPHA_8：只用透明度，顏色由小工具上色
    }

    /** 把文字畫成一條長圖，再切成跟小工具一樣寬的幾段。 */
    fun renderSlices(c: Context, s: MarqueeStyle, widthPx: Int, heightPx: Int): List<Bitmap> {
        val p1 = paint(c, s)
        val lineH = (p1.fontMetrics.let { it.descent - it.ascent } * 1.25f).toInt().coerceIn(8, heightPx.coerceAtLeast(8))
        val gap = widthPx * 0.35f
        var text = cleanText(s.text)
        val maxW = MarqueeMath.maxTextWidth(widthPx, gap)
        if (p1.measureText(text) > maxW) text = TextUtils.ellipsize(text, p1, maxW, TextUtils.TruncateAt.END).toString()
        val tw = p1.measureText(text)
        val plan = MarqueeMath.plan(tw, gap, widthPx, lineH)
        val sc = plan.scale
        val w = (widthPx * sc).toInt().coerceAtLeast(1)
        val h = (lineH * sc).toInt().coerceAtLeast(1)
        val p = paint(c, s, sc)
        val baseline = h / 2f - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2f
        val startX = w * 0.04f
        return List(plan.slices) { i ->
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
            val cv = Canvas(bmp)
            if (plan.repeat) cv.drawText(text, startX, baseline, p)
            else cv.drawText(text, startX - i * w, baseline, p)
            bmp
        }
    }
}
