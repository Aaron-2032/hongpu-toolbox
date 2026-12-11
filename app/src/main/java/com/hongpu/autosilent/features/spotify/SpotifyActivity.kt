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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.page(this, "耳機語音切歌", subtitle = "長按左耳機，說出歌名，Spotify 立刻播放")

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

        val g5 = Ui.group(c, col, "說法範例", null)
        listOf("晴天" to "直接說歌名", "周杰倫 晴天" to "歌手＋歌名更準", "播放粉紅法拉利" to "「播放／我要聽／幫我放」會自動忽略", "play Shape of You" to "英文也可以")
            .forEach { (a, b) -> g5.add(Ui.row(c, null, 0, "「$a」", b).view, Ui.dp(c, 16)) }
        col.addView(Ui.text(c, "需要網路與 Spotify Premium。Spotify 完全沒開時會自動開啟它再播放（鎖定中會改為請你解鎖）。", 13f, Ui.label2(c))
            .apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 20), Ui.dp(c, 16), 0) })
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val c = this
        val isAssist = Assistant.isDefault(c)
        Ui.setPill(assistPill, if (isAssist) "已設定" else "未設定", if (isAssist) Ui.green(c) else Ui.orange(c))
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        Ui.setPill(micPill, if (mic) "已允許" else "允許", if (mic) Ui.green(c) else Ui.orange(c))
        Ui.setSubtitle(engineRow, Recognizers.describe(c), if (Recognizers.ranked(c).isEmpty()) Ui.red(c) else null)
        val linked = Spotify.isLinked(c)
        Ui.setPill(linkPill, if (linked) "已連結" else "未連結", if (linked) Ui.green(c) else Ui.gray(c))
        unlinkRow.view.visibility = if (linked) View.VISIBLE else View.GONE
        loginRow.title.text = if (linked) "重新登入 Spotify" else "登入並連結 Spotify"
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
