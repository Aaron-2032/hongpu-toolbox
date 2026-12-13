package com.hongpu.autosilent.features.spotify

import org.json.JSONArray
import org.json.JSONObject

/** 純邏輯（可單元測試）：個人歌庫快取的資料模型、JSON 讀寫、Spotify 分頁回應解析、語音關鍵字。 */

data class LibPlaylist(
    val id: String,
    val uri: String,
    val name: String,
    val trackCount: Int = 0,
    val ownerName: String = "",
    val ownerId: String = "",
    /** 納入優先搜歌（同步時把這個清單的歌也建進索引）。 */
    val prioritySearch: Boolean = false,
    /** 自訂語音關鍵字（例如 Your Top Songs 2026 → 2026、年度）。 */
    val aliases: List<String> = emptyList(),
)

data class LibTrack(val uri: String, val name: String, val artists: String, val sourceName: String) {
    val id: String get() = uri.substringAfterLast(':')
    fun toTrack() = Track(id, uri, name, artists)
}

data class LibraryCache(
    val userId: String = "",
    val playlists: List<LibPlaylist> = emptyList(),
    val tracks: List<LibTrack> = emptyList(),
    val includeLikedSongs: Boolean = true,
    val onlyMyPlaylists: Boolean = true,
    val likedAliases: List<String> = emptyList(),
    val likedCount: Int = 0,
    val lastSyncedAt: Long = 0,
) {
    val isEmpty: Boolean get() = playlists.isEmpty() && tracks.isEmpty()

    /** 「已按讚的歌曲」可以直接播放的 context。 */
    val likedContextUri: String? get() = if (userId.isEmpty()) null else "spotify:user:$userId:collection"

    fun isStale(now: Long, maxAgeMs: Long = 24 * 3600_000L) = lastSyncedAt <= 0 || now - lastSyncedAt > maxAgeMs

    /** 新同步的清單沿用舊的偏好（依 id）；新清單：自己建立的預設納入優先搜歌。 */
    fun mergeSynced(userId: String, fresh: List<LibPlaylist>, tracks: List<LibTrack>, likedCount: Int, now: Long): LibraryCache {
        val old = playlists.associateBy { it.id }
        val merged = fresh.map { p ->
            val o = old[p.id]
            if (o != null) p.copy(prioritySearch = o.prioritySearch, aliases = o.aliases)
            else p.copy(prioritySearch = userId.isNotEmpty() && p.ownerId == userId)
        }
        return copy(userId = userId, playlists = merged, tracks = tracks, likedCount = likedCount, lastSyncedAt = now)
    }

    fun summary(now: Long): String {
        if (lastSyncedAt <= 0) return "尚未同步"
        return "已索引 ${tracks.size} 首歌曲 · ${playlists.size} 個清單 · ${LibraryText.ago(now - lastSyncedAt)}"
    }

    fun toJson(): String = JSONObject().apply {
        put("v", 1)
        put("userId", userId)
        put("includeLikedSongs", includeLikedSongs)
        put("onlyMyPlaylists", onlyMyPlaylists)
        put("likedAliases", JSONArray(likedAliases))
        put("likedCount", likedCount)
        put("lastSyncedAt", lastSyncedAt)
        put("playlists", JSONArray().apply {
            playlists.forEach { p ->
                put(JSONObject().put("id", p.id).put("uri", p.uri).put("name", p.name).put("trackCount", p.trackCount)
                    .put("ownerName", p.ownerName).put("ownerId", p.ownerId).put("prioritySearch", p.prioritySearch)
                    .put("aliases", JSONArray(p.aliases)))
            }
        })
        put("tracks", JSONArray().apply {
            tracks.forEach { t -> put(JSONObject().put("u", t.uri).put("n", t.name).put("a", t.artists).put("s", t.sourceName)) }
        })
    }.toString()

    companion object {
        fun fromJson(s: String?): LibraryCache = try {
            val o = JSONObject(s!!)
            fun strs(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
            val pls = o.optJSONArray("playlists")
            val trs = o.optJSONArray("tracks")
            LibraryCache(
                userId = o.optString("userId"),
                includeLikedSongs = o.optBoolean("includeLikedSongs", true),
                onlyMyPlaylists = o.optBoolean("onlyMyPlaylists", true),
                likedAliases = strs(o.optJSONArray("likedAliases")),
                likedCount = o.optInt("likedCount"),
                lastSyncedAt = o.optLong("lastSyncedAt"),
                playlists = if (pls == null) emptyList() else (0 until pls.length()).mapNotNull { i ->
                    val p = pls.optJSONObject(i) ?: return@mapNotNull null
                    val id = p.optString("id"); if (id.isEmpty()) return@mapNotNull null
                    LibPlaylist(id, p.optString("uri"), p.optString("name"), p.optInt("trackCount"), p.optString("ownerName"),
                        p.optString("ownerId"), p.optBoolean("prioritySearch"), strs(p.optJSONArray("aliases")))
                },
                tracks = if (trs == null) emptyList() else (0 until trs.length()).mapNotNull { i ->
                    val t = trs.optJSONObject(i) ?: return@mapNotNull null
                    val u = t.optString("u"); if (!u.startsWith("spotify:track:")) return@mapNotNull null
                    LibTrack(u, t.optString("n"), t.optString("a"), t.optString("s"))
                },
            )
        } catch (_: Exception) { LibraryCache() }
    }
}

object LibraryText {
    fun ago(ms: Long): String = when {
        ms < 90_000 -> "剛剛更新"
        ms < 3600_000 -> "${ms / 60_000} 分鐘前更新"
        ms < 86_400_000 -> "${ms / 3600_000} 小時前更新"
        else -> "${ms / 86_400_000} 天前更新"
    }
}

/** 語音關鍵字：逗號（全形／半形）、頓號、分號分隔；去空白、去重複（不分大小寫）。 */
object Aliases {
    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = HashSet<String>()
        return raw.split(Regex("[,，、;；\\n]+")).map { it.trim() }.filter { it.isNotEmpty() && seen.add(it.lowercase()) }
    }
    fun format(list: List<String>) = list.joinToString(", ")
}

