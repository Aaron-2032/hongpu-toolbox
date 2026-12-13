package com.hongpu.autosilent.features.linerpa

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.util.TimeZone

/** Webhook 回傳內容（純邏輯）：JSON payload＋multipart/form-data（payload 欄位＋每個附件一個 files 欄位）。 */
object WebhookPayload {
    fun build(c: LineCase, trigger: String, appVersion: String, now: Long, newMessages: List<ChatMessage> = emptyList(),
              zone: TimeZone = TimeZone.getDefault()): JSONObject = JSONObject().apply {
        put("schema", "hongpu-toolbox/line-case/1")
        put("trigger", trigger)
        put("app_version", appVersion)
        put("sent_at", CaseFormat.iso(now, zone))
        put("case", JSONObject().apply {
            put("id", c.id); put("chat", c.chat); put("source", c.source.key)
            put("created_at", CaseFormat.iso(c.createdAt, zone)); put("updated_at", CaseFormat.iso(c.updatedAt, zone))
            put("message_count", c.messages.size)
            put("messages", JSONArray().also { a -> c.messages.forEach { a.put(CaseJson.msg(it)) } })
            if (c.note.isNotBlank()) put("note", c.note)
            put("text", CaseFormat.plain(c, zone))
            put("attachments", JSONArray().also { a ->
                c.attachments.forEach { at -> a.put(JSONObject().put("name", at.name).put("mime", at.mime).put("size", at.size).put("field", "files")) }
            })
        })
        if (newMessages.isNotEmpty()) put("new_messages", JSONArray().also { a -> newMessages.forEach { a.put(CaseJson.msg(it)) } })
    }

    fun ping(appVersion: String, now: Long, zone: TimeZone = TimeZone.getDefault()) = JSONObject()
        .put("schema", "hongpu-toolbox/line-case/1").put("trigger", "test").put("app_version", appVersion)
        .put("sent_at", CaseFormat.iso(now, zone)).put("message", "小工具箱 LINE 抓取：測試連線")

    /** 只接受 https（Token 才不會明文傳送）；回傳錯誤訊息，正確回 null。 */
    fun validateUrl(u: String): String? {
        val s = u.trim()
        if (s.isEmpty()) return "請填 Webhook 網址"
        if (!s.startsWith("https://", ignoreCase = true)) return "只接受 https:// 開頭的網址"
        val host = s.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isEmpty() || host.contains(' ') || host.contains('@')) return "網址格式不正確"
        return null
    }
}

/** multipart/form-data 串流寫入；先算好總長度，上傳時不會把檔案整個讀進記憶體。 */
class Multipart(val boundary: String) {
    class Part(val name: String, val fileName: String?, val mime: String, val length: Long, val open: () -> InputStream)

    private val parts = ArrayList<Part>()
    val contentType get() = "multipart/form-data; boundary=$boundary"

    fun text(name: String, value: String, mime: String = "application/json; charset=utf-8") {
        val b = value.toByteArray(Charsets.UTF_8)
        parts += Part(name, null, mime, b.size.toLong()) { b.inputStream() }
    }

    fun file(name: String, fileName: String, mime: String, length: Long, open: () -> InputStream) {
        parts += Part(name, fileName, mime, length, open)
    }

    private fun header(p: Part): ByteArray {
        val disp = StringBuilder("--").append(boundary).append("\r\n")
            .append("Content-Disposition: form-data; name=\"").append(esc(p.name)).append('"')
        if (p.fileName != null) disp.append("; filename=\"").append(esc(p.fileName)).append("\"; filename*=UTF-8''").append(pct(p.fileName))
        disp.append("\r\nContent-Type: ").append(p.mime).append("\r\n\r\n")
        return disp.toString().toByteArray(Charsets.UTF_8)
    }

    private val tail get() = "--$boundary--\r\n".toByteArray(Charsets.UTF_8)

    fun contentLength(): Long = parts.sumOf { header(it).size + it.length + 2 } + tail.size

    fun writeTo(out: OutputStream) {
        val buf = ByteArray(64 * 1024)
        for (p in parts) {
            out.write(header(p))
            var written = 0L
            p.open().use { inp ->
                while (written < p.length) {
                    val n = inp.read(buf, 0, minOf(buf.size.toLong(), p.length - written).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n); written += n
                }
            }
            // 檔案在上傳途中被改短：中止（不送出殘缺檔案）
            if (written < p.length) throw java.io.IOException("附件「${p.fileName ?: p.name}」讀取不完整")
            out.write("\r\n".toByteArray())
        }
        out.write(tail)
        out.flush()
    }

    companion object {
        private fun esc(s: String) = s.replace("\"", "%22").replace("\r", " ").replace("\n", " ")
        private fun pct(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        fun newBoundary(): String = "----hongpuToolbox" + java.util.UUID.randomUUID().toString().replace("-", "")
    }
}
