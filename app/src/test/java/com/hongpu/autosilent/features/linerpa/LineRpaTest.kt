package com.hongpu.autosilent.features.linerpa

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.TimeZone

private const val P = "jp.naver.line.android:id/"
private fun tv(text: String, l: Int, t: Int, r: Int, b: Int, id: String = "", desc: String = "", cls: String = "android.widget.TextView",
               editable: Boolean = false, clickable: Boolean = false) =
    LineNode(cls, if (id.isEmpty()) "" else P + id, text, desc, l, t, r, b, clickable, editable)
private fun img(desc: String, l: Int, t: Int, r: Int, b: Int, id: String = "") =
    LineNode("android.widget.ImageView", if (id.isEmpty()) "" else P + id, "", desc, l, t, r, b)

/** 模擬 LINE 群組聊天室（1080x2340），沒有 view id 的最難情況。 */
object Fixture {
    fun chatRoot(withIds: Boolean = false): LineNode {
        fun i(x: String) = if (withIds) x else ""
        val list = LineNode("androidx.recyclerview.widget.RecyclerView", i(P + "chat_ui_message_list").removePrefix(P).let { if (withIds) P + it else "" },
            left = 0, top = 200, right = 1080, bottom = 2100, scrollable = true, children = listOf(
                tv("今天", 480, 220, 600, 260, i("chat_ui_row_date")),
                tv("王小明", 170, 300, 400, 340, i("chat_ui_row_sender")),
                tv("請報價 A 型鋼架 20 組", 170, 350, 700, 430, i("chat_ui_message_text")),
                tv("上午 10:25", 710, 390, 850, 430, i("chat_ui_row_timestamp")),
                tv("交期要下週五前", 170, 450, 650, 520, i("chat_ui_message_text")),
                tv("上午 10:26", 660, 480, 800, 520, i("chat_ui_row_timestamp")),
                tv("明光_標單_1213.xlsx", 190, 560, 700, 610, i("chat_ui_file_name")),
                tv("52.3 KB", 190, 615, 400, 650, i("chat_ui_file_size")),
                tv("有效期限：2027/01/12", 190, 655, 600, 690),
                tv("上午 10:27", 710, 650, 850, 690, i("chat_ui_row_timestamp")),
                img("圖片", 170, 720, 600, 1000, i("chat_ui_image")),
                tv("上午 10:28", 610, 960, 750, 1000, i("chat_ui_row_timestamp")),
                tv("已讀 3", 450, 1040, 590, 1075),
                tv("收到，今天回覆您", 600, 1050, 1040, 1120, i("chat_ui_message_text")),
                tv("上午 10:30", 450, 1080, 590, 1120, i("chat_ui_row_timestamp")),
                tv("以下為尚未閱讀的訊息", 300, 1150, 780, 1190),
                tv("李採購", 170, 1220, 400, 1260, i("chat_ui_row_sender")),
                tv("數量改 25 組", 170, 1270, 560, 1340, i("chat_ui_message_text")),
                tv("上午 10:40", 570, 1300, 710, 1340, i("chat_ui_row_timestamp")),
                img("貼圖", 170, 1360, 450, 1600, i("chat_ui_sticker")),
            ))
        return LineNode("android.widget.FrameLayout", left = 0, top = 0, right = 1080, bottom = 2340, children = listOf(
            img("返回", 20, 90, 120, 150).copy(clickable = true),
            tv("明光科技 採購群 (5)", 200, 90, 800, 150, i("header_title")),
            img("通話", 860, 90, 960, 150).copy(clickable = true),
            img("選單", 970, 90, 1060, 150).copy(clickable = true),
            list,
            tv("", 150, 2150, 900, 2250, desc = "", cls = "android.widget.EditText", editable = true).copy(text = "輸入訊息"),
            img("傳送", 920, 2150, 1060, 2250).copy(clickable = true),
            img("貼圖", 20, 2150, 130, 2250).copy(clickable = true),
        ))
    }

