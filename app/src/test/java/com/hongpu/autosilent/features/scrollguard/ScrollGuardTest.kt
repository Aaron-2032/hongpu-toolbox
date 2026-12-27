package com.hongpu.autosilent.features.scrollguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ScrollGuardTest {

    private val allApps = GuardApp.values().toSet()
    private val defaultCfg = ScrollGuardConfig(enabled = true)

    @Test fun battleCatsMatchesAllThreeOfficialPackagesAndDefaultsImmediate() {
        assertEquals(GuardApp.BATTLE_CATS, GuardApp.fromPackage("jp.co.ponos.battlecatstw"))
        assertEquals(GuardApp.BATTLE_CATS, GuardApp.fromPackage("jp.co.ponos.battlecats"))
        assertEquals(GuardApp.BATTLE_CATS, GuardApp.fromPackage("jp.co.ponos.battlecatsen"))
        assertEquals(0, defaultCfg.limitMinutesFor(GuardApp.BATTLE_CATS))
        assertEquals(3, defaultCfg.limitMinutesFor(GuardApp.INSTAGRAM))
        assertEquals(3, defaultCfg.limitMinutesFor(GuardApp.THREADS))
        assertEquals(3, defaultCfg.limitMinutesFor(GuardApp.YOUTUBE))
    }

    @Test fun classifierPausesWhenKeyboardOrEditableFocused() {
        val ime = ScreenContext(GuardApp.INSTAGRAM.pkg, imeVisible = true)
        assertEquals(ScreenActivity.PAUSED_CREATING_OR_MESSAGING, ContextClassifier.classify(ime, allApps))

        val edit = ScreenContext(GuardApp.THREADS.pkg, editableFocused = true)
        assertEquals(ScreenActivity.PAUSED_CREATING_OR_MESSAGING, ContextClassifier.classify(edit, allApps))
    }

    @Test fun classifierDistinguishesMessagingAndCreationFromVideoAndBrowse() {
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, className = "com.instagram.direct.DirectThreadActivity"), allApps),
        )
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, viewIds = listOf("com.instagram.android:id/row_thread_composer_edittext")), allApps),
        )
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext(GuardApp.THREADS.pkg, viewIds = listOf("com.instagram.barcelona:id/barcelona_composer_input")), allApps),
        )
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext(GuardApp.YOUTUBE.pkg, className = "com.google.android.youtube.UploadActivity"), allApps),
        )
        assertEquals(
            ScreenActivity.ACTIVE_VIDEO,
            ContextClassifier.classify(ScreenContext(GuardApp.YOUTUBE.pkg, viewIds = listOf("com.google.android.youtube:id/player_view")), allApps),
        )
        assertEquals(
            ScreenActivity.ACTIVE_VIDEO,
            ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, viewIds = listOf("com.instagram.android:id/clips_viewer_view_pager")), allApps),
        )
        assertEquals(
            ScreenActivity.PASSIVE_BROWSE,
            ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, className = "com.instagram.mainactivity.InstagramMainActivity"), allApps),
        )
        // 貓咪大戰爭（遊戲類）直接以停留前景計算
        assertEquals(
            ScreenActivity.ACTIVE_VIDEO,
            ContextClassifier.classify(ScreenContext("jp.co.ponos.battlecatstw"), allApps),
        )
    }

    @Test fun classifierReturnsOutsideForDisabledAppLockedOrMasterPaused() {
        assertEquals(ScreenActivity.OUTSIDE, ContextClassifier.classify(ScreenContext("com.android.launcher"), allApps))
        assertEquals(ScreenActivity.OUTSIDE, ContextClassifier.classify(ScreenContext(GuardApp.YOUTUBE.pkg), setOf(GuardApp.INSTAGRAM)))
        assertEquals(ScreenActivity.OUTSIDE, ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, screenInteractive = false), allApps))
        assertEquals(ScreenActivity.OUTSIDE, ContextClassifier.classify(ScreenContext("jp.co.ponos.battlecatstw", masterPaused = true), allApps))
    }

    @Test fun immediateModeTriggersOnOpenRespectsUnlockGrantAndResetsAfter60sAway() {
        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        val bcCls = Classification(GuardApp.BATTLE_CATS, ScreenActivity.ACTIVE_VIDEO)
        val outCls = Classification(null, ScreenActivity.OUTSIDE)
        var t = 1_000_000L

        // 1. 一開啟貓咪大戰爭 -> 立刻跳出阻擋
        val first = e.tick(t, "2026-12-27", bcCls, defaultCfg)
        assertTrue(first.shouldTriggerBlock)
        assertEquals(GuardApp.BATTLE_CATS, first.triggeredApp)
        assertTrue(first.triggeredImmediate)

        // 2. 按「不滑了，回桌面」後再次打開 -> 立刻再次跳出
        e.onStoppedToHome(GuardApp.BATTLE_CATS)
        t += 2_000L
        e.tick(t, "2026-12-27", outCls, defaultCfg)
        t += 2_000L
        val reopen = e.tick(t, "2026-12-27", bcCls, defaultCfg)
        assertTrue(reopen.shouldTriggerBlock)

        // 3. 完成解鎖（放行 3 分鐘）-> 放行期間不重跳，滿 3 分鐘後再跳
        e.onUnlocked(GuardApp.BATTLE_CATS, grantMinutes = null, config = defaultCfg, usedHold = false)
        var triggeredAgain = false
        for (sec in 1..179) {
            t += 1_000L
            val o = e.tick(t, "2026-12-27", bcCls, defaultCfg)
            assertFalse("Should not trigger at ${sec}s", o.shouldTriggerBlock)
        }
        t += 1_000L
        val at180 = e.tick(t, "2026-12-27", bcCls, defaultCfg)
        assertTrue(at180.shouldTriggerBlock)
        triggeredAgain = at180.shouldTriggerBlock
        assertTrue(triggeredAgain)

        // 4. 解鎖放行 5 分鐘後，離開超過 60 秒再回來 -> 放行失效，立刻再跳出
        e.onUnlocked(GuardApp.BATTLE_CATS, grantMinutes = 5, config = defaultCfg, usedHold = false)
        t += 1_000L; e.tick(t, "2026-12-27", outCls, defaultCfg)
        t += 61_000L; e.tick(t, "2026-12-27", outCls, defaultCfg)
        t += 1_000L
        val afterAway = e.tick(t, "2026-12-27", bcCls, defaultCfg)
        assertTrue(afterAway.shouldTriggerBlock)
    }

    @Test fun fourAppsCoexistIndependentlyAndSwitchingFromIgToBattleCatsTriggersImmediately() {
        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        val cfg = defaultCfg.copy(
            appLimitMinutes = mapOf(
                GuardApp.INSTAGRAM to 3,
                GuardApp.THREADS to 0,
                GuardApp.YOUTUBE to 5,
                GuardApp.BATTLE_CATS to 0,
            ),
        )
        var t = 1_000_000L
        val igCls = Classification(GuardApp.INSTAGRAM, ScreenActivity.PASSIVE_BROWSE)
        val bcCls = Classification(GuardApp.BATTLE_CATS, ScreenActivity.ACTIVE_VIDEO)

        // 在 IG 滑了 10 秒
        e.onScroll(GuardApp.INSTAGRAM, t)
        e.tick(t, "2026-12-27", igCls, cfg)
        repeat(10) { t += 1_000L; e.tick(t, "2026-12-27", igCls, cfg) }
        assertEquals(10_000L, e.accumulatedMsFor(GuardApp.INSTAGRAM))

        // 切到貓咪大戰爭 -> 立刻跳出，且 IG 的 10 秒尚未滿 60 秒離場所以保留
        t += 1_000L
        val switchOut = e.tick(t, "2026-12-27", bcCls, cfg)
        assertTrue(switchOut.shouldTriggerBlock)
        assertEquals(GuardApp.BATTLE_CATS, switchOut.triggeredApp)
        assertEquals(10_000L, e.accumulatedMsFor(GuardApp.INSTAGRAM))
    }

    @Test fun battleCatsTimedModeCountsForegroundTimeWithoutScrollEvents() {
        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        val cfg = defaultCfg.copy(appLimitMinutes = defaultCfg.appLimitMinutes + (GuardApp.BATTLE_CATS to 1))
        val bcCls = Classification(GuardApp.BATTLE_CATS, ScreenActivity.ACTIVE_VIDEO)
        var t = 1_000_000L
        e.tick(t, "2026-12-27", bcCls, cfg)
        var triggered = false
        for (i in 1..60) {
            t += 1_000L
            if (e.tick(t, "2026-12-27", bcCls, cfg).shouldTriggerBlock) { triggered = true; break }
        }
        assertTrue(triggered)
    }

    @Test fun engineCountsActiveScrollAndTriggersAt3Minutes() {
        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        val igCls = Classification(GuardApp.INSTAGRAM, ScreenActivity.PASSIVE_BROWSE)
        var t = 1_000_000L
        e.tick(t, "2026-12-27", igCls, defaultCfg)

        // 沒滑動且不是影片 -> 不累計
        t += 5_000L
        e.tick(t, "2026-12-27", igCls, defaultCfg)
        assertEquals(0L, e.accumulatedMsFor(GuardApp.INSTAGRAM))

        // 滑動後在 25 秒寬限內持續累計，滿 180 秒觸發阻擋
        var triggered = false
        for (i in 1..180) {
            if (i % 20 == 1) e.onScroll(GuardApp.INSTAGRAM, t)
            t += 1_000L
            val out = e.tick(t, "2026-12-27", igCls, defaultCfg)
            if (out.shouldTriggerBlock) { triggered = true; break }
        }
        assertTrue(triggered)
        assertTrue(e.blocking)
    }

    @Test fun engineCountsActiveVideoWithoutScrollAndPausesDuringMessaging() {
        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        val ytVid = Classification(GuardApp.YOUTUBE, ScreenActivity.ACTIVE_VIDEO)
        val ytMsg = Classification(GuardApp.YOUTUBE, ScreenActivity.PAUSED_CREATING_OR_MESSAGING)
        var t = 1_000_000L
        e.tick(t, "2026-12-27", ytVid, defaultCfg)
        repeat(10) { t += 1_000L; e.tick(t, "2026-12-27", ytVid, defaultCfg) }
        assertEquals(10_000L, e.accumulatedMsFor(GuardApp.YOUTUBE))

        repeat(30) { t += 1_000L; e.tick(t, "2026-12-27", ytMsg, defaultCfg) }
        assertEquals(10_000L, e.accumulatedMsFor(GuardApp.YOUTUBE))
    }

    @Test fun engineResetsSessionAfter60sAwayAndEscalationAfter15mOrNextDay() {
        val e = ScrollGuardEngine(initialHoldStage = 0, initialDayKey = "2026-12-27")
        val ytVid = Classification(GuardApp.YOUTUBE, ScreenActivity.ACTIVE_VIDEO)
        val outCls = Classification(null, ScreenActivity.OUTSIDE)
        var t = 1_000_000L
        e.tick(t, "2026-12-27", ytVid, defaultCfg)
        t += 5_000L; e.tick(t, "2026-12-27", ytVid, defaultCfg)
        assertEquals(5_000L, e.accumulatedMsFor(GuardApp.YOUTUBE))

        // 離開 30 秒：保留計時
        t += 1_000L; e.tick(t, "2026-12-27", outCls, defaultCfg)
        t += 30_000L; e.tick(t, "2026-12-27", outCls, defaultCfg)
        assertEquals(5_000L, e.accumulatedMsFor(GuardApp.YOUTUBE))

        // 離開達 60 秒：重設計時
        t += 31_000L; e.tick(t, "2026-12-27", outCls, defaultCfg)
        assertEquals(0L, e.accumulatedMsFor(GuardApp.YOUTUBE))

        // 長按遞增：10 -> 20 -> 30 -> 封頂 30
        assertEquals(10, e.holdSeconds())
        e.onUnlocked(GuardApp.YOUTUBE, null, defaultCfg, usedHold = true); assertEquals(20, e.holdSeconds())
        e.onUnlocked(GuardApp.YOUTUBE, null, defaultCfg, usedHold = true); assertEquals(30, e.holdSeconds())
        e.onUnlocked(GuardApp.YOUTUBE, null, defaultCfg, usedHold = true); assertEquals(30, e.holdSeconds())

        // 離開 15 分鐘：長按階數歸零回 10 秒
        t += 15 * 60_000L
        e.tick(t, "2026-12-27", outCls, defaultCfg)
        assertEquals(10, e.holdSeconds())

        // 跨日同樣重置長按階數
        e.onUnlocked(GuardApp.YOUTUBE, null, defaultCfg, usedHold = true); assertEquals(20, e.holdSeconds())
        t += 1_000L
        e.tick(t, "2026-12-28", ytVid, defaultCfg)
        assertEquals(10, e.holdSeconds())
    }

    @Test fun marqueeTextAdaptsToImmediateAndTimedModesAndRespectsCustomText() {
        val imm = MarqueeTextLogic.resolve(defaultCfg, GuardApp.BATTLE_CATS, immediate = true)
        assertTrue(imm.contains("貓咪大戰爭"))
        assertTrue(imm.contains("打開"))

        val timed = MarqueeTextLogic.resolve(defaultCfg, GuardApp.INSTAGRAM, immediate = false)
        assertTrue(timed.contains("Instagram"))
        assertTrue(timed.contains("3 分鐘"))

        val customCfg = defaultCfg.copy(customMarqueeText = "先去寫論文！")
        assertEquals("先去寫論文！", MarqueeTextLogic.resolve(customCfg, GuardApp.BATTLE_CATS, immediate = true))
        assertEquals("先去寫論文！", MarqueeTextLogic.resolve(customCfg, GuardApp.INSTAGRAM, immediate = false))
    }

    @Test fun rotationCyclesAllThreeModesAndSingleModesStayFixed() {
        val (a, c1) = RotationLogic.pick(BlockMode.ROTATE, 0)
        val (b, c2) = RotationLogic.pick(BlockMode.ROTATE, c1)
        val (c, c3) = RotationLogic.pick(BlockMode.ROTATE, c2)
        val (d, _) = RotationLogic.pick(BlockMode.ROTATE, c3)
        assertEquals(ActiveBlockType.HOLD, a)
        assertEquals(ActiveBlockType.PHRASE, b)
        assertEquals(ActiveBlockType.MATH, c)
        assertEquals(ActiveBlockType.HOLD, d)

        assertEquals(ActiveBlockType.MATH, RotationLogic.pick(BlockMode.MATH, 0).first)
        assertEquals(ActiveBlockType.PHRASE, RotationLogic.pick(BlockMode.PHRASE, 2).first)
    }

    @Test fun antiPasteBlocksBulkInsertion() {
        assertFalse(AntiPasteLogic.isSuspectedPaste("我確定", "我確定要"))
        assertFalse(AntiPasteLogic.isSuspectedPaste("我確定", "我確定要再滑"))
        assertTrue(AntiPasteLogic.isSuspectedPaste("", "我確定要再滑三分鐘"))
        assertTrue(AntiPasteLogic.isSuspectedPaste("我", "我確定要再滑"))
    }

    @Test fun mathChallengeGeneratesPositiveTwoDigitProblemsAndValidates() {
        val rng = Random(42)
        repeat(100) {
            val p = MathChallengeLogic.generate(rng)
            assertTrue("a=${p.a}", p.a in 12..99)
            assertTrue("b=${p.b}", p.b in 12..99)
            assertTrue("answer=${p.answer}", p.answer > 0)
            assertTrue(MathChallengeLogic.isCorrect(p, p.answer.toString()))
            assertFalse(MathChallengeLogic.isCorrect(p, (p.answer + 1).toString()))
            assertFalse(MathChallengeLogic.isCorrect(p, ""))
        }
    }

    @Test fun fullscreenGameWithNullActiveRootDoesNotFallBackToBackgroundLauncherOrStore() {
        val own = "com.hongpu.autosilent"
        val gamePkg = "jp.co.ponos.battlecatstw"
        val appWindows = listOf(
            // 貓咪大戰爭全螢幕 OpenGL 視窗：isActive=true 但 w.root == null
            AppWindowSnapshot(packageName = null, isActiveOrFocused = true, hasRoot = false),
            // 背景尚未退場的 Play 商店與 One UI 桌面（非 active）
            AppWindowSnapshot(packageName = "com.android.vending", isActiveOrFocused = false, hasRoot = true),
            AppWindowSnapshot(packageName = "com.sec.android.app.launcher", isActiveOrFocused = false, hasRoot = true),
        )
        val resolved = ForegroundWindowResolver.resolve(
            appWindows = appWindows,
            rootInActiveWindowPkg = null,
            lastPackageName = gamePkg,
            ownPkg = own,
        )
        assertEquals(gamePkg, resolved)

        // 確認解析出的 package 能讓 ScrollGuardEngine 立即觸發「開就擋」
        val cls = ContextClassifier.classifyWithApp(ScreenContext(resolved), defaultCfg.watchedApps)
        assertEquals(ScreenActivity.ACTIVE_VIDEO, cls.activity)
        assertEquals(GuardApp.BATTLE_CATS, cls.app)

        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        val out = e.tick(10_000L, "2026-12-27", cls, defaultCfg)
        assertTrue(out.shouldTriggerBlock)
        assertEquals(GuardApp.BATTLE_CATS, out.triggeredApp)
        assertTrue(out.triggeredImmediate)
    }

    @Test fun playGamesAndSamsungGameBoosterOverlaysAreIgnoredAndDoNotDismissBlock() {
        val own = "com.hongpu.autosilent"
        val gamePkg = "jp.co.ponos.battlecatstw"
        val transientPkgs = listOf(
            "com.google.android.play.games",
            "com.google.android.gms",
            "com.samsung.android.game.gametools",
            "com.samsung.android.game.gos",
            "com.samsung.android.game.gamehome",
            "com.samsung.android.app.cocktailbarservice",
            "com.android.systemui",
            own,
        )
        for (tp in transientPkgs) {
            assertTrue("should ignore $tp", TransientOverlayFilter.isIgnoredPackage(tp, own))
            val resolved = ForegroundWindowResolver.resolve(
                appWindows = listOf(
                    AppWindowSnapshot(packageName = tp, isActiveOrFocused = true, hasRoot = true),
                    AppWindowSnapshot(packageName = "com.sec.android.app.launcher", isActiveOrFocused = false, hasRoot = true),
                ),
                rootInActiveWindowPkg = tp,
                lastPackageName = gamePkg,
                ownPkg = own,
            )
            assertEquals("transient $tp must keep $gamePkg", gamePkg, resolved)
        }
    }

    @Test fun switchingToRealLauncherOrChromeIsNotIgnoredAndDismissesActiveBlock() {
        val own = "com.hongpu.autosilent"
        val gamePkg = "jp.co.ponos.battlecatstw"
        assertFalse(TransientOverlayFilter.isIgnoredPackage("com.sec.android.app.launcher", own))
        assertFalse(TransientOverlayFilter.isIgnoredPackage("com.android.chrome", own))

        val toLauncher = ForegroundWindowResolver.resolve(
            appWindows = listOf(AppWindowSnapshot(packageName = "com.sec.android.app.launcher", isActiveOrFocused = true, hasRoot = true)),
            rootInActiveWindowPkg = "com.sec.android.app.launcher",
            lastPackageName = gamePkg,
            ownPkg = own,
        )
        assertEquals("com.sec.android.app.launcher", toLauncher)

        val toChrome = ForegroundWindowResolver.resolve(
            appWindows = listOf(AppWindowSnapshot(packageName = "com.android.chrome", isActiveOrFocused = true, hasRoot = true)),
            rootInActiveWindowPkg = "com.android.chrome",
            lastPackageName = gamePkg,
            ownPkg = own,
        )
        assertEquals("com.android.chrome", toChrome)

        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        val gameCls = ContextClassifier.classifyWithApp(ScreenContext(gamePkg), defaultCfg.watchedApps)
        assertTrue(e.tick(10_000L, "2026-12-27", gameCls, defaultCfg).shouldTriggerBlock)
        assertTrue(e.blocking)

        val homeCls = ContextClassifier.classifyWithApp(ScreenContext(toLauncher), defaultCfg.watchedApps)
        val out = e.tick(11_000L, "2026-12-27", homeCls, defaultCfg)
        assertTrue(out.shouldDismissBlock)
        assertFalse(e.blocking)
    }
}
