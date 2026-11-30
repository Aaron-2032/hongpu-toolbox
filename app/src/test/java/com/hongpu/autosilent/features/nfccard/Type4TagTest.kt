package com.hongpu.autosilent.features.nfccard

import com.hongpu.autosilent.features.nfccard.Type4Tag.Companion.hex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Type4TagTest {
    private val url = "https://company.entree-tw.com"
    private val msg = Ndef.uriMessage(url)
    private var reads = 0
    private val tag = Type4Tag(msg) { reads++ }

    private fun cmd(s: String) = tag.process(hex(s.replace(" ", "")))
    private fun sw(r: ByteArray) = "%02X%02X".format(r[r.size - 2], r[r.size - 1])
    private fun body(r: ByteArray) = r.copyOfRange(0, r.size - 2)

    private val selectApp = "00 A4 04 00 07 D2760000850101 00"
    private val selectCc = "00 A4 00 0C 02 E103"
    private val selectNdef = "00 A4 00 0C 02 E104"

    @Test fun ndefUriRecordEncoding() {
        val rest = "company.entree-tw.com".toByteArray()
        val expected = byteArrayOf(0xD1.toByte(), 0x01, (rest.size + 1).toByte(), 'U'.code.toByte(), 0x04) + rest
        assertArrayEquals(expected, msg)
        // https://www. 用前綴 0x02
        assertEquals(0x02, Ndef.uriMessage("https://www.example.com")[4].toInt())
    }

    @Test fun selectAid() {
        assertEquals("9000", sw(cmd(selectApp)))
        assertEquals("6A82", sw(cmd("00 A4 04 00 07 A0000000031010 00"))) // 其他 AID
    }

    @Test fun fileSelectRequiresApp() {
        assertEquals("6A82", sw(cmd(selectCc)))
        cmd(selectApp)
        assertEquals("9000", sw(cmd(selectCc)))
        assertEquals("9000", sw(cmd("00 A4 00 00 02 E104"))) // P2=00 也接受
        assertEquals("6A82", sw(cmd("00 A4 00 0C 02 E105")))  // 不存在的檔案
    }

    @Test fun readCapabilityContainer() {
        cmd(selectApp); cmd(selectCc)
        val r = cmd("00 B0 00 00 0F")
        assertEquals("9000", sw(r))
        val cc = body(r)
        assertEquals(15, cc.size)
        assertArrayEquals(hex("000F20"), cc.copyOfRange(0, 3))
        assertArrayEquals(hex("0406E104"), cc.copyOfRange(7, 11))
        val max = ((cc[11].toInt() and 0xFF) shl 8) or (cc[12].toInt() and 0xFF)
        assertEquals(msg.size + 2, max)
        assertEquals(0x00, cc[13].toInt())                 // 可讀
        assertEquals(0xFF, cc[14].toInt() and 0xFF)        // 唯讀
    }

    @Test fun readNdefWithOffsets() {
        cmd(selectApp); cmd(selectNdef)
        // 先讀 NLEN
        val nlen = body(cmd("00 B0 00 00 02"))
        assertEquals(msg.size, ((nlen[0].toInt() and 0xFF) shl 8) or (nlen[1].toInt() and 0xFF))
        assertEquals(0, reads)
        // 分兩段讀
        val a = body(cmd("00 B0 00 02 0A"))
        assertEquals(0, reads)
        val b = body(cmd("00 B0 00 0C %02X".format(msg.size - 10)))
        assertArrayEquals(msg, a + b)
        assertEquals(1, reads) // 讀完整份才計一次
        // 重讀不重複計數
        cmd("00 B0 00 02 %02X".format(msg.size))
        assertEquals(1, reads)
        // Le 超過剩餘長度：只回剩下的
        val tail = cmd("00 B0 00 %02X FF".format(msg.size))
        assertEquals("9000", sw(tail)); assertEquals(2, body(tail).size)
        // offset 超過檔案
        assertEquals("6B00", sw(cmd("00 B0 01 00 01")))
    }

    @Test fun newSessionCountsAgain() {
        cmd(selectApp); cmd(selectNdef); cmd("00 B0 00 00 00")   // Le=00 → 256，一次讀完
        assertEquals(1, reads)
        cmd(selectApp); cmd(selectNdef); cmd("00 B0 00 00 00")
        assertEquals(2, reads)
    }

    @Test fun unknownAndInvalidCommands() {
        assertEquals("6D00", sw(cmd("00 CA 00 00 00")))          // 未知指令
        assertEquals("6E00", sw(cmd("80 A4 04 00 07 D2760000850101")))
        assertEquals("6700", sw(cmd("00 A4")))
        cmd(selectApp)
        assertEquals("6986", sw(cmd("00 B0 00 00 02")))          // 未選檔就讀
        cmd(selectNdef)
        assertEquals("6982", sw(cmd("00 D6 00 00 01 00")))       // 唯讀，拒絕寫入
    }
}
