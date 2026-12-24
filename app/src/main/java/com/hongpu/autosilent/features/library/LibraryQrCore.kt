package com.hongpu.autosilent.features.library

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** 台大圖書館入館 QR 的本機設定（lineId 只存在這支手機，不會寫死在程式裡）。 */
object LibraryQrPrefs {
    private const val FILE = "library_qr"
    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun lineId(c: Context): String = sp(c).getString("line_id", "").orEmpty()
    fun setLineId(c: Context, id: String) = sp(c).edit().putString("line_id", id.trim()).apply()
    fun clearLineId(c: Context) = sp(c).edit().remove("line_id").apply()
    fun isConfigured(c: Context): Boolean = lineId(c).isNotEmpty()

    fun summary(c: Context): String = if (isConfigured(c)) "已設定・入館 QR 60 秒有效" else "未設定連結"

    // 桌面小工具目前顯示的 QR
    data class WidgetState(val code: String, val validUntil: Long, val loading: Boolean, val error: String)

    fun widget(c: Context): WidgetState = sp(c).let {
        WidgetState(it.getString("w_code", "").orEmpty(), it.getLong("w_valid", 0L),
            it.getBoolean("w_loading", false), it.getString("w_error", "").orEmpty())
    }

    fun setWidgetLoading(c: Context) = sp(c).edit().putBoolean("w_loading", true).putString("w_error", "").apply()

    fun setWidgetQr(c: Context, code: String, validUntil: Long) =
        sp(c).edit().putString("w_code", code).putLong("w_valid", validUntil)
            .putBoolean("w_loading", false).putString("w_error", "").apply()

    fun setWidgetError(c: Context, msg: String) =
        sp(c).edit().putBoolean("w_loading", false).putString("w_error", msg)
            .putString("w_code", "").putLong("w_valid", 0L).apply()

    fun clearWidgetQr(c: Context) =
        sp(c).edit().putString("w_code", "").putLong("w_valid", 0L).putBoolean("w_loading", false).apply()

    // 亮度提升（boost）狀態：記錄提升前的模式，還原時切回原本模式（原本是自動就回到自動）
    fun boostActive(c: Context): Boolean = sp(c).getBoolean("boost_active", false)
    fun boostPrevMode(c: Context): Int = sp(c).getInt("boost_prev_mode", 1)
    fun setBoost(c: Context, prevMode: Int) =
        sp(c).edit().putBoolean("boost_active", true).putInt("boost_prev_mode", prevMode).apply()
    fun clearBoost(c: Context) = sp(c).edit().putBoolean("boost_active", false).apply()
}

/** 從使用者貼上的內容擷取 lineid（純邏輯，可單元測試）。 */
object LibraryQrParser {
    private val ID = Regex("^[A-Za-z0-9_-]{8,128}$")
    private val IN_URL = Regex("[?&#]lineid=([^&#\\s]+)", RegexOption.IGNORE_CASE)

    /** 支援整串網址（…/#/line-qrcode?lineid=U…）、?lineid=U…、lineid=U…，或直接貼 U…。無效回 null。 */
    fun extractLineId(raw: String?): String? {
        if (raw == null) return null
        val s = raw.replace(Regex("\\s+"), "")
        if (s.isEmpty()) return null
        val candidate = IN_URL.find(s)?.groupValues?.get(1)
            ?: if (s.startsWith("lineid=", ignoreCase = true)) s.substring(7) else s
        val decoded = try { java.net.URLDecoder.decode(candidate, "UTF-8") } catch (_: Exception) { candidate }
        return decoded.takeIf { ID.matches(it) && !it.contains("://") }
    }

    /** 顯示用遮罩：只露頭尾各 3 碼。 */
    fun mask(id: String): String = if (id.length <= 8) "已設定" else id.take(3) + "…" + id.takeLast(3)
}

data class LibraryQr(
    val code: String,
    val validUntil: Long,
    val memberName: String,
    val memberAccount: String,
)

sealed class LibraryQrResult {
    data class Ok(val qr: LibraryQr) : LibraryQrResult()
    data class Fail(val message: String) : LibraryQrResult()
}

