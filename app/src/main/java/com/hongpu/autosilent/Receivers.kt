package com.hongpu.autosilent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hongpu.autosilent.features.autosilent.AutoSilent

// 類別名稱與 v1 相同（v1 的排程才能被正確取消/取代）
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AutoSilent.onAlarm(context, intent.action)
    }
}

/** 開機、App 更新、改時間/時區、精準鬧鐘權限變更時：重新排好所有功能的排程。 */
class BootReceiver : BroadcastReceiver() {
    private val allowed = setOf(
        Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
        Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
        "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
    )

    override fun onReceive(context: Context, intent: Intent) {
        // 只處理系統事件；即使其他 App 送來，也只會「依現有設定重新排程」，不會改鈴聲
        if (intent.action !in allowed) return
        try { AutoSilent.scheduleAll(context) } catch (_: Exception) {}
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            try { AutoSilent.removeOldNotifications(context) } catch (_: Exception) {}
        }
        // 夜間提醒（桌面跑馬燈）：重新排下一次
        try { com.hongpu.autosilent.features.marquee.Nudge.schedule(context) } catch (_: Exception) {}
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            try { AutoSilent.syncBt(context) } catch (_: Exception) {}
            // 點左耳三下：開機／更新後恢復監聽（失敗會記錄原因，下次開 App 再啟動）
            try { com.hongpu.autosilent.features.spotify.MediaKey.ensureRunning(context) } catch (_: Exception) {}
            // 小工具總開關：若處於自動暫停狀態，補掛離開偵測監看器
            try { com.hongpu.autosilent.features.bankmode.BankModeAutoWatcher.ensureWatching(context) } catch (_: Exception) {}
        }
        // 開機或更新後重畫桌面跑馬燈（只讀本機設定）
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            try { com.hongpu.autosilent.features.marquee.MarqueeWidgetProvider.updateAll(context) } catch (_: Exception) {}
        }
    }
}
