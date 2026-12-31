package com.hongpu.autosilent.features.scrollguard

import org.junit.Assert.*
import org.junit.Test

class ScrollGuardV233Test {
    private val day = "2026-12-31"
    private val cfg = ScrollGuardConfig(enabled = true)
    private fun id(s: String) = "com.instagram.android:id/$s"
    private fun node(s: String, selected: Boolean = false) = IgNodeSignal(viewId = id(s), selected = selected)

    private fun ig(nodes: List<IgNodeSignal>, legacy: List<String> = emptyList()): ScreenContext =
        ScreenContext(
            packageName = GuardApp.INSTAGRAM.pkg,
            className = "com.instagram.mainactivity.InstagramMainActivity",
            viewIds = legacy,
            igDirectScanned = InstagramDirectLogic.detect(nodes),
        )

    private val inbox = ig(listOf(node("direct_tab", true), node("direct_inbox_recycler_view")))
    private val chat = ig(listOf(
        node("direct_thread_header"),
        node("clips_viewer_view_pager"),
        IgNodeSignal(viewId = id("row_thread_composer_edittext"), editable = true, hint = "Message…"),
    ))
    private val feed = ig(
        listOf(node("feed_tab", true), node("direct_tab"), node("action_bar_inbox_button"), node("feed_video")),
        legacy = listOf(id("direct_tab"), id("feed_video")),
    )
    private val reels = ig(listOf(node("clips_tab", true), node("clips_viewer_view_pager")))

    private fun night(ctx: ScreenContext, c: ScrollGuardConfig = cfg, showing: Boolean = false) = NightGuardInput(
        guardActive = c.enabled && !ctx.masterPaused,
        nightEnabled = true,
        inWindow = true,
        interactiveUnlocked = ctx.screenInteractive,
        excluded = NightGuardLogic.isExcludedPackage(ctx.packageName, "com.hongpu.autosilent"),
        overlayShowing = showing,
        inWatchedApp = NightGuardLogic.isWatchedForeground(ctx, c),
        igDirect = ContextClassifier.classifyWithApp(ctx, c.watchedApps).igDirect,
    )

    @Test fun detectsInstagramInboxThreadsAndSharedMediaWithoutKeyboard() {
        assertTrue(ContextClassifier.isInstagramDirect(inbox))
        assertTrue(ContextClassifier.isInstagramDirect(chat))
        assertTrue(ContextClassifier.isInstagramDirect(ig(listOf(
            IgNodeSignal(className = "android.widget.EditText", editable = true, hint = "傳送訊息…"),
        ))))
        assertTrue(InstagramDirectLogic.detect(listOf(node("clips_sent_by"), node("clips_viewer_view_pager"))))
        assertTrue(InstagramDirectLogic.detect(emptyList(), windowTitle = "Messages"))
        assertTrue(InstagramDirectLogic.detect(listOf(
            IgNodeSignal(inTopArea = true, uiLabel = "訊息"),
            IgNodeSignal(uiLabel = "要求"),
        )))
        assertTrue(InstagramDirectLogic.detect(listOf(IgNodeSignal(className = "com.instagram.direct.DirectThreadFragment"))))
        assertFalse(ContextClassifier.isInstagramDirect(feed))
        assertFalse(ContextClassifier.isInstagramDirect(reels))
        assertFalse(InstagramDirectLogic.detect(listOf(
            node("feed_tab", true), node("direct_tab"), node("direct_inbox_recycler_view"),
        )))
        assertFalse(InstagramDirectLogic.detect(listOf(
            node("clips_tab", true),
            IgNodeSignal(editable = true, hint = "Add a comment…"),
            IgNodeSignal(uiLabel = "messages"),
        )))
        assertFalse(InstagramDirectLogic.detect(listOf(
            node("reel_viewer_root"),
            IgNodeSignal(editable = true, hint = "Send message…"),
        )))
        assertNull(InstagramDirectLogic.relevantLabel("a private message from someone"))
        assertEquals(ScreenActivity.ACTIVE_VIDEO, ContextClassifier.classify(feed, cfg.watchedApps))
    }