    val expected = listOf(
        ChatMessage("王小明", "請報價 A 型鋼架 20 組", "上午 10:25", MsgKind.TEXT, date = "今天"),
        ChatMessage("王小明", "交期要下週五前", "上午 10:26", MsgKind.TEXT, date = "今天"),
        ChatMessage("王小明", "明光_標單_1213.xlsx", "上午 10:27", MsgKind.FILE, "明光_標單_1213.xlsx", "52.3 KB", "今天"),
        ChatMessage("王小明", "圖片", "上午 10:28", MsgKind.IMAGE, date = "今天"),
        ChatMessage("我", "收到，今天回覆您", "上午 10:30", MsgKind.TEXT, date = "今天", outgoing = true),
        ChatMessage("李採購", "數量改 25 組", "上午 10:40", MsgKind.TEXT, date = "今天"),
        ChatMessage("李採購", "貼圖", "", MsgKind.STICKER, date = "今天"),
    )
}

class LineTreeParserTest {
    @Test fun parsesGroupChatWithoutIds() {
        val p = LineTreeParser.parse(Fixture.chatRoot(false), 1080, 2340)
        assertEquals("明光科技 採購群", p.title)
        assertEquals(Fixture.expected, p.messages)
    }

    @Test fun parsesGroupChatWithIds() {
        val p = LineTreeParser.parse(Fixture.chatRoot(true), 1080, 2340)
        assertEquals("明光科技 採購群", p.title)
        assertEquals(Fixture.expected, p.messages)
    }

    @Test fun filtersUiNoise() {
        val texts = LineTreeParser.parse(Fixture.chatRoot(), 1080, 2340).messages.map { it.text }
        for (n in listOf("輸入訊息", "傳送", "返回", "通話", "選單", "已讀 3", "以下為尚未閱讀的訊息", "有效期限：2027/01/12", "52.3 KB", "上午 10:25", "今天"))
            assertFalse(n, n in texts)
    }

    @Test fun oneToOneChatUsesTitleAsSender() {
        val root = LineNode(left = 0, top = 0, right = 1080, bottom = 2340, children = listOf(
            tv("陳經理", 200, 90, 700, 150),
            tv("標單我晚點傳", 170, 400, 600, 470), tv("14:30", 610, 430, 700, 470),
            tv("好的謝謝", 700, 520, 1040, 590), tv("14:31", 600, 550, 690, 590),
            tv("Q1報價.pdf", 170, 650, 600, 700), tv("1.2 MB", 170, 705, 400, 740), tv("14:35", 610, 700, 700, 740),
            LineNode("android.widget.EditText", text = "Aa", left = 150, top = 2150, right = 900, bottom = 2250, editable = true),
        ))
        val p = LineTreeParser.parse(root, 1080, 2340)
        assertEquals("陳經理", p.title)
        assertEquals(listOf(
            ChatMessage("陳經理", "標單我晚點傳", "14:30"),
            ChatMessage("我", "好的謝謝", "14:31", outgoing = true),
            ChatMessage("陳經理", "Q1報價.pdf", "14:35", MsgKind.FILE, "Q1報價.pdf", "1.2 MB"),
        ), p.messages)
    }

    @Test fun textPatterns() {
        for (t in listOf("上午 10:25", "下午2:05", "14:30", "10:25 AM", "PM 3:07")) assertTrue(t, LineText.TIME.matches(t))
        for (t in listOf("1430", "10:25:33", "報價 10:25")) assertFalse(t, LineText.TIME.matches(t))
        for (t in listOf("a.xlsx", "標單.XLS", "報價單 v2.pdf", "spec.docx", "list.csv")) assertTrue(t, LineText.FILE.matches(t))
        assertFalse(LineText.FILE.matches("請看 xlsx"))
        for (t in listOf("52.3 KB", "1.2 MB", "900 B", "檔案大小：3 MB")) assertTrue(t, LineText.SIZE.matches(t))
        for (t in listOf("今天", "昨天", "12/13(日)", "2026.12.13 星期日", "12月13日（日）")) assertTrue(t, LineText.DATE.matches(t))
        assertFalse(LineText.DATE.matches("今天下午出貨"))
    }
}

class PageMergerTest {
    private val m = Fixture.expected
    private fun page(vararg i: Int) = ChatPage("明光科技 採購群", i.map { m[it] })

