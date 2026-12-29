package com.hongpu.autosilent.features.linerpa

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import com.hongpu.autosilent.BuildConfig
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LINE 抓取（無障礙服務）：只在使用者按下「抓取」時讀取目前的 LINE 聊天室畫面並往上捲動，
 * 只接收官方 LINE App（jp.naver.line.android）的畫面事件，平常不做任何事。
 */
class LineRpaAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var instance: LineRpaAccessibilityService? = null
            private set

        /** 從快速設定磚／懸浮鈕觸發。[delayMs] 讓狀態列先收起、LINE 回到前景。 */
        fun requestCapture(delayMs: Long = 700): Boolean {
            val s = instance ?: return false
            s.main.postDelayed({ s.startCapture() }, delayMs)
            return true
        }

        /** LINE 抓取自動化是否正在執行（防滑動半夜模式據此避免干擾）。 */
        fun isCapturing(): Boolean = instance?.busy?.get() == true

        fun refreshFloat() { instance?.let { s -> s.main.post { s.updateFloat(s.lineInFront()) } } }

        /** 小工具暫停：收掉懸浮鈕；[selfDisable] 時請系統關閉這個服務（不需要特殊權限）。 */
        fun shutdownForBankMode(selfDisable: Boolean) {
            val s = instance ?: return
            s.main.post {
                try { s.main.removeCallbacksAndMessages(null); s.removeFloat(); com.hongpu.autosilent.features.scrollguard.ScrollGuardRuntime.stop() } catch (_: Exception) {}
                if (selfDisable) try { s.disableSelf() } catch (_: Exception) {}
            }
        }
    }

    val main = Handler(Looper.getMainLooper())
    private lateinit var worker: Handler
    private val busy = AtomicBoolean(false)
    private var floatView: View? = null
    private val poll = object : Runnable {
        override fun run() {
            val front = lineInFront()
            updateFloat(front)
            if (floatView != null) main.postDelayed(this, 1500)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        worker = Handler(HandlerThread("line-rpa").apply { start() }.looper)
        com.hongpu.autosilent.features.scrollguard.ScrollGuardRuntime.onServiceConnected(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 0. 小工具總開關自動暫停：一偵測進入名單內 App 立刻暫停（優先於所有其他監聽）
        if (com.hongpu.autosilent.features.bankmode.BankModeAutoWatcher.onAccessibilityEvent(this, event)) return
        // 1. LINE 抓取：只看 LINE 的視窗切換事件，決定要不要顯示懸浮抓取鈕
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && LineRpa.floatEnabled(this) && floatView == null) {
            if (event.packageName == LineNotif.LINE_PKG) { updateFloat(true); main.removeCallbacks(poll); main.postDelayed(poll, 1500) }
        }
        // 2. 防無意識滑動：僅在啟用時偵測 IG／Threads／YouTube 的滑動與看片
        com.hongpu.autosilent.features.scrollguard.ScrollGuardRuntime.onAccessibilityEvent(this, event)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        com.hongpu.autosilent.features.scrollguard.ScrollGuardRuntime.onServiceDisconnected()
        removeFloat(); instance = null
        try { worker.looper.quitSafely() } catch (_: Exception) {}
        super.onDestroy()
    }

    // ---------- 抓取 ----------

    private fun toast(s: String) = main.post { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }

    private fun vibrate() {
        try { getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)) } catch (_: Exception) {}
    }

    /** 目前畫面上的 LINE 視窗根節點（找不到＝LINE 不在前景）。 */
    private fun lineRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { if (it.packageName == LineNotif.LINE_PKG) return it }
        return try {
            windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { if (it.isActive || it.isFocused) 1 else 0 }
                .firstNotNullOfOrNull { w -> w.root?.takeIf { it.packageName == LineNotif.LINE_PKG } }
        } catch (_: Exception) { null }
    }

    fun lineInFront(): Boolean = try {
        val r = rootInActiveWindow
        if (r != null) r.packageName == LineNotif.LINE_PKG
        else windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isActive || it.isFocused) }?.root?.packageName == LineNotif.LINE_PKG
    } catch (_: Exception) { false }

    fun startCapture() {
        if (!busy.compareAndSet(false, true)) { toast("正在抓取中…"); return }
        floatView?.visibility = View.GONE
        worker.post {
            try { capture() } catch (e: Exception) { toast("抓取失敗：${e.message ?: "未知錯誤"}") }
            finally { busy.set(false); main.post { floatView?.visibility = View.VISIBLE } }
        }
    }

    private fun capture() {
        val first = lineRoot() ?: run { toast("請先打開 LINE 聊天室再抓取"); return }
        val pagesWanted = LineRpa.pages(this)
        toast("開始抓取 LINE 對話（最多 $pagesWanted 頁）…")
        val dm = resources.displayMetrics
        val pages = ArrayList<ChatPage>()
        var root: AccessibilityNodeInfo? = first
        if (LineRpa.dumpNext(this)) {
            val snap = Snapshot.of(first)
            val masked = LineRpa.maskDump(this)
            LineRpa.Store.dumpFile(this).writeText(LineDump.dump(snap, masked, mapOf(
                "app_version" to BuildConfig.VERSION_NAME, "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
                "android" to Build.VERSION.RELEASE, "screen" to "${dm.widthPixels}x${dm.heightPixels}")))
            LineRpa.setDumpNext(this, false)
            toast(if (masked) "已匯出畫面結構（已遮罩文字）" else "已匯出畫面結構")
        }
        for (i in 0 until pagesWanted) {
            val r = root ?: break
            val page = LineTreeParser.parse(Snapshot.of(r), dm.widthPixels, dm.heightPixels)
            if (pages.isNotEmpty() && PageMerger.samePage(pages.last(), page)) break // 捲到頂了
            pages += page
            if (i == pagesWanted - 1) break
            if (!scrollUp(r)) break
            Thread.sleep(900) // 等 LINE 載入較舊的訊息
            root = lineRoot()
        }
        val merged = PageMerger.merge(pages)
        if (merged.messages.isEmpty()) {
            toast("這個畫面沒有抓到訊息（請在聊天室內使用；可到設定頁匯出畫面結構回報）")
            LineRpa.setLastStatus(this, "沒有抓到訊息")
            return
        }
        val now = System.currentTimeMillis()
        val case = LineRpa.Store.save(this, LineCase(LineRpa.Store.newId(), merged.title, CaseSource.RPA, now, now, merged.messages, pages = pages.size))
        LineRpa.setLastStatus(this, "已抓取「${merged.title}」${merged.messages.size} 則（${pages.size} 頁）")
        vibrate()
        toast("已抓取 ${merged.messages.size} 則訊息（${pages.size} 頁）" + if (LineRpa.autoUpload(this) && LineRpa.webhookReady(this)) "，回傳中…" else "")
        LineRpa.Webhook.autoUploadAsync(this, case.id, "auto_capture")
        // 捲回最新訊息不強制（避免干擾使用者）；使用者可自己點 LINE 的「↓」
    }

    /** 往上看更舊的訊息：先用清單的「向後捲動」，不行再用手勢（從畫面中上方往下滑）。 */
    private fun scrollUp(root: AccessibilityNodeInfo): Boolean {
        val list = findScrollable(root)
        if (list != null && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true
        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val path = Path().apply { moveTo(x, dm.heightPixels * 0.30f); lineTo(x, dm.heightPixels * 0.78f) }
        val done = CountDownLatch(1); var ok = false
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 420)).build()
        main.post {
            val sent = dispatchGesture(g, object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { ok = true; done.countDown() }
                override fun onCancelled(d: GestureDescription?) { done.countDown() }
            }, null)
            if (!sent) done.countDown()
        }
        done.await(3, TimeUnit.SECONDS)
        return ok
    }

    private fun findScrollable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null; var bestArea = 0
        val r = Rect()
        fun visit(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40) return
            if (n.isScrollable) { n.getBoundsInScreen(r); val a = r.width() * r.height(); if (a > bestArea) { bestArea = a; best = n } }
            for (i in 0 until n.childCount) visit(n.getChild(i), depth + 1)
        }
        visit(root, 0)
        return best
    }

    // ---------- 懸浮抓取鈕（無障礙服務專用的浮層，不需要「顯示在其他應用程式上層」權限） ----------

    fun updateFloat(lineFront: Boolean) {
        // 小工具總開關關閉（已暫停）時：不顯示懸浮鈕
        if (lineFront && LineRpa.floatEnabled(this) && !com.hongpu.autosilent.features.bankmode.BankMode.isOn(this)) showFloat() else removeFloat()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showFloat() {
        if (floatView != null) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        val size = Ui.dp(this, 52)
        val v = FrameLayout(this).apply {
            background = Ui.rounded(Color.argb(150, 0, 122, 255), size / 2f)
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_download); setColorFilter(Color.WHITE) },
                FrameLayout.LayoutParams(Ui.dp(context, 26), Ui.dp(context, 26), Gravity.CENTER))
            contentDescription = "抓取 LINE 對話"
            alpha = 0.85f
        }
        val (sx, sy) = LineRpa.floatPos(this)
        val lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (sx >= 0) sx else resources.displayMetrics.widthPixels - size - Ui.dp(this@LineRpaAccessibilityService, 12)
            y = if (sy >= 0) sy else (resources.displayMetrics.heightPixels * 0.32).toInt()
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (moved || dx * dx + dy * dy > 144) {
                        moved = true; lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP -> if (moved) LineRpa.setFloatPos(this, lp.x, lp.y) else startCapture()
            }
            true
        }
        try { wm.addView(v, lp); floatView = v } catch (_: Exception) {}
        main.removeCallbacks(poll); main.postDelayed(poll, 1500)
    }

    private fun removeFloat() {
        val v = floatView ?: return
        floatView = null
        main.removeCallbacks(poll)
        try { getSystemService(WindowManager::class.java)?.removeView(v) } catch (_: Exception) {}
    }
}

/** AccessibilityNodeInfo → 可測試的 [LineNode] 快照（限制深度與節點數，避免超大畫面卡住）。 */
object Snapshot {
    private const val MAX_NODES = 4000

    fun of(root: AccessibilityNodeInfo): LineNode {
        val count = intArrayOf(0)
        return node(root, 0, count) ?: LineNode()
    }

    private fun node(n: AccessibilityNodeInfo?, depth: Int, count: IntArray): LineNode? {
        if (n == null || depth > 50 || count[0] > MAX_NODES) return null
        count[0]++
        val r = Rect(); n.getBoundsInScreen(r)
        val kids = ArrayList<LineNode>()
        for (i in 0 until n.childCount) node(n.getChild(i), depth + 1, count)?.let { kids += it }
        return LineNode(
            n.className?.toString().orEmpty(), n.viewIdResourceName.orEmpty(), n.text?.toString().orEmpty(),
            n.contentDescription?.toString().orEmpty(), r.left, r.top, r.right, r.bottom,
            n.isClickable, n.isEditable, n.isScrollable, kids,
        )
    }
}

fun Context.lineRpaToast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