    @Test fun daytimeInstagramDirectDoesNotCountAndLeavingRestoresCounting() {
        val e = ScrollGuardEngine(initialDayKey = day)
        var t = 100_000L
        for (ctx in listOf(inbox, chat)) {
            repeat(240) {
                t += 1000
                val cls = ContextClassifier.classifyWithApp(ctx, cfg.watchedApps)
                assertTrue(cls.igDirect)
                assertFalse(e.tick(t, day, cls, cfg).shouldTriggerBlock)
            }
        }
        assertEquals(0L, e.accumulatedMsFor(GuardApp.INSTAGRAM))

        val f = ContextClassifier.classifyWithApp(feed, cfg.watchedApps)
        t += 1000
        e.tick(t, day, f, cfg) // transition tick
        assertEquals(0L, e.accumulatedMsFor(GuardApp.INSTAGRAM))
        repeat(30) { t += 1000; assertFalse(e.tick(t, day, f, cfg).shouldTriggerBlock) }
        assertEquals(30_000L, e.accumulatedMsFor(GuardApp.INSTAGRAM))

        t += 1000
        e.tick(t, day, ContextClassifier.classifyWithApp(chat, cfg.watchedApps), cfg)
        t += 1000
        e.tick(t, day, f, cfg)
        assertEquals(30_000L, e.accumulatedMsFor(GuardApp.INSTAGRAM))
        var blocked = false
        repeat(151) { t += 1000; if (e.tick(t, day, f, cfg).shouldTriggerBlock) blocked = true }
        assertTrue(blocked)
    }

    @Test fun instagramDirectFromNotificationBypassesImmediateAndCooldownUntilLeaving() {
        val immediate = cfg.copy(appLimitMinutes = cfg.appLimitMinutes + (GuardApp.INSTAGRAM to 0))
        val dm = ContextClassifier.classifyWithApp(chat, immediate.watchedApps)
        val r = ContextClassifier.classifyWithApp(reels, immediate.watchedApps)

        val e1 = ScrollGuardEngine(initialDayKey = day)
        assertFalse(e1.tick(10_000, day, dm, immediate).shouldTriggerBlock)
        assertFalse(e1.tick(11_000, day, dm, immediate).shouldTriggerBlock)
        assertTrue(e1.tick(12_000, day, r, immediate).shouldTriggerBlock)

        val e2 = ScrollGuardEngine(initialDayKey = day, initialCooldownUntil = mapOf(GuardApp.INSTAGRAM to 900_000L))
        assertFalse(e2.tick(10_000, day, dm, cfg).shouldTriggerBlock)
        assertTrue(e2.isInCooldown(GuardApp.INSTAGRAM, 11_000))
        val left = e2.tick(12_000, day, r, cfg)
        assertTrue(left.shouldTriggerBlock)
        assertTrue(left.triggeredCooldownRemainingMs > 0)
        val back = e2.tick(13_000, day, dm, cfg)
        assertTrue(back.shouldDismissBlock)
        assertFalse(e2.blocking)
    }

    @Test fun otherAppsKeepExistingImmediateAndCooldownBehavior() {
        val immediate = cfg.copy(appLimitMinutes = cfg.appLimitMinutes + (GuardApp.THREADS to 0))
        val threads = ContextClassifier.classifyWithApp(
            ScreenContext(GuardApp.THREADS.pkg, imeVisible = true, viewIds = listOf("com.instagram.barcelona:id/direct_thread")),
            immediate.watchedApps,
        )
        assertFalse(threads.igDirect)
        assertEquals(ScreenActivity.PAUSED_CREATING_OR_MESSAGING, threads.activity)
        assertTrue(ScrollGuardEngine(initialDayKey = day).tick(10_000, day, threads, immediate).shouldTriggerBlock)

        val yt = ContextClassifier.classifyWithApp(ScreenContext(GuardApp.YOUTUBE.pkg, viewIds = listOf("com.google.android.youtube:id/comment_composer")), cfg.watchedApps)
        assertEquals(ScreenActivity.PAUSED_CREATING_OR_MESSAGING, yt.activity)
        val cooldown = ScrollGuardEngine(initialDayKey = day, initialCooldownUntil = mapOf(GuardApp.YOUTUBE to 100_000L))
        assertTrue(cooldown.tick(10_000, day, yt, cfg).shouldTriggerBlock)
    }

