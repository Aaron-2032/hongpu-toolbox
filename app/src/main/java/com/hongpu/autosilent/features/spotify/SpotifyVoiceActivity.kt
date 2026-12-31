package com.hongpu.autosilent.features.spotify

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.AppTheme
import com.hongpu.autosilent.core.AppThemeLogic
import com.hongpu.autosilent.core.ThemePrefs
import com.hongpu.autosilent.core.Ui
import com.hongpu.autosilent.features.voicemsg.ConfirmReply
import com.hongpu.autosilent.features.voicemsg.NotifApp
import com.hongpu.autosilent.features.voicemsg.NotifCommand
import com.hongpu.autosilent.features.voicemsg.NotifSpeech
import com.hongpu.autosilent.features.voicemsg.NotificationReplyRegistry
import com.hongpu.autosilent.features.voicemsg.NotificationVoiceCommands
import com.hongpu.autosilent.features.voicemsg.RecentNotif
import com.hongpu.autosilent.features.voicemsg.RecentNotifications
import com.hongpu.autosilent.features.voicemsg.RecentQuery
import com.hongpu.autosilent.features.voicemsg.VoiceSpeaker
import kotlin.concurrent.thread

/**
 * 語音點歌畫面（耳機長按左耳 → 這裡）。
 * 深色高對比、字大，騎車時一眼看得懂：請說出歌名… → 你說的話 → 正在播放：歌名 - 歌手。
 *
 * 音訊流程：取得短暫音訊焦點（Spotify 暫停）→ 麥克風改用藍牙耳機 → 提示音 → 語音辨識
 *          → 一辨識完就「先」還原音訊路由、放開焦點（Spotify 才會用高音質 A2DP 播放）→ 搜尋並播放。
 */
