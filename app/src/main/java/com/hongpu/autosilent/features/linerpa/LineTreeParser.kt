package com.hongpu.autosilent.features.linerpa

import org.json.JSONArray
import org.json.JSONObject

/**
 * LINE 聊天室畫面解析（純邏輯、可單元測試）。
 *
 * 只讀取官方 LINE App 畫面上「看得到」的無障礙節點（文字、描述、view id、位置），
 * 不碰任何 LINE 協定或非公開 API。節點結構先轉成 [LineNode]（Android 的 AccessibilityNodeInfo 快照），
 * 這裡的邏輯就能在電腦上測試。
 */

/** 無障礙節點快照（座標為螢幕像素）。 */
data class LineNode(
    val className: String = "",
    val viewId: String = "",
    val text: String = "",
    val desc: String = "",
    val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val children: List<LineNode> = emptyList(),
) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    /** viewId 去掉套件前綴，例如 jp.naver.line.android:id/chat_ui_message_text → chat_ui_message_text。 */
    val idName: String get() = viewId.substringAfter(":id/", viewId)

    fun walk(out: MutableList<LineNode> = ArrayList()): List<LineNode> {
        out += this; children.forEach { it.walk(out) }; return out
    }
}

enum class MsgKind { TEXT, FILE, IMAGE, STICKER, VIDEO, AUDIO }

data class ChatMessage(
    val sender: String,
    val text: String,
    val time: String = "",
    val kind: MsgKind = MsgKind.TEXT,
    val fileName: String = "",
    val fileSize: String = "",
    /** 日期分隔線（例如「今天」「12/13(日)」），抓不到為空。 */
    val date: String = "",
    val outgoing: Boolean = false,
) {
    /** 跨頁去重用的指紋（發訊人空白時不比對發訊人）。 */
    fun sameAs(o: ChatMessage): Boolean =
        kind == o.kind && norm(text) == norm(o.text) && time == o.time && fileName == o.fileName &&
            (sender.isEmpty() || o.sender.isEmpty() || sender == o.sender)

    private fun norm(s: String) = s.replace(Regex("\\s+"), " ").trim()

    /** 給 AI／Webhook 的一行文字。 */
    fun line(): String {
        val who = if (outgoing) "我" else sender.ifEmpty { "對方" }
        val body = when (kind) {
            MsgKind.FILE -> "[檔案] " + fileName.ifEmpty { text } + (if (fileSize.isNotEmpty()) "（$fileSize）" else "")
            MsgKind.IMAGE -> "[圖片]" + (if (text.isNotEmpty() && text != "圖片") " $text" else "")
            MsgKind.STICKER -> "[貼圖]"
            MsgKind.VIDEO -> "[影片]"
            MsgKind.AUDIO -> "[語音訊息]"
            MsgKind.TEXT -> text
        }
        val t = listOf(date, time).filter { it.isNotEmpty() }.joinToString(" ")
        return (if (t.isNotEmpty()) "[$t] " else "") + "$who：$body"
    }
}

data class ChatPage(val title: String, val messages: List<ChatMessage>)

object LineText {
    val TIME = Regex("^(?:(?:上午|下午|早上|中午|晚上|凌晨|AM|PM|am|pm)\\s*)?\\d{1,2}:\\d{2}(?:\\s*(?:AM|PM|am|pm))?$")
    val FILE = Regex("(?i)^.+\\.(xlsx|xlsm|xls|csv|pdf|docx|doc|pptx|ppt|txt|zip|rar|7z|jpg|jpeg|png|heic|dwg)$")
    val SIZE = Regex("(?i)^(?:檔案大小[:：]?\\s*)?\\d+(?:[.,]\\d+)?\\s*(?:B|KB|MB|GB|bytes)(?:\\s*/.*)?$")
    val DATE = Regex("^(?:今天|昨天|前天|Today|Yesterday|(?:\\d{1,4}[./年]\\d{1,2}(?:[./月]\\d{1,2}日?)?|\\d{1,2}月\\d{1,2}日)\\s*(?:[（(][一二三四五六日天][)）]|星期[一二三四五六日天]|週[一二三四五六日天])?|(?:星期|週)[一二三四五六日天])$")
    val READ = Regex("^(?:已讀(?:\\s*\\d+)?|Read(?:\\s*\\d+)?)$")
    private val NOISE = setOf(
        "輸入訊息", "Aa", "傳送", "送出", "返回", "通話", "語音通話", "視訊通話", "選單", "更多", "搜尋", "記事本", "相簿",
        "以下為尚未閱讀的訊息", "以下為未讀訊息", "未讀訊息", "表情貼", "相機", "麥克風", "+",
        "Enter a message", "Send", "Back", "Call", "Menu", "Unread messages", "New messages",
    )
    fun isNoise(s: String) = s.trim().let { it.isEmpty() || it in NOISE || READ.matches(it) || it.startsWith("以下為") }
}

