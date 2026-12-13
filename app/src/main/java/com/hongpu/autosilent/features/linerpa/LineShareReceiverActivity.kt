package com.hongpu.autosilent.features.linerpa

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * 分享目標「小工具箱（LINE 抓取）」：在 LINE 長按檔案／圖片 → 分享 → 選這裡，
 * 檔案會複製到 App 私有資料夾，掛到最近一次抓取的案件（或建立新案件）。
 */
class LineShareReceiverActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uris = sharedUris(intent)
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        if (uris.isEmpty() && text == null) { lineRpaToast("沒有收到檔案"); finish(); return }
        val cases = LineRpa.Store.list(this).take(6)
        val now = System.currentTimeMillis()
        val recent = CaseList.recentFor(cases, now)
        val labels = ArrayList<String>(); val targets = ArrayList<String?>()
        recent?.let { labels += "加入最近：${it.chat.ifEmpty { "LINE 對話" }}（${CaseFormat.ago(now - it.updatedAt)}）"; targets += it.id }
        cases.filter { it.id != recent?.id }.take(4).forEach { labels += "${it.chat.ifEmpty { "LINE 對話" }} · ${CaseFormat.ago(now - it.updatedAt)}"; targets += it.id }
        labels += "建立新案件"; targets += null
        val what = if (uris.isNotEmpty()) "${uris.size} 個檔案" else "文字"
        AlertDialog.Builder(this)
            .setTitle("加入 LINE 抓取（$what）")
            .setItems(labels.toTypedArray()) { _, i -> save(targets[i], uris, text) }
            .setNegativeButton("取消") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    @Suppress("DEPRECATION")
    private fun sharedUris(i: Intent?): List<Uri> {
        if (i == null) return emptyList()
        val list = ArrayList<Uri>()
        when (i.action) {
            Intent.ACTION_SEND -> (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM))?.let { list += it }
            Intent.ACTION_SEND_MULTIPLE -> (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM))?.let { list += it }
        }
        return list.distinct().take(30)
    }

    private fun save(caseId: String?, uris: List<Uri>, text: String?) {
        val app = applicationContext
        val mime = intent?.type
        lineRpaToast("正在加入…")
        Thread {
            var ok = 0; var fail = 0; var err = ""
            val now = System.currentTimeMillis()
            val id = caseId ?: LineRpa.Store.save(app, LineCase(LineRpa.Store.newId(), "分享的附件", CaseSource.SHARE, now, now)).id
            val added = ArrayList<Attachment>()
            for (u in uris) try { added += LineRpa.Store.addAttachment(app, id, u, mime); ok++ } catch (e: Exception) { fail++; err = e.message ?: "" }
            val saved = LineRpa.Store.update(app, id) { c ->
                c.copy(attachments = c.attachments + added, updatedAt = System.currentTimeMillis(),
                    note = if (text != null) listOf(c.note, text.trim()).filter { it.isNotBlank() }.joinToString("\n") else c.note,
                    upload = if (c.upload == UploadState.OK) UploadState.NONE else c.upload)
            }
            if (saved != null) LineRpa.Store.save(app, saved) // 移到最前面
            main.post {
                lineRpaToast(when {
                    fail == 0 && ok > 0 -> "已加入 $ok 個檔案到「${saved?.chat ?: ""}」"
                    ok == 0 && text != null && uris.isEmpty() -> "已加入文字到「${saved?.chat ?: ""}」"
                    else -> "加入 $ok 個，失敗 $fail 個：$err"
                })
                startActivity(Intent(this, LineCaseActivity::class.java).putExtra(LineCaseActivity.EXTRA_ID, id))
                finish()
            }
        }.start()
    }
}
