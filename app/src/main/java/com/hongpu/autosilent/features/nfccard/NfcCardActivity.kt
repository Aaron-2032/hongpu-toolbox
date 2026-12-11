package com.hongpu.autosilent.features.nfccard

import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

class NfcCardActivity : Activity() {
    private lateinit var nfcRow: Ui.Row
    private lateinit var nfcPill: TextView
    private lateinit var enableSwitch: Switch
    private lateinit var urlEdit: EditText
    private lateinit var urlMsg: TextView
    private lateinit var countValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.page(this, "碰一下開官網", subtitle = "對方手機一碰就開你的網址；沒有 NFC 的手機可掃 QR Code")

        col.addView(Ui.primaryButton(c, "開啟名片模式") { startActivity(Intent(c, NameCardActivity::class.java)) })

        val g0 = Ui.group(c, col, "分享", "計數只記在這支手機。")
        countValue = Ui.value(c)
        g0.add(Ui.row(c, R.drawable.ic_touch, Ui.blue(c), "已分享", null, countValue).view)
        g0.add(Ui.actionRow(c, "計數歸零", Ui.red(c), R.drawable.ic_refresh) { NfcCard.resetTaps(c); refresh() }.view)

        val g1 = Ui.group(c, col, "NFC", null)
        nfcPill = Ui.pill(c)
        nfcRow = Ui.row(c, R.drawable.ic_nfc, Ui.blue(c), "NFC 狀態", null, nfcPill, chevron = true) {
            try { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        }
        g1.add(nfcRow.view)
        enableSwitch = Ui.switch(c) { on -> NfcCard.setServiceEnabled(c, on); refresh() }
        g1.add(Ui.row(c, R.drawable.ic_link, Ui.green(c), "允許感應分享網址", null, enableSwitch).view)

        val g2 = Ui.group(c, col, "分享的網址", null)
        urlEdit = Ui.field(c, "https://").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(); setText(NfcCard.url(c))
        }
        g2.add(urlEdit, Ui.dp(c, 16))
        g2.add(Ui.actionRow(c, "儲存網址", Ui.blue(c)) {
            val u = urlEdit.text.toString().trim()
            val err = NfcCard.validate(u)
            if (err != null) { urlMsg.text = err; urlMsg.setTextColor(Ui.red(c)) }
            else { NfcCard.setUrl(c, u); urlMsg.text = "已儲存"; urlMsg.setTextColor(Ui.green(c)) }
        }.view, Ui.dp(c, 16))
        g2.add(Ui.actionRow(c, "恢復預設（${NfcCard.DEFAULT_URL.removePrefix("https://")}）", Ui.blue(c)) {
            NfcCard.setUrl(c, NfcCard.DEFAULT_URL); urlEdit.setText(NfcCard.DEFAULT_URL)
            urlMsg.text = "已恢復預設"; urlMsg.setTextColor(Ui.green(c))
        }.view, Ui.dp(c, 16))
        urlMsg = g2.footerView ?: Ui.text(c, "", 13f, Ui.label2(c)).apply {
            setPadding(Ui.dp(c, 16), Ui.dp(c, 7), Ui.dp(c, 16), 0); col.addView(this)
        }

        val g3 = Ui.group(c, col, "快速開啟",
            "也可以在快速設定面板加入「名片模式」方塊（鎖定畫面也能一鍵打開），或長按 App 圖示。")
        g3.add(Ui.row(c, R.drawable.ic_plus, Ui.indigo(c), "在桌面加上「名片模式」捷徑", chevron = true) { pinShortcut() }.view)

        val g4 = Ui.group(c, col, "使用方式", null)
        listOf(
            "保持螢幕亮起並解鎖（名片模式會自動保持亮著）",
            "讓對方手機背面碰你手機背面中間，停 1～2 秒",
            "iPhone 會跳出通知，點一下即可開啟；Android 直接開瀏覽器",
            "讀不到時，請對方用相機掃 QR Code",
        ).forEachIndexed { i, s -> g4.add(Ui.row(c, null, 0, "${i + 1}. $s").also { it.title.textSize = 15f }.view, Ui.dp(c, 16)) }
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val c = this
        Ui.setChecked(enableSwitch, NfcCard.isServiceEnabled(c))
        countValue.text = "${NfcCard.taps(c)} 次"
        val a = NfcCard.adapter(c)
        when {
            a == null -> { Ui.setPill(nfcPill, "不支援", Ui.red(c)); Ui.setSubtitle(nfcRow, "只能用 QR Code") }
            !NfcCard.hasHce(c) -> { Ui.setPill(nfcPill, "不支援", Ui.red(c)); Ui.setSubtitle(nfcRow, "不支援模擬卡片，只能用 QR Code") }
            !a.isEnabled -> { Ui.setPill(nfcPill, "已關閉", Ui.orange(c)); Ui.setSubtitle(nfcRow, "點此開啟 NFC") }
            else -> { Ui.setPill(nfcPill, "已開啟", Ui.green(c)); Ui.setSubtitle(nfcRow, null) }
        }
        enableSwitch.isEnabled = a != null && NfcCard.hasHce(c)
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
