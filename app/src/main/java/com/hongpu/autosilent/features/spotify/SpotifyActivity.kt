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
    private val mkListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread { refreshTap() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.page(this, "耳機語音切歌", subtitle = "長按或點三下左耳機，說出歌名，Spotify 立刻播放")

        // 狀態總覽
        val g1 = Ui.group(c, col, "狀態", "設好以上三項後，長按左耳機（語音助理）就會出現點歌畫面。鎖定中也能用。")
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
        val g2 = Ui.group(c, col, "第 1 步・設為預設語音助理",
            "在「數位助理應用程式」選「小工具箱」。之後耳機長按左耳（語音助理）就會開啟點歌。若第一次長按出現「選擇應用程式」，請選小工具箱並按「一律」。")
        g2.add(Ui.actionRow(c, "設為手機預設語音助理", Ui.blue(c), R.drawable.ic_assistant) { Assistant.openSettings(c) }.view)

        // 點左耳三下（攔截上一首）
        val gt = Ui.group(c, col, "觸發方式・點左耳三下（攔截上一首）",
            "設定步驟：\n" +
                "1. 小米耳機 App →「耳機操作」，把左耳「點三下」設成「上一首（Previous song）」\n" +
                "2. 開啟「顯示在其他應用程式上層」，並用電腦執行一次上面的 ADB 授權指令（也可用 Shizuku 授權）\n" +
                "3. 打開上面的開關\n" +
                "只在連著藍牙耳機時攔截「上一首」，其他按鍵照常給 Spotify；長按語音助理也照樣能用。")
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
        val g3 = Ui.group(c, col, "第 2 步・建立 Spotify 個人應用（免費，一次就好）",
            "1. 用電腦或手機開啟 developer.spotify.com/dashboard，用你的 Spotify 帳號登入\n" +
                "2. 按「Create app」：名稱隨意（例如「小工具箱」），Redirect URI 貼上下面這串\n" +
                "3. API 勾選「Web API」，同意條款後儲存\n" +
                "4. 進入 Settings，複製「Client ID」貼到下方")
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
        val g4 = Ui.group(c, col, "第 3 步・連結", "Client ID 與登入資料只存在這支手機，不會上傳到任何地方。")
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
        scopeNote = Ui.text(c, "若要搜尋自己的私人歌單，請點「重新連結 Spotify」更新權限。加入待播與公開歌單現在就能用。", 13f, Ui.orange(c))
            .apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 10), Ui.dp(c, 16), Ui.dp(c, 12)); visibility = View.GONE }
        g4.card.addView(scopeNote)

        // 收音方式
        val gs = Ui.group(c, col, "收音", "開啟後可以慢慢說、中間停頓也沒關係，講「OK」才開始執行（「好」不算，「好久不見」不會被切斷）。也可以直接按畫面上的「說完了，立即執行」。最長約 45 秒。")
        val stopSw = Ui.switch(c) { on -> VoicePrefs.setStopWord(c, on) }
        Ui.setChecked(stopSw, VoicePrefs.stopWord(c))
        gs.add(Ui.row(c, R.drawable.ic_mic, Ui.orange(c), "說完 OK 才結束收音", "例：「晴天 OK」；停頓太久會自動結束", stopSw).view)

        // AI 語意辨識（選填）
        val ga = Ui.group(c, col, "AI 語意辨識（選填）",
            "關閉時用內建快速規則（不需金鑰、最快）。開啟後可以說得更隨意，例如「來點適合下雨騎車聽的歌」。AI 沒回應或出錯時會自動改用內建規則。金鑰只存在這支手機，不會上傳到其他地方。")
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

        val g5 = Ui.group(c, col, "說法範例", null)
        listOf("晴天" to "直接說歌名：加入待播序列（預設，不會馬上切歌）",
            "馬上播 晴天" to "「馬上／立刻／現在／直接 播」才會立即切歌",
            "換成運動歌單" to "先找你自己的歌單，再找公開歌單", "聽周杰倫的歌" to "播放這位歌手",
            "下一首／上一首／暫停／繼續" to "控制播放", "播放粉紅法拉利" to "「播放／我要聽／幫我放」會自動忽略，一樣加入待播")
            .forEach { (a, b) -> g5.add(Ui.row(c, null, 0, "「$a」", b).view, Ui.dp(c, 16)) }
        col.addView(Ui.text(c, "需要網路與 Spotify Premium。Spotify 沒在播放時，加入待播會改為直接播放；完全沒開時會自動開啟它再播放（鎖定中會改為請你解鎖）。", 13f, Ui.label2(c))
            .apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 20), Ui.dp(c, 16), 0) })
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
        scopeNote.visibility = if (linked && !Spotify.hasPlaylistScope(c)) View.VISIBLE else View.GONE
        refreshAi()
    }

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
