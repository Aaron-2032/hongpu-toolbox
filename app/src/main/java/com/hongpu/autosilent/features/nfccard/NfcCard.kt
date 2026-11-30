package com.hongpu.autosilent.features.nfccard

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import java.net.URI

/** 「碰一下開官網」的設定與狀態。 */
object NfcCard {
    const val DEFAULT_URL = "https://company.entree-tw.com"
    const val PREFS = "nfc_card"
    const val KEY_TAPS = "taps"
    const val KEY_LAST_TAP = "last_tap"

    fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun url(c: Context): String = prefs(c).getString("url", DEFAULT_URL) ?: DEFAULT_URL
    fun setUrl(c: Context, u: String) = prefs(c).edit().putString("url", u).apply()
    fun taps(c: Context) = prefs(c).getInt(KEY_TAPS, 0)
    fun resetTaps(c: Context) = prefs(c).edit().putInt(KEY_TAPS, 0).apply()

    fun recordTap(c: Context) {
        val p = prefs(c)
        p.edit().putInt(KEY_TAPS, p.getInt(KEY_TAPS, 0) + 1)
            .putLong(KEY_LAST_TAP, System.currentTimeMillis()).apply()
    }

    /** 只接受 https 網址；回傳 null 代表格式正確，否則回傳錯誤訊息。 */
    fun validate(raw: String): String? {
        val u = raw.trim()
        if (!u.startsWith("https://")) return "網址必須以 https:// 開頭"
        if (u.length > 200) return "網址太長（最多 200 字）"
        if (u.any { it.isWhitespace() }) return "網址不能有空白"
        return try {
            val host = URI(u).host
            if (host.isNullOrBlank() || !host.contains('.')) "網址格式不正確" else null
        } catch (e: Exception) { "網址格式不正確" }
    }

    // ---- HCE 服務開關（直接啟用/停用元件）----
    private fun component(c: Context) = ComponentName(c, CardHceService::class.java)

    fun isServiceEnabled(c: Context) =
        c.packageManager.getComponentEnabledSetting(component(c)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun setServiceEnabled(c: Context, on: Boolean) {
        c.packageManager.setComponentEnabledSetting(
            component(c),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    fun hasHce(c: Context) = c.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
    fun adapter(c: Context): NfcAdapter? = NfcAdapter.getDefaultAdapter(c)
    fun nfcOn(c: Context) = adapter(c)?.isEnabled == true

    fun summary(c: Context): String =
        if (isServiceEnabled(c)) "✅ 已開啟・已分享 ${taps(c)} 次" else "未開啟"
}