    @Test fun mergesOverlappingPagesOldestFirst() {
        // 第 0 頁＝最新畫面，往上捲動後是較舊的內容
        val merged = PageMerger.merge(listOf(page(3, 4, 5, 6), page(1, 2, 3, 4), page(0, 1, 2)))
        assertEquals(m, merged.messages)
        assertEquals("明光科技 採購群", merged.title)
    }

    @Test fun overlapFillsMissingSender() {
        val newer = ChatPage("x", listOf(m[2].copy(sender = ""), m[3]))
        val older = ChatPage("x", listOf(m[0], m[1], m[2]))
        val merged = PageMerger.merge(listOf(newer, older))
        assertEquals(listOf(m[0], m[1], m[2], m[3]), merged.messages)
    }

    @Test fun noOverlapSkipsDuplicatesOnly() {
        val merged = PageMerger.merge(listOf(page(5, 6), page(0, 1)))
        assertEquals(listOf(m[0], m[1], m[5], m[6]), merged.messages)
    }

    @Test fun repeatedMessagesAreKeptWhenGenuine() {
        val ok = ChatMessage("我", "好", "10:00", outgoing = true)
        val ok2 = ChatMessage("我", "好", "10:05", outgoing = true)
        val merged = PageMerger.merge(listOf(ChatPage("x", listOf(ok, ok2)), ChatPage("x", listOf(m[0], ok))))
        assertEquals(listOf(m[0], ok, ok2), merged.messages)
    }

    @Test fun samePageDetectsTop() {
        assertTrue(PageMerger.samePage(page(0, 1), page(0, 1)))
        assertFalse(PageMerger.samePage(page(0, 1), page(1, 2)))
        assertEquals(0, PageMerger.merge(emptyList()).messages.size)
    }
}

class LineDumpTest {
    @Test fun masksSensitiveText() {
        assertEquals("[text:12]", LineDump.mask("請報價 A 型鋼架 20"))
        assertEquals("[time]", LineDump.mask("上午 10:25"))
        assertEquals("[size]", LineDump.mask("52.3 KB"))
        assertEquals("[date]", LineDump.mask("今天"))
        assertEquals("[text:10].xlsx", LineDump.mask("明光_標單_1213.xlsx"))
        assertEquals("[text:4]", LineDump.mask("0912"))
        assertEquals("返回", LineDump.maskDesc("返回"))
        assertEquals("[text:6]", LineDump.maskDesc("王小明的大頭"))
    }

    @Test fun dumpKeepsStructureButHidesContent() {
        val s = LineDump.dump(Fixture.chatRoot(withIds = true), maskText = true, meta = mapOf("screen" to "1080x2340"))
        val o = JSONObject(s)
        assertTrue(o.getBoolean("masked"))
        assertEquals("1080x2340", o.getString("screen"))
        assertTrue(s.contains("jp.naver.line.android:id/chat_ui_message_text"))
        assertTrue(s.contains("[0,0][1080,2340]"))
        assertTrue(s.contains("RecyclerView"))
        for (secret in listOf("王小明", "明光", "鋼架", "李採購", "25 組", "2027")) assertFalse(secret, s.contains(secret))
        val plain = LineDump.dump(Fixture.chatRoot(), maskText = false)
        assertTrue(plain.contains("王小明"))
    }
}

class LineNotifTest {
    private fun parse(conv: String?, title: String?, text: String?, sub: String? = null, msgs: List<LineNotif.Raw> = emptyList(),
                      pkg: String = LineNotif.LINE_PKG, summary: Boolean = false) =
        LineNotif.parse(pkg, conv, title, text, sub, msgs, 1_700_000_000_000, summary)

    @Test fun oneToOneAndGroup() {
        val a = parse(null, "陳經理", "標單我晚點傳")!!
        assertEquals("陳經理", a.chat); assertEquals(listOf(LineNotif.Item("陳經理", "標單我晚點傳", 1_700_000_000_000)), a.messages)
        val g = parse("明光科技 採購群", "明光科技 採購群", null, msgs = listOf(
            LineNotif.Raw("王小明", "請報價", 1), LineNotif.Raw("李採購", "數量 25", 2), LineNotif.Raw("李採購", " ", 3)))!!
        assertEquals("明光科技 採購群", g.chat)
        assertEquals(listOf("王小明" to "請報價", "李採購" to "數量 25"), g.messages.map { it.sender to it.text })
        val g2 = parse("採購群 (12)", "x", "王小明: 交期下週")!!
        assertEquals("採購群", g2.chat); assertEquals("王小明", g2.messages[0].sender); assertEquals("交期下週", g2.messages[0].text)
    }

