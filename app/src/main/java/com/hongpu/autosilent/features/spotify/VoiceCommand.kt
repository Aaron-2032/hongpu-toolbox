package com.hongpu.autosilent.features.spotify

import org.json.JSONArray
import org.json.JSONObject

/** 純邏輯（可單元測試）：「說完 OK 才結束」、語音指令解析（內建規則＋AI 回應解析）、歌單／歌手挑選。 */

// ---------------- 停止詞 ----------------

object StopWord {
    sealed class Result {
        /** 偵測到結尾的 OK，[text] 是拿掉 OK 之後的內容。 */
        data class Detected(val text: String) : Result()
        /** 只有說「OK」，前面沒內容。 */
        object OnlyStop : Result()
        object None : Result()
    }

    // 只認 OK 類（不認「好」，「好久不見」「好想你」才不會被切斷）
    private val TAIL = Regex(
        "(?i)(?<![a-z])(?:ok(?:ay)?|o\\s*\\.\\s*k\\.?|okey|歐\\s*[kK克]|欧\\s*[kK克]|喔\\s*[kK])[\\s\\p{Punct}，。！？、～~…]*$"
    )

    fun check(text: String): Result {
        val m = TAIL.find(text) ?: return Result.None
        val before = text.substring(0, m.range.first).trim().trimEnd(',', '，', '、', '。', '.', ' ')
        return if (before.isBlank()) Result.OnlyStop else Result.Detected(before.trim())
    }

    /** 沒偵測到就原樣回傳；偵測到就拿掉結尾 OK。 */
    fun strip(text: String): String = when (val r = check(text)) {
        is Result.Detected -> r.text
        Result.OnlyStop -> ""
        Result.None -> text.trim()
    }
}

/** 多段辨識結果累積：每一次 SpeechRecognizer 結束（說話停頓）就收一段，繼續聽。每段可帶 N-best 候選。 */
class VoiceBuffer {
    private val segments = ArrayList<String>()
    private val alts = ArrayList<List<String>>()
    val text: String get() = segments.joinToString(" ")
    val isEmpty: Boolean get() = segments.isEmpty()

    /** 加上目前這段的即時（partial）結果，顯示／偵測用，不寫入。 */
    fun preview(partial: String?): String =
        (segments + listOfNotNull(partial?.trim()?.takeIf { it.isNotEmpty() })).joinToString(" ")

    /** 收一段；[alternatives] 是辨識引擎給的其他候選（第 1 個＝[segment]）。 */
    fun commit(segment: String?, alternatives: List<String> = emptyList()) {
        val s = segment?.trim()?.takeIf { it.isNotEmpty() } ?: return
        segments += s
        alts += (listOf(s) + alternatives.map { it.trim() }).filter { it.isNotEmpty() }.distinct()
    }

    /** 拿掉最後一段（例如那段只是單獨一個「OK」）。 */
    fun dropLast() { if (segments.isNotEmpty()) { segments.removeAt(segments.size - 1); alts.removeAt(alts.size - 1) } }
    fun clear() { segments.clear(); alts.clear() }

    /**
     * N-best 整句候選：第一個是主要結果，接著每次只把「一段」換成它的其他候選。
     * 每個候選都拿掉結尾的 OK，空的與重複的不要，最多 [max] 個。
     */
    fun candidates(partial: String? = null, max: Int = 5): List<String> {
        val segs = segments + listOfNotNull(partial?.trim()?.takeIf { it.isNotEmpty() })
        val segAlts = alts + listOfNotNull(partial?.trim()?.takeIf { it.isNotEmpty() }?.let { listOf(it) })
        val out = LinkedHashSet<String>()
        fun add(list: List<String>) { StopWord.strip(list.joinToString(" ")).takeIf { it.isNotBlank() }?.let { out += it } }
        add(segs)
        // 先換最後一段（通常是歌名那段）的候選
        for (i in segAlts.indices.reversed()) {
            for (alt in segAlts[i].drop(1)) {
                if (out.size >= max) return out.toList()
                add(segs.toMutableList().also { it[i] = alt })
            }
        }
        return out.take(max)
    }
}

