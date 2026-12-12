package com.hongpu.autosilent.features.marquee

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 桌面跑馬燈：純邏輯（不依賴 Android，可單元測試）。
 * 設定項目沿用原本的「桌面跑馬燈」App（com.aaron.marquee v1.2），每個桌面小工具各自一份。
 */
data class MqConfig(
    val text: String = DEFAULT_TEXT,
    val scroll: Boolean = true,
    val speedDp: Int = 45,          // 捲動速度 dp/秒（10–200）
    val gapDp: Int = 60,            // 每輪之間的空白 dp（10–250）
    val separator: String = "　·　", // 多行接成一行時的分隔符
    val textSizeSp: Int = 15,       // 8–60
    val bold: Boolean = false,
    val font: Int = 0,              // 0 黑體 / 1 明體 / 2 等寬
    val shadow: Boolean = false,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val bgColor: Int = 0xFF000000.toInt(),
    val bgAlpha: Int = 110,         // 0–255
    val cornerDp: Int = 24,         // 0–60
    val paddingDp: Int = 12,        // 0–48
    val align: Int = 1,             // 0 靠左 / 1 置中 / 2 靠右
    val lineSpacing: Float = 1.1f,  // 靜態模式行距 0.8–2.2
    val edgeFade: Boolean = true,
    val tapToConfig: Boolean = true,
) {
    companion object {
        const val DEFAULT_TEXT = "點我開啟設定　·　字級、顏色、速度都能調"
        const val MAX_TEXT = 2000
    }

    /** 把所有數值限制在合理範圍（讀到舊資料或亂填時也不會壞）。 */
    fun sanitized() = copy(
        text = text.take(MAX_TEXT),
        speedDp = speedDp.coerceIn(10, 200),
        gapDp = gapDp.coerceIn(10, 250),
        separator = separator.take(12),
        textSizeSp = textSizeSp.coerceIn(8, 60),
        font = font.coerceIn(0, 2),
        bgAlpha = bgAlpha.coerceIn(0, 255),
        cornerDp = cornerDp.coerceIn(0, 60),
        paddingDp = paddingDp.coerceIn(0, 48),
        align = align.coerceIn(0, 2),
        lineSpacing = lineSpacing.coerceIn(0.8f, 2.2f),
    )
}

object MqText {
    /** 跑馬燈模式：多行內容用分隔符接成一整條（空白行略過）。 */
    fun singleLine(text: String, separator: String): String =
        text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(separator)

    /** 首頁清單用的短預覽。 */
    fun preview(text: String, max: Int = 24): String {
        val s = text.replace("\n", " · ").trim()
        return if (s.codePointCount(0, s.length) <= max) s else s.substring(0, s.offsetByCodePoints(0, max)) + "…"
    }
}

object MqMath {
    /** 一輪長度（文字寬＋間隔）；塞得下或不是捲動模式回 0。 */
    fun cycle(scroll: Boolean, textWidth: Float, innerWidth: Float, gapPx: Float): Float =
        if (!scroll || textWidth <= 0f || textWidth <= innerWidth) 0f else textWidth + gapPx

    /** 依經過時間前進，保持在 [0, cycle)。 */
    fun advance(offset: Float, speedPx: Float, dtSec: Float, cycle: Float): Float {
        if (cycle <= 0f) return 0f
        var o = offset + speedPx * dtSec.coerceIn(0f, 0.5f)
        if (o >= cycle) o -= cycle * floor(o / cycle)
        if (o < 0f) o += cycle
        return o
    }

    /** 這個位移下，要畫文字的所有 x 座標（重複接上，直到超出畫面）。 */
    fun drawPositions(pad: Float, offset: Float, cycle: Float, width: Float): List<Float> {
        if (cycle <= 0f) return listOf(pad)
        val out = ArrayList<Float>()
        var x = pad - offset
        while (x < width && out.size < 64) { out += x; x += cycle }
        return out
    }

    /** 文字塞得下時的 x（依對齊）。 */
    fun alignX(align: Int, pad: Float, width: Float, textWidth: Float) = when (align) {
        0 -> pad
        2 -> width - pad - textWidth
        else -> (width - textWidth) / 2f
    }

    /** 每格的像素數上限：太大的小工具改用較低解析度畫，避免傳輸過大、耗電。 */
    fun frameScale(w: Int, h: Int, maxPixels: Int = 450_000): Float {
        val px = w.toLong() * h
        return if (px <= maxPixels) 1f else max(0.4f, sqrt(maxPixels.toFloat() / px))
    }

    /** 流暢度：省電 10 / 標準 16 / 流暢 25 fps（與原 App 相同）。 */
    val FPS_LEVELS = listOf(10 to "省電", 16 to "標準", 25 to "流暢")
    fun clampFps(v: Int) = v.coerceIn(5, 30)
    fun frameDelayMs(fps: Int, renderMs: Long) = max(8L, 1000L / clampFps(fps) - renderMs)

