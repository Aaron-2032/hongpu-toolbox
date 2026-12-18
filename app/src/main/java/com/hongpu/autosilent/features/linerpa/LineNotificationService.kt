package com.hongpu.autosilent.features.linerpa

import android.app.Notification
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 通知讀取服務（全 App 只有這一個）：
 * 1. 騎車語音讀訊與回覆：IG／LINE／Messenger…（設定頁勾選的 App）近期通知暫存在手機，最多 30 則；
 *    回覆只在使用者語音確認「送出」後，才透過通知本身的官方回覆動作送出。
 * 2. LINE 新訊息通知記錄（選用，預設關閉）：只處理 jp.naver.line.android，依白名單篩選、去重複後存進本地記錄庫。
 * 3. 點左耳三下：媒體鍵監聽掛在這個系統常駐的服務上（v2.21 起不再用前景服務，也就沒有「待命中」通知）。
 * 不會點開或清除通知。
 */
class LineNotificationService : NotificationListenerService() {
    /** 系統綁定（開機、更新後也會自動綁回來）：點左耳三下的媒體鍵監聽掛在這裡，不需要前景服務與通知。 */
    override fun onListenerConnected() {
        super.onListenerConnected()
        try { com.hongpu.autosilent.features.spotify.MediaKeyHost.onListenerConnected(this) } catch (_: Exception) {}
    }

    override fun onListenerDisconnected() {
        try { com.hongpu.autosilent.features.spotify.MediaKeyHost.onListenerDisconnected(this) } catch (_: Exception) {}
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        // 騎車語音讀訊與回覆：IG／LINE／Messenger…近期通知（只存在手機），與 LINE 抓取開關無關
        try { com.hongpu.autosilent.features.voicemsg.RecentNotifications.onPosted(this, sbn) } catch (_: Exception) {}
        if (sbn.packageName != LineNotif.LINE_PKG) return
        if (!LineRpa.notifEnabled(this)) return
        try { handle(this, sbn) } catch (_: Exception) {}
    }

    companion object {
        private val lock = Any()
        private var dedupe: NotifDedupe? = null

        private fun dedupe(c: Context): NotifDedupe {
            dedupe?.let { return it }
            val saved = c.getSharedPreferences("linerpa", Context.MODE_PRIVATE).getString("notif_seen", "") ?: ""
            return NotifDedupe(500, saved.split('\n').filter { it.isNotEmpty() }).also { dedupe = it }
        }

        private fun cs(b: Bundle, k: String) = b.getCharSequence(k)?.toString()

        @Suppress("DEPRECATION")
        fun handle(c: Context, sbn: StatusBarNotification) {
            val n = sbn.notification ?: return
            val ex = n.extras ?: return
            val raws = ArrayList<LineNotif.Raw>()
            val arr: Array<Parcelable>? = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
            arr?.forEach { p ->
                val b = p as? Bundle ?: return@forEach
                val sender = if (Build.VERSION.SDK_INT >= 28) (b.getParcelable<android.app.Person>("sender_person")?.name?.toString() ?: cs(b, "sender"))
                else cs(b, "sender")
                raws += LineNotif.Raw(sender.orEmpty(), cs(b, "text").orEmpty(), b.getLong("time", sbn.postTime))
            }
            val parsed = LineNotif.parse(sbn.packageName, cs(ex, Notification.EXTRA_CONVERSATION_TITLE), cs(ex, Notification.EXTRA_TITLE),
                cs(ex, Notification.EXTRA_TEXT), cs(ex, Notification.EXTRA_SUB_TEXT), raws, sbn.postTime,
                (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) ?: return
            if (!ChatWhitelist.matches(parsed.chat, ChatWhitelist.parse(LineRpa.whitelist(c)))) return
            val fmt = SimpleDateFormat("HH:mm", Locale.TAIWAN)
            synchronized(lock) {
                val d = dedupe(c)
                val fresh = d.fresh(parsed)
                c.getSharedPreferences("linerpa", Context.MODE_PRIVATE).edit().putString("notif_seen", d.snapshot().joinToString("\n")).apply()
                if (fresh.isEmpty()) return
                val msgs = fresh.map { LineNotif.toMessage(it, fmt.format(Date(it.time))) }
                val now = System.currentTimeMillis()
                val cur = CaseList.notificationCaseFor(LineRpa.Store.list(c), parsed.chat, now)
                val saved = if (cur != null) LineRpa.Store.save(c, cur.copy(messages = cur.messages + msgs, updatedAt = now, upload = if (cur.upload == UploadState.OK) UploadState.NONE else cur.upload))
                else LineRpa.Store.save(c, LineCase(LineRpa.Store.newId(), parsed.chat, CaseSource.NOTIFICATION, now, now, msgs))
                LineRpa.Webhook.autoUploadAsync(c, saved.id, "auto_notification", msgs)
            }
        }
    }
}
