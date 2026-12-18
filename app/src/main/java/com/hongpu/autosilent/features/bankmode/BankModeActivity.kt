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

/** 「小工具總開關」設定頁：一鍵開關、權限狀態、ADB 授權指令、加到桌面。 */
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
        val col = Ui.page(this, "小工具總開關", subtitle = "銀行、支付等 App 提示「裝置存在風險」時，一鍵暫停小工具箱的協助工具與 USB 偵錯")

        val g1 = Ui.group(c, col, null, "【開啟】（平常）：小工具正常運作，協助工具和懸浮鈕開著。\n【關閉（暫停中）】：要開銀行、支付等會擋的 App 前，切成關閉 → 暫停小工具箱的協助工具和懸浮鈕；已授權時也會關閉 USB 偵錯。\n用完再切回「開啟」，就會自動恢復。\n快速設定磚「小工具總開關」或桌面捷徑也可以一鍵切換。")
        mainSw = Ui.switch(c) { on -> apply(on) }
        mainRow = Ui.row(c, R.drawable.ic_bank, Ui.indigo(c), "小工具總開關", null, mainSw)
        g1.add(mainRow.view)

        val g2 = Ui.group(c, col, "目前狀態", null)
        a11yPill = Ui.pill(c)
        g2.add(Ui.row(c, R.drawable.ic_touch, Ui.blue(c), "小工具箱協助工具", "LINE 抓取用的無障礙服務", a11yPill, chevron = true) {
            try { startActivity(BankMode.a11ySettingsIntent(c)) } catch (_: Exception) {}
        }.view)
        adbPill = Ui.pill(c)
        g2.add(Ui.row(c, R.drawable.ic_link, Ui.orange(c), "USB 偵錯", null, adbPill, chevron = true) { openDev() }.view)
        devPill = Ui.pill(c)
        g2.add(Ui.row(c, R.drawable.ic_apps, Ui.gray(c), "開發人員選項", "不會被動到；平常建議保持關閉，不影響小工具箱或耳機功能", devPill, chevron = true) { openDev() }.view)

        val g3 = Ui.group(c, col, "全自動（選用，需要電腦執行一次）",
            "授權後，暫停時會自動關閉協助工具和 USB 偵錯，切回開啟時自動恢復，不用自己進設定。授權只要做一次，關掉 USB 偵錯、重開機、更新 App 都還在（移除 App 才會失效）；之前的耳機點三下（媒體鍵監聽）授權也一樣不受影響。")
        permPill = Ui.pill(c)
        permRow = Ui.row(c, R.drawable.ic_lock, Ui.indigo(c), "修改系統設定權限", "WRITE_SECURE_SETTINGS", permPill)
        g3.add(permRow.view)
        g3.add(Ui.actionRow(c, "複製 ADB 授權指令", Ui.blue(c), R.drawable.ic_copy) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ADB", BankMode.ADB_GRANT))
            Ui.toast(c, "已複製：${BankMode.ADB_GRANT}")
        }.view)
        g3.add(Ui.padded(c, Ui.text(c, BankMode.ADB_GRANT, 13f, Ui.label2(c)).apply { setTextIsSelectable(true); typeface = android.graphics.Typeface.MONOSPACE }), Ui.dp(c, 16))
        debugSw = Ui.switch(c) { on -> BankMode.setAlsoTurnOffDebug(c, on) }
        debugRow = Ui.row(c, R.drawable.ic_link, Ui.orange(c), "暫停時一併關閉 USB 偵錯", "切回開啟時會自動恢復；開發人員選項不會動", debugSw)
        g3.add(debugRow.view)

        val g4 = Ui.group(c, col, "捷徑", "快速設定：下拉狀態列 → 編輯（鉛筆）→ 把「小工具總開關」拖進來（亮起＝運作中，暗掉＝已暫停）。桌面：長按小工具箱圖示也能看到「小工具總開關」。")
        g4.add(Ui.actionRow(c, "加到桌面", Ui.blue(c), R.drawable.ic_plus) { pinShortcut() }.view)
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun apply(on: Boolean) {
        // 開關方向：總開關「開啟」＝小工具運作中；「關閉」＝暫停
        val r = if (on) BankMode.disable(this) else BankMode.enable(this)
        Ui.toast(this, r.message)
        r.openSettings?.let { try { startActivity(it) } catch (_: Exception) {} }
        // 協助工具關閉需要一點時間
        mainSw.postDelayed({ if (!isDestroyed) refresh() }, 600)
        refresh()
    }

    private fun openDev() {
        // 開發人員選項關著時，三星會跳英文「Turn on Developer options first.」：改用中文說明
        if (!BankModePlanner.canOpenDevSettings(BankMode.devOn(this))) { Ui.toast(this, BankModePlanner.DEV_OFF_HINT); return }
        try { startActivity(BankMode.devSettingsIntent()) } catch (_: Exception) { Ui.toast(this, BankModePlanner.DEV_OFF_HINT) }
    }

    private fun refresh() {
        val c = this
        val paused = BankMode.isOn(c)
        Ui.setChecked(mainSw, !paused)
        Ui.setSubtitle(mainRow, if (paused) "已暫停：現在可以開銀行、支付等 App。用完後切回開啟，原本功能會恢復" else "開啟：小工具正常運作中。要用銀行、支付等 App 前切成關閉")
        if (paused && BankMode.legacyDevOff(c) && !BankMode.devOn(c))
            Ui.setSubtitle(mainRow, "已暫停。舊版曾關閉開發人員選項，需要時請自己開回來：" + BankModePlanner.DEV_OFF_HINT.substringAfter("如需開啟，"))
        val st = BankMode.state(c)
        val a = st.a11yEnabled || st.a11yRunning
        Ui.setPill(a11yPill, if (a) "開啟" else "關閉", if (a) (if (paused) Ui.red(c) else Ui.green(c)) else Ui.gray(c))
        Ui.setPill(adbPill, if (st.adbOn) "開啟" else "關閉", if (st.adbOn) Ui.orange(c) else Ui.gray(c))
        Ui.setPill(devPill, if (st.devOptionsOn) "開啟" else "關閉", if (st.devOptionsOn) Ui.orange(c) else Ui.gray(c))
        Ui.setPill(permPill, if (st.canWriteSecure) "已授權" else "未授權", if (st.canWriteSecure) Ui.green(c) else Ui.orange(c))
        Ui.setSubtitle(permRow, if (st.canWriteSecure) "已授權：暫停時自動關閉、恢復時自動打開協助工具和 USB 偵錯" else "未授權：切回開啟時，要自己把小工具箱的協助工具打開")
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
