package com.hongpu.autosilent.features.autosilent

/**
 * 「靜音期間 × 藍牙耳機」的規則（純計算，不依賴 Android，可單元測試）。
 *
 * 狀態：
 *  - quietActive：目前是否處在「自動靜音期間」（23:00 開始；平日 08:00 結束）
 *  - lastBt：上次記錄的「是否有藍牙音訊裝置連線」。只在它「改變」時才動作，
 *            所以手錶、手環、藍牙追蹤器等非音訊裝置的連線事件不會造成誤動作
 *  - normalizedByBt：這次是因為耳機連線才把鈴聲切回響鈴（斷線時要再切回靜音）
 */
data class QuietState(
    val quietActive: Boolean = false,
    val lastBt: Boolean = false,
    val normalizedByBt: Boolean = false,
)

enum class RingerAction { KEEP, NORMAL, SILENT }

data class Decision(val state: QuietState, val ringer: RingerAction)

object QuietPolicy {

    /** 靜音時間到（每天）。 */
    fun onSilentAlarm(s: QuietState, bt: Boolean, btOverride: Boolean): Decision =
        if (btOverride && bt)
            // 時間到時耳機已經連著：先不要靜音，等斷線再靜音
            Decision(QuietState(quietActive = true, lastBt = true, normalizedByBt = true), RingerAction.NORMAL)
        else
            Decision(QuietState(quietActive = true, lastBt = bt, normalizedByBt = false), RingerAction.SILENT)

    /**
     * 早上恢復響鈴時間到。
     * 週六、週日、或使用者關閉「早上恢復」：什麼都不改（靜音期間繼續）。
     */
    fun onRingAlarm(s: QuietState, bt: Boolean, weekend: Boolean, restoreEnabled: Boolean): Decision =
        if (weekend || !restoreEnabled) Decision(s.copy(lastBt = bt), RingerAction.KEEP)
        else Decision(QuietState(quietActive = false, lastBt = bt, normalizedByBt = false), RingerAction.NORMAL)

    /**
     * 藍牙音訊裝置狀態重新確認後呼叫。
     * @param bt 現在是否至少有一個藍牙音訊輸出裝置（耳機/喇叭/助聽器）
     * @param inWindow 現在是否在「靜音時間 ～ 早上恢復時間」這段夜間區間
     * @param ringerNormal 事件發生當下手機是不是響鈴模式
     */
    fun onBtChange(s: QuietState, bt: Boolean, btOverride: Boolean, inWindow: Boolean, ringerNormal: Boolean): Decision {
        if (bt == s.lastBt) return Decision(s, RingerAction.KEEP) // 沒有實際變化（例如手錶連線）
        val n = s.copy(lastBt = bt)
        if (!btOverride || !s.quietActive) return Decision(n.copy(normalizedByBt = false), RingerAction.KEEP)

        return if (bt) {
            // 白天（例如週末）且本來就是響鈴、也沒戴耳機 → 代表使用者自己手動打開了鈴聲：
            // 視為他不想再靜音，結束靜音期間，之後斷線也不會再靜音
            if (!inWindow && ringerNormal) Decision(n.copy(quietActive = false, normalizedByBt = false), RingerAction.KEEP)
            else Decision(n.copy(normalizedByBt = true), RingerAction.NORMAL)
        } else {
            // 全部藍牙音訊都斷了：夜間一定回靜音；白天只有「是我們因為耳機才切響鈴」時才回靜音
            if (inWindow || s.normalizedByBt) Decision(n.copy(normalizedByBt = false), RingerAction.SILENT)
            else Decision(n.copy(normalizedByBt = false), RingerAction.KEEP)
        }
    }

    /** 這個 AudioDeviceInfo.TYPE_* 是不是藍牙「音訊」輸出（耳機、喇叭、助聽器；不含手錶、追蹤器）。 */
    fun isBtAudioType(type: Int): Boolean = type in BT_AUDIO_TYPES

    // TYPE_BLUETOOTH_SCO=7, TYPE_BLUETOOTH_A2DP=8, TYPE_HEARING_AID=23, TYPE_BLE_HEADSET=26, TYPE_BLE_SPEAKER=27
    private val BT_AUDIO_TYPES = setOf(7, 8, 23, 26, 27)
}
