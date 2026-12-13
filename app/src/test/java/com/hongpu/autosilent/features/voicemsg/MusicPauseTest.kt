package com.hongpu.autosilent.features.voicemsg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPauseTest {
    /** 模擬播放器：[obeysFocus]＝收到 TRANSIENT 焦點會自己暫停。 */
    private class Fake(var playing: Boolean, val obeysFocus: Boolean) : MusicPauseCoordinator.Backend {
        var focusHeld = false
        var pausedByFocus = false
        val log = ArrayList<String>()
        override fun isMusicActive() = playing
        override fun requestTransientFocus() { focusHeld = true; log += "focus"; if (obeysFocus && playing) { playing = false; pausedByFocus = true } }
        override fun abandonFocus() { focusHeld = false; log += "abandon"; if (pausedByFocus) { playing = true; pausedByFocus = false } }
        override fun sendMediaPause() { log += "PAUSE"; playing = false }
        override fun sendMediaPlay() { log += "PLAY"; playing = true }
    }

    private class Scheduler {
        val tasks = ArrayList<Pair<Long, () -> Unit>>()
        fun schedule(d: Long, f: () -> Unit) { tasks += d to f }
        fun runAll() { val t = tasks.toList(); tasks.clear(); t.forEach { it.second() } }
    }

    private class Holder : PauseHolder { override fun pause() {}; override fun release() {} }

    @Test fun policy() {
        assertTrue(MusicPausePolicy.needsExplicitPause(wasPlaying = true, stillPlaying = true))
        assertFalse(MusicPausePolicy.needsExplicitPause(true, false))
        assertFalse(MusicPausePolicy.needsExplicitPause(false, true))
        assertTrue(MusicPausePolicy.shouldResume(sentExplicitPause = true, playingNow = false))
        assertFalse(MusicPausePolicy.shouldResume(false, false)) // 原本沒播：絕不亂播
        assertFalse(MusicPausePolicy.shouldResume(true, true))
        assertEquals(150L, MusicPausePolicy.CHECK_DELAY_MS)
    }

    @Test fun playerObeysFocusNoMediaKeys() {
        val b = Fake(playing = true, obeysFocus = true); val s = Scheduler()
        val c = MusicPauseCoordinator(b, s::schedule); val h = Holder()
        c.pause(h); s.runAll()
        assertFalse(b.playing); assertFalse(c.explicitPauseSent)
        c.release(h); s.runAll()
        assertTrue(b.playing)
        assertEquals(listOf("focus", "abandon"), b.log)
    }

    @Test fun playerIgnoresFocusGetsPauseAndPlay() {
        val b = Fake(playing = true, obeysFocus = false); val s = Scheduler()
        val c = MusicPauseCoordinator(b, s::schedule); val h = Holder()
        c.pause(h)
        assertTrue(b.playing) // 150ms 後才檢查
        s.runAll()
        assertFalse(b.playing); assertTrue(c.explicitPauseSent)
        c.release(h)
        assertFalse(b.playing)
        s.runAll()
        assertTrue(b.playing)
        assertEquals(listOf("focus", "PAUSE", "abandon", "PLAY"), b.log)
    }

    @Test fun nothingPlayingNeverStartsMusic() {
        for (obeys in listOf(true, false)) {
            val b = Fake(playing = false, obeysFocus = obeys); val s = Scheduler()
            val c = MusicPauseCoordinator(b, s::schedule); val h = Holder()
            c.pause(h); s.runAll(); c.release(h); s.runAll()
            assertFalse(b.playing)
            assertFalse(b.log.contains("PAUSE")); assertFalse(b.log.contains("PLAY"))
        }
    }

    @Test fun staysPausedAcrossWholeReplyFlow() {
        // 畫面持有整個流程；TTS 每唸一段也各自持有、唸完釋放，音樂都不能恢復
        val b = Fake(playing = true, obeysFocus = false); val s = Scheduler()
        val c = MusicPauseCoordinator(b, s::schedule)
        val activity = Holder(); val tts = Holder()
        c.pause(activity)                       // 聽到「回他 …」
        c.pause(tts); s.runAll()                // 唸草稿
        assertFalse(b.playing)
        c.release(tts); s.runAll()              // 草稿唸完 → 開始聽確認
        assertFalse(b.playing); assertTrue(c.isPaused); assertFalse(b.log.contains("PLAY")); assertFalse(b.log.contains("abandon"))
        c.pause(tts); c.release(tts); s.runAll() // 唸「已送出」
        assertFalse(b.playing)
        c.release(activity); s.runAll()          // 整個流程結束
        assertTrue(b.playing)
        assertEquals(1, b.log.count { it == "PAUSE" }); assertEquals(1, b.log.count { it == "PLAY" })
    }

    @Test fun releaseBeforeCheckCancelsFallback() {
        val b = Fake(playing = true, obeysFocus = false); val s = Scheduler()
        val c = MusicPauseCoordinator(b, s::schedule); val h = Holder()
        c.pause(h); c.release(h); s.runAll()
        assertFalse(b.log.contains("PAUSE"))
    }

    @Test fun doubleReleaseIsHarmless() {
        val b = Fake(playing = true, obeysFocus = true); val s = Scheduler()
        val c = MusicPauseCoordinator(b, s::schedule); val h = Holder()
        c.release(h)
        c.pause(h); s.runAll(); c.release(h); c.release(h); s.runAll()
        assertEquals(1, b.log.count { it == "abandon" })
    }
}
