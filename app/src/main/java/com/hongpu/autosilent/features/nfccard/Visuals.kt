package com.hongpu.autosilent.features.nfccard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** 在手機本機產生 QR Code（不需網路）。 */
object Qr {
    fun bitmap(text: String, size: Int): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8")
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val px = IntArray(m.width * m.height)
        for (y in 0 until m.height) for (x in 0 until m.width)
            px[y * m.width + x] = if (m[x, y]) Color.BLACK else Color.WHITE
        return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
    }
}

/** 示意圖：手機背面，NFC 感應區在中間。 */
class AntennaView(c: Context) : View(c) {
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f; color = Color.WHITE }
    private val cam = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GRAY }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f; color = Color.rgb(255, 213, 79) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 213, 79) }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat(); val w = h * 0.5f
        val left = (width - w) / 2f
        canvas.drawRoundRect(RectF(left, 4f, left + w, h - 4f), w * 0.15f, w * 0.15f, body)
        canvas.drawRoundRect(RectF(left + w * 0.12f, h * 0.06f, left + w * 0.42f, h * 0.24f), 10f, 10f, cam)
        val cx = left + w / 2f; val cy = h * 0.5f
        canvas.drawCircle(cx, cy, w * 0.10f, dot)
        canvas.drawCircle(cx, cy, w * 0.22f, ring)
        canvas.drawCircle(cx, cy, w * 0.34f, ring.apply { alpha = 120 })
        ring.alpha = 255
    }
}
