package com.hongpu.autosilent.update

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.hongpu.autosilent.BuildConfig
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui
import kotlin.concurrent.thread

/** 首頁上的「軟體更新」元件（支援 Apple 分組卡片，也支援瑞士／粗獷風的自訂底部更新列）。 */
class UpdateCard {
    private val a: Activity
    private val titleView: TextView
    private val subView: TextView
    private val actionView: TextView
    private val highlightBadge: ((Boolean) -> Unit)?
    private val actionSuffix: String
    private var latest: UpdateInfo? = null
    private var busy = false
    private var waitingForPermission = false

    /** Apple 風格：標準分組卡片。 */
    constructor(a: Activity, parent: LinearLayout) {
        this.a = a
        this.actionSuffix = ""
        val group = Ui.group(a, parent, "軟體更新", null)
        val btn = Ui.tintedButton(a, "檢查更新") { onAction() }
        val row = Ui.row(a, R.drawable.ic_download, Ui.gray(a), "小工具箱 v${BuildConfig.VERSION_NAME}", null, btn)
        group.add(row.view)
        this.titleView = row.title
        this.subView = row.subtitle
        this.actionView = btn
        this.highlightBadge = { hi ->
            row.view.getChildAt(0)?.let { badge ->
                (badge.background as? android.graphics.drawable.GradientDrawable)?.setColor(if (hi) Ui.blue(a) else Ui.gray(a))
            }
        }
        showIdle("小工具箱 v${BuildConfig.VERSION_NAME}", null)
    }

    /** 瑞士風／粗獷風：綁定底部更新列的文字與按鈕。 */
    constructor(a: Activity, titleView: TextView, subView: TextView, actionView: TextView, actionSuffix: String = "") {
        this.a = a
        this.titleView = titleView
        this.subView = subView
        this.actionView = actionView
        this.actionSuffix = actionSuffix
        this.highlightBadge = null
        actionView.setOnClickListener { onAction() }
        showIdle("v${BuildConfig.VERSION_NAME}", "已是最新版本")
    }

    private fun showIdle(t: String, d: String?, btn: String = "檢查更新", highlight: Boolean = false) {
        titleView.text = t
        subView.text = d ?: ""
        subView.maxLines = 1
        subView.ellipsize = android.text.TextUtils.TruncateAt.END
        subView.visibility = if (d.isNullOrEmpty()) View.GONE else View.VISIBLE
        subView.setOnClickListener {
            val inf = latest ?: return@setOnClickListener
            if (inf.changelog.isNotBlank()) {
                AlertDialog.Builder(a)
                    .setTitle("v${inf.versionName} 更新內容")
                    .setMessage(inf.changelog)
                    .setPositiveButton("知道了", null)
                    .show()
            }
        }
        actionView.text = if (actionSuffix.isEmpty()) btn else "$btn $actionSuffix"
        actionView.isEnabled = true; actionView.alpha = 1f
        highlightBadge?.invoke(highlight)
    }

    private fun busyUi(t: String) { titleView.text = t; actionView.isEnabled = false; actionView.alpha = 0.5f }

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
                        showIdle("有新版本 v${info.versionName}", "點此查看更新內容", "更新", highlight = true)
                    } else {
                        latest = null
                        val idleTitle = if (highlightBadge != null) "小工具箱 v${BuildConfig.VERSION_NAME}" else "v${BuildConfig.VERSION_NAME}"
                        showIdle(idleTitle, "已是最新版本")
                    }
                }.onFailure { e ->
                    val idleTitle = if (highlightBadge != null) "小工具箱 v${BuildConfig.VERSION_NAME}" else "v${BuildConfig.VERSION_NAME}"
                    if (silent) showIdle(idleTitle, if (highlightBadge != null) null else "點右側檢查更新")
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
                    a.runOnUiThread { titleView.text = if (p >= 0) "下載中… $p%" else "下載中…" }
                }
                a.runOnUiThread { titleView.text = "準備安裝…" }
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