/** 收音安全上限：連續安靜 [maxSilenceMs] 或總長 [maxTotalMs] 就不再自動重聽。 */
data class ListenLimits(val maxTotalMs: Long = 40_000, val maxSilenceMs: Long = 12_000) {
    fun shouldStop(startedAt: Long, lastSpeechAt: Long, now: Long) =
        now - startedAt >= maxTotalMs || now - lastSpeechAt >= maxSilenceMs
}

/**
 * 「說完 OK 才結束」的接續規則（每次辨識引擎結束一段時決定下一步）。
 *
 * 舊版問題：每段沒聽到（NO_MATCH／SPEECH_TIMEOUT）就立刻重開辨識，而「沒聽到」的計數在
 * 每次引擎就緒時歸零，等於只靠 25 秒上限才停 → 停頓時每幾秒就「失敗音＋開始音」一輪，
 * 重開那 0.3～1 秒麥克風是關的，話就被吃掉。
 *
 * 新規則：只有「真的有新文字」才算有在說話；連續 [maxEmptyRestarts] 次空白就收尾
 * （已經有內容 → 直接執行；完全沒內容 → 結束並提示），不會無限重聽。
 */
class ContinuationPolicy(
    private val maxEmptyRestarts: Int = 2,
    private val limits: ListenLimits = ListenLimits(),
) {
    enum class Next { CONTINUE, FINISH, GIVE_UP }

    private var startedAt = 0L
    private var lastTextAt = 0L
    var emptyRestarts = 0; private set
    var restarts = 0; private set

    fun start(now: Long) { startedAt = now; lastTextAt = now; emptyRestarts = 0; restarts = 0 }

    /** 收到新的（非空、跟上次不同的）即時文字。 */
    fun onText(now: Long) { lastTextAt = now; emptyRestarts = 0 }

    /** 一段結束、還沒說 OK：[gotText] = 這一段有沒有聽到任何字，[hasContent] = 目前累積的內容是否非空。 */
    fun onSegmentEnd(now: Long, gotText: Boolean, hasContent: Boolean): Next {
        if (gotText) onText(now) else emptyRestarts++
        val stop = emptyRestarts > maxEmptyRestarts || limits.shouldStop(startedAt, lastTextAt, now)
        if (!stop) { restarts++; return Next.CONTINUE }
        return if (hasContent) Next.FINISH else Next.GIVE_UP
    }
}

// ---------------- 指令模型 ----------------

sealed class VoiceIntent {
    data class PlayTrack(val query: String) : VoiceIntent()
    data class QueueTrack(val query: String) : VoiceIntent()
    data class PlayPlaylist(val query: String) : VoiceIntent()
    data class PlayArtist(val query: String) : VoiceIntent()
    /** 直接播放某個清單／已按讚的歌曲（自訂語音關鍵字命中）。 */
    data class PlayContextUri(val uri: String, val name: String) : VoiceIntent()
    object NextTrack : VoiceIntent() { override fun toString() = "NextTrack" }
    object PreviousTrack : VoiceIntent() { override fun toString() = "PreviousTrack" }
    object Pause : VoiceIntent() { override fun toString() = "Pause" }
    object Resume : VoiceIntent() { override fun toString() = "Resume" }
    /** v2.14：開／關隨機播放。 */
    data class SetShuffle(val on: Boolean) : VoiceIntent()
    /** v2.14：循環模式（track＝單曲、context＝清單、off＝關閉）。 */
    data class SetRepeat(val mode: String) : VoiceIntent()
    /** v2.14：目前這首從頭播（seek 0）。 */
    object RestartCurrent : VoiceIntent() { override fun toString() = "RestartCurrent" }
    /** v2.14：複合指令，先調隨機（[shuffle]）或從頭（[fromStart]），再播後面的清單／已按讚的歌曲。 */
    data class PlayCollection(val target: String, val shuffle: Boolean? = null, val fromStart: Boolean = false) : VoiceIntent()

    fun label(): String = when (this) {
        is PlayTrack -> "播放歌曲「$query」"
        is QueueTrack -> "加入待播「$query」"
        is PlayPlaylist -> if (query.isBlank()) "播放歌單" else "播放歌單「$query」"
        is PlayArtist -> "播放「$query」的歌"
        is PlayContextUri -> "播放清單「$name」"
        NextTrack -> "下一首"
        PreviousTrack -> "上一首"
        Pause -> "暫停"
        Resume -> "繼續播放"
        is SetShuffle -> if (on) "開啟隨機播放" else "關閉隨機播放"
        is SetRepeat -> when (mode) { "track" -> "單曲循環"; "off" -> "關閉循環"; else -> "清單循環" }
        RestartCurrent -> "從頭播放"
        is PlayCollection -> (if (shuffle == true) "開隨機播放 " else if (shuffle == false) "關隨機播放 " else if (fromStart) "從頭播放 " else "播放 ") + "「$target」"
    }
}

