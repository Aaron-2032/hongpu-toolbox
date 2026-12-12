package com.hongpu.autosilent.features.marquee

import android.Manifest
import android.app.Activity
import android.app.TimePickerDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

/** 桌面跑馬燈首頁：桌面上的跑馬燈清單、加入桌面、省電設定、夜間提醒。 */
class MarqueeActivity : Activity() {
    private lateinit var listGroup: Ui.Group
    private lateinit var listBox: LinearLayout
    private lateinit var batteryPill: TextView
    private lateinit var overlayPill: TextView
    private lateinit var nudgeBox: LinearLayout
    private lateinit var startRow: Ui.Row
    private lateinit var endRow: Ui.Row
    private var nudge = NudgeConfig()
    private var knownIds: Set<Int>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        nudge = MarqueeStore.nudge(c)
        val col = Ui.page(this, "桌面跑馬燈", subtitle = "桌面上會捲動的文字。每個跑馬燈各自設定；螢幕關閉或鎖定時自動暫停")

        listGroup = Ui.group(c, col, "桌面上的跑馬燈", "點一下編輯。也可以直接點桌面上的跑馬燈，或長按它 →「設定」。")
        listBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        listGroup.card.addView(listBox)

        val ga = Ui.group(c, col, null, "或長按桌面空白處 → 小工具 → 小工具箱 → 桌面跑馬燈。放好後可以長按拉寬、拉高。")
        ga.add(Ui.actionRow(c, "把跑馬燈加到桌面", Ui.blue(c), R.drawable.ic_plus) { pin() }.view)

        // 省電與常駐通知
        val gs = Ui.group(c, col, "捲動與耗電",
            "跑馬燈要靠一個常駐服務持續重畫，Android 規定要顯示通知（已設為最低重要性，收在靜音通知）。" +
                "不想看到 →「隱藏常駐通知」把「跑馬燈捲動」類別關掉，服務照常運作。若捲動偶爾停住，把電池用量設成「不受限制」。只用靜態模式完全不耗電。")
        batteryPill = Ui.pill(c)
        gs.add(Ui.row(c, R.drawable.ic_battery, Ui.green(c), "電池用量不受限制", null, batteryPill, chevron = true) { openBattery() }.view)
        gs.add(Ui.row(c, R.drawable.ic_bell, Ui.red(c), "隱藏常駐通知", null, chevron = true) {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }.view)
        gs.add(Ui.row(c, R.drawable.ic_refresh, Ui.blue(c), "重新啟動捲動", null) {
            MarqueeStore.bump(); MarqueeWidgets.refreshAll(c); Ui.toast(c, "已重新啟動")
        }.view)