class SpotifyVoiceActivity : Activity(), com.hongpu.autosilent.features.voicemsg.PauseHolder {
    companion object {
        const val EXTRA_FROM_ASSIST = "from_assist"
        private const val KEY_MUTED = "voice_muted_music"

        /** 上次收音中途被系統收掉、媒體音量還是靜音：還原。 */
        fun restoreMusicIfLeftMuted(c: android.content.Context) {
            try {
                val p = VoicePrefs.p(c)
                if (!p.getBoolean(KEY_MUTED, false)) return
                c.getSystemService(AudioManager::class.java)?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                p.edit().putBoolean(KEY_MUTED, false).apply()
            } catch (_: Exception) {}
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var am: AudioManager
    private var focus: AudioFocusRequest? = null
    private var recognizer: SpeechRecognizer? = null
    private var routed = false
    private var scoLegacy = false
    private var done = false

    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var detail: TextView
    private lateinit var micRing: FrameLayout
    private lateinit var retryBtn: TextView
    private lateinit var goBtn: TextView

    // 「說完 OK 才結束」：跨多次辨識累積文字
    private var stopMode = true
    private val buffer = VoiceBuffer()
    private var lastPartial = ""
    private var engineWorks = false
    private val policy = ContinuationPolicy()
    /** 已經響過「開始」提示音（之後的接續重聽都不再響）。 */
    private var startCuePlayed = false
    /** 收音期間由我們暫時靜音的媒體音量（壓掉辨識引擎每次重開的系統提示音）。 */
    private var mutedMusic = false
    private var pulse: ObjectAnimator? = null

    // 騎車語音讀訊與回覆
    private var speaker: VoiceSpeaker? = null
    private lateinit var sendBtn: TextView
    /** 等待確認的回覆草稿（只有使用者明確說「送出」或按「送出」才會發送）。 */
    private var pendingReply: Pair<RecentNotif, String>? = null
    private var confirmRec: SpeechRecognizer? = null
    private val confirmTimeout = Runnable { decideReply(ConfirmReply.Decision.CANCEL) }
    /**
     * 唸訊息／回覆期間由這個畫面持有「暫停音樂」：音樂在唸完、聽完確認、唸完結果之前都不會恢復，
     * 中途不會因為 TTS 唸完一段就提早歸還而讓 Spotify 插播。
     */
    private var musicHeld = false

    override fun pause() {
        musicHeld = true
        com.hongpu.autosilent.features.voicemsg.MusicPause.coordinator(this).pause(this)
    }

    override fun release() {
        if (!musicHeld) return
        musicHeld = false
        com.hongpu.autosilent.features.voicemsg.MusicPause.coordinator(this).release(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        am = getSystemService(AudioManager::class.java)
        restoreMusicIfLeftMuted(this)
        // 鎖定畫面上也能用（只會搜尋並播放歌曲，不會打開其他東西）
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        start()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun tv(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color); gravity = Gravity.CENTER
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private var uiTheme: AppTheme = AppTheme.APPLE

    private fun buildUi() {
        uiTheme = ThemePrefs.get(this)
        if (uiTheme != AppTheme.APPLE) Ui.applyWindowStyle(this)
        val fg = when (uiTheme) {
            AppTheme.APPLE -> Color.WHITE
            AppTheme.SWISS -> AppThemeLogic.SWISS_INK
            AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK
            AppTheme.LULL -> AppThemeLogic.LULL_INK
        }
        val fg2 = when (uiTheme) {
            AppTheme.APPLE -> Color.argb(153, 235, 235, 245)
            AppTheme.SWISS -> AppThemeLogic.SWISS_INK_2
            AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK_2
            AppTheme.LULL -> AppThemeLogic.LULL_INK_2
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(56), dp(24), dp(32))
            when (uiTheme) {
                AppTheme.APPLE -> setBackgroundColor(Color.BLACK)
                AppTheme.SWISS -> setBackgroundColor(AppThemeLogic.SWISS_BG)
                AppTheme.BRUTAL -> background = Ui.brutalDotBg(context)
                AppTheme.LULL -> setBackgroundColor(AppThemeLogic.LULL_BG)
            }
        }
        micRing = FrameLayout(this).apply {
            background = when (uiTheme) {
                AppTheme.APPLE -> GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(10, 132, 255)) }
                AppTheme.SWISS -> Ui.swissBox(context, AppThemeLogic.SWISS_RED, borderDp = 2f)
                AppTheme.BRUTAL -> Ui.brutalBox(context, AppThemeLogic.BRUTAL_LIME, borderDp = 2.5f, shadowDp = 5f)
                AppTheme.LULL -> Ui.lullBlob(context, 5, AppThemeLogic.LULL_INK)
            }
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_mic)
                setColorFilter(if (uiTheme == AppTheme.BRUTAL) AppThemeLogic.BRUTAL_INK else Color.WHITE)
            }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
        }
        root.addView(micRing, LinearLayout.LayoutParams(dp(120), dp(120)).apply { topMargin = dp(24) })
        status = tv("準備中…", 30f, fg, true).apply { setPadding(0, dp(36), 0, dp(10)) }
        root.addView(status)
        heard = tv("", 24f, if (uiTheme == AppTheme.APPLE) Color.rgb(235, 235, 245) else fg).apply { setPadding(0, dp(6), 0, dp(6)) }
        root.addView(heard)
        detail = tv("", 17f, fg2)
        root.addView(detail)
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        goBtn = bigButton("說完了，立即執行", Color.rgb(48, 209, 88), Color.BLACK, primary = true) { executeNow() }.apply { visibility = View.GONE }
        root.addView(goBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)).apply { bottomMargin = dp(12) })
        sendBtn = bigButton("送出", Color.rgb(48, 209, 88), Color.BLACK, primary = true) { decideReply(ConfirmReply.Decision.SEND) }.apply { visibility = View.GONE }
        root.addView(sendBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)).apply { bottomMargin = dp(12) })
        retryBtn = bigButton("重說一次", Color.rgb(10, 132, 255), Color.WHITE, primary = true) { restart() }
        root.addView(retryBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)))
        root.addView(bigButton("取消", Color.rgb(44, 44, 46), Color.WHITE, primary = false) { cancelAll() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(12) })
        setContentView(root)
    }

    private fun bigButton(s: String, bg: Int, fg: Int, primary: Boolean, onClick: () -> Unit) = tv(s, 20f, when (uiTheme) {
        AppTheme.APPLE -> fg
        AppTheme.SWISS -> if (primary) AppThemeLogic.SWISS_BG else AppThemeLogic.SWISS_INK
        AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK
        AppTheme.LULL -> if (primary) Color.WHITE else AppThemeLogic.LULL_INK
    }, true).apply {
        background = when (uiTheme) {
            AppTheme.APPLE -> GradientDrawable().apply { setColor(bg); cornerRadius = dp(16).toFloat() }
            AppTheme.SWISS -> Ui.swissBox(context, if (primary) AppThemeLogic.SWISS_INK else AppThemeLogic.SWISS_BG, borderDp = 2f)
            AppTheme.BRUTAL -> Ui.brutalBox(context, if (primary) AppThemeLogic.BRUTAL_LIME else AppThemeLogic.BRUTAL_BG, borderDp = 2.5f, shadowDp = 4f)
            AppTheme.LULL -> Ui.rounded(if (primary) AppThemeLogic.LULL_INK else AppThemeLogic.LULL_SOFT, dp(28).toFloat())
        }
        setOnClickListener { onClick() }
    }

    private fun setState(s: String, color: Int = Color.WHITE, heardText: String? = null, det: String = "") {
        val resolved = when {
            uiTheme == AppTheme.APPLE -> color
            color == Color.WHITE -> if (uiTheme == AppTheme.SWISS) AppThemeLogic.SWISS_INK else AppThemeLogic.BRUTAL_INK
            color == Color.rgb(48, 209, 88) -> if (uiTheme == AppTheme.SWISS) AppThemeLogic.SWISS_INK else AppThemeLogic.BRUTAL_INK
            color == Color.rgb(255, 69, 58) || color == Color.rgb(255, 159, 10) -> if (uiTheme == AppTheme.LULL) AppThemeLogic.LULL_ORANGE else AppThemeLogic.SWISS_RED
            else -> if (uiTheme == AppTheme.SWISS) AppThemeLogic.SWISS_INK else AppThemeLogic.BRUTAL_INK
        }
        status.text = s; status.setTextColor(resolved)
        if (heardText != null) heard.text = heardText
        detail.text = det
    }

    private fun startPulse(on: Boolean) {
        pulse?.cancel()
        if (!on) { micRing.scaleX = 1f; micRing.scaleY = 1f; micRing.alpha = 0.45f; return }
        micRing.alpha = 1f
        pulse = ObjectAnimator.ofPropertyValuesHolder(micRing,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.12f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.12f)).apply {
            duration = 650; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
        }
    }

    // ---------- 流程 ----------

    private fun start() {
        done = false
        retryBtn.visibility = View.GONE
        goBtn.visibility = View.GONE
        heard.text = ""
        stopMode = VoicePrefs.stopWord(this)
        buffer.clear(); lastPartial = ""; engineWorks = false; startCuePlayed = false
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (isLocked()) { fail("尚未允許麥克風", "請解鎖後打開小工具箱 →「耳機語音切歌」允許麥克風"); return }
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7); return
        }
        // 未連結 Spotify 也能用語音讀訊息／回覆；真的要播歌時才提醒連結
        if (Recognizers.ranked(this).isEmpty() && !canUseSystemDialog()) {
            fail("這支手機沒有語音辨識服務", "請安裝或啟用 Google App"); return
        }
        requestFocus()
        routeMicToBluetooth()
        setState("請說出歌名…", det = if (stopMode) "說完請講「OK」結束\n例如：晴天 OK（加入待播）\n馬上播 晴天 OK（立即播放）\n剛才的訊息是什麼 OK（唸訊息）" else "例如：晴天（加入待播）／馬上播 晴天\n剛才的訊息是什麼（唸訊息）")
        // 藍牙耳機：提示音改在「引擎真的開始收音」（onReadyForSpeech）時才響，響了就能說，不會吃字。
        // 手機麥克風：先響提示音再開始（媒體音量之後會暫時靜音）。
        h.postDelayed({
            if (done) return@postDelayed
            if (routed) beginListening()
            else { playStartCue(); h.postDelayed({ if (!done) beginListening() }, 300) }
        }, if (routed) 650 else 150)
    }

    /** 畫面已開著又長按一次耳機：重新聽。 */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        h.removeCallbacksAndMessages(null)
        restart()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == 7 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) start()
        else fail("需要麥克風權限才能聽你說話")
    }

    private fun isLocked() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun requestFocus() {
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { }.build()
        try { am.requestAudioFocus(focus!!) } catch (_: Exception) {}
    }

    private fun routeMicToBluetooth() {
        routed = false
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val dev = am.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                if (dev != null) routed = am.setCommunicationDevice(dev)
            } else {
                @Suppress("DEPRECATION")
                if (am.isBluetoothScoAvailableOffCall && am.getDevices(AudioManager.GET_DEVICES_INPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }) {
                    am.startBluetoothSco(); am.isBluetoothScoOn = true; scoLegacy = true; routed = true
                }
            }
        } catch (_: Exception) { routed = false }
    }

    /** 一定要在 Spotify 開始播放「之前」呼叫：還原成一般音訊路由（A2DP 立體聲）並放開焦點。 */
    private fun releaseAudio() {
        unmuteMusic()
        try {
            if (Build.VERSION.SDK_INT >= 31) { if (routed) am.clearCommunicationDevice() }
            else if (scoLegacy) { @Suppress("DEPRECATION") run { am.isBluetoothScoOn = false; am.stopBluetoothSco() }; scoLegacy = false }
        } catch (_: Exception) {}
        routed = false
        focus?.let { try { am.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
        focus = null
    }

    private enum class Cue { START, DONE, FAIL }

    /** 我們自己的提示音只有三種：開始（一次）、收到、失敗。接續重聽完全不響。 */
    private fun chime(cue: Cue) {
        try {
            val stream = if (routed) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
            val tg = ToneGenerator(stream, 55)
            tg.startTone(when (cue) {
                Cue.START -> ToneGenerator.TONE_PROP_ACK
                Cue.DONE -> ToneGenerator.TONE_PROP_BEEP2
                Cue.FAIL -> ToneGenerator.TONE_PROP_NACK
            }, 160)
            h.postDelayed({ tg.release() }, 400)
        } catch (_: Exception) {}
    }

    private fun playStartCue() {
        if (startCuePlayed) return
        startCuePlayed = true
        chime(Cue.START)
    }

    /**
     * Google 語音辨識每次 startListening／結束都會自己響一聲（走媒體音量）。收音期間 Spotify 本來就暫停，
     * 所以暫時把媒體音量靜音，只留我們自己的一聲開始＋一聲收到。只動「輸出音量」，不碰麥克風。
     * 任何結束路徑（收到、失敗、取消、畫面關閉）都會還原；萬一程式被殺，下次開啟時也會還原。
     */
    private fun muteMusic() {
        if (mutedMusic) return
        try {
            if (am.isStreamMute(AudioManager.STREAM_MUSIC)) return // 本來就靜音：不碰，也不負責還原
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
            mutedMusic = true
            VoicePrefs.p(this).edit().putBoolean(KEY_MUTED, true).apply()
        } catch (_: Exception) { mutedMusic = false }
    }

    private fun unmuteMusic() {
        if (!mutedMusic) return
        mutedMusic = false
        try { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
        try { VoicePrefs.p(this).edit().putBoolean(KEY_MUTED, false).apply() } catch (_: Exception) {}
    }

    // ---------- 語音辨識：多引擎、多語言依序嘗試 ----------

    private var attempts: List<Attempt> = emptyList()
    private var attemptIdx = 0
    private val failLog = ArrayList<String>()
    private var attemptStart = 0L
    private var gotReady = false

    private fun beginListening() {
        failLog.clear()
        policy.start(System.currentTimeMillis())
        attempts = RecognizerPlan.attempts(Recognizers.ranked(this), routed)
        attemptIdx = 0
        runAttempt()
    }

    private fun runAttempt() {
        if (done) return
        val a = attempts.getOrNull(attemptIdx)
        if (a == null) { useSystemDialog(); return }
        if (a.btOff) { // 懷疑是藍牙麥克風造成：改用手機麥克風
            try { if (Build.VERSION.SDK_INT >= 31 && routed) am.clearCommunicationDevice() } catch (_: Exception) {}
            routed = false
        }
        recognizer?.destroy(); recognizer = null
        gotReady = false; attemptStart = System.currentTimeMillis()
        muteMusic()
        val r = try { SpeechRecognizer.createSpeechRecognizer(this, ComponentName(a.engine.pkg, a.engine.cls)) }
        catch (e: Exception) { onAttemptFailed(a, SpeechRecognizer.ERROR_CLIENT); return }
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                gotReady = true; engineWorks = true; startPulse(true)
                playStartCue() // 只有第一次會響
            }
            // 注意：不拿 onBeginningOfSpeech 當「有在說話」— 風聲、引擎聲也會觸發
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { if (!stopMode) { startPulse(false); setState("辨識中…") } }
            override fun onError(error: Int) {
                if (done || recognizer !== r) return
                // 「說完 OK」模式：這一段沒聽到／停頓 → 依規則決定安靜接續、直接執行、或結束（不會無限重聽）
                if (stopMode && engineWorks && error in setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT)) {
                    val got = lastPartial.isNotBlank()
                    buffer.commit(lastPartial)
                    lastPartial = ""
                    // BUSY／CLIENT 代表這個辨識器卡住了 → 重建；其餘沿用同一個（藍牙路由保持不動）
                    val broken = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT
                    segmentEnded(got, recreate = broken)
                    return
                }
                startPulse(false)
                // 還沒開始聽就出錯，或明確的引擎錯誤 → 換下一種試；使用者沒說話等 → 直接回報
                if (RecognizerPlan.isRetryable(error) || (!gotReady && error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
                    onAttemptFailed(a, error)
                else onListenError(error)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                if (done || recognizer !== r) return
                val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (!stopMode) { if (p.isNotEmpty()) heard.text = "「$p」"; return }
                if (p.isNotEmpty() && p != lastPartial) policy.onText(System.currentTimeMillis())
                lastPartial = p
                val all = buffer.preview(p)
                when (val sw = StopWord.check(all)) {
                    is StopWord.Result.Detected -> { finishWith(sw.text); return }
                    else -> showAccumulated(StopWord.strip(all))
                }
            }
            override fun onResults(results: Bundle?) {
                if (done || recognizer !== r) return
                // N-best：保留全部候選（最多 5 個），不只第一個
                val all = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    .map { it.trim() }.filter { it.isNotEmpty() }.take(5)
                val text = all.firstOrNull().orEmpty()
                if (!stopMode) {
                    startPulse(false)
                    if (text.isEmpty()) onListenError(SpeechRecognizer.ERROR_NO_MATCH)
                    else onHeard(text, all.map { StopWord.strip(it) }.filter { it.isNotBlank() }.distinct())
                    return
                }
                val got = text.isNotEmpty() || lastPartial.isNotBlank()
                lastPartial = ""
                buffer.commit(text, all.drop(1))
                when (val sw = StopWord.check(buffer.text)) {
                    is StopWord.Result.Detected -> { finishWith(sw.text); return }
                    StopWord.Result.OnlyStop -> { buffer.clear(); showAccumulated("") }
                    StopWord.Result.None -> showAccumulated(buffer.text)
                }
                segmentEnded(got, recreate = false)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try { r.startListening(listenIntent(a)) } catch (e: Exception) { onAttemptFailed(a, SpeechRecognizer.ERROR_CLIENT) }
    }

    private fun listenIntent(a: Attempt): Intent {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        if (stopMode) {
            // 讓「一段」盡量撐久：想歌名、停頓都不要馬上結束（引擎有支援就會照做；說 OK 時我們會自己結束）
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 8000L)
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 6000L)
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 12000L)
        } else {
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
        }
        if (a.lang != null) {
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, a.lang).putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, a.lang)
            // 主要中文，另外提示英文（英文歌名辨識更準；引擎不支援會忽略）
            if (a.lang.startsWith("zh")) i.putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf("en-US"))
        }
        return i
    }

    /** 顯示目前累積的話與提示；有內容就顯示「說完了，立即執行」。 */
    private fun showAccumulated(text: String) {
        if (done) return
        if (text.isBlank()) {
            setState("請說出歌名…", det = "說完請講「OK」結束")
            heard.text = ""; goBtn.visibility = View.GONE
        } else {
            setState("說完請講「OK」結束…", heardText = "「$text」")
            goBtn.visibility = View.VISIBLE
        }
    }

    /** 一段辨識結束但還沒說 OK：依 [ContinuationPolicy] 決定。 */
    private fun segmentEnded(gotText: Boolean, recreate: Boolean) {
        if (done) return
        val content = StopWord.strip(buffer.text)
        when (policy.onSegmentEnd(System.currentTimeMillis(), gotText, content.isNotBlank())) {
            ContinuationPolicy.Next.CONTINUE -> continueListening(recreate)
            ContinuationPolicy.Next.FINISH -> finishWith(content)          // 有內容但沒說 OK、又停了一陣子 → 直接執行
            ContinuationPolicy.Next.GIVE_UP -> onListenError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        }
    }

    /** 安靜地（不響我們的提示音、媒體音量維持靜音）立刻接續聽；沿用同一個辨識器與藍牙路由。 */
    private fun continueListening(recreate: Boolean) {
        if (done) return
        val a = attempts.getOrNull(attemptIdx) ?: run { onListenError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT); return }
        muteMusic()
        h.postDelayed({
            if (done) return@postDelayed
            val r = recognizer
            if (recreate || r == null) { runAttempt(); return@postDelayed }
            try { r.startListening(listenIntent(a)) } catch (_: Exception) { runAttempt() }
        }, if (recreate) 250 else 60)
    }

    private fun executeNow() {
        val t = StopWord.strip(buffer.preview(lastPartial))
        if (t.isNotBlank()) finishWith(t)
    }

    /** 收音結束：停止辨識 → 確認音 → 執行指令。 */
    private fun finishWith(text: String) {
        if (done) return
        done = true
        h.removeCallbacksAndMessages(null)
        try { recognizer?.cancel() } catch (_: Exception) {}
        startPulse(false)
        goBtn.visibility = View.GONE
        unmuteMusic()
        chime(Cue.DONE)
        setState("收到", heardText = "「$text」")
        val cands = (listOf(text) + buffer.candidates(lastPartial)).filter { it.isNotBlank() }.distinct().take(5)
        h.postDelayed({ onHeard(text, cands) }, 220)
    }

    private fun onAttemptFailed(a: Attempt, error: Int) {
        failLog += RecognizerPlan.describe(a, error)
        attemptIdx++
        h.postDelayed({ runAttempt() }, 250) // 讓上一個引擎的連線先收乾淨
    }

    private fun canUseSystemDialog() =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(packageManager) != null

    /** 全部引擎都失敗：最後一招，交給系統自己的語音輸入視窗（Google 的收音畫面）。 */
    private fun useSystemDialog() {
        releaseAudio()
        if (!canUseSystemDialog()) { fail("語音辨識失敗", "已嘗試：" + failLog.joinToString("、")); return }
        setState("改用系統語音輸入…", det = "請說出歌名")
        try {
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "請說出歌名"), 9)
        } catch (e: Exception) { fail("語音辨識失敗", "已嘗試：" + failLog.joinToString("、")) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 9 || done) return
        val all = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty().map { StopWord.strip(it.trim()) }.filter { it.isNotEmpty() }.distinct()
        val cleaned = all.firstOrNull().orEmpty()
        if (resultCode == RESULT_OK && cleaned.isNotEmpty()) onHeard(cleaned, all)
        else fail("沒聽清楚，請再說一次", if (failLog.isNotEmpty()) "（引擎：" + failLog.joinToString("、") + "）" else "")
    }

    private fun onListenError(error: Int) {
        releaseAudio()
        val msg = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "沒聽清楚，請再說一次"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "網路不穩，無法辨識"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "需要麥克風權限"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "語音辨識忙碌中，請再試一次"
            else -> "語音辨識失敗（$error）"
        }
        fail(msg, if (failLog.isNotEmpty()) "已嘗試：" + failLog.joinToString("、") else "")
    }

    private fun onHeard(text: String, candidates: List<String> = listOf(text)) {
        done = true
        val cands = (listOf(text) + candidates).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5)
        // 先看是不是「唸訊息／回覆訊息」：第一候選優先；其他候選只接受「唸訊息」（回覆內容一定要用第一候選，避免送錯字）
        val notif = NotificationVoiceCommands.parse(cands.first())
            ?: cands.drop(1).asSequence().mapNotNull { NotificationVoiceCommands.parse(it) as? NotifCommand.ReadMessages }.firstOrNull()
        // 是的話先接手暫停音樂，再歸還收音用的焦點，音樂才不會在中間恢復
        if (notif != null) pause()
        // v2.20：只說「取消」→ 停止收音，音樂繼續播
        if (notif == null && PlaybackCommands.isCancel(cands.first())) { cancelAndResume(); return }
        releaseAudio() // 先還原音訊，Spotify 播放才會是高音質
        recognizer?.destroy(); recognizer = null
        goBtn.visibility = View.GONE
        if (notif != null) { handleNotif(notif, text); return }
        if (!Spotify.isLinked(this)) { fail("尚未連結 Spotify", "請到小工具箱 →「耳機語音切歌」完成設定"); return }
        val useAi = VoicePrefs.aiReady(this)
        setState(if (useAi) "AI 理解中…" else "處理中…", heardText = "「$text」")
        thread {
            try {
                var note = ""
                var ai: VoiceIntent? = null
                val local = LocalIntentParser.parse(text)
                // 控制指令（下一首／暫停…）不用等 AI
                val isControl = local == VoiceIntent.NextTrack || local == VoiceIntent.PreviousTrack || local == VoiceIntent.Pause || local == VoiceIntent.Resume ||
                    local is VoiceIntent.SetShuffle || local is VoiceIntent.SetRepeat || local == VoiceIntent.RestartCurrent || local is VoiceIntent.PlayCollection
                if (useAi && !isControl) {
                    val (r, err) = AiIntent.parse(this, cands)
                    ai = r
                    if (r == null && err != null) note = "（$err，改用內建規則）"
                }
                val cache = LibraryStore.load(this)
                val matcher = PersonalLibraryMatcher(cache, AndroidPhonetic)
                val res = VoiceResolver.resolve(cands, cache, matcher, ai)
                execute(res, note)
            } catch (e: Exception) {
                ui { fail(e.message ?: "發生錯誤") }
            }
        }
    }

    /** 在背景執行緒執行。 */
    private fun execute(res: Resolution, note: String) {
        when (res) {
            is Resolution.Control -> {
                ui { setState("${res.intent.label()}…", det = note) }
                when (res.intent) {
                    VoiceIntent.NextTrack -> control(Spotify.next(this), "已切到下一首")
                    VoiceIntent.PreviousTrack -> control(Spotify.previous(this), "已回到上一首")
                    VoiceIntent.Pause -> control(Spotify.pause(this), "已暫停")
                    VoiceIntent.Resume -> control(Spotify.resume(this), "繼續播放")
                    is VoiceIntent.SetShuffle -> control(Spotify.setShuffle(this, res.intent.on), if (res.intent.on) "已開啟隨機播放" else "已關閉隨機播放")
                    is VoiceIntent.SetRepeat -> control(Spotify.setRepeatMode(this, res.intent.mode), when (res.intent.mode) {
                        "track" -> "已開啟單曲循環"; "off" -> "已關閉循環"; else -> "已開啟清單循環" })
                    VoiceIntent.RestartCurrent -> control(Spotify.seekToPosition(this, 0), "已從頭播放")
                    else -> ui { fail("無法執行", note) }
                }
            }
            is Resolution.Context -> {
                val badge = if (res.viaAlias) "語音關鍵字命中" else "你的播放清單"
                val sh = applyShuffle(res.shuffle)
                val offset = PlaybackBodies.startOffset(res.uri, res.shuffle, res.fromStart, res.trackCount)
                // 已按讚的歌曲「從頭播」：從清單最上面（最新按讚）那首開始，不是最早按讚的那首
                val top = if (PlaybackBodies.needsNewestLiked(res.uri, res.fromStart)) Spotify.newestLikedTrackUri(this) else null
                val fromTop = res.fromStart && (!PlaybackBodies.isCollection(res.uri) || top != null)
                ui { setState("正在開始播放…", det = "${res.name}（$badge）") }
                playContext(res.uri, offset, top) { val e2 = modeNote(finishShuffle(sh), fromTop); ui { success("正在播放", res.name, listOf(badge, e2).filter { it.isNotEmpty() }.joinToString(" · ")) } }
            }
            is Resolution.LibraryTrack -> {
                val t = res.track.toTrack()
                val badge = "個人歌庫命中：${t.name} - ${t.artists}"
                ui { setState(if (res.playNow) "播放歌曲…" else "加入待播…", heardText = t.name, det = badge) }
                deliver(t, res.playNow, badge)
            }
            is Resolution.GlobalTrack -> {
                val q = res.queries.firstOrNull().orEmpty()
                ui { setState(if (res.playNow) "播放歌曲「$q」…" else "加入待播「$q」…", det = note) }
                val track = findTrackAny(res.queries) ?: run { ui { fail("找不到「$q」", note) }; return }
                deliver(track, res.playNow, null)
            }
            is Resolution.NotInMyPlaylists -> {
                // 找不到清單時，隨機設定仍然照使用者說的調整
                val sh = applyShuffle(res.shuffle)
                ui { fail("在你的播放清單裡找不到對應清單", "「${res.query}」・可到設定頁同步清單或加上語音關鍵字（已開啟「只播我的清單」）" + modeNote(sh, false).let { if (it.isEmpty()) "" else "・$it" }) }
            }
            is Resolution.PublicPlaylist -> {
                val pl = Spotify.searchPlaylists(this, res.query).firstOrNull() ?: run { ui { fail("找不到歌單「${res.query}」", note) }; return }
                val sh = applyShuffle(res.shuffle)
                val offset = PlaybackBodies.startOffset(pl.uri, res.shuffle, res.fromStart, null)
                ui { setState("正在開始播放…", det = "歌單：${pl.name}") }
                playContext(pl.uri, offset) { val e2 = modeNote(finishShuffle(sh), res.fromStart); ui { success("正在播放歌單", pl.name, listOf(pl.owner.ifEmpty { "Spotify 公開歌單" }, e2).filter { it.isNotEmpty() }.joinToString(" · ")) } }
            }
            is Resolution.LivePlaylist -> {
                val pl = findPlaylist(res.query, res.onlyMine) ?: run {
                    ui {
                        if (res.query.isBlank()) fail("請說出歌單名稱", note)
                        else if (res.onlyMine) fail("在你的播放清單裡找不到對應清單", "「${res.query}」・建議到設定頁「同步我的歌庫與清單」")
                        else fail("找不到歌單「${res.query}」", note)
                    }; return
                }
                val sh = applyShuffle(res.shuffle)
                val offset = PlaybackBodies.startOffset(pl.uri, res.shuffle, res.fromStart, null)
                ui { setState("正在開始播放…", det = "歌單：${pl.name}") }
                playContext(pl.uri, offset) { val e2 = modeNote(finishShuffle(sh), res.fromStart); ui { success("正在播放歌單", pl.name, listOf(pl.owner.ifEmpty { "Spotify 歌單" }, e2).filter { it.isNotEmpty() }.joinToString(" · ")) } }
            }
            is Resolution.Artist -> {
                val ar = SpotifyLists.bestArtist(res.query, Spotify.searchArtists(this, res.query))
                    ?: run { ui { fail("找不到歌手「${res.query}」", note) }; return }
                ui { setState("正在開始播放…", det = ar.name) }
                playContext(ar.uri) { ui { success("正在播放", "${ar.name} 的歌", "歌手電台式播放") } }
            }
        }
    }

    /** 預設加入待播；說了「馬上播」才立即播放。Spotify 沒在播時，加入待播改為直接播放。 */
    private fun deliver(track: Track, playNow: Boolean, badge: String?) {
        if (playNow) { playTrack(track); return }
        ui { setState("加入待播中…", det = badge ?: "${track.name} - ${track.artists}") }
        when (Spotify.queue(this, track.uri)) {
            Spotify.Ctl.OK -> ui { success("已加入待播序列", track.name, if (badge != null) "${track.artists} · 個人歌庫命中" else track.artists) }
            Spotify.Ctl.NO_DEVICE -> {
                ui { setState("Spotify 沒在播放，改為直接播放…", det = "${track.name} - ${track.artists}") }
                playTrack(track)
            }
        }
    }

    /** 全域搜尋：依序試 N-best 候選（最多 3 個），第一個「歌名真的對得上」的優先，否則用第一個有結果的。 */
    private fun findTrackAny(queries: List<String>): Track? {
        var first: Track? = null
        for (q in queries.take(3)) {
            val t = findTrack(q) ?: continue
            if (TrackPicker.matches(q, t)) return t
            if (first == null) first = t
        }
        return first
    }

    private fun findTrack(query: String): Track? {
        var picked: Track? = null
        var firstHit: Track? = null
        for (q in QueryCleaner.candidates(query)) {
            val list = Spotify.search(this, q)
            if (list.isEmpty()) continue
            val best = TrackPicker.best(query, list)
            if (firstHit == null) firstHit = best
            if (best != null && TrackPicker.matches(query, best)) { picked = best; break }
        }
        return picked ?: firstHit
    }

    /** 還沒同步過：即時找自己的歌單；只有關掉「只播我的清單」才搜尋公開歌單。 */
    private fun findPlaylist(query: String, onlyMine: Boolean): Playlist? {
        val mine = try { Spotify.myPlaylists(this) } catch (_: Exception) { null }
        if (mine != null) {
            if (query.isBlank()) return mine.firstOrNull()
            SpotifyLists.matchOwn(query, mine)?.let { return it }
        }
        if (query.isBlank() || onlyMine) return null
        return Spotify.searchPlaylists(this, query).firstOrNull()
    }

    private fun playTrack(track: Track) {
        ui { setState("正在開始播放…", det = "${track.name} - ${track.artists}") }
        var result = Spotify.play(this, track.uri)
        if (result == Spotify.Play.NO_DEVICE) result = wakeSpotifyAndPlay(track)
        if (result == Spotify.Play.OK) ui { playing(track) }
        else ui { openInSpotify(track) }
    }

    /** v2.14：複合指令先調隨機。[pendingShuffle]：當時沒有裝置而沒設成功，等清單開始播放後再補設一次。 */
    private var pendingShuffle: Boolean? = null

    /** 回傳實際結果說明（null＝沒要求或沒成功）。沒有裝置時不擋，後面播放清單會喚醒 Spotify。 */
    private fun applyShuffle(on: Boolean?): Boolean? {
        pendingShuffle = null
        if (on == null) return null
        ui { setState(if (on) "開啟隨機播放…" else "關閉隨機播放…") }
        val ok = try { Spotify.setShuffle(this, on) == Spotify.Ctl.OK } catch (_: Exception) { false }
        if (!ok) pendingShuffle = on
        return if (ok) on else null
    }

    /** 清單開始播放後呼叫：補上先前沒設成功的隨機設定，回傳最後的說明用狀態。 */
    private fun finishShuffle(applied: Boolean?): Boolean? {
        val p = pendingShuffle ?: return applied
        pendingShuffle = null
        return try { if (Spotify.setShuffle(this, p) == Spotify.Ctl.OK) p else applied } catch (_: Exception) { applied }
    }

    private fun modeNote(shuffleApplied: Boolean?, fromStart: Boolean): String = listOfNotNull(
        when (shuffleApplied) { true -> "隨機播放已開啟"; false -> "隨機播放已關閉"; null -> null },
        if (fromStart) "從第 1 首開始" else null,
    ).joinToString(" · ")

    private fun playContext(uri: String, offset: Int? = null, offsetUri: String? = null, ok: () -> Unit) {
        var result = Spotify.playContext(this, uri, offset, offsetUri)
        if (result == Spotify.Play.NO_DEVICE) result = wakeSpotifyAndRun(PlaybackBodies.context(uri, offset, offsetUri))
        if (result == Spotify.Play.NO_DEVICE && (offset != null || offsetUri != null)) result = wakeSpotifyAndRun(PlaybackBodies.context(uri, null))
        if (result == Spotify.Play.OK) ok()
        else ui {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                success("已在 Spotify 開啟", "請按播放", "")
            } catch (_: Exception) { fail("找不到可播放的裝置", "請先打開 Spotify 再試一次") }
        }
    }

    private fun control(r: Spotify.Ctl, msg: String) {
        if (r == Spotify.Ctl.OK) ui { success(msg, "", "") }
        else ui { fail("Spotify 目前沒有在播放", "請先打開 Spotify 播放音樂") }
    }

    private fun success(title: String, main: String, sub: String) {
        done = true
        startPulse(false)
        setState(title, Color.rgb(48, 209, 88), det = "")
        heard.text = main
        detail.text = sub
        finishSoon(1500)
    }

    /** Spotify 完全沒開：開啟 Spotify，等它出現在裝置清單後再播放。 */
    private fun wakeSpotifyAndPlay(track: Track): Spotify.Play {
        if (isLocked()) return Spotify.Play.NO_DEVICE
        val launch = packageManager.getLaunchIntentForPackage(Spotify.SPOTIFY_PKG) ?: return Spotify.Play.NO_DEVICE
        ui { setState("正在開啟 Spotify…", det = "${track.name} - ${track.artists}") }
        try { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { return Spotify.Play.NO_DEVICE }
        return waitAndPlay("{\"uris\":[\"${track.uri}\"]}")
    }

    /** 歌單／歌手版：開啟 Spotify 後等它上線再播放。 */
    private fun wakeSpotifyAndRun(body: String): Spotify.Play {
        if (isLocked()) return Spotify.Play.NO_DEVICE
        val launch = packageManager.getLaunchIntentForPackage(Spotify.SPOTIFY_PKG) ?: return Spotify.Play.NO_DEVICE
        ui { setState("正在開啟 Spotify…") }
        try { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { return Spotify.Play.NO_DEVICE }
        return waitAndPlay(body)
    }

    private fun waitAndPlay(body: String): Spotify.Play {
        repeat(8) {
            Thread.sleep(1000)
            try { if (Spotify.playOnAnyDevice(this, body)) return Spotify.Play.OK } catch (_: Exception) {}
        }
        return Spotify.Play.NO_DEVICE
    }

    private fun openInSpotify(track: Track) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:track:${track.id}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            setState("已在 Spotify 開啟", Color.rgb(48, 209, 88), det = "${track.name} - ${track.artists}\n請按播放")
            finishSoon(1500)
        } catch (_: Exception) { fail("找不到可播放的裝置", "請先打開 Spotify 再試一次") }
    }

    private fun playing(track: Track) {
        done = true
        setState("正在播放", Color.rgb(48, 209, 88), det = "")
        heard.text = track.name
        detail.text = track.artists
        finishSoon(1500)
    }

    private fun fail(msg: String, det: String = "") {
        val cue = startCuePlayed && !isFinishing
        startCuePlayed = false
        releaseAudio()
        if (cue) chime(Cue.FAIL) // 有開始收音過才響一聲失敗音
        startPulse(false)
        setState(msg, Color.rgb(255, 69, 58), det = det)
        retryBtn.visibility = View.VISIBLE
    }

    private fun restart() {
        recognizer?.cancel()
        dropPendingReply()
        release()
        start()
    }

    private fun cancelAll() {
        if (pendingReply != null) { decideReply(ConfirmReply.Decision.CANCEL); return }
        done = true
        recognizer?.cancel()
        releaseAudio()
        finish()
    }

    /** 說「取消」：放開收音（音樂焦點還回去），再請 Spotify 繼續播，然後關掉畫面。 */
    private fun cancelAndResume() {
        done = true
        try { recognizer?.cancel() } catch (_: Exception) {}
        recognizer?.destroy(); recognizer = null
        releaseAudio()
        goBtn.visibility = View.GONE
        setState("已取消，繼續播放", Color.rgb(48, 209, 88))
        if (Spotify.isLinked(this)) thread { try { Spotify.resume(this) } catch (_: Exception) {} }
        finishSoon(900)
    }

    private fun finishSoon(ms: Long) { h.postDelayed({ if (!isFinishing) finish() }, ms) }
    private fun ui(f: () -> Unit) = runOnUiThread { if (!isDestroyed) f() }

    override fun onStop() {
        super.onStop()
        // 畫面被蓋掉／關掉：不要讓媒體音量一直靜音
        if (!isChangingConfigurations) unmuteMusic()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        unmuteMusic()
        pulse?.cancel()
        recognizer?.destroy(); recognizer = null
        pendingReply = null // 畫面關掉＝不送
        try { confirmRec?.destroy() } catch (_: Exception) {}
        confirmRec = null
        speaker?.shutdown(); speaker = null
        release() // 畫面關閉：恢復音樂
        releaseAudio()
        super.onDestroy()
    }

    // ---------- 騎車語音讀訊與回覆 ----------

    private fun speaker(): VoiceSpeaker = speaker ?: VoiceSpeaker(this).also { speaker = it }

    /** 唸出 [text]，唸完後 [then]（畫面關閉等）。 */
    /** 唸出 [text]，唸完後 [then]；[endPause]＝true 表示這是這段互動最後一句，唸完就恢復音樂。 */
    private fun say(text: String, endPause: Boolean = true, then: (() -> Unit)? = null) =
        speaker().speak(text) { ui { if (endPause) release(); then?.invoke() } }

    private fun handleNotif(cmd: NotifCommand, heardText: String) {
        done = true
        if (!RecentNotifications.accessOn(this)) {
            fail("還沒開啟通知讀取權限", "請到小工具箱 →「耳機語音切歌」→「騎車語音讀訊與回覆」開啟")
            say(NotifSpeech.NO_PERMISSION); return
        }
        val app = (cmd as? NotifCommand.ReadMessages)?.appFilter ?: (cmd as? NotifCommand.ReplyMessage)?.appFilter
        if (app != null && !RecentNotifications.isAppEnabled(this, app)) {
            val msg = "還沒開啟 ${NotifApp.ofKey(app)?.label ?: app} 訊息讀取，請到小工具箱開啟"
            fail(msg, "小工具箱 →「耳機語音切歌」→「要唸的 App」"); say(msg); return
        }
        val now = System.currentTimeMillis()
        val all = RecentNotifications.all(this)
        when (cmd) {
            is NotifCommand.ReadMessages -> {
                val items = RecentQuery.find(all, cmd.appFilter, cmd.senderQuery, cmd.count, now)
                val speech = NotifSpeech.read(items, cmd, now)
                items.firstOrNull()?.let { RecentNotifications.lastReadId = it.id }
                setState(if (items.isEmpty()) "沒有新訊息" else "訊息", if (items.isEmpty()) Color.WHITE else Color.rgb(48, 209, 88), heardText = "「$heardText」",
                    det = speech)
                retryBtn.visibility = View.GONE
                say(speech) { finishSoon(1200) }
            }
            is NotifCommand.ReplyMessage -> {
                val (target, c) = RecentQuery.replyTarget(all, cmd, RecentNotifications.lastReadId, now) { NotificationReplyRegistry.has(it.id) }
                val label = NotifApp.ofKey(c.appFilter)?.label
                when {
                    target == null -> {
                        val msg = if (label != null) "最近沒有收到新的 $label 訊息" else NotifSpeech.NO_TARGET
                        fail(msg); say(msg)
                    }
                    !NotificationReplyRegistry.has(target.id) -> { fail(NotifSpeech.CANNOT_REPLY, "${target.appLabel}・${target.sender}"); say(NotifSpeech.CANNOT_REPLY) }
                    c.replyText.isBlank() -> { fail("要回什麼呢？", "例如：回他 我十分鐘後到"); say(NotifSpeech.ASK_TEXT) }
                    else -> askConfirm(target, c.replyText)
                }
            }
        }
    }

    /** 第一步：唸草稿、顯示送出／取消，唸完自動聽 8 秒。 */
    private fun askConfirm(target: RecentNotif, text: String) {
        pendingReply = target to text
        retryBtn.visibility = View.GONE; goBtn.visibility = View.GONE
        sendBtn.visibility = View.VISIBLE
        setState("確認回覆", Color.rgb(255, 214, 10), heardText = "『$text』", det = "給 ${target.appLabel} 的${target.sender}\n說「送出」才會發送，說「取消」就不送")
        pause() // 唸草稿、聽確認、唸結果期間全程暫停音樂
        requestFocus()
        say(NotifSpeech.draft(target, text), endPause = false) { listenConfirm() }
    }

    private fun listenConfirm() {
        if (pendingReply == null || isFinishing) return
        h.removeCallbacks(confirmTimeout)
        h.postDelayed(confirmTimeout, 8000)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return // 只能按按鈕；8 秒後取消
        routeMicToBluetooth()
        status.text = "請說「送出」或「取消」"
        val a = RecognizerPlan.attempts(Recognizers.ranked(this), routed).firstOrNull() ?: return
        h.postDelayed({
            if (pendingReply == null) return@postDelayed
            val r = try { SpeechRecognizer.createSpeechRecognizer(this, ComponentName(a.engine.pkg, a.engine.cls)) } catch (_: Exception) { null } ?: return@postDelayed
            confirmRec = r
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { if (confirmRec === r) { startPulse(true); chime(Cue.START) } }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { if (confirmRec === r) startPulse(false) }
                override fun onError(error: Int) { if (confirmRec === r) decideReply(ConfirmReply.Decision.CANCEL) }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (confirmRec !== r) return
                    val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    if (p.isNotEmpty()) heard.text = "「$p」"
                }
                override fun onResults(results: Bundle?) {
                    if (confirmRec !== r) return
                    val all = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    decideReply(ConfirmReply.parseCandidates(all))
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            if (a.lang != null) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, a.lang).putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, a.lang)
            try { r.startListening(i) } catch (_: Exception) { decideReply(ConfirmReply.Decision.CANCEL) }
        }, if (routed) 600 else 250)
    }

    private fun dropPendingReply() {
        pendingReply = null
        h.removeCallbacks(confirmTimeout)
        try { confirmRec?.destroy() } catch (_: Exception) {}
        confirmRec = null
        speaker?.stop()
        if (::sendBtn.isInitialized) sendBtn.visibility = View.GONE
    }

    /** 第二步：明確「送出」才發送；取消、超時、聽不清楚一律不送。 */
    private fun decideReply(d: ConfirmReply.Decision) {
        val (target, text) = pendingReply ?: return
        dropPendingReply()
        startPulse(false)
        releaseAudio()
        if (d != ConfirmReply.Decision.SEND) {
            setState(NotifSpeech.CANCELLED, Color.WHITE, det = "沒有送出")
            say(NotifSpeech.CANCELLED) { finishSoon(600) }
            return
        }
        setState("傳送中…", det = "給 ${target.appLabel} 的${target.sender}")
        thread {
            val ok = NotificationReplyRegistry.sendReply(this, target.id, text)
            ui {
                if (ok) { setState(NotifSpeech.SENT, Color.rgb(48, 209, 88), heardText = "『$text』", det = "給 ${target.appLabel} 的${target.sender}"); say(NotifSpeech.SENT) { finishSoon(600) } }
                else { fail(NotifSpeech.SEND_FAILED, "這則通知可能已被清除"); say(NotifSpeech.SEND_FAILED) }
            }
        }
    }
}