    /** 預覽框比例：用小工具實際尺寸，沒有就用 4×1。 */
    fun previewHeight(previewWidth: Int, widgetW: Int, widgetH: Int): Int {
        if (widgetW <= 0 || widgetH <= 0) return previewWidth / 5
        return (previewWidth.toFloat() * widgetH / widgetW).toInt().coerceIn(previewWidth / 9, previewWidth)
    }
}

object ColorHex {
    fun format(color: Int) = String.format(java.util.Locale.US, "#%06X", 0xFFFFFF and color)

    /** 接受 #RRGGBB 或 #AARRGGBB（# 可省略）；格式錯回 null。 */
    fun parse(s: String): Int? {
        val t = s.trim().removePrefix("#")
        if (t.length != 6 && t.length != 8) return null
        if (!t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val v = t.toLong(16)
        return if (t.length == 6) (0xFF000000L or v).toInt() else v.toInt()
    }

    /** 原 App 的 16 色＋常用色。 */
    val PRESETS = listOf(
        0xFFFFFFFF, 0xFF000000, 0xFFBDBDBD, 0xFF616161,
        0xFFFF5252, 0xFFFF9800, 0xFFFFD54F, 0xFFAEEA00,
        0xFF4CAF50, 0xFF26C6DA, 0xFF448AFF, 0xFF7C4DFF,
        0xFFFF80AB, 0xFF8D6E63, 0xFF1B2430, 0xFFFDF6E3,
    ).map { it.toInt() }
}

/** v2.3～v2.9 小工具箱的跑馬燈只有一組共用設定：第一次升級時轉成每個小工具的設定。 */
object LegacyMarquee {
    fun convert(
        text: String?, textColor: Int?, bgColor: Int?, bgAlphaPct: Int?, radius: Int?,
        sizeSp: Int?, bold: Boolean?, speed: String?,
    ): MqConfig {
        val d = MqConfig()
        return MqConfig(
            text = text?.takeIf { it.isNotBlank() } ?: d.text,
            textColor = textColor ?: d.textColor,
            bgColor = bgColor ?: d.bgColor,
            bgAlpha = bgAlphaPct?.let { (it.coerceIn(0, 100) * 255 + 50) / 100 } ?: d.bgAlpha,
            cornerDp = radius?.let { if (it >= 99) 60 else it } ?: d.cornerDp,
            textSizeSp = sizeSp ?: d.textSizeSp,
            bold = bold ?: d.bold,
            speedDp = when (speed) { "slow" -> 30; "fast" -> 80; "normal" -> 50; else -> d.speedDp },
        ).sanitized()
    }
}

/** 夜間提醒（原 App 功能）：時間區間內每隔幾分鐘提醒一次，只在螢幕亮著時跳出。 */
data class NudgeConfig(
    val enabled: Boolean = false,
    val startMin: Int = 23 * 60,
    val endMin: Int = 3 * 60,
    val intervalMin: Int = 15,
    val message: String = "該睡了",
    val showOverlay: Boolean = true,
    val showNotification: Boolean = false,
    val durationSec: Int = 6,
    val atTop: Boolean = true,
)

object NudgeRules {
    /** 時間區間可以跨過午夜（23:00 → 03:00）；開始＝結束代表整天。 */
    fun inWindow(start: Int, end: Int, nowMin: Int): Boolean = when {
        start == end -> true
        start < end -> nowMin in start until end
        else -> nowMin >= start || nowMin < end
    }

    /**
     * 距離下一次提醒還有幾分鐘。
     * 不在區間內 → 等到區間開始；剛進區間（或剛啟用）→ 0；剛提醒過 → 間隔後（若那時已出區間，就等下一次開始）。
     */
    fun nextDelayMin(cfg: NudgeConfig, nowMin: Int, justFired: Boolean): Int {
        val interval = cfg.intervalMin.coerceIn(1, 240)
        if (!inWindow(cfg.startMin, cfg.endMin, nowMin)) return untilStart(cfg.startMin, nowMin)
        if (!justFired) return 0
        val next = (nowMin + interval) % 1440
        return if (inWindow(cfg.startMin, cfg.endMin, next)) interval
        else untilStart(cfg.startMin, nowMin).let { if (it == 0) 1440 else it }
    }

    private fun untilStart(start: Int, nowMin: Int) = ((start - nowMin) % 1440 + 1440) % 1440

    /** 第幾次提醒：距離上次超過「間隔＋10 分鐘」就重新從 1 算（新的一晚）。 */
    fun nextCount(prevCount: Int, lastFireMs: Long, nowMs: Long, intervalMin: Int): Int =
        if (lastFireMs <= 0L || nowMs - lastFireMs > (intervalMin.coerceIn(1, 240) + 10) * 60_000L) 1 else prevCount + 1

    fun hhmm(min: Int) = String.format(java.util.Locale.US, "%02d:%02d", (min / 60) % 24, min % 60)
}
