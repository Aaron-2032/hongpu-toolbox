package com.hongpu.autosilent.features.nfccard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NfcCardUrlTest {
    @Test fun defaultIsLiveCardPage() {
        assertEquals("https://card.entree-tw.com", NfcCard.DEFAULT_URL)
        assertNull(NfcCard.validate(NfcCard.DEFAULT_URL))
        // NDEF：https:// 前綴 0x04 + "card.entree-tw.com"
        val rest = "card.entree-tw.com".toByteArray()
        val expected = byteArrayOf(0xD1.toByte(), 0x01, (rest.size + 1).toByte(), 'U'.code.toByte(), 0x04) + rest
        assertArrayEquals(expected, Ndef.uriMessage(NfcCard.DEFAULT_URL))
    }

    @Test fun legacyDefaultMigrates() {
        for (old in listOf("https://company.entree-tw.com", "https://company.entree-tw.com/",
                " HTTPS://Company.Entree-TW.com ", "http://company.entree-tw.com")) {
            assertEquals(old, NfcCard.DEFAULT_URL, NfcCard.migratedUrl(old))
        }
    }

    @Test fun customUrlPreserved() {
        assertNull(NfcCard.migratedUrl(null))                       // 從未設定 → 直接用新預設
        assertNull(NfcCard.migratedUrl("https://card.entree-tw.com"))
        assertNull(NfcCard.migratedUrl("https://company.entree-tw.com/about"))
        assertNull(NfcCard.migratedUrl("https://example.com"))
        assertNull(NfcCard.migratedUrl("https://entree-tw.com"))
    }

    @Test fun igVersionOnlyForDefaultCard() {
        assertEquals("https://card.entree-tw.com/me", NfcCard.meUrl(NfcCard.DEFAULT_URL))
        assertEquals("https://card.entree-tw.com/me", NfcCard.meUrl(" https://card.entree-tw.com/ "))
        assertEquals("https://card.entree-tw.com/me", NfcCard.meUrl("HTTPS://Card.Entree-TW.com"))
        assertNull(NfcCard.meUrl("https://example.com"))
        assertNull(NfcCard.meUrl("https://card.entree-tw.com/me"))   // 已經是 /me 不再疊加
        assertNull(NfcCard.validate("https://card.entree-tw.com/me"))
    }
}
