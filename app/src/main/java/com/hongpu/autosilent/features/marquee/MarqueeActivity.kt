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
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

class MarqueeActivity : Activity() {
    private lateinit var style: MarqueeStyle
    private lateinit var preview: PreviewView
    private lateinit var statusPill: TextView
    private lateinit var msg: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        style = Marquee.load(c)
        val col = Ui.page(this, "桌面跑馬燈", subtitle = "桌面上一行會捲動的文字；螢幕關閉時自動停止")

        val gp = Ui.group(c, col, "預覽", null)
        preview = PreviewView(c).apply { s = style }
        gp.card.addView(Ui.padded(c, preview, 14, 14).apply {
            preview.layoutParams = android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, 60))
        })
        statusPill = Ui.pill(c)
        gp.add(Ui.row(c, R.drawable.ic_apps, Ui.orange(c), "桌面", null, statusPill).view)

        val gt = Ui.group(c, col, "文字", "最多 300 字。表情符號在桌面上會變成單色。")
        gt.add(Ui.field(c, "今日待辦、提醒自己的一句話…").apply {
            setText(style.text); minLines = 2
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(e: Editable?) { set(style.copy(text = e.toString().take(300))) }
            })
        }, Ui.dp(c, 16))

        val gc = Ui.group(c, col, "顏色", null)
        gc.add(labeled("文字", swatches(Marquee.TEXT_COLORS, style.textColor) { set(style.copy(textColor = it)) }), Ui.dp(c, 16))
        gc.add(labeled("背景", swatches(Marquee.BG_COLORS, style.bgColor) { set(style.copy(bgColor = it)) }), Ui.dp(c, 16))

        val gd = Ui.group(c, col, "樣式", null)
        gd.add(slider("字體大小", 12, 40, style.sizeSp, "sp") { set(style.copy(sizeSp = it)) }, Ui.dp(c, 16))
        gd.add(slider("背景不透明度", 0, 100, style.bgAlpha, "%") { set(style.copy(bgAlpha = it)) }, Ui.dp(c, 16))
        gd.add(Ui.row(c, null, 0, "粗體", null, Ui.switch(c) { on -> set(style.copy(bold = on)) }.apply { Ui.setChecked(this, style.bold) }).view, Ui.dp(c, 16))
        gd.add(labeled("圓角", Ui.segmented(c, listOf(0 to "直角", 8 to "小", 16 to "中", 28 to "大", 99 to "膠囊"), style.radius) { set(style.copy(radius = it)) }), Ui.dp(c, 16))
        gd.add(labeled("速度", Ui.segmented(c, Marquee.SPEEDS, style.speed) { set(style.copy(speed = it)) }), Ui.dp(c, 16))

        col.addView(Ui.primaryButton(c, "套用到桌面") { apply() })
        msg = Ui.text(c, "", 13f, Ui.label2(c)).apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), 0) }
        col.addView(msg)

        val ga = Ui.group(c, col, null, "也可以長按桌面空白處 → 小工具 → 小工具箱 → 桌面跑馬燈。放好後可長按拉寬、拉高；點一下跑馬燈會回到這裡。")
        ga.add(Ui.row(c, R.drawable.ic_plus, Ui.blue(c), "把跑馬燈加到桌面", chevron = true) { pin() }.view)
    }

    override fun onResume() { super.onResume(); refreshStatus() }

    private fun refreshStatus() {
        val n = Marquee.widgetIds(this).size
        Ui.setPill(statusPill, if (n > 0) "$n 個" else "尚未加入", if (n > 0) Ui.green(this) else Ui.gray(this))
    }

    private fun set(s: MarqueeStyle) { style = s; preview.s = s; msg.text = "尚未套用"; msg.setTextColor(Ui.label2(this)) }

    private fun apply() {
        Marquee.save(this, style.copy(text = Marquee.cleanText(style.text)))
        MarqueeWidgetProvider.updateAll(this)
        val n = Marquee.widgetIds(this).size
        msg.text = if (n > 0) "已更新桌面上的 $n 個跑馬燈" else "已儲存，請把跑馬燈加到桌面"
        msg.setTextColor(Ui.green(this)); refreshStatus()
    }

    private fun pin() {
        Marquee.save(this, style.copy(text = Marquee.cleanText(style.text)))
        val m = AppWidgetManager.getInstance(this)
        val ok = Build.VERSION.SDK_INT >= 26 && m.isRequestPinAppWidgetSupported &&
            m.requestPinAppWidget(ComponentName(this, MarqueeWidgetProvider::class.java), null, null)
        if (!ok) Ui.toast(this, "這個桌面不支援自動加入，請長按桌面 → 小工具 → 小工具箱 → 桌面跑馬燈")
    }

    private fun labeled(label: String, v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Ui.dp(context, 16), Ui.dp(context, 10), Ui.dp(context, 16), Ui.dp(context, 12))
        addView(Ui.text(context, label, 15f, Ui.label2(context)).apply { setPadding(0, 0, 0, Ui.dp(context, 8)) })
        addView(v)
    }

    private fun swatches(colors: List<Int>, current: Int, pick: (Int) -> Unit): LinearLayout {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dots = colors.map { col ->
            View(this).apply { tag = col; setOnClickListener { pick(col); mark(r, col) }; contentDescription = "顏色" }
        }
        dots.forEach { r.addView(it, LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1f).apply { marginEnd = Ui.dp(this@MarqueeActivity, 10) }) }
        mark(r, current)
        return r
    }

    private fun mark(r: LinearLayout, sel: Int) {
        for (i in 0 until r.childCount) {
            val v = r.getChildAt(i); val col = v.tag as Int
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(col)
                if (col == sel) setStroke(Ui.dp(this@MarqueeActivity, 3), Ui.blue(this@MarqueeActivity))
                else setStroke(Ui.dp(this@MarqueeActivity, 1), getColor(R.color.separator))
            }
        }
    }

    private fun slider(label: String, min: Int, max: Int, value: Int, unit: String, onChange: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 16), Ui.dp(context, 10), Ui.dp(context, 16), Ui.dp(context, 6))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(Ui.text(this, label, 17f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val v = Ui.value(this, "$value$unit"); head.addView(v)
        box.addView(head)
        box.addView(SeekBar(this).apply {
            this.max = max - min; progress = value - min
            progressTintList = android.content.res.ColorStateList.valueOf(Ui.blue(context))
            thumbTintList = android.content.res.ColorStateList.valueOf(Ui.blue(context))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    v.text = "${p + min}$unit"; onChange(p + min)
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
