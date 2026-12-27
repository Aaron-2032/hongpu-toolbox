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
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.hongpu.autosilent.features.bankmode.BankMode
import java.lang.ref.WeakReference

/**
 * 掛在既有 LineRpaAccessibilityService 裡的「防無意識滑動」執行引擎。
 * 不另外建立第二個無障礙服務；小工具總開關暫停或服務關閉時立即停用並收掉遮罩。
 */
object ScrollGuardRuntime {
    private val main = Handler(Looper.getMainLooper())
    private var serviceRef: WeakReference<AccessibilityService>? = null
    private var engine = ScrollGuardEngine()
    private var screenReceiver: BroadcastReceiver? = null
    private var lastClassName: String? = null
    private var lastPackageName: String? = null
    private var activeBlockType: ActiveBlockType? = null
    private var tickerRunning = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            val svc = serviceRef?.get()
            if (svc == null) { tickerRunning = false; return }
            step(svc)
            if (ScrollGuardPrefs.load(svc).enabled || engine.accumulatedMs > 0L || engine.blocking) {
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
        )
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
        engine.resetAll()
        unregisterScreenReceiver()
    }

    fun onConfigChanged(ctx: Context) {
        val cfg = ScrollGuardPrefs.load(ctx)
        if (!cfg.enabled) {
            ScrollGuardOverlay.dismiss()
            activeBlockType = null
            engine.resetAll()
        } else {
            ensureTicker()
        }
    }

    fun onAccessibilityEvent(svc: AccessibilityService, event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        // 忽略自家懸浮層／設定頁觸發的事件，避免在模式 2 打字時誤判離開目標 App
        if (pkg == svc.packageName) return
        val cfg = ScrollGuardPrefs.load(svc)
        if (!cfg.enabled || BankMode.isOn(svc)) return

        val now = System.currentTimeMillis()
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (!pkg.isNullOrEmpty() && pkg != "com.android.systemui") {
                    lastPackageName = pkg
                    lastClassName = event.className?.toString()
                }
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (GuardApp.fromPackage(pkg) in cfg.enabledApps()) {
                    lastPackageName = pkg
                    engine.onScroll(now)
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
        val activity = ContextClassifier.classify(ctx, cfg.enabledApps())
        val out = engine.tick(now, ScrollGuardPrefs.todayKey(now), activity, cfg)

        if (ScrollGuardPrefs.holdStage(svc) != engine.holdStage) {
            ScrollGuardPrefs.setHoldStage(svc, engine.holdStage)
        }
        if (out.shouldDismissBlock) {
            ScrollGuardOverlay.dismiss()
            activeBlockType = null
        } else if (out.shouldTriggerBlock) {
            if (!Settings.canDrawOverlays(svc)) {
                // 沒懸浮權限就先不卡死狀態，重設避免無窮觸發
                engine.onDismissedExternally()
                return
            }
            triggerRealOverlay(svc, cfg)
        }
    }

    private fun triggerRealOverlay(svc: AccessibilityService, cfg: ScrollGuardConfig) {
        val (type, nextCursor) = RotationLogic.pick(cfg.mode, ScrollGuardPrefs.rotateCursor(svc))
        ScrollGuardPrefs.setRotateCursor(svc, nextCursor)
        ScrollGuardPrefs.incBlocked(svc)
        activeBlockType = type
        val holdSec = engine.holdSeconds()
        val holdRound = engine.holdStage + 1
        ScrollGuardOverlay.show(
            ctx = svc,
            type = type,
            marqueeText = cfg.marqueeText,
            phraseText = cfg.phraseText,
            holdSeconds = holdSec,
            holdRound = holdRound,
            preview = false,
            onUnlock = { grantMinutes ->
                val usedHold = activeBlockType == ActiveBlockType.HOLD
                activeBlockType = null
                ScrollGuardPrefs.incUnlocked(svc)
                engine.onUnlocked(grantMinutes, usedHold)
                ScrollGuardPrefs.setHoldStage(svc, engine.holdStage)
            },
            onStopToHome = {
                activeBlockType = null
                ScrollGuardPrefs.incStopped(svc)
                engine.onStoppedToHome()
                goHome(svc)
            },
        )
    }

    /** App 內設定頁「預覽測試」：不影響真實統計、不跳回桌面、不改動輪流游標。 */
    fun preview(ctx: Context, type: ActiveBlockType) {
        val cfg = ScrollGuardPrefs.load(ctx)
        ScrollGuardOverlay.show(
            ctx = ctx,
            type = type,
            marqueeText = cfg.marqueeText,
            phraseText = cfg.phraseText,
            holdSeconds = ScrollGuardEngine.holdDurationSeconds(0),
            holdRound = 1,
            preview = true,
            onUnlock = {},
            onStopToHome = {},
        )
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

        // 當自家阻擋遮罩正在顯示時，檢查底下是否仍是目標 App；若使用者已切走（如桌面），回傳 OUTSIDE 讓遮罩自動收起
        var imeVisible = false
        var appRoot: AccessibilityNodeInfo? = null
        var activePkg: String? = null
        try {
            for (w in svc.windows) {
                when (w.type) {
                    AccessibilityWindowInfo.TYPE_INPUT_METHOD -> imeVisible = true
                    AccessibilityWindowInfo.TYPE_APPLICATION -> {
                        val r = w.root ?: continue
                        val p = r.packageName?.toString()
                        if (p != svc.packageName && (appRoot == null || w.isActive || w.isFocused)) {
                            appRoot = r
                            activePkg = p
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        if (appRoot == null) {
            val r = try { svc.rootInActiveWindow } catch (_: Exception) { null }
            val p = r?.packageName?.toString()
            if (p != null && p != svc.packageName) {
                appRoot = r
                activePkg = p
            }
        }

        val pkg = activePkg ?: lastPackageName
        val focused = try { appRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (_: Exception) { null }
        val editableFocused = focused != null && (focused.isEditable ||
            focused.className?.toString()?.contains("EditText", ignoreCase = true) == true)

        val viewIds = ArrayList<String>(16)
        focused?.viewIdResourceName?.let { viewIds.add(it) }
        if (appRoot != null && GuardApp.fromPackage(pkg) != null) {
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

    /** 淺層掃描少量 viewIdResourceName（上限 24 個、深度 4），確保低耗電與零卡頓。 */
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
                if (intent.action == Intent.ACTION_SCREEN_OFF) {
                    ScrollGuardOverlay.dismiss()
                    activeBlockType = null
                    engine.onDismissedExternally()
                }
            }
        }
        try {
            svc.applicationContext.registerReceiver(r, IntentFilter(Intent.ACTION_SCREEN_OFF))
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
