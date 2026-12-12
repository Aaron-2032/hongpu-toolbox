package com.hongpu.autosilent.features.marquee

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/**
 * 桌面跑馬燈小工具（類別名稱沿用 v2.3 起的版本，升級後桌面上的小工具不會消失）。
 * 每個小工具各自一份設定；畫面由 MarqueeRenderer 畫成圖片，捲動由 MarqueeService 推送。
 */
class MarqueeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { MarqueeWidgets.pushStill(context, it) }
        MarqueeStore.bump()
        MarqueeService.ensure(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        MarqueeWidgets.pushStill(context, id) // 使用者調整了大小 → 依新尺寸重畫
        MarqueeStore.bump()
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { MarqueeStore.delete(context, it) }
        MarqueeService.ensure(context)
    }

    override fun onDisabled(context: Context) {
        try { context.stopService(android.content.Intent(context, MarqueeService::class.java)) } catch (_: Exception) {}
    }

    companion object {
        /** 開機、App 更新後：重畫所有小工具並接回捲動服務。 */
        fun updateAll(c: Context) = MarqueeWidgets.refreshAll(c)
    }
}
