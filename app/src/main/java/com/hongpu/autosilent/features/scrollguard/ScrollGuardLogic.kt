package com.hongpu.autosilent.features.scrollguard

import java.util.Random

/** 防無意識滑動監控的目標 App（支援單一或多語系 package name）。 */
enum class GuardApp(
    val packages: List<String>,
    val label: String,
    /** 跳出阻擋覆蓋層專用的英文名稱（設定頁仍用 label）。 */
    val englishLabel: String,
    val watchPrefKey: String,
    val limitPrefKey: String,
    val defaultLimitMinutes: Int,
    /** 遊戲類 App 沒有系統捲動事件，若設為 N 分鐘模式時直接以停留前景時間累計。 */
    val countForegroundDirectly: Boolean,
) {
    INSTAGRAM(
        packages = listOf("com.instagram.android"),
        label = "Instagram",
        englishLabel = "Instagram",
        watchPrefKey = "watch_ig",
        limitPrefKey = "limit_ig",
        defaultLimitMinutes = 3,
        countForegroundDirectly = false,
    ),
    THREADS(
        packages = listOf("com.instagram.barcelona"),
        label = "Threads",
        englishLabel = "Threads",
        watchPrefKey = "watch_threads",
        limitPrefKey = "limit_threads",
        defaultLimitMinutes = 3,
        countForegroundDirectly = false,
    ),
    YOUTUBE(
        packages = listOf("com.google.android.youtube"),
        label = "YouTube",
        englishLabel = "YouTube",
        watchPrefKey = "watch_yt",
        limitPrefKey = "limit_yt",
        defaultLimitMinutes = 3,
        countForegroundDirectly = false,
    ),
    FACEBOOK(
        packages = listOf(
            "com.facebook.katana",
            "com.facebook.lite",
        ),
        label = "Facebook",
        englishLabel = "Facebook",
        watchPrefKey = "watch_fb",
        limitPrefKey = "limit_fb",
        defaultLimitMinutes = 3,
        countForegroundDirectly = false,
    ),
    BATTLE_CATS(
        packages = listOf(
            "jp.co.ponos.battlecatstw", // 台版（主要）
            "jp.co.ponos.battlecats",   // 日版
            "jp.co.ponos.battlecatsen", // 英文版
        ),
        label = "貓咪大戰爭",
        englishLabel = "The Battle Cats",
        watchPrefKey = "watch_battlecats",
        limitPrefKey = "limit_battlecats",
        defaultLimitMinutes = 0, // 預設開啟就跳出
        countForegroundDirectly = true,
    );

    val pkg: String get() = packages.first()

    companion object {
        fun fromPackage(pkg: String?): GuardApp? =
            if (pkg == null) null else values().firstOrNull { pkg in it.packages }
    }
}

/** 使用者在設定頁可選的阻擋方式。 */
enum class BlockMode(val key: String, val shortLabel: String, val fullLabel: String) {
    ROTATE("rotate", "輪流", "三種輪流交替"),
    HOLD("hold", "長按", "長按不放（遞增）"),
    PHRASE("phrase", "清醒句", "手打清醒句"),
    MATH("math", "心算", "心算挑戰");

    companion object {
        fun parse(key: String?): BlockMode = values().firstOrNull { it.key == key } ?: ROTATE
    }
}

/** 實際彈出的單次互動阻擋類型。 */
enum class ActiveBlockType(val title: String) {
    HOLD("長按不放"),
    PHRASE("手打清醒句"),
    MATH("心算挑戰");
}

