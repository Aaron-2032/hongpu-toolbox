package com.hongpu.autosilent.core

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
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
 * 共用 UI 元件（支援三種前端設計風格：Apple HIG / 瑞士字體排印風 / 新粗獷機能風）。
 * 透過 [ThemePrefs] 讀取目前主題，App 內所有使用 Ui.* 的頁面自動切換風格。
 */
object Ui {
    fun theme(ctx: Context): AppTheme = ThemePrefs.get(ctx)

    // ---- 系統色（依目前主題回傳） ----
    fun c(ctx: Context, id: Int) = ctx.getColor(id)

    fun label(ctx: Context) = when (theme(ctx)) {
        AppTheme.APPLE -> c(ctx, R.color.label)
        AppTheme.SWISS -> AppThemeLogic.SWISS_INK
        AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK
    }

    fun label2(ctx: Context) = when (theme(ctx)) {
        AppTheme.APPLE -> c(ctx, R.color.label_2)
        AppTheme.SWISS -> AppThemeLogic.SWISS_INK_2
        AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK_2
    }

    fun separator(ctx: Context) = when (theme(ctx)) {
        AppTheme.APPLE -> c(ctx, R.color.separator)
        AppTheme.SWISS -> AppThemeLogic.SWISS_INK
        AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK
    }

    fun bgColor(ctx: Context) = when (theme(ctx)) {
        AppTheme.APPLE -> c(ctx, R.color.bg_grouped)
        AppTheme.SWISS -> AppThemeLogic.SWISS_BG
        AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_BG
    }

    fun surfaceColor(ctx: Context) = when (theme(ctx)) {
        AppTheme.APPLE -> c(ctx, R.color.surface)
        AppTheme.SWISS -> AppThemeLogic.SWISS_BG
        AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_BG
    }

    // 語意色：保留可區分的色值，讓 setPill / button / badge 在各主題內對應成正確的配色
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

    fun isSystemNight(ctx: Context): Boolean =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** 依目前主題設定狀態列／導覽列顏色與深淺色圖示（瑞士／粗獷在深色系統下仍維持淺底黑字）。 */
    @Suppress("DEPRECATION")
    fun applyWindowStyle(a: Activity, bgOverride: Int? = null, lightBarsOverride: Boolean? = null) {
        val t = theme(a)
        val bg = bgOverride ?: bgColor(a)
        val lightBars = lightBarsOverride ?: AppThemeLogic.isLightStatusBar(t, isSystemNight(a))
        try {
            a.window.setBackgroundDrawable(ColorDrawable(bg))
            a.window.statusBarColor = bg
            a.window.navigationBarColor = bg
            if (Build.VERSION.SDK_INT >= 30) {
                val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                a.window.insetsController?.setSystemBarsAppearance(if (lightBars) mask else 0, mask)
            } else {
                var flags = a.window.decorView.systemUiVisibility
                flags = if (lightBars) flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
                if (Build.VERSION.SDK_INT >= 27) {
                    flags = if (lightBars) flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
                }
                a.window.decorView.systemUiVisibility = flags
            }
        } catch (_: Exception) {}
    }

    // ---- Drawables ----

    fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    /** 瑞士風 0px 直角方框。 */
    fun swissBox(ctx: Context, fillColor: Int, borderDp: Float = 1.5f, borderColor: Int = AppThemeLogic.SWISS_INK) = GradientDrawable().apply {
        setColor(fillColor); cornerRadius = 0f
        if (borderDp > 0f) setStroke(maxOf(1, dpf(ctx, borderDp).toInt()), borderColor)
    }

    /**
     * 新粗獷機能風方框：實心色塊 ＋ 2.5dp 實線純黑框 ＋ 銳利無模糊硬陰影（右下偏移純黑底塊）。
     * 內建 getPadding，子 View 不會壓到黑框或陰影。
     */
    class BrutalBoxDrawable(
        private val fillColor: Int,
        private val shadowColor: Int,
        private val borderPx: Float,
        private val shadowPx: Float,
    ) : Drawable() {
        private val fillPaint = Paint().apply { style = Paint.Style.FILL; color = fillColor; isAntiAlias = false }
        private val shadowPaint = Paint().apply { style = Paint.Style.FILL; color = shadowColor; isAntiAlias = false }
        private val strokePaint = Paint().apply { style = Paint.Style.STROKE; color = AppThemeLogic.BRUTAL_INK; strokeWidth = borderPx; isAntiAlias = false }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return
            val s = shadowPx
            if (s > 0f) {
                canvas.drawRect(b.left + s, b.top + s, b.right.toFloat(), b.bottom.toFloat(), shadowPaint)
            }
            val r = b.right - s
            val bt = b.bottom - s
            canvas.drawRect(b.left.toFloat(), b.top.toFloat(), r, bt, fillPaint)
            if (borderPx > 0f) {
                val half = borderPx / 2f
                canvas.drawRect(b.left + half, b.top + half, r - half, bt - half, strokePaint)
            }
        }

