package com.hongpu.autosilent.update

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import com.hongpu.autosilent.BuildConfig
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui
import kotlin.concurrent.thread

/** 首頁上的「軟體更新」分組（類似 iOS 設定 › 一般 › 軟體更新）。 */
class UpdateCard(private val a: Activity, parent: LinearLayout) {
    private val group = Ui.group(a, parent, "軟體更新", null)
    private val action = Ui.tintedButton(a, "檢查更新") { onAction() }
    private val row = Ui.row(a, R.drawable.ic_download, Ui.gray(a), "小工具箱 v${BuildConfig.VERSION_NAME}", null, action)
    private var latest: UpdateInfo? = null
    private var busy = false
    private var waitingForPermission = false

    init {
        group.add(row.view)
        showIdle("小工具箱 v${BuildConfig.VERSION_NAME}", null)
    }

    private fun showIdle(t: String, d: String?, btn: String = "檢查更新", highlight: Boolean = false) {
        row.title.text = t; Ui.setSubtitle(row, d)
        action.text = btn; action.isEnabled = true; action.alpha = 1f
        row.view.getChildAt(0)?.let { badge ->
            (badge.background as? android.graphics.drawable.GradientDrawable)?.setColor(if (highlight) Ui.blue(a) else Ui.gray(a))
        }
    }

    private fun busyUi(t: String) { row.title.text = t; action.isEnabled = false; action.alpha = 0.5f }

    fun onResume() {
        if (waitingForPermission && a.packageManager.canRequestPackageInstalls()) {
            waitingForPermission = false
            latest?.let { download(it) }
        }
    }

    fun check(silent: Boolean) {
        if (busy) return
        busy = true
        if (!silent) busyUi("檢查更新中…")
        thread {
            val r = runCatching { Updater.fetchLatest() }
            a.runOnUiThread {
                busy = false
                r.onSuccess { info ->
                    if (Updater.isNewer(info)) {
                        latest = info
                        showIdle("有新版本 v${info.versionName}", info.changelog, "更新", highlight = true)
                    } else {
                        latest = null
                        showIdle("小工具箱 v${BuildConfig.VERSION_NAME}", "已是最新版本")
                    }
                }.onFailure { e ->
                    if (silent) showIdle("小工具箱 v${BuildConfig.VERSION_NAME}", null)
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
        busyUi("下載中…")
        thread {
            val r = runCatching {
                val f = Updater.download(a, info) { p ->
                    a.runOnUiThread { row.title.text = if (p >= 0) "下載中… $p%" else "下載中…" }
                }
                a.runOnUiThread { row.title.text = "準備安裝…" }
                Updater.install(a, f)
            }
            a.runOnUiThread {
                busy = false
                r.onSuccess {
                    showIdle("請在系統視窗按「更新」", "安裝完成後會自動開啟新版本。", "重新下載")
                }.onFailure { e ->
                    showIdle("更新失敗", e.message ?: "未知錯誤", "再試一次")
                }
            }
        }
    }
}
