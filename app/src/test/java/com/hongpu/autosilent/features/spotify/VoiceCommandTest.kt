package com.hongpu.autosilent.features.spotify

import com.hongpu.autosilent.features.spotify.StopWord.Result
import com.hongpu.autosilent.features.spotify.VoiceIntent.*
import org.junit.Assert.*
import org.junit.Test

class StopWordTest {
    private fun det(s: String) = (StopWord.check(s) as? Result.Detected)?.text

    @Test fun detectsVariants() {
        assertEquals("晴天", det("晴天 OK"))
        assertEquals("晴天", det("晴天OK"))
        assertEquals("下一首 晴天", det("下一首 晴天 okay"))
        assertEquals("晴天", det("晴天 OK。"))
        assertEquals("晴天", det("晴天，ok！ "))
        assertEquals("晴天", det("晴天 o.k."))
        assertEquals("晴天", det("晴天 O.K"))
        assertEquals("晴天", det("晴天 歐k"))
        assertEquals("晴天", det("晴天歐K"))
        assertEquals("Shape of You", det("Shape of You Okay"))
    }

    @Test fun neverTriggersOnHao() {
        assertEquals(Result.None, StopWord.check("好久不見"))
        assertEquals(Result.None, StopWord.check("好想你"))
        assertEquals(Result.None, StopWord.check("播放 好"))
        assertEquals(Result.None, StopWord.check("晴天 好"))
    }

    @Test fun okInsideWordsIgnored() {
        assertEquals(Result.None, StopWord.check("Bangkok"))
        assertEquals(Result.None, StopWord.check("OK 繃"))
        assertEquals(Result.None, StopWord.check("Book"))
    }

    @Test fun onlyOk() {
        assertEquals(Result.OnlyStop, StopWord.check("OK"))
        assertEquals(Result.OnlyStop, StopWord.check(" okay。"))
        assertEquals("", StopWord.strip("ok"))
        assertEquals("晴天", StopWord.strip("晴天"))
    }

    @Test fun multiSegmentAccumulation() {
        val b = VoiceBuffer()
        b.commit("下一首")
        assertEquals(Result.None, StopWord.check(b.text))
        assertEquals("下一首 晴天", b.preview("晴天"))
        assertEquals("下一首 晴天", det(b.preview("晴天 OK")))
        b.commit("晴天")
        b.commit("")
        b.commit("  OK ")
        assertEquals("下一首 晴天 OK", b.text)
        assertEquals("下一首 晴天", det(b.text))
        b.dropLast(); assertEquals("下一首 晴天", b.text)
        b.clear(); assertTrue(b.isEmpty)
    }

    @Test fun limits() {
        val l = ListenLimits(45_000, 25_000)
        assertFalse(l.shouldStop(0, 0, 10_000))
        assertTrue(l.shouldStop(0, 0, 25_000))
        assertFalse(l.shouldStop(0, 30_000, 44_000))
        assertTrue(l.shouldStop(0, 40_000, 45_000))
    }
}

class LocalIntentParserTest {
    private fun p(s: String) = LocalIntentParser.parse(s)

    @Test fun queue() {
        assertEquals(QueueTrack("晴天"), p("下一首 晴天"))
        assertEquals(QueueTrack("晴天"), p("下一首晴天"))
        assertEquals(QueueTrack("晴天"), p("下一首播晴天"))
        assertEquals(QueueTrack("周杰倫 晴天"), p("下一首放 周杰倫 晴天"))
        assertEquals(QueueTrack("晴天"), p("下一首 晴天 okay"))
        assertEquals(QueueTrack("晴天"), p("排隊 晴天"))
        assertEquals(QueueTrack("晴天"), p("待播晴天"))
        assertEquals(QueueTrack("晴天"), p("插播 晴天"))
        assertEquals(QueueTrack("晴天"), p("加入序列 晴天"))
        assertEquals(QueueTrack("晴天"), p("放序列晴天"))
        assertEquals(QueueTrack("晴天"), p("加到待播 晴天"))
        assertEquals(QueueTrack("晴天"), p("待會播晴天"))
        assertEquals(QueueTrack("晴天"), p("等一下播 晴天"))
        assertEquals(QueueTrack("晴天"), p("把晴天加入序列"))
        assertEquals(QueueTrack("晴天"), p("幫我把晴天加到待播"))
        assertEquals(QueueTrack("聽海"), p("下一首 聽海"))
        assertEquals(QueueTrack("放手"), p("下一首放手"))
    }

