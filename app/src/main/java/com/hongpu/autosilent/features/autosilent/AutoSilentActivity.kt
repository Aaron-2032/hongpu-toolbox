package com.hongpu.autosilent.features.autosilent

import android.app.Activity
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.core.Ui
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AutoSilentActivity : Activity() {
    private lateinit var statusText: TextView
    private lateinit var nextText: TextView
    private lateinit var lastText: TextView
    private lateinit var enableSwitch: Switch
    private lateinit var restoreSwitch: Switch
    private lateinit var silentTimeBtn: Button
    private lateinit var ringTimeBtn: Button
    private lateinit var permText: TextView
    private lateinit var permBtn: Button
    private lateinit var exactText: TextView
    private lateinit var exactBtn: Button
    private lateinit var batteryText: TextView
    private lateinit var batteryBtn: Button
    private lateinit var btSwitch: Switch
    private lateinit var btText: TextView
    private lateinit var btPermBtn: Button
    private var updating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.column(c)
        col.addView(Ui.header(c, "🔕 自動靜音"))
        col.addView(Ui.hint(c, "每晚把鈴聲切成靜音；週一至週五早上自動恢復響鈴，週六、週日維持靜音。只調整鈴聲模式，不會開啟勿擾模式；鬧鐘照常會響。"))

        col.addView(Ui.section(c, "目前狀態"))
        statusText = Ui.body(c); col.addView(statusText)
        nextText = Ui.body(c); col.addView(nextText)
        lastText = Ui.body(c).apply { textSize = 14f; setTextColor(Color.DKGRAY) }; col.addView(lastText)

        col.addView(Ui.section(c, "每日排程"))
        enableSwitch = Switch(c).apply {
            text = "啟用每日自動靜音"; textSize = 16f
            setOnCheckedChangeListener { _, on ->
                if (updating) return@setOnCheckedChangeListener
                AutoSilentPrefs.setEnabled(c, on); AutoSilent.scheduleAll(c)
                if (on) AutoSilent.syncBt(c)
                refresh()
            }
        }
        col.addView(enableSwitch)
        silentTimeBtn = Ui.button(c, "") {
            pick(AutoSilentPrefs.silentHour(c), AutoSilentPrefs.silentMinute(c)) { h, m -> AutoSilentPrefs.setSilentTime(c, h, m) }
        }
        col.addView(silentTimeBtn)
        restoreSwitch = Switch(c).apply {
            text = "平日早上自動恢復響鈴（僅週一至週五）"; textSize = 16f
            setOnCheckedChangeListener { _, on ->
                if (updating) return@setOnCheckedChangeListener
                AutoSilentPrefs.setRestoreEnabled(c, on); AutoSilent.scheduleAll(c); refresh()
            }
        }
        col.addView(restoreSwitch)
        ringTimeBtn = Ui.button(c, "") {
            pick(AutoSilentPrefs.ringHour(c), AutoSilentPrefs.ringMinute(c)) { h, m -> AutoSilentPrefs.setRingTime(c, h, m) }
        }
        col.addView(ringTimeBtn)

        col.addView(Ui.section(c, "🎧 藍牙耳機"))
        btSwitch = Switch(c).apply {
            text = "藍牙耳機連線時恢復鈴聲"; textSize = 16f
            setOnCheckedChangeListener { _, on ->
                if (updating) return@setOnCheckedChangeListener
                AutoSilentPrefs.setBtOverride(c, on)
                if (on) { AutoSilent.syncBt(c); askBtPermission() }
                refresh()
            }
        }
        col.addView(btSwitch)
        col.addView(Ui.hint(c, "靜音時間開始後，戴上藍牙耳機就切回一般鈴聲，斷線再回到靜音。只認耳機／藍牙喇叭等音訊裝置，手錶、手環不會觸發。平日早上恢復響鈴後，耳機斷線不會再靜音。"))
        btText = Ui.body(c); col.addView(btText)
        btPermBtn = Ui.button(c, "允許「附近的裝置」權限") { askBtPermission(true) }
        col.addView(btPermBtn)

        col.addView(Ui.section(c, "權限"))
        permText = Ui.body(c); col.addView(permText)
        permBtn = Ui.button(c, "開啟權限設定（找到「小工具箱」並允許）") {
            safeStart(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        col.addView(permBtn)
        exactText = Ui.body(c); col.addView(exactText)
        exactBtn = Ui.button(c, "開啟「鬧鐘與提醒」權限") {
            if (Build.VERSION.SDK_INT >= 31)
                safeStart(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
        col.addView(exactBtn)
        batteryText = Ui.body(c); col.addView(batteryText)
        batteryBtn = Ui.button(c, "允許在背景執行（不限制電池）") {
            @Suppress("BatteryLife")
            val ok = safeStart(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")), true)
            if (!ok) safeStart(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        col.addView(batteryBtn)

        col.addView(Ui.section(c, "測試"))
        col.addView(Ui.button(c, "🔕 立即靜音") { Ui.toast(c, AutoSilent.goSilent(c)); refresh() })
        col.addView(Ui.button(c, "🔔 立即恢復響鈴") { Ui.toast(c, AutoSilent.goNormal(c)); refresh() })

        setContentView(ScrollView(c).apply { addView(col) })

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
        if (fromButton && !shouldShowRequestPermissionRationale(android.Manifest.permission.BLUETOOTH_CONNECT) && askedBt) {
            safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            return
        }
        askedBt = true
        requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 2)
    }
    private var askedBt = false

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (BtAudio.hasPermission(this)) AutoSilent.syncBt(this)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        AutoSilent.scheduleAll(this) // 從設定頁回來時權限可能改變
        AutoSilent.reconcile(this)   // 對齊現況：晚上才更新／開啟時也能認出靜音期間
        refresh()
    }

    private fun t(h: Int, m: Int) = String.format(Locale.TAIWAN, "%02d:%02d", h, m)
    private fun fmt(ms: Long) = SimpleDateFormat("M月d日（E）HH:mm", Locale.TAIWAN).format(Date(ms))

    private fun refresh() {
        val c = this
        updating = true
        enableSwitch.isChecked = AutoSilentPrefs.enabled(c)
        restoreSwitch.isChecked = AutoSilentPrefs.restoreEnabled(c)
        btSwitch.isChecked = AutoSilentPrefs.btOverride(c)
        updating = false
        val on = AutoSilentPrefs.enabled(c)
        silentTimeBtn.text = "🌙 靜音時間：${t(AutoSilentPrefs.silentHour(c), AutoSilentPrefs.silentMinute(c))}（點此修改）"
        ringTimeBtn.text = "☀️ 早上 ${t(AutoSilentPrefs.ringHour(c), AutoSilentPrefs.ringMinute(c))} 恢復鈴聲（僅週一至週五，點此修改時間）"
        silentTimeBtn.isEnabled = on
        restoreSwitch.isEnabled = on
        ringTimeBtn.isEnabled = on && AutoSilentPrefs.restoreEnabled(c)

        var s = "鈴聲模式：${AutoSilent.ringerName(AutoSilent.currentRinger(c))}"
        if (AutoSilent.dndActive(c)) s += "\n（系統目前顯示勿擾中，部分手機切靜音時會自動連動，屬正常現象）"
        statusText.text = s

        nextText.text = if (!on) "每日排程：未啟用" else buildString {
            append("下次靜音：${fmt(AutoSilentPrefs.next(c, "silent"))}")
            val r = AutoSilentPrefs.next(c, "ring")
            if (r > 0) append("\n下次恢復響鈴：${fmt(r)}（週六、週日不恢復）")
            if (!AutoSilentPrefs.exact(c)) append("\n（非精準排程，可能延遲幾分鐘）")
        }
        lastText.text = "上次執行：" + (AutoSilentPrefs.lastRun(c) ?: "尚無紀錄")

        btSwitch.isEnabled = on
        val btOn = on && AutoSilentPrefs.btOverride(c)
        val names = BtAudio.names(c)
        val q = AutoSilent.isQuietNow(c)
        val btNow = BtAudio.connected(c)
        val tc = AutoSilent.timeCtx(c)
        val btOk = BtAudio.hasPermission(c)
        btText.text = buildString {
            append(if (BtAudio.connected(c)) "🎧 藍牙耳機：已連線" + (if (names.isNotEmpty()) "（${names.joinToString("、")}）" else "") else "🎧 藍牙耳機：未連線")
            if (on) append("\n靜音期間：" + when {
                !q -> "目前不在靜音期間"
                btNow && AutoSilentPrefs.btOverride(c) -> "進行中（藍牙耳機連線中，暫時恢復鈴聲）"
                tc.inWindow -> "進行中（${t(AutoSilentPrefs.silentHour(c), AutoSilentPrefs.silentMinute(c))}–${t(AutoSilentPrefs.ringHour(c), AutoSilentPrefs.ringMinute(c))}）"
                else -> "進行中（延續中，早上不自動恢復）"
            })
            if (btOn && !btOk) append("\n⚠️ 尚未允許「附近的裝置」：沒有這個權限，Android 不會通知本 App 耳機連線或斷線，這個功能不會運作。")
        }
        btText.setTextColor(if (btOn && !btOk) Ui.ORANGE else Color.DKGRAY)
        btPermBtn.visibility = if (btOn && !btOk) View.VISIBLE else View.GONE

        val perm = AutoSilent.hasPolicyAccess(c)
        permText.text = if (perm) "✅ 靜音權限：已允許"
        else "⚠️ 靜音權限：未允許\nAndroid 規定 App 要把手機切成「完全靜音」必須有這個權限（設定裡叫「勿擾存取權」）。本 App 只用它來切靜音，不會開啟勿擾。沒有它的話，晚上只能改成震動。"
        permText.setTextColor(if (perm) Ui.GREEN else Ui.ORANGE)
        permBtn.visibility = if (perm) View.GONE else View.VISIBLE

        val exact = AutoSilent.canExact(c)
        exactText.text = if (exact) "✅ 精準鬧鐘：可使用" else "⚠️ 精準鬧鐘：未允許（時間可能延遲幾分鐘）"
        exactText.setTextColor(if (exact) Ui.GREEN else Ui.ORANGE)
        exactBtn.visibility = if (exact || Build.VERSION.SDK_INT < 31) View.GONE else View.VISIBLE

        val ign = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        batteryText.text = if (ign) "✅ 電池最佳化：已排除（背景較可靠）" else "⚠️ 電池最佳化：受限制（部分手機可能延遲或不執行）"
        batteryText.setTextColor(if (ign) Ui.GREEN else Ui.ORANGE)
        batteryBtn.visibility = if (ign) View.GONE else View.VISIBLE
    }

    private fun pick(h: Int, m: Int, save: (Int, Int) -> Unit) {
        TimePickerDialog(this, { _, nh, nm ->
            save(nh, nm); AutoSilent.scheduleAll(this); refresh()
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
