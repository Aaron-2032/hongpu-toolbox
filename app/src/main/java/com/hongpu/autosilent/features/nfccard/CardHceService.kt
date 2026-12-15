package com.hongpu.autosilent.features.nfccard

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

/** 讓手機模擬成一張存著網址的 NFC 標籤。 */
class CardHceService : HostApduService() {
    private var tag: Type4Tag? = null

    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray {
        val t = tag ?: Type4Tag(Ndef.uriMessage(NfcCard.shareUrl(this))) { NfcCard.recordTap(this) }
            .also { tag = it }
        return t.process(commandApdu)
    }

    override fun onDeactivated(reason: Int) {
        tag = null // 每位對象重新開始（自動重新待命）
    }
}
