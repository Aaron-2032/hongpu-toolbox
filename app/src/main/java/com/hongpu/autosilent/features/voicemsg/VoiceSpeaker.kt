package com.hongpu.autosilent.features.voicemsg

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * 用耳機唸出文字：語系 zh-TW（沒有就用預設中文），USAGE_ASSISTANT／CONTENT_TYPE_SPEECH，
 * 以 AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK 讓音樂暫時降低音量，唸完歸還焦點。
 */
class VoiceSpeaker(context: Context) {
    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var focus: AudioFocusRequest? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private val pending = ArrayList<Pair<String, (() -> Unit)?>>()
    private val callbacks = HashMap<String, () -> Unit>()
    private var seq = 0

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

    private fun flushFailed() { val p = pending.toList(); pending.clear(); p.forEach { it.second?.invoke() } }

    /** 唸 [text]；唸完（或失敗）呼叫 [onDone]。 */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        main.post {
            if (failed) { onDone?.invoke(); return@post }
            if (!ready) { pending += text to onDone; return@post }
            val id = "u" + (++seq)
            onDone?.let { callbacks[id] = it }
            requestFocus()
            val r = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, android.os.Bundle().apply { putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC) }, id)
            if (r != TextToSpeech.SUCCESS) finished(id)
            // 保險：TTS 引擎沒回報完成時，依字數估時後強制結束
            main.postDelayed({ if (callbacks.containsKey(id)) finished(id) }, 4000L + text.length * 260L)
        }
    }

    private fun finished(id: String?) {
        val cb = id?.let { callbacks.remove(it) }
        if (callbacks.isEmpty() && tts?.isSpeaking != true) abandonFocus()
        cb?.invoke()
    }

    private fun requestFocus() {
        if (focus != null) return
        val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
        try { am?.requestAudioFocus(f); focus = f } catch (_: Exception) {}
    }

    private fun abandonFocus() {
        focus?.let { try { am?.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
        focus = null
    }

    fun stop() { main.post { try { tts?.stop() } catch (_: Exception) {}; callbacks.clear(); abandonFocus() } }

    fun shutdown() {
        main.removeCallbacksAndMessages(null)
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null; callbacks.clear(); pending.clear(); abandonFocus()
    }
}