    @Test fun bareCommands() {
        assertEquals(NextTrack, p("下一首"))
        assertEquals(NextTrack, p("跳過"))
        assertEquals(NextTrack, p("換下一首"))
        assertEquals(NextTrack, p("下一首吧"))
        assertEquals(NextTrack, p("下一首 OK"))
        assertEquals(PreviousTrack, p("上一首"))
        assertEquals(Pause, p("暫停"))
        assertEquals(Pause, p("停一下"))
        assertEquals(Pause, p("幫我暫停"))
        assertEquals(Resume, p("繼續"))
        assertEquals(Resume, p("繼續播"))
        assertEquals(Resume, p("恢復播放"))
    }

    @Test fun playlists() {
        assertEquals(PlayPlaylist("運動"), p("換成運動歌單"))
        assertEquals(PlayPlaylist("開車"), p("播我的開車播放清單"))
        assertEquals(PlayPlaylist("健身"), p("換一個健身播放清單"))
        assertEquals(PlayPlaylist("運動"), p("換 運動 歌單"))
        assertEquals(PlayPlaylist("放鬆"), p("播放放鬆播放清單"))
        assertEquals(PlayPlaylist("開車"), p("聽開車的歌單"))
        assertEquals(PlayPlaylist("運動"), p("歌單 運動"))
        assertEquals(PlayPlaylist("運動"), p("播放清單運動"))
        assertEquals(PlayPlaylist("華語流行"), p("幫我換成華語流行歌單"))
    }

    @Test fun artists() {
        assertEquals(PlayArtist("周杰倫"), p("聽周杰倫的歌"))
        assertEquals(PlayArtist("五月天"), p("播五月天的歌"))
        assertEquals(PlayArtist("Taylor Swift"), p("換成 Taylor Swift 的歌"))
    }

    @Test fun tracks() {
        assertEquals(PlayTrack("聽海"), p("聽海"))
        assertEquals(PlayTrack("放手"), p("放手"))
        assertEquals(PlayTrack("晴天"), p("晴天"))
        assertEquals(PlayTrack("周杰倫 晴天"), p("播放周杰倫 晴天"))
        assertEquals(PlayTrack("好久不見"), p("好久不見"))
        assertEquals(PlayTrack("粉紅法拉利"), p("幫我放粉紅法拉利"))
        assertEquals(PlayTrack("下雨天"), p("下雨天"))
    }
}

class AiIntentParseTest {
    @Test fun openAiResponse() {
        val body = """{"choices":[{"message":{"role":"assistant","content":"{\"action\":\"queue_track\",\"query\":\"晴天\"}"}}]}"""
        assertEquals(QueueTrack("晴天"), AiIntentParse.parseResponse(body))
    }

