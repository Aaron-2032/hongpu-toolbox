package com.hongpu.autosilent.features.marquee

import org.junit.Assert.*
import org.junit.Test

class MarqueeModelTest {
    @Test fun singleLineJoinsNonEmptyLines() {
        assertEquals("早安　·　喝水　·　😀 運動", MqText.singleLine("早安\n\n  喝水 \n😀 運動\n", "　·　"))
        assertEquals("", MqText.singleLine("\n \n", " | "))
        assertEquals("a | b", MqText.singleLine("a\nb", " | "))
    }

    @Test fun previewTruncatesByCodePoint() {
        assertEquals("早安 · 喝水", MqText.preview("早安\n喝水"))
        assertEquals("😀😀😀…", MqText.preview("😀😀😀😀😀", 3))
    }

    @Test fun cycleOnlyWhenOverflowing() {
        assertEquals(0f, MqMath.cycle(true, 100f, 200f, 50f), 0f)       // 塞得下 → 不捲
        assertEquals(350f, MqMath.cycle(true, 300f, 200f, 50f), 0f)
        assertEquals(0f, MqMath.cycle(false, 300f, 200f, 50f), 0f)      // 靜態模式
        assertEquals(0f, MqMath.cycle(true, 0f, 200f, 50f), 0f)
    }

    @Test fun advanceWrapsAndClampsDt() {
        assertEquals(45f, MqMath.advance(0f, 90f, 0.5f, 350f), 0.001f)
        assertEquals(10f, MqMath.advance(340f, 40f, 0.5f, 350f), 0.001f)
        assertEquals(45f, MqMath.advance(0f, 90f, 5f, 350f), 0.001f)     // 卡頓很久也只前進 0.5 秒
        assertEquals(0f, MqMath.advance(10f, 90f, 0.1f, 0f), 0f)
        assertEquals(0f, MqMath.advance(0f, 90f, -1f, 350f), 0f)
    }

    @Test fun drawPositionsCoverWidth() {
        assertEquals(listOf(12f), MqMath.drawPositions(12f, 0f, 0f, 300f))
        val p = MqMath.drawPositions(12f, 100f, 150f, 300f)
        assertEquals(listOf(-88f, 62f, 212f), p)
        assertTrue(p.last() < 300f && p.last() + 150f >= 300f)
    }

    @Test fun alignX() {
        assertEquals(10f, MqMath.alignX(0, 10f, 300f, 100f), 0f)
        assertEquals(100f, MqMath.alignX(1, 10f, 300f, 100f), 0f)
        assertEquals(190f, MqMath.alignX(2, 10f, 300f, 100f), 0f)
    }

    @Test fun frameScaleLimitsBigWidgets() {
        assertEquals(1f, MqMath.frameScale(945, 184), 0f)
        val s = MqMath.frameScale(1000, 1000)
        assertTrue(s < 1f && s >= 0.4f)
        assertTrue((1000 * s) * (1000 * s) <= 450_000 * 1.01)
    }

    @Test fun fpsAndDelay() {
        assertEquals(5, MqMath.clampFps(1)); assertEquals(30, MqMath.clampFps(99))
        assertEquals(62L, MqMath.frameDelayMs(16, 0)); assertEquals(8L, MqMath.frameDelayMs(25, 100))
        assertEquals(listOf(10, 16, 25), MqMath.FPS_LEVELS.map { it.first })
    }

    @Test fun previewHeightFollowsWidgetAspect() {
        assertEquals(60, MqMath.previewHeight(300, 0, 0))
        assertEquals(75, MqMath.previewHeight(300, 1000, 250))
        assertEquals(300, MqMath.previewHeight(300, 100, 900))
    }

    @Test fun sanitizeClampsEverything() {
        val s = MqConfig(speedDp = 999, gapDp = 1, textSizeSp = 2, font = 9, bgAlpha = 400, cornerDp = -5,
            paddingDp = 99, align = 7, lineSpacing = 9f, separator = "x".repeat(50), text = "a".repeat(5000)).sanitized()
        assertEquals(200, s.speedDp); assertEquals(10, s.gapDp); assertEquals(8, s.textSizeSp); assertEquals(2, s.font)
        assertEquals(255, s.bgAlpha); assertEquals(0, s.cornerDp); assertEquals(48, s.paddingDp); assertEquals(2, s.align)
        assertEquals(2.2f, s.lineSpacing, 0f); assertEquals(12, s.separator.length); assertEquals(MqConfig.MAX_TEXT, s.text.length)
    }

