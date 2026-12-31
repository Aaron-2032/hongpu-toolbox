package com.hongpu.autosilent.features.scrollguard

/** IG 單一可見節點的版面訊號（只在記憶體比對介面標籤，不儲存訊息內容）。 */
data class IgNodeSignal(
    val viewId: String? = null,
    val className: String? = null,
    val selected: Boolean = false,
    val editable: Boolean = false,
    /** 節點是否位於畫面上方（判斷收件匣標題用）。 */
    val inTopArea: Boolean = false,
    val hint: String? = null,
    val uiLabel: String? = null,
)

object InstagramDirectLogic {
    /** 動態、個人頁等畫面上「通往私訊」的入口，出現不代表正在私訊。 */
    private val ENTRY_IDS = setOf(
        "direct_tab", "action_bar_inbox_button", "inbox_button", "direct_share_sheet",
        "direct_badge", "direct_tab_badge",
    )

    private val THREAD_IDS = setOf(
        "direct_thread_header", "direct_thread_toolbar", "direct_thread_content_below_action_bar",
        "direct_thread_lazy_column_host", "direct_thread_business_chat_action_bar",
        "row_thread_composer_edittext", "row_thread_composer_container",
        "row_thread_composer_textarea_container", "message_composer_reply_bar_container",
        "thread_message_list", "message_list", "direct_thread_fragment",
    )

    private val INBOX_IDS = setOf(
        "direct_inbox_recycler_view", "direct_inbox_action_bar", "inbox_refreshable_thread_list_recyclerview",
        "row_inbox_container", "direct_inbox_container", "direct_inbox_header",
        "inbox_thread_list", "direct_pending_inbox", "message_requests_header",
    )

    /** 從聊天室打開對方傳來的 Reels 時，畫面下方會有回覆該訊息的輸入列。 */
    private val SHARED_MEDIA_REPLY_IDS = setOf(
        "clips_sent_by", "reel_viewer_message_composer",
    )

    private val OTHER_TABS = setOf("feed_tab", "clips_tab", "search_tab", "profile_tab")
    private val FEED_MARKERS = setOf("reels_tray_container", "stories_tray", "main_feed")

    private val CHAT_HINTS = listOf(
        "message…", "message...", "send message…", "send message...", "send a message…",
        "send a message...", "傳送訊息…", "傳送訊息...", "傳送訊息", "發訊息…", "發訊息...",
        "发送消息…", "发送消息...", "发消息…", "写消息…",
    )

    private val SHARED_REPLY_PREFIXES = listOf(
        "reply to ", "回覆 ", "回复 ",
    )

    fun shortId(id: String?): String = id.orEmpty().substringAfter(":id/").lowercase()

    /** 動態頁上的私訊入口按鈕：不能讓動態被當成私訊而暫停。 */
    fun isEntryOnly(id: String): Boolean {
        val s = shortId(id)
        return s in ENTRY_IDS || s.startsWith("direct_share") || s.endsWith("_direct_button") ||
            s == "row_feed_button_direct" || s.contains("direct_badge") || s.contains("direct_tab")
    }

    private fun normalizeStructure(raw: String): String =
        raw.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase().replace('-', '_')

    fun isDirectStructure(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val id = if (raw.contains(":id/")) raw.substringAfter(":id/") else raw
        if (isEntryOnly(id)) return false
        val s = normalizeStructure(id)
        if (s in THREAD_IDS || s in INBOX_IDS || s in SHARED_MEDIA_REPLY_IDS) return true
        if (s.contains("direct_thread") || s.contains("direct_inbox") || s.contains("direct_message") ||
            s.contains("direct_pending") || s.contains("direct_chat") || s.contains("direct_composer") ||
            s.contains("direct_reply") || s.contains("direct_media") || s.contains("direct_xma") ||
            s.contains("msys_thread") || s.contains("row_thread_composer") || s.contains("row_inbox") ||
            s.contains("inbox_thread") || s.contains("inbox_refreshable") || s.contains("thread_message") ||
            s.contains("message_request") || s.contains("pending_inbox")) return true
        if (raw.contains(".direct.") || raw.startsWith("com.instagram.direct")) return true
        return false
    }

    fun isChatComposerHint(hint: String?): Boolean {
        val h = hint?.trim()?.lowercase() ?: return false
        if (h.isEmpty()) return false
        if (h == "message…" || h == "message..." || h == "message") return true
        return CHAT_HINTS.any { h == it } ||
            (SHARED_REPLY_PREFIXES.any { h.startsWith(it) } && (h.endsWith("…") || h.endsWith("...")))
    }

