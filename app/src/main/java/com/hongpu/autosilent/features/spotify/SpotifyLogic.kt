package com.hongpu.autosilent.features.spotify

import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** 純邏輯（不依賴 Android，可單元測試）：PKCE、語音字句整理、Spotify 回應解析、權杖到期判斷。 */

object Pkce {
    private val enc = Base64.getUrlEncoder().withoutPadding()

    /** 43～128 字元的隨機 code_verifier（64 bytes → 86 字元，只含 A-Z a-z 0-9 - _）。 */
    fun verifier(random: SecureRandom = SecureRandom()): String =
        ByteArray(64).also { random.nextBytes(it) }.let { enc.encodeToString(it) }

    /** code_challenge = BASE64URL(SHA256(verifier))，不含 = 補位。 */
    fun challenge(verifier: String): String =
        enc.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun state(random: SecureRandom = SecureRandom()): String =
        ByteArray(16).also { random.nextBytes(it) }.let { enc.encodeToString(it) }
}

object ClientIdRule {
    /** Spotify Client ID 是 32 個十六進位字元。 */
    fun isValid(id: String) = Regex("^[0-9a-fA-F]{32}$").matches(id.trim())
}

/** 把「播放周杰倫晴天」「幫我放 粉紅法拉利」「play shape of you」整理成乾淨的搜尋字。 */
object QueryCleaner {
    private val PREFIXES = listOf(
        "可以幫我播放", "可以幫我放", "請幫我播放", "請幫我放", "幫我播放一下", "幫我播放", "幫我放一下", "幫我放", "幫我播",
        "我想要聽", "我要聽", "我想聽", "想要聽", "想聽", "請播放", "播放一首", "播放一下", "播放", "放一下", "聽一下", "來一首", "播一首", "放一首", "聽一首", "來點",
        "用spotify播放", "在spotify播放", "用spotify放", "用spotify", "在spotify", "spotify",
        "hey google", "ok google", "please play", "can you play", "could you play", "play me", "play the song", "play",
        "i want to listen to", "i wanna listen to", "listen to", "put on",
    )
    private val SUFFIXES = listOf(
        "這首歌", "這首", "的歌", "給我聽", "一下", "好不好", "好嗎", "謝謝", "吧",
        "on spotify", "in spotify", "用spotify", "在spotify上", "在spotify", "please",
    )
    private val SINGLE = listOf("放", "播", "聽")
    private val PUNCT = Regex("[，。！？、,.!?「」『』\"“”'‘’～~：:；;]")

    /** 只拿掉明確的多字前後綴（「聽海」「放手」這類歌名不會被切壞）。 */
    fun conservative(raw: String): String = strip(normalize(raw), single = false)

    /** 另外再拿掉單字的「放／播／聽」（剩下至少 2 個字才拿）。 */
    fun aggressive(raw: String): String = strip(normalize(raw), single = true)

    /** 要嘗試的搜尋字（依序），保證至少一個。 */
    fun candidates(raw: String): List<String> {
        val l = listOf(conservative(raw), aggressive(raw)).filter { it.isNotBlank() }.distinct()
        return l.ifEmpty { listOf(normalize(raw)).filter { it.isNotBlank() } }
    }

    fun clean(raw: String) = candidates(raw).firstOrNull() ?: ""

    private fun normalize(raw: String) = raw.replace(PUNCT, " ").replace('\u3000', ' ').replace(Regex("\\s+"), " ").trim()

    private fun strip(input: String, single: Boolean): String {
        var s = input
        var changed = true
        while (changed && s.isNotEmpty()) {
            changed = false
            for (p in PREFIXES) {
                val end = matchPrefix(s, p)
                if (end > 0 && s.substring(end).isNotBlank()) { s = s.substring(end).trim(); changed = true; break }
            }
            if (changed) continue
            for (p in SUFFIXES) {
                val start = matchSuffix(s, p)
                if (start >= 0 && s.substring(0, start).isNotBlank()) { s = s.substring(0, start).trim(); changed = true; break }
            }
            if (changed || !single) continue
            for (p in SINGLE) {
                if (s.startsWith(p) && s.substring(p.length).trim().codePointCount(0, s.substring(p.length).trim().length) >= 2) {
                    s = s.substring(p.length).trim(); changed = true; break
                }
            }
        }
        return s
    }