/**
 * 單頁解析：抓聊天室標題與訊息。先看 LINE 的 view id（有的話最準），
 * 沒有 id 就用位置＋文字樣式推斷（時間格式、副檔名、檔案大小、日期分隔線）。
 */
object LineTreeParser {
    private fun id(n: LineNode) = n.idName.lowercase()
    private fun idHas(n: LineNode, vararg k: String) = k.any { id(n).contains(it) }

    data class Area(val top: Int, val bottom: Int)

    fun parse(root: LineNode, screenW: Int = root.width.coerceAtLeast(1), screenH: Int = root.height.coerceAtLeast(1)): ChatPage {
        val all = root.walk()
        val inputTop = all.filter { it.editable && it.top > screenH / 2 }.minOfOrNull { it.top } ?: (screenH * 0.92).toInt()
        val title = findTitle(all, screenH)
        val headerBottom = title?.bottom?.coerceAtMost(screenH / 4) ?: (screenH * 0.1).toInt()
        val area = Area(headerBottom, inputTop)
        val leaves = all.filter { n ->
            val s = label(n)
            s.isNotEmpty() && !n.editable && n.top >= area.top - 2 && n.bottom <= area.bottom + 2 && n !== title?.node &&
                !(n.children.any { label(it).isNotEmpty() } && n.text.isEmpty())
        }
        val items = leaves.mapNotNull { classify(it, screenW) }.sortedWith(compareBy({ it.n.top }, { it.n.left }))
        return ChatPage(title?.text.orEmpty(), assemble(items, screenW, title?.text.orEmpty()))
    }

    private class Title(val text: String, val bottom: Int, val node: LineNode)

    private fun findTitle(all: List<LineNode>, h: Int): Title? {
        val top = all.filter { it.top < h * 0.14 && it.text.isNotBlank() && !it.editable }
        val byId = top.firstOrNull { idHas(it, "header_title", "chathistory_header", "title") && !LineText.isNoise(it.text) }
        val n = byId ?: top.filter { !LineText.isNoise(it.text) && !LineText.TIME.matches(it.text.trim()) }
            .maxByOrNull { it.width } ?: return null
        // 「客戶名稱 (3)」群組人數拿掉
        return Title(n.text.trim().replace(Regex("\\s*[（(]\\d+[)）]$"), ""), n.bottom, n)
    }

    private fun label(n: LineNode) = n.text.ifBlank { n.desc }.trim()

    enum class T { TEXT, SENDER, TIME, FILE, SIZE, IMAGE, STICKER, VIDEO, AUDIO, DATE }
    private class Item(val t: T, val n: LineNode, val s: String)