/** 內建快速規則（不需要任何 API Key，0 延遲）。 */
object LocalIntentParser {
    private val PUNCT = Regex("[，。！？、,.!?「」『』\"“”'‘’～~：:；;…]")
    private val POLITE = Regex("^(?:可以|能不能|能|麻煩|請|拜託)?\\s*(?:幫我|替我|給我)?\\s*")
    private val TAIL_PARTICLE = Regex("(?:吧|啦|喔|哦|囉|好了|謝謝|好嗎|好不好)+$")

    private val NEXT = setOf("下一首", "下一首歌", "跳過", "跳過這首", "換下一首", "換一首", "切歌", "跳下一首", "播下一首", "放下一首", "next", "skip", "nextsong")
    private val PREV = setOf("上一首", "上一首歌", "回上一首", "播上一首", "放上一首", "換上一首", "previous", "previoussong")
    private val PAUSE = setOf("暫停", "停一下", "暫停一下", "先暫停", "暫停播放", "停止", "停止播放", "停", "pause", "stop")
    private val RESUME = setOf("繼續", "繼續播", "繼續播放", "繼續放", "恢復播放", "恢復", "播放",
        "馬上播放", "立刻播放", "立即播放", "現在播放", "直接播放", "馬上播", "立刻播", "現在播", "直接播", "playnow", "resume", "continue")

    private val QUEUE_PREFIX = Regex(
        "^(?:下一首(?:歌)?\\s*(?:要|請|就)?\\s*(?:(?:播放|播|放|聽)(?=\\s*\\S{2,}))?|排隊(?:播)?|待播|插播|加入(?:待播)?序列|加入佇列|加入待播|放到序列|放到佇列|放到待播|加入待播清單|放序列|放進序列|放進佇列|加到(?:待播)?序列|加到待播|加到佇列|待會(?:兒)?(?:播|放)|等一下(?:播|放)|等等(?:播|放)|等下(?:播|放)|接著(?:播|放)|然後(?:播|放))\\s*(.+)$"
    )
    private val QUEUE_SUFFIX = Regex("^(?:把)?\\s*(.+?)\\s*(?:加入|加到|放進|放到|排進|放)(?:待播)?(?:序列|佇列|待播清單|待播)$")

    private const val PL_VERB = "(?:換成|換到|切換到|切換成|切到|改成|改播|改放|換|播放|播|放|聽|來個|來一個|我要聽|我想聽|想聽|開)"
    private val PLAYLIST_A = Regex("^$PL_VERB?\\s*(?:一個|一下|個)?\\s*(?:我的)?\\s*(.*?)\\s*的?\\s*(?:歌單|播放清單|清單|playlist)$", RegexOption.IGNORE_CASE)
    private val PLAYLIST_B = Regex("^(?:歌單|播放清單|playlist)\\s*(.+)$", RegexOption.IGNORE_CASE)

    private val ARTIST = Regex("^(?:播放|播|聽|放|換成|換|來點|我要聽|我想聽|想聽)\\s*(.+?)\\s*的(?:歌曲|歌)$")

    fun normalize(raw: String) = raw.replace(PUNCT, " ").replace('\u3000', ' ').replace(Regex("\\s+"), " ").trim()

    private fun compact(s: String) = s.replace(" ", "").lowercase()

