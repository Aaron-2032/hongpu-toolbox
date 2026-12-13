package com.hongpu.autosilent.features.spotify

import org.junit.Assert.*
import org.junit.Test

/** 單元測試用的拼音表（Android 上改用系統 ICU Han-Latin）。 */
val PINYIN = TablePhonetic(mapOf(
    '晴' to "qing", '清' to "qing", '情' to "qing", '天' to "tian", '告' to "gao", '高' to "gao", '五' to "wu", '人' to "ren",
    '披' to "pi", '星' to "xing", '戴' to "dai", '月' to "yue", '的' to "de", '想' to "xiang", '你' to "ni", '稻' to "dao",
    '香' to "xiang", '周' to "zhou", '杰' to "jie", '倫' to "lun", '削' to "xue", '皮' to "pi", '油' to "you", '愛' to "ai",
    '錯' to "cuo", '過' to "guo", '雨' to "yu", '年' to "nian", '度' to "du", '運' to "yun", '動' to "dong", '開' to "kai",
    '車' to "che", '夜' to "ye", '曲' to "qu", '必' to "bi", '聽' to "ting", '放' to "fang", '鬆' to "song", '松' to "song",
    '海' to "hai", '見' to "jian", '下' to "xia", '聲' to "sheng", '音' to "yin", '娃' to "wa", '紅' to "hong", '粉' to "fen",
    '法' to "fa", '拉' to "la", '利' to "li", '喜' to "xi", '歡' to "huan", '最' to "zui", '近' to "jin", '常' to "chang",
))

object Lib {
    val tracks = listOf(
        LibTrack("spotify:track:t1", "晴天", "周杰倫", PersonalLibraryMatcher.LIKED_SOURCE),
        LibTrack("spotify:track:t2", "披星戴月的想你", "告五人", PersonalLibraryMatcher.LIKED_SOURCE),
        LibTrack("spotify:track:t3", "Yellow", "Coldplay", PersonalLibraryMatcher.LIKED_SOURCE),
        LibTrack("spotify:track:t4", "Shape of You", "Ed Sheeran", "Your Top Songs 2026"),
        LibTrack("spotify:track:t5", "愛人錯過", "告五人", "Your Top Songs 2026"),
        LibTrack("spotify:track:t6", "夜曲 - Remastered", "周杰倫", "開車必聽"),
        LibTrack("spotify:track:t7", "聽海", "張惠妹", PersonalLibraryMatcher.LIKED_SOURCE),
    )
    val playlists = listOf(
        LibPlaylist("p1", "spotify:playlist:p1", "Your Top Songs 2026", 100, "Spotify", "spotify", true, listOf("2026", "年度")),
        LibPlaylist("p2", "spotify:playlist:p2", "開車必聽", 40, "宏浦", "me", true),
        LibPlaylist("p3", "spotify:playlist:p3", "運動 Workout", 30, "宏浦", "me", false, listOf("健身")),
        LibPlaylist("p4", "spotify:playlist:p4", "放鬆", 12, "宏浦", "me", false, listOf("放鬆")),
    )
    fun cache(onlyMine: Boolean = true, liked: Boolean = true) = LibraryCache("me", playlists, tracks, liked, onlyMine, listOf("最愛", "喜歡"), 5, 1)
    fun matcher(c: LibraryCache = cache(), p: PhoneticNormalizer = PINYIN) = PersonalLibraryMatcher(c, p)
}

class PersonalLibraryMatcherTest {
    private val m = Lib.matcher()
    private fun track(vararg q: String) = m.matchTrack(q.toList())?.track?.uri

    // ---------- 自訂關鍵字 ----------

