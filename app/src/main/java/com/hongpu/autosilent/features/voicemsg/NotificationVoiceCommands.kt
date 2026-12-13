package com.hongpu.autosilent.features.voicemsg

import com.hongpu.autosilent.features.spotify.StopWord

/**
 * 騎車語音讀訊與回覆：指令解析（純邏輯、可單元測試）。
 * 規則刻意保守：一定要同時有「訊息」這類名詞＋「剛才／誰／什麼／讀…」這類查詢字，
 * 或明確的「回覆／回他／幫我回」，才會攔截；單獨說「訊息」「回覆」「回到過去」仍交給 Spotify 搜歌。
 */
sealed class NotifCommand {
    data class ReadMessages(val appFilter: String? = null, val count: Int = 1, val senderQuery: String? = null) : NotifCommand()
    /**
     * [senderCandidate]：「回覆小明 我到門口了」這種有空格的說法，第一段可能是人名（執行時再跟近期通知的發訊人比對）。
     */
    data class ReplyMessage(val appFilter: String? = null, val senderQuery: String? = null, val replyText: String,
                            val senderCandidate: String? = null, val explicitTarget: Boolean = false) : NotifCommand()
}

/** 支援的 App：代號、顯示名稱、套件、口語別名。 */
enum class NotifApp(val key: String, val label: String, val packages: List<String>, val aliases: List<String>, val defaultOn: Boolean, val spoken: String) {
    IG("ig", "IG", listOf("com.instagram.android"), listOf("instagram", "ig", "哀居", "唉居", "愛居", "i g"), true, "IG、Instagram、哀居"),
    LINE("line", "LINE", listOf("jp.naver.line.android"), listOf("line", "賴", "萊恩"), true, "LINE、賴"),
    MESSENGER("messenger", "Messenger", listOf("com.facebook.orca"), listOf("messenger", "臉書訊息", "臉書", "facebook", "fb"), true, "Messenger、FB、臉書訊息"),
    THREADS("threads", "Threads", listOf("com.instagram.barcelona"), listOf("threads", "脆"), false, "Threads、脆"),
    GMAIL("gmail", "Gmail", listOf("com.google.android.gm"), listOf("gmail", "信箱", "郵件", "電子郵件", "email", "e-mail"), false, "Gmail、信箱、郵件"),
    SMS("sms", "簡訊", listOf("com.samsung.android.messaging", "com.google.android.apps.messaging"), listOf("簡訊", "sms"), false, "簡訊、SMS");

    companion object {
        fun ofKey(k: String?) = values().firstOrNull { it.key == k }
        fun ofPackage(p: String?) = values().firstOrNull { p != null && p in it.packages }
    }
}

object NotificationVoiceCommands {
    private val PUNCT = Regex("[，。！？、,.!?「」『』\"“”'‘’～~：:；;…]")
    private val POLITE = Regex("^(?:可以|能不能|麻煩|請|拜託|嘿|欸|那個)?\\s*(?:幫我|替我|給我)?\\s*")
    private val LEAD = Regex("^(?:可以|能不能|麻煩|請|拜託|嘿|欸|那個)\\s*")
    private val TAIL = Regex("(?:吧|啦|喔|哦|囉|呢|嗎|好了|謝謝|一下)+$")

    private const val NOUN = "(?:訊息|簡訊|郵件|信件|新信|私訊|留言|message|messages|msg)"
    private val CUE = Regex("最後|剛才|剛剛|剛|最近|最新|新的|新|誰|什麼|甚麼|啥|有沒有|有無|未讀|幾則|多少|讀|唸|念|看|查|報|播報|聽一下|講")
    private val READ_PREFIX = Regex("^(?:幫我)?(?:讀|唸|念|看|查|播報|報|聽)(?:一下)?")
    private val NOT_READ = Regex("^(?:播放|播|放|馬上|立刻|現在|直接|下一首|加入|排隊|待播|換成|換|切|改播|我要聽|我想聽|想聽)")

