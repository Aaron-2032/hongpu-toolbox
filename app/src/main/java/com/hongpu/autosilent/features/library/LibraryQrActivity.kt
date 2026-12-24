package com.hongpu.autosilent.features.library

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.AppTheme
import com.hongpu.autosilent.core.AppThemeLogic
import com.hongpu.autosilent.core.ThemePrefs
import com.hongpu.autosilent.core.Ui
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** 台大圖書館入館 QR：全螢幕 QR＋設定（連結、桌面小工具、自動調亮權限），支援三種前端風格。 */
class LibraryQrActivity : Activity() {
    companion object {
        const val EXTRA_AUTO = "auto_generate"
        private var visible: java.lang.ref.WeakReference<LibraryQrActivity>? = null
        /** 到期鬧鐘觸發時，若頁面正在前景就立即刷新。 */
        fun notifyExpired() { visible?.get()?.let { a -> a.runOnUiThread { if (visible?.get() === a) a.onExpired() } } }
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var qrBox: FrameLayout
    private lateinit var qrImage: ImageView
    private lateinit var qrMessage: TextView
    private lateinit var countdown: TextView
    private lateinit var validText: TextView
    private lateinit var refreshBtn: TextView
    private lateinit var linkField: EditText
    private lateinit var linkMsg: TextView
    private lateinit var linkStatus: TextView
    private lateinit var permPill: TextView
    private lateinit var permRow: Ui.Row
    private lateinit var permBtn: TextView
    private var current: LibraryQr? = null
    private var loading = false
    private var resumed = false
    private var generation = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    private fun buildUi() {
        val c = this
        val theme = ThemePrefs.get(c)
        val col = Ui.page(c, "台大圖書館入館", subtitle = "點一下產生 60 秒入館 QR，同時調到最亮；刷進後回到自動亮度")

        // QR 顯示框：固定純白底、黑字，三種風格都好掃
        qrBox = FrameLayout(c).apply {
            setBackgroundColor(Color.WHITE)
            background = when (theme) {
                AppTheme.APPLE -> Ui.rounded(Color.WHITE, Ui.dpf(c, 18f))
                AppTheme.SWISS -> Ui.swissBox(c, Color.WHITE, borderDp = 2f)
                AppTheme.BRUTAL -> Ui.brutalBox(c, Color.WHITE, borderDp = 2.5f, shadowDp = 5f)
            }
            clipToOutline = theme == AppTheme.APPLE
        }
        qrImage = ImageView(c).apply { contentDescription = "台大圖書館入館 QR Code"; adjustViewBounds = true }
        qrMessage = Ui.text(c, "", 17f, Color.BLACK, bold = true).apply { gravity = Gravity.CENTER; setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0) }
        val side = (resources.displayMetrics.widthPixels - Ui.dp(c, 40)).coerceAtMost(Ui.dp(c, 360))
        qrBox.addView(qrImage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        qrBox.addView(qrMessage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        col.addView(qrBox, LinearLayout.LayoutParams(side, side).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = Ui.dp(c, 8) })
        qrBox.setOnClickListener { if (!loading) fetchQr() }

        countdown = Ui.text(c, "", 34f, Ui.label(c), bold = true).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(c, 14), 0, 0) }
        validText = Ui.text(c, "", 14f, Ui.label2(c)).apply { gravity = Gravity.CENTER }
        col.addView(countdown); col.addView(validText)
        refreshBtn = Ui.primaryButton(c, "產生新的 QR＋調最亮") { fetchQr() }
        col.addView(refreshBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(c, 14)
        })

        val g1 = Ui.group(c, col, "圖書館連結", "從 LINE 的台大圖書館選單複製「入館 QR」連結，整串貼上即可，會自動擷取 ID。連結只存在這支手機。")
        linkStatus = Ui.value(c)
        g1.add(Ui.row(c, R.drawable.ic_library_qr, Ui.teal(c), "目前連結", null, linkStatus).view)
        linkField = Ui.field(c, "貼上連結或 lineid").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        g1.add(linkField, Ui.dp(c, 16))
        g1.add(Ui.actionRow(c, "儲存連結", Ui.blue(c)) { saveLink() }.view, Ui.dp(c, 16))
        g1.add(Ui.actionRow(c, "清除連結", Ui.red(c)) {
            LibraryQrPrefs.clearLineId(c); LibraryQrPrefs.clearWidgetQr(c); current = null
            LibraryQrWidgetProvider.updateAll(c); renderIdle(); refreshSettings()
            linkMsg.text = "已清除"; linkMsg.setTextColor(Ui.label2(c))
        }.view, Ui.dp(c, 16))
        linkMsg = g1.footerView ?: Ui.text(c, "", 13f, Ui.label2(c)).apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 7), Ui.dp(c, 16), 0); col.addView(this) }

        val g2 = Ui.group(c, col, "桌面小工具", "加到桌面後，在圖書館閘門前點一下小工具，就會產生入館 QR 並調到最亮。")
        g2.add(Ui.actionRow(c, "加到手機桌面", Ui.blue(c), R.drawable.ic_plus) { pinWidget() }.view, Ui.dp(c, 16))

        val g3 = Ui.group(c, col, "自動調亮",
            "開啟「修改系統設定」權限後，點桌面小工具會把系統亮度調到最亮，60 秒到期、關螢幕或按「刷完切回自動亮度」時自動回到自動亮度。沒開權限時，全螢幕 QR 頁仍會用視窗亮度調到最亮，離開就自動恢復。")
        permPill = Ui.pill(c)
        permRow = Ui.row(c, R.drawable.ic_sun, Ui.orange(c), "自動調亮權限", null, permPill)
        g3.add(permRow.view)
        permBtn = Ui.primaryButton(c, "開啟自動調亮權限") { openWriteSettings() }
        g3.add(Ui.padded(c, permBtn, h = 12, vert = 10), inset = 0)

        val g4 = Ui.group(c, col, "使用方式", null)
        listOf(
            "第一次：在 LINE 台大圖書館選單取得入館 QR 連結，貼到上方並儲存",
            "把「台大圖書館入館」小工具加到桌面",
            "閘門前點小工具：產生 QR 並調最亮，把桌面 QR 對準掃描器",
            "刷進後按「刷完切回自動亮度」，或等 60 秒到期自動回到自動亮度",
        ).forEachIndexed { i, s -> g4.add(Ui.row(c, null, 0, "${i + 1}. $s").also { it.title.textSize = 15f }.view, Ui.dp(c, 16)) }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        visible = java.lang.ref.WeakReference(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 1.0f }
        refreshSettings()
        if (LibraryQrPrefs.isConfigured(this)) {
            val cur = current
            if (cur == null || LibraryQrResponse.isExpired(cur.validUntil, System.currentTimeMillis())) fetchQr() else startTick()
        } else renderIdle()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        if (visible?.get() === this) visible = null
        h.removeCallbacksAndMessages(null)
        // 離開頁面：若小工具曾提升系統亮度，切回自動亮度
        LibraryBrightnessController.restore(this)
        LibraryQrWidgetProvider.updateAll(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        h.removeCallbacksAndMessages(null)
        LibraryBrightnessController.restore(this)
    }

    private fun onExpired() {
        if (resumed && LibraryQrPrefs.isConfigured(this)) fetchQr()
    }

    private fun saveLink() {
        val id = LibraryQrParser.extractLineId(linkField.text.toString())
        if (id == null) {
            linkMsg.text = "找不到 lineid，請貼上從 LINE 取得的台大圖書館入館 QR 連結"
            linkMsg.setTextColor(Ui.red(this)); return
        }
        LibraryQrPrefs.setLineId(this, id)
        linkField.setText("")
        linkMsg.text = "已儲存連結（${LibraryQrParser.mask(id)}）"
        linkMsg.setTextColor(Ui.green(this))
        LibraryQrWidgetProvider.updateAll(this)
        refreshSettings()
        fetchQr()
    }

    private fun refreshSettings() {
        val id = LibraryQrPrefs.lineId(this)
        linkStatus.text = if (id.isEmpty()) "未設定" else "已設定 ${LibraryQrParser.mask(id)}"
        val ok = LibraryBrightnessController.canWrite(this)
        Ui.setPill(permPill, if (ok) "已開啟" else "未開啟", if (ok) Ui.green(this) else Ui.orange(this))
        Ui.setSubtitle(permRow, if (ok) "桌面小工具可以自動調最亮並切回自動" else "尚未允許，桌面小工具只能更新 QR")
        permBtn.text = if (ok) "查看權限設定" else "開啟自動調亮權限"
    }

    private fun openWriteSettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)) } catch (_: Exception) { Ui.toast(this, "請到系統設定 → 應用程式 → 小工具箱 → 修改系統設定") }
        }
    }

    private fun pinWidget() {
        val m = AppWidgetManager.getInstance(this)
        val ok = m != null && m.isRequestPinAppWidgetSupported &&
            m.requestPinAppWidget(ComponentName(this, LibraryQrWidgetProvider::class.java), null, null)
        if (!ok) Ui.toast(this, "這個桌面不支援自動加入，請長按桌面 → 小工具 → 小工具箱 → 台大圖書館入館")
    }

    private fun renderIdle() {
        h.removeCallbacks(tick)
        qrImage.setImageDrawable(null)
        qrImage.visibility = View.GONE
        qrMessage.visibility = View.VISIBLE
        qrMessage.text = if (LibraryQrPrefs.isConfigured(this)) "點這裡或下方按鈕產生入館 QR" else "請先在下方貼上\n台大圖書館連結"
        countdown.text = ""
        validText.text = ""
    }

    private fun fetchQr() {
        val id = LibraryQrPrefs.lineId(this)
        if (id.isEmpty()) { renderIdle(); return }
        if (loading) return
        loading = true
        val gen = ++generation
        h.removeCallbacks(tick)
        qrMessage.visibility = View.VISIBLE
        qrMessage.text = "正在取得 QR…"
        countdown.text = ""
        refreshBtn.isEnabled = false; refreshBtn.alpha = 0.6f
        // 頁面內產生 QR 時，若有權限也同步把系統亮度調最亮
        LibraryBrightnessController.boost(this)
        thread {
            val r = LibraryQrClient.fetch(id)
            runOnUiThread {
                if (isDestroyed || gen != generation) return@runOnUiThread
                loading = false
                refreshBtn.isEnabled = true; refreshBtn.alpha = 1f
                when (r) {
                    is LibraryQrResult.Ok -> {
                        current = r.qr
                        try {
                            qrImage.setImageBitmap(LibraryQrBitmap.make(r.qr.code, 720))
                            qrImage.visibility = View.VISIBLE
                            qrMessage.visibility = View.GONE
                        } catch (_: Exception) {
                            qrMessage.text = "QR 產生失敗"
                        }
                        val until = SimpleDateFormat("HH:mm:ss", Locale.TAIWAN).format(Date(r.qr.validUntil))
                        validText.text = "有效至 $until・歸零自動刷新"
                        LibraryBrightnessController.scheduleExpiry(this, r.qr.validUntil)
                        if (resumed) startTick()
                    }
                    is LibraryQrResult.Fail -> {
                        current = null
                        qrImage.visibility = View.GONE
                        qrMessage.visibility = View.VISIBLE
                        qrMessage.text = r.message
                        countdown.text = ""
                        validText.text = "點 QR 框或下方按鈕重試"
                    }
                }
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val cur = current ?: return
            val now = System.currentTimeMillis()
            if (LibraryQrResponse.isExpired(cur.validUntil, now)) {
                countdown.text = "已過期"
                if (resumed) fetchQr()
                return
            }
            countdown.text = "剩 ${LibraryQrResponse.remainingSeconds(cur.validUntil, now)} 秒"
            h.postDelayed(this, 500)
        }
    }

    private fun startTick() { h.removeCallbacks(tick); h.post(tick) }
}
