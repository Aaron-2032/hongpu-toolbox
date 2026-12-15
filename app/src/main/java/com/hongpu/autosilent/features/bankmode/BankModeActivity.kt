package com.hongpu.autosilent.features.bankmode

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

/** 銀行模式設定頁：一鍵開關、權限狀態、ADB 授權指令、加到桌面。 */
class BankModeActivity : Activity() {
    private lateinit var mainSw: Switch
    private lateinit var mainRow: Ui.Row
    private lateinit var permPill: TextView
    private lateinit var permRow: Ui.Row
    private lateinit var a11yPill: TextView
    private lateinit var adbPill: TextView
    private lateinit var devPill: TextView
    private lateinit var debugSw: Switch
    private lateinit var debugRow: Ui.Row

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.page(this, "銀行模式", subtitle = "銀行 App 說「裝置存在風險」時，一鍵暫停小工具箱的協助工具")

        val g1 = Ui.group(c, col, null, "開啟：關掉小工具箱的協助工具（LINE 抓取）與懸浮鈕，已授權時可一併關閉 USB 偵錯。關閉：全部恢復原狀。也可以從快速設定磚「銀行模式」或桌面捷徑切換。")
        mainSw = Ui.switch(c) { on -> apply(on) }
        mainRow = Ui.row(c, R.drawable.ic_bank, Ui.indigo(c), "銀行模式", null, mainSw)
        g1.add(mainRow.view)

        val g2 = Ui.group(c, col, "目前狀態", null)
        a11yPill = Ui.pill(c)
        g2.add(Ui.row(c, R.drawable.ic_touch, Ui.blue(c), "小工具箱協助工具", "LINE 抓取用的無障礙服務", a11yPill, chevron = true) {
            try { startActivity(BankMode.a11ySettingsIntent(c)) } catch (_: Exception) {}
        }.view)
        adbPill = Ui.pill(c)
        g2.add(Ui.row(c, R.drawable.ic_link, Ui.orange(c), "USB 偵錯", null, adbPill, chevron = true) { openDev() }.view)
        devPill = Ui.pill(c)
        g2.add(Ui.row(c, R.drawable.ic_apps, Ui.gray(c), "開發人員選項", null, devPill, chevron = true) { openDev() }.view)

        val g3 = Ui.group(c, col, "全自動（選用，需要電腦執行一次）",
            "授權後，關閉銀行模式時會自動把協助工具與 USB 偵錯開回來，不用自己進設定。授權只要做一次，關掉 USB 偵錯、重開機、更新 App 都還在（移除 App 才會失效）；之前的耳機點三下（媒體鍵監聽）授權也一樣不受影響。")
        permPill = Ui.pill(c)
        permRow = Ui.row(c, R.drawable.ic_lock, Ui.indigo(c), "修改系統設定權限", "WRITE_SECURE_SETTINGS", permPill)
        g3.add(permRow.view)
        g3.add(Ui.actionRow(c, "複製 ADB 授權指令", Ui.blue(c), R.drawable.ic_copy) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ADB", BankMode.ADB_GRANT))
            Ui.toast(c, "已複製：${BankMode.ADB_GRANT}")
        }.view)
        g3.add(Ui.padded(c, Ui.text(c, BankMode.ADB_GRANT, 13f, Ui.label2(c)).apply { setTextIsSelectable(true); typeface = android.graphics.Typeface.MONOSPACE }), Ui.dp(c, 16))
        debugSw = Ui.switch(c) { on -> BankMode.setAlsoTurnOffDebug(c, on) }
        debugRow = Ui.row(c, R.drawable.ic_link, Ui.orange(c), "開啟時一併關閉 USB 偵錯", "連同開發人員選項；關閉銀行模式時再開回來", debugSw)
        g3.add(debugRow.view)

        val g4 = Ui.group(c, col, "捷徑", "快速設定：下拉狀態列 → 編輯（鉛筆）→ 把「銀行模式」拖進來。桌面：長按小工具箱圖示也能看到「銀行模式」。")
        g4.add(Ui.actionRow(c, "加到桌面", Ui.blue(c), R.drawable.ic_plus) { pinShortcut() }.view)
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun apply(on: Boolean) {
        val r = if (on) BankMode.enable(this) else BankMode.disable(this)
        Ui.toast(this, r.message)
        r.openSettings?.let { try { startActivity(it) } catch (_: Exception) {} }
        // 協助工具關閉需要一點時間
        mainSw.postDelayed({ if (!isDestroyed) refresh() }, 600)
        refresh()
    }

    private fun openDev() { try { startActivity(BankMode.devSettingsIntent()) } catch (_: Exception) { Ui.toast(this, "找不到開發人員選項") } }

    private fun refresh() {
        val c = this
        val on = BankMode.isOn(c)
        Ui.setChecked(mainSw, on)
        Ui.setSubtitle(mainRow, if (on) "開啟中・用完銀行 App 記得關閉" else "關閉")
        val st = BankMode.state(c)
        val a = st.a11yEnabled || st.a11yRunning
        Ui.setPill(a11yPill, if (a) "開啟" else "關閉", if (a) (if (on) Ui.red(c) else Ui.green(c)) else Ui.gray(c))
        Ui.setPill(adbPill, if (st.adbOn) "開啟" else "關閉", if (st.adbOn) Ui.orange(c) else Ui.gray(c))
        Ui.setPill(devPill, if (st.devOptionsOn) "開啟" else "關閉", if (st.devOptionsOn) Ui.orange(c) else Ui.gray(c))
        Ui.setPill(permPill, if (st.canWriteSecure) "已授權" else "未授權", if (st.canWriteSecure) Ui.green(c) else Ui.orange(c))
        Ui.setSubtitle(permRow, if (st.canWriteSecure) "可自動關閉／恢復協助工具與 USB 偵錯" else "未授權：關閉銀行模式時要自己打開協助工具")
        Ui.setChecked(debugSw, BankMode.alsoTurnOffDebug(c))
        debugSw.isEnabled = st.canWriteSecure
        debugRow.view.alpha = if (st.canWriteSecure) 1f else 0.45f
    }

    private fun pinShortcut() {
        val sm = getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) { Ui.toast(this, "這個桌面不支援加入捷徑，請長按小工具箱圖示使用"); return }
        val info = ShortcutInfo.Builder(this, "bankmode_pin")
            .setShortLabel(getString(R.string.shortcut_bankmode)).setLongLabel(getString(R.string.shortcut_bankmode_long))
            .setIcon(Icon.createWithResource(this, R.drawable.ic_shortcut_bank))
            .setIntent(Intent(this, BankModeToggleActivity::class.java).setAction(Intent.ACTION_VIEW))
            .build()
        try { sm.requestPinShortcut(info, null) } catch (_: Exception) { Ui.toast(this, "無法加入捷徑") }
    }
}
