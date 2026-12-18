package com.hongpu.autosilent.features.spotify

import com.hongpu.autosilent.features.spotify.VoiceIntent.*
import org.junit.Assert.*
import org.junit.Test

/** v2.14：隨機播放、循環、從頭播放與複合指令。 */
class PlaybackCommandsTest {
    private fun p(s: String) = LocalIntentParser.parse(s)

    @Test fun shuffleOn() {
        for (s in listOf("開隨機", "開啟隨機", "打開隨機", "開隨機播放", "開啟隨機播放", "打開隨機播放", "隨機播放", "shuffle on",
            "開隨機吧", "幫我開啟隨機播放", "請打開隨機", "開啟隨機 OK", "Shuffle On"))
            assertEquals(s, SetShuffle(true), p(s))
    }

    @Test fun shuffleOff() {
        for (s in listOf("關隨機", "關閉隨機", "關掉隨機", "取消隨機", "取消隨機播放", "關閉隨機播放", "關掉隨機播放", "不要隨機", "shuffle off",
            "幫我關掉隨機", "取消隨機播放 OK", "不要隨機播放"))
            assertEquals(s, SetShuffle(false), p(s))
    }

    @Test fun shuffleThenPlayPlaylist() {
        val on = listOf("開隨機播 2026", "開啟隨機播放 2026", "隨機播放 2026", "開隨機再放 2026", "先打開隨機再播 2026", "打開隨機播放 2026",
            "開隨機播放運動歌單", "隨機播放 2026 OK")
        for (s in on) {
            val i = p(s); assertTrue("$s -> $i", i is PlayCollection); i as PlayCollection
            assertEquals(s, true, i.shuffle); assertFalse(s, i.fromStart)
        }
        assertEquals("2026", (p("開隨機播 2026") as PlayCollection).target)
        assertEquals("運動歌單", (p("開隨機播放運動歌單") as PlayCollection).target)
        val off = listOf("關隨機播 2026", "關掉隨機再播 2026", "關閉隨機播放 2026", "先關掉隨機再播 2026", "取消隨機播放 2026",
            "關隨機播放開車歌單", "關閉隨機再播放 2026")
        for (s in off) {
            val i = p(s); assertTrue("$s -> $i", i is PlayCollection); i as PlayCollection
            assertEquals(s, false, i.shuffle)
        }
        assertEquals("開車歌單", (p("關隨機播放開車歌單") as PlayCollection).target)
    }

    @Test fun shuffleThenPlayLiked() {
        assertEquals(PlayCollection("按讚", shuffle = true), p("隨機播按讚"))
        assertEquals(PlayCollection("按讚", shuffle = false), p("取消隨機播按讚"))
        assertEquals(PlayCollection("最愛", shuffle = true), p("開隨機播最愛"))
    }

    @Test fun restartAlone() {
        for (s in listOf("從頭播", "從頭開始", "從頭開始播放", "重頭播", "重頭開始", "重新播放", "這首從頭播", "從頭聽", "restart",
            "從頭播放", "重頭開始播放", "幫我從頭播", "從頭開始吧 OK"))
            assertEquals(s, RestartCurrent, p(s))
    }

    @Test fun restartPlaylist() {
        for (s in listOf("從頭播 2026", "從頭開始播 2026", "從頭開始播放 2026", "重頭播 2026", "重新播放 2026", "從頭播運動歌單", "從頭播開車播放清單")) {
            val i = p(s); assertTrue("$s -> $i", i is PlayCollection); i as PlayCollection
            assertTrue(s, i.fromStart); assertNull(s, i.shuffle)
        }
        assertEquals(PlayCollection("按讚", fromStart = true), p("從頭播按讚"))
        assertEquals(PlayCollection("按讚", fromStart = true), p("從頭開始播放按讚"))
        assertEquals("運動歌單", (p("從頭播運動歌單") as PlayCollection).target)
    }

    @Test fun repeatModes() {
        for (s in listOf("單曲循環", "重複播放這首", "重複這首", "repeat track", "repeat one", "開啟單曲循環"))
            if (s != "開啟單曲循環") assertEquals(s, SetRepeat("track"), p(s))
        for (s in listOf("清單循環", "歌單循環", "全部循環", "循環播放", "開啟循環", "repeat all", "repeat context", "循環播放歌單"))
            assertEquals(s, SetRepeat("context"), p(s))
        for (s in listOf("關閉循環", "取消循環", "關掉循環", "不要循環", "repeat off", "關閉循環播放"))
            assertEquals(s, SetRepeat("off"), p(s))
    }

