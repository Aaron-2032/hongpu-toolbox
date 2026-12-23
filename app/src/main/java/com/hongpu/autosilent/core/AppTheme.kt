package com.hongpu.autosilent.core

import android.content.Context

/**
 * App 內三種前端設計風格（持久化在 SharedPreferences，切換後立即生效）。
 * - APPLE：預設 Apple HIG 風格，跟隨系統淺色／深色模式。
 * - SWISS：瑞士字體排印風（紙白 #F6F4EF＋墨黑 #101010＋瑞士紅 #E1251B，0px 直角）。
 * - BRUTAL：新粗獷機能風（奶油紙 #FFFDF4＋2.5dp 純黑框＋銳利硬陰影＋高彩度平面色塊）。
 */
enum class AppTheme(val key: String, val label: String) {
    APPLE("apple", "Apple"),
    SWISS("swiss", "瑞士"),
    BRUTAL("brutal", "粗獷");

    companion object {
        fun parse(key: String?): AppTheme = values().firstOrNull { it.key.equals(key, ignoreCase = true) } ?: APPLE
    }
}

/** 主題純邏輯（不依賴 Android，方便 JVM 單元測試）。 */
object AppThemeLogic {
    // 瑞士字體排印風調色盤
    const val SWISS_BG = 0xFFF6F4EF.toInt()
    const val SWISS_INK = 0xFF101010.toInt()
    const val SWISS_INK_2 = 0xFF3A3A3A.toInt()
    const val SWISS_RED = 0xFFE1251B.toInt()
    const val SWISS_TRACK_OFF = 0xFFD6D3CB.toInt()

    // 新粗獷機能風調色盤
    const val BRUTAL_BG = 0xFFFFFDF4.toInt()
    const val BRUTAL_INK = 0xFF111111.toInt()
    const val BRUTAL_INK_2 = 0xFF262626.toInt()
    const val BRUTAL_LIME = 0xFFC8FF3D.toInt()
    const val BRUTAL_BLUE = 0xFF70B8FF.toInt()
    const val BRUTAL_ORANGE = 0xFFFF9A4D.toInt()
    const val BRUTAL_LAVENDER = 0xFFDFC8FF.toInt()
    const val BRUTAL_YELLOW = 0xFFFFE866.toInt()
    const val BRUTAL_PINK = 0xFFFF94C2.toInt()
    const val BRUTAL_TRACK_OFF = 0xFFE5E2D6.toInt()

    val BRUTAL_CARD_COLORS = listOf(
        BRUTAL_BLUE,
        BRUTAL_ORANGE,
        BRUTAL_LAVENDER,
        BRUTAL_YELLOW,
        BRUTAL_PINK,
        BRUTAL_LIME,
    )

    fun brutalCardColor(index: Int): Int {
        val i = ((index % BRUTAL_CARD_COLORS.size) + BRUTAL_CARD_COLORS.size) % BRUTAL_CARD_COLORS.size
        return BRUTAL_CARD_COLORS[i]
    }

    /**
     * 狀態列是否應使用深色圖示（淺色底）。
     * 瑞士風與粗獷風本質為紙白／奶油底＋純黑字，即使系統開深色模式也維持鮮明淺底與深色狀態列圖示；
     * Apple 模式則跟隨系統淺／深色模式。
     */
    fun isLightStatusBar(theme: AppTheme, systemNight: Boolean): Boolean = when (theme) {
        AppTheme.APPLE -> !systemNight
        AppTheme.SWISS, AppTheme.BRUTAL -> true
    }

    fun next(current: AppTheme): AppTheme {
        val all = AppTheme.values()
        return all[(current.ordinal + 1) % all.size]
    }

    /** 給瑞士風與粗獷風編號用（01, 02, ...）。 */
    fun indexLabel(oneBased: Int): String = if (oneBased < 10) "0$oneBased" else "$oneBased"
}

/** 主題持久化存取（只存在這支手機）。 */
object ThemePrefs {
    private const val PREFS = "app_theme"
    private const val KEY = "style"

    fun get(ctx: Context): AppTheme =
        AppTheme.parse(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun set(ctx: Context, theme: AppTheme) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.key).apply()
    }
}
