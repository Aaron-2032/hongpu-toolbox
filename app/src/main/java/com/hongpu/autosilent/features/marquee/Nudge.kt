package com.hongpu.autosilent.features.marquee

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.hongpu.autosilent.R
import java.util.Calendar

/**
 * 夜間提醒（原 App 功能）。
 * 原本要靠常駐服務每 5 秒檢查；這裡改用系統鬧鐘排下一次，不需要常駐、不需要跑馬燈也能用。
 * 一樣只在螢幕亮著時跳出：睡著後螢幕熄了就不會吵醒你。
 */
object Nudge {
    private const val CHANNEL = "night_nudge_v1"
    private const val ACTION = "com.hongpu.autosilent.NUDGE"

    private fun pi(c: Context) = PendingIntent.getBroadcast(c, 4300,
        Intent(c, NudgeReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun nowMin(): Int = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

    /** 依設定排下一次（設定改變、開機、更新、每次提醒後呼叫）。 */
    fun schedule(c: Context, justFired: Boolean = false) {
        val am = c.getSystemService(AlarmManager::class.java)
        val cfg = MarqueeStore.nudge(c)
        am.cancel(pi(c))
        if (!cfg.enabled) return
        val delayMin = NudgeRules.nextDelayMin(cfg, nowMin(), justFired)
        val sec = Calendar.getInstance().get(Calendar.SECOND)
        val at = System.currentTimeMillis() + delayMin * 60_000L - (if (delayMin > 0) sec * 1000L else 0L) + 1000L
        // 不需要精準：螢幕亮著時手機不會休眠，鬧鐘會準時；螢幕關著本來就不跳
        am.setWindow(AlarmManager.RTC_WAKEUP, at, 60_000L, pi(c))
    }

    fun onAlarm(c: Context, done: () -> Unit) {
        val cfg = MarqueeStore.nudge(c)
        if (!cfg.enabled) { done(); return }
        val inWin = NudgeRules.inWindow(cfg.startMin, cfg.endMin, nowMin())
        val interactive = c.getSystemService(PowerManager::class.java).isInteractive
        var held = false
        if (inWin && interactive) {
            val now = System.currentTimeMillis()
            val count = NudgeRules.nextCount(MarqueeStore.nudgeCount(c), MarqueeStore.nudgeLast(c), now, cfg.intervalMin)
            MarqueeStore.setNudgeFired(c, count, now)
            held = fire(c, cfg, count, done)
        }
        schedule(c, justFired = inWin)
        if (!held) done()
    }

    /** 跳出提醒；有懸浮橫條時回傳 true，橫條收起後才呼叫 [done]。 */
    fun fire(c: Context, cfg: NudgeConfig, count: Int, done: () -> Unit = {}): Boolean {
        val detail = "現在 ${NudgeRules.hhmm(nowMin())}" + if (count <= 0) " · 測試" else " · 第 $count 次提醒"
        if (cfg.showNotification) notify(c, cfg, detail)
        return if (cfg.showOverlay && Settings.canDrawOverlays(c)) { Overlay.show(c.applicationContext, cfg, detail, done); true } else false
    }

    private fun notify(c: Context, cfg: NudgeConfig, detail: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "夜間提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null); enableVibration(false); enableLights(false); setShowBadge(false)
            })
        }
        val n = Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_moon)
            .setContentTitle(cfg.message).setContentText(detail).setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true).setTimeoutAfter(cfg.durationSec.coerceIn(1, 60) * 1000L).build()
        try { nm.notify(4301, n) } catch (_: SecurityException) {}
    }

    /** 蓋在其他 App 上方的提醒橫條（不搶焦點、點一下收起）。 */
    object Overlay {
        private val main = Handler(Looper.getMainLooper())
        private var current: View? = null
        private var onHidden: (() -> Unit)? = null
        private val autoHide = Runnable { hide() }

        fun show(c: Context, cfg: NudgeConfig, detail: String, done: () -> Unit) = main.post {
            hide()
            val d = c.resources.displayMetrics.density
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding((28 * d).toInt(), (16 * d).toInt(), (28 * d).toInt(), (16 * d).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 26 * d; setColor(0xF01C1C1E.toInt()); setStroke(d.toInt().coerceAtLeast(1), 0x33FFFFFF)
                }
                elevation = 8 * d
                addView(TextView(c).apply {
                    text = cfg.message; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                    typeface = Typeface.create("sans-serif", Typeface.BOLD); gravity = Gravity.CENTER
                })
                addView(TextView(c).apply {
                    text = detail; setTextColor(0xB3FFFFFF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); gravity = Gravity.CENTER
                    setPadding(0, (4 * d).toInt(), 0, 0)
                })
                setOnClickListener { hide() }
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT).apply {
                gravity = (if (cfg.atTop) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
                y = (72 * d).toInt()
            }
            try {
                c.getSystemService(WindowManager::class.java).addView(card, lp)
                current = card; onHidden = done
                main.postDelayed(autoHide, cfg.durationSec.coerceIn(1, 30) * 1000L)
            } catch (_: Exception) { done() }
        }

        fun hide() {
            main.removeCallbacks(autoHide)
            val v = current
            current = null
            if (v != null) try { v.context.getSystemService(WindowManager::class.java).removeView(v) } catch (_: Exception) {}
            onHidden?.let { onHidden = null; it() }
        }
    }
}

/** 夜間提醒的鬧鐘（只接受自己排的明確 Intent）。 */
class NudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.hongpu.autosilent.NUDGE") return
        val pending = goAsync() // 讓橫條顯示期間 App 不會被凍結
        try { Nudge.onAlarm(context.applicationContext) { try { pending.finish() } catch (_: Exception) {} } }
        catch (_: Exception) { pending.finish() }
    }
}