    @Test fun noSequentialPlaybackCommand() {
        // 使用者明確不要「順序播放」指令
        assertEquals(QueueTrack("順序播放"), p("順序播放"))
        assertTrue(p("順序播放 2026") !is PlayCollection)
    }

    @Test fun doesNotHijackSongsOrExistingCommands() {
        for (s in listOf("隨機", "循環", "從頭", "重頭戲", "從頭開始的地方", "循環播放晴天")) assertTrue("$s -> ${p(s)}", p(s) is QueueTrack)
        assertEquals(QueueTrack("重頭戲"), p("重頭戲"))
        // 既有指令不變
        assertEquals(NextTrack, p("下一首"))
        assertEquals(PreviousTrack, p("上一首"))
        assertEquals(Pause, p("暫停"))
        assertEquals(Resume, p("繼續"))
        assertEquals(Resume, p("播放"))
        assertEquals(QueueTrack("晴天"), p("晴天"))
        assertEquals(QueueTrack("晴天"), p("下一首 晴天"))
        assertEquals(QueueTrack("聽海"), p("聽海"))
        assertEquals(PlayTrack("晴天"), p("馬上播 晴天"))
        assertEquals(QueueTrack("2026"), p("播放 2026"))
        assertEquals(PlayPlaylist("運動"), p("換成運動歌單"))
        assertEquals(PlayPlaylist("開車"), p("播我的開車播放清單"))
        assertEquals(PlayArtist("周杰倫"), p("聽周杰倫的歌"))
        assertEquals(QueueTrack("重新開始"), p("重新開始"))
    }

    @Test fun aiActions() {
        assertEquals(SetShuffle(true), AiIntentParse.parseIntentJson("""{"action":"shuffle_on","query":""}"""))
        assertEquals(SetShuffle(false), AiIntentParse.parseIntentJson("""{"action":"shuffle_off","query":""}"""))
        assertEquals(SetRepeat("track"), AiIntentParse.parseIntentJson("""{"action":"repeat_track"}"""))
        assertEquals(SetRepeat("context"), AiIntentParse.parseIntentJson("""{"action":"repeat_all"}"""))
        assertEquals(SetRepeat("off"), AiIntentParse.parseIntentJson("""{"action":"repeat_off"}"""))
        assertEquals(RestartCurrent, AiIntentParse.parseIntentJson("""{"action":"restart"}"""))
        assertEquals(PlayCollection("2026", shuffle = false), AiIntentParse.parseIntentJson("""{"action":"play_collection","query":"2026","shuffle":false}"""))
        assertEquals(PlayCollection("按讚", fromStart = true), AiIntentParse.parseIntentJson("""{"action":"play_collection","query":"按讚","from_start":true}"""))
        assertNull(AiIntentParse.parseIntentJson("""{"action":"play_collection","query":""}"""))
        // 舊 action 不變
        assertEquals(QueueTrack("晴天"), AiIntentParse.parseIntentJson("""{"action":"queue_track","query":"晴天"}"""))
        assertTrue(AiIntentParse.SYSTEM.contains("shuffle_on"))
    }

    @Test fun bodiesAndOffsets() {
        assertEquals("""{"context_uri":"spotify:playlist:p1"}""", PlaybackBodies.context("spotify:playlist:p1"))
        assertEquals("""{"context_uri":"spotify:playlist:p1","offset":{"position":0}}""", PlaybackBodies.context("spotify:playlist:p1", 0))
        assertEquals("""{"context_uri":"spotify:playlist:p1","offset":{"position":7}}""", PlaybackBodies.context("spotify:playlist:p1", 7))
        // 已按讚的歌曲不帶位置
        assertEquals("""{"context_uri":"spotify:user:me:collection"}""", PlaybackBodies.context("spotify:user:me:collection", 0))
        assertTrue(PlaybackBodies.isCollection("spotify:user:me:collection"))

        assertEquals(0, PlaybackBodies.startOffset("spotify:playlist:p1", null, true, 100))
        assertNull(PlaybackBodies.startOffset("spotify:user:me:collection", null, true, 100))
        assertEquals(42, PlaybackBodies.startOffset("spotify:playlist:p1", true, false, 100) { 42 })
        assertNull(PlaybackBodies.startOffset("spotify:playlist:p1", false, false, 100) { 42 })
        assertNull(PlaybackBodies.startOffset("spotify:playlist:p1", true, false, 1))
        assertNull(PlaybackBodies.startOffset("spotify:playlist:p1", true, false, null))
        assertNull(PlaybackBodies.startOffset("spotify:user:me:collection", true, false, 100))
        assertNull(PlaybackBodies.startOffset("spotify:playlist:p1", null, false, 100))
        // 從頭優先於隨機位置
        assertEquals(0, PlaybackBodies.startOffset("spotify:playlist:p1", true, true, 100) { 42 })
    }

