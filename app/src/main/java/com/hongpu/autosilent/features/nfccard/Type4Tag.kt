package com.hongpu.autosilent.features.nfccard

/**
 * NFC Forum Type 4 Tag 模擬（純邏輯、無 Android 依賴，可單元測試）。
 * 流程：SELECT AID → SELECT CC(E103) → READ CC → SELECT NDEF(E104) → READ NLEN → READ NDEF。
 */
class Type4Tag(ndefMessage: ByteArray, private val onFullyRead: () -> Unit = {}) {

    companion object {
        val AID = hex("D2760000850101")
        const val CC_ID = 0xE103
        const val NDEF_ID = 0xE104
        val SW_OK = hex("9000")
        val SW_NOT_FOUND = hex("6A82")          // 找不到檔案/應用
        val SW_WRONG_LENGTH = hex("6700")
        val SW_NO_EF = hex("6986")              // 尚未選取檔案
        val SW_SECURITY = hex("6982")           // 唯讀，不允許寫入
        val SW_WRONG_OFFSET = hex("6B00")
        val SW_INS_UNSUPPORTED = hex("6D00")
        val SW_CLA_UNSUPPORTED = hex("6E00")

        fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** NDEF 檔 = 2 位元組長度 (NLEN) + NDEF 訊息 */
    val ndefFile: ByteArray = byteArrayOf((ndefMessage.size shr 8).toByte(), ndefMessage.size.toByte()) + ndefMessage

    /** Capability Container（15 bytes），宣告 NDEF 檔為唯讀 */
    val ccFile: ByteArray = byteArrayOf(
        0x00, 0x0F,             // CCLEN
        0x20,                   // Mapping version 2.0
        0x00, 0xFF.toByte(),    // MLe：一次最多回傳 255 bytes
        0x00, 0xFF.toByte(),    // MLc
        0x04, 0x06,             // NDEF File Control TLV
        0xE1.toByte(), 0x04,    // NDEF 檔 ID
        (ndefFile.size shr 8).toByte(), ndefFile.size.toByte(), // 最大 NDEF 檔大小
        0x00,                   // 讀取：允許
        0xFF.toByte(),          // 寫入：不允許（唯讀）
    )

    private var appSelected = false
    private var current: ByteArray? = null
    private var reported = false

    fun process(apdu: ByteArray): ByteArray {
        if (apdu.size < 4) return SW_WRONG_LENGTH
        if (apdu[0].toInt() and 0xFF != 0x00) return SW_CLA_UNSUPPORTED
        val ins = apdu[1].toInt() and 0xFF
        val p1 = apdu[2].toInt() and 0xFF
        val p2 = apdu[3].toInt() and 0xFF
        return when (ins) {
            0xA4 -> select(apdu, p1)
            0xB0 -> read(apdu, p1, p2)
            0xD6 -> if (appSelected) SW_SECURITY else SW_NOT_FOUND
            else -> SW_INS_UNSUPPORTED
        }
    }

    private fun data(apdu: ByteArray): ByteArray? {
        if (apdu.size < 5) return null
        val lc = apdu[4].toInt() and 0xFF
        if (apdu.size < 5 + lc) return null
        return apdu.copyOfRange(5, 5 + lc)
    }

    private fun select(apdu: ByteArray, p1: Int): ByteArray {
        val d = data(apdu) ?: return SW_WRONG_LENGTH
        return when (p1) {
            0x04 -> if (d.contentEquals(AID)) {
                appSelected = true; current = null; reported = false; SW_OK
            } else {
                appSelected = false; current = null; SW_NOT_FOUND
            }
            0x00 -> {
                if (!appSelected || d.size != 2) return SW_NOT_FOUND
                when (((d[0].toInt() and 0xFF) shl 8) or (d[1].toInt() and 0xFF)) {
                    CC_ID -> { current = ccFile; SW_OK }
                    NDEF_ID -> { current = ndefFile; SW_OK }
                    else -> { current = null; SW_NOT_FOUND }
                }
            }
            else -> SW_NOT_FOUND
        }
    }

    private fun read(apdu: ByteArray, p1: Int, p2: Int): ByteArray {
        val file = current ?: return SW_NO_EF
        val offset = ((p1 and 0x7F) shl 8) or p2
        if (offset > file.size) return SW_WRONG_OFFSET
        val le = if (apdu.size >= 5) (apdu[4].toInt() and 0xFF).let { if (it == 0) 256 else it } else 256
        val end = minOf(file.size, offset + le)
        if (file === ndefFile && end == file.size && end > 2 && !reported) {
            reported = true
            onFullyRead()
        }
        return file.copyOfRange(offset, end) + SW_OK
    }
}

/** 建立只含一筆 URI 記錄的 NDEF 訊息。 */
object Ndef {
    private val prefixes = listOf(
        "https://www." to 0x02, "http://www." to 0x01, "https://" to 0x04, "http://" to 0x03,
    )

    fun uriMessage(uri: String): ByteArray {
        val (code, rest) = prefixes.firstOrNull { uri.startsWith(it.first) }
            ?.let { it.second to uri.substring(it.first.length) } ?: (0x00 to uri)
        val payload = byteArrayOf(code.toByte()) + rest.toByteArray(Charsets.UTF_8)
        val type = byteArrayOf('U'.code.toByte())
        return if (payload.size < 256) {
            // MB ME SR, TNF=1 (Well-known)
            byteArrayOf(0xD1.toByte(), 0x01, payload.size.toByte()) + type + payload
        } else {
            val n = payload.size
            byteArrayOf(0xC1.toByte(), 0x01, (n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte()) +
                type + payload
        }
    }
}
