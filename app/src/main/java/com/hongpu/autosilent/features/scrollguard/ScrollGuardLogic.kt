package com.hongpu.autosilent.features.scrollguard

import java.util.Random

/** 防無意識滑動監控的目標 App。 */
enum class GuardApp(val pkg: String, val label: String, val prefKey: String) {
    INSTAGRAM("com.instagram.android", "Instagram", "watch_ig"),
    THREADS("com.instagram.barcelona", "Threads", "watch_threads"),
    YOUTUBE("com.google.android.youtube", "YouTube", "watch_yt");

    companion object {
        fun fromPackage(pkg: String?): GuardApp? = values().firstOrNull { it.pkg == pkg }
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

/** 設定值（純資料）。 */
data class ScrollGuardConfig(
    val enabled: Boolean = false,
    val watchInstagram: Boolean = true,
    val watchThreads: Boolean = true,
    val watchYoutube: Boolean = true,
    val limitMinutes: Int = 3,
    val mode: BlockMode = BlockMode.ROTATE,
    val marqueeText: String = DEFAULT_MARQUEE,
    val phraseText: String = DEFAULT_PHRASE,
) {
    fun enabledApps(): Set<GuardApp> = buildSet {
        if (watchInstagram) add(GuardApp.INSTAGRAM)
        if (watchThreads) add(GuardApp.THREADS)
        if (watchYoutube) add(GuardApp.YOUTUBE)
    }

    companion object {
        const val DEFAULT_MARQUEE = "你已經無意識滑超過 3 分鐘了 ・ 先停一下，想想原本要幹嘛"
        const val DEFAULT_PHRASE = "我確定要再滑三分鐘"
        val LIMIT_OPTIONS = listOf(1, 2, 3, 5, 10)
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
)

enum class ScreenActivity {
    OUTSIDE,
    PAUSED_CREATING_OR_MESSAGING,
    ACTIVE_VIDEO,
    PASSIVE_BROWSE,
}

/** 區分「無意識滑動／看影片」與「發文／傳訊息／輸入中」。 */
object ContextClassifier {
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

    fun classify(ctx: ScreenContext, enabledApps: Set<GuardApp>): ScreenActivity {
        if (!ctx.screenInteractive || ctx.masterPaused) return ScreenActivity.OUTSIDE
        val app = GuardApp.fromPackage(ctx.packageName) ?: return ScreenActivity.OUTSIDE
        if (app !in enabledApps) return ScreenActivity.OUTSIDE
        if (ctx.imeVisible || ctx.editableFocused) return ScreenActivity.PAUSED_CREATING_OR_MESSAGING

        val haystacks = buildList {
            ctx.className?.lowercase()?.let { add(it) }
            ctx.viewIds.forEach { add(it.lowercase()) }
        }
        val pauseTokens = when (app) {
            GuardApp.INSTAGRAM -> IG_PAUSE_TOKENS
            GuardApp.THREADS -> THREADS_PAUSE_TOKENS
            GuardApp.YOUTUBE -> YT_PAUSE_TOKENS
        }
        if (haystacks.any { h -> pauseTokens.any { h.contains(it) } }) {
            return ScreenActivity.PAUSED_CREATING_OR_MESSAGING
        }
        val videoTokens = when (app) {
            GuardApp.INSTAGRAM -> IG_VIDEO_TOKENS
            GuardApp.THREADS -> THREADS_VIDEO_TOKENS
            GuardApp.YOUTUBE -> YT_VIDEO_TOKENS
        }
        if (haystacks.any { h -> videoTokens.any { h.contains(it) } }) {
            return ScreenActivity.ACTIVE_VIDEO
        }
        return ScreenActivity.PASSIVE_BROWSE
    }
}

data class TickOutcome(
    val shouldTriggerBlock: Boolean,
    val shouldDismissBlock: Boolean,
    val accumulatedMs: Long,
    val limitMs: Long,
)

/** 狀態機：計時、25 秒滑動寬限、60 秒離場重設、15 分鐘／跨日長按階數重設。 */
class ScrollGuardEngine(initialHoldStage: Int = 0, initialDayKey: String = "") {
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

    var accumulatedMs: Long = 0L
        private set
    var customLimitMs: Long? = null
        private set
    var holdStage: Int = initialHoldStage.coerceIn(0, 2)
        private set
    var blocking: Boolean = false
        private set

    private var lastScrollMs: Long = Long.MIN_VALUE / 4
    private var leftAtMs: Long? = null
    private var lastTickMs: Long? = null
    private var lastDayKey: String = initialDayKey

    fun onScroll(nowMs: Long) {
        lastScrollMs = nowMs
    }

    fun currentLimitMs(config: ScrollGuardConfig): Long =
        customLimitMs ?: (config.limitMinutes.coerceAtLeast(1) * 60_000L)

    fun holdSeconds(): Int = holdDurationSeconds(holdStage)

    fun tick(nowMs: Long, dayKey: String, activity: ScreenActivity, config: ScrollGuardConfig): TickOutcome {
        if (lastDayKey.isNotEmpty() && dayKey != lastDayKey) {
            holdStage = 0
            accumulatedMs = 0L
            customLimitMs = null
        }
        lastDayKey = dayKey

        val prev = lastTickMs
        lastTickMs = nowMs
        val delta = if (prev == null) 0L else (nowMs - prev).coerceIn(0L, MAX_TICK_DELTA_MS)
        val limit = currentLimitMs(config)

        if (!config.enabled) {
            val dismiss = blocking
            blocking = false
            accumulatedMs = 0L
            customLimitMs = null
            leftAtMs = null
            return TickOutcome(false, dismiss, 0L, limit)
        }

        if (activity == ScreenActivity.OUTSIDE) {
            val dismiss = blocking
            if (blocking) blocking = false
            if (leftAtMs == null) leftAtMs = nowMs
            val away = nowMs - (leftAtMs ?: nowMs)
            if (away >= LEAVE_RESET_SESSION_MS) {
                accumulatedMs = 0L
                customLimitMs = null
            }
            if (away >= LEAVE_RESET_ESCALATION_MS) {
                holdStage = 0
            }
            return TickOutcome(false, dismiss, accumulatedMs, currentLimitMs(config))
        }

        // 在目標 App 內
        leftAtMs = null

        if (blocking) {
            return TickOutcome(false, false, accumulatedMs, limit)
        }

        if (activity == ScreenActivity.PAUSED_CREATING_OR_MESSAGING) {
            return TickOutcome(false, false, accumulatedMs, limit)
        }

        val scrollingRecently = (nowMs - lastScrollMs) <= SCROLL_GRACE_MS
        val shouldCount = activity == ScreenActivity.ACTIVE_VIDEO || scrollingRecently
        if (shouldCount && delta > 0L) {
            accumulatedMs += delta
        }

        if (accumulatedMs >= limit) {
            blocking = true
            return TickOutcome(true, false, accumulatedMs, limit)
        }
        return TickOutcome(false, false, accumulatedMs, limit)
    }

    fun onUnlocked(grantMinutes: Int?, usedHold: Boolean) {
        blocking = false
        accumulatedMs = 0L
        customLimitMs = grantMinutes?.let { it.coerceAtLeast(1) * 60_000L }
        if (usedHold) holdStage = (holdStage + 1).coerceAtMost(2)
    }

    fun onStoppedToHome() {
        blocking = false
        accumulatedMs = 0L
        customLimitMs = null
    }

    fun onDismissedExternally() {
        blocking = false
    }

    fun resetAll() {
        blocking = false
        accumulatedMs = 0L
        customLimitMs = null
        leftAtMs = null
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
