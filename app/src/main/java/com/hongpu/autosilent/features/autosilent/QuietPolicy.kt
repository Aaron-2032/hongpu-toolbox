package com.hongpu.autosilent.features.autosilent

import java.util.TimeZone

/**
 * 「靜音期間 × 藍牙耳機」的規則（純計算，不依賴 Android，可單元測試）。
 *
 * 是不是「靜音期間」不再只靠 23:00 鬧鐘設的旗標，而是「由時間推算」：
 *  - 在夜間區間（靜音時間～早上恢復時間，可跨午夜）內 → 一定是靜音期間（除非這一輪已被使用者結束）
 *  - 區間外：只有「週末／早上不自動恢復」的白天，且旗標屬於這一輪，才延續
 * 所以 23:00 之後才更新 App、重開機、才開啟功能，都能正確認出靜音期間。
 *
 * 狀態：
 *  - quietActive／cycle：已確認進入的靜音期間，以及它屬於哪一輪（靜音開始日）
 *  - dismissed：使用者在這一輪「週末白天自己打開鈴聲」而結束的那一輪；新的一晚 23:00 是新的一輪，不受影響
 *  - lastBt：上次記錄的「是否有藍牙音訊裝置」。只在「改變」時才動作，手錶等非音訊裝置不會誤動作
 *  - normalizedByBt：這次是因為耳機連線才把鈴聲切回響鈴（斷線時要再切回靜音）
 */
data class QuietState(
    val quietActive: Boolean = false,
    val lastBt: Boolean = false,
    val normalizedByBt: Boolean = false,
    val cycle: String = "",
    val dismissed: String = "",
)

enum class RingerAction { KEEP, NORMAL, SILENT }

data class Decision(val state: QuietState, val ringer: RingerAction)

/** 目前時間相關資訊（由設定與現在時間算出）。 */
data class TimeCtx(
    val inWindow: Boolean,       // 在夜間區間內
    val cycle: String,           // 這一輪的識別碼
    val noRestoreToday: Boolean, // 今天早上不會自動恢復（週末，或使用者關閉了早上恢復）
)

object QuietPolicy {

    fun timeCtx(silentH: Int, silentM: Int, ringH: Int, ringM: Int, restoreEnabled: Boolean,
                now: Long, tz: TimeZone = TimeZone.getDefault()) = TimeCtx(
        inWindow = ScheduleRules.inQuietWindow(silentH, silentM, ringH, ringM, now, tz),
        cycle = ScheduleRules.cycleKey(silentH, silentM, now, tz),
        noRestoreToday = ScheduleRules.isWeekend(now, tz) || !restoreEnabled,
    )

    /** 現在是否處在靜音期間（由時間推算；不寫入任何東西，UI 與邏輯共用）。 */
    fun isQuiet(s: QuietState, enabled: Boolean, t: TimeCtx): Boolean = when {
        !enabled -> false
        s.dismissed == t.cycle -> false
        t.inWindow -> true
        else -> t.noRestoreToday && s.quietActive && s.cycle == t.cycle
    }

    /** 靜音時間到（每天）。新的一晚＝新的一輪，舊的「已結束」記錄作廢。 */
    fun onSilentAlarm(s: QuietState, bt: Boolean, btOverride: Boolean, t: TimeCtx): Decision {
        val base = QuietState(quietActive = true, cycle = t.cycle, dismissed = "")
        return if (btOverride && bt)
            // 時間到時耳機已經連著：先不要靜音，等斷線再靜音
            Decision(base.copy(lastBt = true, normalizedByBt = true), RingerAction.NORMAL)
        else
            Decision(base.copy(lastBt = bt), RingerAction.SILENT)
    }

    /**
     * 早上恢復響鈴時間到。
     * 週六、週日、或使用者關閉「早上恢復」：什麼都不改（靜音期間繼續）。
     */
    fun onRingAlarm(s: QuietState, bt: Boolean, weekend: Boolean, restoreEnabled: Boolean): Decision =
        if (weekend || !restoreEnabled) Decision(s.copy(lastBt = bt), RingerAction.KEEP)
        else Decision(s.copy(quietActive = false, lastBt = bt, normalizedByBt = false), RingerAction.NORMAL)

    /**
     * 「對齊現況」：開啟 App、更新後、開機、打開功能或藍牙開關、藍牙連線／斷線之後都呼叫。
     * 1) 先由時間推算是否在靜音期間，必要時補記起來（例如 23:18 才更新 App）。
     * 2) 剛認出靜音期間、而且耳機已經連著 → 立刻切回響鈴。
     *    剛認出靜音期間但沒有耳機 → 不去動鈴聲（白天、或使用者自己的設定都不會被突然改掉）。
     * 3) 之後依「藍牙音訊是否改變」處理連線／斷線。
     */
    fun reconcile(s: QuietState, enabled: Boolean, btOverride: Boolean, t: TimeCtx,
                  bt: Boolean, ringerNormal: Boolean): Decision {
        if (!enabled) return Decision(s, RingerAction.KEEP)
        val quiet = isQuiet(s, true, t)
        val wasActive = s.quietActive && s.cycle == t.cycle
        val n = if (quiet) s.copy(quietActive = true, cycle = t.cycle)
        else s.copy(quietActive = false, normalizedByBt = false)
        if (quiet && !wasActive && btOverride && bt)
            return Decision(n.copy(lastBt = true, normalizedByBt = true), RingerAction.NORMAL)
        return onBtChange(n, bt, btOverride, t.inWindow, ringerNormal, t.cycle)
    }

    /**
     * 藍牙音訊裝置狀態重新確認後的處理。
     * @param bt 現在是否至少有一個藍牙音訊輸出裝置（耳機/喇叭/助聽器）
     * @param inWindow 現在是否在夜間區間
     * @param ringerNormal 事件發生當下手機是不是響鈴模式
     */
    fun onBtChange(s: QuietState, bt: Boolean, btOverride: Boolean, inWindow: Boolean,
                   ringerNormal: Boolean, cycle: String): Decision {
        if (!btOverride) return Decision(s, RingerAction.KEEP)    // 開關關閉：完全不處理，也不更新記錄（之後打開才會依現況對齊）
        if (bt == s.lastBt) return Decision(s, RingerAction.KEEP) // 沒有實際變化（例如手錶連線）
        val n = s.copy(lastBt = bt)
        if (!s.quietActive) return Decision(n.copy(normalizedByBt = false), RingerAction.KEEP)

        return if (bt) {
            // 白天（例如週末）且本來就是響鈴、也沒戴耳機 → 代表使用者自己手動打開了鈴聲：
            // 結束「這一輪」靜音期間，之後斷線也不會再靜音（下一晚 23:00 仍會正常靜音）
            if (!inWindow && ringerNormal)
                Decision(n.copy(quietActive = false, normalizedByBt = false, dismissed = cycle), RingerAction.KEEP)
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