/** 設定值（純資料）：每個 App 各自獨立開關與觸發分鐘數（0 = 開啟就跳出）。 */
data class ScrollGuardConfig(
    val enabled: Boolean = false,
    val watchedApps: Set<GuardApp> = GuardApp.values().toSet(),
    val appLimitMinutes: Map<GuardApp, Int> = GuardApp.values().associateWith { it.defaultLimitMinutes },
    val mode: BlockMode = BlockMode.ROTATE,
    /** 空字串表示使用系統智慧預設跑馬燈；有值時一律顯示使用者自訂文案。 */
    val customMarqueeText: String = "",
    val phraseText: String = DEFAULT_PHRASE,
    /** 按下「不滑了，回桌面」後的停手冷卻鎖分鐘數（0 = 關閉；預設 10 分鐘）。 */
    val reopenCooldownMinutes: Int = DEFAULT_REOPEN_COOLDOWN_MINUTES,
    /** 進入監控 App 前先顯示確認畫面（預設開啟）。 */
    val openConfirmEnabled: Boolean = true,
) {
    fun isWatching(app: GuardApp): Boolean = app in watchedApps
    fun limitMinutesFor(app: GuardApp): Int = (appLimitMinutes[app] ?: app.defaultLimitMinutes).coerceAtLeast(0)

    companion object {
        const val IMMEDIATE = 0
        const val DEFAULT_GRANT_MINUTES = 3
        const val DEFAULT_REOPEN_COOLDOWN_MINUTES = 10
        const val LEGACY_DEFAULT_MARQUEE_ZH = "你已經無意識滑超過 3 分鐘了 ・ 先停一下，想想原本要幹嘛"
        const val DEFAULT_MARQUEE = "You've been scrolling for over 3 min · Pause and refocus"
        const val DEFAULT_PHRASE = "我確定要再滑三分鐘"
        val LIMIT_OPTIONS = listOf(0, 1, 2, 3, 5, 10)
        val COOLDOWN_OPTIONS = listOf(0, 5, 10, 15, 30)

        fun limitShortLabel(minutes: Int): String = if (minutes <= 0) "開就擋" else "${minutes}分"
        fun limitFullLabel(minutes: Int): String = if (minutes <= 0) "開啟就跳出" else "使用滿 $minutes 分鐘後跳出"
        fun cooldownShortLabel(minutes: Int): String = if (minutes <= 0) "關閉" else "${minutes}分"
        fun sanitizeCooldown(minutes: Int): Int = if (minutes in COOLDOWN_OPTIONS) minutes else DEFAULT_REOPEN_COOLDOWN_MINUTES

        fun formatCooldownRemaining(remainingMs: Long): String {
            val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)
            val m = totalSec / 60L
            val sec = totalSec % 60L
            return if (m > 0L) "Cooldown active · ${m}m ${sec}s left" else "Cooldown active · ${sec}s left"
        }
    }
}

/** 跑馬燈文案智慧適配（純邏輯）。 */
object MarqueeTextLogic {
    fun resolve(config: ScrollGuardConfig, app: GuardApp?, immediate: Boolean): String {
        val custom = config.customMarqueeText.trim()
        if (custom.isNotEmpty()) return custom
        if (app == null) return ScrollGuardConfig.DEFAULT_MARQUEE
        if (immediate) return "Hold on! Are you sure you want to open ${app.englishLabel} right now?"
        val mins = config.limitMinutesFor(app).coerceAtLeast(1)
        return "You've been on ${app.englishLabel} for $mins min · Pause and refocus"
    }
}

/** 畫面語境快照（由無障礙服務擷取，不含任何敏感文字內容）。 */
data class ScreenContext(
    val packageName: String?,
    val className: String? = null,
    val imeVisible: Boolean = false,
    val editableFocused: Boolean = false,
    val viewIds: List<String> = emptyList(),
    val screenInteractive: Boolean = true,
    val masterPaused: Boolean = false,
    /** Instagram 專用深層掃描結果；null 表示未掃描（沿用 className / viewIds 判斷）。 */
    val igDirectScanned: Boolean? = null,
)

enum class ScreenActivity {
    OUTSIDE,
    PAUSED_CREATING_OR_MESSAGING,
    ACTIVE_VIDEO,
    PASSIVE_BROWSE,
}

data class Classification(val app: GuardApp?, val activity: ScreenActivity, val igDirect: Boolean = false)

/** 區分「無意識滑動／看影片／遊戲前景」與「發文／傳訊息／輸入中」。 */
object ContextClassifier {
    /** 全天（含半夜）完全豁免的 IG 私訊畫面。 */
    fun isInstagramDirect(ctx: ScreenContext): Boolean {
        if (ctx.packageName != GuardApp.INSTAGRAM.pkg || !ctx.screenInteractive || ctx.masterPaused) return false
        ctx.igDirectScanned?.let { return it }
        return InstagramDirectLogic.detect(
            ctx.viewIds.map { IgNodeSignal(viewId = it) },
            className = ctx.className,
        )
    }

