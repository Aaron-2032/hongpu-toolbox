package com.hongpu.autosilent.features.linerpa

import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

/** LINE 抓取（RPA）設定頁。 */
class LineRpaActivity : Activity() {
    private lateinit var accRow: Ui.Row; private lateinit var accPill: TextView
    private lateinit var notifRow: Ui.Row; private lateinit var notifPill: TextView
    private lateinit var floatSw: Switch; private lateinit var notifSw: Switch
    private lateinit var autoSw: Switch; private lateinit var maskSw: Switch
    private lateinit var pagesVal: TextView
    private lateinit var wlField: EditText; private lateinit var urlField: EditText; private lateinit var tokenField: EditText
    private lateinit var hookMsg: TextView
    private lateinit var dumpRow: Ui.Row
    private lateinit var listGroup: Ui.Group
    private lateinit var listHost: LinearLayout
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.page(this, "LINE 抓取", subtitle = "擷取對話與附件交給 AI")

        // ---- 權限 ----
        val gp = Ui.group(
            c, col, "權限",
            info = "• 無障礙服務（必要）：用於讀取 LINE 聊天室畫面並自動往上捲動。\n" +
                "• 通知讀取（選用）：即時記錄 LINE 新訊息通知。\n" +
                "• 三星 One UI 7（Android 15）若無障礙開關為灰色，請點「允許受限設定」進應用程式資訊 → 右上角 ⋮ →「允許受限設定」後再回來開啟。",
        )
        accPill = Ui.pill(c)
        accRow = Ui.row(c, R.drawable.ic_touch, Ui.blue(c), "無障礙服務", "必要", accPill, chevron = true) {
            openSafe(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        gp.add(accRow.view)
        notifPill = Ui.pill(c)
        notifRow = Ui.row(c, R.drawable.ic_bell, Ui.orange(c), "通知讀取", "選用", notifPill, chevron = true) { openNotifAccess() }
        gp.add(notifRow.view)
        gp.add(Ui.row(c, R.drawable.ic_lock, Ui.gray(c), "允許受限設定", "應用程式資訊", chevron = true) {
            openSafe(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }.view)

        // ---- 抓取方式 ----
        val gc = Ui.group(
            c, col, "抓取方式",
            info = "• 步驟 1：開啟無障礙服務，並加入快速設定磚（或開懸浮鈕）。\n" +
                "• 步驟 2：打開 LINE 聊天室，下拉狀態列點「抓取 LINE 對話」或點懸浮鈕。\n" +
                "• 步驟 3：系統會自動往上捲動抓取，完成時震動提示。\n" +
                "• 步驟 4：標單／Excel／圖片可在 LINE 長按 → 分享 → 選「小工具箱（LINE 抓取）」。\n" +
                "• 步驟 5：在紀錄頁一鍵複製、分享給 Grok 或回傳 Webhook。\n" +
                "• 懸浮鈕只在 LINE 畫面顯示，可拖曳，不需懸浮視窗權限。",
        )
        gc.add(Ui.row(c, R.drawable.ic_plus, Ui.indigo(c), "加入快速設定磚", "「抓取 LINE 對話」", chevron = true) { addTile() }.view)
        floatSw = Ui.switch(c) { on -> LineRpa.setFloatEnabled(c, on); LineRpaAccessibilityService.refreshFloat() }
        gc.add(Ui.row(c, R.drawable.ic_download, Ui.blue(c), "懸浮抓取鈕", "只在 LINE 前景顯示", floatSw).view)
        pagesVal = Ui.value(c)
        gc.add(Ui.row(c, R.drawable.ic_refresh, Ui.teal(c), "自動往上捲動", null, pagesVal, chevron = true) { pickPages() }.view)
        statusText = Ui.text(c, "", 13f, Ui.label2(c)).apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 7), Ui.dp(c, 16), 0) }
        col.addView(statusText)

        // ---- 通知 ----
        val gn = Ui.group(c, col, "通知即時記錄", info = "• 白名單留空＝全部記錄；填關鍵字（逗號分隔）只記錄名稱符合的聊天室。\n• 僅讀取通知文字，不會點開、回覆或清除通知。")
        notifSw = Ui.switch(c) { on ->
            LineRpa.setNotifEnabled(c, on)
            if (on && !LineRpa.notificationAccessOn(c)) { Ui.toast(c, "請允許「小工具箱」讀取通知"); openNotifAccess() }
        }
        gn.add(Ui.row(c, R.drawable.ic_bell, Ui.orange(c), "記錄 LINE 新訊息通知", null, notifSw).view)
        wlField = Ui.field(c, "聊天室白名單關鍵字（選填）").apply { setSingleLine(); setText(LineRpa.whitelist(c)) }
        gn.add(wlField, Ui.dp(c, 16))
        gn.add(Ui.actionRow(c, "儲存白名單", Ui.blue(c)) {
            LineRpa.setWhitelist(c, wlField.text.toString()); wlField.setText(LineRpa.whitelist(c)); Ui.toast(c, "已儲存")
        }.view, Ui.dp(c, 16))

