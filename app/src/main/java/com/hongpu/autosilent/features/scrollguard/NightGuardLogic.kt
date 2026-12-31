package com.hongpu.autosilent.features.scrollguard

/** 「半夜防滑」設定（純資料）：每天生效，預設 01:30–07:00，間隔固定 5 分鐘。 */
data class NightGuardConfig(
    val enabled: Boolean = true,
    val startMinute: Int = NightGuardLogic.DEFAULT_START_MINUTE,
    val endMinute: Int = NightGuardLogic.DEFAULT_END_MINUTE,
)

/** 半夜防滑每次評估所需的畫面狀態（由 runtime 擷取）。 */
data class NightGuardInput(
    /** 「啟用防無意識滑動」開啟且小工具總開關／自動暫停未暫停。 */
    val guardActive: Boolean,
    val nightEnabled: Boolean,
    val inWindow: Boolean,
    /** 螢幕亮著且已解鎖。 */
    val interactiveUnlocked: Boolean,
    /** 來電／通話／撥號／鬧鐘時鐘／小工具箱本身／LINE 抓取中。 */
    val excluded: Boolean,
    val overlayShowing: Boolean,
    /** 前景是否為已啟用的監控 App。 */
    val inWatchedApp: Boolean = true,
    /** IG 私訊：只暫停半夜阻擋，保留已通過的 5 分鐘。 */
    val igDirect: Boolean = false,
)

enum class NightStopAction { GO_HOME }

enum class NightAction { NONE, TRIGGER, DISMISS }

/**
 * 半夜防滑狀態機（純邏輯）：
 * - 時段內、螢幕亮且解鎖、已啟用的監控 App 在前景、非排除情境：只要已過「下次可觸發時間」就立刻跳出。
 * - 通過驗證：下次可觸發時間 = 現在 + 5 分鐘（持久化），所有監控 App 共用。
 * - 未通過就停手（回桌面）或關螢幕：清除下次可觸發時間，時段內再開任一監控 App 立刻再跳。
 */
class NightGuardEngine(initialNextAllowedAtMs: Long = 0L) {
    var nextAllowedAtMs: Long = initialNextAllowedAtMs
        private set
    var blocking: Boolean = false
        private set

    fun evaluate(nowMs: Long, input: NightGuardInput): NightAction {
        val active = input.guardActive && input.nightEnabled && input.inWindow && input.interactiveUnlocked
        if (blocking) {
            if (active && input.igDirect) {
                blocking = false
                nextAllowedAtMs = 0L
                return NightAction.DISMISS
            }
            if (!active || input.excluded || !input.inWatchedApp) {
                blocking = false
                // 未通過驗證就離開（關螢幕／鎖定／切到排除 App）：下次解鎖立刻再跳
                nextAllowedAtMs = 0L
                return NightAction.DISMISS
            }
            if (!input.overlayShowing) {
                // 覆蓋層被外部收掉，視為未通過
                blocking = false
                nextAllowedAtMs = 0L
                return NightAction.NONE
            }
            return NightAction.NONE
        }
        if (!active || input.excluded || !input.inWatchedApp || input.igDirect) return NightAction.NONE
        if (input.overlayShowing) return NightAction.NONE // 不與個別 App 阻擋疊兩層
        // 時鐘往回調等異常：下次可觸發時間不會超過 5 分鐘後
        if (nextAllowedAtMs > nowMs + NightGuardLogic.INTERVAL_MS) nextAllowedAtMs = nowMs + NightGuardLogic.INTERVAL_MS
        if (nowMs >= nextAllowedAtMs) {
            blocking = true
            return NightAction.TRIGGER
        }
        return NightAction.NONE
    }

    /** 通過驗證（不論是半夜阻擋或時段內的個別 App 阻擋）：給 5 分鐘。 */
    fun onUnlocked(nowMs: Long) {
        blocking = false
        nextAllowedAtMs = nowMs + NightGuardLogic.INTERVAL_MS
    }

    /** 未通過驗證就按停手（回桌面）。 */
    fun onStopped() {
        blocking = false
        nextAllowedAtMs = 0L
    }

    /** 個別 App 阻擋顯示中被半夜接手時，標記為半夜阻擋。 */
    fun markBlocking() { blocking = true }
}

object NightGuardLogic {
    const val STOP_BUTTON_TEXT = "Back to Home"
    val STOP_ACTION = NightStopAction.GO_HOME

    fun isWatchedForeground(ctx: ScreenContext, config: ScrollGuardConfig): Boolean {
        val app = GuardApp.fromPackage(ctx.packageName) ?: return false
        return config.isWatching(app)
    }

    const val DEFAULT_START_MINUTE = 90
    const val DEFAULT_END_MINUTE = 7 * 60
    const val INTERVAL_MS = 5 * 60_000L
    const val NIGHT_MARQUEE = "It's late · Put the phone down and get some sleep"

    fun sanitizeMinute(m: Int, fallback: Int): Int = if (m in 0 until 24 * 60) m else fallback

    /** 是否在時段內（開始含、結束不含）；支援跨午夜；開始＝結束視為不生效。 */
    fun inWindow(minuteOfDay: Int, startMinute: Int, endMinute: Int): Boolean {
        if (startMinute == endMinute) return false
        return if (startMinute < endMinute) minuteOfDay >= startMinute && minuteOfDay < endMinute
        else minuteOfDay >= startMinute || minuteOfDay < endMinute
    }

    fun formatMinute(m: Int): String = "%02d:%02d".format(m / 60, m % 60)

    private val CALL_PACKAGES = setOf(
        "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer",
        "com.android.incallui", "com.samsung.android.incallui", "com.android.phone",
        "com.android.server.telecom", "com.samsung.android.emergency", "com.android.emergency",
        "com.google.android.apps.safetyhub", "com.samsung.android.app.telephonyui",
    )
    private val CLOCK_PACKAGES = setOf(
        "com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage",
        "com.samsung.android.app.clockpackage",
    )

    fun isCallPackage(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        return pkg in CALL_PACKAGES || pkg.contains("incallui") || pkg.contains("dialer") || pkg.contains("emergency")
    }

    fun isClockPackage(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        return pkg in CLOCK_PACKAGES || pkg.contains("deskclock") || pkg.contains("clockpackage")
    }

    /** 半夜模式下需排除的前景：小工具箱本身、來電／撥號／緊急呼叫、鬧鐘與時鐘。 */
    fun isExcludedPackage(pkg: String?, ownPkg: String): Boolean =
        pkg == ownPkg || isCallPackage(pkg) || isClockPackage(pkg)
}
