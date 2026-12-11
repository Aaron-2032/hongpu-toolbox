package com.hongpu.autosilent.core

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.hongpu.autosilent.R

/**
 * 共用 UI 元件（v2.6 依 Apple HIG 重新設計）：
 * 分組底色 + 圓角白卡片、細分隔線、大標題、小寫灰色分組標題與說明、
 * 圓角色塊圖示、iOS 風格開關／狀態膠囊／按鈕；自動跟隨系統淺色／深色模式。
 */
object Ui {
    // ---- 系統色（跟隨深淺色） ----
    fun c(ctx: Context, id: Int) = ctx.getColor(id)
    fun label(ctx: Context) = c(ctx, R.color.label)
    fun label2(ctx: Context) = c(ctx, R.color.label_2)
    fun blue(ctx: Context) = c(ctx, R.color.sys_blue)
    fun green(ctx: Context) = c(ctx, R.color.sys_green)
    fun orange(ctx: Context) = c(ctx, R.color.sys_orange)
    fun red(ctx: Context) = c(ctx, R.color.sys_red)
    fun indigo(ctx: Context) = c(ctx, R.color.sys_indigo)
    fun teal(ctx: Context) = c(ctx, R.color.sys_teal)
    fun pink(ctx: Context) = c(ctx, R.color.sys_pink)
    fun gray(ctx: Context) = c(ctx, R.color.sys_gray)

    // 舊版相容（固定色）
    val GREEN = Color.rgb(52, 199, 89)
    val RED = Color.rgb(255, 59, 48)
    val ORANGE = Color.rgb(255, 149, 0)

    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
    fun dpf(ctx: Context, v: Float) = v * ctx.resources.displayMetrics.density
    fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    private fun mp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    /** 點擊時的淡淡回饋（不使用 Material 陰影）。 */
    fun pressable(ctx: Context, base: Drawable?, radius: Float = 0f): Drawable {
        val mask = if (radius > 0) rounded(Color.WHITE, radius) else ColorDrawable(Color.WHITE)
        return RippleDrawable(ColorStateList.valueOf(c(ctx, R.color.fill)), base, mask)
    }

    fun text(ctx: Context, s: CharSequence = "", sp: Float = 17f, color: Int = label(ctx), bold: Boolean = false) =
        TextView(ctx).apply {
            text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(0f, 1.12f)
        }

    // ---- 頁面 ----

