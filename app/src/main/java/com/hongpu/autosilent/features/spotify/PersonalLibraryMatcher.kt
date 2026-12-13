package com.hongpu.autosilent.features.spotify

import java.text.Normalizer

/**
 * 中文 → 無聲調拼音（或任何「讀音」表示法）。Android 10+ 用系統內建 ICU（Han-Latin），
 * 不增加 APK 大小；舊手機與單元測試用 [PlainPhonetic] 或對照表。
 * 回傳小寫，音節之間可以有空白（比對時會拿掉）。
 */
interface PhoneticNormalizer { fun latin(s: String): String }

/** 沒有拼音能力時：只做小寫（比對退回字面＋bigram／編輯距離）。 */
object PlainPhonetic : PhoneticNormalizer { override fun latin(s: String) = s.lowercase() }

/** 對照表版（單元測試、或當作備援）：表內的字換成拼音，其他字原樣。 */
class TablePhonetic(private val table: Map<Char, String>) : PhoneticNormalizer {
    override fun latin(s: String): String = buildString {
        for (ch in s.lowercase()) { val p = table[ch]; if (p != null) append(' ').append(p).append(' ') else append(ch) }
    }
}

/** 文字正規化與相似度（純函式）。 */
object MatchText {
    private val BRACKETS = Regex("[(（\\[【].*?[)）\\]】]")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val EN_FIX = mapOf("u" to "you", "r" to "are", "n" to "and", "&" to "and", "4" to "for", "2" to "to", "ur" to "your", "luv" to "love")

    /** 拿掉括號／破折號後的版本資訊（Remastered、feat.、Live…）。 */
    fun coreTitle(name: String) = name.replace(BRACKETS, " ").substringBefore(" - ").trim().ifEmpty { name }

    /** 英文縮寫補全（shape of u → shape of you），保留空白分詞。 */
    fun words(s: String): List<String> {
        val t = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase().replace("&", " & ")
        return t.split(Regex("\\s+")).flatMap { w ->
            val c = w.replace(NON_WORD, "")
            listOf(EN_FIX[c] ?: c)
        }.filter { it.isNotEmpty() }
    }

    /** 字面鍵：小寫、去標點空白。 */
    fun key(s: String) = words(s).joinToString("")

    /** 讀音鍵：中文轉拼音後只留 a-z0-9（英文本身就是讀音）。 */
    fun phon(s: String, p: PhoneticNormalizer): String =
        Normalizer.normalize(p.latin(words(s).joinToString(" ")), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^a-z0-9\\p{IsHan}]"), "")

