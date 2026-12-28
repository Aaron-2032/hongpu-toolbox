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
        val cjk = Regex("[\\u4e00-\\u9fff]")

        val imm = MarqueeTextLogic.resolve(defaultCfg, GuardApp.BATTLE_CATS, immediate = true)
        assertTrue(imm.contains("The Battle Cats"))
        assertFalse(imm.contains("貓咪大戰爭"))
        assertFalse("immediate marquee should be English-only: $imm", cjk.containsMatchIn(imm))

        val timed = MarqueeTextLogic.resolve(defaultCfg, GuardApp.INSTAGRAM, immediate = false)
        assertTrue(timed.contains("Instagram"))
        assertTrue(timed.contains("3 min"))
        assertFalse("timed marquee should be English-only: $timed", cjk.containsMatchIn(timed))

        val fallback = MarqueeTextLogic.resolve(defaultCfg, null, immediate = false)
        assertEquals(ScrollGuardConfig.DEFAULT_MARQUEE, fallback)
        assertFalse("default marquee should be English-only: $fallback", cjk.containsMatchIn(fallback))

        val customCfg = defaultCfg.copy(customMarqueeText = "先去寫論文！")
        assertEquals("先去寫論文！", MarqueeTextLogic.resolve(customCfg, GuardApp.BATTLE_CATS, immediate = true))
        assertEquals("先去寫論文！", MarqueeTextLogic.resolve(customCfg, GuardApp.INSTAGRAM, immediate = false))
    }

    @Test fun englishOverlayDefaultsKeepChineseWakeUpPhraseAndSettingsLabels() {
        val cjk = Regex("[\\u4e00-\\u9fff]")
        // 唯獨手打清醒句預設維持繁體中文
        assertEquals("我確定要再滑三分鐘", ScrollGuardConfig.DEFAULT_PHRASE)
        // 設定頁仍用中文標籤，覆蓋層使用英文名稱
        assertEquals("貓咪大戰爭", GuardApp.BATTLE_CATS.label)
        assertEquals("The Battle Cats", GuardApp.BATTLE_CATS.englishLabel)
        for (app in GuardApp.values()) {
            assertFalse("${app.name} englishLabel must not contain CJK", cjk.containsMatchIn(app.englishLabel))
        }
        assertEquals("Cooldown active · 45s left", ScrollGuardConfig.formatCooldownRemaining(45_000L))
        assertEquals("Cooldown active · 9m 42s left", ScrollGuardConfig.formatCooldownRemaining(582_000L))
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

    @Test fun reopenCooldownImmediatelyBlocksReopenAndReportsRemainingTime() {
        val cfg = defaultCfg.copy(reopenCooldownMinutes = 10)
        val e = ScrollGuardEngine(initialDayKey = "2026-12-28")
        val ig = Classification(GuardApp.INSTAGRAM, ScreenActivity.ACTIVE_VIDEO)
        val out = Classification(null, ScreenActivity.OUTSIDE)

        // 先在 IG 按下「不滑了，回桌面」
        val stopAt = 100_000L
        e.onStoppedToHome(GuardApp.INSTAGRAM, stopAt, cfg)
        assertEquals(stopAt + 10 * 60_000L, e.cooldownUntilFor(GuardApp.INSTAGRAM))
        assertEquals(0L, e.accumulatedMsFor(GuardApp.INSTAGRAM))

        // 切回桌面 2 分鐘（超過 60 秒 session 重置門檻，但冷卻鎖不可被清掉！）
        e.tick(stopAt + 1_000L, "2026-12-28", out, cfg)
        e.tick(stopAt + 120_000L, "2026-12-28", out, cfg)
        assertTrue(e.isInCooldown(GuardApp.INSTAGRAM, stopAt + 120_000L))

        // 第 2 分 30 秒重新打開 IG：不給 3 分鐘計時寬限，立刻跳出鎖屏並帶剩餘 7 分 30 秒
        val reopenAt = stopAt + 150_000L
        val res = e.tick(reopenAt, "2026-12-28", ig, cfg)
        assertTrue(res.shouldTriggerBlock)
        assertEquals(GuardApp.INSTAGRAM, res.triggeredApp)
        assertEquals(450_000L, res.triggeredCooldownRemainingMs)
        assertEquals("Cooldown active · 7m 30s left", ScrollGuardConfig.formatCooldownRemaining(res.triggeredCooldownRemainingMs))
    }

    @Test fun reopenCooldownExpiresAndRestoresNormalTimerRule() {
        val cfg = defaultCfg.copy(reopenCooldownMinutes = 5)
        val e = ScrollGuardEngine(initialDayKey = "2026-12-28")
        val ig = Classification(GuardApp.INSTAGRAM, ScreenActivity.ACTIVE_VIDEO)
        val stopAt = 50_000L
        e.onStoppedToHome(GuardApp.INSTAGRAM, stopAt, cfg)

        // 剛好滿 5 分鐘後重開 IG：冷卻到期，恢復正常 3 分鐘計時規則（不會立刻擋）
        val after = stopAt + 5 * 60_000L
        val res = e.tick(after, "2026-12-28", ig, cfg)
        assertFalse(res.shouldTriggerBlock)
        assertEquals(0L, res.triggeredCooldownRemainingMs)
        assertEquals(0L, e.cooldownUntilFor(GuardApp.INSTAGRAM))
    }

    @Test fun unlockDuringCooldownClearsCooldownAndGrantsGrace() {
        val cfg = defaultCfg.copy(reopenCooldownMinutes = 10)
        val e = ScrollGuardEngine(initialDayKey = "2026-12-28")
        val ig = Classification(GuardApp.INSTAGRAM, ScreenActivity.ACTIVE_VIDEO)
        val stopAt = 10_000L
        e.onStoppedToHome(GuardApp.INSTAGRAM, stopAt, cfg)

        // 30 秒後重開立刻被擋
        assertTrue(e.tick(stopAt + 30_000L, "2026-12-28", ig, cfg).shouldTriggerBlock)
        // 完成解鎖驗證（給予 3 分鐘寬限）
        e.onUnlocked(GuardApp.INSTAGRAM, grantMinutes = 3, config = cfg, usedHold = false)
        assertEquals(0L, e.cooldownUntilFor(GuardApp.INSTAGRAM))
        assertFalse(e.blocking)

        // 解鎖後繼續看 1 分鐘不應再立刻跳鎖
        var t = stopAt + 31_000L
        repeat(60) {
            t += 1_000L
            assertFalse(e.tick(t, "2026-12-28", ig, cfg).shouldTriggerBlock)
        }
    }

    @Test fun stoppingAgainDuringCooldownRefreshesCooldownDeadline() {
        val cfg = defaultCfg.copy(reopenCooldownMinutes = 10)
        val e = ScrollGuardEngine(initialDayKey = "2026-12-28")
        val ig = Classification(GuardApp.INSTAGRAM, ScreenActivity.ACTIVE_VIDEO)
        val firstStop = 10_000L
        e.onStoppedToHome(GuardApp.INSTAGRAM, firstStop, cfg)

        // 4 分鐘後重開被擋，再次按「不滑了，回桌面」
        val secondStop = firstStop + 4 * 60_000L
        assertTrue(e.tick(secondStop, "2026-12-28", ig, cfg).shouldTriggerBlock)
        e.onStoppedToHome(GuardApp.INSTAGRAM, secondStop, cfg)
        assertEquals(secondStop + 10 * 60_000L, e.cooldownUntilFor(GuardApp.INSTAGRAM))

        // 超過第一次的 10 分鐘（第 11 分鐘），但未滿第二次的 10 分鐘（第 14 分鐘）-> 仍應立刻被擋
        val checkAt = firstStop + 11 * 60_000L
        val res = e.tick(checkAt, "2026-12-28", ig, cfg)
        assertTrue(res.shouldTriggerBlock)
        assertEquals(3 * 60_000L, res.triggeredCooldownRemainingMs)
    }

    @Test fun cooldownZeroDisablesReopenLockAndAppsAreIndependent() {
        // 設為 0（關閉）：按回桌面後重開不立刻鎖
        val offCfg = defaultCfg.copy(reopenCooldownMinutes = 0)
        val eOff = ScrollGuardEngine(initialDayKey = "2026-12-28")
        val ig = Classification(GuardApp.INSTAGRAM, ScreenActivity.ACTIVE_VIDEO)
        eOff.onStoppedToHome(GuardApp.INSTAGRAM, 10_000L, offCfg)
        assertEquals(0L, eOff.cooldownUntilFor(GuardApp.INSTAGRAM))
        assertFalse(eOff.tick(20_000L, "2026-12-28", ig, offCfg).shouldTriggerBlock)

        // 各 App 冷卻彼此獨立：IG 進冷卻不影響 YouTube
        val onCfg = defaultCfg.copy(reopenCooldownMinutes = 10)
        val e = ScrollGuardEngine(initialDayKey = "2026-12-28")
        val yt = Classification(GuardApp.YOUTUBE, ScreenActivity.ACTIVE_VIDEO)
        e.onStoppedToHome(GuardApp.INSTAGRAM, 10_000L, onCfg)
        assertFalse(e.tick(20_000L, "2026-12-28", yt, onCfg).shouldTriggerBlock)
        assertTrue(e.tick(25_000L, "2026-12-28", ig, onCfg).shouldTriggerBlock)
    }

    @Test fun initialPersistedCooldownSurvivesEngineRecreation() {
        val cfg = defaultCfg.copy(reopenCooldownMinutes = 10)
        val persistedUntil = 500_000L
        val e = ScrollGuardEngine(
            initialDayKey = "2026-12-28",
            initialCooldownUntil = mapOf(GuardApp.THREADS to persistedUntil),
        )
        val threads = Classification(GuardApp.THREADS, ScreenActivity.ACTIVE_VIDEO)
        val res = e.tick(440_000L, "2026-12-28", threads, cfg)
        assertTrue(res.shouldTriggerBlock)
        assertEquals(GuardApp.THREADS, res.triggeredApp)
        assertEquals(60_000L, res.triggeredCooldownRemainingMs)
    }

    @Test fun facebookMatchesKatanaAndLiteExcludesMessengerAndDefaults3Min() {
        assertEquals(GuardApp.FACEBOOK, GuardApp.fromPackage("com.facebook.katana"))
        assertEquals(GuardApp.FACEBOOK, GuardApp.fromPackage("com.facebook.lite"))
        assertEquals(null, GuardApp.fromPackage("com.facebook.orca")) // Messenger 不攔截
        assertEquals("Facebook", GuardApp.FACEBOOK.label)
        assertEquals("Facebook", GuardApp.FACEBOOK.englishLabel)
        assertTrue(defaultCfg.isWatching(GuardApp.FACEBOOK))
        assertEquals(3, defaultCfg.limitMinutesFor(GuardApp.FACEBOOK))

        // 發文／編輯／鍵盤輸入時暫停計時，Reels 視為影片，Messenger 視為 OUTSIDE
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext("com.facebook.katana", imeVisible = true), allApps),
        )
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext("com.facebook.katana", editableFocused = true), allApps),
        )
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext("com.facebook.katana", className = "com.facebook.composer.activity.ComposerActivity"), allApps),
        )
        assertEquals(
            ScreenActivity.ACTIVE_VIDEO,
            ContextClassifier.classify(ScreenContext("com.facebook.katana", viewIds = listOf("com.facebook.katana:id/fb_reels_player")), allApps),
        )
        assertEquals(
            ScreenActivity.OUTSIDE,
            ContextClassifier.classify(ScreenContext("com.facebook.orca"), allApps),
        )
    }

    @Test fun facebookHasIndependentTimerCooldownAndEnglishMarquee() {
        val cjk = Regex("[\\u4e00-\\u9fff]")
        val timedMarquee = MarqueeTextLogic.resolve(defaultCfg, GuardApp.FACEBOOK, immediate = false)
        assertTrue(timedMarquee.contains("Facebook"))
        assertTrue(timedMarquee.contains("3 min"))
        assertFalse(cjk.containsMatchIn(timedMarquee))

        val immMarquee = MarqueeTextLogic.resolve(defaultCfg, GuardApp.FACEBOOK, immediate = true)
        assertTrue(immMarquee.contains("Facebook"))
        assertFalse(cjk.containsMatchIn(immMarquee))

        // 預設 3 分鐘影片／滑動觸發阻擋
        val e = ScrollGuardEngine(initialDayKey = "2026-12-29")
        val fb = Classification(GuardApp.FACEBOOK, ScreenActivity.ACTIVE_VIDEO)
        val ig = Classification(GuardApp.INSTAGRAM, ScreenActivity.ACTIVE_VIDEO)
        var t = 10_000L
        e.tick(t, "2026-12-29", fb, defaultCfg)
        var triggered = false
        repeat(180) {
            t += 1_000L
            if (e.tick(t, "2026-12-29", fb, defaultCfg).shouldTriggerBlock) triggered = true
        }
        assertTrue(triggered)

        // 按回桌面後 Facebook 獨立進入冷卻，不影響 Instagram
        e.onStoppedToHome(GuardApp.FACEBOOK, t, defaultCfg)
        assertTrue(e.isInCooldown(GuardApp.FACEBOOK, t + 30_000L))
        assertFalse(e.isInCooldown(GuardApp.INSTAGRAM, t + 30_000L))
        assertFalse(e.tick(t + 30_000L, "2026-12-29", ig, defaultCfg).shouldTriggerBlock)
        assertTrue(e.tick(t + 35_000L, "2026-12-29", fb, defaultCfg).shouldTriggerBlock)
    }
}