    private val IG_PAUSE_TOKENS = listOf(
        "direct", "inbox", "thread_composer", "row_thread_composer", "message_list",
        "dm_", "creation", "composer", "camera", "story_camera", "reel_camera",
        "publish", "edit_profile", "profile_edit", "caption", "comment_composer",
        "message_composer", "direct_inbox", "direct_thread"
    )
    private val THREADS_PAUSE_TOKENS = listOf(
        "composer", "reply", "direct", "inbox", "messaging", "post_creation",
        "edit_profile", "barcelona_composer", "create_post", "thread_reply"
    )
    private val YT_PAUSE_TOKENS = listOf(
        "upload", "studio", "comment_composer", "live_chat_text", "create_post",
        "shorts_creation", "video_edit", "edit_metadata"
    )
    private val FB_PAUSE_TOKENS = listOf(
        "composer", "comment_composer", "feedback_composer", "status_composer",
        "create_post", "publish", "edit_profile", "story_camera", "camera",
        "messaging", "inbox", "direct"
    )

    private val IG_VIDEO_TOKENS = listOf(
        "clips_viewer", "clips_", "reel_viewer", "video_player", "feed_video"
    )
    private val THREADS_VIDEO_TOKENS = listOf(
        "video_player", "media_player"
    )
    private val YT_VIDEO_TOKENS = listOf(
        "watch_while", "player_view", "reel_watch", "shorts", "playback",
        "video_player", "next_gen_watch", "youtube_player", "player_fragment"
    )
    private val FB_VIDEO_TOKENS = listOf(
        "video_player", "reels", "fb_reels", "watch_feed", "video_home",
        "full_screen_video", "inline_video"
    )

    fun classifyWithApp(ctx: ScreenContext, enabledApps: Set<GuardApp>): Classification {
        if (!ctx.screenInteractive || ctx.masterPaused) return Classification(null, ScreenActivity.OUTSIDE)
        val app = GuardApp.fromPackage(ctx.packageName) ?: return Classification(null, ScreenActivity.OUTSIDE)
        if (app !in enabledApps) return Classification(null, ScreenActivity.OUTSIDE)

        // 遊戲類 App 直接以停留前景判定，不做社交 App 的私訊／發文排除
        if (app.countForegroundDirectly) {
            return Classification(app, ScreenActivity.ACTIVE_VIDEO)
        }

        if (app == GuardApp.INSTAGRAM && isInstagramDirect(ctx)) {
            return Classification(app, ScreenActivity.PAUSED_CREATING_OR_MESSAGING, igDirect = true)
        }

        if (ctx.imeVisible || ctx.editableFocused) return Classification(app, ScreenActivity.PAUSED_CREATING_OR_MESSAGING)

        val haystacks = buildList {
            val c = ctx.className
            // IG 深層掃描已確認不在私訊時，忽略可能殘留的舊私訊類別名
            if (c != null && !(app == GuardApp.INSTAGRAM && ctx.igDirectScanned == false && InstagramDirectLogic.isDirectStructure(c))) {
                add(c.lowercase())
            }
            ctx.viewIds.forEach { id ->
                if (!(app == GuardApp.INSTAGRAM && (InstagramDirectLogic.isEntryOnly(id) ||
                        (ctx.igDirectScanned == false && InstagramDirectLogic.isDirectStructure(id))))) {
                    add(id.lowercase())
                }
            }
        }
        val pauseTokens = when (app) {
            GuardApp.INSTAGRAM -> IG_PAUSE_TOKENS
            GuardApp.THREADS -> THREADS_PAUSE_TOKENS
            GuardApp.YOUTUBE -> YT_PAUSE_TOKENS
            GuardApp.FACEBOOK -> FB_PAUSE_TOKENS
            GuardApp.BATTLE_CATS -> emptyList()
        }
        if (haystacks.any { h -> pauseTokens.any { h.contains(it) } }) {
            return Classification(app, ScreenActivity.PAUSED_CREATING_OR_MESSAGING)
        }
        val videoTokens = when (app) {
            GuardApp.INSTAGRAM -> IG_VIDEO_TOKENS
            GuardApp.THREADS -> THREADS_VIDEO_TOKENS
            GuardApp.YOUTUBE -> YT_VIDEO_TOKENS
            GuardApp.FACEBOOK -> FB_VIDEO_TOKENS
            GuardApp.BATTLE_CATS -> emptyList()
        }
        if (haystacks.any { h -> videoTokens.any { h.contains(it) } }) {
            return Classification(app, ScreenActivity.ACTIVE_VIDEO)
        }
        return Classification(app, ScreenActivity.PASSIVE_BROWSE)
    }