/** Spotify Web API 分頁回應解析（/me/playlists、/me/tracks、/playlists/{id}/items 或 /tracks）。 */
object LibraryParse {
    data class Page<T>(val items: List<T>, val next: String?, val total: Int)

    private fun next(o: JSONObject) = o.optString("next").takeIf { it.isNotEmpty() && it != "null" }

    fun me(json: String): Pair<String, String> = JSONObject(json).let { it.optString("id") to it.optString("display_name") }

    fun playlists(json: String): Page<LibPlaylist> {
        val o = JSONObject(json)
        val items = o.optJSONArray("items") ?: return Page(emptyList(), null, 0)
        val list = (0 until items.length()).mapNotNull { i ->
            if (items.isNull(i)) return@mapNotNull null
            val p = items.optJSONObject(i) ?: return@mapNotNull null
            val id = p.optString("id"); val uri = p.optString("uri")
            if (id.isEmpty() || !uri.startsWith("spotify:playlist:")) return@mapNotNull null
            val owner = p.optJSONObject("owner")
            // 新版 API 用 items.total，舊版 tracks.total
            val count = p.optJSONObject("items")?.optInt("total") ?: p.optJSONObject("tracks")?.optInt("total") ?: 0
            LibPlaylist(id, uri, p.optString("name"), count, owner?.optString("display_name").orEmpty(), owner?.optString("id").orEmpty())
        }
        return Page(list, next(o), o.optInt("total", list.size))
    }

    /** 歌曲分頁：每項的歌在 item（新版）或 track（舊版）；略過 null、本機檔案、Podcast。 */
    fun tracks(json: String, source: String): Page<LibTrack> {
        val o = JSONObject(json)
        val items = o.optJSONArray("items") ?: return Page(emptyList(), null, 0)
        val list = (0 until items.length()).mapNotNull { i ->
            if (items.isNull(i)) return@mapNotNull null
            val w = items.optJSONObject(i) ?: return@mapNotNull null
            val t = w.optJSONObject("item") ?: w.optJSONObject("track") ?: return@mapNotNull null
            val uri = t.optString("uri")
            if (!uri.startsWith("spotify:track:") || t.optBoolean("is_local", false)) return@mapNotNull null
            val arr = t.optJSONArray("artists")
            val artists = if (arr == null) "" else (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name") }
                .filter { it.isNotEmpty() }.joinToString("、")
            LibTrack(uri, t.optString("name"), artists, source)
        }
        return Page(list, next(o), o.optInt("total", list.size))
    }

    /** 依 URI 去重複（先出現的來源優先，例如「已按讚的歌曲」）。 */
    fun dedupe(tracks: List<LibTrack>): List<LibTrack> {
        val seen = HashSet<String>()
        return tracks.filter { seen.add(it.uri) }
    }
}

object ScopeVersion {
    /** v2.13：加入 user-library-read（已按讚的歌曲）。 */
    const val CURRENT = 2
    val REQUIRED = listOf("playlist-read-private", "playlist-read-collaborative", "user-library-read")

    /** 舊版連結（權限不足）或 API 曾回 403 → 需要重新連結。 */
    fun needsRelink(linked: Boolean, grantedScope: String?, forbidden: Boolean): Boolean {
        if (!linked) return false
        if (forbidden) return true
        val g = grantedScope?.split(' ')?.toSet().orEmpty()
        return !REQUIRED.all { it in g }
    }
}
