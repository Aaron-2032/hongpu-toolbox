package com.hongpu.autosilent.features.bankmode

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent

/**
 * 「小工具總開關」自動暫停與自動恢復執行器：
 * - 進入指定 App：在無障礙服務收到視窗事件瞬間立即暫停（BankMode.enableAuto）。
 * - 離開指定 App：因為無障礙服務已關閉，改以 UsageStatsManager 輕量輪詢偵測前景切換，
 *   連續離開達緩衝秒數後自動呼叫 BankMode.disableAuto 恢復，恢復後立刻停止輪詢（平常零耗電）。
 */
object BankModeAutoWatcher {
    private const val POLL_INTERVAL_MS = 1500L
    private const val NO_PERM_POLL_MS = 5000L
    private const val QUERY_WINDOW_MS = 60_000L
    private const val LEGACY_MOVE_TO_FOREGROUND = 1 // UsageEvents.Event.MOVE_TO_FOREGROUND

    private val main = Handler(Looper.getMainLooper())
    private var appCtx: Context? = null
    private var engine: AutoResumeEngine? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var watching = false

    private val pollRunnable = object : Runnable {
        override fun run() {
            val ctx = appCtx
            if (!watching || ctx == null) return
            if (!BankMode.isAutoPaused(ctx)) {
                stop()
                return
            }
            if (!BankMode.hasUsageAccess(ctx)) {
                main.postDelayed(this, NO_PERM_POLL_MS)
                return
            }
            val now = System.currentTimeMillis()
            val fgPkg = queryLatestForegroundPackage(ctx, now)
            val interactive = isScreenInteractive(ctx)
            val eng = engine ?: AutoResumeEngine(BankMode.autoPausedPkg(ctx), ctx.packageName).also { engine = it }
            val out = eng.tick(
                nowMs = now,
                queriedForegroundPkg = fgPkg,
                screenInteractive = interactive,
                config = BankMode.autoPauseConfig(ctx),
                isAutoPaused = true,
            )
            if (out.shouldResume) {
                stop()
                BankMode.disableAuto(ctx)
            } else {
                main.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
    }

    /** 在 LineRpaAccessibilityService.onAccessibilityEvent 最前面呼叫：進入名單內 App 立即暫停。 */
    fun onAccessibilityEvent(svc: AccessibilityService, event: AccessibilityEvent?): Boolean {
        if (event == null) return false
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return false

        val pkg = event.packageName?.toString()
        val cfg = BankMode.autoPauseConfig(svc)
        if (!AutoPauseTrigger.shouldAutoPause(pkg, svc.packageName, cfg, BankMode.isOn(svc))) {
            return false
        }
        BankMode.enableAuto(svc, pkg!!)
        return true
    }

    /** 自動暫停成立後啟動輕量離開監看器。 */
    fun start(ctx: Context, triggeredPkg: String?) {
        val app = ctx.applicationContext
        appCtx = app
        engine = AutoResumeEngine(triggeredPkg, app.packageName)
        watching = true
        registerScreenOnReceiver(app)
        main.removeCallbacks(pollRunnable)
        main.postDelayed(pollRunnable, POLL_INTERVAL_MS)
    }

    /** 開機／App 喚醒時若仍處於自動暫停狀態，補掛監看器。 */
    fun ensureWatching(ctx: Context) {
        val app = ctx.applicationContext
        if (!BankMode.isAutoPaused(app)) {
            if (watching) stop()
            return
        }
        if (!watching) {
            start(app, BankMode.autoPausedPkg(app))
        }
    }

    fun stop() {
        watching = false
        main.removeCallbacks(pollRunnable)
        unregisterScreenOnReceiver()
        engine = null
    }

    private fun isScreenInteractive(ctx: Context): Boolean {
        val pm = ctx.getSystemService(PowerManager::class.java)
        val km = ctx.getSystemService(KeyguardManager::class.java)
        return (pm?.isInteractive != false) && (km?.isKeyguardLocked != true)
    }

    /** 透過 UsageStatsManager 找出近期最後一筆 ACTIVITY_RESUMED 事件的 packageName；無新事件回傳 null。 */
    private fun queryLatestForegroundPackage(ctx: Context, nowMs: Long): String? {
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
        return try {
            val events = usm.queryEvents((nowMs - QUERY_WINDOW_MS).coerceAtLeast(0L), nowMs) ?: return null
            val ev = UsageEvents.Event()
            var latestPkg: String? = null
            var latestTs = -1L
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                val t = ev.eventType
                if (t == UsageEvents.Event.ACTIVITY_RESUMED || t == LEGACY_MOVE_TO_FOREGROUND) {
                    if (ev.timeStamp >= latestTs && !ev.packageName.isNullOrBlank()) {
                        latestTs = ev.timeStamp
                        latestPkg = ev.packageName
                    }
                }
            }
            latestPkg
        } catch (_: Exception) {
            null
        }
    }

    private fun registerScreenOnReceiver(app: Context) {
        if (screenReceiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (watching && (intent.action == Intent.ACTION_SCREEN_ON || intent.action == Intent.ACTION_USER_PRESENT)) {
                    main.removeCallbacks(pollRunnable)
                    main.post(pollRunnable)
                }
            }
        }
        try {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            app.registerReceiver(r, f)
            screenReceiver = r
        } catch (_: Exception) {}
    }

    private fun unregisterScreenOnReceiver() {
        val r = screenReceiver ?: return
        screenReceiver = null
        val app = appCtx ?: return
        try { app.unregisterReceiver(r) } catch (_: Exception) {}
    }
}
