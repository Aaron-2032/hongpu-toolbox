package com.hongpu.autosilent.features.marquee

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** 純計算（可單元測試）：文字要切成幾段、解析度要縮多少，才不會超過小工具的資料上限。 */
object MarqueeMath {
    /** 單次更新允許的圖片總量（ALPHA_8 每像素 1 byte）。小工具更新有 1MB 傳輸上限，保留餘裕。 */
    const val BYTE_BUDGET = 600_000
    const val MAX_SLICES = 40

    data class Plan(val slices: Int, val scale: Float, val repeat: Boolean)

    /**
     * @param textWidth 文字在 1x 解析度下的寬度（px）
     * @param gap 文字結尾到下一輪開頭的空白（px）
     * @param width 小工具寬度（px）
     * @param lineHeight 文字列高度（px）
     */
    fun plan(textWidth: Float, gap: Float, width: Int, lineHeight: Int): Plan {
        require(width > 0 && lineHeight > 0)
        var n = ceil((textWidth + gap) / width).toInt().coerceAtLeast(1)
        val repeat = n == 1           // 文字很短：每一段都放一次，避免只有一段不會動
        if (repeat) n = 2
        n = min(n, MAX_SLICES)
        val bytesAt1x = n.toLong() * width * lineHeight
        val scale = if (bytesAt1x <= BYTE_BUDGET) 1f
        else max(0.25f, sqrt(BYTE_BUDGET.toFloat() / bytesAt1x).toFloat())
        return Plan(n, scale, repeat)
    }

    /** 這段文字最多能顯示多少寬度（超過就截斷）。 */
    fun maxTextWidth(width: Int, gap: Float) = MAX_SLICES * width - gap
}
