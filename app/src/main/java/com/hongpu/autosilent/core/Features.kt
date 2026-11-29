package com.hongpu.autosilent.core

import android.app.Activity
import android.content.Context
import com.hongpu.autosilent.features.autosilent.AutoSilent
import com.hongpu.autosilent.features.autosilent.AutoSilentActivity

/**
 * 首頁上的功能卡片清單。
 * 新增功能：在 features/ 底下建一個資料夾＋Activity，然後在這裡加一行。
 */
data class Feature(
    val emoji: String,
    val title: String,
    val description: String,
    val screen: Class<out Activity>,
    /** 顯示在卡片上的一行即時狀態（可為 null） */
    val status: (Context) -> String? = { null },
)

object Features {
    val all: List<Feature> = listOf(
        Feature("🔕", "自動靜音", "每晚自動切靜音，平日早上自動恢復響鈴",
            AutoSilentActivity::class.java) { AutoSilent.summary(it) },
    )
}