    fun classify(ctx: ScreenContext, enabledApps: Set<GuardApp>): ScreenActivity =
        classifyWithApp(ctx, enabledApps).activity
}

data class TickOutcome(
    val shouldTriggerBlock: Boolean,
    val shouldDismissBlock: Boolean,
    val triggeredApp: GuardApp? = null,
    val triggeredImmediate: Boolean = false,
    val triggeredCooldownRemainingMs: Long = 0L,
)

/**
 * 狀態機（每個 App 各自獨立計時與解鎖寬限）：
 * - 支援「開啟就跳出（0 分鐘）」：進 App 若不在放行期內立刻觸發；解鎖後放行 3（或 5）分鐘，到期或離開 60 秒後重開再觸發。
 * - 支援「使用滿 N 分鐘」：IG/Threads/YT 僅計滑動（25 秒寬限）與看影片，遊戲計前景時間；離開 60 秒歸零。
 * - 長按遞增階數：10 → 20 → 30 秒，全部離開 15 分鐘或跨日歸零。
 */
class ScrollGuardEngine(
    initialHoldStage: Int = 0,
    initialDayKey: String = "",
    initialCooldownUntil: Map<GuardApp, Long> = emptyMap(),
) {
    companion object {
        const val SCROLL_GRACE_MS = 25_000L
        const val LEAVE_RESET_SESSION_MS = 60_000L
        const val LEAVE_RESET_ESCALATION_MS = 15 * 60_000L
        const val MAX_TICK_DELTA_MS = 5_000L

        fun holdDurationSeconds(stage: Int): Int = when {
            stage <= 0 -> 10
            stage == 1 -> 20
            else -> 30
        }
    }

    private data class AppSession(
        var accumulatedMs: Long = 0L,
        var grantLimitMs: Long? = null,
        var lastScrollMs: Long = Long.MIN_VALUE / 4,
        var leftAtMs: Long? = null,
        var reopenCooldownUntilMs: Long = 0L,
    )

    private val sessions = HashMap<GuardApp, AppSession>().apply {
        for ((app, untilMs) in initialCooldownUntil) {
            if (untilMs > 0L) put(app, AppSession(reopenCooldownUntilMs = untilMs))
        }
    }
    var holdStage: Int = initialHoldStage.coerceIn(0, 2)
        private set
    var activeBlockingApp: GuardApp? = null
        private set
    val blocking: Boolean get() = activeBlockingApp != null

    private var globalLeftAtMs: Long? = null
    private var inIgDirect = false
    private var lastTickMs: Long? = null
    private var lastDayKey: String = initialDayKey

    private fun session(app: GuardApp): AppSession = sessions.getOrPut(app) { AppSession() }

    fun accumulatedMsFor(app: GuardApp): Long = sessions[app]?.accumulatedMs ?: 0L
    fun cooldownUntilFor(app: GuardApp): Long = sessions[app]?.reopenCooldownUntilMs ?: 0L
    fun isInCooldown(app: GuardApp, nowMs: Long): Boolean = cooldownUntilFor(app) > nowMs
    fun hasAnyActiveSession(): Boolean = sessions.values.any { it.accumulatedMs > 0L || it.grantLimitMs != null }

    fun onScroll(app: GuardApp, nowMs: Long) {
        session(app).lastScrollMs = nowMs
    }

    fun clearScroll(app: GuardApp) {
        sessions[app]?.lastScrollMs = Long.MIN_VALUE / 4
    }

    fun holdSeconds(): Int = holdDurationSeconds(holdStage)

    fun tick(nowMs: Long, dayKey: String, classification: Classification, config: ScrollGuardConfig): TickOutcome {
        if (lastDayKey.isNotEmpty() && dayKey != lastDayKey) {
            holdStage = 0
            sessions.clear()
        }
        lastDayKey = dayKey

        val prev = lastTickMs
        lastTickMs = nowMs
        val delta = if (prev == null) 0L else (nowMs - prev).coerceIn(0L, MAX_TICK_DELTA_MS)

        if (!config.enabled) {
            val dismiss = blocking
            resetAll()
            return TickOutcome(false, dismiss)
        }

        val currentApp = if (classification.activity == ScreenActivity.OUTSIDE) null else classification.app

        // 檢查其他背景中的 App 是否已離開達 60 秒 -> 重設該 App 計時與放行視窗
        for ((app, s) in sessions) {
            if (app == currentApp) continue
            if (s.accumulatedMs > 0L || s.grantLimitMs != null) {
                if (s.leftAtMs == null) s.leftAtMs = nowMs
                if (nowMs - (s.leftAtMs ?: nowMs) >= LEAVE_RESET_SESSION_MS) {
                    s.accumulatedMs = 0L
                    s.grantLimitMs = null
                    s.leftAtMs = null
                }
            }
        }

        if (currentApp == null) {
            inIgDirect = false
            val dismiss = blocking
            activeBlockingApp = null
            if (globalLeftAtMs == null) globalLeftAtMs = nowMs
            if (nowMs - (globalLeftAtMs ?: nowMs) >= LEAVE_RESET_ESCALATION_MS) {
                holdStage = 0
            }
            return TickOutcome(false, dismiss)
        }

        // 在某個受監控的 App 內
        globalLeftAtMs = null
        val s = session(currentApp)
        s.leftAtMs = null

        // 若原本正在阻擋同一個 App，維持阻擋不動
        // IG 私訊：不計時，且開就擋、冷卻鎖都不阻擋；保留冷卻狀態，離開私訊後照原規則處理
        if (currentApp == GuardApp.INSTAGRAM && classification.igDirect) {
            val dismiss = activeBlockingApp != null
            activeBlockingApp = null
            s.lastScrollMs = Long.MIN_VALUE / 4
            inIgDirect = true
            return TickOutcome(false, dismiss)
        }
        val leavingIgDirect = inIgDirect
        inIgDirect = false

        if (activeBlockingApp == currentApp) {
            return TickOutcome(false, false)
        }
        // 若從另一個被擋住的 App 切過來，先清掉舊的阻擋標記再判斷新 App
        val switchedFromBlocked = activeBlockingApp != null && activeBlockingApp != currentApp
        if (switchedFromBlocked) activeBlockingApp = null

        val limitMin = config.limitMinutesFor(currentApp)

        // 情況 0：停手冷卻鎖（剛按「不滑了，回桌面」且仍在冷卻期內重開同一 App）-> 立刻阻擋，不給計時寬限
        val cooldownRemaining = (s.reopenCooldownUntilMs - nowMs).coerceAtLeast(0L)
        if (cooldownRemaining > 0L && s.grantLimitMs == null) {
            activeBlockingApp = currentApp
            return TickOutcome(
                shouldTriggerBlock = true,
                shouldDismissBlock = switchedFromBlocked,
                triggeredApp = currentApp,
                triggeredImmediate = true,
                triggeredCooldownRemainingMs = cooldownRemaining,
            )
        }
        if (s.reopenCooldownUntilMs > 0L && nowMs >= s.reopenCooldownUntilMs) {
            s.reopenCooldownUntilMs = 0L
        }

        // 情況 A：設定為「開啟就跳出（0 分鐘）」且目前不在解鎖後的放行期間 -> 立刻阻擋
        if (limitMin == ScrollGuardConfig.IMMEDIATE && s.grantLimitMs == null) {
            activeBlockingApp = currentApp
            return TickOutcome(
                shouldTriggerBlock = true,
                shouldDismissBlock = switchedFromBlocked,
                triggeredApp = currentApp,
                triggeredImmediate = true,
            )
        }

        // 情況 B：計時模式（N 分鐘），或「開啟就跳出」解鎖後的放行倒數期間
        if (classification.activity == ScreenActivity.PAUSED_CREATING_OR_MESSAGING) {
            return TickOutcome(false, switchedFromBlocked)
        }

        val scrollingRecently = (nowMs - s.lastScrollMs) <= SCROLL_GRACE_MS
        val shouldCount = currentApp.countForegroundDirectly ||
            classification.activity == ScreenActivity.ACTIVE_VIDEO ||
            scrollingRecently
        if (shouldCount && delta > 0L && !leavingIgDirect) {
            s.accumulatedMs += delta
        }

        val effectiveLimitMs = s.grantLimitMs ?: (limitMin.coerceAtLeast(1) * 60_000L)
        if (s.accumulatedMs >= effectiveLimitMs) {
            activeBlockingApp = currentApp
            s.grantLimitMs = null
            return TickOutcome(
                shouldTriggerBlock = true,
                shouldDismissBlock = switchedFromBlocked,
                triggeredApp = currentApp,
                triggeredImmediate = (limitMin == ScrollGuardConfig.IMMEDIATE),
            )
        }
        return TickOutcome(false, switchedFromBlocked)
    }

    fun onUnlocked(app: GuardApp, grantMinutes: Int?, config: ScrollGuardConfig, usedHold: Boolean) {
        if (activeBlockingApp == app) activeBlockingApp = null
        val s = session(app)
        s.accumulatedMs = 0L
        s.reopenCooldownUntilMs = 0L
        val appLimit = config.limitMinutesFor(app)
        s.grantLimitMs = when {
            grantMinutes != null -> grantMinutes.coerceAtLeast(1) * 60_000L
            appLimit == ScrollGuardConfig.IMMEDIATE -> ScrollGuardConfig.DEFAULT_GRANT_MINUTES * 60_000L
            else -> null
        }
        if (usedHold) holdStage = (holdStage + 1).coerceAtMost(2)
    }

    fun onStoppedToHome(app: GuardApp, nowMs: Long = 0L, config: ScrollGuardConfig? = null) {
        if (activeBlockingApp == app) activeBlockingApp = null
        val s = session(app)
        s.accumulatedMs = 0L
        s.grantLimitMs = null
        if (config != null) {
            s.reopenCooldownUntilMs = if (config.reopenCooldownMinutes > 0 && nowMs > 0L) {
                nowMs + config.reopenCooldownMinutes * 60_000L
            } else {
                0L
            }
        }
    }

    /** 半夜阻擋在非監控 App／桌面通過長按時，仍推進長按遞增階數。 */
    fun advanceHoldStage() {
        holdStage = (holdStage + 1).coerceAtMost(2)
    }

    fun onDismissedExternally() {
        activeBlockingApp = null
    }

    fun resetAll() {
        activeBlockingApp = null
        sessions.clear()
        globalLeftAtMs = null
        lastTickMs = null
    }
}

