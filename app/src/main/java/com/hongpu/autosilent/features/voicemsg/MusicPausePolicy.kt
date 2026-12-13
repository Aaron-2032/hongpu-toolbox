package com.hongpu.autosilent.features.voicemsg

/**
 * 唸訊息時「暫停音樂」的判斷（純邏輯）：
 * 先用 AUDIOFOCUS_GAIN_TRANSIENT 讓播放器自己暫停；[CHECK_DELAY_MS] 後若音樂原本在播、現在還在播，
 * 才補送 KEYCODE_MEDIA_PAUSE；只有我們補送過暫停，結束時才補送 KEYCODE_MEDIA_PLAY。
 * 原本就沒在播音樂時，結束時絕不送 PLAY（不會亂播）。
 */
object MusicPausePolicy {
    const val CHECK_DELAY_MS = 150L

    fun needsExplicitPause(wasPlaying: Boolean, stillPlaying: Boolean) = wasPlaying && stillPlaying

    fun shouldResume(sentExplicitPause: Boolean, playingNow: Boolean) = sentExplicitPause && !playingNow
}

/** 可以持有「暫停音樂」的元件（VoiceSpeaker、語音畫面）。 */
interface PauseHolder {
    fun pause()
    fun release()
}

/**
 * 共用的暫停音樂控制：同一個 App 內多個持有者（例如語音畫面＋TTS）只要還有一個持有，就維持暫停；
 * 全部釋放後才歸還 AudioFocus，必要時補送 PLAY。純邏輯，實際動作由 [Backend] 執行。
 */
class MusicPauseCoordinator(private val backend: Backend, private val schedule: (Long, () -> Unit) -> Unit) {
    interface Backend {
        fun isMusicActive(): Boolean
        fun requestTransientFocus()
        fun abandonFocus()
        fun sendMediaPause()
        fun sendMediaPlay()
    }

    private val holders = LinkedHashSet<PauseHolder>()
    private var wasPlaying = false
    private var sentExplicitPause = false
    private var checked = false
    private var generation = 0

    val isPaused get() = holders.isNotEmpty()
    val explicitPauseSent get() = sentExplicitPause

    @Synchronized fun pause(h: PauseHolder) {
        if (!holders.add(h)) return
        if (holders.size > 1) return
        wasPlaying = try { backend.isMusicActive() } catch (_: Exception) { false }
        sentExplicitPause = false
        checked = false
        try { backend.requestTransientFocus() } catch (_: Exception) {}
        val g = ++generation
        schedule(MusicPausePolicy.CHECK_DELAY_MS) { checkFallback(g) }
    }

    @Synchronized private fun checkFallback(g: Int) {
        if (g != generation || holders.isEmpty() || checked) return
        checked = true
        val still = try { backend.isMusicActive() } catch (_: Exception) { false }
        if (MusicPausePolicy.needsExplicitPause(wasPlaying, still)) {
            try { backend.sendMediaPause(); sentExplicitPause = true } catch (_: Exception) {}
        }
    }

    @Synchronized fun release(h: PauseHolder) {
        if (!holders.remove(h)) return
        if (holders.isNotEmpty()) return
        generation++
        try { backend.abandonFocus() } catch (_: Exception) {}
        val playingNow = try { backend.isMusicActive() } catch (_: Exception) { false }
        if (MusicPausePolicy.shouldResume(sentExplicitPause, playingNow)) {
            // 歸還焦點後稍等一下，讓播放器先處理焦點變化，再補送播放
            val resume = sentExplicitPause
            sentExplicitPause = false
            if (resume) schedule(250L) { resumeIfStillPaused() }
        } else sentExplicitPause = false
    }

    @Synchronized private fun resumeIfStillPaused() {
        if (holders.isNotEmpty()) return // 又開始新的播報：維持暫停
        val playing = try { backend.isMusicActive() } catch (_: Exception) { false }
        if (!playing) try { backend.sendMediaPlay() } catch (_: Exception) {}
    }
}
