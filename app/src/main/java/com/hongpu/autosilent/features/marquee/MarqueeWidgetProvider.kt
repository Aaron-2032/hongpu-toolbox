package com.hongpu.autosilent.features.marquee

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.RemoteViews
import com.hongpu.autosilent.R

/**
 * 桌面跑馬燈小工具。
 * 小工具不能直接用 TextView 跑馬燈，所以把文字畫成一段段圖片放進 ViewFlipper，
 * 由桌面程式用滑動動畫接續播放；螢幕關閉時 ViewFlipper 會自動暫停，省電。
 */
class MarqueeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { update(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        update(context, manager, id) // 使用者調整小工具大小 → 重畫
    }

    companion object {
        fun updateAll(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            Marquee.widgetIds(c).forEach { update(c, m, it) }
        }

        fun update(c: Context, m: AppWidgetManager, id: Int) {
            val s = Marquee.load(c)
            val o = m.getAppWidgetOptions(id)
            val d = c.resources.displayMetrics.density
            val portrait = c.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
            var wDp = if (portrait) o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
            var hDp = if (portrait) o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            if (wDp <= 0) wDp = 300
            if (hDp <= 0) hDp = 56
            val wPx = (wDp * d).toInt(); val hPx = (hDp * d).toInt()

            val rv = RemoteViews(c.packageName, Marquee.layoutFor(s.speed))
            rv.setImageViewResource(R.id.mq_bg, Marquee.bgDrawable(s.radius))
            rv.setInt(R.id.mq_bg, "setColorFilter", s.bgColor or (0xFF shl 24))
            rv.setInt(R.id.mq_bg, "setImageAlpha", (s.bgAlpha.coerceIn(0, 100) * 255 / 100))
            rv.removeAllViews(R.id.mq_flipper)
            for (bmp in Marquee.renderSlices(c, s, wPx, hPx)) {
                val slice = RemoteViews(c.packageName, R.layout.widget_marquee_slice)
                slice.setImageViewBitmap(R.id.mq_slice, bmp)
                slice.setInt(R.id.mq_slice, "setColorFilter", s.textColor or (0xFF shl 24))
                rv.addView(R.id.mq_flipper, slice)
            }
            val open = PendingIntent.getActivity(
                c, 4100, Intent(c, MarqueeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            rv.setOnClickPendingIntent(R.id.mq_root, open)
            try { m.updateAppWidget(id, rv) } catch (e: Exception) {
                // 萬一資料太大：退回不捲動的簡單版本
                val fb = RemoteViews(c.packageName, Marquee.layoutFor(s.speed))
                fb.setImageViewResource(R.id.mq_bg, Marquee.bgDrawable(s.radius))
                fb.setOnClickPendingIntent(R.id.mq_root, open)
                m.updateAppWidget(id, fb)
            }
        }
    }
}