    private val NUM = mapOf('一' to 1, '兩' to 2, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '1' to 1, '2' to 2, '3' to 3, '4' to 4, '5' to 5,
        '六' to 6, '七' to 7, '八' to 8, '九' to 9, '十' to 10)

    fun normalize(raw: String) = StopWord.strip(raw).replace(PUNCT, " ").replace('\u3000', ' ').replace(Regex("\\s+"), " ").trim()

    /** 找 App 別名；回傳（app key, 拿掉別名後的字串）。英文別名要是獨立單字（避免 online → line）。 */
    fun extractApp(s: String): Pair<String?, String> {
        val lower = s.lowercase()
        var best: Pair<NotifApp, IntRange>? = null
        for (app in NotifApp.values()) for (a in app.aliases.sortedByDescending { it.length }) {
            val latin = a.any { it in 'a'..'z' }
            val re = if (latin) Regex("(?<![a-z])" + Regex.escape(a) + "(?![a-z])") else Regex(Regex.escape(a))
            val m = re.find(lower) ?: continue
            if (best == null || m.range.first < best.second.first || (m.range.first == best.second.first && m.range.last > best.second.last)) best = app to m.range
        }
        val b = best ?: return null to s
        return b.first.key to (s.substring(0, b.second.first) + " " + s.substring(b.second.last + 1)).replace(Regex("\\s+"), " ").trim()
    }

    private fun compact(s: String) = s.replace(" ", "")

    fun parse(raw: String): NotifCommand? {
        val n = normalize(raw)
        if (n.isEmpty()) return null
        val s = n.replace(POLITE, "").trim().ifEmpty { n }
        // 「幫我回 馬上到」：回覆要保留「幫我」再判斷
        parseReply(n.replace(LEAD, "").trim())?.let { return it }
        return parseRead(s)
    }

    // ---------- 讀訊息 ----------

    private val COUNT = Regex("(?:最近|最新|前)?([一兩二三四五12345])\\s*(?:則|封|個|條)")
    private val ALL = Regex("全部|所有|未讀")
    private val SENDER_SAID = Regex("^(?:剛才|剛剛|剛|最近|今天)?\\s*(?:在\\s*)?(.+?)\\s*(?:有沒有)?(?:傳了|傳來|傳|發了|發|寫了|說了|講了|回了)\\s*(?:什麼|甚麼|啥|些什麼|哪些)?\\s*(?:" + NOUN + ")?\\s*(?:嗎)?$", RegexOption.IGNORE_CASE)
    private val SENDER_OF = Regex("^(?:剛才|剛剛|剛|最近)?\\s*(.+?)\\s*(?:傳來的|傳的|發的|寄的|的)\\s*(?:新)?\\s*" + NOUN, RegexOption.IGNORE_CASE)
    private val GENERIC = Regex("^(?:剛才|剛剛|剛|最近|最新|新|誰|有|有什麼|有沒有|什麼|我|你|他|她|它|今天|未讀|全部|所有|一則|[一兩二三四五12345]則|最近[一兩二三四五12345]則|最新[一兩二三四五12345]則|那則|這則|讀|唸|念|看|查)*$")

