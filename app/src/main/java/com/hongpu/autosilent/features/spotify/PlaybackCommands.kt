package com.hongpu.autosilent.features.spotify

/**
 * v2.14：隨機播放、循環、從頭播放、以及「先調隨機再播清單」複合指令的內建規則（純邏輯）。
 *
 * 只在 [LocalIntentParser] 既有規則都沒判斷出來時才會被呼叫，所以不會改變原本的歌名／清單／控制指令。
 * 依使用者要求，**沒有**「順序播放」指令。
 */
object PlaybackCommands {
    private val TAIL = Regex("(?:吧|啦|喔|哦|囉|好了|謝謝|好嗎|好不好)+$")

    private fun compact(s: String) = s.replace(Regex("\\s+"), "").lowercase().replace(TAIL, "")

    private val SHUFFLE_ON = setOf(
        "開隨機", "開啟隨機", "打開隨機", "啟用隨機", "開隨機播放", "開啟隨機播放", "打開隨機播放", "啟用隨機播放",
        "開隨機模式", "開啟隨機模式", "打開隨機模式", "隨機播放", "隨機播", "隨機放", "開始隨機播放", "shuffleon",
        "turnonshuffle", "enableshuffle")
    private val SHUFFLE_OFF = setOf(
        "關隨機", "關閉隨機", "關掉隨機", "取消隨機", "不要隨機", "關隨機播放", "關閉隨機播放", "關掉隨機播放", "取消隨機播放",
        "不要隨機播放", "停用隨機播放", "關隨機模式", "關閉隨機模式", "關掉隨機模式", "取消隨機模式", "shuffleeoff", "shuffleoff",
        "turnoffshuffle", "disableshuffle")
    private val REPEAT_TRACK = setOf(
        "單曲循環", "單曲重複", "單曲重複播放", "重複播放這首", "重複這首", "重複播放這一首", "重複這一首", "這首重複播放",
        "這首循環", "循環這首", "循環播放這首", "repeattrack", "repeatone", "repeatthis", "repeatthissong")
    private val REPEAT_CONTEXT = setOf(
        "清單循環", "歌單循環", "全部循環", "循環播放", "開啟循環", "打開循環", "開循環", "循環播放清單", "循環播放歌單", "清單循環播放", "歌單循環播放", "重複播放清單",
        "全部重複", "循環模式", "repeatall", "repeatcontext", "repeatplaylist", "repeaton")
    private val REPEAT_OFF = setOf(
        "關閉循環", "取消循環", "關掉循環", "不要循環", "關閉循環播放", "取消循環播放", "關掉循環播放", "停止循環",
        "關閉重複播放", "取消重複播放", "不要重複播放", "repeatoff", "turnoffrepeat", "disablerepeat")
    private val RESTART = setOf(
        "從頭播", "從頭播放", "從頭開始", "從頭開始播", "從頭開始播放", "從頭聽", "從頭開始聽", "從頭放", "重頭播", "重頭播放",
        "重頭開始", "重頭開始播", "重頭開始播放", "重新播放", "重新播", "這首從頭播", "這首從頭播放", "這首從頭開始",
        "這首從頭開始播", "這首重新播放", "restart", "restartthissong", "playfrombeginning", "startover")

    // ---------- 複合指令 ----------

    private const val PLAY_VERB = "(?:播放|播|放|聽)"
    private val SHUFFLE_ON_COMBO = listOf(
        // 開隨機播 2026／開啟隨機播放 2026／開隨機再放 2026／先打開隨機然後播…
        Regex("^(?:先\\s*)?(?:開啟|打開|啟用|開)\\s*隨機(?:\\s*播放|\\s*模式)?\\s*(?:再|然後|之後|接著)?\\s*(?:$PLAY_VERB|換成|換到|換)?\\s*(?:一下\\s*)?(.+)$"),
        // 隨機播放 2026／隨機播按讚
        Regex("^隨機\\s*(?:播放|播|放)\\s*(.+)$"),
        Regex("^shuffle\\s*(?:on\\s*)?(?:and\\s*)?play\\s+(.+)$", RegexOption.IGNORE_CASE),
    )
    private val SHUFFLE_OFF_COMBO = listOf(
        Regex("^(?:先\\s*)?(?:關閉|關掉|取消|停用|不要|關)\\s*隨機(?:\\s*播放|\\s*模式)?\\s*(?:再|然後|之後|接著)?\\s*(?:$PLAY_VERB|換成|換到|換)?\\s*(?:一下\\s*)?(.+)$"),
        Regex("^shuffle\\s*off\\s*(?:and\\s*)?play\\s+(.+)$", RegexOption.IGNORE_CASE),
    )
    private val RESTART_COMBO = listOf(
        Regex("^(?:從|重)頭\\s*(?:開始)?\\s*(?:$PLAY_VERB)?\\s*(?:一下\\s*)?(.+)$"),
        Regex("^重新\\s*$PLAY_VERB\\s*(?:一下\\s*)?(.+)$"),
    )

    /** 複合指令的對象不像清單時不要攔截（例如「重頭戲」這類歌名）。 */
    private val NOT_TARGET = Regex("^(?:戲|的|了|是|看)")

