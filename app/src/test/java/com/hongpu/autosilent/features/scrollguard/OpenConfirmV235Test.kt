package com.hongpu.autosilent.features.scrollguard

import org.junit.Assert.*
import org.junit.Test

class OpenConfirmV235Test {
    private class Sim(var cfg: ScrollGuardConfig = ScrollGuardConfig(enabled = true)) {
        val engine = ScrollGuardEngine(initialDayKey = "d")
        val confirm = OpenConfirmEngine()
        val night = NightGuardEngine()
        var t = 100_000L
        var overlay = "none"
        var nightMode = false
        var excluded = false
        var lastOut: TickOutcome? = null

        fun step(app: GuardApp?, direct: Boolean = false, excluded: Boolean = this.excluded, dt: Long = 1000L): String {
            t += dt
            val ctx = ScreenContext(app?.pkg, igDirectScanned = if (app == GuardApp.INSTAGRAM) direct else null)
            var cls = ContextClassifier.classifyWithApp(ctx, cfg.watchedApps)
            if (confirm.showingApp != null && confirm.showingApp == app && !direct) {
                cls = cls.copy(activity = ScreenActivity.PAUSED_CREATING_OR_MESSAGING)
            }
            val out = engine.tick(t, "d", cls, cfg)
            lastOut = out
            if (out.shouldDismissBlock && !out.shouldTriggerBlock && confirm.showingApp == null) overlay = "none"
            val fg = app?.takeIf { cfg.isWatching(it) }
            val na = night.evaluate(t, NightGuardInput(
                guardActive = cfg.enabled,
                nightEnabled = true,
                inWindow = nightMode,
                interactiveUnlocked = true,
                excluded = excluded,
                overlayShowing = overlay == "block" || overlay == "night",
                inWatchedApp = fg != null,
                igDirect = direct,
            ))
            if (direct && overlay != "none") {
                overlay = "none"
            }
            if (na == NightAction.TRIGGER) {
                confirm.onHiddenExternally()
                overlay = "night"
            } else if (out.shouldTriggerBlock) {
                confirm.onHiddenExternally()
                overlay = "block"
            }
            when (confirm.evaluate(t, OpenConfirmInput(
                app = fg,
                config = cfg,
                igDirectOrSettling = cls.igDirect,
                excluded = excluded,
                blocking = engine.blocking || night.blocking,
            ))) {
                OpenConfirmAction.SHOW -> {
                    assertEquals("確認畫面不可與其他覆蓋層重疊", "none", overlay)
                    overlay = "confirm"
                }
                OpenConfirmAction.HIDE -> if (overlay == "confirm") overlay = "none"
                OpenConfirmAction.NONE -> Unit
            }
            return overlay
        }

        fun cont(app: GuardApp) {
            assertEquals("confirm", overlay)
            confirm.onContinue(app)
            overlay = "none"
        }
    }

    @Test fun showsImmediatelyWhenEnteringEveryEnabledMonitoredApp() {
        for (app in listOf(GuardApp.INSTAGRAM, GuardApp.THREADS, GuardApp.YOUTUBE, GuardApp.FACEBOOK)) {
            val s = Sim()
            assertEquals("none", s.step(null))
            assertEquals(app.name, "confirm", s.step(app))
            assertEquals(app, s.confirm.showingApp)
        }
        val s = Sim()
        s.cfg = s.cfg.copy(appLimitMinutes = s.cfg.appLimitMinutes + (GuardApp.BATTLE_CATS to 3))
        assertEquals("confirm", s.step(GuardApp.BATTLE_CATS))
    }

    @Test fun questionAndButtonsMatchRequestedText() {
        assertEquals("你的眼睛要壞掉了，確定要繼續嗎？", OpenConfirmEngine.QUESTION)
        assertEquals("Continue", OpenConfirmEngine.CONTINUE)
        assertEquals("Back to Home", OpenConfirmEngine.BACK_HOME)
        assertTrue(ScrollGuardConfig().openConfirmEnabled)
    }

    @Test fun briefLeaveDoesNotRepeatConfirmation() {
        val s = Sim()
        assertEquals("confirm", s.step(GuardApp.YOUTUBE))
        s.cont(GuardApp.YOUTUBE)
        assertEquals("none", s.step(GuardApp.YOUTUBE))
        s.step(null)
        s.t += 30_000L
        assertEquals("none", s.step(GuardApp.YOUTUBE))
    }

    @Test fun leavingForResetThresholdShowsAgain() {
        val s = Sim()
        s.step(GuardApp.THREADS)
        s.cont(GuardApp.THREADS)
        s.step(null)
        assertEquals("confirm", s.step(GuardApp.THREADS, dt = ScrollGuardEngine.LEAVE_RESET_SESSION_MS))
    }

    @Test fun screenOffUsesSameThreshold() {
        val s = Sim()
        s.step(GuardApp.FACEBOOK)
        s.cont(GuardApp.FACEBOOK)
        s.confirm.onLeaveAll(s.t)
        assertEquals("none", s.step(GuardApp.FACEBOOK, dt = 59_000L))
        s.confirm.onLeaveAll(s.t)
        assertEquals("confirm", s.step(GuardApp.FACEBOOK, dt = 60_000L))
    }

    @Test fun switchingToAnotherMonitoredAppAsksSeparately() {
        val s = Sim()
        s.step(GuardApp.YOUTUBE)
        s.cont(GuardApp.YOUTUBE)
        assertEquals("confirm", s.step(GuardApp.THREADS))
        assertEquals(GuardApp.THREADS, s.confirm.showingApp)
        s.cont(GuardApp.THREADS)
        assertEquals("none", s.step(GuardApp.YOUTUBE))
    }

