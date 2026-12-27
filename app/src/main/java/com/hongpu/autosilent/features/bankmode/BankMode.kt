package com.hongpu.autosilent.features.bankmode

import android.app.AppOpsManager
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
import android.os.Process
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
    fun isAutoPaused(c: Context) = isOn(c) && prefs(c).getBoolean("auto_paused", false)
    fun autoPausedPkg(c: Context): String? = if (isAutoPaused(c)) prefs(c).getString("auto_paused_pkg", null) else null
    fun alsoTurnOffDebug(c: Context) = prefs(c).getBoolean("also_debug", true)
    fun setAlsoTurnOffDebug(c: Context, on: Boolean) = prefs(c).edit().putBoolean("also_debug", on).apply()

    fun autoPauseEnabled(c: Context) = prefs(c).getBoolean("auto_enabled", true)
    fun setAutoPauseEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("auto_enabled", on).apply()

    fun autoPausePackages(c: Context): Set<String> =
        prefs(c).getStringSet("auto_pkgs", emptySet()).orEmpty()
            .filter { it.isNotBlank() && it != c.packageName }.toSet()

    fun setAutoPausePackages(c: Context, pkgs: Set<String>) {
        val clean = pkgs.filter { it.isNotBlank() && it != c.packageName }.toSet()
        prefs(c).edit().putStringSet("auto_pkgs", clean).apply()
    }

    fun toggleAutoPausePackage(c: Context, pkg: String, selected: Boolean) {
        if (pkg.isBlank() || pkg == c.packageName) return
        val next = autoPausePackages(c).toMutableSet()
        if (selected) next.add(pkg) else next.remove(pkg)
        setAutoPausePackages(c, next)
    }

    fun resumeDelaySeconds(c: Context): Int =
        AutoPauseConfig.sanitizeDelay(prefs(c).getInt("auto_delay_sec", AutoPauseConfig.DEFAULT_DELAY_SECONDS))

    fun setResumeDelaySeconds(c: Context, seconds: Int) {
        prefs(c).edit().putInt("auto_delay_sec", AutoPauseConfig.sanitizeDelay(seconds)).apply()
    }

    fun autoPauseConfig(c: Context) = AutoPauseConfig(
        enabled = autoPauseEnabled(c),
        watchedPackages = autoPausePackages(c),
        resumeDelaySeconds = resumeDelaySeconds(c),
    )

    fun hasUsageAccess(c: Context): Boolean {
        val ops = c.getSystemService(AppOpsManager::class.java) ?: return false
        return try {
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    fun usageAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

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

    fun enable(c: Context): Result = performPause(c, auto = false, triggeredPkg = null)

    /** 進入自動暫停名單內的 App 時由系統靜默觸發：不發打擾通知，並啟動離開後自動恢復監看器。 */
    fun enableAuto(c: Context, triggeredPkg: String): Result = performPause(c, auto = true, triggeredPkg = triggeredPkg)

    private fun performPause(c: Context, auto: Boolean, triggeredPkg: String?): Result {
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
        val ed = prefs(c).edit().putBoolean("on", true).putBoolean("a11y_was_on", plan.saved.a11yWasOn)
            .putBoolean("off_adb", offAdb).putBoolean("off_adb_wifi", offWifi).putBoolean("off_dev", false)
            .putBoolean("auto_paused", auto)
            .putLong("since", System.currentTimeMillis())
        if (auto && !triggeredPkg.isNullOrBlank()) ed.putString("auto_paused_pkg", triggeredPkg)
        else ed.remove("auto_paused_pkg")
        ed.apply()

        if (auto) {
            BankModeAutoWatcher.start(c, triggeredPkg)
        } else {
            BankModeAutoWatcher.stop()
            showReminder(c)
        }
        refreshTile(c)
        return Result(BankModePlanner.pausedMessage(plan.copy(turnOffAdb = offAdb, turnOffAdbWifi = offWifi), st.canWriteSecure))
    }

    /** 離開指定 App 達緩衝時間後自動恢復；若為手動暫停則絕不介入。 */
    fun disableAuto(c: Context): Result? {
        if (!isAutoPaused(c)) return null
        return disable(c)
    }

    fun disable(c: Context): Result {
        BankModeAutoWatcher.stop()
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
        prefs(c).edit().putBoolean("on", false).putBoolean("auto_paused", false).remove("auto_paused_pkg")
            .remove("a11y_was_on").remove("off_adb").remove("off_adb_wifi").remove("off_dev").apply()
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

    fun summary(c: Context): String? = when {
        isAutoPaused(c) -> "自動暫停中・離開後自動恢復"
        isOn(c) -> "已暫停・用完指定 App 後記得切回開啟"
        else -> null
    }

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
