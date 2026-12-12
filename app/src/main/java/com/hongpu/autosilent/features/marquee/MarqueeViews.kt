package com.hongpu.autosilent.features.marquee

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

/** 設定頁的即時預覽：用跟桌面完全相同的繪圖程式，放在模擬桌布上。 */
class MarqueePreview(c: Context) : View(c) {
    var cfg: MqConfig = MqConfig()
        set(v) { field = v; renderer = null; invalidate() }
    var widgetW = 0; var widgetH = 0
    private var renderer: MarqueeRenderer? = null
    private var offset = 0f
    private var last = 0L
    private val wall = Paint()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val inner = w - paddingLeft - paddingRight
        setMeasuredDimension(w, MqMath.previewHeight(inner, widgetW, widgetH) + paddingTop + paddingBottom)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        renderer = null
        wall.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xFF5B7DB1.toInt(), 0xFF8E6BBF.toInt(), 0xFFE0A26B.toInt()), null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(cv: Canvas) {
        val iw = width - paddingLeft - paddingRight; val ih = height - paddingTop - paddingBottom
        if (iw <= 0 || ih <= 0) return
        cv.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), Ui.dpf(context, 12f), Ui.dpf(context, 12f), wall)
        val r = renderer ?: MarqueeRenderer(context, cfg, iw, ih).also { renderer = it; offset = 0f }
        val now = SystemClock.uptimeMillis()
        if (last != 0L) offset = MqMath.advance(offset, r.speedPx, (now - last) / 1000f, r.cycle)
        last = now
        cv.save(); cv.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        if (r.scale != 1f) cv.scale(1f / r.scale, 1f / r.scale)
        r.drawTo(cv, offset)
        cv.restore()
        if (r.scrolls && isShown) postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); last = 0L; invalidate() }
}

/** Apple 風格的設定元件（跑馬燈頁共用）。 */
object MqUi {
    fun labeled(c: Context, label: String, v: View) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Ui.dp(c, 16), Ui.dp(c, 10), Ui.dp(c, 16), Ui.dp(c, 12))
        addView(Ui.text(c, label, 15f, Ui.label2(c)).apply { setPadding(0, 0, 0, Ui.dp(c, 8)) })
        addView(v)
    }

    /** 標題＋右側數值＋滑桿。 */
    fun slider(c: Context, label: String, min: Int, max: Int, value: Int, fmt: (Int) -> String, onChange: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 10), Ui.dp(c, 16), Ui.dp(c, 6))
        }
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(Ui.text(c, label, 17f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val v = Ui.value(c, fmt(value)); head.addView(v)
        box.addView(head)
        box.addView(SeekBar(c).apply {
            this.max = max - min; progress = value.coerceIn(min, max) - min
            progressTintList = ColorStateList.valueOf(Ui.blue(c)); thumbTintList = ColorStateList.valueOf(Ui.blue(c))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    v.text = fmt(p + min); onChange(p + min)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        return box
    }

    /** 16 色圓點（兩排）＋色碼欄位。 */
    fun colorPicker(c: Context, current: Int, onPick: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val dots = ArrayList<View>()
        val field = Ui.field(c, "或輸入色碼，例如 #FF5252").apply {
            setText(ColorHex.format(current)); setSingleLine(); setPadding(0, Ui.dp(c, 10), 0, 0)
        }
        fun mark(sel: Int) = dots.forEach { d ->
            val col = d.tag as Int
            d.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(col)
                if ((col or 0xFF000000.toInt()) == (sel or 0xFF000000.toInt())) setStroke(Ui.dp(c, 3), Ui.blue(c))
                else setStroke(Ui.dp(c, 1), c.getColor(R.color.separator))
            }
        }
        ColorHex.PRESETS.chunked(8).forEach { rowColors ->
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, Ui.dp(c, 8)) }
            rowColors.forEach { col ->
                val d = View(c).apply {
                    tag = col; contentDescription = ColorHex.format(col)
                    setOnClickListener { onPick(col); mark(col); field.tag = "quiet"; field.setText(ColorHex.format(col)); field.tag = null }
                }
                dots += d
                row.addView(d, LinearLayout.LayoutParams(0, Ui.dp(c, 30), 1f).apply { marginEnd = Ui.dp(c, 8) })
            }
            box.addView(row)
        }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                if (field.tag == "quiet") return
                ColorHex.parse(e?.toString() ?: "")?.let { onPick(it); mark(it) }
            }
        })
        box.addView(field)
        mark(current)
        return box
    }

    fun swatch(c: Context, color: Int) = TextView(c).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setStroke(Ui.dp(c, 1), Color.argb(60, 128, 128, 128)) }
        layoutParams = LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22))
    }
}
