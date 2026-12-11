package com.hongpu.autosilent.features.spotify

/**
 * 媒體鍵過濾（純邏輯，可單元測試）。
 * 只攔「上一首」(KEYCODE_MEDIA_PREVIOUS=88)，而且只在有藍牙耳機連線、功能開啟時攔：
 *  - 第一個 ACTION_DOWN（repeat=0）決定這次按鍵要不要攔；攔了就要連同後續的長按重複與 ACTION_UP 一起吃掉
 *    （系統規定，否則 Spotify 會收到半個按鍵）
 *  - 只在 ACTION_DOWN 觸發一次點歌，並有防連發（預設 1.5 秒）
 *  - 其他按鍵（播放／暫停、下一首…）一律不攔
 */
class MediaKeyFilter(private val debounceMs: Long = 1500) {
    companion object {
        const val KEYCODE_MEDIA_PREVIOUS = 88
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
    }

    data class Result(val consume: Boolean, val trigger: Boolean)

    private var consuming = false
    private var lastTrigger = Long.MIN_VALUE / 2

    fun onKey(keyCode: Int, action: Int, repeatCount: Int, btConnected: Boolean, enabled: Boolean, now: Long): Result {
        if (keyCode != KEYCODE_MEDIA_PREVIOUS) return Result(false, false)
        if (action == ACTION_DOWN && repeatCount == 0) {
            if (!enabled || !btConnected) { consuming = false; return Result(false, false) }
            consuming = true
            val trigger = now - lastTrigger >= debounceMs
            if (trigger) lastTrigger = now
            return Result(true, trigger)
        }
        // 長按重複或放開：跟著第一個 DOWN 的決定走
        val c = consuming
        if (action == ACTION_UP) consuming = false
        return Result(c, false)
    }
}
