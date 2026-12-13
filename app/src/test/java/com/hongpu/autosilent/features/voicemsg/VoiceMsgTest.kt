package com.hongpu.autosilent.features.voicemsg

import com.hongpu.autosilent.features.linerpa.LineNotif
import com.hongpu.autosilent.features.voicemsg.NotifCommand.ReadMessages
import com.hongpu.autosilent.features.voicemsg.NotifCommand.ReplyMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 測試資料全是虛構名字（小明、小華、阿傑），沒有任何真實對話。 */
private object F {
    const val NOW = 1_800_000_000_000L
    val ALL = NotifApp.values().map { it.key }.toSet()
    fun n(id: String, app: String, sender: String, text: String, agoMs: Long, chat: String = "", canReply: Boolean = true) =
        RecentNotif(id, app, NotifApp.ofKey(app)!!.label, sender, chat, text, NOW - agoMs, canReply, "k-$id")
}

class ReadCommandTest {
    private fun r(s: String) = NotificationVoiceCommands.parse(s) as? ReadMessages ?: throw AssertionError("not read: $s → ${NotificationVoiceCommands.parse(s)}")

    @Test fun genericRead() {
        listOf("剛才的訊息是什麼", "剛剛的訊息", "剛剛誰傳訊息", "剛才有什麼訊息", "最新訊息", "讀訊息", "唸訊息", "念訊息", "看訊息",
            "有沒有新訊息", "剛才的訊息是什麼 OK", "幫我唸一下最新訊息", "最後一則訊息").forEach {
            assertEquals(it, ReadMessages(null, 1, null), r(it))
        }
    }

    @Test fun appFilter() {
        assertEquals(ReadMessages("ig", 1, null), r("剛才的 IG 訊息是什麼"))
        assertEquals(ReadMessages("ig", 1, null), r("剛剛的IG訊息"))
        assertEquals(ReadMessages("ig", 1, null), r("IG 誰傳訊息"))
        assertEquals(ReadMessages("ig", 1, null), r("剛剛哀居有什麼訊息"))
        assertEquals(ReadMessages("line", 1, null), r("剛才 LINE 誰傳訊息"))
        assertEquals(ReadMessages("line", 1, null), r("剛剛的賴訊息是什麼"))
        assertEquals(ReadMessages("line", 1, null), r("LINE 有什麼新訊息"))
        assertEquals(ReadMessages("messenger", 1, null), r("讀一下 Messenger 訊息"))
        assertEquals(ReadMessages("threads", 1, null), r("剛剛脆有什麼訊息"))
        assertEquals(ReadMessages("gmail", 1, null), r("Gmail 有什麼新郵件"))
        assertEquals(ReadMessages("sms", 1, null), r("剛剛的簡訊是什麼"))
    }

    @Test fun counts() {
        assertEquals(ReadMessages("ig", 3, null), r("最近三則 IG 訊息"))
        assertEquals(ReadMessages(null, 2, null), r("最近兩則訊息"))
        assertEquals(ReadMessages(null, 5, null), r("全部未讀訊息"))
        assertEquals(ReadMessages("line", 4, null), r("唸最近4則LINE訊息"))
    }

    @Test fun senders() {
        assertEquals(ReadMessages(null, 1, "小明"), r("剛才小明傳了什麼"))
        assertEquals(ReadMessages(null, 1, "XXX"), r("剛剛 XXX 傳什麼"))
        assertEquals(ReadMessages(null, 1, "阿傑"), r("剛剛阿傑傳的訊息"))
        assertEquals(ReadMessages("line", 1, "小華"), r("LINE 小華傳了什麼"))
    }
}

class ReplyCommandTest {
    private fun p(s: String) = NotificationVoiceCommands.parse(s) as? ReplyMessage ?: throw AssertionError("not reply: $s → ${NotificationVoiceCommands.parse(s)}")

    @Test fun pronounReplies() {
        assertEquals("我十分鐘後到", p("回他 我十分鐘後到").replyText)
        assertEquals("好的", p("回覆他 好的").replyText)
        assertEquals("馬上到", p("幫我回 馬上到").replyText)
        assertEquals("收到", p("回剛剛的訊息 收到").replyText)
        assertEquals("我快到了", p("回他說我快到了").replyText)
        assertEquals("好的", p("回她 好的 OK").replyText)
        assertNull(p("回他 我十分鐘後到").appFilter)
    }

    @Test fun appReplies() {
        p("回 IG 我在騎車等一下回").let { assertEquals("ig", it.appFilter); assertEquals("我在騎車等一下回", it.replyText) }
        p("回覆剛才的 IG 訊息 好喔").let { assertEquals("ig", it.appFilter); assertEquals("好喔", it.replyText) }
        p("回 LINE 馬上到").let { assertEquals("line", it.appFilter); assertEquals("馬上到", it.replyText) }
        p("回賴 等等").let { assertEquals("line", it.appFilter); assertEquals("等等", it.replyText) }
    }

