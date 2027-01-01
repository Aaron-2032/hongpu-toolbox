package com.hongpu.autosilent.features.scrollguard

import android.annotation.SuppressLint
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.hongpu.autosilent.core.Ui
import java.util.Locale

/**
 * 跑馬燈＋三種互動阻擋全螢幕懸浮層（App 外部畫面，高對比深色半透明遮罩攔截底層觸控）。
 * - 模式 1：長按不放（10 / 20 / 30 秒遞增，放開即歸零）
 * - 模式 2：手打清醒句（禁止貼上、Window 可聚焦並自動彈鍵盤、可選續看 3 或 5 分鐘）
 * - 模式 3：心算挑戰（連答 3 題，內建 0-9 鍵盤不彈系統鍵盤，答錯歸零換題）
 */
object ScrollGuardOverlay {
    private val main = Handler(Looper.getMainLooper())
    private var rootView: View? = null
    private var marqueeView: MarqueeStripView? = null
    private var wm: WindowManager? = null
    private var holdTick: Runnable? = null

    val isShowing: Boolean get() = rootView != null

    fun show(
        ctx: Context,
        type: ActiveBlockType,
        marqueeText: String,
        phraseText: String,
        holdSeconds: Int,
        holdRound: Int,
        preview: Boolean,
        cooldownNotice: String? = null,
        nightMode: Boolean = false,
        onUnlock: (grantMinutes: Int?) -> Unit,
        onStopToHome: () -> Unit,
    ) {
        main.post {
            dismissInternal()
            val isA11y = ctx is AccessibilityService
            val uiCtx = if (isA11y) ctx else ctx.applicationContext
            val app = ctx.applicationContext
            val built = buildOverlayComponents(
                uiCtx = uiCtx,
                app = app,
                type = type,
                marqueeText = marqueeText,
                phraseText = phraseText,
                holdSeconds = holdSeconds,
                holdRound = holdRound,
                preview = preview,
                cooldownNotice = cooldownNotice,
                nightMode = nightMode,
                onUnlock = { mins ->
                    dismissInternal()
                    if (preview) {
                        val msg = when {
                            type == ActiveBlockType.MATH -> "Preview math passed!"
                            mins != null -> "Preview unlocked (+$mins min)"
                            else -> "Preview unlocked"
                        }
                        Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()
                    } else {
                        onUnlock(mins)
                    }
                },
                onStopToHome = {
                    dismissInternal()
                    if (preview) Toast.makeText(app, "Preview closed", Toast.LENGTH_SHORT).show()
                    else onStopToHome()
                },
            )
            val container = built.container
            val strip = built.strip
            val focusTarget = built.focusTarget
            marqueeView = strip

            // 關鍵：模式 2（手打清醒句）不可設 FLAG_NOT_FOCUSABLE，並加 SOFT_INPUT_ADJUST_RESIZE
            val flags = if (type == ActiveBlockType.PHRASE) {
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            } else {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
            fun makeLp(windowType: Int) = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                windowType,
                flags,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= 28) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                if (type == ActiveBlockType.PHRASE) {
                    softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                }
            }

            // 由 AccessibilityService 觸發時優先用 TYPE_ACCESSIBILITY_OVERLAY（層級高於全螢幕遊戲與 Game Booster），
            // 失敗再 fallback 到 applicationContext 的 TYPE_APPLICATION_OVERLAY。
            var added = false
            if (isA11y) {
                val svcWm = ctx.getSystemService(WindowManager::class.java)
                if (svcWm != null) {
                    try {
                        svcWm.addView(container, makeLp(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY))
                        wm = svcWm
                        added = true
                    } catch (_: Exception) {}
                }
            }
            if (!added && Settings.canDrawOverlays(app)) {
                val appWm = app.getSystemService(WindowManager::class.java)
                if (appWm != null) {
                    try {
                        appWm.addView(container, makeLp(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY))
                        wm = appWm
                        added = true
                    } catch (_: Exception) {}
                }
            }

            if (added) {
                rootView = container
                strip.start()
                focusTarget?.let { et ->
                    et.postDelayed({
                        et.requestFocus()
                        try {
                            app.getSystemService(InputMethodManager::class.java)
                                ?.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
                        } catch (_: Exception) {}
                    }, 180)
                }
            } else {
                dismissInternal()
            }
        }
    }

    internal fun buildConfirmView(
        c: Context,
        app: GuardApp,
        onContinue: () -> Unit = {},
        onBackHome: () -> Unit = {},
    ): View {
        val dm = c.resources.displayMetrics
        val landscape = dm.widthPixels > dm.heightPixels
        val container = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(245, 16, 16, 20))
            isClickable = true
            isFocusable = true
        }
        val scroll = ScrollView(c).apply { isFillViewport = true }
        val wrap = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(
                Ui.dp(c, if (landscape) 24 else 20),
                Ui.dp(c, if (landscape) 12 else 48),
                Ui.dp(c, if (landscape) 24 else 20),
                Ui.dp(c, if (landscape) 12 else 24),
            )
        }
        val card = cardBox(c).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(c, 20), Ui.dp(c, if (landscape) 16 else 40), Ui.dp(c, 20), Ui.dp(c, if (landscape) 16 else 40))
        }
        card.addView(badge(c, app.englishLabel, Color.rgb(255, 232, 102)))

        // 使用者指定的原文；在逗號後分成兩行顯示，兩行合起來與原文完全一致
        val q = OpenConfirmEngine.QUESTION
        val cut = q.indexOf('，') + 1
        val lines = listOf(q.substring(0, cut), q.substring(cut)).map { part ->
            label(c, part, if (landscape) 30f else 38f, Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 6))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }
        val question = object : LinearLayout(c) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
                if (available > 0) {
                    val basePx = TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_SP, if (landscape) 30f else 38f, resources.displayMetrics,
                    )
                    val paint = lines[0].paint
                    val previous = paint.textSize
                    paint.textSize = basePx
                    var widest = 0f
                    for (i in lines.indices) {
                        val width = paint.measureText(if (i == 0) q.substring(0, cut) else q.substring(cut))
                        if (width > widest) widest = width
                    }
                    paint.textSize = previous
                    val size = if (widest > available) basePx * (available - 2).coerceAtLeast(1) / widest else basePx
                    lines.forEach { line ->
                        if (kotlin.math.abs(line.textSize - size) > 0.5f) line.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
                    }
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            contentDescription = q
            setPadding(0, Ui.dp(c, if (landscape) 12 else 28), 0, 0)
        }
        lines.forEach {
            question.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        card.setPadding(Ui.dp(c, 14), Ui.dp(c, if (landscape) 16 else 40), Ui.dp(c, 14), Ui.dp(c, if (landscape) 16 else 40))
        card.addView(question, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        wrap.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val continueBtn = label(c, OpenConfirmEngine.CONTINUE, 18f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(44, 44, 52), Ui.dpf(c, 16f), stroke = Ui.dp(c, 1), strokeColor = Color.rgb(90, 90, 102))
            setOnClickListener { onContinue() }
        }
        val homeBtn = label(c, OpenConfirmEngine.BACK_HOME, 18f, Color.rgb(17, 17, 17), bold = true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(52, 211, 153), Ui.dpf(c, 16f))
            setOnClickListener { onBackHome() }
        }
        val buttons = LinearLayout(c).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        }
        val bh = Ui.dp(c, if (landscape) 46 else 56)
        buttons.setPadding(Ui.dp(c, 20), Ui.dp(c, 8), Ui.dp(c, 20), Ui.dp(c, if (landscape) 12 else 32))
        if (landscape) {
            buttons.addView(continueBtn, LinearLayout.LayoutParams(0, bh, 1f).apply { marginEnd = Ui.dp(c, 10) })
            buttons.addView(homeBtn, LinearLayout.LayoutParams(0, bh, 1f))
        } else {
            buttons.addView(homeBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bh).apply { bottomMargin = Ui.dp(c, 12) })
            buttons.addView(continueBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bh))
        }
        scroll.addView(wrap)
        container.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        container.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return container
    }

    /** 開啟前確認：與互動阻擋共用同一個覆蓋層視窗，不會疊兩層。 */
    fun showConfirm(
        ctx: AccessibilityService,
        app: GuardApp,
        onContinue: () -> Unit,
        onBackHome: () -> Unit,
        onFailed: () -> Unit,
    ) {
        main.post {
            dismissInternal()
            var handled = false
            lateinit var view: View
            fun act(cb: () -> Unit) {
                if (handled || rootView !== view) return
                handled = true
                dismissInternal()
                cb()
            }
            view = buildConfirmView(
                ctx,
                app,
                onContinue = { act(onContinue) },
                onBackHome = { act(onBackHome) },
            )
            fun lp(type: Int) = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= 28) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            var added = false
            val svcWm = ctx.getSystemService(WindowManager::class.java)
            if (svcWm != null) {
                try {
                    svcWm.addView(view, lp(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY))
                    wm = svcWm
                    added = true
                } catch (_: Exception) {}
            }
            val application = ctx.applicationContext
            if (!added && Settings.canDrawOverlays(application)) {
                val appWm = application.getSystemService(WindowManager::class.java)
                if (appWm != null) {
                    try {
                        appWm.addView(view, lp(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY))
                        wm = appWm
                        added = true
                    } catch (_: Exception) {}
                }
            }
            if (added) rootView = view else onFailed()
        }
    }

    fun dismiss() {
        main.post { dismissInternal() }
    }

    private fun dismissInternal() {
        holdTick?.let { main.removeCallbacks(it) }
        holdTick = null
        marqueeView?.stop()
        marqueeView = null
        rootView?.let { v ->
            try { wm?.removeViewImmediate(v) } catch (_: Exception) {}
        }
        rootView = null
    }

    private data class BuiltOverlay(
        val container: LinearLayout,
        val strip: MarqueeStripView,
        val focusTarget: EditText?,
    )

    internal fun buildViewForTest(
        ctx: Context,
        type: ActiveBlockType,
        marqueeText: String,
        phraseText: String = ScrollGuardConfig.DEFAULT_PHRASE,
        holdSeconds: Int = 10,
        holdRound: Int = 1,
        preview: Boolean = false,
        cooldownNotice: String? = null,
        nightMode: Boolean = false,
    ): View = buildOverlayComponents(
        uiCtx = ctx,
        app = ctx,
        type = type,
        marqueeText = marqueeText,
        phraseText = phraseText,
        holdSeconds = holdSeconds,
        holdRound = holdRound,
        preview = preview,
        cooldownNotice = cooldownNotice,
        nightMode = nightMode,
        onUnlock = {},
        onStopToHome = {},
    ).container

    private fun buildOverlayComponents(
        uiCtx: Context,
        app: Context,
        type: ActiveBlockType,
        marqueeText: String,
        phraseText: String,
        holdSeconds: Int,
        holdRound: Int,
        preview: Boolean,
        cooldownNotice: String?,
        nightMode: Boolean = false,
        onUnlock: (grantMinutes: Int?) -> Unit,
        onStopToHome: () -> Unit,
    ): BuiltOverlay {
        val dm = uiCtx.resources.displayMetrics
        val landscape = dm.widthPixels > dm.heightPixels

        val container = LinearLayout(uiCtx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(232, 16, 16, 20))
            isClickable = true
            isFocusable = true
        }

        // 頂部持續捲動跑馬燈橫幅（橫向全螢幕遊戲自動縮減上下留白）
        val strip = MarqueeStripView(uiCtx, marqueeText).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(uiCtx, if (landscape) 44 else 56),
            ).apply {
                topMargin = Ui.dp(uiCtx, if (landscape) 8 else 36)
            }
        }
        container.addView(strip)

        if (preview) {
            container.addView(label(app, "Preview Mode (stats not recorded, won't go Home)", 12.5f, Color.rgb(255, 232, 102), bold = true).apply {
                gravity = Gravity.CENTER; setPadding(Ui.dp(app, 16), Ui.dp(app, 8), Ui.dp(app, 16), 0)
            })
        } else if (!cooldownNotice.isNullOrBlank()) {
            val badgeBg = GradientDrawable().apply {
                setColor(Color.argb(220, 180, 52, 40))
                cornerRadius = Ui.dpf(app, 14f)
            }
            val noticeView = label(app, cooldownNotice, 13f, Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                background = badgeBg
                setPadding(Ui.dp(app, 14), Ui.dp(app, 6), Ui.dp(app, 14), Ui.dp(app, 6))
            }
            container.addView(noticeView, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = Ui.dp(app, if (landscape) 6 else 12)
            })
        }

        // 中間互動解鎖區（放進 ScrollView，避免鍵盤彈出時小螢幕被裁切）
        val centerScroll = ScrollView(app).apply { isFillViewport = true }
        val centerWrap = LinearLayout(uiCtx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(
                Ui.dp(uiCtx, if (landscape) 24 else 20),
                Ui.dp(uiCtx, if (landscape) 8 else 16),
                Ui.dp(uiCtx, if (landscape) 24 else 20),
                Ui.dp(uiCtx, if (landscape) 8 else 16),
            )
        }
        var focusTarget: EditText? = null
        val card = when (type) {
            ActiveBlockType.HOLD -> buildHoldCard(app, holdSeconds, holdRound) { onUnlock(null) }
            ActiveBlockType.PHRASE -> buildPhraseCard(app, phraseText, nightMode, onInputCreated = { focusTarget = it }) { mins -> onUnlock(mins) }
            ActiveBlockType.MATH -> buildMathCard(app) { onUnlock(null) }
        }
        centerWrap.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        centerScroll.addView(centerWrap)
        container.addView(centerScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // 底部常駐一鍵出口
        val stopBtn = label(app, if (preview) "Close Preview" else if (nightMode) NightGuardLogic.STOP_BUTTON_TEXT else "Stop & Go Home", 18f, Color.rgb(17, 17, 17), bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = Ui.dp(app, 56)
            background = rounded(Color.rgb(52, 211, 153), Ui.dpf(app, 16f))
            setOnClickListener { onStopToHome() }
        }
        container.addView(stopBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(app, if (landscape) 46 else 56)).apply {
            marginStart = Ui.dp(app, 20); marginEnd = Ui.dp(app, 20)
            topMargin = Ui.dp(app, if (landscape) 6 else 8); bottomMargin = Ui.dp(app, if (landscape) 12 else 32)
        })
        return BuiltOverlay(container, strip, focusTarget)
    }

    // ---------- 模式 1：長按不放（遞增秒數） ----------

    @SuppressLint("ClickableViewAccessibility")
    private fun buildHoldCard(c: Context, seconds: Int, round: Int, onPass: () -> Unit): LinearLayout {
        val card = cardBox(c)
        card.addView(badge(c, "MODE 1 / HOLD TO UNLOCK", Color.rgb(255, 159, 10)))
        card.addView(label(c, "Round $round · Hold for ${seconds}s", 22f, Color.WHITE, bold = true).apply {
            setPadding(0, Ui.dp(c, 12), 0, Ui.dp(c, 4))
        })
        card.addView(label(c, "Releasing early resets the timer", 14f, Color.rgb(180, 180, 190)))

        val bar = ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progress = 0
        }
        card.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 18)).apply {
            topMargin = Ui.dp(c, 18); bottomMargin = Ui.dp(c, 8)
        })
        val remainTv = label(c, "Hold the button below for $seconds.0s", 16f, Color.rgb(255, 232, 102), bold = true).apply {
            gravity = Gravity.CENTER
        }
        card.addView(remainTv)

        val btn = label(c, "Hold Here (${seconds}s)", 19f, Color.rgb(17, 17, 17), bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = Ui.dp(c, 64)
            background = rounded(Color.rgb(255, 232, 102), Ui.dpf(c, 16f))
        }
        val totalMs = seconds * 1000L
        var downAt = 0L
        var pressing = false
        val tick = object : Runnable {
            override fun run() {
                if (!pressing) return
                val elapsed = SystemClock.uptimeMillis() - downAt
                if (elapsed >= totalMs) {
                    pressing = false
                    bar.progress = 1000
                    remainTv.text = "Unlocked"
                    onPass()
                    return
                }
                bar.progress = ((elapsed * 1000L) / totalMs).toInt().coerceIn(0, 1000)
                val leftSec = (totalMs - elapsed) / 1000.0
                remainTv.text = String.format(Locale.US, "Keep holding… %.1fs left", leftSec)
                main.postDelayed(this, 50)
            }
        }
        holdTick = tick
        btn.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressing = true
                    downAt = SystemClock.uptimeMillis()
                    v.background = rounded(Color.rgb(255, 159, 10), Ui.dpf(c, 16f))
                    main.removeCallbacks(tick)
                    main.post(tick)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (pressing) {
                        pressing = false
                        main.removeCallbacks(tick)
                        bar.progress = 0
                        remainTv.text = "Released! Timer reset — hold for ${seconds}s"
                        v.background = rounded(Color.rgb(255, 232, 102), Ui.dpf(c, 16f))
                    }
                    true
                }
                else -> false
            }
        }
        card.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 64)).apply {
            topMargin = Ui.dp(c, 16)
        })
        return card
    }

    // ---------- 模式 2：手打清醒句（禁貼上＋選 3 或 5 分鐘） ----------

    private fun buildPhraseCard(
        c: Context,
        targetPhrase: String,
        nightMode: Boolean = false,
        onInputCreated: (EditText) -> Unit,
        onPass: (grantMinutes: Int) -> Unit,
    ): LinearLayout {
        val card = cardBox(c)
        card.addView(badge(c, "MODE 2 / WAKE-UP PHRASE", Color.rgb(112, 184, 255)))
        card.addView(label(c, "Type the phrase below character by character:", 15f, Color.rgb(200, 200, 210)).apply {
            setPadding(0, Ui.dp(c, 12), 0, Ui.dp(c, 6))
        })
        card.addView(label(c, targetPhrase, 20f, Color.rgb(255, 232, 102), bold = true).apply {
            background = rounded(Color.rgb(40, 40, 48), Ui.dpf(c, 10f))
            setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10))
        })

        val warnTv = label(c, "Paste is disabled — type manually", 13f, Color.rgb(175, 175, 185)).apply {
            setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 6))
        }
        card.addView(warnTv)

        val input = NoPasteEditText(c) {
            warnTv.text = "Paste disabled! Please type manually"
            warnTv.setTextColor(Color.rgb(255, 95, 86))
        }.apply {
            hint = "Type the phrase here…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(140, 140, 150))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            background = rounded(Color.rgb(44, 44, 52), Ui.dpf(c, 12f), stroke = Ui.dp(c, 1), strokeColor = Color.rgb(112, 184, 255))
            setPadding(Ui.dp(c, 14), Ui.dp(c, 12), Ui.dp(c, 14), Ui.dp(c, 12))
            isSingleLine = true
        }
        onInputCreated(input)
        card.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 續看時間選擇：3 分鐘 / 5 分鐘
        var chosenMins = 3
        val choiceRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val opt3 = label(c, "+3 min", 14.5f, Color.rgb(17, 17, 17), bold = true).apply { gravity = Gravity.CENTER; minHeight = Ui.dp(c, 42) }
        val opt5 = label(c, "+5 min", 14.5f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; minHeight = Ui.dp(c, 42) }
        fun styleOpts() {
            opt3.background = rounded(if (chosenMins == 3) Color.rgb(112, 184, 255) else Color.rgb(50, 50, 58), Ui.dpf(c, 10f))
            opt3.setTextColor(if (chosenMins == 3) Color.rgb(17, 17, 17) else Color.WHITE)
            opt5.background = rounded(if (chosenMins == 5) Color.rgb(112, 184, 255) else Color.rgb(50, 50, 58), Ui.dpf(c, 10f))
            opt5.setTextColor(if (chosenMins == 5) Color.rgb(17, 17, 17) else Color.WHITE)
        }
        opt3.setOnClickListener { chosenMins = 3; styleOpts() }
        opt5.setOnClickListener { chosenMins = 5; styleOpts() }
        styleOpts()
        choiceRow.addView(opt3, LinearLayout.LayoutParams(0, Ui.dp(c, 42), 1f).apply { marginEnd = Ui.dp(c, 8) })
        choiceRow.addView(opt5, LinearLayout.LayoutParams(0, Ui.dp(c, 42), 1f))
        // 半夜防滑固定給 5 分鐘，不顯示 +3 / +5 分鐘選擇
        if (!nightMode) {
            card.addView(choiceRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(c, 12)
            })
        }

        val unlockBtn = label(c, "Confirm & Unlock", 17f, Color.rgb(17, 17, 17), bold = true).apply {
            gravity = Gravity.CENTER; minHeight = Ui.dp(c, 50)
            background = rounded(Color.rgb(90, 90, 100), Ui.dpf(c, 12f))
            isEnabled = false
        }
        var lastGood = ""
        var reverting = false
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(e: Editable?) {
                if (reverting) return
                val now = e?.toString().orEmpty()
                if (AntiPasteLogic.isSuspectedPaste(lastGood, now)) {
                    reverting = true
                    input.setText(lastGood)
                    input.setSelection(lastGood.length)
                    reverting = false
                    warnTv.text = "Paste detected! Please type manually"
                    warnTv.setTextColor(Color.rgb(255, 95, 86))
                    return
                }
                lastGood = now
                val matched = now.trim() == targetPhrase.trim()
                unlockBtn.isEnabled = matched
                unlockBtn.background = rounded(if (matched) Color.rgb(255, 232, 102) else Color.rgb(90, 90, 100), Ui.dpf(c, 12f))
                if (matched) {
                    warnTv.text = "Matched! Tap below to unlock"
                    warnTv.setTextColor(Color.rgb(52, 211, 153))
                }
            }
        })
        unlockBtn.setOnClickListener {
            if (input.text.toString().trim() == targetPhrase.trim()) onPass(chosenMins)
        }
        card.addView(unlockBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 50)).apply {
            topMargin = Ui.dp(c, 12)
        })
        return card
    }

    // ---------- 模式 3：心算挑戰（連答 3 題，內建數字鍵盤） ----------

    private fun buildMathCard(c: Context, onPass: () -> Unit): LinearLayout {
        val card = cardBox(c)
        var streak = 0
        var problem = MathChallengeLogic.generate()
        var typed = ""

        val headerRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        headerRow.addView(badge(c, "MODE 3 / MENTAL MATH", Color.rgb(223, 200, 255)))
        val progressTv = label(c, "Solved 0 / ${MathChallengeLogic.REQUIRED_STREAK}", 15f, Color.rgb(255, 232, 102), bold = true).apply {
            gravity = Gravity.END
        }
        headerRow.addView(progressTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(headerRow)

        val eqTv = label(c, problem.display(), 34f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER; setPadding(0, Ui.dp(c, 14), 0, Ui.dp(c, 6))
        }
        card.addView(eqTv)

        val ansTv = label(c, " ", 28f, Color.rgb(255, 232, 102), bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = Ui.dp(c, 48)
            background = rounded(Color.rgb(42, 42, 50), Ui.dpf(c, 12f), stroke = Ui.dp(c, 1), strokeColor = Color.rgb(120, 120, 135))
        }
        card.addView(ansTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 48)))

        val msgTv = label(c, "Solve 3 in a row to unlock · Mistakes reset", 13f, Color.rgb(180, 180, 190)).apply {
            gravity = Gravity.CENTER; setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 10))
        }
        card.addView(msgTv)

        fun refresh() {
            progressTv.text = "Solved $streak / ${MathChallengeLogic.REQUIRED_STREAK}"
            eqTv.text = problem.display()
            ansTv.text = typed.ifEmpty { " " }
        }

        fun submit() {
            if (typed.isEmpty()) return
            if (MathChallengeLogic.isCorrect(problem, typed)) {
                streak++
                if (streak >= MathChallengeLogic.REQUIRED_STREAK) {
                    onPass(); return
                }
                msgTv.text = "Correct! Keep going ($streak / ${MathChallengeLogic.REQUIRED_STREAK})"
                msgTv.setTextColor(Color.rgb(52, 211, 153))
            } else {
                streak = 0
                msgTv.text = "Wrong (answer: ${problem.answer}) · Streak reset"
                msgTv.setTextColor(Color.rgb(255, 95, 86))
            }
            typed = ""
            problem = MathChallengeLogic.generate()
            refresh()
        }

        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("⌫", "0", "OK"),
        )
        for (r in rows) {
            val line = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in r) {
                val isOk = k == "OK"
                val isDel = k == "⌫"
                val keyBtn = label(c, k, if (isOk) 17f else 21f, if (isOk) Color.rgb(17, 17, 17) else Color.WHITE, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = rounded(
                        when {
                            isOk -> Color.rgb(255, 232, 102)
                            isDel -> Color.rgb(75, 50, 56)
                            else -> Color.rgb(56, 56, 66)
                        },
                        Ui.dpf(c, 12f),
                    )
                    setOnClickListener {
                        when (k) {
                            "⌫" -> { if (typed.isNotEmpty()) typed = typed.dropLast(1); refresh() }
                            "OK" -> submit()
                            else -> { if (typed.length < 4) { typed += k; refresh() } }
                        }
                    }
                }
                line.addView(keyBtn, LinearLayout.LayoutParams(0, Ui.dp(c, 50), 1f).apply {
                    marginStart = Ui.dp(c, 4); marginEnd = Ui.dp(c, 4)
                })
            }
            card.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(c, 8)
            })
        }
        return card
    }

    // ---------- 元件小幫手 ----------

    private fun cardBox(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Color.rgb(28, 28, 34), Ui.dpf(c, 20f), stroke = Ui.dp(c, 2), strokeColor = Color.rgb(72, 72, 84))
        setPadding(Ui.dp(c, 20), Ui.dp(c, 18), Ui.dp(c, 20), Ui.dp(c, 18))
    }

    private fun badge(c: Context, text: String, color: Int) = label(c, text, 12.5f, Color.rgb(17, 17, 17), bold = true).apply {
        background = rounded(color, Ui.dpf(c, 8f))
        setPadding(Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 4))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun label(c: Context, text: CharSequence, sp: Float, color: Int, bold: Boolean = false) = TextView(c).apply {
        this.text = text; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    /** 封鎖系統剪貼簿貼上選單與長按選單的 EditText。 */
    private class NoPasteEditText(ctx: Context, private val onBlockedPaste: () -> Unit) : EditText(ctx) {
        init {
            isLongClickable = false
            setTextIsSelectable(false)
            customSelectionActionModeCallback = object : ActionMode.Callback {
                override fun onCreateActionMode(mode: ActionMode?, menu: Menu?) = false
                override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?) = false
                override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?) = false
                override fun onDestroyActionMode(mode: ActionMode?) {}
            }
        }

        override fun onTextContextMenuItem(id: Int): Boolean {
            if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
                onBlockedPaste()
                return true
            }
            return super.onTextContextMenuItem(id)
        }
    }

    /** 頂部持續從右往左捲動的高對比跑馬燈橫幅。 */
    private class MarqueeStripView(ctx: Context, rawText: String) : View(ctx) {
        private val text = rawText.ifBlank { ScrollGuardConfig.DEFAULT_MARQUEE }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(17, 17, 17)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f, ctx.resources.displayMetrics)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        private val bgPaint = Paint().apply { color = Color.rgb(255, 232, 102) }
        private val borderPaint = Paint().apply { color = Color.rgb(225, 37, 27) }
        private val gapPx = Ui.dpf(ctx, 84f)
        private val speedPxPerSec = Ui.dpf(ctx, 95f)
        private var offset = 0f
        private var lastFrameMs = 0L
        private var running = false

        private val step = object : Runnable {
            override fun run() {
                if (!running) return
                val now = SystemClock.uptimeMillis()
                val dt = if (lastFrameMs == 0L) 16L else (now - lastFrameMs).coerceIn(0L, 64L)
                lastFrameMs = now
                val span = paint.measureText(text) + gapPx
                if (span > 0f) {
                    offset = (offset + speedPxPerSec * dt / 1000f) % span
                }
                invalidate()
                postDelayed(this, 16)
            }
        }

        fun start() {
            if (running) return
            running = true
            lastFrameMs = SystemClock.uptimeMillis()
            post(step)
        }

        fun stop() {
            running = false
            removeCallbacks(step)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, h, bgPaint)
            val bar = Ui.dpf(context, 4f)
            canvas.drawRect(0f, 0f, w, bar, borderPaint)
            canvas.drawRect(0f, h - bar, w, h, borderPaint)
            val span = paint.measureText(text) + gapPx
            if (span <= 0f) return
            val fm = paint.fontMetrics
            val baseline = h / 2f - (fm.ascent + fm.descent) / 2f
            var x = -offset
            while (x < w) {
                canvas.drawText(text, x, baseline, paint)
                x += span
            }
        }
    }
}