    // 明確說「馬上／立刻／現在／直接…播」才立即播放；其餘歌曲一律「放到序列」
    private const val NOW_ADV = "(?:馬上|立刻|立即|現在|直接|趕快)"
    private val PLAY_NOW_PREFIX = Regex(
        "^(?:$NOW_ADV\\s*(?:幫我|給我)?\\s*(?:播放|播|放|聽|切到|切換到|換到|換成)(?:一下)?(?:一首)?|改播|改放|切換成|立即播放|play\\s+now|immediately\\s+play|play\\s+immediately|immediately)\\s*(.+)$",
        RegexOption.IGNORE_CASE)
    private val PLAY_NOW_SUFFIX = Regex(
        "^(.+?)\\s*(?:$NOW_ADV\\s*(?:播放|播|放)|now|immediately|right\\s+now)$", RegexOption.IGNORE_CASE)
    /** 「播 晴天」「放 周杰倫 晴天」（動詞後有空格）→ 拿掉動詞。 */
    private val PLAIN_VERB = Regex("^(?:播放|播|放|聽|play)\\s+(.+)$", RegexOption.IGNORE_CASE)

    fun parse(raw: String): VoiceIntent {
        val s0 = normalize(StopWord.strip(raw))
        val s1 = s0.replace(POLITE, "").trim().ifEmpty { s0 }
        val variants = listOf(s1, s0).distinct()
        // v2.14：單獨的隨機／循環／從頭指令先判斷（整句完全相同才算），否則「歌單循環」會被當成清單名稱
        for (s in variants) PlaybackCommands.parseBare(s)?.let { return it }
        for (s in variants) command(s)?.let { c ->
            // v2.14：「關隨機播開車歌單」「從頭播運動歌單」會先被清單規則接走 → 若其實是複合指令就改用複合指令
            if (c is VoiceIntent.PlayPlaylist) PlaybackCommands.parseCompound(s)?.let { return it }
            return c
        }
        // v2.14：複合指令（開／關隨機再播清單、從頭播清單）放在既有規則之後，不影響原本的判斷
        for (s in variants) PlaybackCommands.parse(s)?.let { return it }
        // 預設：加入待播序列（Spotify 沒在播時，執行端會改成直接播放）
        return VoiceIntent.QueueTrack(trackQuery(s0).ifBlank { trackQuery(s1) }.ifBlank { s0 })
    }

    private fun trackQuery(s: String): String {
        val t = s.replace(TAIL_PARTICLE, "").trim()
        val v = PLAIN_VERB.find(t)?.groupValues?.get(1) ?: t
        return QueryCleaner.conservative(v).ifBlank { v.trim() }
    }

    /** 立即播放的指令：剩下的部分仍可能是歌單／歌手，否則就是歌。 */
    private fun playNow(rest: String): VoiceIntent? {
        val r = rest.trim()
        if (compact(r).length < 2) return null
        PLAYLIST_B.find(r)?.let { m -> return VoiceIntent.PlayPlaylist(cleanP(m.groupValues[1])) }
        PLAYLIST_A.find(r)?.let { m -> return VoiceIntent.PlayPlaylist(cleanP(m.groupValues[1])) }
        ARTIST.find(r)?.let { m -> m.groupValues[1].trim().takeIf { it.isNotEmpty() }?.let { return VoiceIntent.PlayArtist(it) } }
        ARTIST_BARE.find(r)?.let { m -> m.groupValues[1].trim().takeIf { it.isNotEmpty() }?.let { return VoiceIntent.PlayArtist(it) } }
        return trackQuery(r).takeIf { it.isNotEmpty() }?.let { VoiceIntent.PlayTrack(it) }
    }
    private val ARTIST_BARE = Regex("^(.+?)\\s*的(?:歌曲|歌)$")

    private fun command(s: String): VoiceIntent? {
        val bare = compact(s).replace(TAIL_PARTICLE, "")
        when (bare) {
            in NEXT -> return VoiceIntent.NextTrack
            in PREV -> return VoiceIntent.PreviousTrack
            in PAUSE -> return VoiceIntent.Pause
            in RESUME -> return VoiceIntent.Resume
        }
        val t = s.replace(TAIL_PARTICLE, "").trim()
        PLAY_NOW_PREFIX.find(t)?.let { m -> playNow(m.groupValues[1])?.let { return it } }
        PLAY_NOW_SUFFIX.find(t)?.let { m -> playNow(m.groupValues[1])?.let { return it } }
        QUEUE_PREFIX.find(t)?.let { m -> cleanQ(m.groupValues[1])?.let { return VoiceIntent.QueueTrack(it) } }
        QUEUE_SUFFIX.find(t)?.let { m -> cleanQ(m.groupValues[1])?.let { return VoiceIntent.QueueTrack(it) } }
        PLAYLIST_B.find(t)?.let { m -> return VoiceIntent.PlayPlaylist(cleanP(m.groupValues[1])) }
        PLAYLIST_A.find(t)?.let { m -> return VoiceIntent.PlayPlaylist(cleanP(m.groupValues[1])) }
        ARTIST.find(t)?.let { m -> m.groupValues[1].trim().takeIf { it.isNotEmpty() }?.let { return VoiceIntent.PlayArtist(it) } }
        return null
    }

