package com.hongpu.autosilent.features.library

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings

/** 亮度還原的純邏輯（可單元測試）。 */
object LibraryBrightnessLogic {
    const val MODE_MANUAL = 0
    const val MODE_AUTOMATIC = 1

    /** 刷完／到期／關螢幕後要切回的模式：提升前是自動就回自動；提升前是手動也回到自動（使用者指定「回到 auto」）。 */
    @Suppress("UNUSED_PARAMETER")
    fun restoreMode(prevMode: Int): Int = MODE_AUTOMATIC

    /** 已經有提升中的狀態時，不要覆蓋「提升前的模式」。 */
    fun prevModeToRecord(boostAlreadyActive: Boolean, currentMode: Int, recordedPrev: Int): Int =
        if (boostAlreadyActive) recordedPrev else currentMode
}

/**
 * 「閘門前點一下的同時提高亮度，刷進之後回到 auto」。
 * 需要「修改系統設定」（WRITE_SETTINGS）權限；沒有權限時不做任何系統亮度變更（全螢幕頁改用視窗亮度）。
 */
object LibraryBrightnessController {
    private var screenOffReceiver: BroadcastReceiver? = null
    private var appCtx: Context? = null

    fun canWrite(c: Context): Boolean = try { Settings.System.canWrite(c) } catch (_: Exception) { false }

    fun isBoosted(c: Context): Boolean = LibraryQrPrefs.boostActive(c)

    /** 調到最亮並記住提升狀態；成功回 true。 */
    fun boost(c: Context): Boolean {
        if (!canWrite(c)) return false
        return try {
            val cr = c.contentResolver
            val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, LibraryBrightnessLogic.MODE_AUTOMATIC)
            val prev = LibraryBrightnessLogic.prevModeToRecord(LibraryQrPrefs.boostActive(c), cur, LibraryQrPrefs.boostPrevMode(c))
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, LibraryBrightnessLogic.MODE_MANUAL)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 255)
            LibraryQrPrefs.setBoost(c, prev)
            watchScreenOff(c.applicationContext)
            true
        } catch (_: Exception) { false }
    }

    /** 若目前是我們提升的亮度，切回自動亮度。 */
    fun restore(c: Context) {
        if (!LibraryQrPrefs.boostActive(c)) { unwatch(); return }
        try {
            if (canWrite(c)) {
                Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    LibraryBrightnessLogic.restoreMode(LibraryQrPrefs.boostPrevMode(c)))
            }
        } catch (_: Exception) {}
        LibraryQrPrefs.clearBoost(c)
        cancelExpiry(c)
        unwatch()
    }

    private fun watchScreenOff(app: Context) {
        if (screenOffReceiver != null) return
        appCtx = app
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) {
                    restore(context)
                    LibraryQrWidgetProvider.expireNow(context)
                }
            }
        }
        try {
            app.registerReceiver(r, IntentFilter(Intent.ACTION_SCREEN_OFF))
            screenOffReceiver = r
        } catch (_: Exception) {}
    }

    private fun unwatch() {
        val r = screenOffReceiver ?: return
        screenOffReceiver = null
        try { appCtx?.unregisterReceiver(r) } catch (_: Exception) {}
    }

    private fun expiryIntent(c: Context) = PendingIntent.getBroadcast(
        c, 7231, Intent(c, LibraryQrExpiryReceiver::class.java).setAction(LibraryQrExpiryReceiver.ACTION_EXPIRE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** 到期時自動切回自動亮度並把小工具改成已過期。 */
    fun scheduleExpiry(c: Context, at: Long) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = expiryIntent(c)
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
        catch (_: Exception) { try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } catch (_: Exception) {} }
    }

    fun cancelExpiry(c: Context) {
        try { c.getSystemService(AlarmManager::class.java)?.cancel(expiryIntent(c)) } catch (_: Exception) {}
    }
}

/** 到期鬧鐘：切回自動亮度＋小工具顯示已過期。 */
class LibraryQrExpiryReceiver : BroadcastReceiver() {
    companion object { const val ACTION_EXPIRE = "com.hongpu.autosilent.LIBRARY_QR_EXPIRE" }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_EXPIRE) return
        LibraryBrightnessController.restore(context)
        LibraryQrWidgetProvider.expireNow(context)
        LibraryQrActivity.notifyExpired()
    }
}
