package com.hongpu.autosilent.core

import android.app.Activity
import android.content.Context
import com.hongpu.autosilent.R
import com.hongpu.autosilent.features.autosilent.AutoSilent
import com.hongpu.autosilent.features.autosilent.AutoSilentActivity
import com.hongpu.autosilent.features.linerpa.LineRpa
import com.hongpu.autosilent.features.linerpa.LineRpaActivity
import com.hongpu.autosilent.features.marquee.MarqueeStore
import com.hongpu.autosilent.features.marquee.MarqueeActivity
import com.hongpu.autosilent.features.nfccard.NfcCard
import com.hongpu.autosilent.features.nfccard.NfcCardActivity
import com.hongpu.autosilent.features.spotify.Spotify
import com.hongpu.autosilent.features.spotify.SpotifyActivity

/**
 * 首頁上的功能清單。
 * 新增功能：在 features/ 底下建一個資料夾＋Activity，然後在這裡加一行。
 */
data class Feature(
    val icon: Int,
    /** 圖示底色（R.color.sys_*） */
    val tint: Int,
    val title: String,
    val description: String,
    val screen: Class<out Activity>,
    /** 顯示在列上的一行即時狀態（可為 null） */
    val status: (Context) -> String? = { null },
)

object Features {
    val all: List<Feature> = listOf(
        Feature(R.drawable.ic_bell_off, R.color.sys_indigo, "自動靜音", "晚間自動靜音，平日恢復",
            AutoSilentActivity::class.java) { AutoSilent.summary(it) },
        Feature(R.drawable.ic_headset, R.color.sys_green, "耳機語音切歌", "耳機語音點歌與讀訊",
            SpotifyActivity::class.java) { Spotify.summary(it) },
        Feature(R.drawable.ic_nfc, R.color.sys_blue, "碰一下開官網", "NFC 名片與 QR Code",
            NfcCardActivity::class.java) { NfcCard.summary(it) },
        Feature(R.drawable.ic_text, R.color.sys_orange, "桌面跑馬燈", "桌面捲動文字與夜間提醒",
            MarqueeActivity::class.java) { MarqueeStore.summary(it) },
        Feature(R.drawable.ic_chat, R.color.sys_green, "LINE 抓取", "擷取對話與附件交給 AI",
            LineRpaActivity::class.java) { LineRpa.summary(it) },
        Feature(R.drawable.ic_library_qr, R.color.sys_teal, "台大圖書館入館", "一鍵產生入館 QR 與調亮",
            com.hongpu.autosilent.features.library.LibraryQrActivity::class.java) { com.hongpu.autosilent.features.library.LibraryQrPrefs.summary(it) },
        Feature(R.drawable.ic_touch, R.color.sys_red, "防無意識滑動", "開就擋或滿時互動阻擋",
            com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java) { com.hongpu.autosilent.features.scrollguard.ScrollGuardPrefs.summary(it) },
        Feature(R.drawable.ic_bank, R.color.sys_indigo, "小工具總開關", "一鍵或自動暫停協助工具",
            com.hongpu.autosilent.features.bankmode.BankModeActivity::class.java) { com.hongpu.autosilent.features.bankmode.BankMode.summary(it) },
    )
}
