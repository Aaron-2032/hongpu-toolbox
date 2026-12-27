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

/** 「小工具總開關」設定頁：手動一鍵開關、指定 App 自動暫停與恢復、權限狀態、ADB 授權、加到桌面。 */
class BankModeActivity : Activity() {
    private lateinit var mainSw: Switch
    private lateinit var mainRow: Ui.Row
    private lateinit var autoSw: Switch
    private lateinit var usagePill: TextView
    private lateinit var usageRow: Ui.Row
    private lateinit var listRow: Ui.Row
    private lateinit var listCount: TextView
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
        val col = Ui.page(this, "小工具總開關", subtitle = "一鍵或自動暫停協助工具與偵錯")

        // 1. 總開關
        val g1 = Ui.group(
            c, col, "總開關",
            info = "• 【開啟】（平常）：小工具正常運作，協助工具與懸浮鈕開著。\n" +
                "• 【關閉（暫停中）】：暫停小工具箱的協助工具與懸浮鈕；已授權時一併關閉 USB 偵錯。\n" +
                "• 用完切回「開啟」即自動恢復。\n" +
                "• 手動暫停不會被自動恢復蓋掉。",
        )
        mainSw = Ui.switch(c) { on -> apply(on) }
        mainRow = Ui.row(c, R.drawable.ic_bank, Ui.indigo(c), "小工具總開關", null, mainSw)
        g1.add(mainRow.view)

        // 2. 自動暫停與恢復
        val gAuto = Ui.group(
            c, col, "自動暫停與恢復",
            info = "• 開啟名單內的金融／支付等指定 App 時，立刻自動暫停總開關。\n" +
                "• 離開名單內 App 達緩衝秒數後自動恢復，不用自己記得切回來。\n" +
                "• 緩衝時間內短暫切去簡訊看驗證碼再切回，會重新倒數不提前恢復。\n" +
                "• 自動恢復需開啟「使用狀況存取權限」；名單僅存於本機。",
        )
        autoSw = Ui.switch(c) { on ->
            BankMode.setAutoPauseEnabled(c, on)
            if (on && !BankMode.hasUsageAccess(c)) {
                Ui.toast(c, "建議開啟「使用狀況存取權限」以支援離開後自動恢復")
            }
            refresh()
        }
        gAuto.add(Ui.row(c, R.drawable.ic_refresh, Ui.green(c), "開啟指定 App 時自動暫停", null, autoSw).view)

        usagePill = Ui.pill(c)
        usageRow = Ui.row(c, R.drawable.ic_apps, Ui.blue(c), "使用狀況存取權限", null, usagePill, chevron = true) {
            try { startActivity(BankMode.usageAccessSettingsIntent()) } catch (_: Exception) {}
        }
        gAuto.add(usageRow.view)

        val delayOpts = AutoPauseConfig.DELAY_OPTIONS.map { it to "${it}秒" }
        val delaySeg = Ui.segmented(c, delayOpts, BankMode.resumeDelaySeconds(c)) { sec ->
            BankMode.setResumeDelaySeconds(c, sec)
        }
        gAuto.add(Ui.row(c, null, 0, "離開緩衝時間").view, Ui.dp(c, 16))
        gAuto.add(Ui.padded(c, delaySeg, h = 12, vert = 8), inset = 0)

        listCount = Ui.value(c)
        listRow = Ui.row(c, R.drawable.ic_touch, Ui.orange(c), "自動暫停名單", null, listCount, chevron = true) {
            startActivity(Intent(c, AutoPausePickerActivity::class.java))
        }
        gAuto.add(listRow.view)

        // 3. 目前狀態
        val g2 = Ui.group(
            c, col, "目前狀態",
            info = "• 顯示小工具箱協助工具、USB 偵錯與開發人員選項的即時狀態。\n" +
                "• 開發人員選項不會被自動更動，平常建議保持關閉。",
        )
        a11yPill = Ui.pill(c)
        g2.add(Ui.row(c, R.drawable.ic_touch, Ui.blue(c), "小工具箱協助工具", null, a11yPill, chevron = true) {
            try { startActivity(BankMode.a11ySettingsIntent(c)) } catch (_: Exception) {}
        }.view)
        adbPill = Ui.pill(c)
        g2.add(Ui.row(c, R.drawable.ic_link, Ui.orange(c), "USB 偵錯", null, adbPill, chevron = true) { openDev() }.view)
        devPill = Ui.pill(c)
        g2.add(Ui.row(c, R.drawable.ic_apps, Ui.gray(c), "開發人員選項", null, devPill, chevron = true) { openDev() }.view)

