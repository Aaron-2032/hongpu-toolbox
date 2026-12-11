package com.hongpu.autosilent.features.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class SpotifyLogicTest {
    // ---------- PKCE ----------
    @Test fun pkceRfc7636Vector() {
        // RFC 7636 附錄 B 的官方範例
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }

    @Test fun pkceVerifierFormat() {
        val r = SecureRandom()
        repeat(20) {
            val v = Pkce.verifier(r)
            assertTrue(v.length in 43..128)
            assertTrue(Regex("^[A-Za-z0-9_-]+$").matches(v))
            val ch = Pkce.challenge(v)
            assertEquals(43, ch.length); assertFalse(ch.contains("="))
        }
        assertTrue(Pkce.verifier(r) != Pkce.verifier(r))
    }

    @Test fun clientIdValidation() {
        assertTrue(ClientIdRule.isValid("0123456789abcdef0123456789ABCDEF"))
        assertTrue(ClientIdRule.isValid("  0123456789abcdef0123456789abcdef "))
        assertFalse(ClientIdRule.isValid("0123456789abcdef"))
        assertFalse(ClientIdRule.isValid("0123456789abcdef0123456789abcdeg"))
        assertFalse(ClientIdRule.isValid(""))
    }

    // ---------- 語音字句整理 ----------
    @Test fun chineseFillers() {
        assertEquals("晴天", QueryCleaner.clean("晴天"))
        assertEquals("周杰倫晴天", QueryCleaner.clean("播放周杰倫晴天"))
        assertEquals("周杰倫 晴天", QueryCleaner.clean("播放 周杰倫 晴天"))
        assertEquals("粉紅法拉利", QueryCleaner.clean("幫我放粉紅法拉利"))
        assertEquals("山歌王", QueryCleaner.clean("我要聽山歌王"))
        assertEquals("雨天", QueryCleaner.clean("想聽雨天"))
        assertEquals("雨天", QueryCleaner.clean("幫我播雨天"))
        assertEquals("雨天", QueryCleaner.clean("用 Spotify 播放雨天"))
        assertEquals("雨天", QueryCleaner.clean("在Spotify播放雨天。"))
        assertEquals("晴天", QueryCleaner.clean("播放晴天這首歌"))
        assertEquals("告白氣球", QueryCleaner.clean("我想聽告白氣球好嗎"))
    }

    @Test fun singleCharPrefixesOnlyInAggressiveCandidate() {
        // 「放」「聽」單字前綴：保守版不動，積極版才拿掉
        assertEquals(listOf("放晴天", "晴天"), QueryCleaner.candidates("放晴天"))
        assertEquals(listOf("聽周杰倫晴天", "周杰倫晴天"), QueryCleaner.candidates("聽周杰倫晴天"))
        // 歌名本身就是「聽海」「放手」：剩一個字就不拿
        assertEquals(listOf("聽海"), QueryCleaner.candidates("聽海"))
        assertEquals(listOf("放手"), QueryCleaner.candidates("放手"))
        assertEquals(listOf("聽海"), QueryCleaner.candidates("播放聽海"))
    }

    @Test fun englishFillers() {
        assertEquals("Shape of You", QueryCleaner.clean("play Shape of You"))
        assertEquals("Shape of You", QueryCleaner.clean("Play Shape of You on Spotify"))
        assertEquals("Yellow", QueryCleaner.clean("please play Yellow"))
        assertEquals("Bohemian Rhapsody", QueryCleaner.clean("I want to listen to Bohemian Rhapsody"))
        assertEquals("Playground", QueryCleaner.clean("Playground"))       // 不能把 play 從單字中間切掉
        assertEquals("周杰倫 Mojito", QueryCleaner.clean("播放周杰倫 Mojito"))
    }

    @Test fun neverEmpty() {
        assertEquals("播放", QueryCleaner.clean("播放"))
        assertEquals("", QueryCleaner.clean("   "))
    }

    // ---------- 搜尋結果解析 ----------
    private val searchJson = """
        {"tracks":{"items":[
          {"id":"5Yx","uri":"spotify:track:5Yx","name":"晴天","artists":[{"name":"周杰倫"}]},
          {"id":"abc","uri":"spotify:track:abc","name":"晴天 - Live","artists":[{"name":"周杰倫"},{"name":"某樂團"}]},
          {"id":"","uri":"spotify:track:bad","name":"壞資料","artists":[]}
        ]}}
    """.trimIndent()

    @Test fun parseTracks() {
        val l = SpotifyParse.tracks(searchJson)
        assertEquals(2, l.size)
        assertEquals(Track("5Yx", "spotify:track:5Yx", "晴天", "周杰倫"), l[0])
        assertEquals("周杰倫、某樂團", l[1].artists)
        assertEquals("5Yx", SpotifyParse.firstTrack(searchJson)!!.id)
        assertNull(SpotifyParse.firstTrack("""{"tracks":{"items":[]}}"""))
        assertTrue(SpotifyParse.tracks("{}").isEmpty())
    }

    @Test fun pickBestTrack() {
        val a = Track("1", "spotify:track:1", "雨天", "孫燕姿")
        val b = Track("2", "spotify:track:2", "晴天", "周杰倫")
        val b2 = Track("3", "spotify:track:3", "晴天", "別人")
        assertEquals(b, TrackPicker.best("周杰倫晴天", listOf(a, b2, b)))  // 歌手也對上的優先
        assertEquals(b2, TrackPicker.best("晴天", listOf(a, b2, b)))       // 同分取排名較前
        assertEquals(a, TrackPicker.best("隨便什麼", listOf(a, b)))          // 都沒對上就第一名
        assertNull(TrackPicker.best("x", emptyList()))
        val longer = Track("4", "spotify:track:4", "聽見下雨的聲音", "周杰倫")
        val short = Track("5", "spotify:track:5", "下雨", "某人")
        assertEquals(longer, TrackPicker.best("聽見下雨的聲音", listOf(short, longer)))
        assertTrue(TrackPicker.matches("播放周杰倫晴天", b))
        assertTrue(TrackPicker.matches("play shape of you", Track("6", "spotify:track:6", "Shape of You", "Ed Sheeran")))
    }

    @Test fun pickDevice() {
        val j = """{"devices":[
            {"id":"tv","type":"TV","is_active":false,"is_restricted":false},
            {"id":"ph","type":"Smartphone","is_active":false,"is_restricted":false},
            {"id":"r","type":"Speaker","is_active":true,"is_restricted":true}]}"""
        assertEquals("ph", SpotifyParse.pickDevice(j))
        assertEquals("pc", SpotifyParse.pickDevice("""{"devices":[{"id":"ph","type":"Smartphone"},{"id":"pc","type":"Computer","is_active":true}]}"""))
        assertEquals("tv", SpotifyParse.pickDevice("""{"devices":[{"id":"tv","type":"TV"}]}"""))
        assertNull(SpotifyParse.pickDevice("""{"devices":[]}"""))
    }

    // ---------- 權杖 ----------
    @Test fun tokenParseAndRefreshKeepsOldRefreshToken() {
        val t = SpotifyParse.token("""{"access_token":"A1","token_type":"Bearer","expires_in":3600,"refresh_token":"R1"}""", 1_000L)
        assertEquals(TokenSet("A1", "R1", 1_000L + 3_600_000L), t)
        val t2 = SpotifyParse.token("""{"access_token":"A2","expires_in":3600}""", 5_000L, oldRefresh = "R1")
        assertEquals("R1", t2.refresh); assertEquals("A2", t2.access)
    }

    @Test(expected = IllegalArgumentException::class)
    fun tokenErrorThrows() { SpotifyParse.token("""{"error":"invalid_grant","error_description":"Invalid refresh token"}""", 0) }

    @Test fun tokenExpiry() {
        val exp = 10_000_000L
        assertFalse(TokenRules.needsRefresh(exp, exp - 120_000))   // 還有 2 分鐘
        assertTrue(TokenRules.needsRefresh(exp, exp - 59_000))     // 剩不到 60 秒 → 先更新
        assertTrue(TokenRules.needsRefresh(exp, exp + 1))          // 已過期
        assertTrue(TokenRules.needsRefresh(0, 1))                  // 從沒取得過
    }

    @Test fun errorReason() {
        assertEquals("NO_ACTIVE_DEVICE", SpotifyParse.errorReason("""{"error":{"status":404,"message":"Player command failed: No active device found","reason":"NO_ACTIVE_DEVICE"}}"""))
        assertEquals("Invalid access token", SpotifyParse.errorReason("""{"error":{"status":401,"message":"Invalid access token"}}"""))
        assertEquals("", SpotifyParse.errorReason("not json"))
    }
}