    fun hasLatin(s: String) = s.count { it in 'a'..'z' || it in 'A'..'Z' } >= 2

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** [pattern] 跟 [text] 裡「最像的一段」的編輯距離（text 前後多出來的字不算）。 */
    fun fuzzyContainDistance(pattern: String, text: String): Int {
        if (pattern.isEmpty()) return 0
        if (text.isEmpty()) return pattern.length
        var prev = IntArray(text.length + 1) // 第 0 列全 0：可以從 text 任何位置開始
        var cur = IntArray(text.length + 1)
        for (i in 1..pattern.length) {
            cur[0] = i
            for (j in 1..text.length) {
                val cost = if (pattern[i - 1] == text[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev.min()
    }

    fun levRatio(a: String, b: String): Double {
        val m = maxOf(a.length, b.length)
        return if (m == 0) 0.0 else 1.0 - levenshtein(a, b).toDouble() / m
    }

    fun bigrams(s: String): Set<String> =
        if (s.length < 2) (if (s.isEmpty()) emptySet() else setOf(s)) else (0 until s.length - 1).mapTo(HashSet()) { s.substring(it, it + 2) }

    fun dice(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = if (a.size < b.size) a.count { it in b } else b.count { it in a }
        return 2.0 * inter / (a.size + b.size)
    }

    /**
     * 0～1：以編輯距離比例為主；bigram 重疊只拿來「補一半」（避免「晴天娃娃」因為包含「晴天」就被當成同一首）。
     */
    fun sim(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val lev = levRatio(a, b)
        return maxOf(lev, (lev + dice(bigrams(a), bigrams(b))) / 2)
    }
}

/**
 * 個人歌庫比對引擎（兩階段搜歌的第一階段＋清單關鍵字）。
 *
 * 1. 自訂清單關鍵字（最高優先）：所有 N-best 候選拿掉「播放／換成／馬上播…」與結尾「歌單」後，跟關鍵字字面或讀音完全相同。
 * 2. 明確的清單指令：先在自己的清單裡模糊比對（字面＋拼音）。
 * 3. 歌曲：所有已索引的歌（已按讚＋優先清單）對所有候選打分，超過門檻才算命中；否則交給 Spotify 全域搜尋。
 */
class PersonalLibraryMatcher(
    private val cache: LibraryCache,
    private val phonetic: PhoneticNormalizer = PlainPhonetic,
    private val trackThreshold: Double = 0.80,
    private val playlistThreshold: Double = 0.75,
) {
    sealed class AliasHit {
        abstract val uri: String; abstract val name: String
        data class Playlist(val playlist: LibPlaylist) : AliasHit() { override val uri get() = playlist.uri; override val name get() = playlist.name }
        data class Liked(override val uri: String) : AliasHit() { override val name get() = "已按讚的歌曲" }
    }

    data class TrackHit(val track: LibTrack, val score: Double, val query: String)
    data class PlaylistHit(val playlist: LibPlaylist, val score: Double)

    private class Indexed(val t: LibTrack, val titleK: String, val titleP: String, val comboP: List<String>, val comboK: List<String>, val grams: Set<String>)

    private val index: List<Indexed> by lazy {
        val src = cache.tracks.filter { cache.includeLikedSongs || it.sourceName != LIKED_SOURCE }
        src.map { t ->
            val title = MatchText.coreTitle(t.name)
            val artists = t.artists.split("、", ",").map { it.trim() }.filter { it.isNotEmpty() }
            val firstArtist = artists.firstOrNull().orEmpty()
            val tk = MatchText.key(title); val tp = MatchText.phon(title, phonetic)
            val ak = MatchText.key(firstArtist); val ap = MatchText.phon(firstArtist, phonetic)
            val comboP = listOf(ap + tp, tp + ap).distinct()
            val comboK = listOf(ak + tk, tk + ak).distinct()
            Indexed(t, tk, tp, comboP, comboK, MatchText.bigrams(tp) + comboP.flatMap { MatchText.bigrams(it) })
        }
    }

    // ---------- 1. 自訂關鍵字 ----------

    fun matchAlias(candidates: List<String>): AliasHit? {
        val keys = candidates.flatMap { aliasVariants(it) }.filter { it.isNotBlank() }.distinct()
        if (keys.isEmpty()) return null
        val entries = ArrayList<Pair<String, AliasHit>>()
        cache.playlists.forEach { p -> p.aliases.forEach { a -> entries += a to AliasHit.Playlist(p) } }
        cache.likedContextUri?.let { u -> cache.likedAliases.forEach { a -> entries += a to AliasHit.Liked(u) } }
        if (entries.isEmpty()) return null
        // 先比字面（全部候選），再比讀音
        for (k in keys) { val kk = MatchText.key(k); entries.firstOrNull { MatchText.key(it.first) == kk && kk.isNotEmpty() }?.let { return it.second } }
        for (k in keys) {
            val kp = MatchText.phon(k, phonetic)
            if (kp.length < 2) continue
            entries.firstOrNull { MatchText.phon(it.first, phonetic) == kp }?.let { return it.second }
        }
        return null
    }

    // ---------- 2. 自己的清單 ----------

    fun matchPlaylist(queries: List<String>): PlaylistHit? {
        val qs = queries.map { cleanPlaylistName(it) }.filter { it.isNotBlank() }.distinct()
        if (qs.isEmpty() || cache.playlists.isEmpty()) return null
        var best: PlaylistHit? = null
        for (p in cache.playlists) {
            val nk = MatchText.key(cleanPlaylistName(p.name)); val np = MatchText.phon(cleanPlaylistName(p.name), phonetic)
            if (nk.isEmpty()) continue
            for (q in qs) {
                val qk = MatchText.key(q); val qp = MatchText.phon(q, phonetic)
                var s = maxOf(MatchText.sim(qk, nk), MatchText.sim(qp, np))
                if (qk.length >= 2 && nk.contains(qk)) s = maxOf(s, 0.9 - 0.01 * (nk.length - qk.length).coerceAtMost(15))
                if (qp.length >= 4 && np.contains(qp)) s = maxOf(s, 0.88 - 0.005 * (np.length - qp.length).coerceAtMost(30))
                if (best == null || s > best.score) best = PlaylistHit(p, s)
            }
        }
        return best?.takeIf { it.score >= playlistThreshold }
    }

    // ---------- 3. 個人歌庫搜歌 ----------

    fun matchTrack(queries: List<String>): TrackHit? {
        val qs = queries.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (qs.isEmpty() || index.isEmpty()) return null
        var best: TrackHit? = null
        for (q in qs) {
            val qk = MatchText.key(q); val qp = MatchText.phon(q, phonetic)
            if (qp.isEmpty()) continue
            val qg = MatchText.bigrams(qp)
            // 第一輪：bigram 粗篩（很快），只對前幾名算編輯距離
            val shortlist = index.asSequence().map { it to MatchText.dice(qg, it.grams) }
                .filter { it.second >= 0.25 || it.first.titleP == qp }
                .sortedByDescending { it.second }.take(40).map { it.first }.toList()
            for (ix in shortlist) {
                var s = maxOf(MatchText.sim(qp, ix.titleP), MatchText.sim(qk, ix.titleK))
                // 歌手＋歌名的組合只在「歌名本身有被說到」時才算（只說歌手名不會誤中他某首短歌名的歌）
                val titleSaid = ix.titleP.isNotEmpty() &&
                    MatchText.fuzzyContainDistance(ix.titleP, qp) <= maxOf(0, (ix.titleP.length * 0.25).toInt())
                if (titleSaid) {
                    for (c in ix.comboP) s = maxOf(s, MatchText.sim(qp, c))
                    for (c in ix.comboK) s = maxOf(s, MatchText.sim(qk, c))
                }
                // 很短的歌名（讀音 < 6 個字母，例如「愛」）要幾乎完全一樣才算
                if (ix.titleP.length < 6 && s < 0.97 && ix.comboP.none { MatchText.sim(qp, it) >= trackThreshold }) s = minOf(s, 0.6)
                if (best == null || s > best.score + 1e-9) best = TrackHit(ix.t, s, q)
            }
        }
        return best?.takeIf { it.score >= trackThreshold }
    }

    companion object {
        const val LIKED_SOURCE = "已按讚的歌曲"

        private val ALIAS_PREFIX = Regex(
            "^(?:(?:可以|請|麻煩)?\\s*(?:幫我|給我)?\\s*)" +
                "(?:(?:馬上|立刻|立即|現在|直接)\\s*(?:播放|播|放|聽|換成|切換成|切到)|切換成|切換到|換成|換到|改播|改放|我要聽|我想聽|想聽|播放|播|放|聽|play\\s+now|play)?\\s*",
            RegexOption.IGNORE_CASE)
        private val ALIAS_SUFFIX = Regex("\\s*(?:的)?\\s*(?:歌單|播放清單|清單|playlist)$", RegexOption.IGNORE_CASE)

        /** 原句、拿掉前綴、拿掉「歌單」、兩者都拿（「放鬆」這種關鍵字才不會被切成「鬆」）。 */
        fun aliasVariants(raw: String): List<String> {
            val s0 = LocalIntentParser.normalize(StopWord.strip(raw))
            val noSuffix = s0.replace(ALIAS_SUFFIX, "").trim()
            return listOf(s0, noSuffix, stripForAlias(raw), s0.replace(ALIAS_PREFIX, "").trim()).filter { it.isNotBlank() }.distinct()
        }

        /** 「播放 2026 歌單」「馬上播 2026」→「2026」。 */
        fun stripForAlias(raw: String): String {
            var s = LocalIntentParser.normalize(StopWord.strip(raw))
            s = s.replace(ALIAS_PREFIX, "").trim()
            s = s.replace(ALIAS_SUFFIX, "").trim()
            return s
        }

        fun cleanPlaylistName(s: String) = s.trim().replace(ALIAS_SUFFIX, "").removePrefix("我的").trim().ifEmpty { s.trim() }
    }
}

/** 語音指令 → 要做什麼（純邏輯，含個人歌庫優先順序）。 */
sealed class Resolution {
    data class Control(val intent: VoiceIntent) : Resolution()
    /** 直接播放清單／已按讚的歌曲。[viaAlias] = 自訂關鍵字命中。 */
    data class Context(
        val uri: String, val name: String, val viaAlias: Boolean,
        /** v2.14：播放前先開（true）／關（false）隨機；null＝不動。 */
        val shuffle: Boolean? = null,
        /** v2.14：從第 1 首開始。 */
        val fromStart: Boolean = false,
        /** 已知曲目數（開隨機時挑隨機起播位置用）。 */
        val trackCount: Int? = null,
    ) : Resolution()
    data class LibraryTrack(val track: LibTrack, val playNow: Boolean, val score: Double) : Resolution()
    data class GlobalTrack(val queries: List<String>, val playNow: Boolean) : Resolution()
    data class PublicPlaylist(val query: String, val shuffle: Boolean? = null, val fromStart: Boolean = false) : Resolution()
    /** 開了「只播我的清單」但自己的清單裡找不到。 */
    data class NotInMyPlaylists(val query: String, val shuffle: Boolean? = null, val fromStart: Boolean = false) : Resolution()
    /** 還沒同步過清單：交給即時 API（照樣遵守「只播我的清單」）。 */
    data class LivePlaylist(val query: String, val onlyMine: Boolean, val shuffle: Boolean? = null, val fromStart: Boolean = false) : Resolution()
    data class Artist(val query: String) : Resolution()
}

object VoiceResolver {
    private fun isControl(i: VoiceIntent) = i == VoiceIntent.NextTrack || i == VoiceIntent.PreviousTrack || i == VoiceIntent.Pause || i == VoiceIntent.Resume

    /**
     * [candidates]：N-best（已拿掉 OK，第 1 個最可能）。[ai]：AI 解析結果（沒開或失敗為 null）。
     * 順序：控制指令 → 自訂清單關鍵字 → 清單／歌手 → 個人歌庫搜歌 → Spotify 全域搜尋。
     */
    fun resolve(candidates: List<String>, cache: LibraryCache, matcher: PersonalLibraryMatcher, ai: VoiceIntent? = null): Resolution {
        val cands = candidates.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val primary = cands.firstOrNull().orEmpty()
        val local = LocalIntentParser.parse(primary)
        if (isControl(local)) return Resolution.Control(local)
        if (ai != null && isControl(ai)) return Resolution.Control(ai)

        // v2.14：隨機／循環／從頭。主要結果與其他候選若被判成這些指令就採用（但整句若正好是清單關鍵字，關鍵字優先）
        val pc = playbackCommand(cands, matcher)
        if (pc is VoiceIntent.PlayCollection) return resolveCollection(pc, cache, matcher)
        if (pc != null) return Resolution.Control(pc)
        if (ai is VoiceIntent.PlayCollection) return resolveCollection(ai, cache, matcher)
        if (ai != null && isPlaybackControl(ai)) return Resolution.Control(ai)

        matcher.matchAlias(cands)?.let { return Resolution.Context(it.uri, it.name, viaAlias = true) }

        val intent = ai ?: local
        val others = cands.drop(1).map { LocalIntentParser.parse(it) }
        return when (intent) {
            is VoiceIntent.PlayContextUri -> Resolution.Context(intent.uri, intent.name, viaAlias = false)
            is VoiceIntent.PlayPlaylist -> {
                val qs = (listOf(intent.query) + (if (ai != null && local is VoiceIntent.PlayPlaylist) listOf(local.query) else emptyList()) +
                    others.filterIsInstance<VoiceIntent.PlayPlaylist>().map { it.query }).filter { it.isNotBlank() }.distinct()
                when {
                    cache.playlists.isEmpty() -> Resolution.LivePlaylist(intent.query, cache.onlyMyPlaylists)
                    qs.isEmpty() -> cache.playlists.first().let { Resolution.Context(it.uri, it.name, false) }
                    else -> matcher.matchPlaylist(qs)?.let { Resolution.Context(it.playlist.uri, it.playlist.name, false) }
                        ?: if (cache.onlyMyPlaylists) Resolution.NotInMyPlaylists(intent.query) else Resolution.PublicPlaylist(intent.query)
                }
            }
            is VoiceIntent.PlayArtist -> Resolution.Artist(intent.query)
            is VoiceIntent.QueueTrack, is VoiceIntent.PlayTrack -> {
                val playNow = intent is VoiceIntent.PlayTrack
                val main = if (intent is VoiceIntent.PlayTrack) intent.query else (intent as VoiceIntent.QueueTrack).query
                val qs = (listOf(main) + listOf(local).plus(others).mapNotNull { trackQuery(it) }).filter { it.isNotBlank() }.distinct()
                val hit = matcher.matchTrack(qs)
                if (hit != null) Resolution.LibraryTrack(hit.track, playNow, hit.score)
                else Resolution.GlobalTrack(orderForGlobal(qs, primary), playNow)
            }
            else -> Resolution.Control(intent)
        }
    }

    private fun isPlaybackControl(i: VoiceIntent) =
        i is VoiceIntent.SetShuffle || i is VoiceIntent.SetRepeat || i == VoiceIntent.RestartCurrent

    private fun isNewPlayback(i: VoiceIntent) = isPlaybackControl(i) || i is VoiceIntent.PlayCollection

    private fun playbackCommand(cands: List<String>, matcher: PersonalLibraryMatcher): VoiceIntent? {
        for (c in cands) {
            val l = LocalIntentParser.parse(c)
            if (!isNewPlayback(l)) continue
            if (matcher.matchAlias(listOf(c)) != null) return null // 整句就是某個清單的關鍵字 → 照舊播清單
            return l
        }
        return null
    }

    /** 複合指令的對象：自訂關鍵字 → 已按讚的常見說法 → 自己的清單 → （沒開只播我的清單）公開搜尋。 */
    private fun resolveCollection(pc: VoiceIntent.PlayCollection, cache: LibraryCache, matcher: PersonalLibraryMatcher): Resolution {
        val t = pc.target.trim()
        fun ctx(uri: String, name: String, alias: Boolean, count: Int?) =
            Resolution.Context(uri, name, alias, pc.shuffle, pc.fromStart, count)
        matcher.matchAlias(listOf(t))?.let { hit ->
            val count = (hit as? PersonalLibraryMatcher.AliasHit.Playlist)?.playlist?.trackCount
            return ctx(hit.uri, hit.name, true, count)
        }
        val liked = cache.likedContextUri
        if (liked != null && PlaybackCommands.isLikedWord(t)) return ctx(liked, PersonalLibraryMatcher.LIKED_SOURCE, false, cache.likedCount)
        val local = LocalIntentParser.parse(t)
        if (local is VoiceIntent.PlayPlaylist && local.query.isBlank() && liked != null && PlaybackCommands.isLikedWord(t))
            return ctx(liked, PersonalLibraryMatcher.LIKED_SOURCE, false, cache.likedCount)
        val q = when (local) {
            is VoiceIntent.PlayPlaylist -> local.query.ifBlank { t }
            is VoiceIntent.QueueTrack -> local.query
            is VoiceIntent.PlayTrack -> local.query
            else -> t
        }
        if (cache.playlists.isEmpty()) return Resolution.LivePlaylist(q, cache.onlyMyPlaylists, pc.shuffle, pc.fromStart)
        matcher.matchPlaylist(listOf(q, t).distinct())?.let { return ctx(it.playlist.uri, it.playlist.name, false, it.playlist.trackCount) }
        return if (cache.onlyMyPlaylists) Resolution.NotInMyPlaylists(q, pc.shuffle, pc.fromStart)
        else Resolution.PublicPlaylist(q, pc.shuffle, pc.fromStart)
    }

    private fun trackQuery(i: VoiceIntent) = when (i) { is VoiceIntent.QueueTrack -> i.query; is VoiceIntent.PlayTrack -> i.query; else -> null }

    /** 原句有英文時，英文候選優先搜尋；否則維持辨識順序。 */
    fun orderForGlobal(qs: List<String>, primary: String): List<String> =
        if (MatchText.hasLatin(primary)) qs.sortedByDescending { q -> q.count { it in 'a'..'z' || it in 'A'..'Z' }.toDouble() / maxOf(1, q.length) } else qs
}
