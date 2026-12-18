package com.hongpu.autosilent

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import com.hongpu.autosilent.core.Features
import com.hongpu.autosilent.core.Ui
import com.hongpu.autosilent.update.UpdateCard

/** 首頁：所有功能的入口（中樞）。 */
class MainActivity : Activity() {
    private lateinit var col: LinearLayout
    private lateinit var list: Ui.Group
    private lateinit var updateCard: UpdateCard

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        col = Ui.page(this, "小工具箱", back = false, subtitle = "你的個人工具，一個地方全部搞定")
        list = Ui.group(this, col, "功能", null)
        updateCard = UpdateCard(this, col)
        col.addView(Ui.text(this, "v${BuildConfig.VERSION_NAME}・更多功能陸續加入", 13f, Ui.label2(this)).apply {
            gravity = android.view.Gravity.CENTER; setPadding(0, Ui.dp(context, 28), 0, 0)
        })
        updateCard.check(silent = true) // 打開 App 時自動檢查更新
    }

    override fun onResume() {
        super.onResume()
        renderFeatures()
        updateCard.onResume()
        // v2.19：自動靜音不再發通知，清掉舊版留下的通知與頻道
        com.hongpu.autosilent.features.autosilent.AutoSilent.removeOldNotifications(this)
        try { com.hongpu.autosilent.features.spotify.MediaKey.ensureRunning(this) } catch (_: Exception) {}
        try { com.hongpu.autosilent.features.spotify.MediaKey.removeOldIdleNotification(this) } catch (_: Exception) {}
        try { com.hongpu.autosilent.features.nfccard.NfcCard.migrate(this) } catch (_: Exception) {}
        com.hongpu.autosilent.features.spotify.SpotifyVoiceActivity.restoreMusicIfLeftMuted(this)
        // 桌面跑馬燈：服務被系統收掉時，開 App 就接回來
        try { com.hongpu.autosilent.features.marquee.MarqueeService.ensure(this) } catch (_: Exception) {}
    }

    private fun renderFeatures() {
        list.card.removeAllViews()
        var first = true
        for (f in Features.all) {
            if (!first) list.card.addView(android.view.View(this).apply { setBackgroundColor(getColor(R.color.separator)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, Ui.dp(this, 1) / 2)).apply { marginStart = Ui.dp(this@MainActivity, 58) })
            first = false
            val r = Ui.row(this, f.icon, getColor(f.tint), f.title, f.status(this) ?: f.description, chevron = true) {
                startActivity(Intent(this, f.screen))
            }
            r.view.minimumHeight = Ui.dp(this, 60)
            list.card.addView(r.view)
        }
    }
}
