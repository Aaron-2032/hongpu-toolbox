package com.hongpu.autosilent.features.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryQrTest {
    // 測試一律使用假的 lineid
    private val fake = "U00000000000000000000000000000000"

    @Test fun extractsFromFullUrl() {
        assertEquals(fake, LibraryQrParser.extractLineId("https://sms.lib.ntu.edu.tw/#/line-qrcode?lineid=$fake"))
    }

    @Test fun extractsFromQueryOnly() {
        assertEquals(fake, LibraryQrParser.extractLineId("?lineid=$fake"))
        assertEquals(fake, LibraryQrParser.extractLineId("lineid=$fake"))
        assertEquals(fake, LibraryQrParser.extractLineId("https://sms.lib.ntu.edu.tw/#/line-qrcode?x=1&lineid=$fake&y=2"))
    }

    @Test fun extractsBareIdAndTrimsWhitespace() {
        assertEquals(fake, LibraryQrParser.extractLineId(fake))
        assertEquals(fake, LibraryQrParser.extractLineId("  $fake \n"))
        assertEquals(fake, LibraryQrParser.extractLineId("https://sms.lib.ntu.edu.tw/#/line-qrcode?lineid= $fake "))
    }

    @Test fun rejectsInvalidInput() {
        assertNull(LibraryQrParser.extractLineId(null))
        assertNull(LibraryQrParser.extractLineId(""))
        assertNull(LibraryQrParser.extractLineId("   "))
        assertNull(LibraryQrParser.extractLineId("https://example.com/"))
        assertNull(LibraryQrParser.extractLineId("abc"))
        assertNull(LibraryQrParser.extractLineId("有中文的內容不是ID喔"))
    }

    @Test fun maskHidesMiddle() {
        assertEquals("U00…000", LibraryQrParser.mask(fake))
    }

    @Test fun parsesValidDateInTaipeiTime() {
        // 2026-12-24 18:41:26 (UTC+8) = 10:41:26 UTC
        assertEquals(1798108886000L, LibraryQrResponse.parseValidDate("2026/12/24 18:41:26"))
        assertNull(LibraryQrResponse.parseValidDate(""))
        assertNull(LibraryQrResponse.parseValidDate("not a date"))
    }

    @Test fun parsesApiResponse() {
        val now = 1798108828000L // 18:40:28
        val json = """{"checkCode":"QRC","code":"ABCDEFGH12345678","creatorId":"x","creatorName":"測試",
            "memberAccount":"B00000000","memberId":"y","memberName":"測試","status":"N","type":"QRC",
            "validDate":"2026/12/24 18:41:26"}"""
        val r = LibraryQrResponse.parse(json, now)
        assertTrue(r is LibraryQrResult.Ok)
        r as LibraryQrResult.Ok
        assertEquals("ABCDEFGH12345678", r.qr.code)
        assertEquals(1798108886000L, r.qr.validUntil)
        assertEquals("B00000000", r.qr.memberAccount)
    }

    @Test fun fallsBackTo60SecondsWhenValidDateUnusable() {
        val now = 1_000_000_000_000L
        assertEquals(now + 60_000, LibraryQrResponse.effectiveValidUntil(null, now))
        assertEquals(now + 60_000, LibraryQrResponse.effectiveValidUntil(now - 5_000, now))
        assertEquals(now + 60_000, LibraryQrResponse.effectiveValidUntil(now + 600_000, now))
        assertEquals(now + 40_000, LibraryQrResponse.effectiveValidUntil(now + 40_000, now))
    }

    @Test fun reportsErrorsInTraditionalChinese() {
        val a = LibraryQrResponse.parse("""{"errorCode":"NMVLPD"}""", 0L) as LibraryQrResult.Fail
        assertTrue(a.message.contains("圖書館會員"))
        val b = LibraryQrResponse.parse("""{}""", 0L)
        assertTrue(b is LibraryQrResult.Fail)
        val c = LibraryQrResponse.parse("not json", 0L)
        assertTrue(c is LibraryQrResult.Fail)
    }

    @Test fun expiryAndCountdown() {
        assertFalse(LibraryQrResponse.isExpired(10_000, 9_999))
        assertTrue(LibraryQrResponse.isExpired(10_000, 10_000))
        assertEquals(60, LibraryQrResponse.remainingSeconds(60_000, 0))
        assertEquals(1, LibraryQrResponse.remainingSeconds(60_000, 59_500))
        assertEquals(0, LibraryQrResponse.remainingSeconds(60_000, 61_000))
        assertEquals(60, LibraryQrResponse.remainingSeconds(90_000, 0))
    }

    @Test fun brightnessRestoreAlwaysGoesBackToAutomatic() {
        assertEquals(LibraryBrightnessLogic.MODE_AUTOMATIC, LibraryBrightnessLogic.restoreMode(LibraryBrightnessLogic.MODE_MANUAL))
        assertEquals(LibraryBrightnessLogic.MODE_AUTOMATIC, LibraryBrightnessLogic.restoreMode(LibraryBrightnessLogic.MODE_AUTOMATIC))
        // 連續刷新時保留第一次提升前的模式
        assertEquals(1, LibraryBrightnessLogic.prevModeToRecord(false, 1, 0))
        assertEquals(0, LibraryBrightnessLogic.prevModeToRecord(true, 0, 0))
        assertEquals(1, LibraryBrightnessLogic.prevModeToRecord(true, 0, 1))
    }
}
