package com.hongpu.autosilent.features.spotify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.session.MediaSessionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import com.hongpu.autosilent.R
import com.hongpu.autosilent.features.autosilent.BtAudio
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 「點左耳三下」設定與狀態（存在手機上）。 */
object MediaKey {
    const val ADB_GRANT = "adb shell pm grant com.hongpu.autosilent android.permission.SET_MEDIA_KEY_LISTENER"
    private fun sp(c: Context) = c.getSharedPreferences("mediakey", Context.MODE_PRIVATE)
    fun prefs(c: Context) = sp(c)

    fun enabled(c: Context) = sp(c).getBoolean("enabled", false)
    fun hasPermission(c: Context) = c.checkSelfPermission("android.permission.SET_MEDIA_KEY_LISTENER") == PackageManager.PERMISSION_GRANTED
    fun canOverlay(c: Context) = Settings.canDrawOverlays(c)

    /** running / stopped / error:原因 */
    fun status(c: Context) = sp(c).getString("status", "stopped") ?: "stopped"
    fun setStatus(c: Context, s: String) = sp(c).edit().putString("status", s).apply()
    fun lastIntercept(c: Context) = sp(c).getLong("last", 0L)
    fun count(c: Context) = sp(c).getInt("count", 0)
    fun recordIntercept(c: Context) = sp(c).edit().putLong("last", System.currentTimeMillis()).putInt("count", count(c) + 1).apply()
    fun lastText(c: Context): String {
        val t = lastIntercept(c)
        return if (t == 0L) "無" else SimpleDateFormat("M/d HH:mm:ss", Locale.TAIWAN).format(Date(t)) + "（共 ${count(c)} 次）"
    }

    fun setEnabled(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("enabled", on).apply()
        if (on) ensureRunning(c) else stop(c)
    }

    /** 開關開著且已授權就啟動服務（開 App、開機、更新後都會呼叫）。失敗會把原因寫進狀態，不會靜默。 */
    const val NEED_NOTIF_ACCESS = "error:請開啟「通知讀取權限」，點三下才能待命（小工具總開關頁或本頁可開啟）"

    /**
     * v2.21 起不再用前景服務（也就沒有「待命中」通知）：改由系統常駐綁定的通知讀取服務
     * （LineNotificationService，不需要通知就能常駐）掛上媒體鍵監聽。
     * 開關開著且已授權時：通知讀取服務已連上就直接註冊；還沒連上就請系統重新綁定，連上時會自動註冊。
     */
    fun ensureRunning(c: Context) {
        removeOldIdleNotification(c)
        // 舊版升級後，若舊的前景服務還在跑，先停掉
        try { c.stopService(Intent(c, MediaKeyInterceptService::class.java)) } catch (_: Exception) {}
        if (!enabled(c)) { MediaKeyHost.unregister(c); setStatus(c, "stopped"); return }
        if (!hasPermission(c)) { MediaKeyHost.unregister(c); setStatus(c, "error:尚未授權媒體鍵監聽（請用 ADB 執行一次授權指令）"); return }
        if (MediaKeyHost.registered) { setStatus(c, "running"); return }
        val host = MediaKeyHost.bound
        if (host != null) { MediaKeyHost.register(host); return }
        if (!com.hongpu.autosilent.features.voicemsg.RecentNotifications.accessOn(c)) { setStatus(c, NEED_NOTIF_ACCESS); return }
        try {
            android.service.notification.NotificationListenerService.requestRebind(
                android.content.ComponentName(c, com.hongpu.autosilent.features.linerpa.LineNotificationService::class.java))
        } catch (_: Exception) {}
        if (status(c) != "running") setStatus(c, "waiting")
    }

    fun stop(c: Context) {
        MediaKeyHost.unregister(c)
        try { c.stopService(Intent(c, MediaKeyInterceptService::class.java)) } catch (_: Exception) {}
        setStatus(c, "stopped")
    }

    /** 清掉舊版「耳機三連點待命」前景通知與頻道。 */
    fun removeOldIdleNotification(c: Context) {
        try {
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            nm.cancel(51)
            if (nm.getNotificationChannel("mediakey_idle") != null) nm.deleteNotificationChannel("mediakey_idle")
        } catch (_: Exception) {}
    }
}

/**
 * 媒體鍵監聽本體：用系統的媒體鍵監聽（MediaSessionManager.setOnMediaKeyListener，隱藏 API，以反射呼叫），
 * 在 Spotify 之前先收到耳機的「上一首」→ 吃掉這個按鍵 → 開啟語音點歌。
 * 掛在系統綁定的通知讀取服務上（[onListenerConnected] 時註冊），不需要前景服務與通知。
 */
