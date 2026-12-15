package com.hongpu.autosilent.features.nfccard

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import java.net.URI

/** 「碰一下開官網」的設定與狀態。 */
object NfcCard {
    const val DEFAULT_URL = "https://card.entree-tw.com"
    /** v2.10 以前的預設網址；仍是這個的舊安裝會在 v2.11 第一次讀取時自動換成新的電子名片。 */
    const val LEGACY_URL = "https://company.entree-tw.com"
    const val KEY_URL = "url"
    const val KEY_URL_MIGRATED = "url_migrated_v211"
    const val PREFS = "nfc_card"
    const val KEY_TAPS = "taps"
    const val KEY_LAST_TAP = "last_tap"

    fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun url(c: Context): String {
        migrate(c)
        return prefs(c).getString(KEY_URL, DEFAULT_URL) ?: DEFAULT_URL
    }
    fun setUrl(c: Context, u: String) = prefs(c).edit().putString(KEY_URL, u).apply()

    // ---- 正式版／含 IG 切換：電子名片主網址是給客戶的正式版（沒有 IG），/me 是有 IG 的版本 ----
    const val KEY_WITH_IG = "with_ig"
    fun withIg(c: Context) = prefs(c).getBoolean(KEY_WITH_IG, false)
    fun setWithIg(c: Context, on: Boolean) = prefs(c).edit().putBoolean(KEY_WITH_IG, on).apply()

    /** 分享網址是預設電子名片時，回傳有 IG 的版本（/me）；自訂網址回傳 null（不能切換）。 */
    fun meUrl(base: String): String? =
        if (base.trim().removeSuffix("/").equals(DEFAULT_URL, ignoreCase = true)) "$DEFAULT_URL/me" else null

    /** 實際分享出去的網址（NFC 與 QR Code 都用這個）。 */
    fun shareUrl(c: Context): String {
        val base = url(c)
        return if (withIg(c)) meUrl(base) ?: base else base
    }

    /** 舊預設網址（含結尾斜線、大小寫、http）→ 新預設；自訂網址或未設定則回傳 null（不動）。 */
    fun migratedUrl(saved: String?): String? {
        val n = saved?.trim()?.removeSuffix("/")?.lowercase() ?: return null
        val legacy = LEGACY_URL.lowercase()
        return if (n == legacy || n == legacy.replace("https://", "http://")) DEFAULT_URL else null
    }

    /** 一次性遷移（只做一次；之後使用者若手動改回舊網址也會保留）。 */
    fun migrate(c: Context) {
        val p = prefs(c)
        if (p.getBoolean(KEY_URL_MIGRATED, false)) return
        val e = p.edit()
        migratedUrl(p.getString(KEY_URL, null))?.let { e.putString(KEY_URL, it) }
        e.putBoolean(KEY_URL_MIGRATED, true).apply()
    }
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
        if (isServiceEnabled(c)) "已開啟・已分享 ${taps(c)} 次" else "未開啟"
}
