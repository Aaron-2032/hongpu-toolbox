package com.hongpu.autosilent.features.scrollguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightGuardTest {
    private fun input(
        guardActive: Boolean = true,
        nightEnabled: Boolean = true,
        inWindow: Boolean = true,
        interactiveUnlocked: Boolean = true,
        excluded: Boolean = false,
        overlayShowing: Boolean = false,
    ) = NightGuardInput(guardActive, nightEnabled, inWindow, interactiveUnlocked, excluded, overlayShowing)

    @Test fun windowBoundariesAndCrossMidnight() {
        assertFalse(NightGuardLogic.inWindow(89, 90, 420))
        assertTrue(NightGuardLogic.inWindow(90, 90, 420))
        assertTrue(NightGuardLogic.inWindow(419, 90, 420))
        assertFalse(NightGuardLogic.inWindow(420, 90, 420))
        assertFalse(NightGuardLogic.inWindow(12 * 60, 90, 420))
        // 跨午夜 23:00–06:00
        assertTrue(NightGuardLogic.inWindow(23 * 60, 23 * 60, 6 * 60))
        assertTrue(NightGuardLogic.inWindow(0, 23 * 60, 6 * 60))
        assertTrue(NightGuardLogic.inWindow(6 * 60 - 1, 23 * 60, 6 * 60))
        assertFalse(NightGuardLogic.inWindow(6 * 60, 23 * 60, 6 * 60))
        assertFalse(NightGuardLogic.inWindow(22 * 60, 23 * 60, 6 * 60))
        assertFalse(NightGuardLogic.inWindow(100, 100, 100))
        assertEquals("01:30", NightGuardLogic.formatMinute(90))
        assertEquals("07:00", NightGuardLogic.formatMinute(420))
        assertTrue(NightGuardConfig().enabled)
    }

    @Test fun firstUseInWindowTriggersImmediatelyThenAgainAfterFiveMinutes() {
        val e = NightGuardEngine()
        val t0 = 1_000_000L
        assertEquals(NightAction.TRIGGER, e.evaluate(t0, input()))
        assertEquals(NightAction.NONE, e.evaluate(t0 + 1000, input(overlayShowing = true)))
        e.onUnlocked(t0 + 20_000)
        assertEquals(t0 + 20_000 + 5 * 60_000L, e.nextAllowedAtMs)
        assertEquals(NightAction.NONE, e.evaluate(t0 + 20_000 + 4 * 60_000L, input()))
        assertEquals(NightAction.NONE, e.evaluate(t0 + 20_000 + 5 * 60_000L - 1, input()))
        assertEquals(NightAction.TRIGGER, e.evaluate(t0 + 20_000 + 5 * 60_000L, input()))
    }

    @Test fun stopOrScreenOffWithoutPassingRetriggersOnNextUnlock() {
        val e = NightGuardEngine()
        val t0 = 5_000_000L
        e.onUnlocked(t0) // 先前通過，仍在 5 分鐘寬限內
        assertEquals(NightAction.TRIGGER, e.evaluate(t0 + 5 * 60_000L, input()))
        e.onStopped()
        assertEquals(0L, e.nextAllowedAtMs)
        // 鎖定中不跳
        assertEquals(NightAction.NONE, e.evaluate(t0 + 5 * 60_000L + 10_000, input(interactiveUnlocked = false)))
        // 再次解鎖立刻跳
        assertEquals(NightAction.TRIGGER, e.evaluate(t0 + 5 * 60_000L + 30_000, input()))

        // 關螢幕
        assertEquals(NightAction.DISMISS, e.evaluate(t0 + 5 * 60_000L + 40_000, input(interactiveUnlocked = false, overlayShowing = true)))
        assertEquals(0L, e.nextAllowedAtMs)
        assertEquals(NightAction.TRIGGER, e.evaluate(t0 + 5 * 60_000L + 60_000, input()))
    }

    @Test fun exclusionsAndSwitchesSuppressNightBlock() {
        val t = 9_000_000L
        assertEquals(NightAction.NONE, NightGuardEngine().evaluate(t, input(excluded = true)))
        assertEquals(NightAction.NONE, NightGuardEngine().evaluate(t, input(guardActive = false)))
        assertEquals(NightAction.NONE, NightGuardEngine().evaluate(t, input(nightEnabled = false)))
        assertEquals(NightAction.NONE, NightGuardEngine().evaluate(t, input(inWindow = false)))
        assertEquals(NightAction.NONE, NightGuardEngine().evaluate(t, input(interactiveUnlocked = false)))
        // 不與個別 App 阻擋疊兩層
        assertEquals(NightAction.NONE, NightGuardEngine().evaluate(t, input(overlayShowing = true)))

        val own = "com.hongpu.autosilent"
        assertTrue(NightGuardLogic.isExcludedPackage(own, own))
        assertTrue(NightGuardLogic.isExcludedPackage("com.samsung.android.dialer", own))
        assertTrue(NightGuardLogic.isExcludedPackage("com.samsung.android.incallui", own))
        assertTrue(NightGuardLogic.isExcludedPackage("com.sec.android.app.clockpackage", own))
        assertTrue(NightGuardLogic.isExcludedPackage("com.google.android.deskclock", own))
        assertFalse(NightGuardLogic.isExcludedPackage("com.sec.android.app.launcher", own))
        assertFalse(NightGuardLogic.isExcludedPackage("com.instagram.android", own))
        assertFalse(NightGuardLogic.isExcludedPackage(null, own))
    }

    @Test fun windowEndDismissesNightOverlayAndPersistedDeadlineSurvivesRecreation() {
        val e = NightGuardEngine()
        val t = 3_000_000L
        assertEquals(NightAction.TRIGGER, e.evaluate(t, input()))
        assertEquals(NightAction.DISMISS, e.evaluate(t + 60_000, input(inWindow = false, overlayShowing = true)))

        val unlocked = NightGuardEngine()
        unlocked.onUnlocked(t)
        val persisted = unlocked.nextAllowedAtMs
        val rebuilt = NightGuardEngine(persisted)
        assertEquals(NightAction.NONE, rebuilt.evaluate(t + 60_000, input()))
        assertEquals(NightAction.TRIGGER, rebuilt.evaluate(persisted, input()))
    }

    @Test fun perAppRulesStillTriggerIndependentlyOfNightEngine() {
        // 個別 App 規則（開就擋）仍由原本引擎判斷；半夜引擎在覆蓋層顯示中不重複觸發
        val cfg = ScrollGuardConfig(enabled = true)
        val e = ScrollGuardEngine(initialDayKey = "2026-12-29")
        val cats = Classification(GuardApp.BATTLE_CATS, ScreenActivity.ACTIVE_VIDEO)
        assertTrue(e.tick(10_000L, "2026-12-29", cats, cfg).shouldTriggerBlock)
        val night = NightGuardEngine()
        assertEquals(NightAction.NONE, night.evaluate(10_000L, input(overlayShowing = true)))
        // 桌面不屬於個別 App 規則，半夜模式也不觸發
        val launcher = Classification(null, ScreenActivity.OUTSIDE)
        assertFalse(e.tick(11_000L, "2026-12-29", launcher, cfg).shouldTriggerBlock)
        assertEquals(NightAction.NONE, night.evaluate(11_000L, input().copy(inWatchedApp = false)))
    }

    @Test fun nightMarqueeIsEnglish() {
        assertFalse(Regex("[\\u4e00-\\u9fff]").containsMatchIn(NightGuardLogic.NIGHT_MARQUEE))
    }
}