        // 4. 全自動授權（ADB 一次性）
        val g3 = Ui.group(
            c, col, "全自動權限（選用）",
            info = "• 透過電腦 ADB 授權一次後，暫停與恢復會自動開關協助工具與 USB 偵錯。\n" +
                "• 授權在關閉 USB 偵錯、重開機與更新 App 後皆保留（移除 App 才失效）。",
        )
        permPill = Ui.pill(c)
        permRow = Ui.row(c, R.drawable.ic_lock, Ui.indigo(c), "修改系統設定權限", "WRITE_SECURE_SETTINGS", permPill)
        g3.add(permRow.view)
        g3.add(Ui.actionRow(c, "複製 ADB 授權指令", Ui.blue(c), R.drawable.ic_copy) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ADB", BankMode.ADB_GRANT))
            Ui.toast(c, "已複製：${BankMode.ADB_GRANT}")
        }.view)
        g3.add(Ui.padded(c, Ui.text(c, BankMode.ADB_GRANT, 12.5f, Ui.label2(c)).apply {
            setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE
        }), Ui.dp(c, 16))
        debugSw = Ui.switch(c) { on -> BankMode.setAlsoTurnOffDebug(c, on) }
        debugRow = Ui.row(c, R.drawable.ic_link, Ui.orange(c), "暫停時關閉 USB 偵錯", null, debugSw)
        g3.add(debugRow.view)

        // 5. 捷徑
        val g4 = Ui.group(
            c, col, "捷徑",
            info = "• 快速設定：下拉狀態列 → 編輯 → 拖入「小工具總開關」（亮起＝運作中，暗掉＝已暫停）。\n" +
                "• 桌面：可點下方加入桌面捷徑，或長按小工具箱圖示快速切換。",
        )
        g4.add(Ui.actionRow(c, "加到桌面", Ui.blue(c), R.drawable.ic_plus) { pinShortcut() }.view)
    }

    override fun onResume() {
        super.onResume()
        BankModeAutoWatcher.ensureWatching(this)
        refresh()
    }

    private fun apply(on: Boolean) {
        val r = if (on) BankMode.disable(this) else BankMode.enable(this)
        Ui.toast(this, r.message)
        r.openSettings?.let { try { startActivity(it) } catch (_: Exception) {} }
        mainSw.postDelayed({ if (!isDestroyed) refresh() }, 600)
        refresh()
    }

    private fun openDev() {
        if (!BankModePlanner.canOpenDevSettings(BankMode.devOn(this))) { Ui.toast(this, BankModePlanner.DEV_OFF_HINT); return }
        try { startActivity(BankMode.devSettingsIntent()) } catch (_: Exception) { Ui.toast(this, BankModePlanner.DEV_OFF_HINT) }
    }

    private fun refresh() {
        val c = this
        val paused = BankMode.isOn(c)
        val autoPaused = BankMode.isAutoPaused(c)
        Ui.setChecked(mainSw, !paused)
        Ui.setSubtitle(
            mainRow,
            when {
                autoPaused -> "自動暫停中・離開後恢復"
                paused -> "已手動暫停"
                else -> "運作中"
            },
        )
        if (paused && BankMode.legacyDevOff(c) && !BankMode.devOn(c)) {
            Ui.setSubtitle(mainRow, "已暫停・開發人員選項需手動重開")
        }

        Ui.setChecked(autoSw, BankMode.autoPauseEnabled(c))
        val usageOk = BankMode.hasUsageAccess(c)
        Ui.setPill(usagePill, if (usageOk) "已允許" else "未允許", if (usageOk) Ui.green(c) else Ui.orange(c))
        Ui.setSubtitle(usageRow, if (usageOk) "支援離開後自動恢復" else "點此開啟")

        val cnt = BankMode.autoPausePackages(c).size
        listCount.text = if (cnt == 0) "尚未選擇" else "已選 $cnt 個"
        Ui.setSubtitle(listRow, if (cnt == 0) "點此勾選金融／支付等 App" else "共 $cnt 個指定 App")

        val st = BankMode.state(c)
        val a = st.a11yEnabled || st.a11yRunning
        Ui.setPill(a11yPill, if (a) "開啟" else "關閉", if (a) (if (paused) Ui.red(c) else Ui.green(c)) else Ui.gray(c))
        Ui.setPill(adbPill, if (st.adbOn) "開啟" else "關閉", if (st.adbOn) Ui.orange(c) else Ui.gray(c))
        Ui.setPill(devPill, if (st.devOptionsOn) "開啟" else "關閉", if (st.devOptionsOn) Ui.orange(c) else Ui.gray(c))
        Ui.setPill(permPill, if (st.canWriteSecure) "已授權" else "未授權", if (st.canWriteSecure) Ui.green(c) else Ui.orange(c))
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
