package com.hongpu.autosilent.features.marquee

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.widget.RemoteViews
import com.hongpu.autosilent.R

/** 推送小工具畫面（服務與設定頁共用）。 */
object MarqueeWidgets {
    fun views(c: Context, id: Int, cfg: MqConfig, bmp: android.graphics.Bitmap): RemoteViews {
        val rv = RemoteViews(c.packageName, R.layout.widget_marquee)
        rv.setImageViewBitmap(R.id.mq_image, bmp)
        rv.setContentDescription(R.id.mq_image, MqText.preview(cfg.text, 60))
        rv.setOnClickPendingIntent(R.id.mq_image, if (cfg.tapToConfig) tapIntent(c, id) else null)
        return rv
    }

    fun tapIntent(c: Context, id: Int): PendingIntent = PendingIntent.getActivity(
        c, 4200 + id,
        Intent(c, MarqueeConfigActivity::class.java).setAction("com.hongpu.autosilent.MARQUEE_EDIT_$id")
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** 畫一張靜止畫面推上去（位移 0）。 */
    fun pushStill(c: Context, id: Int) {
        try {
            val cfg = MarqueeStore.load(c, id)
            val (w, h) = MarqueeStore.sizePx(c, id)
            val r = MarqueeRenderer(c, cfg, w, h)
            AppWidgetManager.getInstance(c).updateAppWidget(id, views(c, id, cfg, r.frame(0f)))
        } catch (_: Exception) {}
    }

    fun refreshAll(c: Context) {
        MarqueeStore.ids(c).forEach { pushStill(c, it) }
        MarqueeService.ensure(c)
    }
}

/**
 * 跑馬燈捲動服務（前景服務，原 App 的 ScrollService 重寫）。
 * 省電：螢幕關閉 → 完全停止；亮螢幕但還在鎖定畫面 → 等解鎖才開始（桌面看不到就不畫）；
 * 沒有任何需要捲動的小工具 → 自己結束。設定只在改變時重讀；每格只推圖片（partiallyUpdate），不重建點擊動作。
 */
class MarqueeService : Service() {
    private class St(val r: MarqueeRenderer, var offset: Float)

    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private val states = HashMap<Int, St>()
    private var seenVersion = -1
    private var looping = false
    private var lastFrame = 0L
    private var fps = 16

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_USER_PRESENT -> handler.post { startLoop() }
                Intent.ACTION_SCREEN_ON -> handler.post { if (!locked()) startLoop() }
                Intent.ACTION_SCREEN_OFF -> handler.post { stopLoop() }
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!looping) return
            val t0 = SystemClock.uptimeMillis()
            if (MarqueeStore.version() != seenVersion) rebuild()
            val dt = if (lastFrame == 0L) 0f else (t0 - lastFrame) / 1000f
            lastFrame = t0
            val awm = AppWidgetManager.getInstance(this@MarqueeService)
            var animated = false
            for ((id, st) in states) {
                if (!st.r.scrolls) continue
                animated = true
                st.offset = MqMath.advance(st.offset, st.r.speedPx, dt, st.r.cycle)
                try {
                    val rv = RemoteViews(packageName, R.layout.widget_marquee)
                    rv.setImageViewBitmap(R.id.mq_image, st.r.frame(st.offset))
                    awm.partiallyUpdateAppWidget(id, rv)
                } catch (_: Exception) {}
            }
            if (!animated) { stopSelf(); return }
            handler.postDelayed(this, MqMath.frameDelayMs(fps, SystemClock.uptimeMillis() - t0))
        }
    }

    /** 重新讀設定、量尺寸，推一次完整畫面（含點擊動作）。 */
    private fun rebuild() {
        seenVersion = MarqueeStore.version()
        fps = MarqueeStore.fps(this)
        val ids = MarqueeStore.ids(this).toSet()
        val awm = AppWidgetManager.getInstance(this)
        val old = HashMap(states)
        states.clear()
        for (id in ids) {
            try {
                val cfg = MarqueeStore.load(this, id)
                val (w, h) = MarqueeStore.sizePx(this, id)
                val r = MarqueeRenderer(this, cfg, w, h)
                val prev = old[id]
                val off = if (prev != null && prev.r.cycle > 0f && r.cycle > 0f) prev.offset % r.cycle else 0f
                states[id] = St(r, off)
                awm.updateAppWidget(id, MarqueeWidgets.views(this, id, cfg, r.frame(off)))
            } catch (_: Exception) {}
        }
        old.values.forEach { it.r.recycle() }
    }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("marquee-render").apply { start() }
        handler = Handler(thread.looper)
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(screen, f)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!goForeground()) { stopSelf(); return START_NOT_STICKY }
        handler.post {
            val pm = getSystemService(PowerManager::class.java)
            if (pm.isInteractive && !locked()) startLoop() else stopLoop()
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        MarqueeStore.bump() // 轉向、字級、深色模式 → 重新量尺寸
    }

    private fun locked() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun startLoop() {
        if (looping) return
        looping = true; lastFrame = 0L
        handler.removeCallbacks(tick); handler.post(tick)
    }

    private fun stopLoop() { looping = false; handler.removeCallbacks(tick) }

    private fun goForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "跑馬燈捲動", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_SECRET
                description = "桌面跑馬燈需要一個常駐服務才能持續捲動。可以關掉這個類別，服務照常運作。"
            })
        }
        val open = PendingIntent.getActivity(this, 4199, Intent(this, MarqueeActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("桌面跑馬燈執行中").setContentText("螢幕關閉或鎖定時自動暫停，不耗電")
            .setContentIntent(open).setOngoing(true).setShowWhen(false).build()
        return try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTIF_ID, n)
            true
        } catch (_: Exception) { false }
    }

    override fun onDestroy() {
        stopLoop()
        try { unregisterReceiver(screen) } catch (_: Exception) {}
        handler.post { states.values.forEach { it.r.recycle() }; states.clear() }
        thread.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "marquee_scroll"
        private const val NOTIF_ID = 41

        /** 有小工具是捲動模式才啟動；都不需要就停掉。背景不允許啟動時略過（開 App 或點小工具會恢復）。 */
        fun ensure(c: Context) {
            val ids = MarqueeStore.ids(c)
            val needed = ids.any { MarqueeStore.load(c, it).scroll }
            val i = Intent(c, MarqueeService::class.java)
            try { if (needed) c.startForegroundService(i) else c.stopService(i) } catch (_: Exception) {}
        }
    }
}
