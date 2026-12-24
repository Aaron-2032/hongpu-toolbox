package com.hongpu.autosilent.features.library

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** 產生純白底、四周留 4 格白邊（quiet zone）的高對比 QR，方便閘門掃描器讀取。 */
object LibraryQrBitmap {
    fun make(text: String, sizePx: Int): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 4, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8")
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val n = m.width
        val scale = maxOf(1, sizePx / n)
        val side = n * scale
        val px = IntArray(side * side)
        for (y in 0 until side) for (x in 0 until side)
            px[y * side + x] = if (m[x / scale, y / scale]) Color.BLACK else Color.WHITE
        return Bitmap.createBitmap(px, side, side, Bitmap.Config.ARGB_8888)
    }
}