object MediaKeyHost {
    private val handler = Handler(Looper.getMainLooper())
    private val filter = MediaKeyFilter()
    private var listener: Any? = null
    /** 目前系統綁定中的通知讀取服務。 */
    @Volatile var listenerService: android.service.notification.NotificationListenerService? = null
    val bound get() = listenerService
    val registered get() = listener != null

    fun onListenerConnected(s: android.service.notification.NotificationListenerService) {
        listenerService = s
        if (MediaKey.enabled(s) && MediaKey.hasPermission(s)) register(s)
    }

    fun onListenerDisconnected(s: android.service.notification.NotificationListenerService) {
        if (listenerService === s) { listenerService = null; listener = null; if (MediaKey.status(s) == "running") MediaKey.setStatus(s, "waiting") }
    }

    @Synchronized fun register(c: Context) {
        if (listener != null) { MediaKey.setStatus(c, "running"); return }
        val app = c.applicationContext
        try {
            val msm = app.getSystemService(MediaSessionManager::class.java)
            val iface = Class.forName("android.media.session.MediaSessionManager\$OnMediaKeyListener")
            var self: Any? = null
            val proxy = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, m, args ->
                when (m.name) {
                    "onMediaKey" -> onMediaKey(app, args!![0] as KeyEvent)
                    "hashCode" -> System.identityHashCode(self)
                    "equals" -> args?.get(0) === self
                    "toString" -> "HongpuMediaKeyListener"
                    else -> null
                }
            }
            self = proxy
            val set = MediaSessionManager::class.java.getMethod("setOnMediaKeyListener", iface, Handler::class.java)
            set.invoke(msm, proxy, handler)
            listener = proxy
            MediaKey.setStatus(app, "running")
        } catch (e: ClassNotFoundException) {
            fail(app, "這版 Android 沒有媒體鍵監聽介面")
        } catch (e: NoSuchMethodException) {
            fail(app, "系統封鎖了隱藏 API（setOnMediaKeyListener）")
        } catch (e: InvocationTargetException) {
            val cause = e.targetException
            fail(app, if (cause is SecurityException) "沒有媒體鍵監聽權限（請重新執行 ADB 授權指令）" else "註冊失敗：${cause?.javaClass?.simpleName} ${cause?.message ?: ""}")
        } catch (e: Exception) {
            fail(app, "註冊失敗：${e.javaClass.simpleName} ${e.message ?: ""}")
        }
    }

    @Synchronized fun unregister(c: Context) {
        if (listener == null) return
        try {
            val iface = Class.forName("android.media.session.MediaSessionManager\$OnMediaKeyListener")
            MediaSessionManager::class.java.getMethod("setOnMediaKeyListener", iface, Handler::class.java)
                .invoke(c.applicationContext.getSystemService(MediaSessionManager::class.java), null, null)
        } catch (_: Exception) {}
        listener = null
    }

    private fun fail(c: Context, reason: String) {
        MediaKey.setStatus(c, "error:$reason")
        listener = null
    }

    /** 系統要求 1 秒內回覆；這裡只做很快的判斷。 */
    private fun onMediaKey(c: Context, e: KeyEvent): Boolean {
        val bt = if (e.keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0)
            BtAudio.connected(c) else true
        val r = filter.onKey(e.keyCode, e.action, e.repeatCount, bt, MediaKey.enabled(c), System.currentTimeMillis())
        if (r.trigger) {
            MediaKey.recordIntercept(c)
            launchVoice(c)
        }
        return r.consume
    }

    private fun launchVoice(c: Context) {
        val i = Intent(c, SpotifyVoiceActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(SpotifyVoiceActivity.EXTRA_FROM_ASSIST, true)
        // 有「顯示在其他應用程式上層」權限時，系統允許從背景直接開畫面
        try { c.startActivity(i) } catch (_: Exception) {}
        if (!MediaKey.canOverlay(c)) notifyFallback(c, i)
    }

    /** 沒有上層權限時的備案：高優先通知（可全螢幕跳出），點一下開始點歌。 */
    private fun notifyFallback(c: Context, i: Intent) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_LAUNCH, "語音點歌（備用）", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(c, 5101, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(c, CH_LAUNCH)
            .setSmallIcon(R.drawable.ic_notif).setContentTitle("點一下開始語音點歌")
            .setContentText("允許「顯示在其他應用程式上層」後會直接開啟")
            .setCategory(Notification.CATEGORY_CALL).setContentIntent(pi).setFullScreenIntent(pi, true)
            .setAutoCancel(true).setTimeoutAfter(15_000).build()
        try { nm.notify(ID_LAUNCH, n) } catch (_: Exception) {}
    }

    private const val CH_LAUNCH = "mediakey_launch"
    private const val ID_LAUNCH = 52
}

/** 舊版的前景服務：v2.21 起不再使用（保留類別只為了停掉升級前還在跑的舊服務）。 */
class MediaKeyInterceptService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int { stopSelf(); return START_NOT_STICKY }
}