    @Test fun ignoresOtherAppsSummariesAndSystemText() {
        assertNull(parse(null, "陳經理", "hi", pkg = "com.whatsapp"))
        assertNull(parse(null, "陳經理", "hi", summary = true))
        assertNull(parse(null, "LINE", "3則新訊息"))
        assertNull(parse(null, null, "hi"))
    }

    @Test fun whitelist() {
        val k = ChatWhitelist.parse(" 明光, 採購，  ,鼎新、ABC ;明光")
        assertEquals(listOf("明光", "採購", "鼎新", "ABC"), k)
        assertTrue(ChatWhitelist.matches("明光科技 採購群", k))
        assertTrue(ChatWhitelist.matches("abc 工程", k))
        assertFalse(ChatWhitelist.matches("家人群組", k))
        assertTrue(ChatWhitelist.matches("家人群組", ChatWhitelist.parse("")))
        assertTrue(ChatWhitelist.matches("明 光科技", listOf("明光")))
    }

    @Test fun dedupeRepeatedNotificationUpdates() {
        val d = NotifDedupe(capacity = 3)
        val p1 = parse("群", "群", null, msgs = listOf(LineNotif.Raw("A", "1", 1000)))!!
        val p2 = parse("群", "群", null, msgs = listOf(LineNotif.Raw("A", "1", 1000), LineNotif.Raw("B", "2", 2000)))!!
        assertEquals(1, d.fresh(p1).size)
        assertEquals(listOf("2"), d.fresh(p2).map { it.text })
        assertEquals(0, d.fresh(p2).size)
        // 同內容、不同時間＝新訊息
        assertEquals(1, d.fresh(parse("群", "群", null, msgs = listOf(LineNotif.Raw("A", "1", 9000)))!!).size)
        // 容量上限
        d.fresh(parse("群", "群", null, msgs = listOf(LineNotif.Raw("C", "x", 1), LineNotif.Raw("C", "y", 2)))!!)
        assertEquals(3, d.snapshot().size)
        val restored = NotifDedupe(10, d.snapshot())
        assertEquals(0, restored.fresh(parse("群", "群", null, msgs = listOf(LineNotif.Raw("C", "y", 2)))!!).size)
    }

    @Test fun kinds() {
        assertEquals(MsgKind.IMAGE, LineNotif.kindOf("王小明傳送了圖片"))
        assertEquals(MsgKind.FILE, LineNotif.kindOf("傳送了檔案"))
        assertEquals(MsgKind.STICKER, LineNotif.kindOf("傳送了貼圖"))
        assertEquals(MsgKind.TEXT, LineNotif.kindOf("請報價"))
    }
}

class LineCasesTest {
    private val tz = TimeZone.getTimeZone("Asia/Taipei")
    private fun case(id: String, t: Long, chat: String = "明光", src: CaseSource = CaseSource.RPA) =
        LineCase(id, chat, src, t, t, Fixture.expected.take(2))

    @Test fun jsonRoundTrip() {
        val c = LineCase("a1", "明光科技", CaseSource.RPA, 1000, 2000, Fixture.expected, "備註",
            listOf(Attachment("標單.xlsx", "/data/x/標單.xlsx", "application/vnd.ms-excel", 1234, 5)), UploadState.FAILED, 0, "伺服器回應 500", 3)
        val back = CaseList.parse(CaseList.toJson(listOf(c)))
        assertEquals(listOf(c), back)
        assertEquals(emptyList<LineCase>(), CaseList.parse("not json"))
        assertEquals(emptyList<LineCase>(), CaseList.parse(null))
    }

    @Test fun keepsLatest100() {
        var list = emptyList<LineCase>()
        val dropped = ArrayList<LineCase>()
        for (i in 1..105) { val (n, d) = CaseList.upsert(list, case("c$i", i.toLong())); list = n; dropped += d }
        assertEquals(100, list.size)
        assertEquals("c105", list.first().id)
        assertEquals((1..5).map { "c$it" }, dropped.map { it.id }.sorted().sortedBy { it.removePrefix("c").toInt() })
        val (moved, _) = CaseList.upsert(list, list.last().copy(chat = "更新"))
        assertEquals("更新", moved.first().chat); assertEquals(100, moved.size)
    }

