package com.hongpu.autosilent.update

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.hongpu.autosilent.BuildConfig
import com.hongpu.autosilent.core.Ui
import kotlin.concurrent.thread

/** 首頁上的「版本／更新」卡片。 */
class UpdateCard(private val a: Activity) {
    val view: LinearLayout = Ui.card(a, Color.rgb(232, 240, 254))
    private val title = TextView(a).apply { textSize = 16f; setTypeface(typeface, android.graphics.Typeface.BOLD) }
    private val detail = TextView(a).apply { textSize = 14f; setTextColor(Color.DKGRAY) }
    private val action: Button = Ui.button(a, "檢查更新") { onAction() }
    private var latest: UpdateInfo? = null
    private var busy = false
    private var waitingForPermission = false

    init {
        view.addView(title); view.addView(detail); view.addView(action)
        showIdle("目前版本 v${BuildConfig.VERSION_NAME}", "")
    }

    private fun showIdle(t: String, d: String, btn: String = "檢查更新") {
        title.text = t; detail.text = d
        detail.visibility = if (d.isEmpty()) View.GONE else View.VISIBLE
        action.text = btn; action.isEnabled = true
    }

    fun onResume() {
        if (waitingForPermission && a.packageManager.canRequestPackageInstalls()) {
            waitingForPermission = false
            latest?.let { download(it) }
        }
    }

    fun check(silent: Boolean) {
        if (busy) return
        busy = true
        if (!silent) { title.text = "檢查更新中…"; action.isEnabled = false }
        thread {
            val r = runCatching { Updater.fetchLatest() }
            a.runOnUiThread {
                busy = false
                r.onSuccess { info ->
                    if (Updater.isNewer(info)) {
                        latest = info
                        showIdle("🆕 有新版本 v${info.versionName}（目前 v${BuildConfig.VERSION_NAME}）",
                            info.changelog, "一鍵更新")
                    } else {
                        latest = null
                        showIdle("✅ 已是最新版本 v${BuildConfig.VERSION_NAME}", "")
                    }
                }.onFailure { e ->
                    if (silent) showIdle("目前版本 v${BuildConfig.VERSION_NAME}", "")
                    else showIdle("無法檢查更新", "請確認網路連線（${e.message}）")
                }
            }
        }
    }

    private fun onAction() {
        val info = latest
        if (info == null) { check(silent = false); return }
        if (!a.packageManager.canRequestPackageInstalls()) {
            waitingForPermission = true
            Ui.toast(a, "第一次更新：請開啟「允許安裝不明應用程式」，再按返回")
            try {
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            } catch (_: Exception) {
                a.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            }
            return
        }
        download(info)
    }

    private fun download(info: UpdateInfo) {
        if (busy) return
        busy = true
        action.isEnabled = false
        title.text = "下載中…"
        thread {
            val r = runCatching {
                val f = Updater.download(a, info) { p ->
                    a.runOnUiThread { title.text = if (p >= 0) "下載中… $p%" else "下載中…" }
                }
                a.runOnUiThread { title.text = "準備安裝…" }
                Updater.install(a, f)
            }
            a.runOnUiThread {
                busy = false
                r.onSuccess {
                    showIdle("請在系統視窗按「更新」", "安裝完成後 App 會重新開啟為新版本。", "重新下載")
                }.onFailure { e ->
                    showIdle("更新失敗", e.message ?: "未知錯誤", "再試一次")
                }
            }
        }
    }
}
