package com.hongpu.autosilent.features.scrollguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ScrollGuardTest {

    private val allApps = setOf(GuardApp.INSTAGRAM, GuardApp.THREADS, GuardApp.YOUTUBE)
    private val defaultCfg = ScrollGuardConfig(enabled = true, limitMinutes = 3)

    @Test fun classifierPausesWhenKeyboardOrEditableFocused() {
        val ime = ScreenContext(GuardApp.INSTAGRAM.pkg, imeVisible = true)
        assertEquals(ScreenActivity.PAUSED_CREATING_OR_MESSAGING, ContextClassifier.classify(ime, allApps))

        val edit = ScreenContext(GuardApp.THREADS.pkg, editableFocused = true)
        assertEquals(ScreenActivity.PAUSED_CREATING_OR_MESSAGING, ContextClassifier.classify(edit, allApps))
    }

    @Test fun classifierDistinguishesMessagingAndCreationFromVideoAndBrowse() {
        // IG Direct / Composer -> 暫停
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, className = "com.instagram.direct.DirectThreadActivity"), allApps),
        )
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, viewIds = listOf("com.instagram.android:id/row_thread_composer_edittext")), allApps),
        )
        // Threads 發文 -> 暫停
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext(GuardApp.THREADS.pkg, viewIds = listOf("com.instagram.barcelona:id/barcelona_composer_input")), allApps),
        )
        // YouTube 上傳 / 留言 -> 暫停
        assertEquals(
            ScreenActivity.PAUSED_CREATING_OR_MESSAGING,
            ContextClassifier.classify(ScreenContext(GuardApp.YOUTUBE.pkg, className = "com.google.android.youtube.UploadActivity"), allApps),
        )

        // YouTube 播放 / IG Reels -> ACTIVE_VIDEO
        assertEquals(
            ScreenActivity.ACTIVE_VIDEO,
            ContextClassifier.classify(ScreenContext(GuardApp.YOUTUBE.pkg, viewIds = listOf("com.google.android.youtube:id/player_view")), allApps),
        )
        assertEquals(
            ScreenActivity.ACTIVE_VIDEO,
            ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, viewIds = listOf("com.instagram.android:id/clips_viewer_view_pager")), allApps),
        )

        // 一般動態瀏覽 -> PASSIVE_BROWSE
        assertEquals(
            ScreenActivity.PASSIVE_BROWSE,
            ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, className = "com.instagram.mainactivity.InstagramMainActivity"), allApps),
        )
    }

    @Test fun classifierReturnsOutsideForDisabledAppLockedOrMasterPaused() {
        assertEquals(ScreenActivity.OUTSIDE, ContextClassifier.classify(ScreenContext("com.android.launcher"), allApps))
        assertEquals(ScreenActivity.OUTSIDE, ContextClassifier.classify(ScreenContext(GuardApp.YOUTUBE.pkg), setOf(GuardApp.INSTAGRAM)))
        assertEquals(ScreenActivity.OUTSIDE, ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, screenInteractive = false), allApps))
        assertEquals(ScreenActivity.OUTSIDE, ContextClassifier.classify(ScreenContext(GuardApp.INSTAGRAM.pkg, masterPaused = true), allApps))
    }

    @Test fun engineCountsActiveScrollAndTriggersAt3Minutes() {
        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        var t = 1_000_000L
        e.tick(t, "2026-12-27", ScreenActivity.PASSIVE_BROWSE, defaultCfg)

        // 沒滑動且不是影片 -> 不累計
        t += 5_000L
        e.tick(t, "2026-12-27", ScreenActivity.PASSIVE_BROWSE, defaultCfg)
        assertEquals(0L, e.accumulatedMs)

        // 滑動後在 25 秒寬限內持續累計，滿 180 秒觸發阻擋
        var triggered = false
        for (i in 1..180) {
            if (i % 20 == 1) e.onScroll(t)
            t += 1_000L
            val out = e.tick(t, "2026-12-27", ScreenActivity.PASSIVE_BROWSE, defaultCfg)
            if (out.shouldTriggerBlock) { triggered = true; break }
        }
        assertTrue(triggered)
        assertTrue(e.blocking)
    }

    @Test fun engineCountsActiveVideoWithoutScrollAndPausesDuringMessaging() {
        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        var t = 1_000_000L
        e.tick(t, "2026-12-27", ScreenActivity.ACTIVE_VIDEO, defaultCfg)
        repeat(10) {
            t += 1_000L
            e.tick(t, "2026-12-27", ScreenActivity.ACTIVE_VIDEO, defaultCfg)
        }
        assertEquals(10_000L, e.accumulatedMs)

        // 切到私訊／打字：計時暫停不增加，也不歸零
        repeat(30) {
            t += 1_000L
            e.tick(t, "2026-12-27", ScreenActivity.PAUSED_CREATING_OR_MESSAGING, defaultCfg)
        }
        assertEquals(10_000L, e.accumulatedMs)
    }

    @Test fun engineResetsSessionAfter60sAwayAndEscalationAfter15mOrNextDay() {
        val e = ScrollGuardEngine(initialHoldStage = 0, initialDayKey = "2026-12-27")
        var t = 1_000_000L
        e.tick(t, "2026-12-27", ScreenActivity.ACTIVE_VIDEO, defaultCfg)
        t += 5_000L
        e.tick(t, "2026-12-27", ScreenActivity.ACTIVE_VIDEO, defaultCfg)
        assertEquals(5_000L, e.accumulatedMs)

        // 離開 30 秒：保留計時
        t += 1_000L; e.tick(t, "2026-12-27", ScreenActivity.OUTSIDE, defaultCfg)
        t += 30_000L; e.tick(t, "2026-12-27", ScreenActivity.OUTSIDE, defaultCfg)
        assertEquals(5_000L, e.accumulatedMs)

        // 離開達 60 秒：重設計時
        t += 31_000L; e.tick(t, "2026-12-27", ScreenActivity.OUTSIDE, defaultCfg)
        assertEquals(0L, e.accumulatedMs)

        // 長按遞增：10 -> 20 -> 30 -> 封頂 30
        assertEquals(10, e.holdSeconds())
        e.onUnlocked(null, usedHold = true); assertEquals(20, e.holdSeconds())
        e.onUnlocked(null, usedHold = true); assertEquals(30, e.holdSeconds())
        e.onUnlocked(null, usedHold = true); assertEquals(30, e.holdSeconds())

        // 離開 15 分鐘：長按階數歸零回 10 秒
        t += 15 * 60_000L
        e.tick(t, "2026-12-27", ScreenActivity.OUTSIDE, defaultCfg)
        assertEquals(10, e.holdSeconds())

        // 跨日同樣重置長按階數
        e.onUnlocked(null, usedHold = true); assertEquals(20, e.holdSeconds())
        t += 1_000L
        e.tick(t, "2026-12-28", ScreenActivity.ACTIVE_VIDEO, defaultCfg)
        assertEquals(10, e.holdSeconds())
    }

    @Test fun engineAutoDismissesOverlayWhenLeavingAppAndHonorsGrantMinutes() {
        val e = ScrollGuardEngine(initialDayKey = "2026-12-27")
        val oneMinCfg = defaultCfg.copy(limitMinutes = 1)
        var t = 1_000_000L
        e.tick(t, "2026-12-27", ScreenActivity.ACTIVE_VIDEO, oneMinCfg)
        repeat(60) { t += 1_000L; e.tick(t, "2026-12-27", ScreenActivity.ACTIVE_VIDEO, oneMinCfg) }
        assertTrue(e.blocking)

        // 阻擋期間切回桌面或鎖屏 -> 自動收起遮罩
        t += 1_000L
        val dismissOut = e.tick(t, "2026-12-27", ScreenActivity.OUTSIDE, oneMinCfg)
        assertTrue(dismissOut.shouldDismissBlock)
        assertFalse(e.blocking)

        // 清醒句選 5 分鐘續看額度
        e.onUnlocked(grantMinutes = 5, usedHold = false)
        assertEquals(5 * 60_000L, e.currentLimitMs(oneMinCfg))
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
}