    @Test fun attachToRecentCase() {
        val now = 10_000_000L
        val list = listOf(case("new", now - 60_000, "陳經理"), case("old", now - 3_600_000, "明光"))
        assertEquals("new", CaseList.recentFor(list, now)?.id)
        assertEquals("new", CaseList.recentFor(list, now, chat = "不存在")?.id)
        assertNull(CaseList.recentFor(list, now + 3_600_000))
        val n = listOf(case("n1", now - 1000, "明光", CaseSource.NOTIFICATION), case("r1", now - 500, "明光"))
        assertEquals("n1", CaseList.notificationCaseFor(n, "明光", now)?.id)
        assertNull(CaseList.notificationCaseFor(n, "陳經理", now))
    }

    @Test fun formatting() {
        val c = LineCase("a", "明光科技 採購群", CaseSource.RPA, 1_765_600_000_000, 1_765_600_000_000, Fixture.expected,
            attachments = listOf(Attachment("標單.xlsx", "/x", "application/vnd.ms-excel", 53_555)))
        val plain = CaseFormat.plain(c, tz)
        assertTrue(plain.startsWith("LINE 對話：明光科技 採購群"))
        assertTrue(plain.contains("[今天 上午 10:25] 王小明：請報價 A 型鋼架 20 組"))
        assertTrue(plain.contains("王小明：[檔案] 明光_標單_1213.xlsx（52.3 KB）"))
        assertTrue(plain.contains("我：收到，今天回覆您"))
        assertTrue(plain.contains("李採購：[貼圖]"))
        assertTrue(plain.contains("- 標單.xlsx（52 KB）"))
        val md = CaseFormat.markdown(c, tz)
        assertTrue(md.startsWith("## LINE 對話：明光科技 採購群"))
        assertTrue(md.contains("- 訊息：7 則"))
        assertTrue(md.contains("### 附件"))
        assertEquals("2025-12-13 12:26", CaseFormat.time(1_765_600_000_000, tz))
        assertEquals("1.5 MB", CaseFormat.size(1_572_864)); assertEquals("900 B", CaseFormat.size(900))
        assertEquals("剛剛", CaseFormat.ago(5000)); assertEquals("3 分鐘前", CaseFormat.ago(180_000))
    }

    @Test fun safeNames() {
        assertEquals("passwd", SafeName.of("../../etc/passwd"))
        assertEquals("標單.xlsx", SafeName.of("content/標單.xlsx"))
        assertEquals("a_b.pdf", SafeName.of("a:b.pdf"))
        assertEquals("附件", SafeName.of(null))
        assertEquals("附件", SafeName.of(".."))
        assertEquals("hidden", SafeName.of(".hidden"))
        assertTrue(SafeName.of("x".repeat(300) + ".xlsx").let { it.length <= 120 && it.endsWith(".xlsx") })
        assertEquals("a (2).xlsx", SafeName.unique("a.xlsx", setOf("a.xlsx")))
        assertEquals("a (3).xlsx", SafeName.unique("a.xlsx", setOf("a.xlsx", "a (2).xlsx")))
        assertEquals("README (2)", SafeName.unique("README", setOf("README")))
    }

    @Test fun onlyForeignContentUrisAccepted() {
        val own = "com.hongpu.autosilent"
        assertTrue(SafeName.acceptUri("content", "jp.naver.line.android.fileprovider", own))
        assertFalse(SafeName.acceptUri("file", "", own))
        assertFalse(SafeName.acceptUri("content", "com.hongpu.autosilent.linerpa.files", own))
        assertFalse(SafeName.acceptUri("content", null, own))
        assertFalse(SafeName.acceptUri(null, "x", own))
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", SafeName.guessMime("標單.XLSX"))
        assertEquals("application/octet-stream", SafeName.guessMime("noext"))
    }
}