    @Test fun aliasMatching() {
        for (s in listOf("播放 2026", "2026", "馬上播 2026", "播放2026歌單", "幫我播放 2026 播放清單", "換成 2026", "2026 OK", "年度", "播放年度歌單"))
            assertEquals(s, "spotify:playlist:p1", m.matchAlias(listOf(s))?.uri)
        assertEquals("spotify:playlist:p3", m.matchAlias(listOf("健身"))?.uri)
        // 「放鬆」不會被當成「放」＋「鬆」而失效
        assertEquals("spotify:playlist:p4", m.matchAlias(listOf("放鬆"))?.uri)
        // 讀音相同也算（同音字）
        assertEquals("spotify:playlist:p4", m.matchAlias(listOf("放松"))?.uri)
        // 已按讚的歌曲
        val liked = m.matchAlias(listOf("播放最愛"))
        assertTrue(liked is PersonalLibraryMatcher.AliasHit.Liked)
        assertEquals("spotify:user:me:collection", liked?.uri)
        // N-best：第 1 個聽錯，第 2 個是關鍵字
        assertEquals("spotify:playlist:p1", m.matchAlias(listOf("播放 二零二六", "播放 2026"))?.uri)
        // 不相干的不要命中
        assertNull(m.matchAlias(listOf("晴天")))
        assertNull(m.matchAlias(listOf("2025")))
        assertNull(m.matchAlias(listOf("播放 2026 晴天")))
    }

    @Test fun aliasParsing() {
        assertEquals(listOf("2026", "年度", "top"), Aliases.parse(" 2026, 年度，top、2026 ,, TOP "))
        assertEquals(emptyList<String>(), Aliases.parse("  "))
        assertEquals("2026, 年度", Aliases.format(listOf("2026", "年度")))
    }

    // ---------- 自己的清單 ----------

    @Test fun personalPlaylistFuzzy() {
        assertEquals("p2", m.matchPlaylist(listOf("開車"))?.playlist?.id)
        assertEquals("p2", m.matchPlaylist(listOf("開車必聽歌單"))?.playlist?.id)
        assertEquals("p3", m.matchPlaylist(listOf("運動"))?.playlist?.id)
        assertEquals("p3", m.matchPlaylist(listOf("workout"))?.playlist?.id)
        assertEquals("p1", m.matchPlaylist(listOf("your top songs"))?.playlist?.id)
        assertNull(m.matchPlaylist(listOf("爵士")))
    }

    // ---------- 個人歌庫搜歌 ----------

    @Test fun exactAndHomophone() {
        assertEquals("spotify:track:t1", track("晴天"))
        assertEquals("spotify:track:t1", track("清天"))
        assertEquals("spotify:track:t1", track("情天"))
        assertEquals("spotify:track:t1", track("周杰倫 晴天"))
        assertEquals("spotify:track:t1", track("周杰倫的清天"))
        assertEquals("spotify:track:t2", track("高五人 披星戴月想你"))
        assertEquals("spotify:track:t2", track("披星戴月的想你"))
        assertEquals("spotify:track:t2", track("告五人披星戴月的想你"))
        assertEquals("spotify:track:t6", track("夜曲"))        // 去掉「- Remastered」
        assertEquals("spotify:track:t7", track("聽海"))
    }

    @Test fun englishFuzzy() {
        assertEquals("spotify:track:t4", track("shape of u"))
        assertEquals("spotify:track:t4", track("Shape of you"))
        assertEquals("spotify:track:t4", track("shape of you ed sheeran"))
        assertEquals("spotify:track:t3", track("yellow cold play"))
        assertEquals("spotify:track:t3", track("cold play yellow"))
        assertEquals("spotify:track:t3", track("yelow"))
    }

    @Test fun nBestRecovery() {
        // 第 1 個候選是亂掉的中文，第 2 個是正確的英文
        assertEquals("spotify:track:t4", track("削皮的油", "shape of you"))
        assertEquals("spotify:track:t1", track("請填", "晴天"))
    }

    @Test fun uncollectedFallsBelowThreshold() {
        assertNull(track("稻香"))
        assertNull(track("晴天娃娃"))
        assertNull(track("粉紅法拉利"))
        assertNull(track("聽見下雨的聲音"))
        assertNull(track("Viva la Vida"))
        assertNull(track("Perfect"))
        assertNull(track("告五人"))   // 只有歌手名：交給全域搜尋
        assertNull(track("周杰倫"))
        assertNull(track("Yellow Submarine"))
        // 歌手名很長、歌名很短：只說歌手不會誤中
        val m2 = Lib.matcher(LibraryCache(tracks = listOf(LibTrack("spotify:track:x", "22", "Taylor Swift", PersonalLibraryMatcher.LIKED_SOURCE))))
        assertNull(m2.matchTrack(listOf("Taylor Swift")))
        assertEquals("spotify:track:x", m2.matchTrack(listOf("22 Taylor Swift"))?.track?.uri)
    }