    /** 綜合判斷：傳入的 nodes 應只包含目前畫面上看得到的 IG 節點。 */
    fun detect(nodes: List<IgNodeSignal>, windowTitle: String? = null, className: String? = null): Boolean {
        val ids = nodes.map { shortId(it.viewId) }
        val selectedOtherTab = nodes.any { it.selected && shortId(it.viewId) in OTHER_TABS }
        val selectedDirectTab = nodes.any { it.selected && shortId(it.viewId) == "direct_tab" }

        // 聊天室本身的結構：即使底下分頁列仍顯示其他分頁，也以聊天室為準
        val threadVisible = nodes.any { n ->
            val s = shortId(n.viewId)
            s in THREAD_IDS || isDirectStructure(n.viewId) && (
                s.contains("thread") || s.contains("direct_chat") || s.contains("direct_message") ||
                    s.contains("direct_composer") || s.contains("composer")
                )
        } || nodes.any { n ->
            val c = n.className
            c != null && c.contains(".direct.") && isDirectStructure(c)
        }
        if (threadVisible) return true

        // 聊天室輸入框（不必聚焦、不必開鍵盤）
        if (nodes.any { it.editable && isChatComposerHint(it.hint) }) {
            // 限時動態也有「傳送訊息」回覆列；若目前是限時動態且不是從私訊開啟，維持原本規則以外的判斷
            val story = ids.any { it == "reel_viewer_root" || it == "reel_viewer_media_container" || it == "story_viewer" || it.startsWith("story_viewer") }
            val shared = ids.any { it in SHARED_MEDIA_REPLY_IDS || it == "sender_username_or_fullname" }
            if (!story || shared) return true
        }

        if (ids.any { it in SHARED_MEDIA_REPLY_IDS }) return true

        if (selectedDirectTab) return true

        // 明確停在首頁／Reels／搜尋／個人頁時，殘留的收件匣節點不算
        val inboxVisible = nodes.any { isDirectStructure(it.viewId) }
        if (selectedOtherTab) return false

        if (inboxVisible) return true

        val title = windowTitle?.trim()?.lowercase().orEmpty()
        if (title in setOf("direct", "messages", "message requests", "訊息", "私訊", "直接訊息", "訊息要求", "消息")) return true

        // 收件匣標題與收件匣特徵組合（Compose 畫面可能沒有固定 view id）
        val labels = nodes.mapNotNull { it.uiLabel?.trim()?.lowercase() }
        val topLabels = nodes.filter { it.inTopArea }.mapNotNull { it.uiLabel?.trim()?.lowercase() }
        val topMessages = topLabels.any { it in setOf("messages", "訊息", "私訊", "消息", "message requests", "訊息要求") }
        val inboxDetails = labels.any {
            it in setOf(
                "requests", "message requests", "new message", "your note", "primary", "general",
                "要求", "訊息要求", "新訊息", "新增訊息", "你的紙條", "主要", "一般", "消息请求", "新消息",
            )
        }
        if (topMessages && inboxDetails) return true

        // 舊版 IG 若整個畫面只有收件匣標題...需要至少兩個收件匣特徵
        val hasInboxCombo =
            labels.any { it in setOf("your note", "你的紙條", "你的便条") } &&
            labels.any { it in setOf("requests", "message requests", "要求", "訊息要求") }
        if (hasInboxCombo && ids.none { it in FEED_MARKERS }) return true

        // 沒有任何版面資訊時，才參考視窗類別名（新版 IG 大多是同一個 MainActivity）
        if (nodes.none { !it.viewId.isNullOrBlank() } && isDirectStructure(className)) return true

        return false
    }

    /** 只收集需要用來判斷的短介面標籤；其他文字（包含訊息內容）一律丟棄。 */
    fun relevantLabel(text: CharSequence?): String? {
        val t = text?.toString()?.trim() ?: return null
        if (t.isEmpty() || t.length > 32) return null
        val l = t.lowercase()
        return if (l in RELEVANT_LABELS) l else null
    }

    private val RELEVANT_LABELS = setOf(
        "messages", "訊息", "私訊", "消息", "message requests", "訊息要求",
        "requests", "new message", "your note", "primary", "general",
        "要求", "新訊息", "新增訊息", "你的紙條", "主要", "一般", "消息请求", "新消息", "你的便条",
    )
}
