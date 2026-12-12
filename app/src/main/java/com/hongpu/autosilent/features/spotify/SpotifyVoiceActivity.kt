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
import kotlin.concurrent.thread

/**
 * 語音點歌畫面（耳機長按左耳 → 這裡）。
 * 深色高對比、字大，騎車時一眼看得懂：請說出歌名… → 你說的話 → 正在播放：歌名 - 歌手。
 *
 * 音訊流程：取得短暫音訊焦點（Spotify 暫停）→ 麥克風改用藍牙耳機 → 提示音 → 語音辨識
 *          → 一辨識完就「先」還原音訊路由、放開焦點（Spotify 才會用高音質 A2DP 播放）→ 搜尋並播放。
 */
class SpotifyVoiceActivity : Activity() {
    companion object { const val EXTRA_FROM_ASSIST = "from_assist" }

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
    private var listenStartedAt = 0L
    private var lastSpeechAt = 0L
    private var engineWorks = false
    private var quickErrors = 0
    private val limits = ListenLimits()
    private var pulse: ObjectAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        am = getSystemService(AudioManager::class.java)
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

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.BLACK); setPadding(dp(24), dp(56), dp(24), dp(32))
        }
        micRing = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(10, 132, 255)) }
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_mic); setColorFilter(Color.WHITE) },
                FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
        }
        root.addView(micRing, LinearLayout.LayoutParams(dp(120), dp(120)).apply { topMargin = dp(24) })
        status = tv("準備中…", 30f, Color.WHITE, true).apply { setPadding(0, dp(36), 0, dp(10)) }
        root.addView(status)
        heard = tv("", 24f, Color.rgb(235, 235, 245)).apply { setPadding(0, dp(6), 0, dp(6)) }
        root.addView(heard)
        detail = tv("", 17f, Color.argb(153, 235, 235, 245))
        root.addView(detail)
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        goBtn = bigButton("說完了，立即執行", Color.rgb(48, 209, 88), Color.BLACK) { executeNow() }.apply { visibility = View.GONE }
        root.addView(goBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)).apply { bottomMargin = dp(12) })
        retryBtn = bigButton("重說一次", Color.rgb(10, 132, 255), Color.WHITE) { restart() }
        root.addView(retryBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)))
        root.addView(bigButton("取消", Color.rgb(44, 44, 46), Color.WHITE) { cancelAll() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(12) })
        setContentView(root)
    }

    private fun bigButton(s: String, bg: Int, fg: Int, onClick: () -> Unit) = tv(s, 20f, fg, true).apply {
        background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(16).toFloat() }
        setOnClickListener { onClick() }
    }

    private fun setState(s: String, color: Int = Color.WHITE, heardText: String? = null, det: String = "") {
        status.text = s; status.setTextColor(color)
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
        buffer.clear(); lastPartial = ""; engineWorks = false
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (isLocked()) { fail("尚未允許麥克風", "請解鎖後打開小工具箱 →「耳機語音切歌」允許麥克風"); return }
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7); return
        }
        if (!Spotify.isLinked(this)) { fail("尚未連結 Spotify", "請到小工具箱 →「耳機語音切歌」完成設定"); return }
        if (Recognizers.ranked(this).isEmpty() && !canUseSystemDialog()) {
            fail("這支手機沒有語音辨識服務", "請安裝或啟用 Google App"); return
        }
        requestFocus()
        routeMicToBluetooth()
        setState("請說出歌名…", det = if (stopMode) "說完請講「OK」結束\n例如：下一首 晴天 OK" else "例如：周杰倫 晴天")
        // 等藍牙麥克風接通再提示音、開始聽
        h.postDelayed({ if (!done) { chime(); h.postDelayed({ if (!done) beginListening() }, 220) } }, if (routed) 650 else 150)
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
        try {
            if (Build.VERSION.SDK_INT >= 31) { if (routed) am.clearCommunicationDevice() }
            else if (scoLegacy) { @Suppress("DEPRECATION") run { am.isBluetoothScoOn = false; am.stopBluetoothSco() }; scoLegacy = false }
        } catch (_: Exception) {}
        routed = false
        focus?.let { try { am.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
        focus = null
    }

    private fun chime(confirm: Boolean = false) {
        try {
            val stream = if (routed) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
            val tg = ToneGenerator(stream, 55)
            tg.startTone(if (confirm) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_ACK, 160)
            h.postDelayed({ tg.release() }, 400)
        } catch (_: Exception) {}
    }

    // ---------- 語音辨識：多引擎、多語言依序嘗試 ----------

    private var attempts: List<Attempt> = emptyList()
    private var attemptIdx = 0
    private val failLog = ArrayList<String>()
    private var attemptStart = 0L
    private var gotReady = false

    private fun beginListening() {
        failLog.clear()
        listenStartedAt = System.currentTimeMillis(); lastSpeechAt = listenStartedAt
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
        val r = try { SpeechRecognizer.createSpeechRecognizer(this, ComponentName(a.engine.pkg, a.engine.cls)) }
        catch (e: Exception) { onAttemptFailed(a, SpeechRecognizer.ERROR_CLIENT); return }
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { gotReady = true; engineWorks = true; quickErrors = 0; startPulse(true) }
            override fun onBeginningOfSpeech() { lastSpeechAt = System.currentTimeMillis() }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { if (!stopMode) { startPulse(false); setState("辨識中…") } }
            override fun onError(error: Int) {
                if (done || recognizer !== r) return
                // 「說完 OK」模式：停頓太久、沒聽到 → 安靜地繼續聽
                if (stopMode && engineWorks && error in setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT)) {
                    buffer.commit(lastPartial)
                    lastPartial = ""
                    if (++quickErrors <= 6) { continueListening(); return }
                    val t = StopWord.strip(buffer.text)
                    if (t.isNotBlank()) { finishWith(t); return }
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
                if (p.isNotEmpty() && p != lastPartial) lastSpeechAt = System.currentTimeMillis()
                lastPartial = p
                val all = buffer.preview(p)
                when (val sw = StopWord.check(all)) {
                    is StopWord.Result.Detected -> { finishWith(sw.text); return }
                    else -> showAccumulated(StopWord.strip(all))
                }
            }
            override fun onResults(results: Bundle?) {
                if (done || recognizer !== r) return
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (!stopMode) {
                    startPulse(false)
                    if (text.isEmpty()) onListenError(SpeechRecognizer.ERROR_NO_MATCH) else onHeard(text)
                    return
                }
                lastPartial = ""
                buffer.commit(text)
                when (val sw = StopWord.check(buffer.text)) {
                    is StopWord.Result.Detected -> { finishWith(sw.text); return }
                    StopWord.Result.OnlyStop -> { buffer.clear(); showAccumulated("") }
                    StopWord.Result.None -> { if (text.isNotEmpty()) lastSpeechAt = System.currentTimeMillis(); showAccumulated(buffer.text) }
                }
                continueListening()
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try { r.startListening(listenIntent(a)) } catch (e: Exception) { onAttemptFailed(a, SpeechRecognizer.ERROR_CLIENT) }
    }

    private fun listenIntent(a: Attempt): Intent {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        if (stopMode) {
            // 部分引擎會參考：停頓久一點才結束這一段
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
        }
        if (a.lang != null) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, a.lang).putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, a.lang)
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

    /** 一段辨識結束但還沒說 OK：安靜地（不再響提示音）重新開始聽，直到安全上限。 */
    private fun continueListening() {
        if (done) return
        val now = System.currentTimeMillis()
        if (limits.shouldStop(listenStartedAt, lastSpeechAt, now)) {
            val t = StopWord.strip(buffer.text)
            if (t.isNotBlank()) finishWith(t) else onListenError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            return
        }
        val a = attempts.getOrNull(attemptIdx) ?: run { onListenError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT); return }
        h.postDelayed({
            if (done) return@postDelayed
            val r = recognizer
            try { if (r != null) r.startListening(listenIntent(a)) else runAttempt() }
            catch (_: Exception) { runAttempt() }
        }, 150)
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
        chime(confirm = true)
        setState("收到", heardText = "「$text」")
        h.postDelayed({ onHeard(text) }, 220)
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
        val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
        val cleaned = StopWord.strip(text)
        if (resultCode == RESULT_OK && cleaned.isNotEmpty()) onHeard(cleaned)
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

    private fun onHeard(text: String) {
        done = true
        releaseAudio() // 先還原音訊，Spotify 播放才會是高音質
        recognizer?.destroy(); recognizer = null
        goBtn.visibility = View.GONE
        val useAi = VoicePrefs.aiReady(this)
        setState(if (useAi) "AI 理解中…" else "處理中…", heardText = "「$text」")
        thread {
            try {
                var note = ""
                var intent: VoiceIntent? = null
                if (useAi) {
                    val (ai, err) = AiIntent.parse(this, text)
                    intent = ai
                    if (ai == null && err != null) note = "（$err，改用內建規則）"
                }
                val cmd = intent ?: LocalIntentParser.parse(text)
                ui { setState("${cmd.label()}…", heardText = "「$text」", det = note) }
                execute(cmd, text, note)
            } catch (e: Exception) {
                ui { fail(e.message ?: "發生錯誤") }
            }
        }
    }

    /** 在背景執行緒執行指令。 */
    private fun execute(cmd: VoiceIntent, utterance: String, note: String) {
        when (cmd) {
            is VoiceIntent.PlayTrack -> {
                val track = findTrack(cmd.query) ?: run { ui { fail("找不到「${cmd.query}」", note) }; return }
                playTrack(track)
            }
            is VoiceIntent.QueueTrack -> {
                val track = findTrack(cmd.query) ?: run { ui { fail("找不到「${cmd.query}」", note) }; return }
                ui { setState("加入待播中…", det = "${track.name} - ${track.artists}") }
                when (Spotify.queue(this, track.uri)) {
                    Spotify.Ctl.OK -> ui { success("已加入待播序列", track.name, track.artists) }
                    // Spotify 沒在播：沒有序列可排，直接播這首
                    Spotify.Ctl.NO_DEVICE -> playTrack(track)
                }
            }
            is VoiceIntent.PlayPlaylist -> {
                val pl = findPlaylist(cmd.query) ?: run { ui { fail(if (cmd.query.isBlank()) "請說出歌單名稱" else "找不到歌單「${cmd.query}」", note) }; return }
                ui { setState("正在開始播放…", det = "歌單：${pl.name}") }
                playContext(pl.uri) { ui { success("正在播放歌單", pl.name, pl.owner.ifEmpty { "Spotify 歌單" }) } }
            }
            is VoiceIntent.PlayArtist -> {
                val ar = SpotifyLists.bestArtist(cmd.query, Spotify.searchArtists(this, cmd.query))
                    ?: run { ui { fail("找不到歌手「${cmd.query}」", note) }; return }
                ui { setState("正在開始播放…", det = ar.name) }
                playContext(ar.uri) { ui { success("正在播放", "${ar.name} 的歌", "歌手電台式播放") } }
            }
            VoiceIntent.NextTrack -> control(Spotify.next(this), "已切到下一首")
            VoiceIntent.PreviousTrack -> control(Spotify.previous(this), "已回到上一首")
            VoiceIntent.Pause -> control(Spotify.pause(this), "已暫停")
            VoiceIntent.Resume -> control(Spotify.resume(this), "繼續播放")
        }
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

    /** 先找自己的歌單（名稱包含關鍵字），沒有（或舊連結沒權限）再搜尋公開歌單。 */
    private fun findPlaylist(query: String): Playlist? {
        val mine = try { Spotify.myPlaylists(this) } catch (_: Exception) { null }
        if (mine != null) {
            if (query.isBlank()) return mine.firstOrNull()
            SpotifyLists.matchOwn(query, mine)?.let { return it }
        }
        if (query.isBlank()) return null
        return Spotify.searchPlaylists(this, query).firstOrNull()
    }

    private fun playTrack(track: Track) {
        ui { setState("正在開始播放…", det = "${track.name} - ${track.artists}") }
        var result = Spotify.play(this, track.uri)
        if (result == Spotify.Play.NO_DEVICE) result = wakeSpotifyAndPlay(track)
        if (result == Spotify.Play.OK) ui { playing(track) }
        else ui { openInSpotify(track) }
    }

    private fun playContext(uri: String, ok: () -> Unit) {
        var result = Spotify.playContext(this, uri)
        if (result == Spotify.Play.NO_DEVICE) result = wakeSpotifyAndRun("{\"context_uri\":\"$uri\"}")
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
        releaseAudio()
        startPulse(false)
        setState(msg, Color.rgb(255, 69, 58), det = det)
        retryBtn.visibility = View.VISIBLE
    }

    private fun restart() {
        recognizer?.cancel()
        start()
    }

    private fun cancelAll() {
        done = true
        recognizer?.cancel()
        releaseAudio()
        finish()
    }

    private fun finishSoon(ms: Long) { h.postDelayed({ if (!isFinishing) finish() }, ms) }
    private fun ui(f: () -> Unit) = runOnUiThread { if (!isDestroyed) f() }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        pulse?.cancel()
        recognizer?.destroy(); recognizer = null
        releaseAudio()
        super.onDestroy()
    }
}
