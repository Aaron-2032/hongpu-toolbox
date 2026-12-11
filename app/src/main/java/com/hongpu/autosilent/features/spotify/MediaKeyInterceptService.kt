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
    fun ensureRunning(c: Context) {
        if (!enabled(c)) { stop(c); return }
        if (!hasPermission(c)) { setStatus(c, "error:尚未授權媒體鍵監聽（請用 ADB 執行一次授權指令）"); return }
        try {
            c.startForegroundService(Intent(c, MediaKeyInterceptService::class.java))
        } catch (e: Exception) {
            // Android 12+ 背景啟動限制（ForegroundServiceStartNotAllowedException）等：下次開 App 會再啟動
            setStatus(c, "error:系統暫時不允許在背景啟動（打開小工具箱即可恢復）")
        }
    }

    fun stop(c: Context) {
        c.stopService(Intent(c, MediaKeyInterceptService::class.java))
        setStatus(c, "stopped")
    }
}

/**
 * 前景服務：用系統的媒體鍵監聽（MediaSessionManager.setOnMediaKeyListener，隱藏 API，以反射呼叫），
 * 在 Spotify 之前先收到耳機的「上一首」→ 吃掉這個按鍵 → 開啟語音點歌。
 * 需要一次性 ADB 授權 SET_MEDIA_KEY_LISTENER（此權限含 development 等級，pm grant 可授權）。
 */
class MediaKeyInterceptService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val filter = MediaKeyFilter()
    private var listener: Any? = null
    private var failed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        register()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!MediaKey.enabled(this) || !MediaKey.hasPermission(this)) { stopSelf(); return START_NOT_STICKY }
        if (listener == null && !failed) register()
        return START_STICKY
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_IDLE, "耳機三連點待命", NotificationManager.IMPORTANCE_MIN).apply {
            setShowBadge(false); description = "點左耳三下語音切歌的待命通知"
        })
        val open = PendingIntent.getActivity(this, 5100, Intent(this, SpotifyActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, CH_IDLE)
            .setSmallIcon(R.drawable.ic_notif).setContentTitle("耳機三連點語音切歌待命中")
            .setContentText("點左耳三下即可說歌名").setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID_IDLE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID_IDLE, n)
    }

    private fun register() {
        try {
            val msm = getSystemService(MediaSessionManager::class.java)
            val iface = Class.forName("android.media.session.MediaSessionManager\$OnMediaKeyListener")
            var self: Any? = null
            val proxy = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, m, args ->
                when (m.name) {
                    "onMediaKey" -> onMediaKey(args!![0] as KeyEvent)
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
            MediaKey.setStatus(this, "running")
        } catch (e: ClassNotFoundException) {
            fail("這版 Android 沒有媒體鍵監聽介面")
        } catch (e: NoSuchMethodException) {
            fail("系統封鎖了隱藏 API（setOnMediaKeyListener）")
        } catch (e: InvocationTargetException) {
            val cause = e.targetException
            fail(if (cause is SecurityException) "沒有媒體鍵監聽權限（請重新執行 ADB 授權指令）" else "註冊失敗：${cause?.javaClass?.simpleName} ${cause?.message ?: ""}")
        } catch (e: Exception) {
            fail("註冊失敗：${e.javaClass.simpleName} ${e.message ?: ""}")
        }
    }

    private fun fail(reason: String) {
        failed = true
        MediaKey.setStatus(this, "error:$reason")
        listener = null
        stopSelf()
    }

    /** 系統要求 1 秒內回覆；這裡只做很快的判斷。 */
    private fun onMediaKey(e: KeyEvent): Boolean {
        val bt = if (e.keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0)
            BtAudio.connected(this) else true
        val r = filter.onKey(e.keyCode, e.action, e.repeatCount, bt, MediaKey.enabled(this), System.currentTimeMillis())
        if (r.trigger) {
            MediaKey.recordIntercept(this)
            launchVoice()
        }
        return r.consume
    }

    private fun launchVoice() {
        val i = Intent(this, SpotifyVoiceActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(SpotifyVoiceActivity.EXTRA_FROM_ASSIST, true)
        // 有「顯示在其他應用程式上層」權限時，系統允許從背景直接開畫面
        try { startActivity(i) } catch (_: Exception) {}
        if (!MediaKey.canOverlay(this)) notifyFallback(i)
    }

    /** 沒有上層權限時的備案：高優先通知（可全螢幕跳出），點一下開始點歌。 */
    private fun notifyFallback(i: Intent) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_LAUNCH, "語音點歌（備用）", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(this, 5101, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, CH_LAUNCH)
            .setSmallIcon(R.drawable.ic_notif).setContentTitle("點一下開始語音點歌")
            .setContentText("允許「顯示在其他應用程式上層」後會直接開啟")
            .setCategory(Notification.CATEGORY_CALL).setContentIntent(pi).setFullScreenIntent(pi, true)
            .setAutoCancel(true).setTimeoutAfter(15_000).build()
        try { nm.notify(ID_LAUNCH, n) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        try {
            if (listener != null) {
                val iface = Class.forName("android.media.session.MediaSessionManager\$OnMediaKeyListener")
                MediaSessionManager::class.java.getMethod("setOnMediaKeyListener", iface, Handler::class.java)
                    .invoke(getSystemService(MediaSessionManager::class.java), null, null)
            }
        } catch (_: Exception) {}
        listener = null
        if (MediaKey.status(this) == "running") MediaKey.setStatus(this, "stopped")
        super.onDestroy()
    }

    companion object {
        private const val CH_IDLE = "mediakey_idle"
        private const val CH_LAUNCH = "mediakey_launch"
        private const val ID_IDLE = 51
        private const val ID_LAUNCH = 52
    }
}