    private fun parseRead(s0: String): NotifCommand.ReadMessages? {
        val s = s0.replace(TAIL, "").trim()
        if (NOT_READ.containsMatchIn(compact(s))) return null
        val (app, rest0) = extractApp(s)
        val rest = compact(rest0).replace(TAIL, "")
        val hasNoun = Regex(NOUN, RegexOption.IGNORE_CASE).containsMatchIn(rest) || (app != null && CUE.containsMatchIn(rest))
        // 「剛才小明傳了什麼」：沒有「訊息」也算（但一定要有「傳／發／說」＋「什麼」或時間詞）
        val saidMatch = SENDER_SAID.find(rest)
        val saidOk = saidMatch != null && (rest.contains("什麼") || rest.contains("甚麼") || rest.contains("啥") || rest.contains("哪些") ||
            Regex("^(?:剛才|剛剛|剛)").containsMatchIn(rest)) && !rest.startsWith("回")
        if (!hasNoun && !saidOk) return null
        if (hasNoun && !CUE.containsMatchIn(rest) && app == null) return null
        if (hasNoun && !CUE.containsMatchIn(rest) && app != null && Regex(NOUN).containsMatchIn(rest).not() && rest0.isNotBlank()) return null
        val count = when {
            COUNT.find(rest) != null -> NUM[COUNT.find(rest)!!.groupValues[1][0]] ?: 1
            ALL.containsMatchIn(rest) -> 5
            else -> 1
        }.coerceIn(1, 5)
        val sender = senderOf(rest, saidMatch)
        return NotifCommand.ReadMessages(app, count, sender)
    }

    private fun senderOf(rest: String, said: MatchResult?): String? {
        val cleaned = rest.replace(READ_PREFIX, "").replace(Regex("^(?:剛才|剛剛|剛|最近)"), "")
        val cand = (SENDER_OF.find(cleaned)?.groupValues?.get(1) ?: said?.groupValues?.get(1))?.trim().orEmpty()
            .replace(Regex("^(?:剛才|剛剛|剛|最近|在)"), "").replace(Regex("(?:有沒有|有)$"), "").trim()
        if (cand.isEmpty() || cand.length > 12 || GENERIC.matches(cand) || cand.contains("誰") || cand.contains("什麼")) return null
        return cand
    }

    // ---------- 回覆 ----------

    private val REPLY_STRONG = Regex("^(?:幫我|替我)?(?:回覆|回復)")
    private val REPLY_HELP = Regex("^(?:幫我|替我)回(?!家|到|去|來|憶|頭|應)")
    private val REPLY_SHORT = Regex("^回(?=\\s*(?:他|她|它|對方|剛才|剛剛|給|一下|訊息|簡訊))")
    private val TARGET_PRONOUN = Regex("^(?:給)?\\s*(?:他|她|它|對方|一下)\\s*")
    private val TARGET_RECENT = Regex("^(?:剛才|剛剛|剛)?\\s*(?:的)?\\s*(?:那則|那個|這則|那封|最新的|最新)?\\s*(?:" + NOUN + ")\\s*", RegexOption.IGNORE_CASE)
    private val TARGET_RECENT2 = Regex("^(?:剛才|剛剛)\\s*(?:的|那則|那個)?\\s*", RegexOption.IGNORE_CASE)
    private val SAY = Regex("^(?:說|講|回說|跟他說|跟她說|告訴他|告訴她)\\s*")

