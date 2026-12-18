package com.hongpu.autosilent.features.spotify

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.speech.RecognitionService
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Spotify 連結（OAuth 2.0 Authorization Code + PKCE，不需要 client secret）與 Web API 呼叫。
 * Client ID 與權杖只存在這支手機（SharedPreferences，App 已關閉備份），不會放進原始碼。
 */
object Spotify {
    const val REDIRECT_URI = "com.hongpu.autosilent://spotify-callback"
    const val SCOPES = "user-modify-playback-state user-read-playback-state playlist-read-private playlist-read-collaborative user-library-read"
    const val SPOTIFY_PKG = "com.spotify.music"
    private const val AUTH = "https://accounts.spotify.com/authorize"
    private const val TOKEN = "https://accounts.spotify.com/api/token"
    private const val API = "https://api.spotify.com/v1"

    private fun sp(c: Context) = c.getSharedPreferences("spotify", Context.MODE_PRIVATE)

    fun clientId(c: Context) = sp(c).getString("client_id", "") ?: ""
    fun setClientId(c: Context, id: String) = sp(c).edit().putString("client_id", id.trim()).apply()
    fun isLinked(c: Context) = !sp(c).getString("refresh", null).isNullOrEmpty()

    fun unlink(c: Context) = sp(c).edit().remove("access").remove("refresh").remove("expires_at")
        .remove("verifier").remove("state").remove("scope").remove("scope_ver").remove("scope_forbidden").apply()

    /** 這次連結時要求的權限版本（v2.13 = 2，加入已按讚的歌曲）。 */
    fun scopeVersion(c: Context) = sp(c).getInt("scope_ver", 0)
    /** /me/tracks 或 /me/playlists 回 403 時記下來，設定頁會提示重新連結。 */
    fun markForbidden(c: Context) = sp(c).edit().putBoolean("scope_forbidden", true).apply()
    fun needsRelink(c: Context) = ScopeVersion.needsRelink(isLinked(c), scope(c), sp(c).getBoolean("scope_forbidden", false))

    /** 目前授權的權限（v2.9 以前連結的沒有記錄 → 視為沒有私人歌單權限）。 */
    fun scope(c: Context) = sp(c).getString("scope", "") ?: ""
    fun hasPlaylistScope(c: Context) = ScopeRules.hasPrivatePlaylists(scope(c))
    private fun saveScope(c: Context, resp: String) {
        val sc = try { org.json.JSONObject(resp).optString("scope") } catch (_: Exception) { "" }
        if (sc.isNotEmpty()) sp(c).edit().putString("scope", sc).apply()
    }

    fun summary(c: Context): String = when {
        !isLinked(c) -> "尚未連結 Spotify"
        !Assistant.isDefault(c) -> "已連結・尚未設為預設語音助理"
        else -> "已連結・說歌名、下一首 X、換歌單"
    }

    // ---------- OAuth ----------

    /** 產生登入網址並記住這次的 verifier/state。 */
    fun authorizeUri(c: Context): Uri {
        val verifier = Pkce.verifier(); val state = Pkce.state()
        sp(c).edit().putString("verifier", verifier).putString("state", state).apply()
        return Uri.parse(AUTH).buildUpon()
            .appendQueryParameter("client_id", clientId(c))
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", Pkce.challenge(verifier))
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("state", state)
            .build()
    }

    /** 處理登入回來的網址（在背景執行緒呼叫）。成功回傳 null，失敗回傳錯誤訊息。 */
    fun handleCallback(c: Context, uri: Uri): String? {
        val err = uri.getQueryParameter("error")
        if (err != null) return if (err == "access_denied") "你取消了授權" else "Spotify 回傳錯誤：$err"
        val state = uri.getQueryParameter("state")
        val saved = sp(c).getString("state", null)
        if (saved == null || state != saved) return "登入狀態不符，請重新按「登入並連結 Spotify」"
        val code = uri.getQueryParameter("code") ?: return "沒有收到授權碼"
        val verifier = sp(c).getString("verifier", null) ?: return "找不到登入資料，請重試"
        return try {
            val body = form("grant_type" to "authorization_code", "code" to code, "redirect_uri" to REDIRECT_URI,
                "client_id" to clientId(c), "code_verifier" to verifier)
            val (status, resp) = http("POST", TOKEN, null, body, "application/x-www-form-urlencoded")
            if (status !in 200..299) return "換取權杖失敗（$status）：" + SpotifyParse.errorReason(resp).ifEmpty { resp.take(120) }
            save(c, SpotifyParse.token(resp, System.currentTimeMillis()))
            saveScope(c, resp)
            sp(c).edit().remove("verifier").remove("state").remove("scope_forbidden").putInt("scope_ver", ScopeVersion.CURRENT).apply()
            null
        } catch (e: Exception) { "連線失敗：${e.message}" }
    }

