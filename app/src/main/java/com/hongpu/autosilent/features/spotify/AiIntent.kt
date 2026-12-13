package com.hongpu.autosilent.features.spotify

import android.content.Context
import android.os.SystemClock

/** 語音點歌的本機設定（只存在這支手機；App 已關閉備份與換機轉移）。 */
object VoicePrefs {
    enum class Provider(val key: String, val label: String) { OFF("off", "關閉"), GEMINI("gemini", "Gemini"), OPENAI("openai", "OpenAI") }

    private fun sp(c: Context) = c.getSharedPreferences("voice", Context.MODE_PRIVATE)
    fun p(c: Context) = sp(c)

    /** 說完 OK 才結束收音（預設開）。 */
    fun stopWord(c: Context) = sp(c).getBoolean("stop_word", true)
    fun setStopWord(c: Context, on: Boolean) = sp(c).edit().putBoolean("stop_word", on).apply()

    fun provider(c: Context) = Provider.values().firstOrNull { it.key == sp(c).getString("ai_provider", "off") } ?: Provider.OFF
    fun setProvider(c: Context, p: Provider) = sp(c).edit().putString("ai_provider", p.key).apply()

    fun apiKey(c: Context, p: Provider) = sp(c).getString("ai_key_" + p.key, "") ?: ""
    fun setApiKey(c: Context, p: Provider, key: String) = sp(c).edit().putString("ai_key_" + p.key, key.trim()).apply()

    fun aiReady(c: Context) = provider(c) != Provider.OFF && apiKey(c, provider(c)).isNotEmpty()
}

/**
 * 選填的 AI 語意辨識。任何失敗（沒網路、逾時、金鑰錯、回傳不是 JSON）都回 null，
 * 由呼叫端改用內建規則 → 切歌、暫停等基本指令永遠能用。
 */
object AiIntent {
    const val GEMINI_MODEL = "gemini-3.5-flash-lite"
    const val OPENAI_MODEL = "gpt-6-luna"
    private const val OPENAI_FALLBACK_MODEL = "gpt-4o-mini"
    private const val TIMEOUT_MS = 4000

    /** 回傳 (指令, 錯誤說明)。 */
    fun parse(c: Context, candidates: List<String>): Pair<VoiceIntent?, String?> = parse(c, AiIntentParse.userContent(candidates))

    fun parse(c: Context, text: String): Pair<VoiceIntent?, String?> {
        val p = VoicePrefs.provider(c)
        val key = VoicePrefs.apiKey(c, p)
        if (p == VoicePrefs.Provider.OFF || key.isEmpty()) return null to null
        val started = SystemClock.elapsedRealtime()
        return try {
            when (p) {
                VoicePrefs.Provider.GEMINI -> {
                    val (s, r) = Spotify.http("POST",
                        "https://generativelanguage.googleapis.com/v1beta/models/$GEMINI_MODEL:generateContent",
                        null, AiIntentParse.geminiBody(text), "application/json", TIMEOUT_MS, mapOf("x-goog-api-key" to key))
                    if (s !in 200..299) null to "Gemini 回應 $s" else AiIntentParse.parseResponse(r).let { it to (if (it == null) "Gemini 回傳格式不符" else null) }
                }
                VoicePrefs.Provider.OPENAI -> {
                    val url = "https://api.openai.com/v1/chat/completions"
                    val auth = mapOf("Authorization" to "Bearer $key")
                    var (s, r) = Spotify.http("POST", url, null, AiIntentParse.openAiBody(OPENAI_MODEL, text, true), "application/json", TIMEOUT_MS, auth)
                    // 帳號沒有新模型權限時，時間還夠就退回舊的小模型
                    if ((s == 400 || s == 404) && SystemClock.elapsedRealtime() - started < 1500) {
                        val r2 = Spotify.http("POST", url, null, AiIntentParse.openAiBody(OPENAI_FALLBACK_MODEL, text, false), "application/json", TIMEOUT_MS, auth)
                        s = r2.first; r = r2.second
                    }
                    if (s !in 200..299) null to "OpenAI 回應 $s" else AiIntentParse.parseResponse(r).let { it to (if (it == null) "OpenAI 回傳格式不符" else null) }
                }
                else -> null to null
            }
        } catch (e: java.net.SocketTimeoutException) { null to "AI 逾時" }
        catch (e: Exception) { null to "AI 連線失敗" }
    }
}
