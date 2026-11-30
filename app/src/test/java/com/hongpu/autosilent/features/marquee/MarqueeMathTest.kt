package com.hongpu.autosilent.features.marquee

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarqueeMathTest {
    @Test fun shortTextRepeatsInTwoSlices() {
        val p = MarqueeMath.plan(100f, 50f, 1000, 60)
        assertEquals(2, p.slices); assertTrue(p.repeat); assertEquals(1f, p.scale)
    }
    @Test fun longTextGetsEnoughSlices() {
        val p = MarqueeMath.plan(3500f, 350f, 1000, 60)
        assertEquals(4, p.slices); assertTrue(!p.repeat)
    }
    @Test fun budgetRespected() {
        val p = MarqueeMath.plan(30000f, 350f, 1080, 120)
        val bytes = p.slices.toLong() * (1080 * p.scale).toInt() * (120 * p.scale).toInt()
        assertTrue(p.scale < 1f); assertTrue(bytes <= MarqueeMath.BYTE_BUDGET)
    }
    @Test fun slicesCapped() {
        assertEquals(MarqueeMath.MAX_SLICES, MarqueeMath.plan(1e7f, 0f, 1000, 60).slices)
    }
}
