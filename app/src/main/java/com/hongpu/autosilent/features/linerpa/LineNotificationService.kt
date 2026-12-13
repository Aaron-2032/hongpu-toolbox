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
 * LINE 新訊息通知記錄（選用，預設關閉）：只處理 jp.naver.line.android 的通知，
 * 依白名單關鍵字篩選、去重複後存進本地記錄庫。不會點開、回覆或清除通知。
 */
class LineNotificationService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName != LineNotif.LINE_PKG) return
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