    @Test fun defaultsMatchOriginalApp() {
        val d = MqConfig()
        assertEquals(45, d.speedDp); assertEquals(60, d.gapDp); assertEquals(15, d.textSizeSp); assertEquals(110, d.bgAlpha)
        assertEquals(24, d.cornerDp); assertEquals(12, d.paddingDp); assertEquals(1, d.align); assertTrue(d.edgeFade); assertTrue(d.tapToConfig)
    }

    @Test fun hexParseAndFormat() {
        assertEquals(0xFFFF5252.toInt(), ColorHex.parse("#FF5252"))
        assertEquals(0xFFFF5252.toInt(), ColorHex.parse("ff5252"))
        assertEquals(0x80FF5252.toInt(), ColorHex.parse("#80FF5252"))
        assertNull(ColorHex.parse("#FF52")); assertNull(ColorHex.parse("#GG5252")); assertNull(ColorHex.parse(""))
        assertEquals("#FF5252", ColorHex.format(0xFFFF5252.toInt()))
        assertEquals(16, ColorHex.PRESETS.size)
    }

    @Test fun legacyGlobalStyleMigrates() {
        val m = LegacyMarquee.convert("✨ 加油", 0xFFFFD54F.toInt(), 0xFF1A1C2C.toInt(), 80, 99, 18, true, "fast")
        assertEquals("✨ 加油", m.text); assertEquals(0xFFFFD54F.toInt(), m.textColor); assertEquals(0xFF1A1C2C.toInt(), m.bgColor)
        assertEquals(204, m.bgAlpha); assertEquals(60, m.cornerDp); assertEquals(18, m.textSizeSp); assertTrue(m.bold); assertEquals(80, m.speedDp)
        val d = LegacyMarquee.convert(null, null, null, null, null, null, null, null)
        assertEquals(MqConfig(), d)
        assertEquals(30, LegacyMarquee.convert(null, null, null, null, 16, null, null, "slow").speedDp)
        assertEquals(16, LegacyMarquee.convert(null, null, null, 0, 16, null, null, null).cornerDp)
    }
}

class NudgeRulesTest {
    private val cfg = NudgeConfig(enabled = true, startMin = 23 * 60, endMin = 3 * 60, intervalMin = 15)

    @Test fun windowAcrossMidnight() {
        assertTrue(NudgeRules.inWindow(1380, 180, 1380)); assertTrue(NudgeRules.inWindow(1380, 180, 0))
        assertTrue(NudgeRules.inWindow(1380, 180, 179)); assertFalse(NudgeRules.inWindow(1380, 180, 180))
        assertFalse(NudgeRules.inWindow(1380, 180, 720))
        assertTrue(NudgeRules.inWindow(600, 600, 5))           // 開始＝結束：整天
        assertTrue(NudgeRules.inWindow(60, 120, 60)); assertFalse(NudgeRules.inWindow(60, 120, 120))
    }

    @Test fun nextDelay() {
        assertEquals(60, NudgeRules.nextDelayMin(cfg, 22 * 60, false))          // 22:00 → 等到 23:00
        assertEquals(0, NudgeRules.nextDelayMin(cfg, 23 * 60 + 5, false))       // 剛啟用、已在區間 → 立刻
        assertEquals(15, NudgeRules.nextDelayMin(cfg, 23 * 60 + 5, true))       // 剛提醒過 → 15 分後
        assertEquals(1210, NudgeRules.nextDelayMin(cfg, 2 * 60 + 50, true))     // 02:50 再加 15 分會出區間 → 等到 23:00
        assertEquals(1200, NudgeRules.nextDelayMin(cfg, 3 * 60, false))         // 03:00 出區間 → 等 20 小時
        assertEquals(1, NudgeRules.nextDelayMin(cfg.copy(intervalMin = 0), 23 * 60, true))
    }

    @Test fun countResetsOnNewNight() {
        assertEquals(1, NudgeRules.nextCount(5, 0L, 1_000L, 15))
        assertEquals(6, NudgeRules.nextCount(5, 1_000L, 1_000L + 15 * 60_000L, 15))
        assertEquals(1, NudgeRules.nextCount(5, 1_000L, 1_000L + 26 * 60_000L, 15))
    }

    @Test fun hhmm() { assertEquals("23:05", NudgeRules.hhmm(1385)); assertEquals("00:00", NudgeRules.hhmm(1440)) }
}