/** API 回應解析（純邏輯，可單元測試）。 */
object LibraryQrResponse {
    const val DEFAULT_VALID_MS = 60_000L

    /** 伺服器回傳 "2026/12/24 18:41:26"（台灣時間，無時區）。 */
    fun parseValidDate(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        val t = s.trim()
        t.toLongOrNull()?.let { return if (it > 1e11) it else it * 1000 }
        for (fmt in listOf("yyyy/MM/dd HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss")) {
            try {
                val f = SimpleDateFormat(fmt, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("Asia/Taipei"); isLenient = false
                }
                return f.parse(t)?.time
            } catch (_: Exception) {}
        }
        return null
    }

    /**
     * 到期時間：以伺服器 validDate 為準；若手機時鐘與伺服器差距造成算出來超過 60 秒或已過期，
     * 就以「收到時間＋60 秒」為準（QR 效期固定 60 秒）。
     */
    fun effectiveValidUntil(validDate: Long?, now: Long): Long {
        val fallback = now + DEFAULT_VALID_MS
        if (validDate == null) return fallback
        val remain = validDate - now
        return if (remain in 1..DEFAULT_VALID_MS + 5_000) minOf(validDate, fallback) else fallback
    }

    fun parse(json: String, now: Long): LibraryQrResult {
        val o = try { JSONObject(json) } catch (_: Exception) { return LibraryQrResult.Fail("圖書館系統回應格式錯誤，請稍後再試") }
        val err = o.optString("errorCode", "")
        if (err == "NMVLPD") return LibraryQrResult.Fail("這個連結不是有效的圖書館會員，請重新從 LINE 取得連結")
        val code = o.optString("code", "").trim()
        if (code.isEmpty()) return LibraryQrResult.Fail(
            if (err.isNotEmpty()) "圖書館系統回報錯誤（$err）" else "圖書館系統沒有回傳 QR，請確認連結是否正確")
        val valid = effectiveValidUntil(parseValidDate(o.optString("validDate", "")), now)
        return LibraryQrResult.Ok(LibraryQr(code, valid, o.optString("memberName", ""), o.optString("memberAccount", "")))
    }

    fun isExpired(validUntil: Long, now: Long): Boolean = now >= validUntil
    fun remainingSeconds(validUntil: Long, now: Long): Int =
        ((validUntil - now + 999) / 1000).coerceIn(0, 60).toInt()
}

/** 呼叫台大圖書館 API 取得入館 QR（POST，不需要登入 token）。 */
object LibraryQrClient {
    private const val ENDPOINT = "https://sms.lib.ntu.edu.tw/rest/ntu/member/api/verificationLogs/line?snsId="

    fun fetch(lineId: String): LibraryQrResult {
        if (lineId.isBlank()) return LibraryQrResult.Fail("尚未設定台大圖書館連結")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(ENDPOINT + URLEncoder.encode(lineId, "UTF-8")).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5_000
                readTimeout = 8_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setFixedLengthStreamingMode(0)
            }
            conn.outputStream.use { }
            val status = conn.responseCode
            val body = (if (status in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            when {
                status in 200..299 -> LibraryQrResponse.parse(body, System.currentTimeMillis())
                body.contains("NMVLPD") -> LibraryQrResult.Fail("這個連結不是有效的圖書館會員，請重新從 LINE 取得連結")
                status in 400..499 -> LibraryQrResult.Fail("圖書館系統拒絕了這個連結，請重新貼上從 LINE 取得的連結")
                else -> LibraryQrResult.Fail("圖書館系統暫時無法使用（HTTP $status），請稍後再試")
            }
        } catch (_: java.net.SocketTimeoutException) {
            LibraryQrResult.Fail("連線逾時，請確認網路後再試")
        } catch (_: java.io.IOException) {
            LibraryQrResult.Fail("無法連線到圖書館系統，請確認網路")
        } catch (_: Exception) {
            LibraryQrResult.Fail("取得 QR 失敗，請稍後再試")
        } finally {
            conn?.disconnect()
        }
    }
}
