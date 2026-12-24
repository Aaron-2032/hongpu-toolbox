package com.hongpu.autosilent.features.library

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.hongpu.autosilent.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 桌面「台大圖書館入館 QR」小工具（App 外部畫面，以清晰、高對比、好掃描為主，QR 區塊固定純白底）。
 * 點主按鈕：同時調最亮＋背景抓最新 60 秒 QR；到期／關螢幕後自動切回自動亮度並顯示已過期。
 */
class LibraryQrWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, build(context)) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_GENERATE -> {
                // 閘門前點一下：同時提高亮度
                LibraryBrightnessController.boost(context)
                if (!LibraryQrPrefs.isConfigured(context)) {
                    context.startActivity(Intent(context, LibraryQrActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    updateAll(context); return
                }
                if (LibraryQrPrefs.widget(context).loading) return
                LibraryQrPrefs.setWidgetLoading(context)
                updateAll(context)
                val pending = goAsync()
                val app = context.applicationContext
                Thread {
                    try {
                        when (val r = LibraryQrClient.fetch(LibraryQrPrefs.lineId(app))) {
                            is LibraryQrResult.Ok -> {
                                LibraryQrPrefs.setWidgetQr(app, r.qr.code, r.qr.validUntil)
                                LibraryBrightnessController.scheduleExpiry(app, r.qr.validUntil)
                            }
                            is LibraryQrResult.Fail -> {
                                LibraryQrPrefs.setWidgetError(app, r.message)
                                LibraryBrightnessController.restore(app)
                            }
                        }
                    } finally {
                        updateAll(app)
                        pending.finish()
                    }
                }.start()
            }
            ACTION_RESTORE -> {
                LibraryBrightnessController.restore(context)
                updateAll(context)
            }
            ACTION_EXPIRE -> expireNow(context)
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        const val ACTION_GENERATE = "com.hongpu.autosilent.LIBRARY_QR_GENERATE"
        const val ACTION_RESTORE = "com.hongpu.autosilent.LIBRARY_QR_RESTORE"
        const val ACTION_EXPIRE = "com.hongpu.autosilent.LIBRARY_QR_WIDGET_EXPIRE"

        fun ids(c: Context): IntArray = try {
            AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, LibraryQrWidgetProvider::class.java))
        } catch (_: Exception) { IntArray(0) }

        fun updateAll(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            val rv = build(c)
            ids(c).forEach { m.updateAppWidget(it, rv) }
        }

        /** QR 到期：清掉舊 QR，避免誤掃。 */
        fun expireNow(c: Context) {
            val w = LibraryQrPrefs.widget(c)
            if (w.code.isNotEmpty() && !LibraryQrResponse.isExpired(w.validUntil, System.currentTimeMillis())) {
                // 還沒到期（例如提早觸發）：照常重畫
                updateAll(c); return
            }
            LibraryQrPrefs.clearWidgetQr(c)
            updateAll(c)
        }

        private fun pi(c: Context, action: String, req: Int) = PendingIntent.getBroadcast(
            c, req, Intent(c, LibraryQrWidgetProvider::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        private fun openApp(c: Context, auto: Boolean) = PendingIntent.getActivity(
            c, if (auto) 7242 else 7241,
            Intent(c, LibraryQrActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(LibraryQrActivity.EXTRA_AUTO, auto),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        fun build(c: Context): RemoteViews {
            val rv = RemoteViews(c.packageName, R.layout.widget_library_qr)
            val now = System.currentTimeMillis()
            val configured = LibraryQrPrefs.isConfigured(c)
            val w = LibraryQrPrefs.widget(c)
            val valid = w.code.isNotEmpty() && !LibraryQrResponse.isExpired(w.validUntil, now)

            fun showIdle(message: String, button: String) {
                rv.setViewVisibility(R.id.lq_qr, View.GONE)
                rv.setViewVisibility(R.id.lq_valid, View.GONE)
                rv.setViewVisibility(R.id.lq_btn_row, View.GONE)
                rv.setViewVisibility(R.id.lq_message, View.VISIBLE)
                rv.setViewVisibility(R.id.lq_main_btn, View.VISIBLE)
                rv.setTextViewText(R.id.lq_message, message)
                rv.setTextViewText(R.id.lq_main_btn, button)
            }

            when {
                !configured -> {
                    showIdle("尚未設定台大圖書館連結", "點此設定台大圖書館連結")
                    rv.setOnClickPendingIntent(R.id.lq_main_btn, openApp(c, false))
                    rv.setOnClickPendingIntent(R.id.lq_root, openApp(c, false))
                }
                w.loading -> {
                    showIdle("正在取得 QR…", "請稍候")
                }
                valid -> {
                    rv.setViewVisibility(R.id.lq_message, View.GONE)
                    rv.setViewVisibility(R.id.lq_main_btn, View.GONE)
                    rv.setViewVisibility(R.id.lq_qr, View.VISIBLE)
                    rv.setViewVisibility(R.id.lq_valid, View.VISIBLE)
                    rv.setViewVisibility(R.id.lq_btn_row, View.VISIBLE)
                    try { rv.setImageViewBitmap(R.id.lq_qr, LibraryQrBitmap.make(w.code, 600)) } catch (_: Exception) {}
                    val until = SimpleDateFormat("HH:mm:ss", Locale.TAIWAN).format(Date(w.validUntil))
                    rv.setTextViewText(R.id.lq_valid, "有效至 $until（剩 ${LibraryQrResponse.remainingSeconds(w.validUntil, now)} 秒）")
                    rv.setOnClickPendingIntent(R.id.lq_qr, openApp(c, false))
                    rv.setOnClickPendingIntent(R.id.lq_refresh, pi(c, ACTION_GENERATE, 7243))
                    if (LibraryBrightnessController.isBoosted(c)) {
                        rv.setViewVisibility(R.id.lq_restore, View.VISIBLE)
                        rv.setTextViewText(R.id.lq_restore, "刷完切回自動亮度")
                        rv.setOnClickPendingIntent(R.id.lq_restore, pi(c, ACTION_RESTORE, 7244))
                    } else {
                        rv.setViewVisibility(R.id.lq_restore, View.GONE)
                    }
                }
                w.error.isNotEmpty() -> {
                    showIdle(w.error, "再試一次＋調最亮")
                    rv.setOnClickPendingIntent(R.id.lq_main_btn, pi(c, ACTION_GENERATE, 7245))
                    rv.setOnClickPendingIntent(R.id.lq_root, openApp(c, false))
                }
                else -> {
                    showIdle("點下方按鈕產生入館 QR\n（同時調到最亮）", "點一下生 QR＋調最亮")
                    rv.setOnClickPendingIntent(R.id.lq_main_btn, pi(c, ACTION_GENERATE, 7245))
                    rv.setOnClickPendingIntent(R.id.lq_root, openApp(c, false))
                }
            }
            return rv
        }
    }
}
