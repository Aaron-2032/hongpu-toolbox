package com.hongpu.autosilent.features.spotify

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/**
 * 讓「小工具箱」可以被設為手機的「預設數位助理」。
 * 耳機長按（語音助理）／系統助理手勢 → 系統呼叫這裡 → 直接打開語音點歌畫面。
 */
class AssistService : VoiceInteractionService() {
    /** 鎖定畫面時按下助理（例如耳機長按）：直接在鎖定畫面上開語音點歌（不需先解鎖）。 */
    override fun onLaunchVoiceAssistFromKeyguard() {
        try {
            startActivity(Intent(this, SpotifyVoiceActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(SpotifyVoiceActivity.EXTRA_FROM_ASSIST, true))
        } catch (_: Exception) {}
    }
}

class AssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistSession(this)
}

class AssistSession(service: VoiceInteractionSessionService) : VoiceInteractionSession(service) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        try {
            startAssistantActivity(Intent(context, SpotifyVoiceActivity::class.java)
                .putExtra(SpotifyVoiceActivity.EXTRA_FROM_ASSIST, true))
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(context, SpotifyVoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        }
        finish() // 不顯示任何覆蓋畫面，交給語音點歌畫面
    }
}

/**
 * 系統規定數位助理必須附一個語音辨識服務。
 * 這裡不自己辨識，而是把請求原封不動轉給手機上的 Google 語音辨識，
 * 所以就算系統改用它，其他 App 的語音輸入也照常運作。
 */
class ProxyRecognitionService : RecognitionService() {
    private var inner: SpeechRecognizer? = null

    override fun onStartListening(intent: Intent, cb: Callback) {
        inner?.destroy(); inner = null
        // 只轉給「別人的」引擎（Recognizers 已排除本 App），絕不繞回自己
        val target: ComponentName? = Recognizers.pick(this)
        if (target == null) { safe { cb.error(SpeechRecognizer.ERROR_CLIENT) }; return }
        val r = SpeechRecognizer.createSpeechRecognizer(this, target)
        inner = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = safe { cb.readyForSpeech(params ?: Bundle()) }
            override fun onBeginningOfSpeech() = safe { cb.beginningOfSpeech() }
            override fun onRmsChanged(rmsdB: Float) = safe { cb.rmsChanged(rmsdB) }
            override fun onBufferReceived(buffer: ByteArray?) = safe { if (buffer != null) cb.bufferReceived(buffer) }
            override fun onEndOfSpeech() = safe { cb.endOfSpeech() }
            override fun onError(error: Int) = safe { cb.error(error) }
            override fun onResults(results: Bundle?) = safe { cb.results(results ?: Bundle()) }
            override fun onPartialResults(partialResults: Bundle?) = safe { cb.partialResults(partialResults ?: Bundle()) }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(intent)
    }

    override fun onStopListening(cb: Callback) { inner?.stopListening() }
    override fun onCancel(cb: Callback) { inner?.cancel() }
    override fun onDestroy() { inner?.destroy(); inner = null; super.onDestroy() }

    private inline fun safe(f: () -> Unit) { try { f() } catch (_: Exception) {} }
}
