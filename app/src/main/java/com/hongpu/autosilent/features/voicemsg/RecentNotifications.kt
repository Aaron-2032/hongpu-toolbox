package com.hongpu.autosilent.features.voicemsg

import com.hongpu.autosilent.features.linerpa.LineNotif
import org.json.JSONArray
import org.json.JSONObject

/** 近期通知（純邏輯）：一則通知內容、解析、去重、上限、查詢、回覆目標、播報文案。 */
data class RecentNotif(
    val id: String,
    val appKey: String,
    val appLabel: String,
    val sender: String,
    val chatTitle: String,
    val text: String,
    val timestamp: Long,
    val canReply: Boolean = false,
    /** 系統通知的 key（同一則通知更新時，用來更新回覆動作）。 */
    val sbnKey: String = "",
) {
    fun toJson() = JSONObject().put("id", id).put("app", appKey).put("label", appLabel).put("sender", sender)
        .put("chat", chatTitle).put("text", text).put("ts", timestamp).put("sbn", sbnKey)

    companion object {
        fun fromJson(o: JSONObject) = RecentNotif(o.optString("id"), o.optString("app"), o.optString("label"), o.optString("sender"),
            o.optString("chat"), o.optString("text"), o.optLong("ts"), false, o.optString("sbn"))
    }
}

object RecentNotifParse {
    private val SYSTEM_TEXT = Regex("^(?:\\d+\\s*則新訊息|\\d+\\s*new messages?|正在檢查新訊息.*|Checking for new messages.*|正在下載.*|Downloading.*|正在上傳.*|Uploading.*|" +
        "傳送中.*|Sending.*|通話中.*|Ongoing call.*|來電.*|未接來電.*|Missed call.*|正在同步.*|Syncing.*)$", RegexOption.IGNORE_CASE)
    private val SKIP_CATEGORIES = setOf("call", "progress", "service", "transport", "sys", "alarm", "status", "navigation", "stopwatch", "location_sharing")

    /**
     * 通知 → 近期訊息（一則通知可能含多則 MessagingStyle 訊息）。不支援的 App、群組摘要、常駐通知、系統雜訊回傳空清單。
     * [enabled]＝設定頁勾選的 App 代號。
     */
    fun parse(pkg: String?, convTitle: String?, title: String?, text: String?, bigText: String?, subText: String?,
              messages: List<LineNotif.Raw>, postTime: Long, isGroupSummary: Boolean, ongoing: Boolean, category: String?,
              canReply: Boolean, sbnKey: String, enabled: Set<String>): List<RecentNotif> {
        val app = NotifApp.ofPackage(pkg) ?: return emptyList()
        if (app.key !in enabled || isGroupSummary || ongoing || category in SKIP_CATEGORIES) return emptyList()
        val group = convTitle?.trim()?.replace(Regex("\\s*[（(]\\d+[)）]$"), "").orEmpty()
        val t = title?.trim().orEmpty()
        val raw = if (messages.isNotEmpty()) messages.filter { it.text.isNotBlank() }.map { Triple(it.sender.trim().ifEmpty { if (group.isEmpty()) t else "" }, it.text.trim(), it.time) }
        else {
            val body = (bigText?.trim()?.takeIf { it.length > (text?.trim()?.length ?: 0) } ?: text?.trim()).orEmpty()
            if (body.isEmpty()) emptyList()
            else if (group.isNotEmpty()) {
                val m = Regex("^(.{1,30}?)[:：]\\s+(.+)$", RegexOption.DOT_MATCHES_ALL).find(body)
                listOf(if (m != null) Triple(m.groupValues[1].trim(), m.groupValues[2].trim(), postTime) else Triple(t.takeIf { it != group }.orEmpty(), body, postTime))
            } else {
                // 部分 App 一對一也用「名字: 內容」
                val m = Regex("^(.{1,30}?)[:：]\\s+(.+)$", RegexOption.DOT_MATCHES_ALL).find(body)
                if (t.isEmpty() && m != null) listOf(Triple(m.groupValues[1].trim(), m.groupValues[2].trim(), postTime))
                else listOf(Triple(t, body, postTime))
            }
        }
        return raw.filter { (s, x, _) -> x.isNotBlank() && !SYSTEM_TEXT.matches(x) && !(s.isEmpty() && group.isEmpty() && t.isEmpty()) }
            .map { (s, x, ts) ->
                val sender = s.ifEmpty { t }.ifEmpty { app.label }
                RecentNotif(idFor(app.key, group, sender, x, ts), app.key, app.label, sender, if (group == sender) "" else group, x,
                    if (ts > 0) ts else postTime, canReply, sbnKey)
            }
    }

