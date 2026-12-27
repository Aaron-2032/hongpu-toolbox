package com.hongpu.autosilent.features.autosilent

import android.app.Activity
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AutoSilentActivity : Activity() {
    private lateinit var ringerRow: Ui.Row
    private lateinit var ringerValue: TextView
    private lateinit var quietRow: Ui.Row
    private lateinit var quietPill: TextView
    private lateinit var nextRow: Ui.Row
    private lateinit var enableSwitch: Switch
    private lateinit var restoreSwitch: Switch
    private lateinit var silentRow: Ui.Row
    private lateinit var silentValue: TextView
    private lateinit var ringRow: Ui.Row
    private lateinit var ringValue: TextView
    private lateinit var btSwitch: Switch
    private lateinit var btRow: Ui.Row
    private lateinit var btValue: TextView
    private lateinit var btPermRow: Ui.Row
    private lateinit var btPermPill: TextView
    private lateinit var permPill: TextView
    private lateinit var exactRow: Ui.Row
    private lateinit var exactPill: TextView
    private lateinit var batteryPill: TextView
    private lateinit var lastText: TextView
    private var askedBt = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.page(this, "自動靜音", subtitle = "定時切換鈴聲，不開勿擾")

        // 目前狀態
        val gs = Ui.group(c, col, "目前狀態", null)
        ringerValue = Ui.value(c)
        ringerRow = Ui.row(c, R.drawable.ic_bell, Ui.blue(c), "鈴聲模式", null, ringerValue); gs.add(ringerRow.view)
        quietPill = Ui.pill(c)
        quietRow = Ui.row(c, R.drawable.ic_moon, Ui.indigo(c), "靜音期間", null, quietPill); gs.add(quietRow.view)
        nextRow = Ui.row(c, R.drawable.ic_alarm, Ui.orange(c), "下次排程", null); gs.add(nextRow.view)

        // 排程
        val g1 = Ui.group(c, col, "排程", info = "• 僅切換鈴聲模式，不開啟勿擾；鬧鐘照常會響。\n• 週六、週日早上不自動恢復響鈴。")
        enableSwitch = Ui.switch(c) { on ->
            AutoSilentPrefs.setEnabled(c, on); AutoSilent.scheduleAll(c)
            if (on) AutoSilent.reconcile(c)
            refresh()
        }
        g1.add(Ui.row(c, R.drawable.ic_bell_off, Ui.indigo(c), "每日自動靜音", null, enableSwitch).view)
        silentValue = Ui.value(c)
        silentRow = Ui.row(c, R.drawable.ic_moon, Ui.indigo(c), "靜音時間", null, silentValue, chevron = true) {
            pick(AutoSilentPrefs.silentHour(c), AutoSilentPrefs.silentMinute(c)) { h, m -> AutoSilentPrefs.setSilentTime(c, h, m) }
        }
        g1.add(silentRow.view)
        restoreSwitch = Ui.switch(c) { on -> AutoSilentPrefs.setRestoreEnabled(c, on); AutoSilent.scheduleAll(c); refresh() }
        g1.add(Ui.row(c, R.drawable.ic_sun, Ui.orange(c), "平日早上恢復響鈴", "週一至週五", restoreSwitch).view)
        ringValue = Ui.value(c)
        ringRow = Ui.row(c, R.drawable.ic_alarm, Ui.orange(c), "恢復時間", null, ringValue, chevron = true) {
            pick(AutoSilentPrefs.ringHour(c), AutoSilentPrefs.ringMinute(c)) { h, m -> AutoSilentPrefs.setRingTime(c, h, m) }
        }
        g1.add(ringRow.view)

        // 藍牙耳機
        val g2 = Ui.group(c, col, "藍牙耳機", info = "• 靜音期間戴上藍牙耳機就切回一般鈴聲，斷線再回到靜音。\n• 手錶、手環不會觸發；平日早上恢復響鈴後不再作用。")
        btSwitch = Ui.switch(c) { on ->
            AutoSilentPrefs.setBtOverride(c, on)
            if (on) { AutoSilent.reconcile(c); askBtPermission() }
            refresh()
        }
        g2.add(Ui.row(c, R.drawable.ic_headset, Ui.green(c), "連線時恢復鈴聲", null, btSwitch).view)
        btValue = Ui.value(c)
        btRow = Ui.row(c, R.drawable.ic_bluetooth, Ui.blue(c), "耳機", null, btValue); g2.add(btRow.view)
        btPermPill = Ui.pill(c)
        btPermRow = Ui.row(c, R.drawable.ic_lock, Ui.orange(c), "附近的裝置權限", "點此允許", btPermPill, chevron = true) { askBtPermission(true) }
        g2.add(btPermRow.view)

        // 權限
        val g3 = Ui.group(c, col, "權限", info = "• 「靜音權限」在系統裡叫「勿擾存取權」，本 App 只用它切靜音，不會開啟勿擾。\n• 精準鬧鐘與不受限制背景執行可確保排程準時觸發。")
        permPill = Ui.pill(c)
        g3.add(Ui.row(c, R.drawable.ic_bell_off, Ui.red(c), "靜音權限", null, permPill, chevron = true) {
            safeStart(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }.view)
        exactPill = Ui.pill(c)
        exactRow = Ui.row(c, R.drawable.ic_alarm, Ui.orange(c), "精準鬧鐘", null, exactPill, chevron = true) {
            if (Build.VERSION.SDK_INT >= 31) safeStart(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
        g3.add(exactRow.view)
        batteryPill = Ui.pill(c)
        g3.add(Ui.row(c, R.drawable.ic_battery, Ui.green(c), "背景執行", null, batteryPill, chevron = true) {
            @Suppress("BatteryLife")
            val ok = safeStart(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")), true)
            if (!ok) safeStart(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.view)

        // 測試
        val g4 = Ui.group(c, col, "測試", null)
        g4.add(Ui.actionRow(c, "立即靜音", Ui.blue(c), R.drawable.ic_bell_off) { Ui.toast(c, AutoSilent.goSilent(c)); refresh() }.view)
        g4.add(Ui.actionRow(c, "立即恢復響鈴", Ui.blue(c), R.drawable.ic_bell) { Ui.toast(c, AutoSilent.goNormal(c)); refresh() }.view)
        lastText = g4.footerView ?: Ui.text(c, "", 13f, Ui.label2(c)).apply {
            setPadding(Ui.dp(c, 16), Ui.dp(c, 7), Ui.dp(c, 16), 0); col.addView(this)
        }

        // 第一次進來：通知與「附近的裝置」一次問完（Android 同時只能跳一個詢問）
        val need = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) need += android.Manifest.permission.POST_NOTIFICATIONS
        if (AutoSilentPrefs.btOverride(c) && !BtAudio.hasPermission(c)) need += android.Manifest.permission.BLUETOOTH_CONNECT
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    private fun askBtPermission(fromButton: Boolean = false) {
        if (BtAudio.hasPermission(this)) return
        // 若被拒絕兩次，系統不會再跳詢問，改帶使用者去 App 權限頁
        if (fromButton && askedBt && !shouldShowRequestPermissionRationale(android.Manifest.permission.BLUETOOTH_CONNECT)) {
            safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            return
        }
        askedBt = true
        requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 2)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (BtAudio.hasPermission(this)) AutoSilent.reconcile(this)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        AutoSilent.scheduleAll(this) // 從設定頁回來時權限可能改變
        AutoSilent.reconcile(this)   // 對齊現況：晚上才更新／開啟時也能認出靜音期間
        refresh()
    }

    private fun t(h: Int, m: Int) = String.format(Locale.TAIWAN, "%02d:%02d", h, m)
    private fun fmt(ms: Long) = SimpleDateFormat("M/d（E）HH:mm", Locale.TAIWAN).format(Date(ms))

    private fun refresh() {
        val c = this
        val on = AutoSilentPrefs.enabled(c)
        Ui.setChecked(enableSwitch, on)
        Ui.setChecked(restoreSwitch, AutoSilentPrefs.restoreEnabled(c))
        Ui.setChecked(btSwitch, AutoSilentPrefs.btOverride(c))
        restoreSwitch.isEnabled = on; btSwitch.isEnabled = on
        silentRow.view.isEnabled = on; silentRow.view.alpha = if (on) 1f else 0.4f
        val ringOn = on && AutoSilentPrefs.restoreEnabled(c)
        ringRow.view.isEnabled = ringOn; ringRow.view.alpha = if (ringOn) 1f else 0.4f
        silentValue.text = t(AutoSilentPrefs.silentHour(c), AutoSilentPrefs.silentMinute(c))
        ringValue.text = t(AutoSilentPrefs.ringHour(c), AutoSilentPrefs.ringMinute(c))

        // 狀態
        ringerValue.text = AutoSilent.ringerName(AutoSilent.currentRinger(c))
        Ui.setSubtitle(ringerRow, if (AutoSilent.dndActive(c)) "系統同步顯示勿擾" else null)
        val q = AutoSilent.isQuietNow(c)
        val btNow = BtAudio.connected(c)
        val tc = AutoSilent.timeCtx(c)
        val window = "${t(AutoSilentPrefs.silentHour(c), AutoSilentPrefs.silentMinute(c))}–${t(AutoSilentPrefs.ringHour(c), AutoSilentPrefs.ringMinute(c))}"
        when {
            !on -> { Ui.setPill(quietPill, "未啟用", Ui.gray(c)); Ui.setSubtitle(quietRow, null) }
            !q -> { Ui.setPill(quietPill, "未進行", Ui.gray(c)); Ui.setSubtitle(quietRow, "未在時段內") }
            btNow && AutoSilentPrefs.btOverride(c) -> { Ui.setPill(quietPill, "進行中", Ui.indigo(c)); Ui.setSubtitle(quietRow, "耳機連線中，暫時響鈴") }
            tc.inWindow -> { Ui.setPill(quietPill, "進行中", Ui.indigo(c)); Ui.setSubtitle(quietRow, window) }
            else -> { Ui.setPill(quietPill, "進行中", Ui.indigo(c)); Ui.setSubtitle(quietRow, "延續中") }
        }
        nextRow.view.visibility = if (on) View.VISIBLE else View.GONE
        Ui.setSubtitle(nextRow, buildString {
            append("靜音 ${fmt(AutoSilentPrefs.next(c, "silent"))}")
            val r = AutoSilentPrefs.next(c, "ring")
            if (r > 0) append("\n恢復 ${fmt(r)}")
            if (!AutoSilentPrefs.exact(c)) append("\n非精準排程，可能延遲幾分鐘")
        })

        // 藍牙
        val names = BtAudio.names(c)
        btValue.text = if (btNow) (names.firstOrNull() ?: "已連線") else "未連線"
        btValue.setTextColor(if (btNow) Ui.green(c) else Ui.label2(c))
        val btOk = BtAudio.hasPermission(c)
        btPermRow.view.visibility = if (on && AutoSilentPrefs.btOverride(c) && !btOk) View.VISIBLE else View.GONE
        Ui.setPill(btPermPill, "允許", Ui.orange(c))

        // 權限
        val perm = AutoSilent.hasPolicyAccess(c)
        Ui.setPill(permPill, if (perm) "已允許" else "未允許", if (perm) Ui.green(c) else Ui.orange(c))
        val exact = AutoSilent.canExact(c)
        exactRow.view.visibility = if (Build.VERSION.SDK_INT >= 31) View.VISIBLE else View.GONE
        Ui.setPill(exactPill, if (exact) "可使用" else "未允許", if (exact) Ui.green(c) else Ui.orange(c))
        val ign = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        Ui.setPill(batteryPill, if (ign) "不受限制" else "受限制", if (ign) Ui.green(c) else Ui.orange(c))

        lastText.text = "上次執行：" + (AutoSilentPrefs.lastRun(c) ?: "尚無紀錄")
    }

    private fun pick(h: Int, m: Int, save: (Int, Int) -> Unit) {
        TimePickerDialog(this, { _, nh, nm ->
            save(nh, nm); AutoSilent.scheduleAll(this); AutoSilent.reconcile(this); refresh()
            Ui.toast(this, "已設定為 ${t(nh, nm)}")
        }, h, m, true).show()
    }

    private fun safeStart(i: Intent, quiet: Boolean = false): Boolean = try {
        startActivity(i); true
    } catch (e: Exception) {
        if (!quiet) Ui.toast(this, "這支手機找不到對應的設定頁，請到「設定」手動尋找")
        false
    }
}