    private fun classify(n: LineNode, w: Int): Item? {
        val s = label(n)
        if (LineText.isNoise(s) && !idHas(n, "image", "photo", "sticker")) return null
        val viaDesc = n.text.isBlank()
        return when {
            idHas(n, "sticker") -> Item(T.STICKER, n, s)
            idHas(n, "video") -> Item(T.VIDEO, n, s)
            idHas(n, "voice", "audio") -> Item(T.AUDIO, n, s)
            idHas(n, "image", "photo", "thumbnail") || (viaDesc && (s == "圖片" || s == "照片" || s.equals("image", true) || s.equals("photo", true))) -> Item(T.IMAGE, n, s)
            viaDesc && (s.contains("貼圖") || s.contains("sticker", true)) -> Item(T.STICKER, n, s)
            idHas(n, "file_name", "filename") || LineText.FILE.matches(s) -> Item(T.FILE, n, s)
            idHas(n, "file_size", "filesize") || LineText.SIZE.matches(s) -> Item(T.SIZE, n, s)
            idHas(n, "timestamp", "_time", "time_") || LineText.TIME.matches(s) -> Item(T.TIME, n, s)
            idHas(n, "date") || LineText.DATE.matches(s) -> Item(T.DATE, n, s)
            idHas(n, "sender", "user_name", "username", "_name", "name_") && !idHas(n, "file") -> Item(T.SENDER, n, s)
            viaDesc -> null // 其他只有描述的（按鈕、頭像）不要
            else -> Item(T.TEXT, n, s)
        }
    }

    private fun assemble(items: List<Item>, w: Int, title: String): List<ChatMessage> {
        val out = ArrayList<ChatMessage>()
        var date = ""
        var lastSender = ""
        val used = HashSet<Item>()
        val bubbles = items.filter { it.t in setOf(T.TEXT, T.FILE, T.IMAGE, T.STICKER, T.VIDEO, T.AUDIO) }
        val times = items.filter { it.t == T.TIME }
        val sizes = items.filter { it.t == T.SIZE }
        val senders = items.filter { it.t == T.SENDER }.toMutableList()

        // 沒有 id 的發訊人：短文字、靠左、正下方 80px 內緊接另一個靠左的泡泡
        val shapeSenders = bubbles.filter { b ->
            b.t == T.TEXT && b.s.length <= 20 && !b.s.contains('\n') && b.n.left < w * 0.35 && b.n.height < 90 &&
                bubbles.any { o -> o !== b && o.n.top >= b.n.bottom - 4 && o.n.top - b.n.bottom < 80 && o.n.left >= b.n.left - 10 && o.n.left < w * 0.45 } &&
                b.n.left > w * 0.08 // 名稱在頭像右邊
        }.filter { b -> idHasAny(b.n).not() }
        // 只在「至少有一個看起來像頭像旁名稱」且名稱比下一個泡泡的字小時才採用
        val shapeSet = shapeSenders.filter { b ->
            val next = bubbles.firstOrNull { o -> o !== b && o.n.top >= b.n.bottom - 4 }
            // 名稱旁邊不會有時間；泡泡才有
            next != null && b.n.height <= next.n.height && b.n.top < next.n.top && nearestTime(b, times) == null
        }.toSet()
        senders += shapeSet.map { Item(T.SENDER, it.n, it.s) }

        val dates = items.filter { it.t == T.DATE }
        val ordered = (bubbles.filter { it !in shapeSet } + senders + dates).sortedWith(compareBy({ it.n.top }, { it.n.left }))
        val files = ArrayList<LineNode>()
        for (b in ordered) {
            when (b.t) {
                T.DATE -> { date = b.s; continue }
                T.SENDER -> { lastSender = b.s; continue }
                else -> {}
            }
            if (b in used) continue
            // 檔案卡片裡的說明文字（「有效期限：…」「開啟」等）不是另一則訊息
            if (b.t == T.TEXT && CARD_LABEL.containsMatchIn(b.s) && files.any { f -> b.n.top < f.bottom + 160 && b.n.bottom > f.top - 60 && kotlin.math.abs(b.n.left - f.left) < 260 }) {
                used += b; continue
            }
            val outgoing = b.n.left > w * 0.3 && b.n.right > w * 0.85
            val above = senderAbove(b, senders)
            if (above != null && !outgoing) lastSender = above.s
            val sender = when {
                outgoing -> "我"
                lastSender.isNotEmpty() -> lastSender
                else -> title // 一對一聊天：對方＝聊天室名稱
            }
            val size = if (b.t == T.FILE) sizes.firstOrNull { z -> z !in used && z.n.top >= b.n.top - 10 && z.n.top - b.n.bottom < 120 && kotlin.math.abs(z.n.left - b.n.left) < w * 0.4 } else null
            // 檔案卡片：時間對齊整張卡片的底部（檔名、大小、說明文字中最低的）
            val cardBottom = if (b.t == T.FILE) maxOf(b.n.bottom, size?.n?.bottom ?: 0,
                items.filter { it.t == T.TEXT && CARD_LABEL.containsMatchIn(it.s) && it.n.top < b.n.bottom + 160 && it.n.top > b.n.top && kotlin.math.abs(it.n.left - b.n.left) < 260 }.maxOfOrNull { it.n.bottom } ?: 0) else b.n.bottom
            val tItem = nearestTime(b, times.filter { it !in used }, cardBottom)
            tItem?.let { used += it }
            val time = tItem?.s.orEmpty()
            out += when (b.t) {
                T.FILE -> {
                    size?.let { used += it }
                    files += b.n
                    ChatMessage(sender, b.s, time, MsgKind.FILE, b.s, size?.s?.replace(Regex("^檔案大小[:：]?\\s*"), "").orEmpty(), date, outgoing)
                }
                T.IMAGE -> ChatMessage(sender, "圖片", time, MsgKind.IMAGE, date = date, outgoing = outgoing)
                T.STICKER -> ChatMessage(sender, "貼圖", time, MsgKind.STICKER, date = date, outgoing = outgoing)
                T.VIDEO -> ChatMessage(sender, "影片", time, MsgKind.VIDEO, date = date, outgoing = outgoing)
                T.AUDIO -> ChatMessage(sender, "語音訊息", time, MsgKind.AUDIO, date = date, outgoing = outgoing)
                else -> ChatMessage(sender, b.s, time, MsgKind.TEXT, date = date, outgoing = outgoing)
            }
            used += b
        }
        return out
    }