    private fun save(c: Context, t: TokenSet) = sp(c).edit().putString("access", t.access)
        .putString("refresh", t.refresh).putLong("expires_at", t.expiresAt).apply()

    /** 取得有效的 access token（快到期就自動更新）。 */
    @Synchronized
    fun accessToken(c: Context, forceRefresh: Boolean = false): String {
        val p = sp(c)
        val access = p.getString("access", null)
        val refresh = p.getString("refresh", null) ?: throw IOException("尚未連結 Spotify")
        if (!forceRefresh && access != null && !TokenRules.needsRefresh(p.getLong("expires_at", 0), System.currentTimeMillis())) return access
        val (status, resp) = http("POST", TOKEN, null,
            form("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId(c)),
            "application/x-www-form-urlencoded")
        if (status == 400 || status == 401) { unlink(c); throw IOException("Spotify 連結已失效，請重新登入") }
        if (status !in 200..299) throw IOException("更新權杖失敗（$status）")
        val t = SpotifyParse.token(resp, System.currentTimeMillis(), refresh)
        save(c, t)
        saveScope(c, resp)
        return t.access
    }

    // ---------- Web API ----------

    /** 帶權杖呼叫 API；401 時自動更新權杖再試一次。 */
    private fun api(c: Context, method: String, path: String, body: String? = null): Pair<Int, String> {
        var r = http(method, API + path, accessToken(c), body, "application/json")
        if (r.first == 401) r = http(method, API + path, accessToken(c, forceRefresh = true), body, "application/json")
        return r
    }

    /** GET 一個 API 路徑或 Spotify 回的完整 next 網址（分頁）。 */
    fun get(c: Context, pathOrUrl: String): Pair<Int, String> =
        api(c, "GET", if (pathOrUrl.startsWith(API)) pathOrUrl.removePrefix(API) else pathOrUrl)

    fun search(c: Context, q: String): List<Track> {
        val (status, resp) = api(c, "GET", "/search?q=" + enc(q) + "&type=track&market=TW&limit=5")
        if (status == 429) throw IOException("Spotify 請求太頻繁，請稍後再試")
        if (status !in 200..299) throw IOException("搜尋失敗（$status）")
        return SpotifyParse.tracks(resp)
    }

    enum class Play { OK, NO_DEVICE }

    /** 播放；沒有使用中的裝置時，找手機裝置再試。 */
    fun play(c: Context, uri: String): Play {
        val body = "{\"uris\":[\"$uri\"]}"
        val (s1, r1) = api(c, "PUT", "/me/player/play", body)
        if (s1 in 200..299) return Play.OK
        if (s1 == 403) throw IOException("Spotify 拒絕播放（需要 Premium）：" + SpotifyParse.errorReason(r1))
        if (s1 != 404) throw IOException("播放失敗（$s1）" + SpotifyParse.errorReason(r1).let { if (it.isEmpty()) "" else "：$it" })
        return if (playOnAnyDevice(c, body)) Play.OK else Play.NO_DEVICE
    }

    fun playOnAnyDevice(c: Context, body: String): Boolean {
        val (ds, dr) = api(c, "GET", "/me/player/devices")
        if (ds !in 200..299) return false
        val id = SpotifyParse.pickDevice(dr) ?: return false
        val (s2, _) = api(c, "PUT", "/me/player/play?device_id=" + enc(id), body)
        return s2 in 200..299
    }

    // ---------- 待播序列、歌單、歌手、播放控制 ----------

    enum class Ctl { OK, NO_DEVICE }

    private fun check(status: Int, resp: String, what: String) {
        if (status == 429) throw IOException("Spotify 請求太頻繁，請稍後再試")
        if (status == 403) throw IOException("Spotify 拒絕$what（需要 Premium）" + SpotifyParse.errorReason(resp).let { if (it.isEmpty()) "" else "：$it" })
        if (status !in 200..299) throw IOException("${what}失敗（$status）" + SpotifyParse.errorReason(resp).let { if (it.isEmpty()) "" else "：$it" })
    }

    /** 加入待播序列（POST /me/player/queue）。沒有使用中裝置回 NO_DEVICE。 */
    fun queue(c: Context, uri: String): Ctl {
        var (s, r) = api(c, "POST", "/me/player/queue?uri=" + enc(uri))
        if (s >= 500) { Thread.sleep(400); api(c, "POST", "/me/player/queue?uri=" + enc(uri)).let { s = it.first; r = it.second } } // 暫時性錯誤重試一次
        if (s == 404) return Ctl.NO_DEVICE
        check(s, r, "加入待播"); return Ctl.OK
    }

    fun next(c: Context) = control(c, "POST", "/me/player/next", "切到下一首")
    fun previous(c: Context) = control(c, "POST", "/me/player/previous", "回上一首")
    fun pause(c: Context) = control(c, "PUT", "/me/player/pause", "暫停")

    /** 繼續播放；沒有使用中裝置時，找手機裝置繼續。 */
    fun resume(c: Context): Ctl {
        val (s, r) = api(c, "PUT", "/me/player/play")
        if (s == 404) {
            val (ds, dr) = api(c, "GET", "/me/player/devices")
            val id = if (ds in 200..299) SpotifyParse.pickDevice(dr) else null
            if (id == null) return Ctl.NO_DEVICE
            val (s2, r2) = api(c, "PUT", "/me/player/play?device_id=" + enc(id))
            check(s2, r2, "繼續播放"); return Ctl.OK
        }
        check(s, r, "繼續播放"); return Ctl.OK
    }

    private fun control(c: Context, method: String, path: String, what: String): Ctl {
        val (s, r) = api(c, method, path)
        if (s == 404) return Ctl.NO_DEVICE
        check(s, r, what); return Ctl.OK
    }

    /** 播放整個歌單／歌手（context_uri）。[offsetPosition]：從第幾首開始（0 起算；已按讚的歌曲不支援，會自動不帶）。 */
    fun playContext(c: Context, contextUri: String, offsetPosition: Int? = null, offsetUri: String? = null): Play {
        val body = PlaybackBodies.context(contextUri, offsetPosition, offsetUri)
        val withOffset = body.contains("\"offset\"")
        val (s1, r1) = api(c, "PUT", "/me/player/play", body)
        if (s1 in 200..299) return Play.OK
        // 帶 offset 被 Spotify 拒絕（例如清單變短、不支援）→ 改成不帶 offset 再播一次
        if (withOffset && s1 !in setOf(401, 403, 404, 429)) return playContext(c, contextUri, null)
        if (s1 != 404) check(s1, r1, "播放")
        if (playOnAnyDevice(c, body)) return Play.OK
        if (withOffset && playOnAnyDevice(c, PlaybackBodies.context(contextUri, null))) return Play.OK
        return Play.NO_DEVICE
    }

    /** v2.20：最新按讚的那首（已按讚清單最上面那首）的 uri；查不到回 null。 */
    fun newestLikedTrackUri(c: Context): String? = try {
        val (s, r) = api(c, "GET", "/me/tracks?limit=1&market=from_token")
        if (s == 200) org.json.JSONObject(r).optJSONArray("items")?.optJSONObject(0)?.optJSONObject("track")
            ?.optString("uri")?.takeIf { it.startsWith("spotify:track:") } else null
    } catch (_: Exception) { null }

    // ---------- v2.14：隨機播放、循環、從頭播（都屬於 user-modify-playback-state，不需要重新連結） ----------

    /** 目前使用中（或最近使用）的裝置 id；沒有就 null。 */
    private fun activeDeviceId(c: Context): String? = try {
        val (s, r) = api(c, "GET", "/me/player")
        if (s == 200) org.json.JSONObject(r).optJSONObject("device")?.optString("id")?.takeIf { it.isNotEmpty() } else null
    } catch (_: Exception) { null }

    /** PUT 播放設定；沒有使用中裝置時帶上裝置 id 再試（先用目前播放器的裝置，再用裝置清單）。 */
    private fun putSetting(c: Context, path: String, what: String): Ctl {
        var (s, r) = api(c, "PUT", path)
        if (s == 404) {
            val id = activeDeviceId(c) ?: run {
                val (ds, dr) = api(c, "GET", "/me/player/devices")
                if (ds in 200..299) SpotifyParse.pickDevice(dr) else null
            } ?: return Ctl.NO_DEVICE
            api(c, "PUT", path + "&device_id=" + enc(id)).let { s = it.first; r = it.second }
            if (s == 404) return Ctl.NO_DEVICE
        }
        check(s, r, what); return Ctl.OK
    }

    fun setShuffle(c: Context, on: Boolean): Ctl = putSetting(c, "/me/player/shuffle?state=$on", if (on) "開啟隨機播放" else "關閉隨機播放")

    /** [mode]：track（單曲循環）／context（清單循環）／off。 */
    fun setRepeatMode(c: Context, mode: String): Ctl {
        val m = if (mode in setOf("track", "context", "off")) mode else "off"
        return putSetting(c, "/me/player/repeat?state=$m", "設定循環")
    }

    /**
     * 跳到指定位置（預設 0＝這首從頭）。暫停中 Spotify 只會移動位置、不會自動開始播，
     * 所以暫停時順手繼續播放。沒有使用中裝置回 NO_DEVICE。
     */
    fun seekToPosition(c: Context, positionMs: Long = 0): Ctl {
        var paused = false
        try {
            val (ps, pr) = api(c, "GET", "/me/player")
            if (ps == 200) paused = !org.json.JSONObject(pr).optBoolean("is_playing", true)
        } catch (_: Exception) {}
        val (s, r) = api(c, "PUT", "/me/player/seek?position_ms=$positionMs")
        if (s == 404) return Ctl.NO_DEVICE
        check(s, r, "從頭播放")
        if (paused) try { resume(c) } catch (_: Exception) {}
        return Ctl.OK
    }

    /** 自己的歌單（需要 playlist-read-private；舊連結會 403 → 回 null，改用公開搜尋）。 */
    fun myPlaylists(c: Context): List<Playlist>? {
        val (s, r) = api(c, "GET", "/me/playlists?limit=50")
        if (s !in 200..299) return null
        return SpotifyLists.playlists(r)
    }

    fun searchPlaylists(c: Context, q: String): List<Playlist> {
        val (s, r) = api(c, "GET", "/search?q=" + enc(q) + "&type=playlist&market=TW&limit=5")
        check(s, r, "搜尋歌單"); return SpotifyLists.playlists(r)
    }

    fun searchArtists(c: Context, q: String): List<Artist> {
        val (s, r) = api(c, "GET", "/search?q=" + enc(q) + "&type=artist&market=TW&limit=5")
        check(s, r, "搜尋歌手"); return SpotifyLists.artists(r)
    }

    fun spotifyInstalled(c: Context) = try { c.packageManager.getPackageInfo(SPOTIFY_PKG, 0); true } catch (_: Exception) { false }

    // ---------- HTTP ----------

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun form(vararg kv: Pair<String, String>) = kv.joinToString("&") { enc(it.first) + "=" + enc(it.second) }

    internal fun http(method: String, url: String, token: String?, body: String?, type: String,
                      timeoutMs: Int = 0, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            if (timeoutMs > 0) { conn.connectTimeout = timeoutMs; conn.readTimeout = timeoutMs }
            else { conn.connectTimeout = 8000; conn.readTimeout = 10000 }
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", type)
                conn.outputStream.use { it.write(body.toByteArray()) }
            } else if (method == "PUT" || method == "POST") {
                conn.doOutput = true; conn.setFixedLengthStreamingMode(0)
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return code to text
        } finally { conn.disconnect() }
    }
}