class RecognizerSelectionTest {
    private fun e(p: String) = Engine(p, "$p.Svc")
    private val own = "com.hongpu.autosilent"

    @Test fun excludesOwnPackage() {
        val r = RecognizerRank.rank(listOf(e(own), e("com.google.android.tts")), own)
        assertEquals(listOf("com.google.android.tts"), r.map { it.pkg })
    }

    @Test fun prefersGoogleAppThenTtsOverSystemIntelligenceAndSamsung() {
        val r = RecognizerRank.rank(listOf(
            e("com.google.android.as"), e("com.samsung.android.bixby.service"), e("com.google.android.tts"),
            e(own), e("com.google.android.googlequicksearchbox")), own)
        assertEquals(listOf("com.google.android.googlequicksearchbox", "com.google.android.tts",
            "com.samsung.android.bixby.service", "com.google.android.as"), r.map { it.pkg })
    }

    @Test fun systemIntelligenceLastButStillUsedIfAlone() {
        assertEquals(listOf("com.google.android.as"), RecognizerRank.rank(listOf(e("com.google.android.as"), e(own)), own).map { it.pkg })
        assertEquals(listOf("x.other", "com.google.android.as.oss"), RecognizerRank.rank(listOf(e("com.google.android.as.oss"), e("x.other")), own).map { it.pkg })
        assertTrue(RecognizerRank.rank(listOf(e(own)), own).isEmpty())
    }