    @Test fun senderCandidate() {
        p("回覆小明 我到門口了").let { assertEquals("小明", it.senderCandidate); assertEquals("小明 我到門口了", it.replyText) }
    }

    @Test fun blankReplyStillRecognized() {
        assertEquals("", p("回他").replyText)
    }
}

class NoFalseInterceptTest {
    @Test fun songsAndCommandsPassThrough() {
        listOf("訊息", "回覆", "回覆 OK", "回到過去", "回家", "回憶", "回來", "回頭太難", "晴天", "下一首", "上一首", "暫停", "播放訊息", "馬上播 剛剛好",
            "剛好遇見你", "剛剛好", "傳訊息", "line", "IG", "online", "Lineage", "愛情訊息", "你的訊息", "放 最新訊息", "誰", "說了什麼",
            "幫我回家的路", "開隨機", "關隨機播 2026", "從頭播", "單曲循環", "換成運動歌單", "聽周杰倫的歌", "播放粉紅法拉利", "我要聽 新的心跳",
            "最新的歌", "馬上播 最近的歌").forEach {
            assertNull(it, NotificationVoiceCommands.parse(it))
        }
    }
}

class ConfirmReplyTest {
    @Test fun yes() {
        listOf("送出", "確認", "確定", "發送", "傳送", "傳出去", "好", "好的", "可以", "對", "沒錯", "OK", "ok", "send", "yes", "Yes",
            "送出 OK", "送出去吧", "確認送出", "好，送出").forEach { assertEquals(it, ConfirmReply.Decision.SEND, ConfirmReply.parse(it)) }
    }

    @Test fun no() {
        listOf("取消", "不要", "算了", "不傳", "不送", "重來", "錯了", "cancel", "no", "不要送出", "先不要", "不對", "取消 OK").forEach {
            assertEquals(it, ConfirmReply.Decision.CANCEL, ConfirmReply.parse(it))
        }
    }

    @Test fun unclearCancels() {
        listOf("", "嗯", "好像不對", "我說送出了嗎", "今天天氣很好", "晴天", "等一下").forEach {
            assertEquals(it, ConfirmReply.Decision.CANCEL, ConfirmReply.parse(it))
        }
        assertEquals(ConfirmReply.Decision.CANCEL, ConfirmReply.parse(null))
    }

    @Test fun candidates() {
        assertEquals(ConfirmReply.Decision.SEND, ConfirmReply.parseCandidates(listOf("送出", "送出去")))
        assertEquals(ConfirmReply.Decision.CANCEL, ConfirmReply.parseCandidates(listOf("送出", "不送")))
        assertEquals(ConfirmReply.Decision.CANCEL, ConfirmReply.parseCandidates(emptyList()))
    }
}

class RecentNotifParseTest {
    private fun parse(pkg: String, title: String?, text: String?, conv: String? = null, big: String? = null, msgs: List<LineNotif.Raw> = emptyList(),
                      summary: Boolean = false, ongoing: Boolean = false, cat: String? = null, enabled: Set<String> = F.ALL) =
        RecentNotifParse.parse(pkg, conv, title, text, big, null, msgs, F.NOW, summary, ongoing, cat, true, "key", enabled)

    @Test fun igDirect() {
        val r = parse("com.instagram.android", "小明", "你幾點到？").single()
        assertEquals("ig", r.appKey); assertEquals("小明", r.sender); assertEquals("", r.chatTitle); assertEquals("你幾點到？", r.text); assertTrue(r.canReply)
    }

    @Test fun lineGroupMessagingStyle() {
        val r = parse("jp.naver.line.android", "期末報告", "小華: 連結修好了", conv = "期末報告",
            msgs = listOf(LineNotif.Raw("小華", "連結修好了", F.NOW - 1000), LineNotif.Raw("阿傑", "", F.NOW)))
        assertEquals(1, r.size); assertEquals("小華", r[0].sender); assertEquals("期末報告", r[0].chatTitle)
    }

    @Test fun groupTextFallback() {
        val r = parse("com.facebook.orca", "週末騎車", "阿傑: 明天七點集合", conv = "週末騎車").single()
        assertEquals("阿傑", r.sender); assertEquals("明天七點集合", r.text)
    }

    @Test fun gmailUsesBigText() {
        val r = parse("com.google.android.gm", "小明", "會議時間", big = "會議時間改到下午三點，請準時").single()
        assertEquals("會議時間改到下午三點，請準時", r.text)
    }

