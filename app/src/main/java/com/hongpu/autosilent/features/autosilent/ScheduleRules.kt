package com.hongpu.autosilent.features.autosilent

import java.util.Calendar
import java.util.TimeZone

/**
 * 純時間計算（不依賴 Android，可做單元測試）。
 * 時區預設用手機本地時間（台灣即 Asia/Taipei）。
 */
object ScheduleRules {

    /** 週六、週日 */
    fun isWeekend(time: Long, tz: TimeZone = TimeZone.getDefault()): Boolean {
        val d = Calendar.getInstance(tz).apply { timeInMillis = time }.get(Calendar.DAY_OF_WEEK)
        return d == Calendar.SATURDAY || d == Calendar.SUNDAY
    }

    /** 下一個「每天」的 h:m（今天已過就排明天）。 */
    fun nextDaily(h: Int, m: Int, now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now + 1000) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    /** 下一個「週一至週五」的 h:m（跳過週六、週日）。 */
    fun nextWeekday(h: Int, m: Int, now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        var t = nextDaily(h, m, now, tz)
        val cal = Calendar.getInstance(tz)
        while (isWeekend(t, tz)) {
            cal.timeInMillis = t
            cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            t = cal.timeInMillis
        }
        return t
    }

    /**
     * 現在是否在夜間靜音區間（靜音時間 ～ 早上恢復時間，可跨午夜）。
     * 例：23:00～08:00 → 23:30、03:00 是；12:00、周六 15:00 不是。
     */
    fun inQuietWindow(silentH: Int, silentM: Int, ringH: Int, ringM: Int, now: Long, tz: TimeZone = TimeZone.getDefault()): Boolean {
        val c = Calendar.getInstance(tz).apply { timeInMillis = now }
        val cur = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val a = silentH * 60 + silentM
        val b = ringH * 60 + ringM
        return when {
            a == b -> false
            a > b -> cur >= a || cur < b
            else -> cur in a until b
        }
    }

    /**
     * 「這一輪靜音期間」的識別碼 = 最近一次靜音開始時間的日期（yyyy-MM-dd）。
     * 例：週五 23:30、週六 03:00、週六 15:00 都屬於「週五」這一輪；週六 23:00 起是新的一輪。
     */
    fun cycleKey(silentH: Int, silentM: Int, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = now }
        if (c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE) < silentH * 60 + silentM) c.add(Calendar.DAY_OF_YEAR, -1)
        return String.format("%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }
}