    fun idFor(app: String, chat: String, sender: String, text: String, ts: Long): String =
        Integer.toHexString("$app|$chat|$sender|${text.trim()}|${ts / 1000}".hashCode()) + "-" + (ts / 1000).toString(36)
}

/** 近期通知佇列：最新在前、最多 [cap] 則；相同內容（同 App、聊天室、發訊人、文字）在 [dupWindowMs] 內只留一則。 */
class RecentNotifQueue(private val cap: Int = 30, private val dupWindowMs: Long = 120_000) {
    private val items = ArrayList<RecentNotif>()

    @Synchronized fun all(): List<RecentNotif> = items.toList()

    /** 回傳真正新增的那些。 */
    @Synchronized fun add(list: List<RecentNotif>): List<RecentNotif> {
        val added = ArrayList<RecentNotif>()
        for (n in list.sortedBy { it.timestamp }) {
            val dup = items.any { it.id == n.id || (it.appKey == n.appKey && it.chatTitle == n.chatTitle && it.sender == n.sender &&
                it.text.trim() == n.text.trim() && kotlin.math.abs(it.timestamp - n.timestamp) < dupWindowMs) }
            if (dup) continue
            items.add(0, n); added += n
        }
        items.sortByDescending { it.timestamp }
        while (items.size > cap) items.removeAt(items.size - 1)
        return added
    }

    @Synchronized fun replace(list: List<RecentNotif>) { items.clear(); add(list) }
    @Synchronized fun clear() = items.clear()

    fun toJson(): String = JSONObject().put("v", 1).put("items", JSONArray().also { a -> all().forEach { a.put(it.toJson()) } }).toString()

    companion object {
        fun parseJson(s: String?): List<RecentNotif> = try {
            val a = JSONObject(s ?: "{}").optJSONArray("items") ?: JSONArray()
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(RecentNotif::fromJson) }
        } catch (_: Exception) { emptyList() }
    }
}

object RecentQuery {
    private fun norm(s: String) = s.lowercase().replace(Regex("[\\s\\p{Punct}，。！？、「」]"), "")

    fun senderMatches(n: RecentNotif, q: String): Boolean {
        val k = norm(q); if (k.isEmpty()) return true
        return norm(n.sender).let { it.contains(k) || (it.length >= 2 && k.contains(it)) } || norm(n.chatTitle).let { it.isNotEmpty() && (it.contains(k) || (it.length >= 2 && k.contains(it))) }
    }

    /** 最新在前。[maxAgeMs] 之前的不算「剛才」。 */
    fun find(all: List<RecentNotif>, app: String?, sender: String?, count: Int, now: Long, maxAgeMs: Long = 24 * 3600_000L): List<RecentNotif> =
        all.filter { (app == null || it.appKey == app) && (sender.isNullOrBlank() || senderMatches(it, sender)) && now - it.timestamp <= maxAgeMs }
            .sortedByDescending { it.timestamp }.take(count.coerceIn(1, 5))

    /**
     * 回覆對象：說了 App 或人名 → 最近符合的；只說「回他」→ 剛剛唸過的那一則（[lastReadId]），沒有就最近一則可回覆的。
     * [canReply] 由執行端提供（記憶體裡有沒有回覆動作）。
     */
    fun replyTarget(all: List<RecentNotif>, cmd: NotifCommand.ReplyMessage, lastReadId: String?, now: Long,
                    canReply: (RecentNotif) -> Boolean = { it.canReply }): Pair<RecentNotif?, NotifCommand.ReplyMessage> {
        val fresh = all.filter { now - it.timestamp <= 24 * 3600_000L }.sortedByDescending { it.timestamp }
        var c = cmd
        // 「回覆小明 我到了」：第一段若是近期發訊人就當對象
        if (c.senderQuery == null && c.senderCandidate != null && fresh.any { senderMatches(it, c.senderCandidate!!) && it.sender.isNotEmpty() && norm(it.sender).contains(norm(c.senderCandidate!!)).or(norm(c.senderCandidate!!).contains(norm(it.sender))) }) {
            c = c.copy(senderQuery = c.senderCandidate, replyText = c.replyText.substringAfter(' ').trim())
        } else if (c.senderQuery == null) {
            // 沒有空格：「回覆小明我到門口了」→ 開頭剛好是近期發訊人的名字
            val hit = fresh.map { it.sender }.filter { it.length >= 2 }.distinct().sortedByDescending { it.length }
                .firstOrNull { c.replyText.lowercase().startsWith(it.lowercase()) && c.replyText.length > it.length }
            if (hit != null && !c.explicitTarget) c = c.copy(senderQuery = hit, replyText = c.replyText.substring(hit.length).trimStart().replace(Regex("^(?:說|講)"), "").trim())
        }
        val pool = fresh.filter { (c.appFilter == null || it.appKey == c.appFilter) && (c.senderQuery == null || senderMatches(it, c.senderQuery!!)) }
        if (c.appFilter == null && c.senderQuery == null) {
            fresh.firstOrNull { it.id == lastReadId }?.let { return it to c }
        }
        return (pool.firstOrNull(canReply) ?: pool.firstOrNull()) to c
    }
}

