package com.hongpu.autosilent.features.autosilent

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import com.hongpu.autosilent.AlarmReceiver
import com.hongpu.autosilent.MainActivity
import com.hongpu.autosilent.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 自動靜音功能的設定（沿用 v1 的檔名與欄位，升級後設定不會遺失）。 */
object AutoSilentPrefs {
    private fun sp(c: Context) = c.getSharedPreferences("auto_silent", Context.MODE_PRIVATE)
    fun enabled(c: Context) = sp(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("enabled", v).apply()
        if (!v) saveQuiet(c, QuietState()) // 關閉功能：立刻結束靜音期間，藍牙事件不再有任何動作
    }
    // v2.4：藍牙耳機連線時恢復鈴聲
    fun btOverride(c: Context) = sp(c).getBoolean("bt_override", true)
    fun setBtOverride(c: Context, v: Boolean) = sp(c).edit().putBoolean("bt_override", v).apply()
    fun quiet(c: Context) = QuietState(
        sp(c).getBoolean("quiet_active", false), sp(c).getBoolean("bt_last", false), sp(c).getBoolean("bt_norm", false),
        sp(c).getString("quiet_cycle", "") ?: "", sp(c).getString("quiet_dismissed", "") ?: "")
    fun saveQuiet(c: Context, s: QuietState) = sp(c).edit()
        .putBoolean("quiet_active", s.quietActive).putBoolean("bt_last", s.lastBt).putBoolean("bt_norm", s.normalizedByBt)
        .putString("quiet_cycle", s.cycle).putString("quiet_dismissed", s.dismissed).apply()
    fun restoreEnabled(c: Context) = sp(c).getBoolean("restore_enabled", true)
    fun setRestoreEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("restore_enabled", v).apply()
    fun silentHour(c: Context) = sp(c).getInt("hour", 23)
    fun silentMinute(c: Context) = sp(c).getInt("minute", 0)
    fun setSilentTime(c: Context, h: Int, m: Int) = sp(c).edit().putInt("hour", h).putInt("minute", m).apply()
    fun ringHour(c: Context) = sp(c).getInt("ring_hour", 8)
    fun ringMinute(c: Context) = sp(c).getInt("ring_minute", 0)
    fun setRingTime(c: Context, h: Int, m: Int) = sp(c).edit().putInt("ring_hour", h).putInt("ring_minute", m).apply()
    fun next(c: Context, key: String) = sp(c).getLong("next_$key", 0L)
    fun setNext(c: Context, key: String, t: Long) = sp(c).edit().putLong("next_$key", t).apply()
    fun exact(c: Context) = sp(c).getBoolean("exact", true)
    fun setExact(c: Context, v: Boolean) = sp(c).edit().putBoolean("exact", v).apply()
    fun lastRun(c: Context) = sp(c).getString("last", null)
    fun setLastRun(c: Context, s: String) = sp(c).edit().putString("last", s).apply()
}

object AutoSilent {
    const val ACTION_SILENT = "com.hongpu.autosilent.SILENCE" // 與 v1 相同，才能取消舊排程
    const val ACTION_RING = "com.hongpu.autosilent.RING"
    const val ACTION_BT_RECHECK = "com.hongpu.autosilent.BT_RECHECK"
    private const val REQ_BT_RECHECK = 2301
    private val LOCK = Any()
    private const val REQ_SILENT = 2300
    private const val REQ_RING = 800
    private const val CHANNEL = "silence_events"

    // ---------- 鈴聲控制（不使用勿擾模式） ----------

    /** Android 7 以後，要「完全靜音」系統規定需要這個權限（名稱叫勿擾存取權，但本 App 不會開勿擾）。 */
    fun hasPolicyAccess(c: Context): Boolean =
        c.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun ringerName(mode: Int) = when (mode) {
        AudioManager.RINGER_MODE_SILENT -> "靜音"
        AudioManager.RINGER_MODE_VIBRATE -> "震動"
        else -> "響鈴"
    }

    fun currentRinger(c: Context) = c.getSystemService(AudioManager::class.java).ringerMode

    /** 系統目前是否顯示勿擾（某些手機切靜音時會自動連動）。只讀取，不更改。 */
    fun dndActive(c: Context) =
        c.getSystemService(NotificationManager::class.java).currentInterruptionFilter !=
            NotificationManager.INTERRUPTION_FILTER_ALL