        // ---- Webhook ----
        val gw = Ui.group(
            c, col, "雲端回傳（Webhook）",
            info = "• 以 multipart/form-data 送出：payload 欄位為 JSON，每個附件一個 files 欄位。\n• 僅接受 https，網址與 Token 只存於本機。",
        )
        urlField = Ui.field(c, "https://…").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; setSingleLine(); setText(LineRpa.webhookUrl(c))
        }
        gw.add(urlField, Ui.dp(c, 16))
        tokenField = Ui.field(c, if (LineRpa.webhookToken(c).isNotEmpty()) "Bearer Token（已設定，留空不變）" else "Bearer Token（選填）").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setSingleLine()
            typeface = android.graphics.Typeface.DEFAULT
        }
        gw.add(tokenField, Ui.dp(c, 16))
        autoSw = Ui.switch(c) { on ->
            if (on && !LineRpa.webhookReady(c)) { Ui.setChecked(autoSw, false); Ui.toast(c, "請先儲存 Webhook 網址") }
            else LineRpa.setAutoUpload(c, on)
        }
        gw.add(Ui.row(c, R.drawable.ic_link, Ui.green(c), "抓取／收到通知後自動回傳", null, autoSw).view)
        gw.add(Ui.actionRow(c, "儲存", Ui.blue(c)) { saveHook() }.view, Ui.dp(c, 16))
        gw.add(Ui.actionRow(c, "測試連線", Ui.blue(c)) { testHook() }.view, Ui.dp(c, 16))
        gw.add(Ui.actionRow(c, "清除網址與 Token", Ui.red(c)) {
            LineRpa.setWebhook(c, "", ""); LineRpa.setAutoUpload(c, false); urlField.setText(""); tokenField.setText("")
            tokenField.hint = "Bearer Token（選填）"; refresh(); setHookMsg("已清除", Ui.green(c))
        }.view, Ui.dp(c, 16))
        hookMsg = Ui.text(c, "", 13f, Ui.label2(c)).apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 7), Ui.dp(c, 16), 0) }
        col.addView(hookMsg)

        // ---- 最近抓取紀錄 ----
        listGroup = Ui.group(c, col, "最近抓取紀錄", info = "• 最多保留最近 100 筆，僅存於本機 App 私有空間。")
        listHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        listGroup.add(listHost)

        // ---- 診斷 ----
        val gd = Ui.group(
            c, col, "畫面結構診斷",
            info = "• LINE 改版抓不到訊息時使用：按「匯出」後回 LINE 抓取一次即會存下畫面結構，再回來分享除錯。\n• 開啟遮罩會將文字替換為 [text:長度] 保護隱私。",
        )
        maskSw = Ui.switch(c) { on -> LineRpa.setMaskDump(c, on) }
        gd.add(Ui.row(c, R.drawable.ic_lock, Ui.indigo(c), "遮罩敏感文字", null, maskSw).view)
        gd.add(Ui.actionRow(c, "下次抓取時匯出結構", Ui.blue(c)) {
            LineRpa.setDumpNext(c, true); Ui.toast(c, "請回到 LINE 聊天室，點快速設定磚或懸浮鈕抓取一次")
        }.view, Ui.dp(c, 16))
        dumpRow = Ui.actionRow(c, "分享最近一次結構", Ui.blue(c)) { shareDump() }
        gd.add(dumpRow.view, Ui.dp(c, 16))
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val c = this
        val acc = LineRpa.accessibilityOn(c)
        if (acc) { Ui.setPill(accPill, "已開啟", Ui.green(c)); Ui.setSubtitle(accRow, "運作中") }
        else { Ui.setPill(accPill, "未開啟", Ui.orange(c)); Ui.setSubtitle(accRow, "點此開啟", Ui.orange(c)) }
        val na = LineRpa.notificationAccessOn(c)
        Ui.setPill(notifPill, if (na) "已允許" else "未允許", if (na) Ui.green(c) else Ui.gray(c))
        Ui.setChecked(floatSw, LineRpa.floatEnabled(c))
        Ui.setChecked(notifSw, LineRpa.notifEnabled(c))
        Ui.setChecked(autoSw, LineRpa.autoUpload(c) && LineRpa.webhookReady(c))
        Ui.setChecked(maskSw, LineRpa.maskDump(c))
        pagesVal.text = "${LineRpa.pages(c)} 頁"
        statusText.text = LineRpa.lastStatus(c).let { if (it.isEmpty()) "" else "上次：$it" }
        val df = LineRpa.Store.dumpFile(c)
        Ui.setSubtitle(dumpRow, if (df.exists()) "已存 ${CaseFormat.ago(System.currentTimeMillis() - df.lastModified())}" + if (LineRpa.dumpNext(c)) "・等待下次抓取" else ""
            else if (LineRpa.dumpNext(c)) "等待下次抓取" else "還沒有匯出")
        renderList()
    }

    private fun renderList() {
        val c = this
        listHost.removeAllViews()
        val cases = LineRpa.Store.list(c)
        val now = System.currentTimeMillis()
        if (cases.isEmpty()) { listHost.addView(Ui.row(c, null, 0, "還沒有紀錄", "到 LINE 聊天室抓取一次就會出現在這裡").view); return }
        cases.take(30).forEachIndexed { i, cs ->
            if (i > 0) listHost.addView(Ui.divider(c, Ui.dp(c, 58)))
            val icon = when (cs.source) { CaseSource.RPA -> R.drawable.ic_text; CaseSource.NOTIFICATION -> R.drawable.ic_bell; CaseSource.SHARE -> R.drawable.ic_download }
            val tint = when (cs.upload) { UploadState.OK -> Ui.green(c); UploadState.FAILED -> Ui.red(c); else -> Ui.blue(c) }
            listHost.addView(Ui.row(c, icon, tint, cs.chat.ifEmpty { "LINE 對話" }, CaseFormat.summary(cs, now), chevron = true) {
                startActivity(Intent(c, LineCaseActivity::class.java).putExtra(LineCaseActivity.EXTRA_ID, cs.id))
            }.view)
        }
        if (cases.size > 30) listHost.addView(Ui.row(c, null, 0, "還有 ${cases.size - 30} 筆較舊的紀錄").view)
    }

    private fun pickPages() {
        val opts = (1..10).map { "$it 頁" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("每次抓取往上捲動")
            .setSingleChoiceItems(opts, LineRpa.pages(this) - 1) { d, i -> LineRpa.setPages(this, i + 1); d.dismiss(); refresh() }
            .setNegativeButton("取消", null).show()
    }

    private fun setHookMsg(s: String, color: Int) { hookMsg.text = s; hookMsg.setTextColor(color) }

    private fun saveHook(): Boolean {
        val u = urlField.text.toString().trim()
        val t = tokenField.text.toString().trim()
        if (u.isEmpty()) { LineRpa.setWebhook(this, "", null); LineRpa.setAutoUpload(this, false); setHookMsg("已清除網址", Ui.green(this)); refresh(); return false }
        WebhookPayload.validateUrl(u)?.let { setHookMsg(it, Ui.red(this)); return false }
        LineRpa.setWebhook(this, u, t.ifEmpty { null })
        tokenField.setText(""); if (LineRpa.webhookToken(this).isNotEmpty()) tokenField.hint = "Bearer Token（已設定，留空不變）"
        setHookMsg("已儲存", Ui.green(this)); refresh(); return true
    }

    private fun testHook() {
        if (!saveHook()) return
        setHookMsg("測試中…", Ui.label2(this))
        val app = applicationContext
        Thread {
            val r = LineRpa.Webhook.test(app, LineRpa.webhookUrl(app), LineRpa.webhookToken(app))
            runOnUiThread {
                if (!isDestroyed) {
                    if (r.isSuccess) setHookMsg("連線成功（${r.getOrNull()}）", Ui.green(this))
                    else setHookMsg("連線失敗：${r.exceptionOrNull()?.message}", Ui.red(this))
                }
            }
        }.start()
    }

    private fun shareDump() {
        val f = LineRpa.Store.dumpFile(this)
        if (!f.exists()) { Ui.toast(this, "還沒有匯出：先按「匯出 LINE 畫面結構」，再到 LINE 抓取一次"); return }
        val uri = LineFileProvider.uriFor(this, f)
        openSafe(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "LINE 畫面結構").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "分享 LINE 畫面結構"))
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                getSystemService(StatusBarManager::class.java)?.requestAddTileService(
                    ComponentName(this, LineCaptureTileService::class.java), "抓取 LINE 對話",
                    Icon.createWithResource(this, R.drawable.ic_download), mainExecutor) { r ->
                    runOnUiThread { Ui.toast(this, if (r == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || r == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) "快速設定磚已加入" else "可以下拉快速設定 → 編輯 → 把「抓取 LINE 對話」拖進來") }
                }
                return
            } catch (_: Exception) {}
        }
        Ui.toast(this, "請下拉快速設定 → 鉛筆（編輯）→ 把「抓取 LINE 對話」拖進來")
    }

    private fun openNotifAccess() {
        val i = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, LineNotificationService::class.java).flattenToString())
        else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        if (!openSafe(i)) openSafe(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun openSafe(i: Intent): Boolean = try { startActivity(i); true } catch (_: Exception) { false }
}
