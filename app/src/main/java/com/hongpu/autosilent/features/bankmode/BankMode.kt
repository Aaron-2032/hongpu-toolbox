package com.hongpu.autosilent.features.bankmode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.TileService
import com.hongpu.autosilent.R
import com.hongpu.autosilent.features.linerpa.LineRpaAccessibilityService

/** 「小工具總開關」（手機端；內部 isOn＝已暫停）：讀寫系統設定、記住改過什麼、提醒通知、更新快速設定磚。 */
object BankMode {
    const val ADB_GRANT = "adb shell pm grant com.hongpu.autosilent android.permission.WRITE_SECURE_SETTINGS"
    private const val PREFS = "bankmode"
    private const val CHANNEL = "bankmode"
    private const val NOTIF_ID = 4201
    private const val ADB_WIFI = "adb_wifi_enabled" // Settings.Global.ADB_WIFI_ENABLED（API 30 才公開）

    fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun isOn(c: Context) = prefs(c).getBoolean("on", false)
    fun alsoTurnOffDebug(c: Context) = prefs(c).getBoolean("also_debug", true)
    fun setAlsoTurnOffDebug(c: Context, on: Boolean) = prefs(c).edit().putBoolean("also_debug", on).apply()

    fun canWriteSecure(c: Context) = c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    fun service(c: Context) = ComponentName(c, LineRpaAccessibilityService::class.java)
    private fun me(c: Context) = service(c).flattenToString()

    fun a11yEnabled(c: Context) = A11yList.contains(Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), me(c))
    private fun global(c: Context, k: String) = try { Settings.Global.getInt(c.contentResolver, k, 0) == 1 } catch (_: Exception) { false }
    fun adbOn(c: Context) = global(c, Settings.Global.ADB_ENABLED)
    fun adbWifiOn(c: Context) = global(c, ADB_WIFI)
    fun devOn(c: Context) = global(c, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED)

    fun state(c: Context) = BankDeviceState(canWriteSecure(c), a11yEnabled(c), LineRpaAccessibilityService.instance != null,
        adbOn(c), adbWifiOn(c), devOn(c), alsoTurnOffDebug(c))

    private fun saved(c: Context) = prefs(c).let { BankSaved(it.getBoolean("a11y_was_on", false), it.getBoolean("off_adb", false),
        it.getBoolean("off_adb_wifi", false)) }

    /** 舊版（v2.18）暫停小工具時如果把「開發人員選項」關掉了，這裡記著，提醒使用者自己開回來。 */
    fun legacyDevOff(c: Context) = isOn(c) && prefs(c).getBoolean("off_dev", false)

    data class Result(val message: String, val openSettings: Intent? = null)

    /** 切換。回傳要顯示的訊息，以及（沒有權限時）要打開的設定頁。 */
    fun toggle(c: Context): Result = if (isOn(c)) disable(c) else enable(c)

    fun enable(c: Context): Result {
        val st = state(c)
        val plan = BankModePlanner.enable(st)
        val cr = c.contentResolver
        var removed = plan.removeA11yViaSettings
        if (plan.removeA11yViaSettings) {
            try {
                val cur = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                val next = A11yList.remove(cur, me(c))
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next)
                if (next.isEmpty()) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
            } catch (_: Exception) { removed = false }
        }
        // 懸浮鈕先收掉；沒權限（或寫入失敗）就請服務自己關閉
        LineRpaAccessibilityService.shutdownForBankMode(selfDisable = plan.disableSelf || (plan.removeA11yViaSettings && !removed))
        var offAdb = false; var offWifi = false
        try {
            if (plan.turnOffAdbWifi) { Settings.Global.putInt(cr, ADB_WIFI, 0); offWifi = true }
            if (plan.turnOffAdb) { Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 0); offAdb = true }
        } catch (_: Exception) {}
        // 不寫 DEVELOPMENT_SETTINGS_ENABLED：App 關得掉但開不回來
        prefs(c).edit().putBoolean("on", true).putBoolean("a11y_was_on", plan.saved.a11yWasOn)
            .putBoolean("off_adb", offAdb).putBoolean("off_adb_wifi", offWifi).putBoolean("off_dev", false)
            .putLong("since", System.currentTimeMillis()).apply()
        showReminder(c)
        refreshTile(c)
        return Result(BankModePlanner.pausedMessage(plan.copy(turnOffAdb = offAdb, turnOffAdbWifi = offWifi), st.canWriteSecure))
    }

    fun disable(c: Context): Result {
        val can = canWriteSecure(c)
        val plan = BankModePlanner.disable(saved(c), can, a11yEnabled(c))
        val cr = c.contentResolver
        var msg = BankModePlanner.resumedMessage(plan)
        var open: Intent? = null
        try {
            // 開發人員選項不動；只恢復被我們暫停的 USB 偵錯／無線偵錯
            if (plan.restoreAdb) Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
            if (plan.restoreAdbWifi) Settings.Global.putInt(cr, ADB_WIFI, 1)
        } catch (_: Exception) {}
        if (plan.addA11yViaSettings) {
            try {
                val cur = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, A11yList.add(cur, me(c)))
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            } catch (_: Exception) { open = a11ySettingsIntent(c); msg = "小工具總開關已開啟。請把小工具箱的協助工具打開，LINE 抓取才能繼續用" }
        }
        if (plan.openA11ySettings) open = a11ySettingsIntent(c)
        prefs(c).edit().putBoolean("on", false).remove("a11y_was_on").remove("off_adb").remove("off_adb_wifi").remove("off_dev").apply()
        cancelReminder(c)
        refreshTile(c)
        return Result(msg, open)
    }

    /**
     * 協助工具設定頁。直接開「單一服務詳細頁」需要系統權限，所以開協助工具清單，
     * 並帶上 AOSP 設定頁的「醒目標示」參數（支援的手機會捲到並標示小工具箱那一項）。
     */
    fun a11ySettingsIntent(c: Context): Intent {
        val key = service(c).flattenToString()
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(":settings:fragment_args_key", key)
            .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", key) })
    }

    fun devSettingsIntent(): Intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun refreshTile(c: Context) {
        try { TileService.requestListeningState(c, ComponentName(c, BankModeTileService::class.java)) } catch (_: Exception) {}
    }

    fun summary(c: Context): String? = if (isOn(c)) "已暫停・用完銀行、支付等 App 後記得切回開啟" else null

    fun deviceInfoIntent(): Intent = Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // ---------- 提醒通知 ----------

    private fun showReminder(c: Context) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL) == null)
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "小工具暫停提醒", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            val open = PendingIntent.getActivity(c, 1, Intent(c, BankModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
            val off = PendingIntent.getActivity(c, 2, Intent(c, BankModeToggleActivity::class.java).putExtra(BankModeToggleActivity.EXTRA_TO, false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_bank)
                .setContentTitle("小工具箱已暫停").setContentText("協助工具已關閉，現在可以開銀行、支付等 App。用完後點「恢復小工具」")
                .setOngoing(true).setContentIntent(open)
                .addAction(Notification.Action.Builder(null, "恢復小工具", off).build()).build()
            nm.notify(NOTIF_ID, n)
        } catch (_: Exception) {}
    }

    private fun cancelReminder(c: Context) { try { c.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID) } catch (_: Exception) {} }

    fun appDetailsIntent(c: Context): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
