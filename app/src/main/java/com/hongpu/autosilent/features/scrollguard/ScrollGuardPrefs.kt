package com.hongpu.autosilent.features.scrollguard

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DailyStats(val blocked: Int, val stopped: Int, val unlocked: Int)

/** 防無意識滑動的本機設定（各 App 獨立開關與觸發分鐘數）、輪流游標與今日統計。 */
object ScrollGuardPrefs {
    private const val FILE = "scroll_guard"
    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun todayKey(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    fun load(c: Context): ScrollGuardConfig {
        val p = sp(c)
        val legacyLimit = p.getInt("limit_min", 3).coerceIn(1, 60)
        val watched = buildSet {
            for (app in GuardApp.values()) {
                if (p.getBoolean(app.watchPrefKey, true)) add(app)
            }
        }
        val limits = buildMap {
            for (app in GuardApp.values()) {
                val fallback = if (app.defaultLimitMinutes == 0) 0 else legacyLimit
                val v = if (p.contains(app.limitPrefKey)) p.getInt(app.limitPrefKey, app.defaultLimitMinutes) else fallback
                put(app, v.coerceIn(0, 60))
            }
        }
        val rawMarquee = p.getString("marquee", "")?.trim().orEmpty()
        // 舊版若存著預設字串，視為未自訂，讓智慧跑馬燈可依 App 與模式自動適配
        val customMarquee = if (rawMarquee == ScrollGuardConfig.DEFAULT_MARQUEE || rawMarquee == ScrollGuardConfig.LEGACY_DEFAULT_MARQUEE_ZH) "" else rawMarquee
        return ScrollGuardConfig(
            enabled = p.getBoolean("enabled", false),
            watchedApps = watched,
            appLimitMinutes = limits,
            mode = BlockMode.parse(p.getString("mode", BlockMode.ROTATE.key)),
            customMarqueeText = customMarquee,
            phraseText = p.getString("phrase", ScrollGuardConfig.DEFAULT_PHRASE)
                ?.takeIf { it.isNotBlank() } ?: ScrollGuardConfig.DEFAULT_PHRASE,
            reopenCooldownMinutes = ScrollGuardConfig.sanitizeCooldown(
                p.getInt("reopen_cooldown_min", ScrollGuardConfig.DEFAULT_REOPEN_COOLDOWN_MINUTES),
            ),
            openConfirmEnabled = p.getBoolean("open_confirm_enabled", true),
        )
    }

    fun setOpenConfirmEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("open_confirm_enabled", on).apply()

    fun loadNight(c: Context): NightGuardConfig {
        val p = sp(c)
        return NightGuardConfig(
            enabled = p.getBoolean("night_enabled", true),
            startMinute = NightGuardLogic.sanitizeMinute(p.getInt("night_start", NightGuardLogic.DEFAULT_START_MINUTE), NightGuardLogic.DEFAULT_START_MINUTE),
            endMinute = NightGuardLogic.sanitizeMinute(p.getInt("night_end", NightGuardLogic.DEFAULT_END_MINUTE), NightGuardLogic.DEFAULT_END_MINUTE),
        )
    }

    fun setNightEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("night_enabled", on).apply()
    fun setNightStart(c: Context, minute: Int) = sp(c).edit().putInt("night_start", minute.coerceIn(0, 1439)).apply()
    fun setNightEnd(c: Context, minute: Int) = sp(c).edit().putInt("night_end", minute.coerceIn(0, 1439)).apply()

    fun nightNextAllowed(c: Context): Long = sp(c).getLong("night_next_allowed", 0L)
    fun setNightNextAllowed(c: Context, atMs: Long) {
        val ed = sp(c).edit()
        if (atMs > 0L) ed.putLong("night_next_allowed", atMs) else ed.remove("night_next_allowed")
        ed.apply()
    }

    fun setEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("enabled", on).apply()
    fun setWatchApp(c: Context, app: GuardApp, on: Boolean) = sp(c).edit().putBoolean(app.watchPrefKey, on).apply()
    fun setAppLimitMinutes(c: Context, app: GuardApp, min: Int) = sp(c).edit().putInt(app.limitPrefKey, min.coerceIn(0, 60)).apply()
    fun setMode(c: Context, mode: BlockMode) = sp(c).edit().putString("mode", mode.key).apply()
    fun setCustomMarqueeText(c: Context, text: String) {
        val t = text.trim()
        sp(c).edit().putString("marquee", if (t == ScrollGuardConfig.DEFAULT_MARQUEE || t == ScrollGuardConfig.LEGACY_DEFAULT_MARQUEE_ZH) "" else t).apply()
    }
    fun setPhraseText(c: Context, text: String) =
        sp(c).edit().putString("phrase", text.trim().ifEmpty { ScrollGuardConfig.DEFAULT_PHRASE }).apply()

    fun setReopenCooldownMinutes(c: Context, minutes: Int) =
        sp(c).edit().putInt("reopen_cooldown_min", ScrollGuardConfig.sanitizeCooldown(minutes)).apply()

    private fun cooldownKey(app: GuardApp) = "cooldown_until_${app.watchPrefKey}"

    fun loadCooldowns(c: Context, nowMs: Long = System.currentTimeMillis()): Map<GuardApp, Long> {
        val p = sp(c)
        return buildMap {
            for (app in GuardApp.values()) {
                val until = p.getLong(cooldownKey(app), 0L)
                if (until > nowMs) put(app, until)
            }
        }
    }

    fun setCooldownUntil(c: Context, app: GuardApp, untilMs: Long) {
        val ed = sp(c).edit()
        if (untilMs > 0L) ed.putLong(cooldownKey(app), untilMs) else ed.remove(cooldownKey(app))
        ed.apply()
    }

    fun clearCooldown(c: Context, app: GuardApp) = setCooldownUntil(c, app, 0L)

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
        val n = cfg.watchedApps.size
        val st = stats(c)
        val base = "監控 $n 個 App・${cfg.mode.shortLabel}"
        return if (st.stopped > 0) "$base・今日停手 ${st.stopped} 次" else base
    }
}
