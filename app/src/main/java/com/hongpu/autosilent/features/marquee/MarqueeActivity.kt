package com.hongpu.autosilent.features.marquee

import android.animation.ValueAnimator
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.core.Ui

class MarqueeActivity : Activity() {
    private lateinit var style: MarqueeStyle
    private lateinit var preview: PreviewView
    private lateinit var status: TextView
    private lateinit var msg: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        style = Marquee.load(c)
        val col = Ui.column(c)
        col.addView(Ui.header(c, "📜 桌面跑馬燈"))
        col.addView(Ui.hint(c, "在桌面放一條會捲動的文字：今日待辦、提醒自己的一句話都可以。螢幕關閉時會自動停止，不耗電。"))

        preview = PreviewView(c).apply { s = style }
        col.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, 64)).apply { topMargin = Ui.dp(c, 14) })
        status = Ui.body(c).apply { setTextColor(Ui.GREEN) }; col.addView(status)

        col.addView(Ui.section(c, "文字"))
        col.addView(EditText(c).apply {
            setText(style.text); minLines = 2; hint = "輸入要捲動的文字（最多 300 字）"
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(e: Editable?) { set(style.copy(text = e.toString().take(300))) }
            })
        })

        col.addView(Ui.section(c, "文字顏色"))
        col.addView(swatches(Marquee.TEXT_COLORS) { set(style.copy(textColor = it)) })
        col.addView(Ui.section(c, "背景顏色"))
        col.addView(swatches(Marquee.BG_COLORS) { set(style.copy(bgColor = it)) })

        col.addView(Ui.section(c, "細節"))
        col.addView(slider("字體大小", 12, 40, style.sizeSp, "sp") { set(style.copy(sizeSp = it)) })
        col.addView(slider("背景不透明度", 0, 100, style.bgAlpha, "%") { set(style.copy(bgAlpha = it)) })
        col.addView(Switch(c).apply {
            text = "粗體"; textSize = 16f; isChecked = style.bold
            setOnCheckedChangeListener { _, on -> set(style.copy(bold = on)) }
        })
        col.addView(Ui.body(c, "圓角"))
        col.addView(choices(listOf(0 to "直角", 8 to "小", 16 to "中", 28 to "大", 99 to "膠囊"), style.radius) { set(style.copy(radius = it)) })
        col.addView(Ui.body(c, "速度"))
        col.addView(choices(Marquee.SPEEDS, style.speed) { set(style.copy(speed = it)) })

        msg = Ui.body(c)
        col.addView(Ui.button(c, "✅ 套用到桌面") { apply() }.apply { textSize = 18f; minHeight = Ui.dp(c, 60) })
        col.addView(msg)
        col.addView(Ui.button(c, "➕ 把跑馬燈加到桌面") { pin() })
        col.addView(Ui.hint(c, "也可以手動加：長按桌面空白處 → 小工具 → 小工具箱 → 桌面跑馬燈。放好後可以長按拉寬、拉高。點一下跑馬燈會回到這個設定頁。\n※ 表情符號在桌面上會變成單色。"))

        setContentView(ScrollView(c).apply { addView(col) })
    }

    override fun onResume() { super.onResume(); status.text = Marquee.summary(this) }

    private fun set(s: MarqueeStyle) { style = s; preview.s = s; msg.text = "（尚未套用）"; msg.setTextColor(Color.GRAY) }

    private fun apply() {
        Marquee.save(this, style.copy(text = Marquee.cleanText(style.text)))
        MarqueeWidgetProvider.updateAll(this)
        val n = Marquee.widgetIds(this).size
        msg.text = if (n > 0) "✅ 已更新桌面上的 $n 個跑馬燈" else "✅ 已儲存；請按下方按鈕把跑馬燈加到桌面"
        msg.setTextColor(Ui.GREEN)
    }

    private fun pin() {
        Marquee.save(this, style.copy(text = Marquee.cleanText(style.text)))
        val m = AppWidgetManager.getInstance(this)
        val ok = Build.VERSION.SDK_INT >= 26 && m.isRequestPinAppWidgetSupported &&
            m.requestPinAppWidget(ComponentName(this, MarqueeWidgetProvider::class.java), null, null)
        if (!ok) Ui.toast(this, "這個桌面不支援自動加入，請長按桌面 → 小工具 → 小工具箱 → 桌面跑馬燈")
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

    private fun swatches(colors: List<Int>, pick: (Int) -> Unit) = row().apply {
        for (col in colors) addView(View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(col); setStroke(Ui.dp(context, 2), Color.LTGRAY)
            }
            setOnClickListener { pick(col) }
            contentDescription = "顏色"
        }, LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 40)).apply { rightMargin = Ui.dp(context, 10) })
    }

    private fun <T> choices(opts: List<Pair<T, String>>, current: T, pick: (T) -> Unit): LinearLayout {
        val r = row()
        val btns = opts.map { (v, label) -> Ui.button(this, label) {}.also { b -> b.tag = v } }
        fun mark(sel: T) = btns.forEach { it.alpha = if (it.tag == sel) 1f else 0.45f }
        btns.forEach { b ->
            @Suppress("UNCHECKED_CAST")
            b.setOnClickListener { val v = b.tag as T; mark(v); pick(v) }
            r.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        mark(current)
        return r
    }

    private fun slider(label: String, min: Int, max: Int, value: Int, unit: String, onChange: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val t = Ui.body(this, "$label：$value$unit")
        box.addView(t)
        box.addView(SeekBar(this).apply {
            this.max = max - min; progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    t.text = "$label：${p + min}$unit"; onChange(p + min)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        return box
    }

    /** App 內的預覽（模擬桌面上的樣子與速度）。 */
    class PreviewView(c: Context) : View(c) {
        var s: MarqueeStyle? = null
            set(v) { field = v; invalidate() }
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        private var offset = 0f
        private var last = 0L
        private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { invalidate() }
        }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

        override fun onDraw(cv: Canvas) {
            val st = s ?: return
            val w = width.toFloat(); val h = height.toFloat()
            val d = resources.displayMetrics.density
            bg.color = st.bgColor; bg.alpha = st.bgAlpha * 255 / 100
            val r = minOf(st.radius * d, h / 2)
            cv.save()
            val rect = RectF(0f, 0f, w, h)
            val path = android.graphics.Path().apply { addRoundRect(rect, r, r, android.graphics.Path.Direction.CW) }
            cv.clipPath(path)
            cv.drawColor(Color.rgb(200, 200, 205))
            cv.drawRect(rect, bg)
            val p = Marquee.paint(context, st).apply { color = st.textColor }
            val text = Marquee.cleanText(st.text)
            val gap = w * 0.35f
            val cycle = maxOf(p.measureText(text) + gap, w)
            val ms = when (st.speed) { "slow" -> 7000f; "fast" -> 2800f; else -> 4500f }
            val now = System.currentTimeMillis()
            if (last != 0L) offset += (now - last) * (w / ms)
            last = now
            offset %= cycle
            val base = h / 2 - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2
            var x = w * 0.04f - offset
            while (x < w) { cv.drawText(text, x, base, p); x += cycle }
            cv.restore()
        }
    }
}