    private fun isAsciiLetter(ch: Char) = ch in 'a'..'z' || ch in 'A'..'Z'

    /** 忽略空白、大小寫比對前綴；英文要在單字邊界。回傳結束位置，失敗 -1。 */
    internal fun matchPrefix(s: String, p: String): Int {
        var i = 0; var j = 0
        while (j < p.length) {
            if (p[j] == ' ') { j++; continue }
            while (i < s.length && s[i].isWhitespace()) i++
            if (i >= s.length || s[i].lowercaseChar() != p[j].lowercaseChar()) return -1
            i++; j++
        }
        if (isAsciiLetter(p.last()) && i < s.length && isAsciiLetter(s[i])) return -1
        return i
    }

    internal fun matchSuffix(s: String, p: String): Int {
        val r = matchPrefix(s.reversed(), p.reversed())
        if (r < 0) return -1
        val start = s.length - r
        if (isAsciiLetter(p.first()) && start > 0 && isAsciiLetter(s[start - 1])) return -1
        return start
    }
}

data class Track(val id: String, val uri: String, val name: String, val artists: String)

data class TokenSet(val access: String, val refresh: String?, val expiresAt: Long)

object SpotifyParse {
    fun tracks(json: String): List<Track> {
        val items = JSONObject(json).optJSONObject("tracks")?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val t = items.optJSONObject(i) ?: return@mapNotNull null
            val id = t.optString("id"); val uri = t.optString("uri")
            if (id.isEmpty() || !uri.startsWith("spotify:track:")) return@mapNotNull null
            val arr = t.optJSONArray("artists")
            val artists = if (arr == null) "" else (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name") }
                .filter { it.isNotEmpty() }.joinToString("、")
            Track(id, uri, t.optString("name"), artists)
        }
    }

    fun firstTrack(json: String): Track? = tracks(json).firstOrNull()

    /** 有效的使用中裝置 > 手機 > 第一個可用裝置。 */
    fun pickDevice(json: String): String? {
        val arr = JSONObject(json).optJSONArray("devices") ?: return null
        val ds = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optString("id").isNotEmpty() && !it.optBoolean("is_restricted", false) }
        return (ds.firstOrNull { it.optBoolean("is_active") }
            ?: ds.firstOrNull { it.optString("type").equals("Smartphone", true) }
            ?: ds.firstOrNull())?.optString("id")
    }

    /** 解析 /api/token 回應；更新權杖時若沒回 refresh_token，沿用舊的。 */
    fun token(json: String, now: Long, oldRefresh: String? = null): TokenSet {
        val o = JSONObject(json)
        val access = o.optString("access_token")
        require(access.isNotEmpty()) { o.optString("error_description", o.optString("error", "沒有 access_token")) }
        val refresh = o.optString("refresh_token").ifEmpty { oldRefresh }
        return TokenSet(access, refresh, now + o.optLong("expires_in", 3600) * 1000)
    }

    fun errorReason(json: String?): String = try {
        val e = JSONObject(json ?: "").optJSONObject("error")
        e?.optString("reason")?.ifEmpty { e.optString("message") } ?: ""
    } catch (_: Exception) { "" }
}

object TokenRules {
    /** 到期前 60 秒就先更新。 */
    fun needsRefresh(expiresAt: Long, now: Long, skewMs: Long = 60_000) = expiresAt - skewMs <= now
}

/** 從搜尋結果挑最符合「他講的話」的那首。 */
object TrackPicker {
    private fun norm(s: String) = s.lowercase().replace(Regex("[\\s\\p{Punct}，。！？、「」（）()\\-]"), "")

