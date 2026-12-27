package com.hongpu.autosilent.features.spotify

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

/** 「耳機語音切歌」設定頁。 */
class SpotifyActivity : Activity() {
    private lateinit var assistRow: Ui.Row
    private lateinit var assistPill: TextView
    private lateinit var micRow: Ui.Row
    private lateinit var micPill: TextView
    private lateinit var linkRow: Ui.Row
    private lateinit var linkPill: TextView
    private lateinit var engineRow: Ui.Row
    private lateinit var loginRow: Ui.Row
    private lateinit var unlinkRow: Ui.Row
    private lateinit var idField: android.widget.EditText
    private lateinit var idMsg: TextView
    private var askedMic = false
    private lateinit var scopeNote: TextView
    private lateinit var aiKeyBox: LinearLayout
    private lateinit var aiField: android.widget.EditText
    private lateinit var aiMsg: TextView
    private lateinit var tapSwitch: android.widget.Switch
    private lateinit var permPill: TextView
    private lateinit var overlayPill: TextView
    private lateinit var svcPill: TextView
    private lateinit var svcRow: Ui.Row
    private lateinit var lastRow: Ui.Row
    // 個人歌庫
    private lateinit var likedSw: android.widget.Switch
    private lateinit var onlyMineSw: android.widget.Switch
    private lateinit var likedAliasRow: Ui.Row
    private lateinit var syncRow: Ui.Row
    private lateinit var plHeader: TextView
    private lateinit var plBox: LinearLayout
    private var syncMsg: String? = null
    private lateinit var notifPill: TextView
    private var testSpeaker: com.hongpu.autosilent.features.voicemsg.VoiceSpeaker? = null
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private val mkListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread { refreshTap() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.page(this, "耳機語音切歌", subtitle = "耳機語音點歌與讀訊回覆")

        // 狀態總覽
        val g1 = Ui.group(c, col, "狀態", info = "• 設好語音助理、麥克風與 Spotify 連結後，長按左耳機即可點歌。\n• 鎖定畫面下也能使用。\n• 需網路與 Spotify Premium；Spotify 未播放時加入待播會改為直接播放。")
        assistPill = Ui.pill(c)
        assistRow = Ui.row(c, R.drawable.ic_assistant, Ui.indigo(c), "預設語音助理", null, assistPill, chevron = true) { Assistant.openSettings(c) }
        g1.add(assistRow.view)
        micPill = Ui.pill(c)
        micRow = Ui.row(c, R.drawable.ic_mic, Ui.orange(c), "麥克風", null, micPill, chevron = true) { askMic() }
        g1.add(micRow.view)
        engineRow = Ui.row(c, R.drawable.ic_text, Ui.teal(c), "語音辨識引擎", null)
        g1.add(engineRow.view)
        linkPill = Ui.pill(c)
        linkRow = Ui.row(c, R.drawable.ic_music, Ui.green(c), "Spotify", null, linkPill)
        g1.add(linkRow.view)

        col.addView(Ui.primaryButton(c, "測試語音切歌") { startActivity(Intent(c, SpotifyVoiceActivity::class.java)) })

        // 預設助理
        val g2 = Ui.group(
            c, col, "預設語音助理",
            info = "• 在「數位助理應用程式」選擇「小工具箱」。\n• 之後長按左耳（語音助理）就會開啟點歌。\n• 若第一次長按出現「選擇應用程式」，請選小工具箱並按「一律」。",
        )
        g2.add(Ui.actionRow(c, "設為手機預設語音助理", Ui.blue(c), R.drawable.ic_assistant) { Assistant.openSettings(c) }.view)

        // 點左耳三下（攔截上一首）
        val gt = Ui.group(
            c, col, "點左耳三下",
            info = "設定步驟：\n" +
                "1. 在耳機 App 把左耳「點三下」設成「上一首（Previous song）」。\n" +
                "2. 開啟「顯示在其他應用程式上層」，並以電腦 ADB（或 Shizuku）執行一次授權指令。\n" +
                "3. 開啟下方「通知讀取權限」（與 LINE 抓取共用）。\n" +
                "4. 開啟上方開關。\n" +
                "• 僅在藍牙耳機連線時攔截「上一首」，其餘按鍵與長按助理照常運作。",
        )
        tapSwitch = Ui.switch(c) { on -> onTapToggle(on) }
        gt.add(Ui.row(c, R.drawable.ic_touch, Ui.pink(c), "點左耳三下開始點歌", null, tapSwitch).view)
        permPill = Ui.pill(c)
        gt.add(Ui.row(c, R.drawable.ic_lock, Ui.indigo(c), "媒體鍵監聽權限", null, permPill).view)
        gt.add(Ui.actionRow(c, "複製 ADB 授權指令", Ui.blue(c), R.drawable.ic_copy) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ADB", MediaKey.ADB_GRANT))
            Ui.toast(c, "已複製：${MediaKey.ADB_GRANT}")
        }.view)
        overlayPill = Ui.pill(c)
        gt.add(Ui.row(c, R.drawable.ic_apps, Ui.orange(c), "顯示在其他應用程式上層", null, overlayPill, chevron = true) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) } catch (_: Exception) {} }
        }.view)
        svcPill = Ui.pill(c)
        svcRow = Ui.row(c, R.drawable.ic_headset, Ui.green(c), "監聽服務狀態", null, svcPill)
        gt.add(svcRow.view)
        lastRow = Ui.row(c, R.drawable.ic_alarm, Ui.gray(c), "最近攔截", "無")
        gt.add(lastRow.view)

        // Spotify 開發者設定
        val g3 = Ui.group(
            c, col, "Spotify 個人應用",
            info = "建立步驟（免費，一次即可）：\n" +
                "1. 開啟 developer.spotify.com/dashboard 並登入你的 Spotify 帳號。\n" +
                "2. 點「Create app」，名稱隨意，Redirect URI 貼上此頁複製的網址。\n" +
                "3. API 勾選「Web API」，同意條款後儲存。\n" +
                "4. 進入 Settings，複製「Client ID」貼到下方「連結帳號」。",
        )
        g3.add(Ui.row(c, R.drawable.ic_link, Ui.teal(c), "開啟 Spotify Dashboard", chevron = true) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://developer.spotify.com/dashboard"))) } catch (_: Exception) {}
        }.view)
        val uriRow = Ui.row(c, R.drawable.ic_copy, Ui.blue(c), "複製 Redirect URI", Spotify.REDIRECT_URI) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Redirect URI", Spotify.REDIRECT_URI))
            Ui.toast(c, "已複製：${Spotify.REDIRECT_URI}")
        }
        uriRow.subtitle.setTextIsSelectable(false)
        g3.add(uriRow.view)

        // Client ID + 登入
        val g4 = Ui.group(c, col, "連結帳號", info = "• Client ID 與登入資料僅存於本機，不會上傳至任何伺服器。")
        idField = Ui.field(c, "貼上 Client ID（32 碼）").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setSingleLine(); setText(Spotify.clientId(c))
        }
        g4.add(idField, Ui.dp(c, 16))
        idMsg = Ui.text(c, "", 13f, Ui.label2(c)).apply { setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), Ui.dp(c, 8)); visibility = View.GONE }
        g4.card.addView(idMsg)
        loginRow = Ui.actionRow(c, "登入並連結 Spotify", Ui.green(c), R.drawable.ic_music) { login() }
        g4.add(loginRow.view)
        unlinkRow = Ui.actionRow(c, "解除連結", Ui.red(c), R.drawable.ic_logout) {
            Spotify.unlink(c); Ui.toast(c, "已解除連結"); refresh()
        }
        g4.add(unlinkRow.view)
        scopeNote = Ui.text(c, "請點一次「重新連結 Spotify」以授權讀取已按讚歌曲與個人清單", 14f, Ui.orange(c), bold = true)
            .apply {
                setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 12)); visibility = View.GONE
                background = Ui.pressable(c, null); setOnClickListener { login() }
            }
        g4.card.addView(scopeNote)

        buildLibrarySection(col)

        // 收音方式
        val gs = Ui.group(c, col, "收音", info = "• 開啟後可慢慢說、中間停頓，講「OK」才開始執行（「好」不算，不會切斷歌名）。\n• 也可直接點畫面上的「說完了，立即執行」；最長約 45 秒。")
        val stopSw = Ui.switch(c) { on -> VoicePrefs.setStopWord(c, on) }
        Ui.setChecked(stopSw, VoicePrefs.stopWord(c))
        gs.add(Ui.row(c, R.drawable.ic_mic, Ui.orange(c), "說完 OK 才結束收音", "例：「晴天 OK」", stopSw).view)

        // AI 語意辨識（選填）
        val ga = Ui.group(
            c, col, "AI 語意辨識",
            info = "• 關閉時用內建快速規則（免金鑰、最快）。\n• 開啟後可用更自然口語點歌（例：「來點適合下雨騎車聽的歌」）；AI 無回應時會自動退回內建規則。\n• API 金鑰只存於本機。",
        )
        val prov = VoicePrefs.provider(c)
        ga.add(Ui.padded(c, Ui.segmented(c, VoicePrefs.Provider.values().map { it to it.label }, prov) { p ->
            VoicePrefs.setProvider(c, p); refreshAi()
        }), Ui.dp(c, 16))
        aiKeyBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        aiField = Ui.field(c, "貼上 API Key").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        aiKeyBox.addView(aiField)
        aiMsg = Ui.text(c, "", 13f, Ui.label2(c)).apply { setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), Ui.dp(c, 8)) }
        aiKeyBox.addView(aiMsg)
        aiKeyBox.addView(Ui.actionRow(c, "儲存金鑰", Ui.blue(c), R.drawable.ic_lock) {
            val p = VoicePrefs.provider(c)
            VoicePrefs.setApiKey(c, p, aiField.text.toString())
            aiField.setText("")
            Ui.toast(c, if (VoicePrefs.apiKey(c, p).isEmpty()) "已清除 ${p.label} 金鑰" else "已儲存 ${p.label} 金鑰（只存在這支手機）")
            refreshAi()
        }.view)
        ga.add(aiKeyBox, Ui.dp(c, 16))

        buildVoiceMsgSection(col)

        val examplesText = "【點歌與清單】\n" +
            "• 「晴天」：加入待播序列（預設不馬上切歌）\n" +
            "• 「馬上播 晴天」：立即切歌播放\n" +
            "• 「換成運動歌單」／「播放 2026」：播放個人清單或自訂關鍵字\n" +
            "• 「聽周杰倫的歌」：播放歌手\n\n" +
            "【播放控制】\n" +
            "• 「下一首／上一首／暫停／繼續」\n" +
            "• 「開隨機／關隨機」／「關隨機播 2026」\n" +
            "• 「從頭播」／「單曲循環／清單循環／關閉循環」\n\n" +
            "【語音讀訊與回覆】\n" +
            "• 「剛才的訊息是什麼」／「剛才的 IG 訊息是什麼」\n" +
            "• 「最近三則 IG 訊息」／「剛剛小明傳了什麼」\n" +
            "• 「回他 我十分鐘後到」（先唸草稿，說「送出」才發送）\n\n" +
            "• 需網路與 Spotify Premium；鎖定時若未開啟 Spotify 會提示解鎖。"
        val g5 = Ui.group(c, col, "說法範例", info = examplesText)
        g5.add(Ui.actionRow(c, "查看全部語音指令範例", Ui.blue(c), R.drawable.ic_text) {
            android.app.AlertDialog.Builder(c)
                .setTitle("語音指令範例")
                .setMessage(examplesText)
                .setPositiveButton("知道了", null)
                .show()
        }.view)
    }

    override fun onResume() {
        super.onResume()
        MediaKey.ensureRunning(this)
        MediaKey.prefs(this).registerOnSharedPreferenceChangeListener(mkListener)
        refresh()
    }

    override fun onPause() {
        MediaKey.prefs(this).unregisterOnSharedPreferenceChangeListener(mkListener)
        super.onPause()
    }

    private fun onTapToggle(on: Boolean) {
        if (on && !MediaKey.hasPermission(this)) {
            Ui.toast(this, "請先用電腦執行一次 ADB 授權指令（已幫你複製）")
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ADB", MediaKey.ADB_GRANT))
            Ui.setChecked(tapSwitch, false); return
        }
        MediaKey.setEnabled(this, on)
        if (on && !MediaKey.canOverlay(this)) Ui.toast(this, "建議開啟「顯示在其他應用程式上層」，點三下才能直接跳出點歌畫面")
        refreshTap()
    }

    // ---------- 騎車語音讀訊與回覆 ----------

    private fun buildVoiceMsgSection(col: LinearLayout) {
        val c = this
        val g = Ui.group(
            c, col, "騎車語音讀訊與回覆",
            info = "• 觸發後說「剛才的 IG 訊息是什麼」會由耳機唸出。\n" +
                "• 說「回他 …」會先唸草稿，你說「送出」才發送；說「取消」或 8 秒未回應則不送出。\n" +
                "• 訊息僅暫存於本機（最多 30 則），不會上傳。",
        )
        notifPill = Ui.pill(c)
        g.add(Ui.row(c, R.drawable.ic_bell, Ui.red(c), "通知讀取權限", "與 LINE 抓取共用", notifPill, chevron = true) {
            try { startActivity(com.hongpu.autosilent.features.voicemsg.RecentNotifications.settingsIntent()) } catch (_: Exception) { Ui.toast(c, "請到 設定 → 通知 → 裝置與應用程式通知 開啟小工具箱") }
        }.view)
        val gApps = Ui.group(c, col, "要唸的 App", info = "• 只會唸已勾選 App 的新訊息；關閉的 App 也會從暫存清除。")
        com.hongpu.autosilent.features.voicemsg.NotifApp.values().forEach { app ->
            val sw = Ui.switch(c) { on -> com.hongpu.autosilent.features.voicemsg.RecentNotifications.setAppEnabled(c, app.key, on) }
            Ui.setChecked(sw, com.hongpu.autosilent.features.voicemsg.RecentNotifications.isAppEnabled(c, app.key))
            gApps.add(Ui.row(c, R.drawable.ic_chat, Ui.blue(c), app.label, "說法：" + app.spoken, sw).view)
        }
        gApps.add(Ui.actionRow(c, "測試耳機唸出一則範例", Ui.blue(c), R.drawable.ic_headset) {
            testSpeaker?.shutdown()
            val sp = com.hongpu.autosilent.features.voicemsg.VoiceSpeaker(c)
            testSpeaker = sp
            sp.speak(com.hongpu.autosilent.features.voicemsg.NotifSpeech.SAMPLE) { ui.post { if (testSpeaker === sp) { sp.shutdown(); testSpeaker = null } } }
        }.view)
    }

    private fun refreshVoiceMsg() {
        val on = com.hongpu.autosilent.features.voicemsg.RecentNotifications.accessOn(this)
        Ui.setPill(notifPill, if (on) "已開啟" else "去開啟", if (on) Ui.green(this) else Ui.orange(this))
    }

    override fun onDestroy() {
        testSpeaker?.shutdown(); testSpeaker = null
        // 測試播報還沒唸完就離開設定頁：shutdown 會歸還暫停，音樂恢復
        super.onDestroy()
    }

    private fun refreshAi() {
        val c = this
        val p = VoicePrefs.provider(c)
        aiKeyBox.visibility = if (p == VoicePrefs.Provider.OFF) View.GONE else View.VISIBLE
        if (p == VoicePrefs.Provider.OFF) return
        val has = VoicePrefs.apiKey(c, p).isNotEmpty()
        aiField.hint = if (has) "已儲存（貼上新的可更換，留空儲存＝清除）" else "貼上 ${p.label} API Key"
        val model = if (p == VoicePrefs.Provider.GEMINI) AiIntent.GEMINI_MODEL else AiIntent.OPENAI_MODEL
        aiMsg.text = if (has) "● 已啟用 ${p.label}（$model）" else "尚未設定金鑰，目前仍用內建規則"
        aiMsg.setTextColor(if (has) Ui.green(c) else Ui.orange(c))
    }

    private fun refreshTap() {
        val c = this
        val on = MediaKey.enabled(c)
        Ui.setChecked(tapSwitch, on)
        val perm = MediaKey.hasPermission(c)
        Ui.setPill(permPill, if (perm) "已授權" else "未授權", if (perm) Ui.green(c) else Ui.orange(c))
        val ov = MediaKey.canOverlay(c)
        Ui.setPill(overlayPill, if (ov) "已允許" else "未允許", if (ov) Ui.green(c) else Ui.orange(c))
        val st = MediaKey.status(c)
        when {
            !on -> { Ui.setPill(svcPill, "未啟動", Ui.gray(c)); Ui.setSubtitle(svcRow, null) }
            st == "running" -> { Ui.setPill(svcPill, "待命中", Ui.green(c)); Ui.setSubtitle(svcRow, "點三下沒反應時，看下方「最近攔截」有沒有變") }
            st.startsWith("error:") -> { Ui.setPill(svcPill, "失敗", Ui.red(c)); Ui.setSubtitle(svcRow, st.removePrefix("error:"), Ui.red(c)) }
            st == "waiting" -> { Ui.setPill(svcPill, "準備中", Ui.orange(c)); Ui.setSubtitle(svcRow, "等系統連上通知讀取服務，稍等一下再看") }
            else -> { Ui.setPill(svcPill, "未啟動", Ui.gray(c)); Ui.setSubtitle(svcRow, null) }
        }
        Ui.setSubtitle(lastRow, MediaKey.lastText(c))
    }

    private fun refresh() {
        val c = this
        refreshTap()
        val isAssist = Assistant.isDefault(c)
        Ui.setPill(assistPill, if (isAssist) "已設定" else "未設定", if (isAssist) Ui.green(c) else Ui.orange(c))
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        Ui.setPill(micPill, if (mic) "已允許" else "允許", if (mic) Ui.green(c) else Ui.orange(c))
        Ui.setSubtitle(engineRow, Recognizers.describe(c), if (Recognizers.ranked(c).isEmpty()) Ui.red(c) else null)
        val linked = Spotify.isLinked(c)
        Ui.setPill(linkPill, if (linked) "已連結" else "未連結", if (linked) Ui.green(c) else Ui.gray(c))
        unlinkRow.view.visibility = if (linked) View.VISIBLE else View.GONE
        loginRow.title.text = if (linked) "重新連結 Spotify" else "登入並連結 Spotify"
        scopeNote.visibility = if (Spotify.needsRelink(c)) View.VISIBLE else View.GONE
        refreshAi()
        refreshVoiceMsg()
        refreshLibrary()
        maybeAutoSync()
    }

    // ---------- 個人歌庫與清單優先搜尋 ----------

    private fun buildLibrarySection(col: LinearLayout) {
        val c = this
        val g = Ui.group(
            c, col, "個人歌庫優先搜尋",
            info = "• 說歌名時優先在「已按讚的歌曲」與勾選的清單裡比對（支援同音字與英文拼法），找不到才搜尋整個 Spotify。\n• 歌庫快取僅存於本機。",
        )
        likedSw = Ui.switch(c) { on -> LibraryStore.update(c) { it.copy(includeLikedSongs = on) } }
        g.add(Ui.row(c, R.drawable.ic_music, Ui.pink(c), "優先搜尋「已按讚的歌曲」", null, likedSw).view)
        likedAliasRow = Ui.row(c, R.drawable.ic_mic, Ui.orange(c), "「已按讚的歌曲」語音關鍵字", "未設定（點一下設定）", chevron = true) {
            val cur = LibraryStore.load(c)
            editAliases("「已按讚的歌曲」", cur.likedAliases) { list -> LibraryStore.update(c) { it.copy(likedAliases = list) }; refreshLibrary() }
        }
        g.add(likedAliasRow.view)
        onlyMineSw = Ui.switch(c) { on -> LibraryStore.update(c) { it.copy(onlyMyPlaylists = on) } }
        g.add(Ui.row(c, R.drawable.ic_lock, Ui.indigo(c), "播放清單只播我的清單", "不搜別人建立的公開清單", onlyMineSw).view)
        syncRow = Ui.row(c, R.drawable.ic_refresh, Ui.blue(c), "同步我的歌庫與清單", "尚未同步") { startSync(manual = true) }
        g.add(syncRow.view)

        plHeader = Ui.text(c, "", 13f, Ui.label2(c))
        val plHdrRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 18), Ui.dp(c, 6), Ui.dp(c, 2))
            addView(plHeader, LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Ui.infoButton(
                c, "我的播放清單",
                "• 右側開關＝納入優先搜歌（下次同步後生效）。\n• 點清單名稱可設定語音關鍵字（逗號分隔，例如「2026, 年度」），之後說「播放 2026」就會直接播放該清單。",
            ))
        }
        col.addView(plHdrRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        plBox = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.cardBg(c); clipToOutline = true
        }
        col.addView(plBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun refreshLibrary() {
        val c = this
        val lib = LibraryStore.load(c)
        Ui.setChecked(likedSw, lib.includeLikedSongs)
        Ui.setChecked(onlyMineSw, lib.onlyMyPlaylists)
        Ui.setSubtitle(likedAliasRow, if (lib.likedAliases.isEmpty()) "未設定（點一下設定）" else "關鍵字：" + Aliases.format(lib.likedAliases))
        val linked = Spotify.isLinked(c)
        syncRow.view.isEnabled = linked
        val sub = when {
            !linked -> "請先連結 Spotify"
            LibrarySync.isRunning() -> syncMsg ?: "同步中…"
            syncMsg != null -> syncMsg
            else -> lib.summary(System.currentTimeMillis()) + if (lib.likedCount > lib.tracks.count { it.sourceName == PersonalLibraryMatcher.LIKED_SOURCE } && lib.likedCount > LibrarySync.MAX_LIKED) "（已按讚取前 ${LibrarySync.MAX_LIKED} 首）" else ""
        }
        Ui.setSubtitle(syncRow, sub)
        plHeader.text = if (lib.playlists.isEmpty()) "我的播放清單（同步後顯示）" else "我的播放清單（${lib.playlists.size}）"
        plBox.removeAllViews()
        plBox.visibility = if (lib.playlists.isEmpty()) View.GONE else View.VISIBLE
        lib.playlists.forEachIndexed { i, p ->
            if (i > 0) plBox.addView(Ui.divider(c, Ui.dp(c, 16)))
            val sw = Ui.switch(c) { on ->
                LibraryStore.update(c) { cur -> cur.copy(playlists = cur.playlists.map { if (it.id == p.id) it.copy(prioritySearch = on) else it }) }
                Ui.toast(c, if (on) "「${p.name}」已納入優先搜歌，下次同步後生效" else "「${p.name}」已移出優先搜歌，下次同步後生效")
            }
            Ui.setChecked(sw, p.prioritySearch)
            val mine = lib.userId.isNotEmpty() && p.ownerId == lib.userId
            val meta = "${p.trackCount} 首" + (if (!mine && p.ownerName.isNotEmpty()) " · ${p.ownerName}" else "") +
                (if (p.aliases.isEmpty()) " · 點一下設定關鍵字" else " · 關鍵字：" + Aliases.format(p.aliases))
            val row = Ui.row(c, null, 0, p.name, meta, sw) {
                editAliases("「${p.name}」", p.aliases) { list ->
                    LibraryStore.update(c) { cur -> cur.copy(playlists = cur.playlists.map { if (it.id == p.id) it.copy(aliases = list) else it }) }
                    refreshLibrary()
                }
            }
            row.subtitle.setTextColor(if (p.aliases.isEmpty()) Ui.label2(c) else Ui.blue(c))
            plBox.addView(row.view)
        }
    }

    private fun editAliases(title: String, current: List<String>, save: (List<String>) -> Unit) {
        val c = this
        val field = Ui.field(c, "例如：2026, 年度").apply { setSingleLine(); setText(Aliases.format(current)); setSelection(text.length) }
        val box = android.widget.FrameLayout(c).apply { setPadding(Ui.dp(c, 20), Ui.dp(c, 8), Ui.dp(c, 20), 0); addView(field) }
        android.app.AlertDialog.Builder(c)
            .setTitle("$title 的語音關鍵字")
            .setMessage("用逗號分隔多個關鍵字。說「播放 關鍵字」或只說關鍵字，就會直接播放。")
            .setView(box)
            .setPositiveButton("儲存") { _, _ -> save(Aliases.parse(field.text.toString())) }
            .setNeutralButton("清除") { _, _ -> save(emptyList()) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun maybeAutoSync() {
        if (!Spotify.isLinked(this) || Spotify.needsRelink(this) || LibrarySync.isRunning()) return
        val lib = LibraryStore.load(this)
        if (lib.isEmpty || lib.isStale(System.currentTimeMillis())) startSync(manual = false)
    }

    /** 背景同步（不會擋住語音點歌；點歌時讀的是上一次的快取）。 */
    private fun startSync(manual: Boolean) {
        val c = applicationContext
        if (!Spotify.isLinked(c)) { Ui.toast(this, "請先連結 Spotify"); return }
        if (LibrarySync.isRunning()) { if (manual) Ui.toast(this, "正在同步中…"); return }
        syncMsg = "同步中…"; refreshLibrary()
        Thread {
            val err = LibrarySync.sync(c) { msg -> ui.post { syncMsg = msg; if (!isDestroyed) Ui.setSubtitle(syncRow, msg) } }
            ui.post {
                if (isDestroyed) return@post
                syncMsg = null
                if (err != null) {
                    Ui.setSubtitle(syncRow, err, Ui.red(this))
                    if (manual) Ui.toast(this, err)
                    scopeNote.visibility = if (Spotify.needsRelink(this)) View.VISIBLE else View.GONE
                    refreshLibraryKeepError(err)
                } else refreshLibrary()
            }
        }.start()
    }

    private fun refreshLibraryKeepError(err: String) { refreshLibrary(); Ui.setSubtitle(syncRow, err, Ui.red(this)) }

    private fun askMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return
        if (askedMic && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
            return
        }
        askedMic = true
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 3)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults); refresh()
    }

    private fun login() {
        val id = idField.text.toString().trim()
        if (!ClientIdRule.isValid(id)) {
            idMsg.text = "Client ID 應為 32 個英數字，請從 Spotify Dashboard 的 Settings 複製"
            idMsg.setTextColor(Ui.red(this)); idMsg.visibility = View.VISIBLE; return
        }
        idMsg.visibility = View.GONE
        Spotify.setClientId(this, id)
        try { startActivity(Intent(Intent.ACTION_VIEW, Spotify.authorizeUri(this))) }
        catch (_: Exception) { Ui.toast(this, "找不到瀏覽器") }
    }
}