/** 三種互動阻擋模式的輪流計算。 */
object RotationLogic {
    private val ORDER = listOf(ActiveBlockType.HOLD, ActiveBlockType.PHRASE, ActiveBlockType.MATH)

    fun pick(mode: BlockMode, cursor: Int): Pair<ActiveBlockType, Int> = when (mode) {
        BlockMode.ROTATE -> {
            val idx = ((cursor % ORDER.size) + ORDER.size) % ORDER.size
            ORDER[idx] to ((idx + 1) % ORDER.size)
        }
        BlockMode.HOLD -> ActiveBlockType.HOLD to cursor
        BlockMode.PHRASE -> ActiveBlockType.PHRASE to cursor
        BlockMode.MATH -> ActiveBlockType.MATH to cursor
    }
}

/** 防複製貼上判斷：單次輸入突然暴增超過 3 字視為貼上。 */
object AntiPasteLogic {
    const val MAX_SINGLE_INSERT = 3
    fun isSuspectedPaste(before: String, after: String): Boolean =
        (after.length - before.length) > MAX_SINGLE_INSERT
}

/** 心算挑戰題目產生與驗證（兩位數加減，答案保證正整數）。 */
data class MathProblem(val a: Int, val b: Int, val isAdd: Boolean) {
    val answer: Int get() = if (isAdd) a + b else a - b
    fun display(): String = if (isAdd) "$a + $b = ?" else "$a − $b = ?"
}

