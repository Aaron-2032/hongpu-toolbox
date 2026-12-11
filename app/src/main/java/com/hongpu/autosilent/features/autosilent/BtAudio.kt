package com.hongpu.autosilent.features.autosilent

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** 藍牙音訊裝置偵測：直接問系統「現在有哪些音訊輸出」，比相信廣播內容可靠。 */
object BtAudio {
    /** 現在是否有任何藍牙音訊輸出（A2DP / HFP(SCO) / LE Audio / 助聽器）。 */
    fun connected(c: Context): Boolean = try {
        c.getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { QuietPolicy.isBtAudioType(it.type) }
    } catch (_: Exception) { false }

    /** 連線中的藍牙音訊裝置名稱（只用來顯示）。 */
    fun names(c: Context): List<String> = try {
        c.getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { QuietPolicy.isBtAudioType(it.type) }
            .mapNotNull { it.productName?.toString()?.takeIf { n -> n.isNotBlank() } }
            .distinct()
    } catch (_: Exception) { emptyList() }

    /** Android 12 以後，要收到藍牙連線廣播必須有「附近的裝置」(BLUETOOTH_CONNECT) 權限。 */
    fun needsPermission() = Build.VERSION.SDK_INT >= 31
    fun hasPermission(c: Context) = !needsPermission() ||
        c.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
}
