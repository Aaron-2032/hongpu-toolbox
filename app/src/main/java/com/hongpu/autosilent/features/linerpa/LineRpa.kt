package com.hongpu.autosilent.features.linerpa

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.TextUtils
import com.hongpu.autosilent.BuildConfig
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * LINE 抓取：設定（SharedPreferences，App 已關閉備份）、本地記錄庫（App 私有目錄）、Webhook 回傳。
 * 不含任何預設網址、Token 或客戶資料。
 */
object LineRpa {
    private fun sp(c: Context) = c.getSharedPreferences("linerpa", Context.MODE_PRIVATE)

    // ---------- 設定 ----------
    fun pages(c: Context) = sp(c).getInt("pages", 3).coerceIn(1, 10)
    fun setPages(c: Context, n: Int) = sp(c).edit().putInt("pages", n.coerceIn(1, 10)).apply()
    fun whitelist(c: Context) = sp(c).getString("whitelist", "") ?: ""
    fun setWhitelist(c: Context, s: String) = sp(c).edit().putString("whitelist", ChatWhitelist.parse(s).joinToString(", ")).apply()
    fun webhookUrl(c: Context) = sp(c).getString("webhook_url", "") ?: ""
    fun webhookToken(c: Context) = sp(c).getString("webhook_token", "") ?: ""
    fun setWebhook(c: Context, url: String, token: String?) = sp(c).edit().putString("webhook_url", url.trim())
        .apply { if (token != null) putString("webhook_token", token.trim()) }.apply()
    fun autoUpload(c: Context) = sp(c).getBoolean("auto_upload", false)
    fun setAutoUpload(c: Context, on: Boolean) = sp(c).edit().putBoolean("auto_upload", on).apply()
    fun notifEnabled(c: Context) = sp(c).getBoolean("notif_enabled", false)
    fun setNotifEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("notif_enabled", on).apply()
    fun floatEnabled(c: Context) = sp(c).getBoolean("float_enabled", false)
    fun setFloatEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("float_enabled", on).apply()
    fun maskDump(c: Context) = sp(c).getBoolean("mask_dump", true)
    fun setMaskDump(c: Context, on: Boolean) = sp(c).edit().putBoolean("mask_dump", on).apply()
    fun dumpNext(c: Context) = sp(c).getBoolean("dump_next", false)
    fun setDumpNext(c: Context, on: Boolean) = sp(c).edit().putBoolean("dump_next", on).apply()
    fun floatPos(c: Context) = sp(c).getInt("float_x", -1) to sp(c).getInt("float_y", -1)
    fun setFloatPos(c: Context, x: Int, y: Int) = sp(c).edit().putInt("float_x", x).putInt("float_y", y).apply()
    fun lastStatus(c: Context) = sp(c).getString("last_status", "") ?: ""
    fun setLastStatus(c: Context, s: String) = sp(c).edit().putString("last_status", s).apply()

    fun webhookReady(c: Context) = WebhookPayload.validateUrl(webhookUrl(c)) == null

    // ---------- 權限狀態 ----------
    fun accessibilityOn(c: Context): Boolean {
        val me = ComponentName(c, LineRpaAccessibilityService::class.java)
        val list = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val sp = TextUtils.SimpleStringSplitter(':'); sp.setString(list)
        return sp.any { ComponentName.unflattenFromString(it) == me }
    }

