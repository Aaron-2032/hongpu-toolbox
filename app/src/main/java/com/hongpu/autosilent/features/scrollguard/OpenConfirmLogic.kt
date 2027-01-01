package com.hongpu.autosilent.features.scrollguard

enum class OpenConfirmAction { NONE, SHOW, HIDE }

data class OpenConfirmInput(
    val app: GuardApp?,
    val config: ScrollGuardConfig,
    /** IG 私訊，或剛進入 IG 尚在辨識畫面。 */
    val igDirectOrSettling: Boolean = false,
    /** 通話、LINE 抓取中等暫時排除情境。 */
    val excluded: Boolean = false,
    /** 這次已觸發或正在顯示互動阻擋。 */
    val blocking: Boolean = false,
    /** 其他覆蓋層（例如預覽）正在顯示。 */
    val otherOverlay: Boolean = false,
)

/**
 * 開啟前確認（純邏輯，每個 App 各自記錄）：
 * - 進入監控 App 先確認；離開達 60 秒（沿用 ScrollGuardEngine.LEAVE_RESET_SESSION_MS）後再進入需重新確認。
 * - 互動阻擋優先；該次進入若已由互動阻擋接手，視為本次已確認，避免解鎖後再跳一次。
 */
class OpenConfirmEngine {
    companion object {
        const val QUESTION = "你的眼睛要壞掉了，確定要繼續嗎？"
        const val CONTINUE = "Continue"
        const val BACK_HOME = "Back to Home"
    }

    private data class Session(var confirmed: Boolean = false, var leftAtMs: Long? = null)
    private val sessions = HashMap<GuardApp, Session>()

    var showingApp: GuardApp? = null
        private set

    fun isConfirmed(app: GuardApp): Boolean = sessions[app]?.confirmed == true

    fun onLeaveAll(nowMs: Long) {
        for (s in sessions.values) if (s.leftAtMs == null) s.leftAtMs = nowMs
        showingApp = null
    }

    fun evaluate(nowMs: Long, input: OpenConfirmInput): OpenConfirmAction {
        if (!input.config.enabled || !input.config.openConfirmEnabled) {
            val was = showingApp != null
            reset()
            return if (was) OpenConfirmAction.HIDE else OpenConfirmAction.NONE
        }

        val app = input.app?.takeIf { input.config.isWatching(it) }
        for ((a, s) in sessions) {
            if (a == app) continue
            if (s.leftAtMs == null) s.leftAtMs = nowMs
        }
        val expired = sessions.filter { (a, s) ->
            val left = s.leftAtMs
            !input.config.isWatching(a) ||
                (left != null && (nowMs - left >= ScrollGuardEngine.LEAVE_RESET_SESSION_MS || nowMs < left))
        }.keys
        for (a in expired) sessions.remove(a)

        var hidden = false
        if (showingApp != null && showingApp != app) {
            showingApp = null
            hidden = true
        }
        fun hide(): OpenConfirmAction {
            if (showingApp != null) {
                showingApp = null
                hidden = true
            }
            return if (hidden) OpenConfirmAction.HIDE else OpenConfirmAction.NONE
        }

        if (app == null) return hide()
        val s = sessions.getOrPut(app) { Session() }
        s.leftAtMs = null

        if (input.igDirectOrSettling) return hide()

        if (input.blocking) {
            s.confirmed = true
            return hide()
        }
        if (input.excluded) return hide()
        if (s.confirmed) return hide()
        if (showingApp == app) return OpenConfirmAction.NONE
        if (input.otherOverlay) return hide()

        showingApp = app
        return OpenConfirmAction.SHOW
    }

    fun onContinue(app: GuardApp) {
        sessions.getOrPut(app) { Session() }.confirmed = true
        if (showingApp == app) showingApp = null
    }

    /** 按回桌面：未確認，下次進入仍會詢問；不涉及任何冷卻。 */
    fun onBackToHome(app: GuardApp, nowMs: Long) {
        sessions.remove(app)
        sessions[app] = Session(confirmed = false, leftAtMs = nowMs)
        if (showingApp == app) showingApp = null
    }

    /** 覆蓋層被其他畫面取代或外部收掉。 */
    fun onHiddenExternally() {
        showingApp = null
    }

    fun reset() {
        sessions.clear()
        showingApp = null
    }
}