    @Test fun continueClosesAndOriginalTimerStillBlocks() {
        val s = Sim(ScrollGuardConfig(enabled = true, appLimitMinutes = GuardApp.values().associateWith { 1 }))
        assertEquals("confirm", s.step(GuardApp.BATTLE_CATS))
        repeat(5) { assertEquals("confirm", s.step(GuardApp.BATTLE_CATS)) }
        assertEquals(0L, s.engine.accumulatedMsFor(GuardApp.BATTLE_CATS))
        s.cont(GuardApp.BATTLE_CATS)
        var result = "none"
        for (i in 1..60) {
            result = s.step(GuardApp.BATTLE_CATS)
            if (result != "none") break
        }
        assertEquals("block", result)
        assertEquals(GuardApp.BATTLE_CATS, s.engine.activeBlockingApp)
    }

    @Test fun backToHomeDoesNotWriteCooldownAndAsksAgainOnReentry() {
        val s = Sim()
        s.step(GuardApp.INSTAGRAM)
        s.confirm.onBackToHome(GuardApp.INSTAGRAM, s.t)
        s.overlay = "none"
        assertEquals(0L, s.engine.cooldownUntilFor(GuardApp.INSTAGRAM))
        assertFalse(s.engine.isInCooldown(GuardApp.INSTAGRAM, s.t))
        assertEquals("none", s.step(null))
        assertEquals("confirm", s.step(GuardApp.INSTAGRAM, dt = 5_000L))
        assertEquals(0L, s.engine.cooldownUntilFor(GuardApp.INSTAGRAM))
    }

    @Test fun immediateBlockTakesPriorityWithoutStackedConfirmation() {
        val s = Sim()
        assertEquals("block", s.step(GuardApp.BATTLE_CATS))
        assertNull(s.confirm.showingApp)
        s.engine.onUnlocked(GuardApp.BATTLE_CATS, null, s.cfg, false)
        s.overlay = "none"
        assertEquals("none", s.step(GuardApp.BATTLE_CATS))
    }

    @Test fun cooldownAndNightBlockTakePriority() {
        val c = Sim()
        c.engine.onStoppedToHome(GuardApp.YOUTUBE, c.t, c.cfg)
        assertEquals("block", c.step(GuardApp.YOUTUBE))
        assertTrue((c.lastOut?.triggeredCooldownRemainingMs ?: 0L) > 0L)

        val n = Sim()
        n.nightMode = true
        assertEquals("night", n.step(GuardApp.THREADS))
        assertNull(n.confirm.showingApp)
        n.night.onUnlocked(n.t)
        n.engine.onUnlocked(GuardApp.THREADS, null, n.cfg, false)
        n.overlay = "none"
        assertEquals("none", n.step(GuardApp.THREADS))
    }

    @Test fun nightBlockReplacesExistingConfirmation() {
        val s = Sim()
        assertEquals("confirm", s.step(GuardApp.YOUTUBE))
        s.nightMode = true
        assertEquals("night", s.step(GuardApp.YOUTUBE))
        assertNull(s.confirm.showingApp)
    }

    @Test fun nightGracePeriodStillShowsOpeningConfirmation() {
        val s = Sim()
        s.nightMode = true
        s.night.onUnlocked(s.t)
        assertEquals("confirm", s.step(GuardApp.YOUTUBE))
        s.cont(GuardApp.YOUTUBE)
        assertEquals("none", s.step(GuardApp.YOUTUBE))
    }

    @Test fun instagramDirectDoesNotPromptUntilLeavingDirect() {
        val s = Sim()
        assertEquals("none", s.step(GuardApp.INSTAGRAM, direct = true))
        repeat(70) { assertEquals("none", s.step(GuardApp.INSTAGRAM, direct = true)) }
        assertEquals("confirm", s.step(GuardApp.INSTAGRAM))
        s.cont(GuardApp.INSTAGRAM)
        assertEquals("none", s.step(GuardApp.INSTAGRAM, direct = true))
        assertEquals("none", s.step(GuardApp.INSTAGRAM))
    }

    @Test fun enteringDirectMessagesHidesConfirmation() {
        val s = Sim()
        assertEquals("confirm", s.step(GuardApp.INSTAGRAM))
        assertEquals("none", s.step(GuardApp.INSTAGRAM, direct = true))
        assertNull(s.confirm.showingApp)
        assertEquals("confirm", s.step(GuardApp.INSTAGRAM))
    }

    @Test fun disabledSwitchesAndUnwatchedAppsDoNotPrompt() {
        val off = Sim(ScrollGuardConfig(enabled = true, openConfirmEnabled = false))
        assertEquals("none", off.step(GuardApp.YOUTUBE))

        val guardOff = Sim(ScrollGuardConfig(enabled = false))
        assertEquals("none", guardOff.step(GuardApp.YOUTUBE))

        val unwatched = Sim(ScrollGuardConfig(enabled = true, watchedApps = setOf(GuardApp.THREADS)))
        assertEquals("none", unwatched.step(GuardApp.YOUTUBE))

        val s = Sim()
        assertEquals("confirm", s.step(GuardApp.YOUTUBE))
        s.cfg = s.cfg.copy(openConfirmEnabled = false)
        assertEquals("none", s.step(GuardApp.YOUTUBE))
    }

    @Test fun callsAndLineCaptureSuppressConfirmationUntilFinished() {
        val s = Sim()
        assertEquals("none", s.step(GuardApp.YOUTUBE, excluded = true))
        assertEquals("confirm", s.step(GuardApp.YOUTUBE, excluded = false))
        assertEquals("none", s.step(GuardApp.YOUTUBE, excluded = true))
        assertEquals("confirm", s.step(GuardApp.YOUTUBE, excluded = false))
    }
}