    private fun cleanQ(x: String): String? = QueryCleaner.conservative(x).trim().ifBlank { x.trim() }.takeIf { it.isNotEmpty() }
    private fun cleanP(x: String) = x.trim().removePrefix("我的").removeSuffix("的").trim()
}

/** AI 語意辨識：提示詞與回應解析（網路呼叫在 AiIntent.kt）。 */
object AiIntentParse {
    const val SYSTEM = "你是 Spotify 語音指令解析器。使用者用中文或英文說一句話，判斷他要做什麼，只輸出 JSON：" +
        "{\"action\":\"play_track|queue_track|play_playlist|play_artist|next|previous|pause|resume|shuffle_on|shuffle_off|repeat_track|repeat_context|repeat_off|restart|play_collection\",\"query\":\"搜尋字\"}。" +
        "最重要的規則：單首歌一律預設 queue_track（加入待播序列），包含直接說歌名、「播／放／聽 X」「播一首 X」「下一首 X」「加入序列 X」。" +
        "只有明確要求立刻播放（「馬上播」「立刻播」「立即播」「現在播」「直接播」「改播」「切換成」「play now」「immediately」等）才用 play_track。" +
        "只說「下一首」是 next；換歌單／播放清單是 play_playlist；「X 的歌」是 play_artist。" +
        "query 只放歌名／歌手／歌單關鍵字，不要「播放」「馬上」「下一首」「序列」等贅字。" +
        "shuffle_on/shuffle_off 是開／關隨機播放；repeat_track 單曲循環、repeat_context 清單循環、repeat_off 關閉循環；restart 是目前這首從頭播。" +
        "先開／關隨機再播某個清單或已按讚的歌曲（例如「關隨機播 2026」），或「從頭播某清單」，用 play_collection，query 只放清單名稱或關鍵字，並加 \"shuffle\":true/false（沒提到就不要加）與 \"from_start\":true/false。" +
        "可能會給你同一句話的多個語音辨識候選（第 1 個最可能，可能有中英文不同寫法或同音錯字），請選最合理的那個解讀，query 用最乾淨正確的寫法（英文歌名就用英文）。" +
        "模糊需求（例如「來點適合下雨騎車聽的歌」）用 play_playlist，query 給 2～4 個適合搜尋歌單的關鍵字。next/previous/pause/resume 的 query 為空字串。"

    /** 從 OpenAI（choices[0].message.content）或 Gemini（candidates[0].content.parts[0].text）回應取出指令；任何問題都回 null。 */
    fun parseResponse(body: String): VoiceIntent? = try {
        val o = JSONObject(body)
        val content = o.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
            ?: o.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?.optJSONObject(0)?.optString("text")
            ?: body
        parseIntentJson(content)
    } catch (_: Exception) { null }

    /** 解析 {"action":..., "query":...}（容許 ```json 包起來）。 */
    fun parseIntentJson(text: String?): VoiceIntent? = try {
        val t = text!!.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = t.indexOf('{'); val end = t.lastIndexOf('}')
        val o = JSONObject(t.substring(start, end + 1))
        val q = o.optString("query", "").trim()
        when (o.optString("action").trim().lowercase()) {
            "play_track" -> if (q.isNotEmpty()) VoiceIntent.PlayTrack(q) else null
            "queue_track" -> if (q.isNotEmpty()) VoiceIntent.QueueTrack(q) else null
            "play_playlist" -> if (q.isNotEmpty()) VoiceIntent.PlayPlaylist(q) else null
            "play_artist" -> if (q.isNotEmpty()) VoiceIntent.PlayArtist(q) else null
            "next" -> VoiceIntent.NextTrack
            "previous" -> VoiceIntent.PreviousTrack
            "pause" -> VoiceIntent.Pause
            "resume" -> VoiceIntent.Resume
            "shuffle_on" -> VoiceIntent.SetShuffle(true)
            "shuffle_off" -> VoiceIntent.SetShuffle(false)
            "repeat_track", "repeat_one" -> VoiceIntent.SetRepeat("track")
            "repeat_context", "repeat_all" -> VoiceIntent.SetRepeat("context")
            "repeat_off" -> VoiceIntent.SetRepeat("off")
            "restart" -> VoiceIntent.RestartCurrent
            "play_collection" -> if (q.isNotEmpty()) VoiceIntent.PlayCollection(q,
                if (o.has("shuffle") && !o.isNull("shuffle")) o.optBoolean("shuffle") else null,
                o.optBoolean("from_start", false)) else null
            else -> null
        }
    } catch (_: Exception) { null }