object MathChallengeLogic {
    const val REQUIRED_STREAK = 3

    fun generate(rng: Random = Random()): MathProblem {
        val isAdd = rng.nextBoolean()
        return if (isAdd) {
            val a = 12 + rng.nextInt(78) // 12..89
            val b = 12 + rng.nextInt(78) // 12..89
            MathProblem(a, b, true)
        } else {
            val a = 30 + rng.nextInt(70) // 30..99
            val maxB = (a - 11).coerceAtLeast(12)
            val b = 12 + rng.nextInt((maxB - 11).coerceAtLeast(1))
            MathProblem(a, b, false)
        }
    }

    fun isCorrect(problem: MathProblem, input: String): Boolean =
        input.trim().toIntOrNull() == problem.answer
}


/** 暫態系統／遊戲覆蓋套件過濾（Google Play Games 橫幅、Samsung Game Booster 等）。 */
object TransientOverlayFilter {
    private val IGNORED = setOf(
        "com.android.systemui",
        "com.google.android.gms",
        "com.google.android.play.games",
        "com.samsung.android.game.gametools",
        "com.samsung.android.game.gos",
        "com.samsung.android.game.gamehome",
        "com.samsung.android.app.cocktailbarservice",
    )

    /** 忽略自家 App 與暫態覆蓋套件；桌面 Launcher 與一般 App 不可忽略，確保切離目標 App 時正常解除。 */
    fun isIgnoredPackage(pkg: String?, ownPkg: String): Boolean {
        if (pkg.isNullOrBlank()) return true
        return pkg == ownPkg || pkg in IGNORED
    }
}