    @Test fun likedSongsToggle() {
        val off = Lib.matcher(Lib.cache(liked = false))
        assertNull(off.matchTrack(listOf("晴天")))                       // 只在已按讚裡
        assertEquals("spotify:track:t4", off.matchTrack(listOf("shape of you"))?.track?.uri) // 優先清單裡的仍可命中
    }

    @Test fun plainPhoneticFallbackStillMatchesExactAndEnglish() {
        val plain = Lib.matcher(p = PlainPhonetic)
        assertEquals("spotify:track:t1", plain.matchTrack(listOf("晴天"))?.track?.uri)
        assertEquals("spotify:track:t4", plain.matchTrack(listOf("shape of u"))?.track?.uri)
        assertNull(plain.matchTrack(listOf("稻香")))
    }

    @Test fun textHelpers() {
        assertEquals("shapeofyou", MatchText.key("Shape of U!"))
        assertEquals("夜曲", MatchText.coreTitle("夜曲 - Remastered 2020"))
        assertEquals("Yellow", MatchText.coreTitle("Yellow (Live)"))
        assertEquals(3, MatchText.levenshtein("kitten", "sitting"))
        assertEquals(0, MatchText.fuzzyContainDistance("qingtian", "zhoujielundeqingtian"))
        assertEquals(2, MatchText.fuzzyContainDistance("pixingdaiyuedexiangni", "gaowurenpixingdaiyuexiangni"))
        assertEquals("qingtian", MatchText.phon("晴天", PINYIN))
        assertTrue(MatchText.hasLatin("播 Yellow"))
        assertFalse(MatchText.hasLatin("晴天"))
    }
}

class VoiceResolverTest {
    private fun r(vararg c: String, cache: LibraryCache = Lib.cache(), ai: VoiceIntent? = null) =
        VoiceResolver.resolve(c.toList(), cache, Lib.matcher(cache), ai)

    @Test fun libraryHitQueuesByDefaultAndPlaysNowWhenAsked() {
        val q = r("清天")
        assertTrue(q is Resolution.LibraryTrack); q as Resolution.LibraryTrack
        assertEquals("spotify:track:t1", q.track.uri); assertFalse(q.playNow)
        val p = r("馬上播 清天") as Resolution.LibraryTrack
        assertEquals("spotify:track:t1", p.track.uri); assertTrue(p.playNow)
        val p2 = r("立刻播放 shape of u") as Resolution.LibraryTrack
        assertEquals("spotify:track:t4", p2.track.uri); assertTrue(p2.playNow)
        val q2 = r("下一首 高五人 披星戴月想你") as Resolution.LibraryTrack
        assertEquals("spotify:track:t2", q2.track.uri); assertFalse(q2.playNow)
        val q3 = r("播放 晴天") as Resolution.LibraryTrack
        assertFalse(q3.playNow)
    }

    @Test fun nBestCandidatesUsedForTracks() {
        val x = r("削皮的油", "shape of you") as Resolution.LibraryTrack
        assertEquals("spotify:track:t4", x.track.uri)
    }

    @Test fun uncollectedGoesGlobal() {
        val g = r("稻香") as Resolution.GlobalTrack
        assertEquals(listOf("稻香"), g.queries); assertFalse(g.playNow)
        val g2 = r("馬上播 稻香", "馬上播 到香") as Resolution.GlobalTrack
        assertEquals(listOf("稻香", "到香"), g2.queries); assertTrue(g2.playNow)
        // 原句有英文：英文候選優先
        val g3 = r("play now Viva 拉 vida", "play now Viva la Vida") as Resolution.GlobalTrack
        assertEquals("Viva la Vida", g3.queries.first())
    }

