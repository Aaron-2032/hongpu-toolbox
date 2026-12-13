package com.hongpu.autosilent.features.voicemsg

import android.annotation.TargetApi
import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.provider.Settings
import android.service.notification.StatusBarNotification
import com.hongpu.autosilent.features.linerpa.LineNotif
import com.hongpu.autosilent.features.linerpa.LineNotificationService
import java.io.File

/**
 * 近期通知（手機端）：記憶體＋App 私有目錄 files/voicemsg/recent.json，最多 30 則。
 * 只存在這支手機，不上傳、不進備份（App 已關閉 backup）。
 */
object RecentNotifications {
    private const val PREFS = "voicemsg"
    private val queue = RecentNotifQueue(30)
    @Volatile private var loaded = false
    @Volatile var lastReadId: String? = null

    fun enabledApps(c: Context): Set<String> {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return NotifApp.values().filter { p.getBoolean("app_" + it.key, it.defaultOn) }.map { it.key }.toSet()
    }

    fun setAppEnabled(c: Context, key: String, on: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("app_$key", on).apply()
        if (!on) synchronized(queue) { queue.replace(queue.all().filter { it.appKey != key }); save(c) }
    }

    fun isAppEnabled(c: Context, key: String) = key in enabledApps(c)

    /** 系統設定裡有沒有允許本 App 讀取通知（和 LINE 抓取共用同一個通知服務）。 */
    fun accessOn(c: Context): Boolean {
        val flat = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(c, LineNotificationService::class.java)
        return flat.split(':').mapNotNull { ComponentName.unflattenFromString(it) }.any { it == me }
    }

    fun settingsIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun file(c: Context) = File(File(c.filesDir, "voicemsg").apply { mkdirs() }, "recent.json")

    private fun ensure(c: Context) {
        if (loaded) return
        synchronized(queue) {
            if (loaded) return
            try { val f = file(c); if (f.exists()) queue.replace(RecentNotifQueue.parseJson(f.readText())) } catch (_: Exception) {}
            loaded = true
        }
    }

    private fun save(c: Context) {
        try {
            val f = file(c); val tmp = File(f.parentFile, "recent.json.tmp")
            tmp.writeText(queue.toJson()); tmp.renameTo(f)
        } catch (_: Exception) {}
    }

    fun all(c: Context): List<RecentNotif> {
        ensure(c)
        return queue.all().map { it.copy(canReply = NotificationReplyRegistry.has(it.id)) }
    }

    fun clear(c: Context) { synchronized(queue) { queue.clear(); save(c) }; NotificationReplyRegistry.clear() }

    private fun cs(b: Bundle, k: String) = b.getCharSequence(k)?.toString()

    /** 由通知服務呼叫（支援的 App 才會處理）。 */
    @Suppress("DEPRECATION")
    fun onPosted(c: Context, sbn: StatusBarNotification) {
        if (NotifApp.ofPackage(sbn.packageName) == null) return
        val enabled = enabledApps(c)
        if (NotifApp.ofPackage(sbn.packageName)!!.key !in enabled) return
        val n = sbn.notification ?: return
        val ex = n.extras ?: return
        ensure(c)
        val raws = ArrayList<LineNotif.Raw>()
        val arr: Array<Parcelable>? = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        arr?.forEach { p ->
            val b = p as? Bundle ?: return@forEach
            val sender = if (Build.VERSION.SDK_INT >= 28) (b.getParcelable<android.app.Person>("sender_person")?.name?.toString() ?: cs(b, "sender")) else cs(b, "sender")
            raws += LineNotif.Raw(sender.orEmpty(), cs(b, "text").orEmpty(), b.getLong("time", sbn.postTime))
        }
        val action = NotificationReplyRegistry.pickAction(n)
        val list = RecentNotifParse.parse(sbn.packageName, cs(ex, Notification.EXTRA_CONVERSATION_TITLE), cs(ex, Notification.EXTRA_TITLE),
            cs(ex, Notification.EXTRA_TEXT), cs(ex, Notification.EXTRA_BIG_TEXT), cs(ex, Notification.EXTRA_SUB_TEXT), raws, sbn.postTime,
            (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0, (n.flags and Notification.FLAG_ONGOING_EVENT) != 0, n.category,
            action != null, sbn.key, enabled)
        if (list.isEmpty()) return
        synchronized(queue) {
            queue.add(list)
            save(c)
        }
        // 同一個系統通知（同一個聊天）只保留最新的回覆動作，舊訊息也指向它
        if (action != null) {
            val ids = queue.all().filter { it.sbnKey == sbn.key }.map { it.id } + list.map { it.id }
            NotificationReplyRegistry.put(ids.distinct(), sbn.key, action)
        }
    }
}

/** 通知回覆動作（只在記憶體）：id → Notification.Action。 */
object NotificationReplyRegistry {
    private val map = LinkedHashMap<String, Pair<String, Notification.Action>>()

    @Synchronized fun put(ids: List<String>, sbnKey: String, a: Notification.Action) {
        ids.forEach { map[it] = sbnKey to a }
        while (map.size > 60) map.remove(map.keys.first())
    }

    @Synchronized fun has(id: String) = map.containsKey(id)
    @Synchronized fun clear() = map.clear()
    @Synchronized private fun get(id: String) = map[id]?.second

    fun pickAction(n: Notification): Notification.Action? {
        val acts = n.actions ?: return null
        val cands = acts.mapIndexed { i, a ->
            val ri = a.remoteInputs
            ReplyActionPicker.Candidate(i, a.title?.toString().orEmpty(), isSemanticReply(a), ri?.size ?: 0, ri?.any { it.allowFreeFormInput } ?: false)
        }
        return ReplyActionPicker.pick(cands)?.let { acts[it] }
    }

    private fun isSemanticReply(a: Notification.Action): Boolean = Build.VERSION.SDK_INT >= 28 && semantic28(a)

    @TargetApi(28)
    private fun semantic28(a: Notification.Action) = a.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY

    /** 送出回覆（鎖屏也可）。成功回 true。 */
    fun sendReply(c: Context, id: String, text: String): Boolean {
        val a = get(id) ?: return false
        val inputs = a.remoteInputs?.takeIf { it.isNotEmpty() } ?: return false
        return try {
            val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            val results = Bundle()
            inputs.forEach { results.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(inputs, intent, results)
            a.actionIntent.send(c, 0, intent)
            true
        } catch (_: Exception) { false }
    }
}
