package com.hongpu.autosilent.features.voicemsg

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import java.util.Locale

/**
 * 用耳機唸出文字：語系 zh-TW（沒有就用預設中文），USAGE_ASSISTANT／CONTENT_TYPE_SPEECH，
 * 唸之前先暫停音樂（AUDIOFOCUS_GAIN_TRANSIENT，必要時補送媒體暫停鍵），唸完才恢復，免得音樂蓋掉播報。
 */
class VoiceSpeaker(context: Context) : PauseHolder {
    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private val pending = ArrayList<Pair<String, (() -> Unit)?>>()
    private val callbacks = HashMap<String, () -> Unit>()
    private var seq = 0
    @Volatile private var closed = false

    init {
        tts = TextToSpeech(ctx) { st -> main.post { onInit(st) } }
    }

    private fun onInit(status: Int) {
        val t = tts
        if (status != TextToSpeech.SUCCESS || t == null) { failed = true; flushFailed(); return }
        val ok = listOf(Locale.TRADITIONAL_CHINESE, Locale("zh", "TW"), Locale.CHINESE, Locale.SIMPLIFIED_CHINESE)
            .firstOrNull { t.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
        if (ok != null) t.language = ok
        t.setAudioAttributes(attrs)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { main.post { finished(id) } }
            @Deprecated("Deprecated in Java") override fun onError(id: String?) { main.post { finished(id) } }
            override fun onError(id: String?, errorCode: Int) { main.post { finished(id) } }
        })
        ready = true
        val p = pending.toList(); pending.clear()
        p.forEach { speak(it.first, it.second) }
    }

    private fun flushFailed() { val p = pending.toList(); pending.clear(); p.forEach { it.second?.invoke() }; releasePause() }

    /** 唸 [text]；唸完（或失敗）呼叫 [onDone]。 */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        main.post {
            if (failed) { onDone?.invoke(); return@post }
            if (!ready) { pending += text to onDone; return@post }
            val id = "u" + (++seq)
            onDone?.let { callbacks[id] = it }
            pause()
            val r = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, android.os.Bundle().apply { putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC) }, id)
            if (r != TextToSpeech.SUCCESS) finished(id)
            // 保險：TTS 引擎沒回報完成時，依字數估時後強制結束
            main.postDelayed({ if (callbacks.containsKey(id)) finished(id) }, 4000L + text.length * 260L)
        }
    }

    private fun finished(id: String?) {
        val cb = id?.let { callbacks.remove(it) }
        if (callbacks.isEmpty() && pending.isEmpty() && tts?.isSpeaking != true) releasePause()
        cb?.invoke()
    }

    override fun pause() { if (!closed) MusicPause.coordinator(ctx).pause(this) }

    /** 歸還暫停：所有持有者都釋放後才恢復音樂。 */
    fun releasePause() = MusicPause.coordinator(ctx).release(this)
    override fun release() = releasePause()

    fun stop() { main.post { try { tts?.stop() } catch (_: Exception) {}; callbacks.clear(); releasePause() } }

    fun shutdown() {
        main.removeCallbacksAndMessages(null)
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null; callbacks.clear(); pending.clear(); closed = true; releasePause()
    }
}

/** 全 App 共用的「暫停音樂」控制器。 */
object MusicPause {
    @Volatile private var shared: MusicPauseCoordinator? = null

    fun coordinator(c: Context): MusicPauseCoordinator = shared ?: synchronized(this) {
        shared ?: MusicPauseCoordinator(AndroidBackend(c.applicationContext)) { delay, f -> Handler(Looper.getMainLooper()).postDelayed(f, delay) }.also { shared = it }
    }

    private class AndroidBackend(private val c: Context) : MusicPauseCoordinator.Backend {
        private val am = c.getSystemService(AudioManager::class.java)
        private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        private var focus: AudioFocusRequest? = null

        override fun isMusicActive(): Boolean = am?.isMusicActive == true

        override fun requestTransientFocus() {
            focus?.let { try { am?.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
            // 不含 MAY_DUCK：播放器會收到 AUDIOFOCUS_LOSS_TRANSIENT 而暫停，歸還後自動恢復
            val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { }.build()
            focus = f
            am?.requestAudioFocus(f)
        }

        override fun abandonFocus() {
            focus?.let { try { am?.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
            focus = null
        }

        private fun key(code: Int) {
            am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }

        override fun sendMediaPause() = key(KeyEvent.KEYCODE_MEDIA_PAUSE)
        override fun sendMediaPlay() = key(KeyEvent.KEYCODE_MEDIA_PLAY)
    }
}