class WebhookTest {
    private val tz = TimeZone.getTimeZone("Asia/Taipei")
    private val case = LineCase("id1", "明光科技 採購群", CaseSource.RPA, 1_765_600_000_000, 1_765_600_060_000, Fixture.expected,
        attachments = listOf(Attachment("標單.xlsx", "/x/標單.xlsx", "application/vnd.ms-excel", 11)))

    @Test fun payloadStructure() {
        val o = WebhookPayload.build(case, "manual", "2.15", 1_765_600_120_000, listOf(Fixture.expected.last()), tz)
        assertEquals("hongpu-toolbox/line-case/1", o.getString("schema"))
        assertEquals("manual", o.getString("trigger"))
        assertEquals("2025-12-13T12:28:40+08:00", o.getString("sent_at"))
        val c = o.getJSONObject("case")
        assertEquals("明光科技 採購群", c.getString("chat")); assertEquals("rpa", c.getString("source"))
        assertEquals(7, c.getInt("message_count"))
        val first = c.getJSONArray("messages").getJSONObject(0)
        assertEquals("王小明", first.getString("sender")); assertEquals("上午 10:25", first.getString("time")); assertEquals("text", first.getString("kind"))
        val file = c.getJSONArray("messages").getJSONObject(2)
        assertEquals("file", file.getString("kind")); assertEquals("52.3 KB", file.getString("file_size"))
        assertTrue(c.getJSONArray("messages").getJSONObject(4).getBoolean("outgoing"))
        assertTrue(c.getString("text").contains("王小明：請報價"))
        assertEquals("files", c.getJSONArray("attachments").getJSONObject(0).getString("field"))
        assertEquals(1, o.getJSONArray("new_messages").length())
        assertFalse(o.toString().contains("/x/標單.xlsx")) // 不送出手機內部路徑
        assertFalse(WebhookPayload.build(case, "auto_capture", "2.15", 0, zone = tz).has("new_messages"))
        assertEquals("test", WebhookPayload.ping("2.15", 0, tz).getString("trigger"))
    }

    @Test fun urlValidation() {
        assertNull(WebhookPayload.validateUrl("https://example.com/hook"))
        assertNull(WebhookPayload.validateUrl(" https://hooks.example.org:8443/a?b=c "))
        assertNotNull(WebhookPayload.validateUrl(""))
        assertNotNull(WebhookPayload.validateUrl("http://example.com/hook"))
        assertNotNull(WebhookPayload.validateUrl("ftp://x"))
        assertNotNull(WebhookPayload.validateUrl("https://"))
        assertNotNull(WebhookPayload.validateUrl("https://user:pw@example.com"))
    }

    @Test fun multipartIsStreamedWithExactLength() {
        val mp = Multipart("BOUNDARY")
        mp.text("payload", """{"a":"明光"}""")
        val data = "hello,world".toByteArray()
        mp.file("files", "標單 \"v2\".xlsx", "application/vnd.ms-excel", data.size.toLong()) { data.inputStream() }
        val out = ByteArrayOutputStream(); mp.writeTo(out)
        val bytes = out.toByteArray()
        assertEquals(mp.contentLength(), bytes.size.toLong())
        val s = String(bytes, Charsets.UTF_8)
        assertEquals("multipart/form-data; boundary=BOUNDARY", mp.contentType)
        assertTrue(s.startsWith("--BOUNDARY\r\nContent-Disposition: form-data; name=\"payload\"\r\nContent-Type: application/json; charset=utf-8\r\n\r\n{\"a\":\"明光\"}\r\n"))
        assertTrue(s.contains("name=\"files\"; filename=\"標單 %22v2%22.xlsx\"; filename*=UTF-8''%E6%A8%99%E5%96%AE%20%22v2%22.xlsx\r\nContent-Type: application/vnd.ms-excel\r\n\r\nhello,world\r\n"))
        assertTrue(s.endsWith("--BOUNDARY--\r\n"))
    }

    @Test fun multipartRejectsTruncatedFile() {
        val mp = Multipart("B")
        mp.file("files", "a.bin", "application/octet-stream", 10) { "abc".byteInputStream() }
        try { mp.writeTo(ByteArrayOutputStream()); fail("should throw") } catch (_: java.io.IOException) {}
        assertTrue(Multipart.newBoundary().startsWith("----hongpuToolbox"))
    }
}