    /** 給 AI 的使用者訊息：只有一個候選就原樣，多個就列出來。 */
    fun userContent(candidates: List<String>): String {
        val c = candidates.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5)
        if (c.size <= 1) return c.firstOrNull().orEmpty()
        return "語音辨識候選（第 1 個最可能）：\n" + c.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")
    }

    fun openAiBody(model: String, text: String, reasoningNone: Boolean): String = JSONObject().apply {
        put("model", model)
        put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", SYSTEM))
            .put(JSONObject().put("role", "user").put("content", text)))
        put("response_format", JSONObject().put("type", "json_object"))
        if (reasoningNone) put("reasoning_effort", "none") else put("temperature", 0)
        put("max_completion_tokens", 160)
    }.toString()

    fun geminiBody(text: String): String = JSONObject().apply {
        put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
        put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text)))))
        put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0).put("maxOutputTokens", 160))
    }.toString()
}

// ---------------- 歌單／歌手 ----------------

data class Playlist(val id: String, val uri: String, val name: String, val owner: String)
data class Artist(val id: String, val uri: String, val name: String)

object SpotifyLists {
    /** /me/playlists（items 在最外層）或 /search?type=playlist（playlists.items），略過 null 項目。 */
    fun playlists(json: String): List<Playlist> {
        val o = JSONObject(json)
        val items = o.optJSONObject("playlists")?.optJSONArray("items") ?: o.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            if (items.isNull(i)) return@mapNotNull null
            val p = items.optJSONObject(i) ?: return@mapNotNull null
            val id = p.optString("id"); val uri = p.optString("uri")
            if (id.isEmpty() || !uri.startsWith("spotify:playlist:")) return@mapNotNull null
            Playlist(id, uri, p.optString("name"), p.optJSONObject("owner")?.optString("display_name").orEmpty())
        }
    }

    fun artists(json: String): List<Artist> {
        val items = JSONObject(json).optJSONObject("artists")?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            if (items.isNull(i)) return@mapNotNull null
            val a = items.optJSONObject(i) ?: return@mapNotNull null
            val id = a.optString("id"); val uri = a.optString("uri")
            if (id.isEmpty() || !uri.startsWith("spotify:artist:")) null else Artist(id, uri, a.optString("name"))
        }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[\\s\\p{Punct}，。！？、「」（）()\\-_|·・]"), "")
        .replace("歌單", "").replace("播放清單", "").replace("playlist", "")

    /** 自己的歌單：名稱包含關鍵字（或關鍵字包含名稱）；完全相同最優先，其次越接近越好。沒有就 null。 */
    fun matchOwn(query: String, lists: List<Playlist>): Playlist? {
        val q = norm(query)
        if (q.isEmpty()) return null
        var best: Playlist? = null; var bestScore = Int.MIN_VALUE
        for (p in lists) {
            val n = norm(p.name)
            if (n.isEmpty()) continue
            val score = when {
                n == q -> 1000
                n.contains(q) -> 500 - (n.length - q.length)
                q.contains(n) && n.length >= 2 -> 300 - (q.length - n.length)
                else -> continue
            }
            if (score > bestScore) { best = p; bestScore = score }
        }
        return best
    }

    /** 歌手：名字完全相同優先，否則第一名。 */
    fun bestArtist(query: String, list: List<Artist>): Artist? =
        list.firstOrNull { norm(it.name) == norm(query) } ?: list.firstOrNull()
}

object ScopeRules {
    fun hasPrivatePlaylists(scope: String?) = scope?.split(' ')?.contains("playlist-read-private") == true
}
