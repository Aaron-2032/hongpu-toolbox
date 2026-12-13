package com.hongpu.autosilent.features.linerpa

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 案件（一次抓取／一個聊天室的通知記錄／分享進來的附件）與本地記錄庫的純邏輯。 */

enum class CaseSource(val key: String, val label: String) {
    RPA("rpa", "畫面抓取"), NOTIFICATION("notification", "通知"), SHARE("share", "分享");
    companion object { fun of(k: String?) = values().firstOrNull { it.key == k } ?: RPA }
}

data class Attachment(val name: String, val path: String, val mime: String, val size: Long, val addedAt: Long = 0) {
    fun toJson() = JSONObject().put("name", name).put("path", path).put("mime", mime).put("size", size).put("addedAt", addedAt)
    companion object {
        fun fromJson(o: JSONObject) = Attachment(o.optString("name"), o.optString("path"), o.optString("mime", "application/octet-stream"), o.optLong("size"), o.optLong("addedAt"))
    }
}

enum class UploadState(val key: String, val label: String) {
    NONE("none", "未回傳"), OK("ok", "已回傳"), FAILED("failed", "回傳失敗"), PENDING("pending", "回傳中");
    companion object { fun of(k: String?) = values().firstOrNull { it.key == k } ?: NONE }
}

data class LineCase(
    val id: String,
    val chat: String,
    val source: CaseSource,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val messages: List<ChatMessage> = emptyList(),
    val note: String = "",
    val attachments: List<Attachment> = emptyList(),
    val upload: UploadState = UploadState.NONE,
    val uploadedAt: Long = 0,
    val uploadError: String = "",
    val pages: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("chat", chat); put("source", source.key); put("createdAt", createdAt); put("updatedAt", updatedAt)
        put("messages", JSONArray().also { a -> messages.forEach { a.put(CaseJson.msg(it)) } })
        put("note", note); put("attachments", JSONArray().also { a -> attachments.forEach { a.put(it.toJson()) } })
        put("upload", upload.key); put("uploadedAt", uploadedAt); put("uploadError", uploadError); put("pages", pages)
    }

    companion object {
        fun fromJson(o: JSONObject) = LineCase(
            o.optString("id"), o.optString("chat"), CaseSource.of(o.optString("source")), o.optLong("createdAt"), o.optLong("updatedAt"),
            o.optJSONArray("messages")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(CaseJson::msgOf) } }.orEmpty(),
            o.optString("note"),
            o.optJSONArray("attachments")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Attachment::fromJson) } }.orEmpty(),
            UploadState.of(o.optString("upload")), o.optLong("uploadedAt"), o.optString("uploadError"), o.optInt("pages"),
        )
    }
}

object CaseJson {
    fun msg(m: ChatMessage) = JSONObject().apply {
        put("sender", m.sender); put("text", m.text); put("time", m.time); put("kind", m.kind.name.lowercase())
        if (m.fileName.isNotEmpty()) put("file_name", m.fileName)
        if (m.fileSize.isNotEmpty()) put("file_size", m.fileSize)
        if (m.date.isNotEmpty()) put("date", m.date)
        put("outgoing", m.outgoing)
    }

    fun msgOf(o: JSONObject) = ChatMessage(
        o.optString("sender"), o.optString("text"), o.optString("time"),
        MsgKind.values().firstOrNull { it.name.equals(o.optString("kind"), true) } ?: MsgKind.TEXT,
        o.optString("file_name"), o.optString("file_size"), o.optString("date"), o.optBoolean("outgoing"),
    )
}

/** 記錄庫操作（純函式，回傳新的清單）。最新的在最前面。 */
object CaseList {
    const val MAX = 100

    fun parse(json: String?): List<LineCase> = try {
        val a = JSONObject(json ?: "{}").optJSONArray("cases") ?: JSONArray()
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(LineCase::fromJson) }
    } catch (_: Exception) { emptyList() }

    fun toJson(list: List<LineCase>): String = JSONObject().put("v", 1)
        .put("cases", JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }).toString()

    /** 新增或更新（更新後移到最前面），超過 [MAX] 筆就丟掉最舊的；回傳（新清單, 被丟掉的案件）。 */
    fun upsert(list: List<LineCase>, c: LineCase): Pair<List<LineCase>, List<LineCase>> {
        val all = listOf(c) + list.filter { it.id != c.id }
        return all.take(MAX) to all.drop(MAX)
    }

    /** 分享附件要掛到哪一筆：[withinMs] 內最近一筆（優先同聊天室）；沒有就 null（建立新案件）。 */
    fun recentFor(list: List<LineCase>, now: Long, withinMs: Long = 30 * 60_000L, chat: String? = null): LineCase? {
        val fresh = list.filter { now - it.updatedAt in 0..withinMs }
        return (if (!chat.isNullOrBlank()) fresh.firstOrNull { it.chat == chat } else null) ?: fresh.maxByOrNull { it.updatedAt }
    }

    /** 通知要接在哪一筆：同聊天室、來源為通知、[withinMs] 內有更新。 */
    fun notificationCaseFor(list: List<LineCase>, chat: String, now: Long, withinMs: Long = 6 * 3600_000L): LineCase? =
        list.firstOrNull { it.source == CaseSource.NOTIFICATION && it.chat == chat && now - it.updatedAt in 0..withinMs }
}