    private val CARD_LABEL = Regex("^(?:有效期限|保存期限|期限|檔案|File|開啟|Open|儲存|Save|Expir)", RegexOption.IGNORE_CASE)

    private fun idHasAny(n: LineNode) = n.viewId.isNotEmpty() && id(n).let { it.contains("message") || it.contains("text") }

    /** 泡泡正上方 140px 內、左緣接近的名稱。 */
    private fun senderAbove(b: Item, senders: List<Item>): Item? = senders
        .filter { s -> s.n.bottom <= b.n.top + 6 && b.n.top - s.n.bottom < 140 && kotlin.math.abs(s.n.left - b.n.left) < 120 }
        .maxByOrNull { it.n.bottom }

    /** 時間通常在泡泡旁邊、底部對齊。 */
    private fun nearestTime(b: Item, times: List<Item>, bottom: Int = b.n.bottom): Item? = times
        .filter { t -> kotlin.math.abs(t.n.bottom - bottom) < 70 && (t.n.right <= b.n.left + 10 || t.n.left >= b.n.right - 10) }
        .minByOrNull { t -> kotlin.math.abs(t.n.bottom - bottom) * 4 + minOf(kotlin.math.abs(t.n.left - b.n.right), kotlin.math.abs(b.n.left - t.n.right)) }
}

/**
 * 多頁合併：頁面依「抓取順序」傳入（第 0 頁＝一開始看到的最新畫面，之後每頁更舊）。
 * 相鄰兩頁找最長的重疊（舊頁的結尾＝新頁的開頭），去掉重複後依時間先後（舊 → 新）串起來。
 */
object PageMerger {
    fun merge(pagesNewestFirst: List<ChatPage>): ChatPage {
        if (pagesNewestFirst.isEmpty()) return ChatPage("", emptyList())
        val title = pagesNewestFirst.map { it.title }.firstOrNull { it.isNotBlank() }.orEmpty()
        val chrono = pagesNewestFirst.reversed()
        val merged = ArrayList(chrono.first().messages)
        for (p in chrono.drop(1)) appendWithOverlap(merged, p.messages)
        return ChatPage(title, merged)
    }