    @Test fun likedWords() {
        for (s in listOf("按讚", "已按讚的歌曲", "按讚的歌", "喜歡的歌曲", "liked songs", "按讚歌單")) assertTrue(s, PlaybackCommands.isLikedWord(s))
        assertFalse(PlaybackCommands.isLikedWord("晴天"))
    }
}

class PlaybackResolverTest {
    private fun r(vararg c: String, cache: LibraryCache = Lib.cache(), ai: VoiceIntent? = null) =
        VoiceResolver.resolve(c.toList(), cache, Lib.matcher(cache), ai)
    private fun ctx(x: Resolution): Resolution.Context { assertTrue("$x", x is Resolution.Context); return x as Resolution.Context }

    @Test fun controls() {
        assertEquals(Resolution.Control(SetShuffle(true)), r("開隨機"))
        assertEquals(Resolution.Control(SetShuffle(false)), r("關閉隨機播放"))
        assertEquals(Resolution.Control(RestartCurrent), r("從頭播"))
        assertEquals(Resolution.Control(SetRepeat("track")), r("單曲循環"))
        assertEquals(Resolution.Control(SetRepeat("context")), r("歌單循環"))
        assertEquals(Resolution.Control(SetRepeat("off")), r("取消循環"))
        // 既有控制不變
        assertEquals(Resolution.Control(NextTrack), r("下一首"))
        assertEquals(Resolution.Control(Resume), r("繼續"))
    }

    @Test fun comboViaAlias() {
        val a = ctx(r("關隨機播 2026"))
        assertEquals("spotify:playlist:p1", a.uri); assertTrue(a.viaAlias); assertEquals(false, a.shuffle); assertEquals(100, a.trackCount)
        val b = ctx(r("開隨機播 2026"))
        assertEquals(true, b.shuffle)
        val c = ctx(r("關掉隨機再播 2026"))
        assertEquals("spotify:playlist:p1", c.uri); assertEquals(false, c.shuffle)
        val d = ctx(r("先關掉隨機再播 2026"))
        assertEquals(false, d.shuffle)
        val e = ctx(r("開隨機播放健身"))
        assertEquals("spotify:playlist:p3", e.uri); assertEquals(true, e.shuffle)
    }

    @Test fun comboViaPersonalPlaylistMatch() {
        val a = ctx(r("開隨機播 開車"))
        assertEquals("spotify:playlist:p2", a.uri); assertFalse(a.viaAlias); assertEquals(true, a.shuffle); assertEquals(40, a.trackCount)
        val b = ctx(r("關隨機播放開車歌單"))
        assertEquals("spotify:playlist:p2", b.uri); assertEquals(false, b.shuffle)
    }

    @Test fun comboLikedSongs() {
        for (s in listOf("隨機播按讚", "開隨機播最愛")) {
            val a = ctx(r(s)); assertEquals(s, "spotify:user:me:collection", a.uri); assertEquals(s, true, a.shuffle)
        }
        val b = ctx(r("取消隨機播按讚"))
        assertEquals("spotify:user:me:collection", b.uri); assertEquals(false, b.shuffle)
        val c = ctx(r("從頭播按讚"))
        assertEquals("spotify:user:me:collection", c.uri); assertTrue(c.fromStart); assertNull(c.shuffle)
    }

    @Test fun restartFromFirstTrack() {
        val a = ctx(r("從頭播 2026"))
        assertEquals("spotify:playlist:p1", a.uri); assertTrue(a.fromStart); assertNull(a.shuffle)
        val b = ctx(r("從頭開始播 開車"))
        assertEquals("spotify:playlist:p2", b.uri); assertTrue(b.fromStart)
        val c = ctx(r("從頭播運動歌單"))
        assertEquals("spotify:playlist:p3", c.uri); assertTrue(c.fromStart)
    }

