package com.hongpu.autosilent.features.autosilent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** 用一支「假手機」把 QuietPolicy 接起來，照真實流程跑情境（鬧鐘、耳機事件、手動切鈴聲）。 */
class QuietPolicyTest {
    private val tz = TimeZone.getTimeZone("Asia/Taipei")
    private val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }

    private class Phone(val tz: TimeZone, val f: SimpleDateFormat) {
        var state = QuietState()
        var ringer = RingerAction.NORMAL            // 只會是 NORMAL 或 SILENT
        var bt = false                              // 系統實際的藍牙音訊狀態
        var watch = false                           // 手錶（非音訊）是否連著
        var override = true
        var enabled = true
        var restoreEnabled = true
        var now = 0L
        fun at(s: String) { now = f.parse(s)!!.time }
        private fun apply(d: Decision) {
            state = d.state
            if (d.ringer != RingerAction.KEEP) ringer = d.ringer
        }
        fun silentAlarm() { if (enabled) apply(QuietPolicy.onSilentAlarm(state, bt, override)) }
        fun ringAlarm() {
            if (enabled) apply(QuietPolicy.onRingAlarm(state, bt, ScheduleRules.isWeekend(now, tz), restoreEnabled))
        }
        /** 對應 AutoSilent.handleBt：enabled / 開關關閉時完全忽略 */
        private fun event() {
            if (!enabled || !override) return
            val inW = ScheduleRules.inQuietWindow(23, 0, 8, 0, now, tz)
            apply(QuietPolicy.onBtChange(state, bt, true, inW, ringer == RingerAction.NORMAL))
        }
        fun connectEarbuds() { bt = true; event() }
        fun disconnectEarbuds() { bt = false; event() }
        fun connectWatch() { watch = true; event() }     // 手錶不影響 bt
        fun disconnectWatch() { watch = false; event() }
        fun manualNormal() { ringer = RingerAction.NORMAL }
        fun manualSilent() { ringer = RingerAction.SILENT }
    }

    private fun phone() = Phone(tz, f)

    @Test fun at2300WithoutEarbudsGoesSilent() {
        val p = phone(); p.at("2026-12-07 23:00") // 週一
        p.silentAlarm()
        assertEquals(RingerAction.SILENT, p.ringer); assertTrue(p.state.quietActive)
    }

    @Test fun at2300WithEarbudsStaysNormalUntilDisconnect() {
        val p = phone(); p.bt = true; p.at("2026-12-07 23:00")
        p.silentAlarm()
        assertEquals(RingerAction.NORMAL, p.ringer); assertTrue(p.state.quietActive)
        p.at("2026-12-07 23:40"); p.disconnectEarbuds()
        assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun connectDuringQuietNormalThenDisconnectSilent() {
        val p = phone(); p.at("2026-12-07 23:00"); p.silentAlarm()
        p.at("2026-12-08 01:10"); p.connectEarbuds()
        assertEquals(RingerAction.NORMAL, p.ringer)
        p.at("2026-12-08 02:00"); p.disconnectEarbuds()
        assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun otherBtAudioStillConnectedKeepsNormal() {
        // 「手機實際還有別的藍牙音訊」→ bt 仍為 true → lastBt 沒變 → 不動作
        val p = phone(); p.at("2026-12-07 23:00"); p.silentAlarm()
        p.connectEarbuds()
        val before = p.state
        p.connectEarbuds() // 第二副耳機連上：bt 仍 true，無變化
        assertEquals(before, p.state); assertEquals(RingerAction.NORMAL, p.ringer)
        // 一副斷線但系統仍有另一個音訊輸出（bt 仍 true）→ 不靜音
        p.disconnectEarbudsKeepingOther()
        assertEquals(RingerAction.NORMAL, p.ringer)
        p.disconnectEarbuds() // 最後一個也斷了
        assertEquals(RingerAction.SILENT, p.ringer)
    }
    private fun Phone.disconnectEarbudsKeepingOther() { bt = true; /* 事件進來，重新查詢仍為 true */
        val inW = ScheduleRules.inQuietWindow(23, 0, 8, 0, now, tz)
        val d = QuietPolicy.onBtChange(state, bt, true, inW, ringer == RingerAction.NORMAL)
        state = d.state; if (d.ringer != RingerAction.KEEP) ringer = d.ringer }

    @Test fun watchEventsNeverChangeRinger() {
        val p = phone(); p.at("2026-12-07 23:00"); p.silentAlarm()
        p.connectWatch(); assertEquals(RingerAction.SILENT, p.ringer)
        p.disconnectWatch(); assertEquals(RingerAction.SILENT, p.ringer)
        // 夜裡手動開鈴聲後，手錶重連也不能把它改回靜音
        p.manualNormal(); p.connectWatch(); p.disconnectWatch()
        assertEquals(RingerAction.NORMAL, p.ringer)
    }

    @Test fun weekday0800ClearsQuietAndLaterDisconnectDoesNotSilence() {
        val p = phone(); p.at("2026-12-07 23:00"); p.silentAlarm()   // 週一晚
        p.at("2026-12-08 07:30"); p.connectEarbuds()                 // 週二早上戴耳機
        p.at("2026-12-08 08:00"); p.ringAlarm()
        assertFalse(p.state.quietActive); assertEquals(RingerAction.NORMAL, p.ringer)
        p.at("2026-12-08 12:00"); p.disconnectEarbuds()
        assertEquals(RingerAction.NORMAL, p.ringer)
        p.connectEarbuds(); p.disconnectEarbuds()
        assertEquals(RingerAction.NORMAL, p.ringer)
    }

    @Test fun weekendStillSilentEarbudsNormalThenBackToSilent() {
        val p = phone(); p.at("2026-12-04 23:00"); p.silentAlarm()   // 週五晚
        p.at("2026-12-05 08:00"); p.ringAlarm()                      // 週六 08:00：不恢復
        assertEquals(RingerAction.SILENT, p.ringer); assertTrue(p.state.quietActive)
        p.at("2026-12-05 14:00"); p.connectEarbuds()                 // 白天、仍靜音 → 戴耳機響鈴
        assertEquals(RingerAction.NORMAL, p.ringer); assertTrue(p.state.quietActive)
        p.at("2026-12-05 15:00"); p.disconnectEarbuds()              // 斷線 → 回靜音（靜音期間仍有效）
        assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun weekendManuallyUnsilencedEndsQuiet() {
        val p = phone(); p.at("2026-12-05 23:00"); p.silentAlarm()   // 週六晚
        p.at("2026-12-06 08:00"); p.ringAlarm()                      // 週日 08:00：不恢復
        assertEquals(RingerAction.SILENT, p.ringer)
        p.at("2026-12-06 10:00"); p.manualNormal()                   // 他自己打開鈴聲（沒戴耳機）
        p.at("2026-12-06 15:00"); p.connectEarbuds()                 // 之後戴耳機 → 判定為手動解除
        assertFalse(p.state.quietActive); assertEquals(RingerAction.NORMAL, p.ringer)
        p.at("2026-12-06 16:00"); p.disconnectEarbuds()              // 斷線不可再靜音
        assertEquals(RingerAction.NORMAL, p.ringer)
    }

    @Test fun weekendDaytimeDisconnectWhenNotOurNormalizationDoesNothing() {
        // 事件遺漏時（沒記到連線過程），白天斷線但不是我們切的響鈴 → 不靜音
        val p = phone(); p.at("2026-12-05 23:00"); p.silentAlarm()
        p.at("2026-12-06 11:00"); p.manualNormal()
        p.state = p.state.copy(lastBt = true); p.bt = false; p.disconnectEarbuds()
        assertEquals(RingerAction.NORMAL, p.ringer)
    }

    @Test fun nightManualNormalStillFollowsEarbudRule() {
        // 夜間區間內，即使鈴聲本來就是響鈴，連線/斷線仍照規則（斷線 → 靜音）
        val p = phone(); p.at("2026-12-07 23:00"); p.silentAlarm()
        p.at("2026-12-08 00:30"); p.manualNormal(); p.connectEarbuds()
        assertTrue(p.state.quietActive)
        p.disconnectEarbuds(); assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun earbudsStillConnectedAcrossWindowEndOnWeekend() {
        val p = phone(); p.at("2026-12-05 23:00"); p.bt = true; p.silentAlarm() // 週六 23:00 已戴著耳機
        assertEquals(RingerAction.NORMAL, p.ringer)
        p.at("2026-12-06 09:00"); p.disconnectEarbuds()              // 週日早上斷線：仍在靜音期間 → 靜音
        assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun toggleOffIgnoresBluetooth() {
        val p = phone(); p.override = false; p.at("2026-12-07 23:00"); p.bt = true
        p.silentAlarm()
        assertEquals(RingerAction.SILENT, p.ringer)                  // 開關關閉：照舊 23:00 靜音
        p.connectEarbuds(); assertEquals(RingerAction.SILENT, p.ringer)
        p.disconnectEarbuds(); assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun featureDisabledIgnoresEverything() {
        val p = phone(); p.enabled = false; p.at("2026-12-07 23:00")
        p.silentAlarm(); p.connectEarbuds(); p.disconnectEarbuds()
        assertEquals(RingerAction.NORMAL, p.ringer); assertFalse(p.state.quietActive)
    }

    @Test fun restoreDisabledKeepsQuietOnWeekdays() {
        val p = phone(); p.restoreEnabled = false; p.at("2026-12-07 23:00"); p.silentAlarm()
        p.at("2026-12-08 08:00"); p.ringAlarm()
        assertTrue(p.state.quietActive); assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun quietWindowMath() {
        fun w(s: String) = ScheduleRules.inQuietWindow(23, 0, 8, 0, f.parse(s)!!.time, tz)
        assertTrue(w("2026-12-07 23:00")); assertTrue(w("2026-12-08 03:00")); assertTrue(w("2026-12-08 07:59"))
        assertFalse(w("2026-12-08 08:00")); assertFalse(w("2026-12-05 15:00")); assertFalse(w("2026-12-07 22:59"))
    }

    @Test fun audioTypeClassification() {
        // 藍牙 SCO(7)/A2DP(8)/助聽器(23)/BLE 耳機(26)/BLE 喇叭(27)
        listOf(7, 8, 23, 26, 27).forEach { assertTrue(QuietPolicy.isBtAudioType(it)) }
        // 內建喇叭(2)、有線耳機(3,4)、USB(11)、藍牙廣播(30) 不算
        listOf(1, 2, 3, 4, 11, 22, 30).forEach { assertFalse(QuietPolicy.isBtAudioType(it)) }
    }
}