/** 播報文案（純邏輯）。 */
object NotifSpeech {
    const val MAX_CHARS = 80

    fun ago(ms: Long): String = when {
        ms < 60_000 -> "剛剛"
        ms < 3600_000 -> "${ms / 60_000} 分鐘前"
        ms < 86_400_000 -> "${ms / 3600_000} 小時前"
        else -> "${ms / 86_400_000} 天前"
    }

    fun clip(s: String, max: Int = MAX_CHARS): String {
        val t = s.replace(Regex("\\s+"), " ").trim()
        return if (t.length <= max) t else t.take(max).trimEnd() + "⋯後面省略"
    }

    fun one(n: RecentNotif, now: Long): String {
        val who = if (n.chatTitle.isNotEmpty() && n.chatTitle != n.sender) "${n.chatTitle}${if (n.chatTitle.endsWith("群組") || n.chatTitle.endsWith("群")) "" else "群組"}的${n.sender}" else n.sender
        val verb = if (n.appKey == "gmail") "寄了" else "傳了"
        return "${ago(now - n.timestamp)}，${who}從 ${n.appLabel} $verb：${clip(n.text)}"
    }

    fun read(items: List<RecentNotif>, cmd: NotifCommand.ReadMessages, now: Long): String {
        val label = NotifApp.ofKey(cmd.appFilter)?.label
        if (items.isEmpty()) return when {
            !cmd.senderQuery.isNullOrBlank() -> "最近沒有收到${cmd.senderQuery}的${label ?: ""}訊息"
            label != null -> "最近沒有收到新的 $label 訊息"
            else -> "目前沒有收到新訊息"
        }
        if (items.size == 1) return one(items[0], now)
        val head = "最近 ${items.size} 則${if (label != null) " $label " else ""}訊息。"
        return head + items.mapIndexed { i, n -> "第 ${i + 1} 則，${one(n, now)}" }.joinToString("。")
    }

    fun draft(n: RecentNotif, text: String): String = "要回覆給 ${n.appLabel} 的${n.sender}：『${clip(text, 120)}』。說送出就會發送，說取消就不送。"

    const val NO_PERMISSION = "還沒開啟通知讀取權限，請到小工具箱開啟"
    const val CANNOT_REPLY = "這則通知不支援直接回覆"
    const val NO_TARGET = "找不到可以回覆的訊息"
    const val ASK_TEXT = "要回什麼呢？請說「回他」再加上內容"
    const val SENT = "已送出"
    const val SEND_FAILED = "送出失敗，請稍後再試"
    const val CANCELLED = "已取消"
    const val SAMPLE = "剛剛，小明從 IG 傳了：你幾點到？這是小工具箱的測試播報。"
}

/** 從通知的動作中挑「回覆」：一定要有 RemoteInput；優先 SEMANTIC_ACTION_REPLY 或標題含「回覆／Reply」。純邏輯（以描述資料傳入）。 */
object ReplyActionPicker {
    data class Candidate(val index: Int, val title: String, val semanticReply: Boolean, val remoteInputs: Int, val allowFreeForm: Boolean = true)

    fun pick(list: List<Candidate>): Int? {
        val ok = list.filter { it.remoteInputs > 0 && it.allowFreeForm }
        if (ok.isEmpty()) return null
        return (ok.firstOrNull { it.semanticReply } ?: ok.firstOrNull { Regex("回覆|回復|回應|reply|答覆", RegexOption.IGNORE_CASE).containsMatchIn(it.title) }
            ?: ok.first()).index
    }
}
