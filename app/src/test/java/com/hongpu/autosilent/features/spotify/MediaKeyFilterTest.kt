package com.hongpu.autosilent.features.spotify

import com.hongpu.autosilent.features.spotify.MediaKeyFilter.Companion.ACTION_DOWN
import com.hongpu.autosilent.features.spotify.MediaKeyFilter.Companion.ACTION_UP
import com.hongpu.autosilent.features.spotify.MediaKeyFilter.Companion.KEYCODE_MEDIA_PREVIOUS
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaKeyFilterTest {
    private val PREV = KEYCODE_MEDIA_PREVIOUS
    private val NEXT = 87
    private val PLAY_PAUSE = 85
    private fun r(c: Boolean, t: Boolean) = MediaKeyFilter.Result(c, t)

    @Test fun previousConsumedOnDownAndUpWithSingleTrigger() {
        val f = MediaKeyFilter()
        assertEquals(r(true, true), f.onKey(PREV, ACTION_DOWN, 0, true, true, 1000))
        assertEquals(r(true, false), f.onKey(PREV, ACTION_UP, 0, true, true, 1050))
    }

    @Test fun longPressRepeatsAreConsumedWithoutRetrigger() {
        val f = MediaKeyFilter()
        f.onKey(PREV, ACTION_DOWN, 0, true, true, 0)
        assertEquals(r(true, false), f.onKey(PREV, ACTION_DOWN, 1, true, true, 500))
        assertEquals(r(true, false), f.onKey(PREV, ACTION_DOWN, 2, true, true, 600))
        assertEquals(r(true, false), f.onKey(PREV, ACTION_UP, 0, true, true, 700))
    }

    @Test fun debounceWithin1500ms() {
        val f = MediaKeyFilter()
        assertEquals(r(true, true), f.onKey(PREV, ACTION_DOWN, 0, true, true, 10_000))
        f.onKey(PREV, ACTION_UP, 0, true, true, 10_050)
        assertEquals(r(true, false), f.onKey(PREV, ACTION_DOWN, 0, true, true, 11_000)) // 仍吃掉，但不重複開
        f.onKey(PREV, ACTION_UP, 0, true, true, 11_050)
        assertEquals(r(true, true), f.onKey(PREV, ACTION_DOWN, 0, true, true, 11_500))
    }

    @Test fun otherKeysNeverConsumed() {
        val f = MediaKeyFilter()
        for (k in listOf(NEXT, PLAY_PAUSE, 126, 127, 79)) {
            assertEquals(r(false, false), f.onKey(k, ACTION_DOWN, 0, true, true, 0))
            assertEquals(r(false, false), f.onKey(k, ACTION_UP, 0, true, true, 10))
        }
    }

    @Test fun noBluetoothPassesThrough() {
        val f = MediaKeyFilter()
        assertEquals(r(false, false), f.onKey(PREV, ACTION_DOWN, 0, false, true, 0))
        assertEquals(r(false, false), f.onKey(PREV, ACTION_UP, 0, false, true, 10))
        // 之後接上耳機就立刻能用（沒被防連發卡住）
        assertEquals(r(true, true), f.onKey(PREV, ACTION_DOWN, 0, true, true, 100))
    }

    @Test fun disabledPassesThrough() {
        val f = MediaKeyFilter()
        assertEquals(r(false, false), f.onKey(PREV, ACTION_DOWN, 0, true, false, 0))
        assertEquals(r(false, false), f.onKey(PREV, ACTION_UP, 0, true, false, 10))
    }

    @Test fun strayUpWithoutDownNotConsumed() {
        val f = MediaKeyFilter()
        assertEquals(r(false, false), f.onKey(PREV, ACTION_UP, 0, true, true, 0))
    }

    @Test fun otherKeyBetweenDoesNotBreakPreviousPair() {
        val f = MediaKeyFilter()
        f.onKey(PREV, ACTION_DOWN, 0, true, true, 0)
        assertEquals(r(false, false), f.onKey(PLAY_PAUSE, ACTION_DOWN, 0, true, true, 5))
        assertEquals(r(true, false), f.onKey(PREV, ACTION_UP, 0, true, true, 10))
    }
}