    @Test fun smsBothPackages() {
        assertEquals("sms", parse("com.samsung.android.messaging", "0900", "測試").single().appKey)
        assertEquals("sms", parse("com.google.android.apps.messaging", "小明", "測試").single().appKey)
    }

    @Test fun filtersNoise() {
        assertTrue(parse("com.spotify.music", "x", "y").isEmpty())
        assertTrue(parse("com.instagram.android", "小明", "hi", summary = true).isEmpty())
        assertTrue(parse("com.instagram.android", "小明", "hi", ongoing = true).isEmpty())
        assertTrue(parse("jp.naver.line.android", "小明", "LINE 通話中", cat = "call").isEmpty())
        assertTrue(parse("jp.naver.line.android", "LINE", "3 則新訊息").isEmpty())
        assertTrue(parse("jp.naver.line.android", "LINE", "正在檢查新訊息").isEmpty())
        assertTrue(parse("com.instagram.android", "IG", "正在上傳…", cat = "progress").isEmpty())
        assertTrue(parse("com.instagram.android", "小明", "").isEmpty())
    }

    @Test fun respectsToggles() {
        assertTrue(parse("com.instagram.android", "小明", "hi", enabled = setOf("line")).isEmpty())
        assertEquals(setOf("ig", "line", "messenger"), NotifApp.values().filter { it.defaultOn }.map { it.key }.toSet())
    }
}

class RecentQueueTest {
    @Test fun dedupeCapAndOrder() {
        val q = RecentNotifQueue(30)
        val a = F.n("a", "ig", "小明", "你幾點到？", 60_000)
        assertEquals(1, q.add(listOf(a)).size)
        assertEquals(0, q.add(listOf(a)).size) // 同 id
        assertEquals(0, q.add(listOf(a.copy(id = "a2", timestamp = a.timestamp + 30_000))).size) // 2 分鐘內同內容
        assertEquals(1, q.add(listOf(a.copy(id = "a3", timestamp = a.timestamp + 10 * 60_000))).size) // 隔很久再傳一樣的
        repeat(40) { i -> q.add(listOf(F.n("x$i", "line", "小華", "第 $i 則", 3_600_000L - i * 1000))) }
        val all = q.all()
        assertEquals(30, all.size)
        assertTrue(all.zipWithNext().all { (x, y) -> x.timestamp >= y.timestamp })
        assertEquals("a3", all.first().id)
    }

    @Test fun jsonRoundTrip() {
        val q = RecentNotifQueue()
        q.add(listOf(F.n("a", "ig", "小明", "你幾點到？", 1000, chat = "")))
        val back = RecentNotifQueue.parseJson(q.toJson())
        assertEquals("小明", back.single().sender)
        assertFalse(back.single().canReply) // 回覆動作只在記憶體
        assertTrue(RecentNotifQueue.parseJson("壞掉的").isEmpty())
    }
}

class RecentQueryTest {
    private val all = listOf(
        F.n("1", "line", "小華", "連結修好了", 3 * 60_000, chat = "期末報告"),
        F.n("2", "ig", "小明", "你幾點到？", 20_000),
        F.n("3", "ig", "阿傑", "明天見", 30 * 60_000, canReply = false),
        F.n("old", "ig", "小明", "很久以前", 3 * 86_400_000L))

    @Test fun findFilters() {
        assertEquals(listOf("2"), RecentQuery.find(all, null, null, 1, F.NOW).map { it.id })
        assertEquals(listOf("2", "3"), RecentQuery.find(all, "ig", null, 5, F.NOW).map { it.id })
        assertEquals(listOf("1"), RecentQuery.find(all, "line", null, 3, F.NOW).map { it.id })
        assertEquals(listOf("1"), RecentQuery.find(all, null, "期末", 3, F.NOW).map { it.id })
        assertEquals(listOf("3"), RecentQuery.find(all, null, "阿傑", 3, F.NOW).map { it.id })
        assertTrue(RecentQuery.find(all, "gmail", null, 3, F.NOW).isEmpty())
    }

    @Test fun replyTargetPrefersLastRead() {
        val (t, _) = RecentQuery.replyTarget(all, ReplyMessage(replyText = "收到"), "1", F.NOW)
        assertEquals("1", t!!.id)
    }

    @Test fun replyTargetFallsBackToLatestRepliable() {
        val (t, _) = RecentQuery.replyTarget(all, ReplyMessage(replyText = "收到"), null, F.NOW)
        assertEquals("2", t!!.id)
    }

    @Test fun replyTargetByApp() {
        val (t, _) = RecentQuery.replyTarget(all, ReplyMessage(appFilter = "line", replyText = "收到"), "2", F.NOW)
        assertEquals("1", t!!.id)
    }