    fun goSilent(c: Context): String {
        val am = c.getSystemService(AudioManager::class.java)
        val msg = try {
            am.ringerMode = AudioManager.RINGER_MODE_SILENT
            if (am.ringerMode == AudioManager.RINGER_MODE_SILENT) "已切換為靜音"
            else "系統未接受靜音，目前為「${ringerName(am.ringerMode)}」"
        } catch (e: SecurityException) {
            try {
                am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                "沒有靜音權限，已改為震動（授予權限後可完全靜音）"
            } catch (e2: SecurityException) {
                "無法調整鈴聲（缺少權限）"
            }
        }
        record(c, "🔕 $msg")
        return msg
    }

    fun goNormal(c: Context): String {
        val am = c.getSystemService(AudioManager::class.java)
        val msg = try {
            am.ringerMode = AudioManager.RINGER_MODE_NORMAL
            if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) "已恢復響鈴"
            else "系統未接受，目前為「${ringerName(am.ringerMode)}」"
        } catch (e: SecurityException) {
            "無法從靜音恢復響鈴（缺少權限）"
        }
        record(c, "🔔 $msg")
        return msg
    }

    private fun record(c: Context, msg: String) {
        val stamp = SimpleDateFormat("M/d HH:mm", Locale.TAIWAN).format(Date())
        AutoSilentPrefs.setLastRun(c, "$stamp　$msg")
    }

    fun summary(c: Context): String? {
        if (!AutoSilentPrefs.enabled(c)) return "未啟用"
        val s = String.format(Locale.TAIWAN, "%02d:%02d 靜音", AutoSilentPrefs.silentHour(c), AutoSilentPrefs.silentMinute(c))
        val r = if (AutoSilentPrefs.restoreEnabled(c))
            String.format(Locale.TAIWAN, "・平日 %02d:%02d 恢復響鈴", AutoSilentPrefs.ringHour(c), AutoSilentPrefs.ringMinute(c)) else ""
        val b = if (AutoSilentPrefs.btOverride(c)) "・戴藍牙耳機時響鈴" else ""
        return "✅ 已啟用：$s$r$b"
    }

    // ---------- 排程 ----------

    fun canExact(c: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun pending(c: Context, action: String, req: Int): PendingIntent =
        PendingIntent.getBroadcast(
            c, req, Intent(c, AlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** 依目前設定重新排好兩個每日鬧鐘（或取消）。 */
    fun scheduleAll(c: Context) {
        val enabled = AutoSilentPrefs.enabled(c)
        val now = System.currentTimeMillis()
        // 晚上靜音：每天
        val e1 = schedule(c, ACTION_SILENT, REQ_SILENT, "silent", enabled,
            ScheduleRules.nextDaily(AutoSilentPrefs.silentHour(c), AutoSilentPrefs.silentMinute(c), now))
        // 早上恢復響鈴：只排週一至週五（直接跳過週六、週日）
        val e2 = schedule(c, ACTION_RING, REQ_RING, "ring", enabled && AutoSilentPrefs.restoreEnabled(c),
            ScheduleRules.nextWeekday(AutoSilentPrefs.ringHour(c), AutoSilentPrefs.ringMinute(c), now))
        AutoSilentPrefs.setExact(c, e1 && e2)
    }

    private fun schedule(c: Context, action: String, req: Int, key: String, on: Boolean, t: Long): Boolean {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = pending(c, action, req)
        am.cancel(pi)
        if (!on) { AutoSilentPrefs.setNext(c, key, 0L); return true }
        var exact = false
        if (canExact(c)) {
            try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi); exact = true }
            catch (_: SecurityException) {}
        }
        if (!exact) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi) // 非精準備案
        AutoSilentPrefs.setNext(c, key, t)
        return exact
    }

    /** 鬧鐘響起時呼叫。 */
    fun onAlarm(c: Context, action: String?) {
        if (action == ACTION_BT_RECHECK) {
            handleBt(c, BtAudio.connected(c)); return
        }
        if (AutoSilentPrefs.enabled(c)) {
            when (action) {
                ACTION_SILENT -> synchronized(LOCK) {
                    val override = AutoSilentPrefs.btOverride(c)
                    val d = QuietPolicy.onSilentAlarm(AutoSilentPrefs.quiet(c), BtAudio.connected(c), override, timeCtx(c))
                    AutoSilentPrefs.saveQuiet(c, d.state)
                    if (d.ringer == RingerAction.NORMAL) {
                        record(c, "🎧 靜音時間到，但藍牙耳機已連線，維持響鈴（斷線後自動靜音）")
                        notify(c, "靜音時間到", "藍牙耳機連線中，維持響鈴；耳機斷線後自動靜音")
                        goNormal(c)
                    } else notify(c, "已自動靜音", goSilent(c))
                }
                ACTION_RING -> synchronized(LOCK) {
                    val d = QuietPolicy.onRingAlarm(
                        AutoSilentPrefs.quiet(c), BtAudio.connected(c),
                        // 雙重保險：萬一在週六、週日被觸發（例如改時間），也不恢復響鈴
                        weekend = ScheduleRules.isWeekend(System.currentTimeMillis()),
                        restoreEnabled = AutoSilentPrefs.restoreEnabled(c),
                    )
                    AutoSilentPrefs.saveQuiet(c, d.state)
                    if (d.ringer == RingerAction.NORMAL) notify(c, "已恢復響鈴", goNormal(c))
                }
            }
        }
        scheduleAll(c) // 排下一天
    }

    // ---------- 藍牙耳機 ----------

    /** 收到藍牙廣播後：等系統的音訊裝置清單跟上（最多約 7 秒），再依「實際狀態」處理。 */
    fun onBluetoothEvent(c: Context, expected: Boolean) {
        var bt = BtAudio.connected(c)
        val end = System.currentTimeMillis() + 7000
        while (bt != expected && System.currentTimeMillis() < end) {
            try { Thread.sleep(400) } catch (_: InterruptedException) { break }
            bt = BtAudio.connected(c)
        }
        handleBt(c, bt)
        if (bt != expected) scheduleBtRecheck(c) // 清單還沒更新：25 秒後再確認一次
    }

    fun timeCtx(c: Context, now: Long = System.currentTimeMillis()) = QuietPolicy.timeCtx(
        AutoSilentPrefs.silentHour(c), AutoSilentPrefs.silentMinute(c),
        AutoSilentPrefs.ringHour(c), AutoSilentPrefs.ringMinute(c), AutoSilentPrefs.restoreEnabled(c), now)

    /** 現在是否在靜音期間（由時間推算；只讀，UI 用）。 */
    fun isQuietNow(c: Context): Boolean =
        QuietPolicy.isQuiet(AutoSilentPrefs.quiet(c), AutoSilentPrefs.enabled(c), timeCtx(c))

    fun handleBt(c: Context, bt: Boolean) = reconcile(c, bt)

    /**
     * 對齊現況：打開 App、更新後、開機、打開功能／藍牙開關、藍牙事件都走這裡。
     * 會依時間補記「靜音期間」，耳機已連著就立刻切回響鈴；白天不會突然把鈴聲切靜音。
     */
    fun reconcile(c: Context, bt: Boolean = BtAudio.connected(c)) = synchronized(LOCK) {
        if (!AutoSilentPrefs.enabled(c)) return@synchronized
        val d = QuietPolicy.reconcile(
            AutoSilentPrefs.quiet(c), true, AutoSilentPrefs.btOverride(c), timeCtx(c), bt,
            ringerNormal = currentRinger(c) == AudioManager.RINGER_MODE_NORMAL)
        AutoSilentPrefs.saveQuiet(c, d.state)
        when (d.ringer) {
            RingerAction.NORMAL -> notify(c, "藍牙耳機連線中", goNormal(c))
            RingerAction.SILENT -> notify(c, "藍牙耳機已斷線", goSilent(c))
            RingerAction.KEEP -> {}
        }
    }

    /** 相容舊呼叫名稱。 */
    fun syncBt(c: Context) = reconcile(c)

    private fun scheduleBtRecheck(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 25_000, pending(c, ACTION_BT_RECHECK, REQ_BT_RECHECK)) }
        catch (_: SecurityException) {}
    }

    private fun notify(c: Context, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "自動靜音紀錄", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = android.app.Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build()
        try { nm.notify(1, n) } catch (_: SecurityException) {}
    }
}
