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
        var override = true
        var enabled = true
        var restoreEnabled = true
        var now = 0L
        fun at(s: String) { now = f.parse(s)!!.time }
        val ctx get() = QuietPolicy.timeCtx(23, 0, 8, 0, restoreEnabled, now, tz)
        private fun apply(d: Decision) {
            state = d.state
            if (d.ringer != RingerAction.KEEP) ringer = d.ringer
        }
        fun silentAlarm() { if (enabled) apply(QuietPolicy.onSilentAlarm(state, bt, override, ctx)) }
        fun ringAlarm() {
            if (enabled) apply(QuietPolicy.onRingAlarm(state, bt, ScheduleRules.isWeekend(now, tz), restoreEnabled))
        }
        /** 對應 AutoSilent.reconcile（打開 App／更新／開機／開關／藍牙事件都走這裡） */
        fun reconcile() {
            if (!enabled) return
            apply(QuietPolicy.reconcile(state, true, override, ctx, bt, ringer == RingerAction.NORMAL))
        }
        /** 藍牙事件：開關關閉時接收器直接忽略 */
        private fun event() { if (enabled && override) reconcile() }
        fun connectEarbuds() { bt = true; event() }
        fun disconnectEarbuds() { bt = false; event() }
        fun connectWatch() { event() }     // 手錶不影響 bt（bt 仍是原值）
        fun disconnectWatch() { event() }
        fun manualNormal() { ringer = RingerAction.NORMAL }
        fun manualSilent() { ringer = RingerAction.SILENT }
        fun isQuiet() = QuietPolicy.isQuiet(state, enabled, ctx)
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
    private fun Phone.disconnectEarbudsKeepingOther() { bt = true; reconcile() } /* 事件進來，重新查詢仍為 true */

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
        p.state = p.state.copy(lastBt = true, normalizedByBt = false); p.bt = false; p.disconnectEarbuds()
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

    // ---------- v2.5：靜音期間由時間推算（修正 23:00 之後才更新／開啟時認不出來） ----------

    @Test fun updateAt2318WithEarbudsOnAndSilent_recognizedAndRestoresNormal() {
        // 宏浦的情況：v2.3 在 23:00 已靜音，23:18 更新成新版，旗標從沒設過、耳機已連線
        val p = phone(); p.at("2026-12-11 23:18"); p.ringer = RingerAction.SILENT; p.bt = true
        assertFalse(p.state.quietActive)
        assertTrue(p.isQuiet())                       // 光看時間就認得出來（UI 顯示用）
        p.reconcile()                                 // MY_PACKAGE_REPLACED／開 App
        assertTrue(p.state.quietActive)
        assertEquals(RingerAction.NORMAL, p.ringer)   // 耳機連著 → 立刻響鈴
        p.at("2026-12-11 23:50"); p.disconnectEarbuds()
        assertEquals(RingerAction.SILENT, p.ringer)   // 斷線 → 回靜音
    }

    @Test fun openAt0230NeverSet_recognizedAsQuietAcrossMidnight() {
        val p = phone(); p.at("2026-12-12 02:30"); p.ringer = RingerAction.SILENT
        assertTrue(p.isQuiet())
        p.reconcile()
        assertTrue(p.state.quietActive); assertEquals(RingerAction.SILENT, p.ringer) // 沒耳機：不亂動
        p.connectEarbuds(); assertEquals(RingerAction.NORMAL, p.ringer)
        p.disconnectEarbuds(); assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun btEventAt0230NeverSet_worksToo() {
        val p = phone(); p.at("2026-12-12 02:30"); p.ringer = RingerAction.SILENT
        p.connectEarbuds()                            // 第一個事件就是連線（旗標從未設過）
        assertEquals(RingerAction.NORMAL, p.ringer); assertTrue(p.state.quietActive)
    }

    @Test fun openingAppWithoutEarbudsAtNightDoesNotChangeRinger() {
        val p = phone(); p.at("2026-12-11 23:18"); p.ringer = RingerAction.NORMAL // 他自己開著鈴聲
        p.reconcile()
        assertEquals(RingerAction.NORMAL, p.ringer)   // 不會被突然靜音
        assertTrue(p.state.quietActive)
    }

    @Test fun trackedStateIsNotForcedWhenOpeningAppAgain() {
        // 耳機連著、已切響鈴；之後他手動切靜音；再開 App 不應被強制改回響鈴
        val p = phone(); p.at("2026-12-11 23:18"); p.ringer = RingerAction.SILENT; p.bt = true; p.reconcile()
        p.manualSilent(); p.reconcile()
        assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun weekdayDaytimeIsNotQuietAndDisconnectDoesNotSilence() {
        val p = phone(); p.at("2026-12-10 10:00")     // 週四
        assertFalse(p.isQuiet())
        p.reconcile(); assertFalse(p.state.quietActive); assertEquals(RingerAction.NORMAL, p.ringer)
        p.ringer = RingerAction.SILENT                // 白天他自己切了靜音，開 App 也不會被動到
        p.reconcile(); assertEquals(RingerAction.SILENT, p.ringer)
        p.connectEarbuds(); p.disconnectEarbuds()
        assertEquals(RingerAction.SILENT, p.ringer)   // 沒有任何自動切換
        p.manualNormal(); p.connectEarbuds(); p.disconnectEarbuds()
        assertEquals(RingerAction.NORMAL, p.ringer)   // 斷線不會靜音
    }

    @Test fun weekdayAfterRestoreTimeStaleFlagIsCleared() {
        // 週一 08:00 的鬧鐘沒響（例如關機）：週一 10:00 旗標還在，也不能算靜音期間
        val p = phone(); p.at("2026-12-06 23:00"); p.silentAlarm()  // 週日晚
        p.at("2026-12-07 10:00")
        assertFalse(p.isQuiet())
        p.reconcile(); assertFalse(p.state.quietActive)
        p.connectEarbuds(); p.disconnectEarbuds(); assertEquals(RingerAction.SILENT, p.ringer.also { /* 手機維持原狀 */ })
    }

    @Test fun saturday10amStillSilentFromFridayIsQuiet() {
        val p = phone(); p.at("2026-12-11 23:00"); p.silentAlarm()  // 週五晚
        p.at("2026-12-12 08:00"); p.ringAlarm()                     // 週六：不恢復
        p.at("2026-12-12 10:00")
        assertTrue(p.isQuiet()); p.reconcile(); assertTrue(p.state.quietActive)
        assertEquals(RingerAction.SILENT, p.ringer)
        p.connectEarbuds(); assertEquals(RingerAction.NORMAL, p.ringer)
        p.disconnectEarbuds(); assertEquals(RingerAction.SILENT, p.ringer)
    }

    @Test fun saturday10amContinuationAlsoWhenQuietWasRecognizedLate() {
        // 週五 23:18 才更新（旗標由 reconcile 補記），週六白天仍延續
        val p = phone(); p.at("2026-12-11 23:18"); p.ringer = RingerAction.SILENT; p.reconcile()
        p.at("2026-12-12 10:00")
        assertTrue(p.isQuiet())
    }

    @Test fun saturday10amManuallyUnsilencedExitsQuiet() {
        val p = phone(); p.at("2026-12-11 23:00"); p.silentAlarm()
        p.at("2026-12-12 10:00"); p.manualNormal()
        p.connectEarbuds()
        assertFalse(p.isQuiet()); assertFalse(p.state.quietActive)
        p.disconnectEarbuds(); assertEquals(RingerAction.NORMAL, p.ringer)
        p.reconcile(); assertFalse(p.isQuiet())
        // 當晚 23:00 是新的一輪：照常靜音
        p.at("2026-12-12 23:00"); p.silentAlarm()
        assertEquals(RingerAction.SILENT, p.ringer); assertTrue(p.isQuiet())
    }

    @Test fun dismissedCycleDoesNotAffectLaterNightInSameCycle() {
        // 週六白天已結束這一輪；週日 02:00 屬於「週六晚」這一輪（週六 23:00 之後）→ 是新的一輪
        val p = phone(); p.at("2026-12-11 23:00"); p.silentAlarm()
        p.at("2026-12-12 10:00"); p.manualNormal(); p.connectEarbuds()
        p.at("2026-12-12 23:00"); p.silentAlarm()
        p.at("2026-12-13 02:00"); assertTrue(p.isQuiet())
    }

    @Test fun enablingFeatureDuringWindowRecognizesQuiet() {
        val p = phone(); p.enabled = false; p.at("2026-12-11 23:30"); p.bt = true; p.ringer = RingerAction.SILENT
        assertFalse(p.isQuiet())
        p.enabled = true; p.reconcile()
        assertTrue(p.isQuiet()); assertEquals(RingerAction.NORMAL, p.ringer)
    }

    @Test fun togglingBtOverrideOnDuringWindowWithEarbudsRestoresNormal() {
        val p = phone(); p.override = false; p.at("2026-12-11 23:30"); p.ringer = RingerAction.SILENT; p.bt = true
        p.reconcile(); assertEquals(RingerAction.SILENT, p.ringer)  // 開關關閉：不處理耳機
        p.override = true; p.reconcile()
        assertEquals(RingerAction.NORMAL, p.ringer)
    }

    @Test fun restoreDisabledWeekdayDaytimeContinues() {
        val p = phone(); p.restoreEnabled = false; p.at("2026-12-07 23:00"); p.silentAlarm()
        p.at("2026-12-08 10:00"); assertTrue(p.isQuiet())
    }

    @Test fun cycleKeyBoundaries() {
        fun k(s: String) = ScheduleRules.cycleKey(23, 0, f.parse(s)!!.time, tz)
        assertEquals("2026-12-11", k("2026-12-11 23:00")); assertEquals("2026-12-11", k("2026-12-12 02:30"))
        assertEquals("2026-12-11", k("2026-12-12 22:59")); assertEquals("2026-12-12", k("2026-12-12 23:00"))
    }
}