    @Test fun replyTargetSenderCandidate() {
        val cmd = NotificationVoiceCommands.parse("回覆小明 我到門口了") as ReplyMessage
        val (t, c) = RecentQuery.replyTarget(all, cmd, "1", F.NOW)
        assertEquals("2", t!!.id); assertEquals("我到門口了", c.replyText)
        // 沒有空格也行
        val (t2, c2) = RecentQuery.replyTarget(all, ReplyMessage(replyText = "小華我到門口了"), "2", F.NOW)
        assertEquals("1", t2!!.id); assertEquals("我到門口了", c2.replyText)
        // 不是近期發訊人：整句都是內容
        val (_, c3) = RecentQuery.replyTarget(all, NotificationVoiceCommands.parse("回覆老王 我到了") as ReplyMessage, "2", F.NOW)
        assertEquals("老王 我到了", c3.replyText)
    }

    @Test fun replyTargetNone() {
        assertNull(RecentQuery.replyTarget(emptyList(), ReplyMessage(replyText = "x"), null, F.NOW).first)
    }
}

class NotifSpeechTest {
    @Test fun phrasing() {
        assertEquals("剛剛，小明從 IG 傳了：你幾點到？", NotifSpeech.one(F.n("2", "ig", "小明", "你幾點到？", 20_000), F.NOW))
        assertEquals("3 分鐘前，管會期末報告群組的小華從 LINE 傳了：連結修好了",
            NotifSpeech.one(F.n("1", "line", "小華", "連結修好了", 3 * 60_000 + 5000, chat = "管會期末報告"), F.NOW))
        assertEquals("3 分鐘前，管會期末報告群組的小華從 LINE 傳了：連結修好了",
            NotifSpeech.one(F.n("1", "line", "小華", "連結修好了", 3 * 60_000, chat = "管會期末報告群組"), F.NOW))
        assertEquals("2 小時前，小明從 Gmail 寄了：會議改期", NotifSpeech.one(F.n("g", "gmail", "小明", "會議改期", 2 * 3_600_000L), F.NOW))
    }

    @Test fun clipLongText() {
        val long = "一".repeat(120)
        val s = NotifSpeech.clip(long)
        assertTrue(s.endsWith("後面省略")); assertTrue(s.startsWith("一".repeat(80))); assertFalse(s.startsWith("一".repeat(81)))
        assertEquals("短短的", NotifSpeech.clip("短短的"))
    }

    @Test fun emptyResults() {
        assertEquals("最近沒有收到新的 IG 訊息", NotifSpeech.read(emptyList(), ReadMessages("ig"), F.NOW))
        assertEquals("目前沒有收到新訊息", NotifSpeech.read(emptyList(), ReadMessages(), F.NOW))
        assertEquals("還沒開啟通知讀取權限，請到小工具箱開啟", NotifSpeech.NO_PERMISSION)
        assertEquals("這則通知不支援直接回覆", NotifSpeech.CANNOT_REPLY)
    }

    @Test fun multiple() {
        val s = NotifSpeech.read(listOf(F.n("2", "ig", "小明", "你幾點到？", 20_000), F.n("3", "ig", "阿傑", "明天見", 5 * 60_000)), ReadMessages("ig", 2), F.NOW)
        assertTrue(s, s.startsWith("最近 2 則 IG 訊息。第 1 則，剛剛，小明從 IG 傳了：你幾點到？。第 2 則，5 分鐘前，阿傑"))
    }

    @Test fun draft() {
        assertEquals("要回覆給 IG 的小明：『我十分鐘後到』。說送出就會發送，說取消就不送。",
            NotifSpeech.draft(F.n("2", "ig", "小明", "你幾點到？", 20_000), "我十分鐘後到"))
    }
}

class ReplyActionPickerTest {
    private fun c(i: Int, t: String, sem: Boolean = false, ri: Int = 1, free: Boolean = true) = ReplyActionPicker.Candidate(i, t, sem, ri, free)

    @Test fun picks() {
        assertEquals(2, ReplyActionPicker.pick(listOf(c(0, "標示為已讀", ri = 0), c(1, "快速回應", ri = 1), c(2, "x", sem = true))))
        assertEquals(1, ReplyActionPicker.pick(listOf(c(0, "Like"), c(1, "Reply"))))
        assertEquals(1, ReplyActionPicker.pick(listOf(c(0, "標示為已讀", ri = 0), c(1, "回覆"))))
        assertNull(ReplyActionPicker.pick(listOf(c(0, "標示為已讀", ri = 0), c(1, "回覆", free = false))))
        assertNull(ReplyActionPicker.pick(emptyList()))
    }
}