    private fun parseReply(s: String): NotifCommand.ReplyMessage? {
        var rest: String
        var explicit = false
        val strong = REPLY_STRONG.find(s) ?: REPLY_HELP.find(s)
        if (strong != null) rest = s.substring(strong.range.last + 1)
        else {
            // 「回 IG …」「回 LINE …」：回＋App 名稱
            val m = Regex("^回\\s*").find(s) ?: return null
            val after = s.substring(m.range.last + 1)
            val (app, _) = extractApp(after)
            if (REPLY_SHORT.find(s) == null && (app == null || !startsWithAlias(after))) return null
            rest = after
        }
        rest = rest.trim()
        var app: String? = null
        // 目標描述（可多段）：給、他、剛才的、IG、的、訊息
        var changed = true
        while (changed && rest.isNotEmpty()) {
            changed = false
            TARGET_PRONOUN.find(rest)?.let { rest = rest.substring(it.range.last + 1).trimStart(); explicit = true; changed = true }
            if (startsWithAlias(rest)) { val (a, r) = extractAppAtStart(rest); if (a != null) { app = a; rest = r; explicit = true; changed = true } }
            Regex("^(?:給|的|上的|上)\\s*").find(rest)?.let { if (it.value.isNotBlank()) { rest = rest.substring(it.range.last + 1).trimStart(); changed = true } }
            TARGET_RECENT.find(rest)?.let { if (it.value.isNotBlank()) { rest = rest.substring(it.range.last + 1).trimStart(); explicit = true; changed = true } }
            TARGET_RECENT2.find(rest)?.let { if (it.value.isNotBlank()) { rest = rest.substring(it.range.last + 1).trimStart(); explicit = true; changed = true } }
        }
        rest = rest.replace(SAY, "").trim()
        // 「回覆小明 我到門口了」：第一段（有空格分開）可能是人名
        var candidate: String? = null
        val sp = rest.indexOf(' ')
        if (sp in 1..10 && sp < rest.length - 1) {
            val first = rest.substring(0, sp)
            if (!Regex("^(?:我|你|好|收到|ok|OK|馬上|等|謝|沒|可以|對|不|是|在)").containsMatchIn(first)) candidate = first
        }
        if (rest.isBlank() && !explicit && strong?.value?.contains("幫我") != true) return null // 單獨「回覆」：可能是歌名
        return NotifCommand.ReplyMessage(app, null, rest.trim(), candidate, explicit)
    }

    private fun startsWithAlias(s: String): Boolean = extractAppAtStart(s).first != null

    private fun extractAppAtStart(s: String): Pair<String?, String> {
        val lower = s.lowercase()
        for (app in NotifApp.values()) for (a in app.aliases.sortedByDescending { it.length }) {
            if (!lower.startsWith(a)) continue
            val latin = a.any { it in 'a'..'z' }
            if (latin && lower.length > a.length && lower[a.length] in 'a'..'z') continue
            return app.key to s.substring(a.length).trimStart()
        }
        return null to s
    }
}

/** 兩段確認：只有明確肯定才送出；否定、聽不清楚、超時一律取消。 */
object ConfirmReply {
    enum class Decision { SEND, CANCEL }

    private val NO = Regex("取消|不要|算了|不傳|不送|不用|不對|重來|錯了|別送|先不|cancel|(?<![a-z])no(?![a-z])|nope|stop", RegexOption.IGNORE_CASE)
    private val YES_EXACT = setOf("送出", "確認", "確定", "發送", "傳送", "傳出去", "送", "傳", "好", "好的", "好啊", "可以", "對", "對的", "沒錯", "是",
        "ok", "okay", "o k", "send", "yes", "yeah", "yep", "歐克", "沒問題", "確認送出", "確定送出", "送出去", "幫我送出", "好送出", "對送出", "ok送出")
    private val YES_STRONG = Regex("^(?:請|幫我)?(?:送出|確認|確定|發送|傳送|傳出去)")

    fun parse(raw: String?): Decision {
        val s = (raw ?: "").lowercase().replace(Regex("[\\s，。！？、,.!?~～]"), "").replace(Regex("(?:吧|啦|喔|哦|囉|了|呀|啊)+$"), "")
        if (s.isEmpty()) return Decision.CANCEL
        if (NO.containsMatchIn(s)) return Decision.CANCEL
        if (s in YES_EXACT.map { it.replace(" ", "") }) return Decision.SEND
        if (YES_STRONG.containsMatchIn(s) && s.length <= 8) return Decision.SEND
        return Decision.CANCEL
    }

    /** N-best：任何候選有否定 → 取消；第一個候選明確肯定才送出。 */
    fun parseCandidates(cands: List<String>): Decision {
        val c = cands.map { it.trim() }.filter { it.isNotEmpty() }
        if (c.isEmpty()) return Decision.CANCEL
        if (c.any { NO.containsMatchIn(it.lowercase()) }) return Decision.CANCEL
        return parse(c.first())
    }
}
