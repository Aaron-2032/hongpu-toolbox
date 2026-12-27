package com.hongpu.autosilent.features.scrollguard

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DailyStats(val blocked: Int, val stopped: Int, val unlocked: Int)

/** 防無意識滑動的本機設定、輪流游標與今日統計。 */
object ScrollGuardPrefs {
    private const val FILE = "scroll_guard"
    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun todayKey(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    fun load(c: Context): ScrollGuardConfig {
        val p = sp(c)
        return ScrollGuardConfig(
            enabled = p.getBoolean("enabled", false),
            watchInstagram = p.getBoolean(GuardApp.INSTAGRAM.prefKey, true),
            watchThreads = p.getBoolean(GuardApp.THREADS.prefKey, true),
            watchYoutube = p.getBoolean(GuardApp.YOUTUBE.prefKey, true),
            limitMinutes = p.getInt("limit_min", 3).coerceIn(1, 60),
            mode = BlockMode.parse(p.getString("mode", BlockMode.ROTATE.key)),
            marqueeText = p.getString("marquee", ScrollGuardConfig.DEFAULT_MARQUEE)
                ?.takeIf { it.isNotBlank() } ?: ScrollGuardConfig.DEFAULT_MARQUEE,
            phraseText = p.getString("phrase", ScrollGuardConfig.DEFAULT_PHRASE)
                ?.takeIf { it.isNotBlank() } ?: ScrollGuardConfig.DEFAULT_PHRASE,
        )
    }

    fun setEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("enabled", on).apply()
    fun setWatchApp(c: Context, app: GuardApp, on: Boolean) = sp(c).edit().putBoolean(app.prefKey, on).apply()
    fun setLimitMinutes(c: Context, min: Int) = sp(c).edit().putInt("limit_min", min.coerceIn(1, 60)).apply()
    fun setMode(c: Context, mode: BlockMode) = sp(c).edit().putString("mode", mode.key).apply()
    fun setMarqueeText(c: Context, text: String) =
        sp(c).edit().putString("marquee", text.trim().ifEmpty { ScrollGuardConfig.DEFAULT_MARQUEE }).apply()
    fun setPhraseText(c: Context, text: String) =
        sp(c).edit().putString("phrase", text.trim().ifEmpty { ScrollGuardConfig.DEFAULT_PHRASE }).apply()

    fun rotateCursor(c: Context): Int = sp(c).getInt("rotate_cursor", 0)
    fun setRotateCursor(c: Context, v: Int) = sp(c).edit().putInt("rotate_cursor", v).apply()

    fun holdStage(c: Context): Int {
        val p = sp(c)
        return if (p.getString("hold_day", "") == todayKey()) p.getInt("hold_stage", 0) else 0
    }
    fun setHoldStage(c: Context, stage: Int) =
        sp(c).edit().putInt("hold_stage", stage.coerceIn(0, 2)).putString("hold_day", todayKey()).apply()

    private fun ensureStatDay(c: Context) {
        val p = sp(c)
        val today = todayKey()
        if (p.getString("stat_day", "") != today) {
            p.edit().putString("stat_day", today).putInt("stat_blocked", 0)
                .putInt("stat_stopped", 0).putInt("stat_unlocked", 0).apply()
        }
    }

    fun stats(c: Context): DailyStats {
        ensureStatDay(c)
        val p = sp(c)
        return DailyStats(p.getInt("stat_blocked", 0), p.getInt("stat_stopped", 0), p.getInt("stat_unlocked", 0))
    }

    fun incBlocked(c: Context) { ensureStatDay(c); val p = sp(c); p.edit().putInt("stat_blocked", p.getInt("stat_blocked", 0) + 1).apply() }
    fun incStopped(c: Context) { ensureStatDay(c); val p = sp(c); p.edit().putInt("stat_stopped", p.getInt("stat_stopped", 0) + 1).apply() }
    fun incUnlocked(c: Context) { ensureStatDay(c); val p = sp(c); p.edit().putInt("stat_unlocked", p.getInt("stat_unlocked", 0) + 1).apply() }

    fun summary(c: Context): String {
        val cfg = load(c)
        if (!cfg.enabled) return "未開啟"
        val st = stats(c)
        val base = "滿 ${cfg.limitMinutes} 分鐘・${cfg.mode.shortLabel}"
        return if (st.stopped > 0) "$base・今日停手 ${st.stopped} 次" else base
    }
}