    /** 回傳重疊數。沒有找到重疊時，只加入最近 40 則裡沒出現過的訊息（避免整頁重複）。 */
    fun appendWithOverlap(merged: MutableList<ChatMessage>, newer: List<ChatMessage>): Int {
        val k = overlap(merged, newer)
        if (k > 0) {
            // 重疊的部分保留資訊較完整的（例如有發訊人的那一份）
            for (i in 0 until k) {
                val idx = merged.size - k + i
                val a = merged[idx]; val b = newer[i]
                if (a.sender.isEmpty() && b.sender.isNotEmpty()) merged[idx] = a.copy(sender = b.sender)
                if (a.date.isEmpty() && b.date.isNotEmpty()) merged[idx] = merged[idx].copy(date = b.date)
            }
            merged.addAll(newer.drop(k)); return k
        }
        val recent = merged.takeLast(40)
        newer.filter { n -> recent.none { it.sameAs(n) } }.forEach { merged += it }
        return 0
    }

    fun overlap(older: List<ChatMessage>, newer: List<ChatMessage>): Int {
        val max = minOf(older.size, newer.size)
        for (k in max downTo 1) {
            var ok = true
            for (i in 0 until k) if (!older[older.size - k + i].sameAs(newer[i])) { ok = false; break }
            if (ok) return k
        }
        return 0
    }

    /** 兩頁內容完全相同＝已經捲到頂（或捲不動）。 */
    fun samePage(a: ChatPage, b: ChatPage) = a.messages.size == b.messages.size && a.messages.indices.all { a.messages[it].sameAs(b.messages[it]) }
}

/** 診斷匯出：把畫面結構轉成 JSON，預設遮罩所有文字內容（只留長度與格式提示）。 */
object LineDump {
    private val UI_WORDS = setOf("返回", "通話", "選單", "傳送", "更多", "搜尋", "相機", "照片", "圖片", "貼圖", "表情貼", "麥克風",
        "語音訊息", "記事本", "相簿", "Back", "Call", "Menu", "Send", "More", "Search", "Camera", "Photo", "Image", "Sticker")

    fun mask(s: String): String {
        val t = s.trim()
        if (t.isEmpty()) return ""
        if (LineText.TIME.matches(t)) return "[time]"
        if (LineText.SIZE.matches(t)) return "[size]"
        if (LineText.DATE.matches(t)) return "[date]"
        if (LineText.READ.matches(t)) return "[read]"
        LineText.FILE.matchEntire(t)?.let { m -> return "[text:${t.length - m.groupValues[1].length - 1}].${m.groupValues[1].lowercase()}" }
        return "[text:${t.length}]"
    }

    fun maskDesc(s: String): String = if (s.trim() in UI_WORDS) s.trim() else mask(s)

    fun toJson(n: LineNode, maskText: Boolean, depth: Int = 0): JSONObject = JSONObject().apply {
        put("class", n.className.substringAfterLast('.'))
        if (n.viewId.isNotEmpty()) put("id", n.viewId)
        if (n.text.isNotEmpty()) put("text", if (maskText) mask(n.text) else n.text)
        if (n.desc.isNotEmpty()) put("desc", if (maskText) maskDesc(n.desc) else n.desc)
        put("bounds", "[${n.left},${n.top}][${n.right},${n.bottom}]")
        val flags = listOfNotNull(if (n.clickable) "click" else null, if (n.editable) "edit" else null, if (n.scrollable) "scroll" else null)
        if (flags.isNotEmpty()) put("flags", flags.joinToString(","))
        if (n.children.isNotEmpty() && depth < 60) put("children", JSONArray().also { a -> n.children.forEach { a.put(toJson(it, maskText, depth + 1)) } })
    }

    fun dump(root: LineNode, maskText: Boolean, meta: Map<String, String> = emptyMap()): String = JSONObject().apply {
        put("format", "hongpu-toolbox/line-dump/1")
        put("masked", maskText)
        meta.forEach { (k, v) -> put(k, v) }
        put("root", toJson(root, maskText))
    }.toString(1)
}
