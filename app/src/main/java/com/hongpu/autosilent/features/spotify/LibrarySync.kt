package com.hongpu.autosilent.features.spotify

import android.content.Context
import android.os.Build
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** 個人歌庫快取：存在 App 私有目錄（filesDir/spotify_library_cache.json），不會備份或上傳。 */
object LibraryStore {
    private const val FILE = "spotify_library_cache.json"
    @Volatile private var mem: LibraryCache? = null

    private fun file(c: Context) = File(c.filesDir, FILE)

    @Synchronized
    fun load(c: Context): LibraryCache {
        mem?.let { return it }
        val f = file(c)
        val v = if (f.exists()) LibraryCache.fromJson(try { f.readText() } catch (_: Exception) { null }) else LibraryCache()
        mem = v
        return v
    }

    @Synchronized
    fun save(c: Context, v: LibraryCache) {
        mem = v
        try {
            val tmp = File(c.filesDir, "$FILE.tmp")
            tmp.writeText(v.toJson())
            if (!tmp.renameTo(file(c))) { file(c).writeText(v.toJson()); tmp.delete() }
        } catch (_: Exception) {}
    }

    @Synchronized
    fun update(c: Context, f: (LibraryCache) -> LibraryCache): LibraryCache = f(load(c)).also { save(c, it) }

    fun clear(c: Context) { synchronized(this) { mem = null; try { file(c).delete() } catch (_: Exception) {} } }
}

/** 中文 → 無聲調拼音：Android 10+ 用系統 ICU（不增加 APK 大小），舊手機退回只比字面。 */
object AndroidPhonetic : PhoneticNormalizer {
    private val cache = object : LinkedHashMap<String, String>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 8000
    }
    private val tr: Icu? by lazy {
        if (Build.VERSION.SDK_INT < 29) null else try { Icu() } catch (_: Throwable) { null }
    }

    override fun latin(s: String): String {
        val t = tr ?: return s.lowercase()
        synchronized(cache) { cache[s]?.let { return it } }
        val out = try { t.run(s).lowercase() } catch (_: Throwable) { s.lowercase() }
        synchronized(cache) { cache[s] = out }
        return out
    }

    @android.annotation.TargetApi(29)
    private class Icu {
        private val t = android.icu.text.Transliterator.getInstance("Han-Latin; NFD; [:Nonspacing Mark:] Remove; NFC")
        @Synchronized fun run(s: String): String = t.transliterate(s)
    }
}

/** 同步「已按讚的歌曲」＋清單＋優先清單的歌（背景執行緒呼叫）。 */
object LibrarySync {
    const val MAX_LIKED = 2000
    const val MAX_PER_PLAYLIST = 1000
    const val MAX_TOTAL = 6000
    private val running = AtomicBoolean(false)
    fun isRunning() = running.get()

    class Forbidden : IOException("權限不足，請重新連結 Spotify")

    /** 回傳 null＝成功；否則錯誤訊息。[progress] 會在背景執行緒被呼叫。 */
    fun sync(c: Context, progress: (String) -> Unit = {}): String? {
        if (!running.compareAndSet(false, true)) return "正在同步中…"
        try {
            if (!Spotify.isLinked(c)) return "尚未連結 Spotify"
            progress("讀取帳號…")
            val (ms, mr) = Spotify.get(c, "/me")
            if (ms !in 200..299) return "讀取帳號失敗（$ms）"
            val (userId, _) = LibraryParse.me(mr)

            progress("讀取播放清單…")
            val playlists = ArrayList<LibPlaylist>()
            var next: String? = "/me/playlists?limit=50"
            var guard = 0
            while (next != null && guard++ < 40) {
                val (s, r) = Spotify.get(c, next)
                if (s == 403) { Spotify.markForbidden(c); return "沒有讀取個人清單的權限，請點「重新連結 Spotify」" }
                if (s !in 200..299) return "讀取播放清單失敗（$s）"
                val page = LibraryParse.playlists(r)
                playlists += page.items; next = page.next
                progress("讀取播放清單… ${playlists.size}")
            }

            val tracks = ArrayList<LibTrack>()
            var likedCount = 0
            val old = LibraryStore.load(c)
            run {
                var n: String? = "/me/tracks?limit=50&market=from_token"
                var g = 0
                while (n != null && tracks.size < MAX_LIKED && g++ < 60) {
                    val (s, r) = Spotify.get(c, n ?: break)
                    if (s == 403 || s == 401) { Spotify.markForbidden(c); return "沒有讀取已按讚歌曲的權限，請點「重新連結 Spotify」" }
                    if (s !in 200..299) break
                    val page = LibraryParse.tracks(r, PersonalLibraryMatcher.LIKED_SOURCE)
                    tracks += page.items; likedCount = page.total; n = page.next
                    progress("已按讚的歌曲… ${tracks.size}")
                }
            }

            // 先合併偏好，才知道哪些清單要納入優先搜歌
            val merged = old.mergeSynced(userId, playlists, emptyList(), likedCount, System.currentTimeMillis())
            for (p in merged.playlists.filter { it.prioritySearch }) {
                if (tracks.size >= MAX_TOTAL) break
                var n: String? = "/playlists/${p.id}/items?limit=50&market=from_token"
                var triedLegacy = false
                var got = 0; var g = 0
                while (n != null && got < MAX_PER_PLAYLIST && tracks.size < MAX_TOTAL && g++ < 30) {
                    val (s, r) = Spotify.get(c, n ?: break)
                    if ((s == 404 || s == 403) && !triedLegacy && got == 0) { triedLegacy = true; n = "/playlists/${p.id}/tracks?limit=50&market=from_token"; continue }
                    if (s !in 200..299) break
                    val page = LibraryParse.tracks(r, p.name)
                    tracks += page.items; got += page.items.size; n = page.next
                    progress("「${p.name}」… ${tracks.size}")
                }
            }
            // 用「現在」的偏好合併（同步途中使用者改了開關或關鍵字也不會被蓋掉）
            val final = LibraryStore.update(c) { cur ->
                cur.mergeSynced(userId, playlists, LibraryParse.dedupe(tracks), likedCount, System.currentTimeMillis())
            }
            progress(final.summary(System.currentTimeMillis()))
            return null
        } catch (e: Exception) {
            return e.message ?: "同步失敗"
        } finally { running.set(false) }
    }
}
