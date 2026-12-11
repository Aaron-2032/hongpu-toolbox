package com.hongpu.autosilent.features.autosilent

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 接收系統的藍牙連線廣播（A2DP、HFP、LE Audio、ACL；這幾個在 Android 8 以後仍允許寫在 manifest）。
 * 廣播內容一律不採信：收到後會重新向系統查詢「現在到底有沒有藍牙音訊輸出」，
 * 所以手錶連線、假廣播都不會誤動作。
 */
class BluetoothAudioReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val expected: Boolean = when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> true
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> false
            ACTION_A2DP, ACTION_HEADSET, ACTION_LE_AUDIO ->
                when (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)) {
                    BluetoothProfile.STATE_CONNECTED -> true
                    BluetoothProfile.STATE_DISCONNECTED -> false
                    else -> return // 連線中／斷線中：等最終結果
                }
            else -> return
        }
        val app = context.applicationContext
        if (!AutoSilentPrefs.enabled(app) || !AutoSilentPrefs.btOverride(app)) return
        val pending = goAsync()
        Thread {
            try { AutoSilent.onBluetoothEvent(app, expected) } catch (_: Exception) {} finally { pending.finish() }
        }.start()
    }

    companion object {
        const val ACTION_A2DP = "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"
        const val ACTION_HEADSET = "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED"
        const val ACTION_LE_AUDIO = "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED"
    }
}