        // 夜間提醒
        val gn = Ui.group(c, col, "夜間提醒",
            "在指定時間內，每隔幾分鐘提醒你該睡了。只有螢幕亮著時才會跳出 —— 睡著後螢幕熄掉就不會吵醒你。")
        val nsw = Ui.switch(c) { on -> setNudge(nudge.copy(enabled = on)); if (on) askNotifIfNeeded(); syncNudge() }
        Ui.setChecked(nsw, nudge.enabled)
        gn.add(Ui.row(c, R.drawable.ic_moon, Ui.indigo(c), "開啟夜間提醒", null, nsw).view)
        nudgeBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        startRow = Ui.row(c, null, 0, "開始", null, Ui.value(c, NudgeRules.hhmm(nudge.startMin)), chevron = true) {
            pickTime(nudge.startMin) { setNudge(nudge.copy(startMin = it)); (startRow.accessory.getChildAt(0) as TextView).text = NudgeRules.hhmm(it) }
        }
        endRow = Ui.row(c, null, 0, "結束", null, Ui.value(c, NudgeRules.hhmm(nudge.endMin)), chevron = true) {
            pickTime(nudge.endMin) { setNudge(nudge.copy(endMin = it)); (endRow.accessory.getChildAt(0) as TextView).text = NudgeRules.hhmm(it) }
        }
        nudgeBox.addView(startRow.view); nudgeBox.addView(endRow.view)
        nudgeBox.addView(MqUi.labeled(c, "每隔", Ui.segmented(c, listOf(5 to "5 分", 10 to "10 分", 15 to "15 分", 30 to "30 分", 60 to "1 小時"),
            listOf(5, 10, 15, 30, 60).minByOrNull { kotlin.math.abs(it - nudge.intervalMin) }!!) { setNudge(nudge.copy(intervalMin = it)) }))
        nudgeBox.addView(MqUi.labeled(c, "提醒文字", Ui.field(c, "該睡了").apply {
            setText(nudge.message); setSingleLine(); setPadding(0, 0, 0, 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(e: Editable?) { setNudge(nudge.copy(message = e.toString().ifBlank { "該睡了" })) }
            })
        }))
        nudgeBox.addView(switchRow("懸浮橫條", "蓋在正在用的 App 上方", nudge.showOverlay) {
            setNudge(nudge.copy(showOverlay = it)); if (it && !Settings.canDrawOverlays(c)) openOverlay()
        })
        overlayPill = Ui.pill(c)
        nudgeBox.addView(Ui.row(c, null, 0, "顯示在其他應用程式上層", null, overlayPill, chevron = true) { openOverlay() }.view)
        nudgeBox.addView(switchRow("無聲通知橫幅", null, nudge.showNotification) {
            setNudge(nudge.copy(showNotification = it)); if (it) askNotifIfNeeded()
        })
        nudgeBox.addView(MqUi.labeled(c, "橫條位置", Ui.segmented(c, listOf(true to "畫面上方", false to "畫面下方"), nudge.atTop) { setNudge(nudge.copy(atTop = it)) }))
        nudgeBox.addView(MqUi.labeled(c, "顯示時間", Ui.segmented(c, listOf(3 to "3 秒", 6 to "6 秒", 10 to "10 秒", 20 to "20 秒"),
            listOf(3, 6, 10, 20).minByOrNull { kotlin.math.abs(it - nudge.durationSec) }!!) { setNudge(nudge.copy(durationSec = it)) }))
        nudgeBox.addView(Ui.actionRow(c, "立刻試跳一次", Ui.blue(c), R.drawable.ic_bell) {
            if (nudge.showOverlay && !Settings.canDrawOverlays(c)) { openOverlay(); return@actionRow }
            if (!nudge.showOverlay && !nudge.showNotification) { Ui.toast(c, "請至少開啟一種顯示方式"); return@actionRow }
            Nudge.fire(c, nudge, 0)
        }.view)
        gn.add(nudgeBox, Ui.dp(c, 16))
        syncNudge()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        MarqueeService.ensure(this)
    }

    private fun refresh() {
        val c = this
        val ids = MarqueeStore.ids(c)
        // 用「加到桌面」新放上的小工具：自動打開它的設定
        val known = knownIds
        if (known != null) ids.firstOrNull { it !in known && !MarqueeStore.exists(c, it) }?.let { openEditor(it) }
        knownIds = null
        listBox.removeAllViews()
        if (ids.isEmpty()) {
            listBox.addView(Ui.row(c, R.drawable.ic_text, Ui.gray(c), "桌面上還沒有跑馬燈", "按下方「把跑馬燈加到桌面」").view)
        } else ids.forEachIndexed { i, id ->
            if (i > 0) listBox.addView(View(c).apply { setBackgroundColor(getColor(R.color.separator)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, Ui.dp(c, 1) / 2)).apply { marginStart = Ui.dp(c, 58) })
            val cfg = MarqueeStore.load(c, id)
            val mode = if (cfg.scroll) "跑馬燈" else "靜態"
            val sw = MqUi.swatch(c, (cfg.bgColor and 0xFFFFFF) or (maxOf(cfg.bgAlpha, 60) shl 24))
            listBox.addView(Ui.row(c, R.drawable.ic_text, Ui.orange(c), MqText.preview(cfg.text).ifBlank { "（空白）" },
                "$mode · ${cfg.textSizeSp}sp" + if (cfg.scroll) " · ${cfg.speedDp}dp/秒" else "", sw, chevron = true) { openEditor(id) }.view)
        }
        val ign = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        Ui.setPill(batteryPill, if (ign) "已設定" else "建議設定", if (ign) Ui.green(c) else Ui.orange(c))
        val ov = Settings.canDrawOverlays(c)
        Ui.setPill(overlayPill, if (ov) "已允許" else "未允許", if (ov) Ui.green(c) else Ui.orange(c))
    }

    private fun openEditor(id: Int) =
        startActivity(Intent(this, MarqueeConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))

    private fun pin() {
        val m = AppWidgetManager.getInstance(this)
        knownIds = MarqueeStore.ids(this).toSet()
        val ok = m.isRequestPinAppWidgetSupported &&
            m.requestPinAppWidget(ComponentName(this, MarqueeWidgetProvider::class.java), null, null)
        if (!ok) { knownIds = null; Ui.toast(this, "這個桌面不支援自動加入，請長按桌面 → 小工具 → 小工具箱 → 桌面跑馬燈") }
    }

    private fun switchRow(title: String, sub: String?, on: Boolean, change: (Boolean) -> Unit): View {
        val sw = Ui.switch(this) { change(it) }
        Ui.setChecked(sw, on)
        return Ui.row(this, null, 0, title, sub, sw).view
    }

    private fun setNudge(n: NudgeConfig) { nudge = n; MarqueeStore.saveNudge(this, n); Nudge.schedule(this) }
    private fun syncNudge() { nudgeBox.visibility = if (nudge.enabled) View.VISIBLE else View.GONE }

    private fun pickTime(cur: Int, picked: (Int) -> Unit) =
        TimePickerDialog(this, { _, h, m -> picked(h * 60 + m) }, cur / 60, cur % 60, true).show()

    private fun askNotifIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && nudge.showNotification &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 41)
    }

    private fun openOverlay() = open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))

    @android.annotation.SuppressLint("BatteryLife")
    private fun openBattery() {
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName))
            open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        else open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun open(i: Intent) { try { startActivity(i) } catch (_: Exception) { Ui.toast(this, "無法開啟設定") } }
}
