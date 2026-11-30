package com.hongpu.autosilent.features.nfccard

import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

class NfcCardActivity : Activity() {
    private lateinit var nfcText: TextView
    private lateinit var nfcBtn: Button
    private lateinit var enableSwitch: Switch
    private lateinit var urlEdit: EditText
    private lateinit var urlMsg: TextView
    private lateinit var countText: TextView
    private var updating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.column(c)
        col.addView(Ui.header(c, "📲 碰一下開官網"))
        col.addView(Ui.hint(c, "把手機變成 NFC 名片：對方手機一碰，就會跳出你的網址。沒有 NFC 的手機可以掃 QR Code。"))

        col.addView(Ui.button(c, "🪪 開啟名片模式（全螢幕）") { startActivity(Intent(c, NameCardActivity::class.java)) }.apply {
            textSize = 20f; minHeight = Ui.dp(c, 72)
        })
        countText = Ui.body(c); col.addView(countText)
        col.addView(Ui.button(c, "計數歸零") { NfcCard.resetTaps(c); refresh() })

        col.addView(Ui.section(c, "NFC 狀態"))
        nfcText = Ui.body(c); col.addView(nfcText)
        nfcBtn = Ui.button(c, "開啟 NFC 設定") {
            try { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        }
        col.addView(nfcBtn)
        enableSwitch = Switch(c).apply {
            text = "允許感應分享網址"; textSize = 16f
            setOnCheckedChangeListener { _, on ->
                if (updating) return@setOnCheckedChangeListener
                NfcCard.setServiceEnabled(c, on); refresh()
            }
        }
        col.addView(enableSwitch)

        col.addView(Ui.section(c, "分享的網址"))
        urlEdit = EditText(c).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(); setText(NfcCard.url(c))
        }
        col.addView(urlEdit)
        urlMsg = Ui.body(c).apply { textSize = 14f }; col.addView(urlMsg)
        col.addView(Ui.button(c, "儲存網址") {
            val u = urlEdit.text.toString().trim()
            val err = NfcCard.validate(u)
            if (err != null) { urlMsg.text = "❌ $err"; urlMsg.setTextColor(Ui.RED) }
            else { NfcCard.setUrl(c, u); urlMsg.text = "✅ 已儲存"; urlMsg.setTextColor(Ui.GREEN) }
        })
        col.addView(Ui.button(c, "恢復預設（${NfcCard.DEFAULT_URL.removePrefix("https://")}）") {
            NfcCard.setUrl(c, NfcCard.DEFAULT_URL); urlEdit.setText(NfcCard.DEFAULT_URL)
            urlMsg.text = "✅ 已恢復預設"; urlMsg.setTextColor(Ui.GREEN)
        })

        col.addView(Ui.section(c, "快速開啟"))
        col.addView(Ui.button(c, "📌 在桌面加上「名片模式」捷徑") { pinShortcut() })
        col.addView(Ui.hint(c, "也可以：下拉通知列 → 快速設定的「編輯（鉛筆）」→ 把「名片模式」方塊拖進來，鎖定畫面時也能一鍵打開。長按 App 圖示也有「名片模式」。"))

        col.addView(Ui.section(c, "使用方式"))
        col.addView(Ui.body(c, "1. 保持螢幕亮起並解鎖（名片模式會自動保持亮著）\n2. 讓對方手機背面碰你手機背面中間，停 1～2 秒\n3. iPhone 會跳出通知，請對方點一下即可開啟；Android 會直接開啟瀏覽器\n4. 讀不到時，請對方用相機掃畫面上的 QR Code").apply { textSize = 15f })

        setContentView(ScrollView(c).apply { addView(col) })
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val c = this
        updating = true
        enableSwitch.isChecked = NfcCard.isServiceEnabled(c)
        updating = false
        countText.text = "已分享 ${NfcCard.taps(c)} 次（只記在這支手機）"
        val a = NfcCard.adapter(c)
        when {
            a == null -> { nfcText.text = "❌ 這支手機不支援 NFC（只能用 QR Code）"; nfcText.setTextColor(Ui.RED); nfcBtn.visibility = View.GONE }
            !NfcCard.hasHce(c) -> { nfcText.text = "❌ 這支手機不支援 NFC 模擬卡片（只能用 QR Code）"; nfcText.setTextColor(Ui.RED); nfcBtn.visibility = View.GONE }
            !a.isEnabled -> { nfcText.text = "⚠️ NFC 已關閉，請點下方按鈕開啟"; nfcText.setTextColor(Ui.ORANGE); nfcBtn.visibility = View.VISIBLE }
            else -> { nfcText.text = "✅ NFC 已開啟"; nfcText.setTextColor(Ui.GREEN); nfcBtn.visibility = View.GONE }
        }
    }

    private fun pinShortcut() {
        val sm = getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) { Ui.toast(this, "這個桌面不支援新增捷徑，請改用長按 App 圖示"); return }
        val info = ShortcutInfo.Builder(this, "namecard_pin")
            .setShortLabel("名片模式")
            .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(Intent(this, NameCardActivity::class.java).setAction(Intent.ACTION_VIEW))
            .build()
        sm.requestPinShortcut(info, null)
    }
}