    /**
     * 建立一個 iOS 設定風格頁面：分組底色＋大標題；回傳內容欄位，依序加入分組即可。
     * @param back 子頁面左上角顯示「‹ 小工具箱」返回
     */
    fun page(a: Activity, title: String, back: Boolean = true, subtitle: String? = null): LinearLayout {
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 16), dp(a, 8), dp(a, 16), dp(a, 40))
        }
        if (back) col.addView(text(a, "‹ 小工具箱", 17f, blue(a)).apply {
            setPadding(0, dp(a, 10), dp(a, 16), dp(a, 4)); minHeight = dp(a, 44); gravity = Gravity.CENTER_VERTICAL
            background = pressable(a, null, dpf(a, 8f)); setOnClickListener { a.finish() }
            contentDescription = "返回小工具箱"
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(text(a, title, 34f, label(a)).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(dp(a, 4), dp(a, if (back) 2 else 20), 0, dp(a, 2))
        })
        if (subtitle != null) col.addView(text(a, subtitle, 15f, label2(a)).apply { setPadding(dp(a, 4), 0, 0, dp(a, 4)) })
        a.setContentView(ScrollView(a).apply {
            isFillViewport = true; setBackgroundColor(c(a, R.color.bg_grouped)); addView(col)
        })
        return col
    }

    /** iOS 分組：灰色小標題 + 圓角卡片 + 灰色說明。 */
    class Group(val ctx: Context, parent: LinearLayout, header: String?, footer: String?) {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(c(ctx, R.color.surface), dpf(ctx, 14f))
            clipToOutline = true
        }
        val footerView: TextView?
        private var count = 0

        init {
            if (header != null) parent.addView(text(ctx, header.uppercase(), 13f, label2(ctx)).apply {
                setPadding(dp(ctx, 16), dp(ctx, 26), dp(ctx, 16), dp(ctx, 7)); letterSpacing = 0.02f
            }) else parent.addView(View(ctx), LinearLayout.LayoutParams(1, dp(ctx, 22)))
            parent.addView(card, mp())
            footerView = if (footer != null) text(ctx, footer, 13f, label2(ctx)).apply {
                setPadding(dp(ctx, 16), dp(ctx, 7), dp(ctx, 16), 0)
            }.also { parent.addView(it) } else null
        }

        /** 加入一列；自動在列與列之間加上細分隔線（有圖示時從文字處開始）。 */
        fun add(v: View, inset: Int = dp(ctx, 58)): View {
            if (count > 0) card.addView(View(ctx).apply { setBackgroundColor(c(ctx, R.color.separator)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(ctx, 1) / 2)).apply { marginStart = inset })
            card.addView(v, mp()); count++
            return v
        }
    }

    fun group(ctx: Context, parent: LinearLayout, header: String? = null, footer: String? = null) = Group(ctx, parent, header, footer)

    /** 圓角方形彩色圖示（iOS 設定 App 的樣式）。 */
    fun badge(ctx: Context, icon: Int, tint: Int, size: Int = 30) = FrameLayout(ctx).apply {
        background = rounded(tint, dpf(ctx, size * 0.24f))
        addView(ImageView(ctx).apply { setImageResource(icon); setColorFilter(Color.WHITE) },
            FrameLayout.LayoutParams(dp(ctx, (size * 0.62f).toInt()), dp(ctx, (size * 0.62f).toInt()), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(ctx, size), dp(ctx, size))
    }

    class Row(val view: LinearLayout, val title: TextView, val subtitle: TextView, val accessory: FrameLayout)

    /** 一般列：[圖示] 標題／副標 …… [配件]。 */
    fun row(ctx: Context, icon: Int? = null, tint: Int = 0, title: String, subtitle: String? = null,
            accessory: View? = null, chevron: Boolean = false, onClick: (() -> Unit)? = null): Row {
        val v = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 50)
            setPadding(dp(ctx, 16), dp(ctx, 9), dp(ctx, 14), dp(ctx, 9))
        }
        if (icon != null) v.addView(badge(ctx, icon, tint).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(ctx, 12)
        })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val t = text(ctx, title, 17f)
        val s = text(ctx, subtitle ?: "", 13f, label2(ctx)).apply { visibility = if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE }
        texts.addView(t); texts.addView(s)
        v.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val acc = FrameLayout(ctx)
        if (accessory != null) acc.addView(accessory)
        v.addView(acc, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(ctx, 8) })
        if (chevron) v.addView(ImageView(ctx).apply { setImageResource(R.drawable.ic_chevron); setColorFilter(c(ctx, R.color.label_3)) },
            LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)).apply { marginStart = dp(ctx, 4) })
        if (onClick != null) { v.background = pressable(ctx, null); v.setOnClickListener { onClick() } }
        return Row(v, t, s, acc)
    }

    fun setSubtitle(r: Row, s: String?, color: Int? = null) {
        r.subtitle.text = s ?: ""; r.subtitle.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
        r.subtitle.setTextColor(color ?: label2(r.view.context))
    }

    /** 右側灰色數值文字。 */
    fun value(ctx: Context, s: String = "") = text(ctx, s, 17f, label2(ctx)).apply {
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(ctx, 180)
    }

    /** iOS 風格開關（開啟時為綠色）。 */
    fun switch(ctx: Context, onChange: (Boolean) -> Unit): Switch = Switch(ctx).apply {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
        trackTintList = ColorStateList(states, intArrayOf(green(ctx), c(ctx, R.color.switch_off)))
        trackTintMode = android.graphics.PorterDuff.Mode.SRC
        setOnCheckedChangeListener { b, on -> if (b.tag != "quiet") onChange(on) }
    }

    /** 不觸發回呼地設定開關狀態。 */
    fun setChecked(sw: Switch, on: Boolean) { sw.tag = "quiet"; sw.isChecked = on; sw.tag = null }

    /** 小小的狀態膠囊：● 已允許 */
    fun pill(ctx: Context, s: String = "", color: Int = green(ctx)) = text(ctx, s, 13f, color, bold = true).apply {
        setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4)); maxLines = 1
        setPill(this, s, color)
    }

    fun setPill(p: TextView, s: String, color: Int) {
        p.text = "● $s"; p.setTextColor(color)
        p.background = rounded(Color.argb(38, Color.red(color), Color.green(color), Color.blue(color)), p.context.resources.displayMetrics.density * 20)
    }

    /** 主要按鈕：藍底白字圓角（全寬）。 */
    fun primaryButton(ctx: Context, s: String, color: Int = blue(ctx), onClick: () -> Unit) = text(ctx, s, 17f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER; minHeight = dp(ctx, 50)
        background = pressable(ctx, rounded(color, dpf(ctx, 12f)), dpf(ctx, 12f))
        setOnClickListener { onClick() }
        layoutParams = mp().apply { topMargin = dp(ctx, 22) }
    }

    /** 次要按鈕：淡色底＋彩色字。 */
    fun tintedButton(ctx: Context, s: String, color: Int = blue(ctx), onClick: () -> Unit) = text(ctx, s, 16f, color, bold = true).apply {
        gravity = Gravity.CENTER; minHeight = dp(ctx, 44)
        setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0)
        background = pressable(ctx, rounded(Color.argb(36, Color.red(color), Color.green(color), Color.blue(color)), dpf(ctx, 10f)), dpf(ctx, 10f))
        setOnClickListener { onClick() }
    }

    /** 分組內的動作列（彩色文字，例如「立即靜音」「解除連結」）。 */
    fun actionRow(ctx: Context, s: String, color: Int = blue(ctx), icon: Int? = null, onClick: () -> Unit): Row {
        val r = row(ctx, icon, color, s, onClick = onClick)
        r.title.setTextColor(color)
        return r
    }

    /** 分組內的輸入框（無底線）。 */
    fun field(ctx: Context, hint: String) = EditText(ctx).apply {
        this.hint = hint; background = null; setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setTextColor(label(ctx)); setHintTextColor(c(ctx, R.color.label_3))
        setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12)); minHeight = dp(ctx, 50)
    }

    /** iOS 分段控制。 */
    fun <T> segmented(ctx: Context, opts: List<Pair<T, String>>, current: T, pick: (T) -> Unit): LinearLayout {
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(c(ctx, R.color.fill), dpf(ctx, 9f)); setPadding(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2))
        }
        val items = opts.map { (v, label) ->
            text(ctx, label, 14f, label(ctx), bold = true).apply { gravity = Gravity.CENTER; minHeight = dp(ctx, 32); tag = v }
        }
        fun mark(sel: T) = items.forEach {
            val on = it.tag == sel
            it.background = if (on) rounded(c(ctx, R.color.surface_seg), dpf(ctx, 7f)) else null
        }
        items.forEach { item ->
            @Suppress("UNCHECKED_CAST")
            item.setOnClickListener { val v = item.tag as T; mark(v); pick(v) }
            bar.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        mark(current)
        return bar
    }

    /** 包一層內距（放在分組卡片內）。 */
    fun padded(ctx: Context, v: View, h: Int = 16, vert: Int = 12) = FrameLayout(ctx).apply {
        setPadding(dp(ctx, h), dp(ctx, vert), dp(ctx, h), dp(ctx, vert)); addView(v)
    }

    fun spacer(ctx: Context, h: Int) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1, dp(ctx, h)) }

    // ---- 舊版相容（逐步淘汰） ----
    fun column(ctx: Context) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(ctx, 20), dp(ctx, 16), dp(ctx, 20), dp(ctx, 32)) }
    fun header(ctx: Context, t: String) = text(ctx, t, 30f, bold = true)
    fun hint(ctx: Context, t: String) = text(ctx, t, 14f, label2(ctx))
    fun section(ctx: Context, t: String) = text(ctx, t, 18f, bold = true).apply { setPadding(0, dp(ctx, 20), 0, dp(ctx, 6)) }
    fun body(ctx: Context, t: String = "") = text(ctx, t, 16f)
    fun button(ctx: Context, t: String, onClick: () -> Unit) = tintedButton(ctx, t, blue(ctx), onClick)
    fun card(ctx: Context, bg: Int = Color.WHITE) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
}
