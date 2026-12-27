package com.hongpu.autosilent.features.bankmode

/**
 * 「小工具總開關」自動暫停與自動恢復純邏輯（不含 Android API，可完整 JVM 單元測試）。
 * 名單完全由使用者於本機自行從已安裝 App 勾選，程式碼內不預置任何特定機構清單。
 */
data class AutoPauseConfig(
    val enabled: Boolean = true,
    val watchedPackages: Set<String> = emptySet(),
    val resumeDelaySeconds: Int = DEFAULT_DELAY_SECONDS,
) {
    companion object {
        const val DEFAULT_DELAY_SECONDS = 15
        val DELAY_OPTIONS = listOf(5, 15, 30)

        fun sanitizeDelay(seconds: Int): Int =
            if (seconds in DELAY_OPTIONS) seconds else DEFAULT_DELAY_SECONDS
    }
}

/** 進入偵測：判斷目前開啟的 App 是否應立刻觸發自動暫停。 */
object AutoPauseTrigger {
    fun shouldAutoPause(
        pkg: String?,
        ownPkg: String,
        config: AutoPauseConfig,
        alreadyPaused: Boolean,
    ): Boolean {
        if (alreadyPaused || !config.enabled) return false
        if (pkg.isNullOrBlank() || pkg == ownPkg) return false
        return pkg in config.watchedPackages
    }
}

/**
 * 離開偵測狀態機（搭配 UsageStatsManager.queryEvents 運作）。
 *
 * 設計重點：
 * 1. [queriedForegroundPkg] 為 null 代表本輪 queryEvents 窗口內無新切換事件，必須維持上一次已知的前景套件，
 *    絕不可誤判已離開指定 App。
 * 2. 暫態系統套件（com.android.systemui、自家 App）不覆寫已知前景套件。
 * 3. 在名單內 App 與其他 App（例如簡訊看驗證碼）之間短暫切換時，於緩衝秒數內切回名單內 App 會重置倒數。
 * 4. 螢幕關閉時不提前恢復；若鎖屏超過 2 分鐘，下次亮屏且前景已非名單內 App 時會正常倒數並恢復，不會卡死。
 * 5. 手動暫停（[isAutoPaused] == false）絕不觸發自動恢復。
 */
class AutoResumeEngine(
    initialWatchedPkg: String?,
    private val ownPkg: String,
) {
    companion object {
        const val LONG_SCREEN_OFF_MS = 2 * 60_000L
        private const val SYSTEM_UI = "com.android.systemui"
    }

    data class TickResult(
        val shouldResume: Boolean,
        val remainingMs: Long? = null,
    )

    var lastKnownForegroundPkg: String? = initialWatchedPkg
        private set
    var leftAtMs: Long? = null
        private set
    private var screenOffSinceMs: Long? = null

    private fun isTransient(pkg: String): Boolean =
        pkg == ownPkg || pkg == SYSTEM_UI

    fun reset(initialWatchedPkg: String? = null) {
        lastKnownForegroundPkg = initialWatchedPkg
        leftAtMs = null
        screenOffSinceMs = null
    }

    fun tick(
        nowMs: Long,
        queriedForegroundPkg: String?,
        screenInteractive: Boolean,
        config: AutoPauseConfig,
        isAutoPaused: Boolean,
    ): TickResult {
        if (!isAutoPaused) {
            leftAtMs = null
            screenOffSinceMs = null
            return TickResult(shouldResume = false, remainingMs = null)
        }

        if (!queriedForegroundPkg.isNullOrBlank() && !isTransient(queriedForegroundPkg)) {
            lastKnownForegroundPkg = queriedForegroundPkg
        }

        if (!screenInteractive) {
            if (screenOffSinceMs == null) screenOffSinceMs = nowMs
            return TickResult(shouldResume = false, remainingMs = null)
        }

        val offStart = screenOffSinceMs
        val wasLongScreenOff = offStart != null && (nowMs - offStart) >= LONG_SCREEN_OFF_MS
        screenOffSinceMs = null

        val currentPkg = lastKnownForegroundPkg
        val stillInWatched = currentPkg != null && currentPkg in config.watchedPackages
        if (stillInWatched) {
            leftAtMs = null
            return TickResult(shouldResume = false, remainingMs = null)
        }

        if (leftAtMs == null) {
            leftAtMs = nowMs
        } else if (wasLongScreenOff) {
            // 鎖屏超過 2 分鐘後亮屏且已非名單內 App：重新以亮屏時間點確認或延續倒數皆不會卡住
            leftAtMs = minOf(leftAtMs!!, nowMs)
        }

        val delayMs = AutoPauseConfig.sanitizeDelay(config.resumeDelaySeconds) * 1000L
        val elapsed = (nowMs - leftAtMs!!).coerceAtLeast(0L)
        return if (elapsed >= delayMs) {
            TickResult(shouldResume = true, remainingMs = 0L)
        } else {
            TickResult(shouldResume = false, remainingMs = delayMs - elapsed)
        }
    }
}
