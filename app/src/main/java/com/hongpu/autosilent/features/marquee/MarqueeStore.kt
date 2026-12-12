package com.hongpu.autosilent.features.marquee

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import java.util.concurrent.atomic.AtomicInteger

/** 跑馬燈設定存取：每個小工具一份＋全域流暢度＋夜間提醒。 */
object MarqueeStore {
    private const val FILE = "marquee_w"
    private const val LEGACY = "marquee"
    private val FIELDS = listOf("text", "scroll", "speed", "gap", "sep", "size", "bold", "font", "shadow",
        "fg", "bg", "bga", "corner", "pad", "align", "ls", "fade", "tap")

    /** 設定改變時 +1；捲動服務看到數字變了才重新讀設定（不必每一格都讀）。 */
    private val version = AtomicInteger(0)
    fun version() = version.get()
    fun bump() { version.incrementAndGet() }

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private fun k(id: Int, n: String) = "w${id}_$n"

    fun ids(c: Context): IntArray =
        AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, MarqueeWidgetProvider::class.java))

    fun exists(c: Context, id: Int) = sp(c).contains(k(id, "text"))

    fun load(c: Context, id: Int): MqConfig {
        val p = sp(c)
        if (!p.contains(k(id, "text"))) return template(c)
        val d = MqConfig()
        return MqConfig(
            text = p.getString(k(id, "text"), d.text) ?: d.text,
            scroll = p.getBoolean(k(id, "scroll"), d.scroll),
            speedDp = p.getInt(k(id, "speed"), d.speedDp),
            gapDp = p.getInt(k(id, "gap"), d.gapDp),
            separator = p.getString(k(id, "sep"), d.separator) ?: d.separator,
            textSizeSp = p.getInt(k(id, "size"), d.textSizeSp),
            bold = p.getBoolean(k(id, "bold"), d.bold),
            font = p.getInt(k(id, "font"), d.font),
            shadow = p.getBoolean(k(id, "shadow"), d.shadow),
            textColor = p.getInt(k(id, "fg"), d.textColor),
            bgColor = p.getInt(k(id, "bg"), d.bgColor),
            bgAlpha = p.getInt(k(id, "bga"), d.bgAlpha),
            cornerDp = p.getInt(k(id, "corner"), d.cornerDp),
            paddingDp = p.getInt(k(id, "pad"), d.paddingDp),
            align = p.getInt(k(id, "align"), d.align),
            lineSpacing = p.getFloat(k(id, "ls"), d.lineSpacing),
            edgeFade = p.getBoolean(k(id, "fade"), d.edgeFade),
            tapToConfig = p.getBoolean(k(id, "tap"), d.tapToConfig),
        ).sanitized()
    }

    fun save(c: Context, id: Int, raw: MqConfig) {
        val cfg = raw.sanitized()
        sp(c).edit()
            .putString(k(id, "text"), cfg.text).putBoolean(k(id, "scroll"), cfg.scroll)
            .putInt(k(id, "speed"), cfg.speedDp).putInt(k(id, "gap"), cfg.gapDp)
            .putString(k(id, "sep"), cfg.separator).putInt(k(id, "size"), cfg.textSizeSp)
            .putBoolean(k(id, "bold"), cfg.bold).putInt(k(id, "font"), cfg.font)
            .putBoolean(k(id, "shadow"), cfg.shadow).putInt(k(id, "fg"), cfg.textColor)
            .putInt(k(id, "bg"), cfg.bgColor).putInt(k(id, "bga"), cfg.bgAlpha)
            .putInt(k(id, "corner"), cfg.cornerDp).putInt(k(id, "pad"), cfg.paddingDp)
            .putInt(k(id, "align"), cfg.align).putFloat(k(id, "ls"), cfg.lineSpacing)
            .putBoolean(k(id, "fade"), cfg.edgeFade).putBoolean(k(id, "tap"), cfg.tapToConfig)
            .putInt("last_saved", id)
            .apply()
        bump()
    }

    fun delete(c: Context, id: Int) {
        val e = sp(c).edit()
        FIELDS.forEach { e.remove(k(id, it)) }
        e.apply(); bump()
    }

    /**
     * 新小工具的起始樣式：最近存過的那個小工具 → 舊版（v2.3～v2.9）的共用設定 → 預設值。
     * 這樣升級後桌面上原本的跑馬燈會維持原樣，第二個小工具也會沿用你的風格。
     */
    fun template(c: Context): MqConfig {
        val last = sp(c).getInt("last_saved", -1)
        if (last >= 0 && sp(c).contains(k(last, "text"))) return load(c, last)
        val lp = c.getSharedPreferences(LEGACY, Context.MODE_PRIVATE)
        if (lp.contains("text") || lp.contains("bgColor")) {
            return LegacyMarquee.convert(
                lp.getString("text", null),
                if (lp.contains("textColor")) lp.getInt("textColor", 0) else null,
                if (lp.contains("bgColor")) lp.getInt("bgColor", 0) else null,
                if (lp.contains("bgAlpha")) lp.getInt("bgAlpha", 0) else null,
                if (lp.contains("radius")) lp.getInt("radius", 0) else null,
                if (lp.contains("sizeSp")) lp.getInt("sizeSp", 0) else null,
                if (lp.contains("bold")) lp.getBoolean("bold", false) else null,
                lp.getString("speed", null),
            )
        }
        return MqConfig()
    }

    // ---------- 全域 ----------
    fun fps(c: Context) = MqMath.clampFps(sp(c).getInt("global_fps", 16))
    fun setFps(c: Context, v: Int) { sp(c).edit().putInt("global_fps", MqMath.clampFps(v)).apply(); bump() }

    /** 小工具目前的像素大小（直向用 最小寬×最大高，橫向用 最大寬×最小高）。 */
    fun sizePx(c: Context, id: Int): Pair<Int, Int> {
        val o = AppWidgetManager.getInstance(c).getAppWidgetOptions(id)
        val portrait = c.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        var wDp = o.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        var hDp = o.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        if (wDp <= 0) wDp = 250
        if (hDp <= 0) hDp = 56
        val d = c.resources.displayMetrics.density
        return (wDp * d).toInt().coerceIn(40, 2000) to (hDp * d).toInt().coerceIn(24, 1200)
    }

    // ---------- 夜間提醒 ----------
    fun nudge(c: Context): NudgeConfig {
        val p = sp(c); val d = NudgeConfig()
        return NudgeConfig(
            enabled = p.getBoolean("n_on", d.enabled), startMin = p.getInt("n_start", d.startMin),
            endMin = p.getInt("n_end", d.endMin), intervalMin = p.getInt("n_every", d.intervalMin),
            message = p.getString("n_msg", d.message) ?: d.message,
            showOverlay = p.getBoolean("n_overlay", d.showOverlay), showNotification = p.getBoolean("n_notif", d.showNotification),
            durationSec = p.getInt("n_dur", d.durationSec), atTop = p.getBoolean("n_top", d.atTop),
        )
    }

    fun saveNudge(c: Context, n: NudgeConfig) {
        sp(c).edit().putBoolean("n_on", n.enabled).putInt("n_start", n.startMin).putInt("n_end", n.endMin)
            .putInt("n_every", n.intervalMin).putString("n_msg", n.message.take(60))
            .putBoolean("n_overlay", n.showOverlay).putBoolean("n_notif", n.showNotification)
            .putInt("n_dur", n.durationSec).putBoolean("n_top", n.atTop).apply()
    }

    fun nudgeCount(c: Context) = sp(c).getInt("n_count", 0)
    fun nudgeLast(c: Context) = sp(c).getLong("n_last", 0L)
    fun setNudgeFired(c: Context, count: Int, at: Long) = sp(c).edit().putInt("n_count", count).putLong("n_last", at).apply()

    // ---------- 首頁 ----------
    fun summary(c: Context): String {
        val n = ids(c).size
        val nudge = if (nudge(c).enabled) "・夜間提醒開啟" else ""
        return (if (n > 0) "桌面上有 $n 個跑馬燈" else "尚未放到桌面") + nudge
    }
}
