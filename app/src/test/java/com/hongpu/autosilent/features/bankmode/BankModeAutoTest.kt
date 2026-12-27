package com.hongpu.autosilent.features.bankmode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BankModeAutoTest {
    private val own = "com.hongpu.autosilent"
    private val watchedApp = "com.example.finance.app"
    private val smsApp = "com.google.android.apps.messaging"
    private val launcher = "com.sec.android.app.launcher"

    private fun cfg(delaySec: Int = 15, enabled: Boolean = true, pkgs: Set<String> = setOf(watchedApp)) =
        AutoPauseConfig(enabled = enabled, watchedPackages = pkgs, resumeDelaySeconds = delaySec)

    @Test fun triggerMatchesOnlyWatchedAppsExcludingSelf() {
        val c = cfg()
        assertTrue(AutoPauseTrigger.shouldAutoPause(watchedApp, own, c, alreadyPaused = false))
        assertFalse(AutoPauseTrigger.shouldAutoPause(smsApp, own, c, alreadyPaused = false))
        assertFalse(AutoPauseTrigger.shouldAutoPause(own, own, cfg(pkgs = setOf(own, watchedApp)), alreadyPaused = false))
        assertFalse(AutoPauseTrigger.shouldAutoPause(null, own, c, alreadyPaused = false))
        assertFalse(AutoPauseTrigger.shouldAutoPause(watchedApp, own, c, alreadyPaused = true))
        assertFalse(AutoPauseTrigger.shouldAutoPause(watchedApp, own, cfg(enabled = false), alreadyPaused = false))
    }

    @Test fun resumesAfterDefault15sAndResetsCountdownWhenReturningFromOtpSms() {
        val eng = AutoResumeEngine(watchedApp, own)
        val c = cfg(delaySec = 15)
        var t = 100_000L

        // 還在名單內 App
        assertFalse(eng.tick(t, watchedApp, true, c, isAutoPaused = true).shouldResume)

        // 切去簡訊看 OTP 驗證碼（離開第 0 秒）
        t += 1_000L
        val r0 = eng.tick(t, smsApp, true, c, isAutoPaused = true)
        assertFalse(r0.shouldResume)
        assertEquals(15_000L, r0.remainingMs)

        // 第 10 秒仍在簡訊：尚未滿 15 秒
        t += 10_000L
        val r10 = eng.tick(t, null, true, c, isAutoPaused = true)
        assertFalse(r10.shouldResume)
        assertEquals(5_000L, r10.remainingMs)

        // 第 11 秒切回名單內 App：倒數歸零！
        t += 1_000L
        assertFalse(eng.tick(t, watchedApp, true, c, isAutoPaused = true).shouldResume)
        assertEquals(null, eng.leftAtMs)

        // 再次離開到桌面
        t += 5_000L
        assertFalse(eng.tick(t, launcher, true, c, isAutoPaused = true).shouldResume)
        // 14 秒後仍未滿 15 秒
        t += 14_000L
        assertFalse(eng.tick(t, null, true, c, isAutoPaused = true).shouldResume)
        // 滿 15 秒 → 觸發自動恢復！
        t += 1_000L
        assertTrue(eng.tick(t, null, true, c, isAutoPaused = true).shouldResume)
    }

    @Test fun nullQueryEventsPreservesWatchedForegroundAndDoesNotFalselyResume() {
        val eng = AutoResumeEngine(watchedApp, own)
        val c = cfg(delaySec = 5)
        var t = 50_000L

        // 連續 2 分鐘 queryEvents 沒有新切換事件（使用者一直停在名單內 App 內操作）
        repeat(60) {
            t += 2_000L
            val out = eng.tick(t, null, true, c, isAutoPaused = true)
            assertFalse("must stay paused while no new foreground event", out.shouldResume)
        }
        assertEquals(watchedApp, eng.lastKnownForegroundPkg)
        assertEquals(null, eng.leftAtMs)
    }

    @Test fun transientSystemUiAndOwnPackageDoNotOverwriteForeground() {
        val eng = AutoResumeEngine(watchedApp, own)
        val c = cfg(delaySec = 5)
        var t = 10_000L

        t += 2_000L
        assertFalse(eng.tick(t, "com.android.systemui", true, c, isAutoPaused = true).shouldResume)
        assertEquals(watchedApp, eng.lastKnownForegroundPkg)

        t += 10_000L
        assertFalse(eng.tick(t, own, true, c, isAutoPaused = true).shouldResume)
        assertEquals(watchedApp, eng.lastKnownForegroundPkg)
    }

    @Test fun manualPauseNeverTriggersAutoResume() {
        val eng = AutoResumeEngine(null, own)
        val c = cfg(delaySec = 5)
        var t = 10_000L

        assertFalse(eng.tick(t, launcher, true, c, isAutoPaused = false).shouldResume)
        t += 60_000L
        assertFalse(eng.tick(t, launcher, true, c, isAutoPaused = false).shouldResume)
    }

    @Test fun delayOptions5_15_30WorkAndInvalidSanitizesTo15() {
        assertEquals(5, AutoPauseConfig.sanitizeDelay(5))
        assertEquals(15, AutoPauseConfig.sanitizeDelay(15))
        assertEquals(30, AutoPauseConfig.sanitizeDelay(30))
        assertEquals(15, AutoPauseConfig.sanitizeDelay(99))

        for (sec in listOf(5, 15, 30)) {
            val eng = AutoResumeEngine(watchedApp, own)
            val c = cfg(delaySec = sec)
            val start = 10_000L
            assertFalse(eng.tick(start, launcher, true, c, isAutoPaused = true).shouldResume)
            assertFalse(eng.tick(start + sec * 1000L - 1L, null, true, c, isAutoPaused = true).shouldResume)
            assertTrue(eng.tick(start + sec * 1000L, null, true, c, isAutoPaused = true).shouldResume)
        }
    }

    @Test fun longScreenOffResumesCleanlyAfterWakeOnNonWatchedApp() {
        val eng = AutoResumeEngine(watchedApp, own)
        val c = cfg(delaySec = 15)
        var t = 10_000L

        // 鎖屏 5 分鐘：鎖屏期間不提前恢復
        assertFalse(eng.tick(t, watchedApp, false, c, isAutoPaused = true).shouldResume)
        t += 5 * 60_000L
        assertFalse(eng.tick(t, launcher, false, c, isAutoPaused = true).shouldResume)

        // 亮屏且已在桌面：開始倒數 15 秒後正常恢復
        t += 1_000L
        assertFalse(eng.tick(t, launcher, true, c, isAutoPaused = true).shouldResume)
        t += 15_000L
        assertTrue(eng.tick(t, null, true, c, isAutoPaused = true).shouldResume)
    }
}