    /** 只有「單獨一句」的隨機／循環／從頭指令。 */
    fun parseBare(raw: String): VoiceIntent? {
        val s = LocalIntentParser.normalize(StopWord.strip(raw)).replace(TAIL, "").trim()
        if (s.isEmpty()) return null
        val bare = compact(s)
        when (bare) {
            in SHUFFLE_ON -> return VoiceIntent.SetShuffle(true)
            in SHUFFLE_OFF -> return VoiceIntent.SetShuffle(false)
            in REPEAT_TRACK -> return VoiceIntent.SetRepeat("track")
            in REPEAT_CONTEXT -> return VoiceIntent.SetRepeat("context")
            in REPEAT_OFF -> return VoiceIntent.SetRepeat("off")
            in RESTART -> return VoiceIntent.RestartCurrent
        }
        return null
    }

    /** 只有複合指令。 */
    fun parseCompound(raw: String): VoiceIntent? = parse(raw)?.takeIf { it is VoiceIntent.PlayCollection }

    /** 單獨指令＋複合指令。 */
    fun parse(raw: String): VoiceIntent? {
        parseBare(raw)?.let { return it }
        val s = LocalIntentParser.normalize(StopWord.strip(raw)).replace(TAIL, "").trim()
        if (s.isEmpty()) return null
        for (re in SHUFFLE_OFF_COMBO) target(re, s)?.let { return VoiceIntent.PlayCollection(it, shuffle = false) }
        for (re in SHUFFLE_ON_COMBO) target(re, s)?.let { return VoiceIntent.PlayCollection(it, shuffle = true) }
        // 「從頭播」只接清單：後面若還有播放動詞以外的控制字就不管
        for (re in RESTART_COMBO) target(re, s)?.let { t -> if (!NOT_TARGET.containsMatchIn(t)) return VoiceIntent.PlayCollection(t, fromStart = true) }
        return null
    }

    private fun target(re: Regex, s: String): String? {
        val t = re.find(s)?.groupValues?.get(1)?.trim()?.replace(TAIL, "")?.trim() ?: return null
        if (t.isEmpty() || compact(t).length < 1) return null
        // 「從頭開始播放」之類：剩下的只是播放動詞
        if (compact(t) in setOf("播放", "播", "放", "聽", "開始", "開始播放")) return null
        return t
    }

    /** v2.20：整句只說「取消」→ 停止收音、繼續播放音樂。只認整句，「取消隨機」等指令不受影響。 */
    private val CANCEL = setOf("取消", "取消收音", "取消點歌", "取消語音", "先取消", "我要取消", "cancel")

    fun isCancel(raw: String): Boolean {
        val s = LocalIntentParser.normalize(StopWord.strip(raw)).replace(Regex("[\\p{Punct}，。！？、～~…]"), "")
        return compact(s) in CANCEL
    }

    /** 「已按讚的歌曲」的常見說法（沒設定關鍵字也能用）。 */
    private val LIKED_WORDS = setOf(
        "按讚", "按讚的歌", "按讚的歌曲", "按讚歌曲", "已按讚", "已按讚的歌", "已按讚的歌曲", "按讚清單", "喜歡的歌", "喜歡的歌曲",
        "我喜歡的歌", "我喜歡的歌曲", "讚過的歌", "按過讚的歌", "liked", "likedsongs", "liked songs")

    fun isLikedWord(s: String): Boolean {
        val k = s.lowercase().replace(Regex("[\\s\\p{Punct}，。]"), "").removeSuffix("歌單").removeSuffix("播放清單").removeSuffix("清單")
        return k in LIKED_WORDS || s.lowercase().trim() in LIKED_WORDS
    }
}

/** v2.14：播放請求內容與起播位置（純邏輯，可測試）。 */
object PlaybackBodies {
    fun isCollection(uri: String) = uri.endsWith(":collection") || uri == "spotify:collection"
    fun isPlaylist(uri: String) = uri.startsWith("spotify:playlist:")

    private val TRACK_URI = Regex("^spotify:track:[A-Za-z0-9]+$")

    /**
     * context_uri 播放內容；[offsetPosition] 只對播放清單有效（已按讚的歌曲不支援位置 offset）。
     * [offsetUri]：從指定的那首歌開始（v2.20：已按讚的歌曲「從頭播」＝從最新按讚、清單最上面那首開始）；優先於位置。
     */
    fun context(uri: String, offsetPosition: Int? = null, offsetUri: String? = null): String = when {
        offsetUri != null && TRACK_URI.matches(offsetUri) ->
            "{\"context_uri\":\"$uri\",\"offset\":{\"uri\":\"$offsetUri\"}}"
        offsetPosition != null && offsetPosition >= 0 && !isCollection(uri) ->
            "{\"context_uri\":\"$uri\",\"offset\":{\"position\":$offsetPosition}}"
        else -> "{\"context_uri\":\"$uri\"}"
    }

    /** 已按讚的歌曲說「從頭播」時，要先查出最新按讚的那首（清單最上面那首）當起點。 */
    fun needsNewestLiked(uri: String, fromStart: Boolean) = fromStart && isCollection(uri)

    /**
     * 起播位置：從頭 → 0；開隨機且是已知曲目數 > 1 的播放清單 → 隨機位置；否則 null（照 Spotify 預設）。
     * 已按讚的歌曲不帶 offset。
     */
    fun startOffset(uri: String, shuffle: Boolean?, fromStart: Boolean, trackCount: Int?, random: (Int) -> Int = { kotlin.random.Random.nextInt(it) }): Int? {
        if (isCollection(uri)) return null
        if (fromStart) return if (isPlaylist(uri)) 0 else null
        if (shuffle == true && isPlaylist(uri) && trackCount != null && trackCount > 1) return random(trackCount).coerceIn(0, trackCount - 1)
        return null
    }
}