    @Test fun comboRespectsOnlyMyPlaylists() {
        assertEquals(Resolution.NotInMyPlaylists("爵士", shuffle = false), r("關隨機播爵士歌單"))
        assertEquals(Resolution.PublicPlaylist("爵士", shuffle = true), r("開隨機播爵士歌單", cache = Lib.cache(onlyMine = false)))
        assertEquals(Resolution.LivePlaylist("爵士", true, fromStart = true), r("從頭播爵士歌單", cache = LibraryCache(onlyMyPlaylists = true)))
        // 「隨機播放 晴天」：對象當清單處理，不會誤播歌曲
        assertTrue(r("隨機播放 晴天") is Resolution.NotInMyPlaylists)
    }

    @Test fun nBestAndAi() {
        // 第 1 個候選聽錯，第 2 個是指令
        assertEquals(Resolution.Control(SetShuffle(false)), r("官隨機", "關隨機"))
        // AI 判斷為複合指令
        val a = ctx(r("把隨機取消然後放 2026 那個", ai = PlayCollection("2026", shuffle = false)))
        assertEquals("spotify:playlist:p1", a.uri); assertEquals(false, a.shuffle)
        assertEquals(Resolution.Control(SetRepeat("track")), r("這首一直重複好了", ai = SetRepeat("track")))
        // AI 把「關隨機播 2026」誤判成清單：內建規則優先
        val b = ctx(r("關隨機播 2026", ai = PlayPlaylist("2026")))
        assertEquals(false, b.shuffle)
        // AI 一般結果不受影響
        assertTrue(r("嗯 清天 那首", ai = PlayTrack("晴天")) is Resolution.LibraryTrack)
    }

    @Test fun aliasEqualToCommandWins() {
        val c = Lib.cache().let { it.copy(playlists = it.playlists.map { p -> if (p.id == "p2") p.copy(aliases = listOf("隨機播放")) else p }) }
        val a = ctx(r("隨機播放", cache = c))
        assertEquals("spotify:playlist:p2", a.uri); assertNull(a.shuffle)
    }

    @Test fun v213Regression() {
        assertEquals("spotify:playlist:p1", ctx(r("播放 2026")).uri)
        assertNull(ctx(r("播放 2026")).shuffle)
        assertTrue(r("清天") is Resolution.LibraryTrack)
        assertTrue(r("稻香") is Resolution.GlobalTrack)
        assertEquals(Resolution.NotInMyPlaylists("爵士"), r("換成爵士歌單"))
    }

    // ---------- v2.20：已按讚「從頭播」從最上面那首開始；「取消」指令 ----------

    @Test fun likedFromTopUsesTrackUriOffset() {
        val liked = "spotify:user:me:collection"
        assertEquals("""{"context_uri":"spotify:user:me:collection","offset":{"uri":"spotify:track:abc123"}}""",
            PlaybackBodies.context(liked, null, "spotify:track:abc123"))
        // 位置 offset 對已按讚仍然不帶
        assertEquals("""{"context_uri":"spotify:user:me:collection"}""", PlaybackBodies.context(liked, 0))
        // 不像歌曲 uri 的值不放進請求
        assertEquals("""{"context_uri":"spotify:user:me:collection"}""", PlaybackBodies.context(liked, null, "spotify:track:a\"b"))
        assertEquals("""{"context_uri":"spotify:user:me:collection"}""", PlaybackBodies.context(liked, null, "spotify:album:x1"))
        assertTrue(PlaybackBodies.needsNewestLiked(liked, fromStart = true))
        assertFalse(PlaybackBodies.needsNewestLiked(liked, fromStart = false))
        assertFalse(PlaybackBodies.needsNewestLiked("spotify:playlist:p1", fromStart = true))
    }

    @Test fun restartLikedStillParsesAsFromStart() {
        val i = LocalIntentParser.parse("從頭播放按讚")
        assertTrue(i.toString(), i is VoiceIntent.PlayCollection && i.fromStart)
    }

    @Test fun cancelWordOnlyWhenWholeSentence() {
        for (s in listOf("取消", "取消。", " 取消 ", "取消吧", "取消啦", "先取消", "取消收音", "Cancel", "取消 OK")) assertTrue(s, PlaybackCommands.isCancel(s))
        for (s in listOf("取消隨機", "取消循環", "取消隨機播放", "播放取消", "取消的歌", "")) assertFalse(s, PlaybackCommands.isCancel(s))
        // 原本的取消隨機／循環指令不受影響
        assertEquals(VoiceIntent.SetShuffle(false), LocalIntentParser.parse("取消隨機"))
        assertEquals(VoiceIntent.SetRepeat("off"), LocalIntentParser.parse("取消循環"))
    }
}