        override fun getPadding(padding: Rect): Boolean {
            val bp = borderPx.toInt()
            val sp = shadowPx.toInt()
            padding.set(bp, bp, bp + sp, bp + sp)
            return true
        }

        override fun setAlpha(alpha: Int) { fillPaint.alpha = alpha; shadowPaint.alpha = alpha; strokePaint.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) { fillPaint.colorFilter = cf }
        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    fun brutalBox(
        ctx: Context,
        fillColor: Int,
        shadowColor: Int = AppThemeLogic.BRUTAL_INK,
        borderDp: Float = 2.5f,
        shadowDp: Float = 4f,
    ): Drawable = BrutalBoxDrawable(fillColor, shadowColor, dpf(ctx, borderDp), dpf(ctx, shadowDp))

    /** 新粗獷機能風背景：奶油紙底 #FFFDF4 ＋ 14dp 淡黑點陣。 */
    class BrutalDotBgDrawable(private val stepPx: Float, private val dotRadius: Float) : Drawable() {
        private val bg = Paint().apply { color = AppThemeLogic.BRUTAL_BG; style = Paint.Style.FILL }
        private val dot = Paint().apply { color = 0x22111111; style = Paint.Style.FILL; isAntiAlias = true }

        override fun draw(canvas: Canvas) {
            val b = bounds
            canvas.drawRect(b, bg)
            if (stepPx <= 0f) return
            var y = b.top + stepPx / 2f
            while (y < b.bottom) {
                var x = b.left + stepPx / 2f
                while (x < b.right) {
                    canvas.drawCircle(x, y, dotRadius, dot)
                    x += stepPx
                }
                y += stepPx
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.OPAQUE
    }

    fun brutalDotBg(ctx: Context): Drawable = BrutalDotBgDrawable(dpf(ctx, 14f), dpf(ctx, 1f))

    /** 給自訂容器（如 SpotifyActivity 的歌單列表）用的主題化卡片底。 */
    fun cardBg(ctx: Context, fillOverride: Int? = null): Drawable = when (theme(ctx)) {
        AppTheme.APPLE -> rounded(fillOverride ?: c(ctx, R.color.surface), dpf(ctx, 14f))
        AppTheme.SWISS -> swissBox(ctx, fillOverride ?: AppThemeLogic.SWISS_BG, borderDp = 0f)
        AppTheme.BRUTAL -> brutalBox(ctx, fillOverride ?: AppThemeLogic.BRUTAL_BG, borderDp = 2.5f, shadowDp = 4f)
    }

    /** 依主題建立列與列之間的分隔線。 */
    fun divider(ctx: Context, appleInsetPx: Int = 0): View = when (theme(ctx)) {
        AppTheme.APPLE -> View(ctx).apply {
            setBackgroundColor(c(ctx, R.color.separator))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(ctx, 1) / 2)).apply {
                marginStart = appleInsetPx
            }
        }
        AppTheme.SWISS -> View(ctx).apply {
            setBackgroundColor(AppThemeLogic.SWISS_INK)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(ctx, 1)))
        }
        AppTheme.BRUTAL -> View(ctx).apply {
            setBackgroundColor(AppThemeLogic.BRUTAL_INK)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(2, dp(ctx, 2)))
        }
    }

    /** 點擊時的回饋（瑞士／粗獷用 0px 直角）。 */
    fun pressable(ctx: Context, base: Drawable?, radius: Float = 0f): Drawable {
        val r = if (theme(ctx) == AppTheme.APPLE) radius else 0f
        val rippleColor = when (theme(ctx)) {
            AppTheme.APPLE -> c(ctx, R.color.fill)
            AppTheme.SWISS -> 0x1F101010
            AppTheme.BRUTAL -> 0x22111111
        }
        val mask = if (r > 0f) rounded(Color.WHITE, r) else ColorDrawable(Color.WHITE)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), base, mask)
    }

    fun text(ctx: Context, s: CharSequence = "", sp: Float = 17f, color: Int = label(ctx), bold: Boolean = false) =
        TextView(ctx).apply {
            text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color)
            if (bold) {
                typeface = if (theme(ctx) == AppTheme.APPLE) Typeface.create("sans-serif-medium", Typeface.NORMAL)
                else Typeface.create("sans-serif", Typeface.BOLD)
            }
            setLineSpacing(0f, 1.12f)
        }

    private fun swissAccentColor(ctx: Context, color: Int): Int = when (color) {
        red(ctx), orange(ctx), blue(ctx), pink(ctx) -> AppThemeLogic.SWISS_RED
        else -> AppThemeLogic.SWISS_INK
    }

    private fun brutalTintColor(ctx: Context, color: Int): Int = when (color) {
        green(ctx) -> AppThemeLogic.BRUTAL_LIME
        blue(ctx), teal(ctx) -> AppThemeLogic.BRUTAL_BLUE
        orange(ctx) -> AppThemeLogic.BRUTAL_ORANGE
        indigo(ctx) -> AppThemeLogic.BRUTAL_LAVENDER
        pink(ctx), red(ctx) -> AppThemeLogic.BRUTAL_PINK
        gray(ctx) -> AppThemeLogic.BRUTAL_BG
        else -> AppThemeLogic.BRUTAL_YELLOW
    }

    // ---- 三種前端風格切換元件（本身也套用三種風格！） ----

    fun themeSwitcher(ctx: Context, current: AppTheme, onPick: (AppTheme) -> Unit): View {
        val opts = AppTheme.values().map { it to it.label }
        return when (theme(ctx)) {
            AppTheme.APPLE -> segmented(ctx, opts, current, onPick)
            AppTheme.SWISS -> {
                val bar = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    background = swissBox(ctx, AppThemeLogic.SWISS_BG, borderDp = 1.5f)
                    val b = maxOf(1, dpf(ctx, 1.5f).toInt())
                    setPadding(b, b, b, b)
                }
                opts.forEachIndexed { idx, (t, label) ->
                    if (idx > 0) bar.addView(View(ctx).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
                        LinearLayout.LayoutParams(maxOf(1, dp(ctx, 1)), ViewGroup.LayoutParams.MATCH_PARENT))
                    val on = t == current
                    val cell = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                        minimumHeight = dp(ctx, 38)
                        setBackgroundColor(if (on) AppThemeLogic.SWISS_INK else AppThemeLogic.SWISS_BG)
                        setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6))
                        if (on) addView(View(ctx).apply { setBackgroundColor(AppThemeLogic.SWISS_RED) },
                            LinearLayout.LayoutParams(dp(ctx, 7), dp(ctx, 7)).apply { marginEnd = dp(ctx, 6) })
                        addView(text(ctx, label, 13.5f, if (on) AppThemeLogic.SWISS_BG else AppThemeLogic.SWISS_INK, bold = true).apply {
                            letterSpacing = 0.06f
                        })
                        setOnClickListener { if (t != current) onPick(t) }
                    }
                    bar.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                bar
            }
            AppTheme.BRUTAL -> {
                val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                opts.forEachIndexed { idx, (t, label) ->
                    val on = t == current
                    val btn = text(ctx, if (on) "● $label" else label, 14f, AppThemeLogic.BRUTAL_INK, bold = true).apply {
                        gravity = Gravity.CENTER; minHeight = dp(ctx, 42)
                        val fill = if (on) AppThemeLogic.BRUTAL_LIME else AppThemeLogic.BRUTAL_BG
                        val shadow = if (on) 2f else 4f
                        background = pressable(ctx, brutalBox(ctx, fill, borderDp = 2.5f, shadowDp = shadow))
                        setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6))
                        setOnClickListener { if (t != current) onPick(t) }
                    }
                    val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) marginStart = dp(ctx, 8)
                    }
                    row.addView(btn, lp)
                }
                row
            }
        }
    }

    // ---- 頁面 ----

    /**
     * 建立一個主題化設定頁面；回傳內容欄位，依序加入分組即可。
     * @param back 子頁面左上角顯示返回列
     */
    fun page(a: Activity, title: String, back: Boolean = true, subtitle: String? = null): LinearLayout {
        applyWindowStyle(a)
        val t = theme(a)
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            when (t) {
                AppTheme.APPLE -> setPadding(dp(a, 16), dp(a, 8), dp(a, 16), dp(a, 40))
                AppTheme.SWISS -> setPadding(dp(a, 20), dp(a, 10), dp(a, 20), dp(a, 44))
                AppTheme.BRUTAL -> setPadding(dp(a, 16), dp(a, 10), dp(a, 16), dp(a, 44))
            }
        }
        when (t) {
            AppTheme.APPLE -> {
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
            }
            AppTheme.SWISS -> {
                if (back) {
                    val backRow = LinearLayout(a).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(a, 40); setPadding(0, dp(a, 4), dp(a, 12), dp(a, 8))
                        background = pressable(a, null)
                        addView(text(a, "←", 18f, AppThemeLogic.SWISS_RED, bold = true).apply { setPadding(0, 0, dp(a, 6), 0) })
                        addView(text(a, "小工具箱", 14f, AppThemeLogic.SWISS_INK, bold = true).apply { letterSpacing = 0.08f })
                        setOnClickListener { a.finish() }
                        contentDescription = "返回小工具箱"
                    }
                    col.addView(backRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    col.addView(View(a).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(a, 1))))
                }
                col.addView(text(a, title, 36f, AppThemeLogic.SWISS_INK, bold = true).apply {
                    setPadding(0, dp(a, if (back) 12 else 16), 0, dp(a, 4))
                    letterSpacing = -0.03f
                })
                if (subtitle != null) col.addView(text(a, subtitle, 14f, AppThemeLogic.SWISS_INK_2).apply {
                    setPadding(0, 0, 0, dp(a, 10))
                })
                col.addView(View(a).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(2, dp(a, 2))).apply {
                        topMargin = dp(a, 4)
                    })
            }
            AppTheme.BRUTAL -> {
                if (back) {
                    val backBtn = text(a, "← 小工具箱", 14f, AppThemeLogic.BRUTAL_INK, bold = true).apply {
                        gravity = Gravity.CENTER; minHeight = dp(a, 38)
                        setPadding(dp(a, 12), dp(a, 6), dp(a, 12), dp(a, 6))
                        background = pressable(a, brutalBox(a, AppThemeLogic.BRUTAL_BG, borderDp = 2.5f, shadowDp = 3f))
                        setOnClickListener { a.finish() }
                        contentDescription = "返回小工具箱"
                    }
                    col.addView(backBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(a, 12)
                    })
                }
                val titleBox = text(a, title, 28f, AppThemeLogic.BRUTAL_BG, bold = true).apply {
                    background = brutalBox(a, AppThemeLogic.BRUTAL_INK, shadowColor = AppThemeLogic.BRUTAL_ORANGE, borderDp = 2.5f, shadowDp = 4f)
                    setPadding(dp(a, 14), dp(a, 8), dp(a, 14), dp(a, 8))
                }
                col.addView(titleBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                if (subtitle != null) col.addView(text(a, subtitle, 14f, AppThemeLogic.BRUTAL_INK, bold = false).apply {
                    setPadding(dp(a, 2), dp(a, 10), dp(a, 2), dp(a, 2))
                })
            }
        }
        val scroll = ScrollView(a).apply {
            isFillViewport = true
            when (t) {
                AppTheme.APPLE -> setBackgroundColor(c(a, R.color.bg_grouped))
                AppTheme.SWISS -> setBackgroundColor(AppThemeLogic.SWISS_BG)
                AppTheme.BRUTAL -> background = brutalDotBg(a)
            }
            addView(col)
        }
        a.setContentView(scroll)
        return col
    }

    /** 圓形 i 資訊圖示按鈕（36dp 點擊區，點開顯示該區塊詳細說明，適配三種主題風格）。 */
    fun infoButton(ctx: Context, title: String, message: String): View {
        val t = theme(ctx)
        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            when (t) {
                AppTheme.APPLE -> {
                    setColor(Color.TRANSPARENT)
                    setStroke(maxOf(2, dpf(ctx, 1.5f).toInt()), label2(ctx))
                }
                AppTheme.SWISS -> {
                    setColor(Color.TRANSPARENT)
                    setStroke(maxOf(2, dpf(ctx, 1.6f).toInt()), AppThemeLogic.SWISS_INK)
                }
                AppTheme.BRUTAL -> {
                    setColor(AppThemeLogic.BRUTAL_YELLOW)
                    setStroke(maxOf(2, dpf(ctx, 1.8f).toInt()), AppThemeLogic.BRUTAL_INK)
                }
            }
        }
        val fg = when (t) {
            AppTheme.APPLE -> label2(ctx)
            AppTheme.SWISS -> AppThemeLogic.SWISS_INK
            AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK
        }
        val glyph = TextView(ctx).apply {
            text = "i"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(fg)
            typeface = Typeface.create("serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = circle
        }
        return FrameLayout(ctx).apply {
            val touch = dp(ctx, 36)
            layoutParams = LinearLayout.LayoutParams(touch, touch)
            background = pressable(ctx, null, dpf(ctx, 18f))
            isClickable = true
            isFocusable = true
            contentDescription = "$title 說明"
            addView(glyph, FrameLayout.LayoutParams(dp(ctx, 21), dp(ctx, 21), Gravity.CENTER))
            setOnClickListener {
                AlertDialog.Builder(ctx)
                    .setTitle(title)
                    .setMessage(message)
                    .setPositiveButton("知道了", null)
                    .show()
            }
        }
    }

    /** 分組：依主題渲染為圓角白卡（Apple）／直角分割網格（瑞士）／粗黑框硬陰影卡（粗獷）。 */
    class Group(val ctx: Context, parent: LinearLayout, header: String?, footer: String?, info: String? = null) {
        private val t = theme(ctx)
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            when (t) {
                AppTheme.APPLE -> {
                    background = rounded(c(ctx, R.color.surface), dpf(ctx, 14f))
                    clipToOutline = true
                }
                AppTheme.SWISS -> {
                    background = null
                }
                AppTheme.BRUTAL -> {
                    background = brutalBox(ctx, AppThemeLogic.BRUTAL_BG, borderDp = 2.5f, shadowDp = 4f)
                }
            }
        }
        val footerView: TextView?
        private var count = 0

        init {
            when (t) {
                AppTheme.APPLE -> {
                    if (header != null) {
                        val tv = text(ctx, header.uppercase(), 13f, label2(ctx)).apply { letterSpacing = 0.02f }
                        if (info != null) {
                            val hdr = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setPadding(dp(ctx, 16), dp(ctx, 18), dp(ctx, 6), dp(ctx, 2))
                                addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                                addView(infoButton(ctx, header, info))
                            }
                            parent.addView(hdr, mp())
                        } else {
                            tv.setPadding(dp(ctx, 16), dp(ctx, 26), dp(ctx, 16), dp(ctx, 7))
                            parent.addView(tv)
                        }
                    } else parent.addView(View(ctx), LinearLayout.LayoutParams(1, dp(ctx, 22)))
                    parent.addView(card, mp())
                    footerView = if (footer != null) text(ctx, footer, 13f, label2(ctx)).apply {
                        setPadding(dp(ctx, 16), dp(ctx, 7), dp(ctx, 16), 0)
                    }.also { parent.addView(it) } else null
                }
                AppTheme.SWISS -> {
                    if (header != null) {
                        val tv = text(ctx, header.uppercase(), 12f, AppThemeLogic.SWISS_INK, bold = true).apply { letterSpacing = 0.1f }
                        if (info != null) {
                            val hdr = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setPadding(0, dp(ctx, 16), 0, dp(ctx, 2))
                                addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                                addView(infoButton(ctx, header, info))
                            }
                            parent.addView(hdr, mp())
                        } else {
                            tv.setPadding(0, dp(ctx, 24), 0, dp(ctx, 6))
                            parent.addView(tv)
                        }
                    } else {
                        parent.addView(View(ctx), LinearLayout.LayoutParams(1, dp(ctx, 18)))
                    }
                    parent.addView(View(ctx).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(2, dp(ctx, 2))))
                    parent.addView(card, mp())
                    parent.addView(View(ctx).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(2, dp(ctx, 2))))
                    footerView = if (footer != null) text(ctx, footer, 12.5f, AppThemeLogic.SWISS_INK_2).apply {
                        setPadding(0, dp(ctx, 8), 0, 0)
                    }.also { parent.addView(it) } else null
                }
                AppTheme.BRUTAL -> {
                    if (header != null) {
                        val badge = text(ctx, header.uppercase(), 12f, AppThemeLogic.BRUTAL_LIME, bold = true).apply {
                            setBackgroundColor(AppThemeLogic.BRUTAL_INK)
                            setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3))
                            letterSpacing = 0.08f
                        }
                        if (info != null) {
                            val hdr = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setPadding(0, dp(ctx, 16), 0, dp(ctx, 2))
                                addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                                addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
                                addView(infoButton(ctx, header, info))
                            }
                            parent.addView(hdr, mp())
                        } else {
                            parent.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                topMargin = dp(ctx, 22); bottomMargin = dp(ctx, 6)
                            })
                        }
                    } else {
                        parent.addView(View(ctx), LinearLayout.LayoutParams(1, dp(ctx, 18)))
                    }
                    parent.addView(card, mp())
                    footerView = if (footer != null) text(ctx, footer, 13f, AppThemeLogic.BRUTAL_INK_2).apply {
                        setPadding(dp(ctx, 4), dp(ctx, 8), dp(ctx, 4), 0)
                    }.also { parent.addView(it) } else null
                }
            }
        }

        /** 加入一列；自動在列與列之間加上主題化分隔線。 */
        fun add(v: View, inset: Int = dp(ctx, 58)): View {
            if (count > 0) card.addView(divider(ctx, inset))
            card.addView(v, mp()); count++
            return v
        }
    }

    fun group(ctx: Context, parent: LinearLayout, header: String? = null, footer: String? = null, info: String? = null) =
        Group(ctx, parent, header, footer, info)

    /** 圓角方形彩色圖示（Apple）／2dp 純黑框直角色塊圖示（粗獷）；瑞士風不使用裝飾圖示泡泡。 */
    fun badge(ctx: Context, icon: Int, tint: Int, size: Int = 30) = FrameLayout(ctx).apply {
        when (theme(ctx)) {
            AppTheme.APPLE -> {
                background = rounded(tint, dpf(ctx, size * 0.24f))
                addView(ImageView(ctx).apply { setImageResource(icon); setColorFilter(Color.WHITE) },
                    FrameLayout.LayoutParams(dp(ctx, (size * 0.62f).toInt()), dp(ctx, (size * 0.62f).toInt()), Gravity.CENTER))
            }
            AppTheme.SWISS -> {
                // 瑞士風極簡純黑方塊（一般 row 不會呼叫 badge）
                background = swissBox(ctx, AppThemeLogic.SWISS_INK, borderDp = 0f)
                addView(ImageView(ctx).apply { setImageResource(icon); setColorFilter(AppThemeLogic.SWISS_BG) },
                    FrameLayout.LayoutParams(dp(ctx, (size * 0.58f).toInt()), dp(ctx, (size * 0.58f).toInt()), Gravity.CENTER))
            }
            AppTheme.BRUTAL -> {
                background = swissBox(ctx, brutalTintColor(ctx, tint), borderDp = 2f, borderColor = AppThemeLogic.BRUTAL_INK)
                addView(ImageView(ctx).apply { setImageResource(icon); setColorFilter(AppThemeLogic.BRUTAL_INK) },
                    FrameLayout.LayoutParams(dp(ctx, (size * 0.60f).toInt()), dp(ctx, (size * 0.60f).toInt()), Gravity.CENTER))
            }
        }
        layoutParams = LinearLayout.LayoutParams(dp(ctx, size), dp(ctx, size))
    }

    class Row(val view: LinearLayout, val title: TextView, val subtitle: TextView, val accessory: FrameLayout)

    /** 一般列：[圖示] 標題／副標 …… [配件]。 */
    fun row(ctx: Context, icon: Int? = null, tint: Int = 0, title: String, subtitle: String? = null,
            accessory: View? = null, chevron: Boolean = false, onClick: (() -> Unit)? = null): Row {
        val th = theme(ctx)
        val v = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, if (th == AppTheme.SWISS) 56 else 52)
            when (th) {
                AppTheme.APPLE -> setPadding(dp(ctx, 16), dp(ctx, 9), dp(ctx, 14), dp(ctx, 9))
                AppTheme.SWISS -> setPadding(0, dp(ctx, 11), 0, dp(ctx, 11))
                AppTheme.BRUTAL -> setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 12), dp(ctx, 11))
            }
        }
        // 瑞士風：無裝飾圖示泡泡；Apple 與粗獷風保留主題化圖示
        if (icon != null && th != AppTheme.SWISS) {
            v.addView(badge(ctx, icon, tint).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(ctx, 12)
            })
        }
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val t = text(ctx, title, if (th == AppTheme.APPLE) 17f else 17.5f, label(ctx), bold = th != AppTheme.APPLE)
        val s = text(ctx, subtitle ?: "", 13f, label2(ctx)).apply { visibility = if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE }
        texts.addView(t); texts.addView(s)
        v.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val acc = FrameLayout(ctx)
        if (accessory != null) acc.addView(accessory)
        v.addView(acc, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(ctx, 8) })
        if (chevron) {
            when (th) {
                AppTheme.APPLE -> v.addView(ImageView(ctx).apply { setImageResource(R.drawable.ic_chevron); setColorFilter(c(ctx, R.color.label_3)) },
                    LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)).apply { marginStart = dp(ctx, 4) })
                AppTheme.SWISS -> v.addView(text(ctx, "→", 18f, AppThemeLogic.SWISS_RED, bold = true).apply {
                    setPadding(dp(ctx, 6), 0, 0, 0)
                })
                AppTheme.BRUTAL -> v.addView(text(ctx, "→", 18f, AppThemeLogic.BRUTAL_INK, bold = true).apply {
                    setPadding(dp(ctx, 6), 0, 0, 0)
                })
            }
        }
        if (onClick != null) { v.background = pressable(ctx, null); v.setOnClickListener { onClick() } }
        return Row(v, t, s, acc)
    }

    fun setSubtitle(r: Row, s: String?, color: Int? = null) {
        val ctx = r.view.context
        r.subtitle.text = s ?: ""; r.subtitle.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
        val resolved = when {
            color == null -> label2(ctx)
            theme(ctx) == AppTheme.SWISS -> swissAccentColor(ctx, color)
            theme(ctx) == AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK
            else -> color
        }
        r.subtitle.setTextColor(resolved)
    }

    /** 右側數值文字。 */
    fun value(ctx: Context, s: String = "") = text(ctx, s, 16f, label2(ctx), bold = theme(ctx) != AppTheme.APPLE).apply {
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(ctx, 180)
    }

    /** 主題化開關。 */
    fun switch(ctx: Context, onChange: (Boolean) -> Unit): Switch = Switch(ctx).apply {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        when (theme(ctx)) {
            AppTheme.APPLE -> {
                thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
                trackTintList = ColorStateList(states, intArrayOf(green(ctx), c(ctx, R.color.switch_off)))
            }
            AppTheme.SWISS -> {
                thumbTintList = ColorStateList(states, intArrayOf(AppThemeLogic.SWISS_INK, AppThemeLogic.SWISS_INK))
                trackTintList = ColorStateList(states, intArrayOf(AppThemeLogic.SWISS_RED, AppThemeLogic.SWISS_TRACK_OFF))
            }
            AppTheme.BRUTAL -> {
                thumbTintList = ColorStateList(states, intArrayOf(AppThemeLogic.BRUTAL_INK, AppThemeLogic.BRUTAL_INK))
                trackTintList = ColorStateList(states, intArrayOf(AppThemeLogic.BRUTAL_LIME, AppThemeLogic.BRUTAL_TRACK_OFF))
            }
        }
        trackTintMode = android.graphics.PorterDuff.Mode.SRC
        setOnCheckedChangeListener { b, on -> if (b.tag != "quiet") onChange(on) }
    }

    /** 不觸發回呼地設定開關狀態。 */
    fun setChecked(sw: Switch, on: Boolean) { sw.tag = "quiet"; sw.isChecked = on; sw.tag = null }

    /** 狀態標籤（Apple 圓膠囊／瑞士 0px 黑白紅方塊／粗獷 2dp 黑框高彩色塊）。 */
    fun pill(ctx: Context, s: String = "", color: Int = green(ctx)) = text(ctx, s, 12.5f, color, bold = true).apply {
        val th = theme(ctx)
        when (th) {
            AppTheme.APPLE -> setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4))
            AppTheme.SWISS -> setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 8), dp(ctx, 4))
            AppTheme.BRUTAL -> setPadding(dp(ctx, 9), dp(ctx, 4), dp(ctx, 9), dp(ctx, 4))
        }
        maxLines = 1
        setPill(this, s, color)
    }

    fun setPill(p: TextView, s: String, color: Int) {
        val ctx = p.context
        when (theme(ctx)) {
            AppTheme.APPLE -> {
                p.text = "● $s"; p.setTextColor(color)
                p.background = rounded(Color.argb(38, Color.red(color), Color.green(color), Color.blue(color)), dpf(ctx, 20f))
            }
            AppTheme.SWISS -> {
                p.text = s
                when (color) {
                    gray(ctx) -> {
                        p.setTextColor(AppThemeLogic.SWISS_INK)
                        p.background = swissBox(ctx, AppThemeLogic.SWISS_BG, borderDp = 1.5f)
                    }
                    red(ctx), orange(ctx) -> {
                        p.setTextColor(Color.WHITE)
                        p.background = swissBox(ctx, AppThemeLogic.SWISS_RED, borderDp = 0f)
                    }
                    else -> {
                        p.setTextColor(AppThemeLogic.SWISS_BG)
                        p.background = swissBox(ctx, AppThemeLogic.SWISS_INK, borderDp = 0f)
                    }
                }
            }
            AppTheme.BRUTAL -> {
                p.text = s
                p.setTextColor(AppThemeLogic.BRUTAL_INK)
                p.background = swissBox(ctx, brutalTintColor(ctx, color), borderDp = 2f, borderColor = AppThemeLogic.BRUTAL_INK)
            }
        }
    }

    /** 主要按鈕（全寬）。 */
    fun primaryButton(ctx: Context, s: String, color: Int = blue(ctx), onClick: () -> Unit) = text(ctx, s, 17f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER; minHeight = dp(ctx, 52)
        when (theme(ctx)) {
            AppTheme.APPLE -> {
                setTextColor(Color.WHITE)
                background = pressable(ctx, rounded(color, dpf(ctx, 12f)), dpf(ctx, 12f))
            }
            AppTheme.SWISS -> {
                val fill = if (color == red(ctx)) AppThemeLogic.SWISS_RED else AppThemeLogic.SWISS_INK
                setTextColor(AppThemeLogic.SWISS_BG)
                background = pressable(ctx, swissBox(ctx, fill, borderDp = 2f, borderColor = AppThemeLogic.SWISS_INK))
            }
            AppTheme.BRUTAL -> {
                val fill = if (color == red(ctx)) AppThemeLogic.BRUTAL_PINK else AppThemeLogic.BRUTAL_LIME
                setTextColor(AppThemeLogic.BRUTAL_INK)
                background = pressable(ctx, brutalBox(ctx, fill, borderDp = 2.5f, shadowDp = 4f))
            }
        }
        setOnClickListener { onClick() }
        layoutParams = mp().apply { topMargin = dp(ctx, 20) }
    }

    /** 次要按鈕。 */
    fun tintedButton(ctx: Context, s: String, color: Int = blue(ctx), onClick: () -> Unit) = text(ctx, s, 15.5f, color, bold = true).apply {
        gravity = Gravity.CENTER; minHeight = dp(ctx, 44)
        setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0)
        when (theme(ctx)) {
            AppTheme.APPLE -> {
                setTextColor(color)
                background = pressable(ctx, rounded(Color.argb(36, Color.red(color), Color.green(color), Color.blue(color)), dpf(ctx, 10f)), dpf(ctx, 10f))
            }
            AppTheme.SWISS -> {
                val isRed = color == red(ctx)
                setTextColor(if (isRed) AppThemeLogic.SWISS_RED else AppThemeLogic.SWISS_INK)
                background = pressable(ctx, swissBox(ctx, AppThemeLogic.SWISS_BG, borderDp = 1.5f, borderColor = if (isRed) AppThemeLogic.SWISS_RED else AppThemeLogic.SWISS_INK))
            }
            AppTheme.BRUTAL -> {
                setTextColor(AppThemeLogic.BRUTAL_INK)
                val fill = if (color == red(ctx)) AppThemeLogic.BRUTAL_PINK else AppThemeLogic.BRUTAL_YELLOW
                background = pressable(ctx, brutalBox(ctx, fill, borderDp = 2.5f, shadowDp = 3f))
            }
        }
        setOnClickListener { onClick() }
    }

    /** 分組內的動作列（例如「立即靜音」「解除連結」）。 */
    fun actionRow(ctx: Context, s: String, color: Int = blue(ctx), icon: Int? = null, onClick: () -> Unit): Row {
        val th = theme(ctx)
        val r = row(ctx, icon, color, s, chevron = th != AppTheme.APPLE, onClick = onClick)
        when (th) {
            AppTheme.APPLE -> r.title.setTextColor(color)
            AppTheme.SWISS -> r.title.setTextColor(if (color == red(ctx)) AppThemeLogic.SWISS_RED else AppThemeLogic.SWISS_INK)
            AppTheme.BRUTAL -> r.title.setTextColor(AppThemeLogic.BRUTAL_INK)
        }
        return r
    }

    /** 分組內的輸入框。 */
    fun field(ctx: Context, hint: String) = EditText(ctx).apply {
        this.hint = hint; setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setTextColor(label(ctx))
        minHeight = dp(ctx, 50)
        when (theme(ctx)) {
            AppTheme.APPLE -> {
                background = null
                setHintTextColor(c(ctx, R.color.label_3))
                setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
            }
            AppTheme.SWISS -> {
                background = swissBox(ctx, Color.WHITE, borderDp = 1.5f)
                setHintTextColor(0x88101010.toInt())
                setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            }
            AppTheme.BRUTAL -> {
                background = swissBox(ctx, AppThemeLogic.BRUTAL_BG, borderDp = 2f, borderColor = AppThemeLogic.BRUTAL_INK)
                setHintTextColor(0x88111111.toInt())
                setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            }
        }
    }

    /** 分段控制（依主題切換：Apple 膠囊／瑞士 0px 黑框／粗獷硬陰影鍵帽）。 */
    fun <T> segmented(ctx: Context, opts: List<Pair<T, String>>, current: T, pick: (T) -> Unit): LinearLayout {
        val th = theme(ctx)
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            when (th) {
                AppTheme.APPLE -> {
                    background = rounded(c(ctx, R.color.fill), dpf(ctx, 9f))
                    setPadding(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2))
                }
                AppTheme.SWISS -> {
                    background = swissBox(ctx, AppThemeLogic.SWISS_BG, borderDp = 1.5f)
                    val b = maxOf(1, dpf(ctx, 1.5f).toInt())
                    setPadding(b, b, b, b)
                }
                AppTheme.BRUTAL -> {
                    background = null
                }
            }
        }
        val items = opts.map { (v, label) ->
            text(ctx, label, 14f, label(ctx), bold = true).apply {
                gravity = Gravity.CENTER; minHeight = dp(ctx, if (th == AppTheme.APPLE) 32 else 38); tag = v
            }
        }
        fun mark(sel: T) = items.forEach {
            val on = it.tag == sel
            when (th) {
                AppTheme.APPLE -> {
                    it.setTextColor(label(ctx))
                    it.background = if (on) rounded(c(ctx, R.color.surface_seg), dpf(ctx, 7f)) else null
                }
                AppTheme.SWISS -> {
                    it.setTextColor(if (on) AppThemeLogic.SWISS_BG else AppThemeLogic.SWISS_INK)
                    it.setBackgroundColor(if (on) AppThemeLogic.SWISS_INK else AppThemeLogic.SWISS_BG)
                }
                AppTheme.BRUTAL -> {
                    it.setTextColor(AppThemeLogic.BRUTAL_INK)
                    it.background = brutalBox(ctx, if (on) AppThemeLogic.BRUTAL_LIME else AppThemeLogic.BRUTAL_BG,
                        borderDp = 2f, shadowDp = if (on) 2f else 3f)
                }
            }
        }
        items.forEachIndexed { idx, item ->
            if (th == AppTheme.SWISS && idx > 0) {
                bar.addView(View(ctx).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
                    LinearLayout.LayoutParams(maxOf(1, dp(ctx, 1)), ViewGroup.LayoutParams.MATCH_PARENT))
            }
            @Suppress("UNCHECKED_CAST")
            item.setOnClickListener { val v = item.tag as T; mark(v); pick(v) }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (th == AppTheme.BRUTAL && idx > 0) marginStart = dp(ctx, 6)
            }
            bar.addView(item, lp)
        }
        mark(current)
        return bar
    }

    /** 包一層內距（放在分組卡片內）。 */
    fun padded(ctx: Context, v: View, h: Int = 16, vert: Int = 12) = FrameLayout(ctx).apply {
        val hh = if (theme(ctx) == AppTheme.SWISS) 0 else dp(ctx, h)
        setPadding(hh, dp(ctx, vert), hh, dp(ctx, vert)); addView(v)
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
