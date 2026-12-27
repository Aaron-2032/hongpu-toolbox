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
        Feature(R.drawable.ic_bell_off, R.color.sys_indigo, "自動靜音", "每晚自動靜音，平日早上恢復響鈴",
            AutoSilentActivity::class.java) { AutoSilent.summary(it) },
        Feature(R.drawable.ic_headset, R.color.sys_green, "耳機語音切歌", "長按左耳機說歌名，Spotify 立刻播放",
            SpotifyActivity::class.java) { Spotify.summary(it) },
        Feature(R.drawable.ic_nfc, R.color.sys_blue, "碰一下開官網", "NFC 名片，附 QR Code",
            NfcCardActivity::class.java) { NfcCard.summary(it) },
        Feature(R.drawable.ic_text, R.color.sys_orange, "桌面跑馬燈", "桌面上一行會捲動的文字",
            MarqueeActivity::class.java) { MarqueeStore.summary(it) },
        Feature(R.drawable.ic_chat, R.color.sys_green, "LINE 抓取", "抓 LINE 客戶訊息與附件，交給 AI 或回傳雲端",
            LineRpaActivity::class.java) { LineRpa.summary(it) },
        Feature(R.drawable.ic_library_qr, R.color.sys_teal, "台大圖書館入館", "桌面點一下產生入館 QR 並調最亮，刷進後回到自動亮度",
            com.hongpu.autosilent.features.library.LibraryQrActivity::class.java) { com.hongpu.autosilent.features.library.LibraryQrPrefs.summary(it) },
        Feature(R.drawable.ic_touch, R.color.sys_red, "防無意識滑動", "IG／Threads／YouTube／貓咪大戰爭，可選開啟就擋或滿時阻擋",
            com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java) { com.hongpu.autosilent.features.scrollguard.ScrollGuardPrefs.summary(it) },
        Feature(R.drawable.ic_bank, R.color.sys_indigo, "小工具總開關", "平常開啟；用銀行、支付等 App 前關閉暫停，用完切回開啟恢復",
            com.hongpu.autosilent.features.bankmode.BankModeActivity::class.java) { com.hongpu.autosilent.features.bankmode.BankMode.summary(it) },
    )
}
