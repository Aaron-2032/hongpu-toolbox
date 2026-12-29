package com.hongpu.autosilent.features.scrollguard

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.media.AudioManager
import android.os.Build
import com.hongpu.autosilent.features.linerpa.LineRpaAccessibilityService
import java.util.Calendar
import com.hongpu.autosilent.features.bankmode.BankMode
import java.lang.ref.WeakReference

/**
 * 掛在既有 LineRpaAccessibilityService 裡的「防無意識滑動」執行引擎。
 * 不另外建立第二個無障礙服務；支援各 App 獨立「開啟就跳出」或「使用滿 N 分鐘後跳出」。
 */
object ScrollGuardRuntime {
    private val main = Handler(Looper.getMainLooper())
    private var serviceRef: WeakReference<AccessibilityService>? = null
    private var engine = ScrollGuardEngine()
    private var screenReceiver: BroadcastReceiver? = null
    private var lastClassName: String? = null
    private var lastPackageName: String? = null
    @Volatile var lastDetectedPackage: String? = null
        private set
    @Volatile var lastEventAtMs: Long = 0L
        private set
    private var activeBlockType: ActiveBlockType? = null
    private var nightEngine = NightGuardEngine()
    /** 目前顯示中的覆蓋層是否為半夜模式樣式（Go to Sleep、不顯示 +3/+5）。 */
    private var overlayNight = false
    private var tickerRunning = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            val svc = serviceRef?.get()
            if (svc == null) { tickerRunning = false; return }
            step(svc)
            if (ScrollGuardPrefs.load(svc).enabled || engine.hasAnyActiveSession() || engine.blocking) {
                main.postDelayed(this, 1000L)
            } else {
                tickerRunning = false
            }
        }
    }

    fun onServiceConnected(svc: AccessibilityService) {
        serviceRef = WeakReference(svc)
        engine = ScrollGuardEngine(
            initialHoldStage = ScrollGuardPrefs.holdStage(svc),
            initialDayKey = ScrollGuardPrefs.todayKey(),
            initialCooldownUntil = ScrollGuardPrefs.loadCooldowns(svc),
        )
        nightEngine = NightGuardEngine(ScrollGuardPrefs.nightNextAllowed(svc))
        registerScreenReceiver(svc)
        ensureTicker()
    }

    fun onServiceDisconnected() {
        stop()
        serviceRef = null
    }

    fun stop() {
        main.removeCallbacks(tickRunnable)
        tickerRunning = false
        ScrollGuardOverlay.dismiss()
        activeBlockType = null
        overlayNight = false
        engine.resetAll()
        unregisterScreenReceiver()
    }

    fun onConfigChanged(ctx: Context) {
        val cfg = ScrollGuardPrefs.load(ctx)
        if (!cfg.enabled) {
            ScrollGuardOverlay.dismiss()
            activeBlockType = null
            overlayNight = false
            engine.resetAll()
        } else {
            ensureTicker()
        }
    }

    fun onAccessibilityEvent(svc: AccessibilityService, event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        // 忽略自家懸浮層／系統 UI／Google Play Games／Samsung Game Booster 浮層，避免蓋掉遊戲前景狀態
        if (TransientOverlayFilter.isIgnoredPackage(pkg, svc.packageName)) return
        val now = System.currentTimeMillis()
        if (!pkg.isNullOrEmpty()) {
            lastDetectedPackage = pkg
            lastEventAtMs = now
        }
        val cfg = ScrollGuardPrefs.load(svc)
        if (!cfg.enabled || BankMode.isOn(svc)) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (!pkg.isNullOrEmpty()) {
                    lastPackageName = pkg
                    lastClassName = event.className?.toString()
                    val entered = GuardApp.fromPackage(pkg)
                    // 設為「開啟就跳出」的 App：一進入視窗立刻評估並彈出阻擋，不必等下一次 1 秒 tick
                    if (entered != null && cfg.isWatching(entered) && (cfg.limitMinutesFor(entered) == ScrollGuardConfig.IMMEDIATE || engine.isInCooldown(entered, now))) {
                        main.post { step(svc) }
                    }
                }
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // 部分全螢幕遊戲／跨進程切換時 TYPE_WINDOW_STATE_CHANGED 可能漏發，
                // 補抓受監控 App 的內容事件（只在 package 變化時更新，維持輕量）
                if (!pkg.isNullOrEmpty() && pkg != lastPackageName) {
                    val entered = GuardApp.fromPackage(pkg)
                    if (entered != null && cfg.isWatching(entered)) {
                        lastPackageName = pkg
                        lastClassName = event.className?.toString()
                        if ((cfg.limitMinutesFor(entered) == ScrollGuardConfig.IMMEDIATE || engine.isInCooldown(entered, now)) && !engine.blocking) {
                            main.post { step(svc) }
                        }
                    }
                }
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val app = GuardApp.fromPackage(pkg)
                if (app != null && cfg.isWatching(app)) {
                    lastPackageName = pkg
                    engine.onScroll(app, now)
                }
            }
        }
        ensureTicker()
    }

    private fun ensureTicker() {
        if (tickerRunning || serviceRef?.get() == null) return
        tickerRunning = true
        main.removeCallbacks(tickRunnable)
        main.postDelayed(tickRunnable, 1000L)
    }

    private fun step(svc: AccessibilityService) {
        val cfg = ScrollGuardPrefs.load(svc)
        val now = System.currentTimeMillis()
        val ctx = captureContext(svc)
        val cls = ContextClassifier.classifyWithApp(ctx, cfg.watchedApps)
        val out = engine.tick(now, ScrollGuardPrefs.todayKey(now), cls, cfg)

        if (ScrollGuardPrefs.holdStage(svc) != engine.holdStage) {
            ScrollGuardPrefs.setHoldStage(svc, engine.holdStage)
        }

        val nightCfg = ScrollGuardPrefs.loadNight(svc)
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val inWindow = NightGuardLogic.inWindow(minuteOfDay, nightCfg.startMinute, nightCfg.endMinute)
        val lineBusy = try { LineRpaAccessibilityService.isCapturing() } catch (_: Exception) { false }
        // 前景解析會忽略自家套件，因此另外直接看作用中視窗是否為小工具箱本身（覆蓋層顯示中不算）
        val ownInFront = !ScrollGuardOverlay.isShowing && try {
            svc.rootInActiveWindow?.packageName?.toString() == svc.packageName
        } catch (_: Exception) { false }
        val excluded = ownInFront || NightGuardLogic.isExcludedPackage(ctx.packageName, svc.packageName) || inCall(svc) || lineBusy
        val nightBefore = nightEngine.nextAllowedAtMs
        val nightAction = nightEngine.evaluate(
            now,
            NightGuardInput(
                guardActive = cfg.enabled && !ctx.masterPaused,
                nightEnabled = nightCfg.enabled,
                inWindow = inWindow,
                interactiveUnlocked = ctx.screenInteractive,
                excluded = excluded,
                overlayShowing = ScrollGuardOverlay.isShowing,
            ),
        )
        persistNight(svc, nightBefore)

        if (nightAction == NightAction.TRIGGER) {
            triggerNightOverlay(svc, cfg, GuardApp.fromPackage(ctx.packageName))
            return
        }
        if (nightAction == NightAction.DISMISS && overlayNight) {
            ScrollGuardOverlay.dismiss()
            activeBlockType = null
            overlayNight = false
            engine.onDismissedExternally()
            return
        }

        if (out.shouldDismissBlock && !out.shouldTriggerBlock) {
            // 半夜阻擋不因離開個別 App（例如回到桌面）而解除
            if (!(overlayNight && nightEngine.blocking)) {
                ScrollGuardOverlay.dismiss()
                activeBlockType = null
                overlayNight = false
            }
        } else if (out.shouldTriggerBlock) {
            val app = out.triggeredApp ?: return
            if (ScrollGuardOverlay.isShowing) return
            triggerRealOverlay(svc, cfg, app, out.triggeredImmediate, out.triggeredCooldownRemainingMs)
        }
    }

    private fun persistNight(svc: Context, before: Long) {
        if (nightEngine.nextAllowedAtMs != before) ScrollGuardPrefs.setNightNextAllowed(svc, nightEngine.nextAllowedAtMs)
    }

    private fun inCall(svc: AccessibilityService): Boolean = try {
        val am = svc.getSystemService(AudioManager::class.java)
        am != null && (am.mode == AudioManager.MODE_RINGTONE || am.mode == AudioManager.MODE_IN_CALL ||
            am.mode == AudioManager.MODE_IN_COMMUNICATION)
    } catch (_: Exception) { false }

    private fun nightMarquee(cfg: ScrollGuardConfig): String =
        cfg.customMarqueeText.trim().ifEmpty { NightGuardLogic.NIGHT_MARQUEE }

    private fun triggerNightOverlay(svc: AccessibilityService, cfg: ScrollGuardConfig, fgApp: GuardApp?) {
        val (type, nextCursor) = RotationLogic.pick(cfg.mode, ScrollGuardPrefs.rotateCursor(svc))
        ScrollGuardPrefs.setRotateCursor(svc, nextCursor)
        ScrollGuardPrefs.incBlocked(svc)
        activeBlockType = type
        overlayNight = true
        nightEngine.markBlocking()
        val app = fgApp?.takeIf { cfg.isWatching(it) }
        ScrollGuardOverlay.show(
            ctx = svc,
            type = type,
            marqueeText = nightMarquee(cfg),
            phraseText = cfg.phraseText,
            holdSeconds = engine.holdSeconds(),
            holdRound = engine.holdStage + 1,
            preview = false,
            nightMode = true,
            onUnlock = {
                val usedHold = activeBlockType == ActiveBlockType.HOLD
                activeBlockType = null
                overlayNight = false
                ScrollGuardPrefs.incUnlocked(svc)
                val before = nightEngine.nextAllowedAtMs
                nightEngine.onUnlocked(System.currentTimeMillis())
                persistNight(svc, before)
                // 若底下是受監控 App，同步套用其解鎖（之後仍受半夜 5 分鐘上限約束）
                if (app != null) {
                    ScrollGuardPrefs.clearCooldown(svc, app)
                    engine.onUnlocked(app, null, ScrollGuardPrefs.load(svc), usedHold)
                } else {
                    engine.onDismissedExternally()
                    if (usedHold) engine.advanceHoldStage()
                }
                ScrollGuardPrefs.setHoldStage(svc, engine.holdStage)
            },
            onStopToHome = {
                activeBlockType = null
                overlayNight = false
                ScrollGuardPrefs.incStopped(svc)
                val before = nightEngine.nextAllowedAtMs
                nightEngine.onStopped()
                persistNight(svc, before)
                engine.onDismissedExternally()
                lockScreen(svc)
            },
        )
    }

    private fun lockScreen(svc: AccessibilityService) {
        val ok = if (Build.VERSION.SDK_INT >= 28) {
            try { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) } catch (_: Exception) { false }
        } else false
        if (!ok) goHome(svc)
    }

    private fun triggerRealOverlay(
        svc: AccessibilityService,
        cfg: ScrollGuardConfig,
        app: GuardApp,
        immediate: Boolean,
        cooldownRemainingMs: Long = 0L,
    ) {
        val night = nightActiveNow(svc)
        overlayNight = night
        val (type, nextCursor) = RotationLogic.pick(cfg.mode, ScrollGuardPrefs.rotateCursor(svc))
        ScrollGuardPrefs.setRotateCursor(svc, nextCursor)
        ScrollGuardPrefs.incBlocked(svc)
        activeBlockType = type
        val holdSec = engine.holdSeconds()
        val holdRound = engine.holdStage + 1
        val marquee = if (night) nightMarquee(cfg) else MarqueeTextLogic.resolve(cfg, app, immediate)
        val cooldownNotice = if (cooldownRemainingMs > 0L) ScrollGuardConfig.formatCooldownRemaining(cooldownRemainingMs) else null
        ScrollGuardOverlay.show(
            ctx = svc,
            type = type,
            marqueeText = marquee,
            phraseText = cfg.phraseText,
            holdSeconds = holdSec,
            holdRound = holdRound,
            preview = false,
            cooldownNotice = if (night) null else cooldownNotice,
            nightMode = night,
            onUnlock = { grantMinutes ->
                val usedHold = activeBlockType == ActiveBlockType.HOLD
                activeBlockType = null
                overlayNight = false
                ScrollGuardPrefs.incUnlocked(svc)
                if (nightActiveNow(svc)) {
                    val before = nightEngine.nextAllowedAtMs
                    nightEngine.onUnlocked(System.currentTimeMillis())
                    persistNight(svc, before)
                }
                ScrollGuardPrefs.clearCooldown(svc, app)
                engine.onUnlocked(app, grantMinutes, ScrollGuardPrefs.load(svc), usedHold)
                ScrollGuardPrefs.setHoldStage(svc, engine.holdStage)
            },
            onStopToHome = {
                activeBlockType = null
                overlayNight = false
                ScrollGuardPrefs.incStopped(svc)
                if (night) {
                    // 半夜模式：鎖定螢幕、不寫入個別 App 停手冷卻；再次解鎖立刻再跳
                    val before = nightEngine.nextAllowedAtMs
                    nightEngine.onStopped()
                    persistNight(svc, before)
                    engine.onDismissedExternally()
                    lockScreen(svc)
                } else {
                    val stopNow = System.currentTimeMillis()
                    val curCfg = ScrollGuardPrefs.load(svc)
                    engine.onStoppedToHome(app, stopNow, curCfg)
                    ScrollGuardPrefs.setCooldownUntil(svc, app, engine.cooldownUntilFor(app))
                    goHome(svc)
                }
            },
        )
    }

    /** App 內設定頁「預覽測試」：不影響真實統計、不跳回桌面、不改動輪流游標。 */
    fun preview(ctx: Context, type: ActiveBlockType) {
        val cfg = ScrollGuardPrefs.load(ctx)
        val previewMarquee = MarqueeTextLogic.resolve(cfg, GuardApp.BATTLE_CATS, immediate = true)
        ScrollGuardOverlay.show(
            ctx = ctx,
            type = type,
            marqueeText = previewMarquee,
            phraseText = cfg.phraseText,
            holdSeconds = ScrollGuardEngine.holdDurationSeconds(0),
            holdRound = 1,
            preview = true,
            onUnlock = {},
            onStopToHome = {},
        )
    }

    private fun nightActiveNow(svc: Context): Boolean {
        val n = ScrollGuardPrefs.loadNight(svc)
        if (!n.enabled || !ScrollGuardPrefs.load(svc).enabled) return false
        val cal = Calendar.getInstance()
        return NightGuardLogic.inWindow(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE), n.startMinute, n.endMinute)
    }

    private fun goHome(svc: AccessibilityService) {
        val ok = try { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) } catch (_: Exception) { false }
        if (!ok) {
            try {
                svc.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        }
    }

    /** 擷取目前畫面語境（只看 packageName / className / 鍵盤視窗 / 焦點是否可編輯 / 少量 viewId）。 */
    private fun captureContext(svc: AccessibilityService): ScreenContext {
        val pm = svc.getSystemService(PowerManager::class.java)
        val km = svc.getSystemService(KeyguardManager::class.java)
        val interactive = (pm?.isInteractive != false) && (km?.isKeyguardLocked != true)
        val paused = BankMode.isOn(svc)
        if (!interactive || paused) {
            return ScreenContext(null, screenInteractive = interactive, masterPaused = paused)
        }

        var imeVisible = false
        val snapshots = ArrayList<AppWindowSnapshot>(6)
        val rootsByPkg = HashMap<String, AccessibilityNodeInfo>(6)
        try {
            for (w in svc.windows) {
                when (w.type) {
                    AccessibilityWindowInfo.TYPE_INPUT_METHOD -> imeVisible = true
                    AccessibilityWindowInfo.TYPE_APPLICATION -> {
                        val r = try { w.root } catch (_: Exception) { null }
                        val p = r?.packageName?.toString()
                        snapshots.add(AppWindowSnapshot(packageName = p, isActiveOrFocused = w.isActive || w.isFocused, hasRoot = r != null))
                        if (r != null && p != null && (w.isActive || w.isFocused || !rootsByPkg.containsKey(p))) {
                            rootsByPkg[p] = r
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        val activeRoot = try { svc.rootInActiveWindow } catch (_: Exception) { null }
        val activeRootPkg = activeRoot?.packageName?.toString()
        val pkg = ForegroundWindowResolver.resolve(
            appWindows = snapshots,
            rootInActiveWindowPkg = activeRootPkg,
            lastPackageName = lastPackageName,
            ownPkg = svc.packageName,
        )
        val appRoot: AccessibilityNodeInfo? = when {
            pkg == null -> null
            rootsByPkg.containsKey(pkg) -> rootsByPkg[pkg]
            activeRootPkg == pkg -> activeRoot
            else -> null
        }
        val app = GuardApp.fromPackage(pkg)
        val focused = try { appRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (_: Exception) { null }
        val editableFocused = focused != null && (focused.isEditable ||
            focused.className?.toString()?.contains("EditText", ignoreCase = true) == true)

        val viewIds = ArrayList<String>(16)
        focused?.viewIdResourceName?.let { viewIds.add(it) }
        if (appRoot != null && app != null && !app.countForegroundDirectly) {
            collectViewIds(appRoot, viewIds, depth = 0)
        }

        return ScreenContext(
            packageName = pkg,
            className = if (pkg == lastPackageName) lastClassName else null,
            imeVisible = imeVisible && !ScrollGuardOverlay.isShowing,
            editableFocused = editableFocused && !ScrollGuardOverlay.isShowing,
            viewIds = viewIds,
            screenInteractive = true,
            masterPaused = false,
        )
    }

    private fun collectViewIds(node: AccessibilityNodeInfo, out: MutableList<String>, depth: Int) {
        if (out.size >= 24 || depth > 4) return
        node.viewIdResourceName?.let { if (it.isNotEmpty()) out.add(it) }
        val count = node.childCount.coerceAtMost(12)
        for (i in 0 until count) {
            if (out.size >= 24) return
            val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
            collectViewIds(child, out, depth + 1)
        }
    }

    private fun registerScreenReceiver(svc: AccessibilityService) {
        if (screenReceiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        val wasShowing = ScrollGuardOverlay.isShowing
                        ScrollGuardOverlay.dismiss()
                        activeBlockType = null
                        overlayNight = false
                        engine.onDismissedExternally()
                        if (wasShowing) {
                            // 阻擋未通過就關螢幕：時段內再次解鎖立刻再跳
                            val before = nightEngine.nextAllowedAtMs
                            nightEngine.onStopped()
                            persistNight(context, before)
                        }
                    }
                    Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> {
                        serviceRef?.get()?.let { s -> main.post { if (ScrollGuardPrefs.load(s).enabled) step(s) } }
                    }
                }
            }
        }
        try {
            svc.applicationContext.registerReceiver(r, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            })
            screenReceiver = r
        } catch (_: Exception) {}
    }

    private fun unregisterScreenReceiver() {
        val r = screenReceiver ?: return
        screenReceiver = null
        val svc = serviceRef?.get() ?: return
        try { svc.applicationContext.unregisterReceiver(r) } catch (_: Exception) {}
    }
}