/** 整理成給人／給 AI 看的文字。 */
object CaseFormat {
    fun time(ms: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.TAIWAN).apply { timeZone = zone }.format(Date(ms))

    fun iso(ms: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply { timeZone = zone }.format(Date(ms))

    fun plain(c: LineCase, zone: TimeZone = TimeZone.getDefault()): String = buildString {
        append("LINE 對話：").append(c.chat.ifEmpty { "（未命名聊天室）" }).append('\n')
        append("來源：").append(c.source.label).append("　時間：").append(time(c.updatedAt, zone)).append('\n')
        if (c.note.isNotBlank()) append("備註：").append(c.note.trim()).append('\n')
        append('\n')
        c.messages.forEach { append(it.line()).append('\n') }
        if (c.attachments.isNotEmpty()) {
            append("\n附件（").append(c.attachments.size).append("）：\n")
            c.attachments.forEach { append("- ").append(it.name).append("（").append(size(it.size)).append("）\n") }
        }
    }.trimEnd()

    fun markdown(c: LineCase, zone: TimeZone = TimeZone.getDefault()): String = buildString {
        append("## LINE 對話：").append(c.chat.ifEmpty { "（未命名聊天室）" }).append("\n\n")
        append("- 來源：").append(c.source.label).append('\n')
        append("- 時間：").append(time(c.updatedAt, zone)).append('\n')
        append("- 訊息：").append(c.messages.size).append(" 則").append('\n')
        if (c.note.isNotBlank()) append("- 備註：").append(c.note.trim()).append('\n')
        append("\n### 對話紀錄\n\n")
        c.messages.forEach { append("- ").append(it.line().replace("\n", "\n  ")).append('\n') }
        if (c.attachments.isNotEmpty()) {
            append("\n### 附件\n\n")
            c.attachments.forEach { append("- ").append(it.name).append("（").append(size(it.size)).append("）\n") }
        }
        append("\n請幫我整理這段客戶對話的需求重點（品項、數量、規格、交期、報價／標單內容）與待辦事項。")
    }

    fun size(b: Long): String = when {
        b >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", b / 1024.0 / 1024.0)
        b >= 1024 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
        else -> "$b B"
    }

    fun ago(ms: Long): String = when {
        ms < 60_000 -> "剛剛"
        ms < 3600_000 -> "${ms / 60_000} 分鐘前"
        ms < 86_400_000 -> "${ms / 3600_000} 小時前"
        else -> "${ms / 86_400_000} 天前"
    }

    fun summary(c: LineCase, now: Long): String = listOfNotNull(
        c.source.label, "${c.messages.size} 則",
        if (c.attachments.isNotEmpty()) "${c.attachments.size} 個附件" else null,
        if (c.upload != UploadState.NONE) c.upload.label else null,
        ago(now - c.updatedAt),
    ).joinToString(" · ")
}

/** 白名單：逗號（全形／半形）、頓號、分號、換行分隔；空白＝全部記錄。比對不分大小寫、忽略空白。 */
object ChatWhitelist {
    fun parse(s: String?): List<String> = (s ?: "").split(',', '，', '、', ';', '；', '\n')
        .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    fun matches(chat: String, keywords: List<String>): Boolean {
        if (keywords.isEmpty()) return true
        val c = chat.lowercase().replace(Regex("\\s+"), "")
        return keywords.any { k -> k.lowercase().replace(Regex("\\s+"), "").let { it.isNotEmpty() && c.contains(it) } }
    }
}

/** 分享進來的檔名：去掉路徑與危險字元，保留副檔名。 */
object SafeName {
    fun of(raw: String?, fallback: String = "附件"): String {
        var s = (raw ?: "").substringAfterLast('/').substringAfterLast('\\')
        s = s.replace(Regex("[\\u0000-\\u001f\"*:<>?|]"), "_").trim().trimStart('.')
        if (s.isEmpty() || s == "." || s == "..") s = fallback
        if (s.length > 120) {
            val ext = s.substringAfterLast('.', "").take(10)
            s = s.take(110 - ext.length) + if (ext.isNotEmpty()) ".$ext" else ""
        }
        return s
    }

    /** 同一案件裡檔名重複時加上 (2)、(3)…。 */
    fun unique(name: String, existing: Set<String>): String {
        if (name !in existing) return name
        val base = name.substringBeforeLast('.', name); val ext = name.substringAfterLast('.', "")
        var i = 2
        while (true) {
            val n = if (ext.isNotEmpty() && base != name) "$base ($i).$ext" else "$name ($i)"
            if (n !in existing) return n
            i++
        }
    }

    /**
     * 只接受其他 App 透過 content:// 分享的檔案；拒絕 file://（可能被利用來讀取本 App 私有檔案）
     * 與指向本 App 自己的 provider。
     */
    fun acceptUri(scheme: String?, authority: String?, ownAuthorityPrefix: String): Boolean =
        scheme.equals("content", true) && !authority.isNullOrEmpty() && !authority.startsWith(ownAuthorityPrefix)

    fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "xlsx", "xlsm" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "xls" -> "application/vnd.ms-excel"
        "csv" -> "text/csv"
        "pdf" -> "application/pdf"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "heic" -> "image/heic"
        "webp" -> "image/webp"
        "txt" -> "text/plain"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
}
