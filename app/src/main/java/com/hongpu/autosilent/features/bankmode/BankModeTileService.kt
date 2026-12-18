package com.hongpu.autosilent.features.bankmode

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/** 快速設定磚「小工具總開關」：亮起＝小工具運作中，暗掉＝已暫停。點一下切換。 */
class BankModeTileService : TileService() {
    override fun onStartListening() {
        val on = BankMode.isOn(this)
        qsTile?.apply {
            state = if (on) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            label = "小工具總開關"
            if (Build.VERSION.SDK_INT >= 29) subtitle = if (on) "已暫停・點此恢復" else "運作中"
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        // 透過透明、立即關閉的畫面切換（需要時會接著開協助工具設定頁），並收起狀態列
        val i = Intent(this, BankModeToggleActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 11, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}

/**
 * 透明的切換畫面：快速設定磚、桌面捷徑、提醒通知的「恢復小工具」都走這裡。
 * 不對外公開（exported=false）：其他 App 不能叫它開關 USB 偵錯。
 */
class BankModeToggleActivity : Activity() {
    companion object {
        /** 指定要開（true）或關（false）；沒帶就切換。 */
        const val EXTRA_TO = "to"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val on = BankMode.isOn(this)
        val target = if (intent?.hasExtra(EXTRA_TO) == true) intent.getBooleanExtra(EXTRA_TO, !on) else !on
        val r = when {
            target == on -> BankMode.Result(if (on) BankModePlanner.ALREADY_PAUSED else BankModePlanner.ALREADY_RUNNING)
            target -> BankMode.enable(this)
            else -> BankMode.disable(this)
        }
        Toast.makeText(this, r.message, Toast.LENGTH_LONG).show()
        r.openSettings?.let { try { startActivity(it) } catch (_: Exception) {} }
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}
