package com.hongpu.autosilent.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.hongpu.autosilent.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val changelog: String,
)

/** 讀取 version.json、下載 APK、交給系統安裝程式。全部在背景執行緒呼叫。 */
object Updater {
    /** apkUrl 必須以此開頭（只接受自己 repo 的 Release）。 */
    private const val APK_PREFIX = "https://github.com/Aaron-2032/hongpu-toolbox/releases/download/"
    /** 允許的主機（GitHub 及其下載用 CDN）。 */
    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )
    private const val MAX_APK_BYTES = 100L * 1024 * 1024

    private fun checkUrl(u: URL) {
        if (u.protocol != "https") throw Exception("拒絕非 HTTPS 連線")
        if (u.host.lowercase() !in ALLOWED_HOSTS) throw Exception("拒絕不明來源：${u.host}")
    }

    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(6) {
            checkUrl(u)
            val conn = (u.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000; readTimeout = 30000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "hongpu-toolbox/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: throw Exception("轉址失敗")
                conn.disconnect(); u = URL(u, loc); return@repeat
            }
            if (code != 200) { conn.disconnect(); throw Exception("伺服器回應 $code") }
            return conn
        }
        throw Exception("轉址次數過多")
    }

    fun fetchLatest(): UpdateInfo {
        val text = open(BuildConfig.UPDATE_URL).inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        val j = JSONObject(text)
        val apkUrl = j.getString("apkUrl")
        if (!apkUrl.startsWith(APK_PREFIX)) throw Exception("更新檔位址不正確")
        return UpdateInfo(
            j.getInt("versionCode"), j.getString("versionName"), apkUrl,
            j.getString("sha256").also { require(Regex("[0-9a-fA-F]{64}").matches(it)) { "缺少檔案雜湊" } },
            j.optString("changelog", ""),
        )
    }

    fun isNewer(info: UpdateInfo) = info.versionCode > BuildConfig.VERSION_CODE

    /** 下載到 App 快取資料夾。progress 回報 0..100（不知道大小時為 -1）。 */
    fun download(c: Context, info: UpdateInfo, progress: (Int) -> Unit): File {
        val dir = File(c.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "update-${info.versionCode}.apk")
        val conn = open(info.apkUrl)
        val total = conn.contentLengthLong
        if (total > MAX_APK_BYTES) { conn.disconnect(); throw Exception("更新檔過大") }
        val md = MessageDigest.getInstance("SHA-256")
        conn.inputStream.use { input ->
            out.outputStream().use { os ->
                val buf = ByteArray(64 * 1024); var done = 0L; var last = -2
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    os.write(buf, 0, n); md.update(buf, 0, n); done += n
                    if (done > MAX_APK_BYTES) throw Exception("更新檔過大")
                    val p = if (total > 0) (done * 100 / total).toInt() else -1
                    if (p != last) { last = p; progress(p) }
                }
            }
        }
        val hash = md.digest().joinToString("") { "%02x".format(it) }
        if (!hash.equals(info.sha256, ignoreCase = true)) {
            out.delete(); throw Exception("檔案驗證失敗（下載不完整），請再試一次")
        }
        verifyArchive(c, out)
        return out
    }

    /** 安裝前再檢查：套件名稱相同、版本較新、簽章與目前 App 相同（系統安裝時也會再驗一次）。 */
    @Suppress("DEPRECATION")
    private fun verifyArchive(c: Context, apk: File) {
        val pm = c.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val archive = pm.getPackageArchiveInfo(apk.path, flags)
            ?: run { apk.delete(); throw Exception("更新檔格式錯誤") }
        val fail = { msg: String -> apk.delete(); throw Exception(msg) }
        if (archive.packageName != c.packageName) fail("更新檔不是本 App")
        val code = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else @Suppress("DEPRECATION") archive.versionCode.toLong()
        if (code <= BuildConfig.VERSION_CODE.toLong()) fail("更新檔版本沒有比較新")
        if (Build.VERSION.SDK_INT >= 28) {
            val mine = pm.getPackageInfo(c.packageName, flags).signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
            val theirs = archive.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
            if (mine == null || theirs == null || mine != theirs) fail("更新檔簽章不符，已拒絕安裝")
        }
    }

    /** 用系統 PackageInstaller 安裝；系統會跳出「要更新這個應用程式嗎？」讓使用者按「更新」。 */
    fun install(c: Context, apk: File) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("base.apk", 0, apk.length()).use { os ->
                apk.inputStream().use { it.copyTo(os) }
                s.fsync(os)
            }
            val intent = Intent(c, InstallResultReceiver::class.java)
            val sender = PendingIntent.getBroadcast(
                c, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            ).intentSender
            s.commit(sender)
        }
    }
}