    /**
     * 歌名有出現在語句裡的優先（越長越好），歌手也有出現再加分；都沒有就用第一名。
     * 例：「周杰倫晴天」→ 周杰倫的〈晴天〉；「聽見下雨的聲音」不會被當成「下雨」。
     */
    fun best(utterance: String, tracks: List<Track>): Track? {
        if (tracks.isEmpty()) return null
        val u = norm(utterance)
        var best: Track? = null; var bestScore = 0
        for (t in tracks) {
            val n = norm(t.name.substringBefore(" - ").substringBefore("(").substringBefore("（"))
            if (n.isEmpty() || !u.contains(n)) continue
            var score = n.length * 2
            if (t.artists.split("、").any { a -> norm(a).let { it.isNotEmpty() && u.contains(it) } }) score += 50
            if (score > bestScore) { best = t; bestScore = score }
        }
        return best ?: tracks.first()
    }

    fun matches(utterance: String, t: Track): Boolean {
        val n = norm(t.name.substringBefore(" - ").substringBefore("(").substringBefore("（"))
        return n.isNotEmpty() && norm(utterance).contains(n)
    }
}

/** 語音辨識引擎（RecognitionService）。 */
data class Engine(val pkg: String, val cls: String)

/** 一次嘗試：用哪個引擎、什麼語言（null＝不指定，用手機預設）、是否先關掉藍牙麥克風。 */
data class Attempt(val engine: Engine, val lang: String?, val btOff: Boolean = false)

object RecognizerRank {
    /** 越小越優先。Google App／Google 語音服務最優先；系統智慧（on-device）最後。 */
    fun score(pkg: String): Int = when {
        pkg == "com.google.android.googlequicksearchbox" -> 0
        pkg == "com.google.android.tts" -> 1
        pkg.startsWith("com.google.android.as") -> 9          // Android System Intelligence：常因缺語言包回 12
        pkg.startsWith("com.google.") -> 2
        pkg.startsWith("com.samsung.") || pkg.startsWith("com.sec.") -> 5
        else -> 4
    }

    /** 排除自己（避免繞回自己的轉接服務），依分數排序（同分維持原順序），同一個類別只留一個。 */
    fun rank(all: List<Engine>, ownPkg: String): List<Engine> =
        all.filter { it.pkg != ownPkg }.distinct().withIndex()
            .sortedWith(compareBy({ score(it.value.pkg) }, { it.index })).map { it.value }

    fun label(pkg: String): String = when {
        pkg == "com.google.android.googlequicksearchbox" -> "Google"
        pkg == "com.google.android.tts" -> "Google 語音服務"
        pkg.startsWith("com.google.android.as") -> "Android 系統智慧"
        pkg.startsWith("com.samsung.") || pkg.startsWith("com.sec.") -> "Samsung"
        else -> pkg.substringAfterLast('.')
    }
}

object RecognizerPlan {
    /** 這些錯誤代表「這個引擎／設定不行」，換下一個試：3 音訊、5 用戶端、11 服務斷線、12 不支援語言、13 語言無法使用。 */
    fun isRetryable(error: Int) = error in setOf(3, 5, 11, 12, 13)

    /**
     * 嘗試順序：第一名引擎（zh-TW → 不指定語言 → 若用了藍牙麥克風就改用手機麥克風），
     * 之後每個備用引擎（zh-TW → 不指定語言）。最多 [max] 次；全部失敗再交給系統的語音輸入視窗。
     */
    fun attempts(ranked: List<Engine>, routedToBt: Boolean, max: Int = 8): List<Attempt> {
        val out = ArrayList<Attempt>()
        ranked.forEachIndexed { i, e ->
            out += Attempt(e, "zh-TW"); out += Attempt(e, null)
            if (i == 0 && routedToBt) out += Attempt(e, "zh-TW", btOff = true)
        }
        return out.take(max)
    }

    fun describe(a: Attempt, error: Int) =
        RecognizerRank.label(a.engine.pkg) + (if (a.btOff) "(手機麥克風)" else "") + " " + error
}
