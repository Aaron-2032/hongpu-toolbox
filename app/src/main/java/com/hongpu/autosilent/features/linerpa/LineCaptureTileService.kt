package com.hongpu.autosilent.features.linerpa

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** 快速設定磚「抓取 LINE 對話」：點一下 → 收起狀態列 → 抓目前的 LINE 聊天室並往上捲動。 */
class LineCaptureTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "抓取 LINE 對話"
            if (Build.VERSION.SDK_INT >= 29) subtitle = if (LineRpaAccessibilityService.instance != null) "點一下開始" else "尚未開啟"
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        // 透過一個透明、立即關閉的畫面來收起狀態列（Android 14 以上必須用 PendingIntent），不需要「顯示在上層」權限
        val i = Intent(this, LineCaptureTriggerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}

/** 透明的觸發畫面：交給無障礙服務延遲抓取，然後馬上關閉（LINE 回到前景）。 */
class LineCaptureTriggerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!LineRpaAccessibilityService.requestCapture(800)) {
            lineRpaToast("請先在「LINE 抓取」開啟無障礙服務")
            startActivity(Intent(this, LineRpaActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}