/** 系統語音辨識服務：列出手機上所有引擎（需要 manifest 的 <queries>），排除自己，依優先順序排好。 */
object Recognizers {
    fun all(c: Context): List<Engine> =
        c.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .mapNotNull { it.serviceInfo }.filter { it.exported || it.packageName == c.packageName }
            .map { Engine(it.packageName, it.name) }

    fun ranked(c: Context): List<Engine> = RecognizerRank.rank(all(c), c.packageName)

    fun pick(c: Context): ComponentName? = ranked(c).firstOrNull()?.let { ComponentName(it.pkg, it.cls) }

    /** 設定頁顯示用：目前偵測到的引擎。 */
    fun describe(c: Context): String {
        val r = ranked(c)
        if (r.isEmpty()) return "找不到（請安裝或啟用 Google App）"
        val extra = r.drop(1).take(3).joinToString("、") { RecognizerRank.label(it.pkg) }
        return RecognizerRank.label(r[0].pkg) + (if (extra.isNotEmpty()) "（備用：$extra）" else "")
    }
}

object Assistant {
    /** 是否已是預設數位助理（讀系統設定；部分手機讀不到時回傳 false）。 */
    fun isDefault(c: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = c.getSystemService(android.app.role.RoleManager::class.java)
            rm != null && rm.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)
        } else {
            val v = android.provider.Settings.Secure.getString(c.contentResolver, "assistant") ?: ""
            v.startsWith(c.packageName + "/")
        }
    } catch (_: Exception) { false }

    fun openSettings(c: Context) {
        val intents = listOf(
            Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(android.provider.Settings.ACTION_SETTINGS),
        )
        for (i in intents) try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
    }
}
