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
}