    @Test fun aliasHasHighestPriority() {
        val a = r("播放 2026") as Resolution.Context
        assertEquals("spotify:playlist:p1", a.uri); assertTrue(a.viaAlias)
        assertEquals("spotify:playlist:p1", (r("馬上播 2026") as Resolution.Context).uri)
        assertEquals("spotify:user:me:collection", (r("最愛") as Resolution.Context).uri)
    }

    @Test fun controlsStillWin() {
        assertEquals(Resolution.Control(VoiceIntent.NextTrack), r("下一首"))
        assertEquals(Resolution.Control(VoiceIntent.Pause), r("暫停"))
        assertEquals(Resolution.Control(VoiceIntent.Resume), r("繼續"))
    }

    @Test fun onlyMyPlaylistsBlocksStrangers() {
        assertEquals("spotify:playlist:p2", (r("換成開車歌單") as Resolution.Context).uri)
        assertEquals(Resolution.NotInMyPlaylists("爵士"), r("換成爵士歌單"))
        assertEquals(Resolution.PublicPlaylist("爵士"), r("換成爵士歌單", cache = Lib.cache(onlyMine = false)))
        // 還沒同步：交給即時 API 並帶著設定
        val empty = LibraryCache(onlyMyPlaylists = true)
        assertEquals(Resolution.LivePlaylist("爵士", true), r("換成爵士歌單", cache = empty))
    }

    @Test fun artistAndAiIntentPreserved() {
        assertEquals(Resolution.Artist("周杰倫"), r("聽周杰倫的歌"))
        // AI 說要立即播放：個人歌庫命中仍立即播放
        val ai = r("嗯 清天 那首", ai = VoiceIntent.PlayTrack("晴天")) as Resolution.LibraryTrack
        assertTrue(ai.playNow); assertEquals("spotify:track:t1", ai.track.uri)
        val aiq = r("那首 shape", ai = VoiceIntent.QueueTrack("Shape of You")) as Resolution.LibraryTrack
        assertFalse(aiq.playNow)
    }
}

class LibraryCacheTest {
    @Test fun jsonRoundTripAndMerge() {
        val c = Lib.cache().copy(lastSyncedAt = 123)
        val back = LibraryCache.fromJson(c.toJson())
        assertEquals(c, back)
        assertEquals(LibraryCache(), LibraryCache.fromJson("garbage"))
        assertEquals(LibraryCache(), LibraryCache.fromJson(null))
        // 重新同步：保留舊偏好；新清單（自己的）預設納入優先搜歌
        val fresh = listOf(
            LibPlaylist("p1", "spotify:playlist:p1", "Your Top Songs 2026", 101, "Spotify", "spotify"),
            LibPlaylist("p9", "spotify:playlist:p9", "新清單", 3, "宏浦", "me"),
            LibPlaylist("p8", "spotify:playlist:p8", "別人的", 3, "阿明", "ming"),
        )
        val m = c.mergeSynced("me", fresh, emptyList(), 0, 999)
        assertEquals(listOf("2026", "年度"), m.playlists[0].aliases)
        assertTrue(m.playlists[0].prioritySearch)
        assertEquals(101, m.playlists[0].trackCount)
        assertTrue(m.playlists[1].prioritySearch)
        assertFalse(m.playlists[2].prioritySearch)
        assertEquals(999, m.lastSyncedAt)
        assertTrue(m.onlyMyPlaylists); assertEquals(listOf("最愛", "喜歡"), m.likedAliases)
    }

    @Test fun staleAndSummary() {
        assertTrue(LibraryCache().isStale(1000))
        val c = LibraryCache(tracks = Lib.tracks, playlists = Lib.playlists, lastSyncedAt = 1_000)
        assertFalse(c.isStale(1_000 + 3600_000))
        assertTrue(c.isStale(1_000 + 25 * 3600_000L))
        assertEquals("已索引 7 首歌曲 · 4 個清單 · 剛剛更新", c.summary(1_000 + 30_000))
        assertEquals("尚未同步", LibraryCache().summary(0))
    }