    @Test fun geminiResponse() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"{\"action\": \"play_playlist\", \"query\": \"下雨 騎車 放鬆\"}"}],"role":"model"}}]}"""
        assertEquals(PlayPlaylist("下雨 騎車 放鬆"), AiIntentParse.parseResponse(body))
    }

    @Test fun fencedAndControls() {
        assertEquals(PlayArtist("周杰倫"), AiIntentParse.parseIntentJson("```json\n{\"action\":\"play_artist\",\"query\":\"周杰倫\"}\n```"))
        assertEquals(NextTrack, AiIntentParse.parseIntentJson("{\"action\":\"next\",\"query\":\"\"}"))
        assertEquals(PreviousTrack, AiIntentParse.parseIntentJson("{\"action\":\"previous\"}"))
        assertEquals(Pause, AiIntentParse.parseIntentJson("{\"action\":\"PAUSE\",\"query\":\"\"}"))
        assertEquals(Resume, AiIntentParse.parseIntentJson("{\"action\":\"resume\"}"))
        assertEquals(PlayTrack("晴天"), AiIntentParse.parseIntentJson("好的：{\"action\":\"play_track\",\"query\":\"晴天\"}"))
    }

    @Test fun malformedReturnsNullSoLocalFallbackRuns() {
        assertNull(AiIntentParse.parseResponse("not json"))
        assertNull(AiIntentParse.parseResponse("""{"error":{"message":"API key not valid"}}"""))
        assertNull(AiIntentParse.parseResponse("""{"choices":[{"message":{"content":"我不知道"}}]}"""))
        assertNull(AiIntentParse.parseIntentJson("{\"action\":\"dance\",\"query\":\"x\"}"))
        assertNull(AiIntentParse.parseIntentJson("{\"action\":\"play_track\",\"query\":\"\"}"))
        assertNull(AiIntentParse.parseIntentJson(null))
        val text = "下一首 晴天"
        val cmd = AiIntentParse.parseResponse("<html>500</html>") ?: LocalIntentParser.parse(text)
        assertEquals(QueueTrack("晴天"), cmd)
    }

    @Test fun requestBodiesAreValidJson() {
        val o = org.json.JSONObject(AiIntentParse.openAiBody("gpt-6-luna", "下一首 晴天", true))
        assertEquals("none", o.getString("reasoning_effort"))
        assertEquals("json_object", o.getJSONObject("response_format").getString("type"))
        val g = org.json.JSONObject(AiIntentParse.geminiBody("晴天"))
        assertEquals("application/json", g.getJSONObject("generationConfig").getString("responseMimeType"))
    }
}

class SpotifyListsTest {
    private val mine = """{"items":[
        {"id":"a1","uri":"spotify:playlist:a1","name":"開車必聽","owner":{"display_name":"宏浦"}},
        {"id":"a2","uri":"spotify:playlist:a2","name":"運動 Workout 2026","owner":{"display_name":"宏浦"}},
        {"id":"a3","uri":"spotify:playlist:a3","name":"運動","owner":{"display_name":"宏浦"}},
        null,
        {"id":"a4","uri":"spotify:playlist:a4","name":"Chill 放鬆","owner":{"display_name":"宏浦"}}]}"""

    @Test fun ownPlaylistsAndMatching() {
        val l = SpotifyLists.playlists(mine)
        assertEquals(4, l.size)
        assertEquals("a1", SpotifyLists.matchOwn("開車", l)?.id)
        assertEquals("a3", SpotifyLists.matchOwn("運動", l)?.id) // 完全相同優先
        assertEquals("a4", SpotifyLists.matchOwn("放鬆", l)?.id)
        assertEquals("a1", SpotifyLists.matchOwn("開車必聽歌單", l)?.id)
        assertNull(SpotifyLists.matchOwn("健身", l))
        assertNull(SpotifyLists.matchOwn("", l))
    }

    @Test fun searchWithNullItems() {
        val json = """{"playlists":{"href":"x","items":[null,{"id":"p1","uri":"spotify:playlist:p1","name":"健身房","owner":{"display_name":"Spotify"}},null,{"id":"","uri":""}]}}"""
        val l = SpotifyLists.playlists(json)
        assertEquals(1, l.size)
        assertEquals("健身房", l[0].name)
        assertTrue(SpotifyLists.playlists("""{"playlists":{"items":[null,null]}}""").isEmpty())
        assertTrue(SpotifyLists.playlists("""{"playlists":{}}""").isEmpty())
    }

    @Test fun artists() {
        val json = """{"artists":{"items":[null,{"id":"x1","uri":"spotify:artist:x1","name":"周杰倫 Tribute"},{"id":"x2","uri":"spotify:artist:x2","name":"周杰倫"}]}}"""
        val l = SpotifyLists.artists(json)
        assertEquals(2, l.size)
        assertEquals("x2", SpotifyLists.bestArtist("周杰倫", l)?.id)
        assertEquals("x1", SpotifyLists.bestArtist("周董", l)?.id)
    }

    @Test fun scopes() {
        assertTrue(ScopeRules.hasPrivatePlaylists("user-read-playback-state playlist-read-private user-modify-playback-state"))
        assertFalse(ScopeRules.hasPrivatePlaylists("user-modify-playback-state user-read-playback-state"))
        assertFalse(ScopeRules.hasPrivatePlaylists(""))
        assertFalse(ScopeRules.hasPrivatePlaylists(null))
    }
}