    fun notificationAccessOn(c: Context): Boolean {
        val list = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(c, LineNotificationService::class.java)
        return list.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun summary(c: Context): String = when {
        !accessibilityOn(c) -> "從 LINE 抓訊息與附件，交給 AI 或回傳雲端"
        else -> Store.list(c).firstOrNull()?.let { "最近：${it.chat.ifEmpty { "LINE 對話" }} · ${CaseFormat.ago(System.currentTimeMillis() - it.updatedAt)}" }
            ?: "已開啟・在 LINE 下拉快速設定點「抓取 LINE 對話」"
    }

    // ---------- 本地記錄庫 ----------
    object Store {
        private val lock = Any()
        private fun dir(c: Context) = File(c.filesDir, "linerpa").apply { mkdirs() }
        private fun file(c: Context) = File(dir(c), "cases.json")
        fun filesDir(c: Context, caseId: String) = File(File(dir(c), "files"), caseId.replace(Regex("[^A-Za-z0-9_-]"), "_"))
        fun dumpFile(c: Context) = File(File(dir(c), "dumps").apply { mkdirs() }, "line_screen_dump.json")
        fun exportDir(c: Context) = File(dir(c), "export").apply { mkdirs() }

        fun list(c: Context): List<LineCase> = synchronized(lock) {
            val f = file(c); if (!f.exists()) emptyList() else CaseList.parse(try { f.readText() } catch (_: Exception) { null })
        }

        fun get(c: Context, id: String) = list(c).firstOrNull { it.id == id }

        private fun write(c: Context, list: List<LineCase>) {
            val f = file(c); val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(CaseList.toJson(list)); if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }

        fun save(c: Context, case: LineCase): LineCase = synchronized(lock) {
            val (next, dropped) = CaseList.upsert(list(c), case)
            write(c, next)
            dropped.forEach { filesDir(c, it.id).deleteRecursively() }
            case
        }

        /** 讀出→修改→寫回（同一把鎖，避免背景同步互相覆蓋）。 */
        fun update(c: Context, id: String, f: (LineCase) -> LineCase): LineCase? = synchronized(lock) {
            val cur = list(c).firstOrNull { it.id == id } ?: return null
            val next = f(cur)
            write(c, list(c).map { if (it.id == id) next else it })
            next
        }

        fun delete(c: Context, id: String) = synchronized(lock) {
            write(c, list(c).filter { it.id != id }); filesDir(c, id).deleteRecursively()
        }

        fun newId(): String = System.currentTimeMillis().toString(36) + "-" + UUID.randomUUID().toString().take(6)

        /** 從其他 App 的 content:// 複製檔案進案件（每個最多 100 MB）。 */
        fun addAttachment(c: Context, caseId: String, uri: Uri, mimeHint: String? = null): Attachment {
            if (!SafeName.acceptUri(uri.scheme, uri.authority, c.packageName)) throw IOException("不支援的檔案來源")
            var name: String? = null; var size = -1L
            try {
                c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cur ->
                    if (cur.moveToFirst()) {
                        name = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { cur.getString(it) }
                        size = cur.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cur.isNull(it) }?.let { cur.getLong(it) } ?: -1L
                    }
                }
            } catch (_: Exception) {}
            if (size > MAX_FILE) throw IOException("檔案超過 100 MB")
            val dir = filesDir(c, caseId).apply { mkdirs() }
            val existing = dir.list()?.toSet().orEmpty()
            val mime = (c.contentResolver.getType(uri) ?: mimeHint)?.takeIf { it != "*/*" } ?: SafeName.guessMime(name ?: "")
            val safe = SafeName.unique(SafeName.of(name, "附件" + extFor(mime)), existing)
            val out = File(dir, safe)
            var total = 0L
            c.contentResolver.openInputStream(uri)?.use { inp ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        total += n; if (total > MAX_FILE) { o.close(); out.delete(); throw IOException("檔案超過 100 MB") }
                        o.write(buf, 0, n)
                    }
                }
            } ?: throw IOException("無法讀取檔案")
            return Attachment(safe, out.absolutePath, mime, total, System.currentTimeMillis())
        }

        private const val MAX_FILE = 100L * 1024 * 1024
        private fun extFor(mime: String) = when {
            mime.contains("sheet") -> ".xlsx"; mime.contains("ms-excel") -> ".xls"; mime == "application/pdf" -> ".pdf"
            mime == "image/jpeg" -> ".jpg"; mime == "image/png" -> ".png"; mime.startsWith("text/") -> ".txt"; else -> ""
        }

        /** 附件路徑一定要在本案件的私有資料夾內才使用（防止記錄被竄改指到別處）。 */
        fun safeFile(c: Context, caseId: String, a: Attachment): File? {
            val f = File(a.path)
            val root = filesDir(c, caseId).canonicalFile
            return try { f.canonicalFile.takeIf { it.path.startsWith(root.path + File.separator) && it.isFile } } catch (_: Exception) { null }
        }
    }

    // ---------- Webhook ----------
    object Webhook {
        private const val TIMEOUT = 20_000

        fun upload(c: Context, caseId: String, trigger: String, newMessages: List<ChatMessage> = emptyList()): Result<Int> {
            val url = webhookUrl(c)
            WebhookPayload.validateUrl(url)?.let { return Result.failure(IOException(it)) }
            val case = Store.get(c, caseId) ?: return Result.failure(IOException("找不到這筆紀錄"))
            Store.update(c, caseId) { it.copy(upload = UploadState.PENDING, uploadError = "") }
            val r = try {
                val payload = WebhookPayload.build(case, trigger, BuildConfig.VERSION_NAME, System.currentTimeMillis(), newMessages)
                val mp = Multipart(Multipart.newBoundary())
                mp.text("payload", payload.toString())
                for (a in case.attachments) {
                    val f = Store.safeFile(c, caseId, a) ?: continue
                    mp.file("files", a.name, a.mime, f.length()) { f.inputStream() }
                }
                val code = post(url, webhookToken(c), mp)
                if (code in 200..299) Result.success(code) else Result.failure(IOException("伺服器回應 $code"))
            } catch (e: Exception) { Result.failure(IOException(e.message ?: "連線失敗")) }
            Store.update(c, caseId) {
                if (r.isSuccess) it.copy(upload = UploadState.OK, uploadedAt = System.currentTimeMillis(), uploadError = "")
                else it.copy(upload = UploadState.FAILED, uploadError = r.exceptionOrNull()?.message.orEmpty())
            }
            return r
        }

        fun test(c: Context, url: String, token: String): Result<Int> {
            WebhookPayload.validateUrl(url)?.let { return Result.failure(IOException(it)) }
            return try {
                val mp = Multipart(Multipart.newBoundary())
                mp.text("payload", WebhookPayload.ping(BuildConfig.VERSION_NAME, System.currentTimeMillis()).toString())
                val code = post(url.trim(), token.trim(), mp)
                if (code in 200..299) Result.success(code) else Result.failure(IOException("伺服器回應 $code"))
            } catch (e: Exception) { Result.failure(IOException(e.message ?: "連線失敗")) }
        }

        private fun post(url: String, token: String, mp: Multipart): Int {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false // 不跟隨轉址，Token 不會被帶到別的網站
                conn.connectTimeout = TIMEOUT; conn.readTimeout = TIMEOUT
                conn.requestMethod = "POST"; conn.doOutput = true
                conn.setRequestProperty("Content-Type", mp.contentType)
                conn.setRequestProperty("User-Agent", "hongpu-toolbox/" + BuildConfig.VERSION_NAME)
                if (token.isNotEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
                conn.setFixedLengthStreamingMode(mp.contentLength())
                conn.outputStream.use { mp.writeTo(it) }
                val code = conn.responseCode
                try { (if (code < 400) conn.inputStream else conn.errorStream)?.use { it.readBytes() } } catch (_: Exception) {}
                return code
            } finally { conn.disconnect() }
        }

        /** 自動回傳（背景執行，不擋畫面）。 */
        fun autoUploadAsync(c: Context, caseId: String, trigger: String, newMessages: List<ChatMessage> = emptyList()) {
            if (!autoUpload(c) || !webhookReady(c)) return
            val app = c.applicationContext
            Thread { try { upload(app, caseId, trigger, newMessages) } catch (_: Exception) {} }.start()
        }
    }
}
