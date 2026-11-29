package com.hongpu.autosilent.features.autosilent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class ScheduleRulesTest {
    private val tz = TimeZone.getTimeZone("Asia/Taipei")
    private val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }
    private fun t(s: String) = f.parse(s)!!.time
    private fun s(ms: Long) = f.format(ms)

    // 2026-11-27 是週五、11-28 週六、11-29 週日、11-30 週一
    @Test fun weekendDetection() {
        assertFalse(ScheduleRules.isWeekend(t("2026-11-27 08:00"), tz))
        assertTrue(ScheduleRules.isWeekend(t("2026-11-28 08:00"), tz))
        assertTrue(ScheduleRules.isWeekend(t("2026-11-29 08:00"), tz))
        assertFalse(ScheduleRules.isWeekend(t("2026-11-30 08:00"), tz))
    }

    @Test fun ringFridayFiresThenSkipsToMonday() {
        // 週五 07:00 → 週五 08:00
        assertEquals("2026-11-27 08:00", s(ScheduleRules.nextWeekday(8, 0, t("2026-11-27 07:00"), tz)))
        // 週五 08:00 觸發後重排（Fri→Sat）→ 下週一
        assertEquals("2026-11-30 08:00", s(ScheduleRules.nextWeekday(8, 0, t("2026-11-27 08:00"), tz)))
    }

    @Test fun ringSaturdayAndSundayGoToMonday() {
        // 週六（Sat→Sun 期間開機/改時間重排）→ 週一
        assertEquals("2026-11-30 08:00", s(ScheduleRules.nextWeekday(8, 0, t("2026-11-28 07:00"), tz)))
        assertEquals("2026-11-30 08:00", s(ScheduleRules.nextWeekday(8, 0, t("2026-11-28 23:30"), tz)))
        // 週日（Sun→Mon）→ 週一
        assertEquals("2026-11-30 08:00", s(ScheduleRules.nextWeekday(8, 0, t("2026-11-29 07:59"), tz)))
        assertEquals("2026-11-30 08:00", s(ScheduleRules.nextWeekday(8, 0, t("2026-11-29 22:00"), tz)))
        // 週一 08:00 觸發後 → 週二
        assertEquals("2026-12-01 08:00", s(ScheduleRules.nextWeekday(8, 0, t("2026-11-30 08:00"), tz)))
    }

    @Test fun silentStaysEveryDay() {
        assertEquals("2026-11-28 23:00", s(ScheduleRules.nextDaily(23, 0, t("2026-11-27 23:00"), tz))) // Fri→Sat
        assertEquals("2026-11-29 23:00", s(ScheduleRules.nextDaily(23, 0, t("2026-11-28 23:00"), tz))) // Sat→Sun
        assertEquals("2026-11-30 23:00", s(ScheduleRules.nextDaily(23, 0, t("2026-11-29 23:00"), tz))) // Sun→Mon
    }
}
