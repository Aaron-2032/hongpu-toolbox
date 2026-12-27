package com.hongpu.autosilent.features.linerpa

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

/** 一筆抓取紀錄：全文、附件、複製、分享給 Grok／其他 App、回傳 Webhook、刪除。 */
class LineCaseActivity : Activity() {
    companion object {
        const val EXTRA_ID = "case_id"
        private const val REQ_PICK = 31
        const val GROK_PKG = "ai.x.grok"
    }

    private lateinit var id: String
    private lateinit var infoRow: Ui.Row
    private lateinit var uploadRow: Ui.Row
    private lateinit var body: TextView
    private lateinit var attHost: LinearLayout
    private lateinit var titleView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent?.getStringExtra(EXTRA_ID).orEmpty()
        val case = LineRpa.Store.get(this, id) ?: run { Ui.toast(this, "找不到這筆紀錄"); finish(); return }
        val c = this
        val col = Ui.page(this, case.chat.ifEmpty { "LINE 對話" })
        titleView = col.getChildAt(1) as TextView

        val gi = Ui.group(c, col, null, null)
        infoRow = Ui.row(c, R.drawable.ic_text, Ui.blue(c), "", null)
        gi.add(infoRow.view)
        uploadRow = Ui.row(c, R.drawable.ic_link, Ui.green(c), "", null)
        gi.add(uploadRow.view)

        val ga = Ui.group(c, col, "動作", null)
        ga.add(Ui.row(c, R.drawable.ic_assistant, Ui.indigo(c), "分享給 Grok", "整理好的對話＋附件", chevron = true) { share(grok = true) }.view)
        ga.add(Ui.row(c, R.drawable.ic_apps, Ui.teal(c), "分享到其他 App", chevron = true) { share(grok = false) }.view)
        ga.add(Ui.row(c, R.drawable.ic_copy, Ui.gray(c), "複製純文字", chevron = false) { copy() }.view)
        ga.add(Ui.row(c, R.drawable.ic_link, Ui.green(c), "回傳 Webhook／重試", chevron = false) { upload() }.view)
        ga.add(Ui.row(c, R.drawable.ic_text, Ui.orange(c), "重新命名聊天室", chevron = true) { rename() }.view)

        val gf = Ui.group(c, col, "附件", info = "• 從 LINE 存到手機的標單、Excel、圖片，可用下方按鈕透過系統檔案選擇器掛進來，不需要存取全部檔案的權限。\n• 點一下附件可開啟，長按可移除。")
        attHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        gf.add(attHost)
        gf.add(Ui.actionRow(c, "加入手機剛下載的附件", Ui.blue(c), R.drawable.ic_plus) { pick() }.view)

        val gt = Ui.group(c, col, "對話內容", null)
        body = Ui.text(c, "", 15f).apply { setTextIsSelectable(true) }
        gt.add(Ui.padded(c, body), Ui.dp(c, 16))

