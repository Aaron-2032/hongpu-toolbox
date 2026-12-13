package com.hongpu.autosilent.features.linerpa

/** LINE 新訊息通知 → 訊息（純邏輯）。 */
object LineNotif {
    const val LINE_PKG = "jp.naver.line.android"

    /** MessagingStyle 裡的一則訊息。 */
    data class Raw(val sender: String, val text: String, val time: Long)

    data class Parsed(val chat: String, val messages: List<Item>)
    data class Item(val sender: String, val text: String, val time: Long) {
        fun key(chat: String) = "$chat\u0001$sender\u0001${text.trim()}\u0001${time / 1000}"
    }

    /**
     * [convTitle]＝EXTRA_CONVERSATION_TITLE（群組名稱），[title]＝EXTRA_TITLE（一對一＝對方名字；群組有時是「群組：發訊人」），
     * [text]＝EXTRA_TEXT，[subText]＝EXTRA_SUB_TEXT（部分版本放群組名），[messages]＝EXTRA_MESSAGES 解開的內容。
     */
    fun parse(pkg: String?, convTitle: String?, title: String?, text: String?, subText: String?, messages: List<Raw>,
              postTime: Long, isGroupSummary: Boolean): Parsed? {
        if (pkg != LINE_PKG || isGroupSummary) return null
        val chat = (convTitle?.takeIf { it.isNotBlank() } ?: subText?.takeIf { it.isNotBlank() && !it.contains("則新訊息") && !it.matches(Regex("^\\d+.*")) }
            ?: title?.takeIf { it.isNotBlank() } ?: return null).trim().replace(Regex("\\s*[（(]\\d+[)）]$"), "")
        val items = if (messages.isNotEmpty()) messages.filter { it.text.isNotBlank() }.map { Item(it.sender.trim().ifEmpty { title?.trim().orEmpty() }, it.text.trim(), it.time) }
        else {
            val t = text?.trim().orEmpty()
            if (t.isEmpty() || isSystemText(t)) emptyList()
            else {
                // 群組：EXTRA_TEXT 可能是「發訊人: 內容」
                val m = Regex("^(.{1,30}?)[:：]\\s+(.+)$", RegexOption.DOT_MATCHES_ALL).find(t)
                val sender = if (convTitle != null && m != null) m.groupValues[1] else if (convTitle != null) "" else title?.trim().orEmpty()
                listOf(Item(sender, if (convTitle != null && m != null) m.groupValues[2] else t, postTime))
            }
        }
        val clean = items.filter { !isSystemText(it.text) }
        if (clean.isEmpty()) return null
        return Parsed(chat, clean)
    }

    private fun isSystemText(t: String) = t.matches(Regex("^\\d+\\s*則新訊息$")) || t == "LINE" || t.startsWith("正在檢查新訊息")

    /** 「傳送了圖片」「傳送了檔案」等 → 訊息種類。 */
    fun kindOf(text: String): MsgKind = when {
        text.contains("傳送了圖片") || text.contains("傳送了照片") || text == "圖片" || text.contains("sent a photo", true) -> MsgKind.IMAGE
        text.contains("傳送了貼圖") || text.contains("sent a sticker", true) -> MsgKind.STICKER
        text.contains("傳送了影片") || text.contains("sent a video", true) -> MsgKind.VIDEO
        text.contains("傳送了檔案") || text.contains("sent a file", true) -> MsgKind.FILE
        text.contains("語音訊息") -> MsgKind.AUDIO
        else -> MsgKind.TEXT
    }

    fun toMessage(i: Item, timeLabel: String): ChatMessage = ChatMessage(i.sender, i.text, timeLabel, kindOf(i.text))
}

/**
 * 通知去重：Android 每次更新同一個聊天的通知，都會把整串 MessagingStyle 再送一次。
 * 以（聊天室, 發訊人, 內容, 秒）當指紋，只記一次；最多記住 [capacity] 個。
 */
class NotifDedupe(private val capacity: Int = 500, initial: Collection<String> = emptyList()) {
    private val seen = LinkedHashSet<String>(initial.toList().takeLast(capacity))

    /** 回傳這次真正新的訊息。 */
    fun fresh(p: LineNotif.Parsed): List<LineNotif.Item> {
        val out = ArrayList<LineNotif.Item>()
        for (m in p.messages) {
            val k = m.key(p.chat)
            if (seen.add(k)) out += m
        }
        while (seen.size > capacity) seen.remove(seen.first())
        return out
    }

    fun snapshot(): List<String> = seen.toList()
}