    @Test fun nightOnlyBlocksEnabledWatchedAppsAndExemptsInstagramDirect() {
        val e = NightGuardEngine()
        var t = 1_000_000L
        for (ctx in listOf(
            ScreenContext("com.sec.android.app.launcher"),
            ScreenContext("com.android.chrome"),
            ScreenContext(null),
            ScreenContext(null, screenInteractive = false),
            inbox, chat,
        )) {
            t += 1000
            assertEquals(ctx.packageName, NightAction.NONE, e.evaluate(t, night(ctx)))
        }
        for (app in GuardApp.values()) {
            val ctx = ScreenContext(app.pkg)
            val disabled = cfg.copy(watchedApps = cfg.watchedApps - app)
            assertEquals(NightAction.NONE, NightGuardEngine().evaluate(t, night(ctx, disabled)))
            assertEquals(NightAction.TRIGGER, NightGuardEngine().evaluate(t, night(ctx)))
        }
        assertEquals(NightAction.TRIGGER, e.evaluate(t + 1000, night(reels)))
        // 從阻擋畫面透過通知進入 IG 私訊：收掉阻擋，離開私訊再擋
        assertEquals(NightAction.DISMISS, e.evaluate(t + 2000, night(chat, showing = true)))
        assertEquals(NightAction.NONE, e.evaluate(t + 3000, night(chat)))
        assertEquals(NightAction.TRIGGER, e.evaluate(t + 4000, night(feed)))
    }

    @Test fun nightStopGoesHomeAndNightGrantLastsFiveMinutes() {
        assertEquals(NightStopAction.GO_HOME, NightGuardLogic.STOP_ACTION)
        assertEquals("Back to Home", NightGuardLogic.STOP_BUTTON_TEXT)
        val home = ScreenContext("com.sec.android.app.launcher")
        val yt = ScreenContext(GuardApp.YOUTUBE.pkg)
        val e = NightGuardEngine()
        val t = 2_000_000L

        assertEquals(NightAction.TRIGGER, e.evaluate(t, night(yt)))
        e.onStopped()
        assertEquals(NightAction.NONE, e.evaluate(t + 1000, night(home)))
        assertEquals(NightAction.TRIGGER, e.evaluate(t + 2000, night(feed)))

        e.onUnlocked(t + 3000)
        assertEquals(NightAction.NONE, e.evaluate(t + 4000, night(chat)))
        assertEquals(NightAction.NONE, e.evaluate(t + 3000 + NightGuardLogic.INTERVAL_MS - 1, night(yt)))
        val expired = t + 3000 + NightGuardLogic.INTERVAL_MS
        assertEquals(NightAction.NONE, e.evaluate(expired, night(home)))
        assertEquals(NightAction.NONE, e.evaluate(expired + 1000, night(inbox)))
        assertEquals(NightAction.TRIGGER, e.evaluate(expired + 2000, night(yt)))

        // 未通過就關螢幕
        assertEquals(NightAction.DISMISS, e.evaluate(expired + 3000, night(ScreenContext(null, screenInteractive = false), showing = true)))
        assertEquals(NightAction.NONE, e.evaluate(expired + 4000, night(home)))
        assertEquals(NightAction.TRIGGER, e.evaluate(expired + 5000, night(ScreenContext(GuardApp.THREADS.pkg))))

        // 未通過時自行離開到桌面
        assertEquals(NightAction.DISMISS, e.evaluate(expired + 6000, night(home, showing = true)))
        assertEquals(NightAction.TRIGGER, e.evaluate(expired + 7000, night(yt)))
    }
}