    @Test fun stableOrderForEqualScore() {
        val r = RecognizerRank.rank(listOf(e("b.vendor"), e("a.vendor")), own)
        assertEquals(listOf("b.vendor", "a.vendor"), r.map { it.pkg })
    }

    @Test fun retryableErrors() {
        listOf(3, 5, 11, 12, 13).forEach { assertTrue(RecognizerPlan.isRetryable(it)) }
        listOf(1, 2, 4, 6, 7, 8, 9).forEach { assertFalse(RecognizerPlan.isRetryable(it)) }  // 沒說話、網路等不換引擎
    }

    @Test fun planFallsBackAcrossEnginesAndLanguages() {
        val ranked = listOf(e("com.google.android.googlequicksearchbox"), e("com.google.android.tts"), e("com.google.android.as"))
        val p = RecognizerPlan.attempts(ranked, routedToBt = true)
        // 第一名：zh-TW → 不指定語言 → 手機麥克風；然後第二名 zh-TW → 不指定
        assertEquals(listOf(
            Attempt(ranked[0], "zh-TW"), Attempt(ranked[0], null), Attempt(ranked[0], "zh-TW", btOff = true),
            Attempt(ranked[1], "zh-TW"), Attempt(ranked[1], null),
            Attempt(ranked[2], "zh-TW"), Attempt(ranked[2], null)), p)
        // 沒用藍牙麥克風就不需要「改用手機麥克風」那一步
        assertTrue(RecognizerPlan.attempts(ranked, routedToBt = false).none { it.btOff })
        assertEquals(2, RecognizerPlan.attempts(ranked.take(1), routedToBt = false).size)
        assertTrue(RecognizerPlan.attempts(emptyList(), true).isEmpty())
        assertEquals(8, RecognizerPlan.attempts(List(6) { e("p$it") }, true).size)
    }

    @Test fun describeShowsEnginePackageAndCode() {
        assertEquals("Google 11", RecognizerPlan.describe(Attempt(e("com.google.android.googlequicksearchbox"), "zh-TW"), 11))
        assertEquals("Android 系統智慧 12", RecognizerPlan.describe(Attempt(e("com.google.android.as"), null), 12))
        assertEquals("Google(手機麥克風) 3", RecognizerPlan.describe(Attempt(e("com.google.android.googlequicksearchbox"), "zh-TW", true), 3))
    }
}