/** 視窗快照（供純邏輯 ForegroundWindowResolver 解析前景套件，避免背景視窗劫持）。 */
data class AppWindowSnapshot(
    val packageName: String?,
    val isActiveOrFocused: Boolean,
    val hasRoot: Boolean,
)

/**
 * 決定目前真正的前景套件：
 * 1. 先看有 isActive || isFocused 的應用視窗：
 *    - 若有非忽略套件且 hasRoot，直接採用。
 *    - 若存在 isActive || isFocused 的應用視窗但 root == null（全螢幕原生遊戲 OpenGL/SurfaceView 非常常見），
 *      絕不可退回抓背景非作用中視窗（例如背後的 Play 商店或 One UI 桌面），應改看 rootInActiveWindow 或 lastPackageName！
 * 2. 否則再看 rootInActiveWindow（非忽略套件）。
 * 3. 若無作用中視窗（僅有一般背景視窗），才退回非忽略的背景視窗，最後才是 lastPackageName。
 */
object ForegroundWindowResolver {
    fun resolve(
        appWindows: List<AppWindowSnapshot>,
        rootInActiveWindowPkg: String?,
        lastPackageName: String?,
        ownPkg: String,
    ): String? {
        val activeWindows = appWindows.filter { it.isActiveOrFocused }
        // 1. 作用中視窗若有明確的非忽略套件，優先採用
        val activeWithPkg = activeWindows.firstOrNull {
            it.hasRoot && !TransientOverlayFilter.isIgnoredPackage(it.packageName, ownPkg)
        }
        if (activeWithPkg != null) return activeWithPkg.packageName

        // 2. rootInActiveWindow 若為非忽略套件，採用
        if (!TransientOverlayFilter.isIgnoredPackage(rootInActiveWindowPkg, ownPkg)) {
            return rootInActiveWindowPkg
        }

        // 3. 若存在作用中視窗（但 root == null 或屬暫態覆蓋），絕不可抓背後非作用中的 Play 商店／桌面冒充前景
        val hasOpaqueActiveWindow = activeWindows.any { !it.hasRoot || TransientOverlayFilter.isIgnoredPackage(it.packageName, ownPkg) }
        if (hasOpaqueActiveWindow) {
            return lastPackageName?.takeUnless { TransientOverlayFilter.isIgnoredPackage(it, ownPkg) }
        }

        // 4. 沒有任何作用中視窗時，才退回非忽略的一般視窗，最後再退回 lastPackageName
        val fallbackWindow = appWindows.firstOrNull {
            it.hasRoot && !TransientOverlayFilter.isIgnoredPackage(it.packageName, ownPkg)
        }
        return fallbackWindow?.packageName
            ?: lastPackageName?.takeUnless { TransientOverlayFilter.isIgnoredPackage(it, ownPkg) }
    }
}