    @Test fun parsePages() {
        val pl = """{"items":[null,{"id":"a","uri":"spotify:playlist:a","name":"A","owner":{"id":"me","display_name":"宏浦"},"tracks":{"total":12}},
            {"id":"b","uri":"spotify:playlist:b","name":"B","owner":{"id":"x","display_name":"X"},"items":{"total":7}}],
            "next":"https://api.spotify.com/v1/me/playlists?offset=50&limit=50","total":60}"""
        val p = LibraryParse.playlists(pl)
        assertEquals(2, p.items.size); assertEquals(12, p.items[0].trackCount); assertEquals(7, p.items[1].trackCount)
        assertEquals("me", p.items[0].ownerId); assertEquals("https://api.spotify.com/v1/me/playlists?offset=50&limit=50", p.next)
        val tr = """{"items":[{"track":{"uri":"spotify:track:1","name":"晴天","artists":[{"name":"周杰倫"}]}},
            {"item":{"uri":"spotify:track:2","name":"Yellow","artists":[{"name":"Coldplay"},{"name":"X"}]}},
            {"track":null},{"track":{"uri":"spotify:local:abc","name":"本機","is_local":true}},
            {"item":{"uri":"spotify:episode:9","name":"Podcast"}}],"next":null,"total":5}"""
        val t = LibraryParse.tracks(tr, "已按讚的歌曲")
        assertEquals(listOf("晴天", "Yellow"), t.items.map { it.name })
        assertEquals("Coldplay、X", t.items[1].artists)
        assertNull(t.next); assertEquals(5, t.total)
        assertEquals(2, LibraryParse.dedupe(t.items + t.items).size)
        assertEquals("u1" to "宏浦", LibraryParse.me("""{"id":"u1","display_name":"宏浦"}"""))
    }

    @Test fun scopeUpgrade() {
        assertTrue(Spotify.SCOPES.split(' ').containsAll(listOf("user-library-read", "playlist-read-private", "playlist-read-collaborative")))
        assertFalse(ScopeVersion.needsRelink(false, null, false))
        assertTrue(ScopeVersion.needsRelink(true, "user-modify-playback-state playlist-read-private playlist-read-collaborative", false))
        assertFalse(ScopeVersion.needsRelink(true, Spotify.SCOPES, false))
        assertTrue(ScopeVersion.needsRelink(true, Spotify.SCOPES, forbidden = true))
        assertTrue(ScopeVersion.needsRelink(true, "", false))
    }
}

class NBestTest {
    @Test fun bufferCandidates() {
        val b = VoiceBuffer()
        b.commit("播放", listOf("撥放"))
        b.commit("削皮的油", listOf("shape of you", "削皮的油 OK"))
        val c = b.candidates()
        assertEquals("播放 削皮的油", c[0])
        assertTrue(c.contains("播放 shape of you"))
        assertTrue(c.contains("撥放 削皮的油"))
        assertEquals(c.size, c.distinct().size)
        assertTrue(c.size <= 5)
        // OK 在每個候選都會被拿掉
        val b2 = VoiceBuffer()
        b2.commit("晴天 OK", listOf("清天 okay", "情天"))
        assertEquals(listOf("晴天", "清天", "情天"), b2.candidates())
        b2.dropLast(); assertTrue(b2.candidates().isEmpty())
        // 即時結果（尚未定稿）接在最後
        val b3 = VoiceBuffer(); b3.commit("下一首", listOf("夏一首"))
        assertEquals("下一首 晴天", b3.candidates("晴天 OK")[0])
    }

    @Test fun aiUserContentListsCandidates() {
        assertEquals("晴天", AiIntentParse.userContent(listOf("晴天")))
        val t = AiIntentParse.userContent(listOf("削皮的油", "shape of you", "削皮的油"))
        assertTrue(t.contains("1. 削皮的油") && t.contains("2. shape of you") && !t.contains("3."))
        assertTrue(AiIntentParse.SYSTEM.contains("多個語音辨識候選"))
    }
}