        val gx = Ui.group(c, col, null, null)
        gx.add(Ui.actionRow(c, "刪除這筆紀錄", Ui.red(c)) {
            AlertDialog.Builder(c).setTitle("刪除這筆紀錄？").setMessage("對話與附件都會從這支手機刪除。")
                .setPositiveButton("刪除") { _, _ -> LineRpa.Store.delete(c, id); finish() }.setNegativeButton("取消", null).show()
        }.view, Ui.dp(c, 16))
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val cs = LineRpa.Store.get(this, id) ?: return
        val now = System.currentTimeMillis()
        titleView.text = cs.chat.ifEmpty { "LINE 對話" }
        infoRow.title.text = "${cs.source.label} · ${cs.messages.size} 則訊息" + if (cs.pages > 0) " · ${cs.pages} 頁" else ""
        Ui.setSubtitle(infoRow, CaseFormat.time(cs.updatedAt) + "（" + CaseFormat.ago(now - cs.updatedAt) + "）")
        uploadRow.title.text = cs.upload.label
        Ui.setSubtitle(uploadRow, when (cs.upload) {
            UploadState.OK -> "於 " + CaseFormat.time(cs.uploadedAt)
            UploadState.FAILED -> cs.uploadError
            else -> if (LineRpa.webhookReady(this)) "可按「回傳 Webhook」" else "尚未設定 Webhook"
        }, if (cs.upload == UploadState.FAILED) Ui.red(this) else null)
        body.text = CaseFormat.plain(cs)
        attHost.removeAllViews()
        if (cs.attachments.isEmpty()) attHost.addView(Ui.row(this, null, 0, "沒有附件").view)
        cs.attachments.forEach { a ->
            attHost.addView(Ui.row(this, R.drawable.ic_download, Ui.blue(this), a.name, CaseFormat.size(a.size) + " · 點開／長按移除", chevron = true) { open(a) }.view.apply {
                setOnLongClickListener { removeAttachment(a); true }
            })
        }
    }

    private fun files(cs: LineCase): List<Pair<Attachment, Uri>> =
        cs.attachments.mapNotNull { a -> LineRpa.Store.safeFile(this, cs.id, a)?.let { a to LineFileProvider.uriFor(this, it) } }

    private fun open(a: Attachment) {
        val f = LineRpa.Store.safeFile(this, id, a) ?: run { Ui.toast(this, "檔案不見了"); return }
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(LineFileProvider.uriFor(this, f), a.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) { Ui.toast(this, "沒有可以開啟這種檔案的 App") }
    }

    private fun removeAttachment(a: Attachment) {
        AlertDialog.Builder(this).setTitle("移除「${a.name}」？").setPositiveButton("移除") { _, _ ->
            LineRpa.Store.safeFile(this, id, a)?.delete()
            LineRpa.Store.update(this, id) { it.copy(attachments = it.attachments.filter { x -> x.path != a.path }) }
            refresh()
        }.setNegativeButton("取消", null).show()
    }

    private fun copy() {
        val cs = LineRpa.Store.get(this, id) ?: return
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("LINE 對話", CaseFormat.plain(cs)))
        Ui.toast(this, "已複製")
    }

    private fun share(grok: Boolean) {
        val cs = LineRpa.Store.get(this, id) ?: return
        val text = CaseFormat.markdown(cs)
        val fs = files(cs)
        val i = if (fs.isEmpty()) Intent(Intent.ACTION_SEND).setType("text/plain")
        else if (fs.size == 1) Intent(Intent.ACTION_SEND).setType(fs[0].first.mime).putExtra(Intent.EXTRA_STREAM, fs[0].second)
        else Intent(Intent.ACTION_SEND_MULTIPLE).setType(commonMime(fs.map { it.first.mime })).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(fs.map { it.second }))
        i.putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, "LINE 對話：${cs.chat}").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (fs.isNotEmpty()) i.clipData = ClipData.newRawUri("", fs[0].second).apply { fs.drop(1).forEach { addItem(ClipData.Item(it.second)) } }
        if (grok) {
            try { startActivity(Intent(i).setPackage(GROK_PKG)); return } catch (_: Exception) { Ui.toast(this, "找不到 Grok App，改用分享選單") }
        }
        try { startActivity(Intent.createChooser(i, "分享 LINE 對話")) } catch (_: Exception) { Ui.toast(this, "沒有可以分享的 App") }
    }

    private fun commonMime(m: List<String>): String {
        val tops = m.map { it.substringBefore('/') }.distinct()
        return if (m.distinct().size == 1) m[0] else if (tops.size == 1) tops[0] + "/*" else "*/*"
    }

    private fun upload() {
        if (!LineRpa.webhookReady(this)) { Ui.toast(this, "請先到「LINE 抓取」設定 Webhook 網址"); return }
        Ui.setSubtitle(uploadRow, "回傳中…")
        val app = applicationContext
        Thread {
            val r = LineRpa.Webhook.upload(app, id, "manual")
            runOnUiThread { if (!isDestroyed) { refresh(); Ui.toast(this, if (r.isSuccess) "已回傳" else "回傳失敗：${r.exceptionOrNull()?.message}") } }
        }.start()
    }

    private fun rename() {
        val cs = LineRpa.Store.get(this, id) ?: return
        val f = Ui.field(this, "聊天室名稱").apply { setSingleLine(); setText(cs.chat); setSelection(text.length) }
        AlertDialog.Builder(this).setTitle("聊天室名稱").setView(f)
            .setPositiveButton("儲存") { _, _ -> LineRpa.Store.update(this, id) { it.copy(chat = f.text.toString().trim()) }; refresh() }
            .setNegativeButton("取消", null).show()
    }

    @Suppress("DEPRECATION")
    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "application/pdf", "application/vnd.ms-excel",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "text/csv", "text/comma-separated-values",
                "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain", "application/zip"))
        try { startActivityForResult(i, REQ_PICK) } catch (_: Exception) { Ui.toast(this, "找不到檔案選擇器") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null) return
        val uris = ArrayList<Uri>()
        data.clipData?.let { cd -> for (k in 0 until cd.itemCount) cd.getItemAt(k).uri?.let { uris += it } }
        data.data?.let { if (it !in uris) uris += it }
        if (uris.isEmpty()) return
        Ui.toast(this, "正在加入 ${uris.size} 個檔案…")
        val app = applicationContext
        Thread {
            val added = ArrayList<Attachment>(); var err = ""
            for (u in uris.take(30)) try { added += LineRpa.Store.addAttachment(app, id, u) } catch (e: Exception) { err = e.message ?: "" }
            LineRpa.Store.update(app, id) { it.copy(attachments = it.attachments + added, updatedAt = System.currentTimeMillis(), upload = if (it.upload == UploadState.OK) UploadState.NONE else it.upload) }
            runOnUiThread { if (!isDestroyed) { refresh(); Ui.toast(this, "已加入 ${added.size} 個檔案" + if (err.isNotEmpty()) "（部分失敗：$err）" else "") } }
        }.start()
    }
}
