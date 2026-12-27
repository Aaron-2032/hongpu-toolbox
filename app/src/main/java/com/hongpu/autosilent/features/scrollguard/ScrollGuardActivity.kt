package com.hongpu.autosilent.features.scrollguard

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui
import com.hongpu.autosilent.features.bankmode.BankMode
import com.hongpu.autosilent.features.linerpa.LineRpaAccessibilityService

/** 「防無意識滑動」設定頁（完整套用 Apple／瑞士／粗獷三種風格）。 */
class ScrollGuardActivity : Activity() {
    private lateinit var masterSw: Switch
    private lateinit var a11yPill: TextView
    private lateinit var a11yRow: Ui.Row
    private lateinit var overlayPill: TextView
    private lateinit var overlayRow: Ui.Row
    private lateinit var igSw: Switch
    private lateinit var threadsSw: Switch
    private lateinit var ytSw: Switch
    private lateinit var marqueeEdit: EditText
    private lateinit var phraseEdit: EditText
    private lateinit var textMsg: TextView
    private lateinit var statBlocked: TextView
    private lateinit var statStopped: TextView
    private lateinit var statUnlocked: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    private fun buildUi() {
        val c = this
        val cfg = ScrollGuardPrefs.load(c)
        val col = Ui.page(c, "防無意識滑動", subtitle = "只擋滑動與看影片，不擋發文、打字與傳訊息")

        // 1. 主開關與權限
        val g0 = Ui.group(c, col, "開關與權限",
            "複用小工具箱的無障礙協助工具（不需重複開第二個）。小工具總開關暫停時，防滑動也會一併暫停。")
        masterSw = Ui.switch(c) { on ->
            if (on && (!hasA11y() || !Settings.canDrawOverlays(c))) {
                Ui.toast(c, "請先開啟下方「無障礙服務」與「懸浮視窗權限」")
            }
            ScrollGuardPrefs.setEnabled(c, on)
            ScrollGuardRuntime.onConfigChanged(c)
            refresh()
        }
        g0.add(Ui.row(c, R.drawable.ic_touch, Ui.orange(c), "啟用防無意識滑動", "預設關閉，開啟後滿時自動彈出跑馬燈阻擋", masterSw).view)

        a11yPill = Ui.pill(c)
        a11yRow = Ui.row(c, R.drawable.ic_apps, Ui.blue(c), "無障礙服務", null, a11yPill, chevron = true) {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
        }
        g0.add(a11yRow.view)

        overlayPill = Ui.pill(c)
        overlayRow = Ui.row(c, R.drawable.ic_sun, Ui.indigo(c), "懸浮視窗權限", null, overlayPill, chevron = true) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) } catch (_: Exception) {}
            }
        }
        g0.add(overlayRow.view)

        // 2. 監控對象
        val gApps = Ui.group(c, col, "監控的 App",
            "打字（鍵盤出現）、IG/Threads 私訊或發文編輯、YouTube 上傳／留言時自動暫停計時。離開超過 60 秒自動歸零。")
        igSw = Ui.switch(c) { on -> ScrollGuardPrefs.setWatchApp(c, GuardApp.INSTAGRAM, on) }
        threadsSw = Ui.switch(c) { on -> ScrollGuardPrefs.setWatchApp(c, GuardApp.THREADS, on) }
        ytSw = Ui.switch(c) { on -> ScrollGuardPrefs.setWatchApp(c, GuardApp.YOUTUBE, on) }
        gApps.add(Ui.row(c, R.drawable.ic_apps, Ui.pink(c), "Instagram", "只擋主頁滑動與 Reels，不擋私訊／發文", igSw).view)
        gApps.add(Ui.row(c, R.drawable.ic_chat, Ui.indigo(c), "Threads", "只擋動態滑動與看片，不擋發文／回覆", threadsSw).view)
        gApps.add(Ui.row(c, R.drawable.ic_music, Ui.red(c), "YouTube", "只擋看影片與 Shorts，不擋留言／上傳", ytSw).view)

        // 3. 觸發時間與阻擋方式
        val gTime = Ui.group(c, col, "觸發時間", "累計滑動或看影片達指定時間就彈出跑馬燈阻擋（預設 3 分鐘）。")
        val timeSeg = Ui.segmented(c, ScrollGuardConfig.LIMIT_OPTIONS.map { it to "${it}分" }, cfg.limitMinutes) { m ->
            ScrollGuardPrefs.setLimitMinutes(c, m)
            ScrollGuardRuntime.onConfigChanged(c)
        }
        gTime.add(Ui.padded(c, timeSeg, h = 12, vert = 10), inset = 0)

        val gMode = Ui.group(c, col, "互動阻擋方式",
            "預設三種輪流交替：長按不放（10→20→30 秒遞增，離開 15 分鐘歸零）→ 手打清醒句（禁止貼上，可選續看 3/5 分鐘）→ 心算挑戰（連答 3 題）。")
        val modeSeg = Ui.segmented(c, BlockMode.values().map { it to it.shortLabel }, cfg.mode) { m ->
            ScrollGuardPrefs.setMode(c, m)
            ScrollGuardRuntime.onConfigChanged(c)
        }
        gMode.add(Ui.padded(c, modeSeg, h = 12, vert = 10), inset = 0)

        // 4. 自訂文字
        val gText = Ui.group(c, col, "自訂跑馬燈與清醒句", null)
        marqueeEdit = Ui.field(c, "跑馬燈提示文字").apply { setText(cfg.marqueeText) }
        phraseEdit = Ui.field(c, "手打清醒句").apply { setText(cfg.phraseText); setSingleLine() }
        gText.add(Ui.row(c, null, 0, "頂部跑馬燈文字").view, Ui.dp(c, 16))
        gText.add(marqueeEdit, Ui.dp(c, 16))
        gText.add(Ui.row(c, null, 0, "模式 2 手打清醒句").view, Ui.dp(c, 16))
        gText.add(phraseEdit, Ui.dp(c, 16))
        gText.add(Ui.actionRow(c, "儲存文字設定", Ui.blue(c)) {
            ScrollGuardPrefs.setMarqueeText(c, marqueeEdit.text.toString())
            ScrollGuardPrefs.setPhraseText(c, phraseEdit.text.toString())
            textMsg.text = "已儲存"
            textMsg.setTextColor(Ui.green(c))
        }.view, Ui.dp(c, 16))
        textMsg = Ui.text(c, "", 13f, Ui.label2(c)).apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 6), Ui.dp(c, 16), 0) }
        col.addView(textMsg)

        // 5. 預覽測試三種阻擋
        val gPreview = Ui.group(c, col, "立即預覽測試",
            "體驗三種互動阻擋與跑馬燈效果；預覽不會計入今日統計，也不會真的切回桌面。")
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        fun previewBtn(title: String, color: Int, type: ActiveBlockType) = Ui.tintedButton(c, title, color) {
            if (!Settings.canDrawOverlays(c)) {
                Ui.toast(c, "請先開啟「懸浮視窗權限」才能預覽")
                return@tintedButton
            }
            ScrollGuardRuntime.preview(c, type)
        }.apply {
            textSize = 13.5f
            maxLines = 1
            setPadding(Ui.dp(c, 6), Ui.dp(c, 10), Ui.dp(c, 6), Ui.dp(c, 10))
        }
        val b1 = previewBtn("測試長按", Ui.orange(c), ActiveBlockType.HOLD)
        val b2 = previewBtn("測試清醒句", Ui.blue(c), ActiveBlockType.PHRASE)
        val b3 = previewBtn("測試心算", Ui.indigo(c), ActiveBlockType.MATH)
        row.addView(b1, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(c, 6) })
        row.addView(b2, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(c, 6) })
        row.addView(b3, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        gPreview.add(Ui.padded(c, row, h = 12, vert = 10), inset = 0)

        // 6. 今日統計
        val gStat = Ui.group(c, col, "今日統計", "跨日自動歸零，僅存於本機。")
        statBlocked = Ui.value(c)
        statStopped = Ui.value(c)
        statUnlocked = Ui.value(c)
        gStat.add(Ui.row(c, R.drawable.ic_bell_off, Ui.orange(c), "今日攔截次數", null, statBlocked).view)
        gStat.add(Ui.row(c, R.drawable.ic_sun, Ui.green(c), "成功停手回桌面", null, statStopped).view)
        gStat.add(Ui.row(c, R.drawable.ic_refresh, Ui.blue(c), "解鎖續看次數", null, statUnlocked).view)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun hasA11y(): Boolean =
        LineRpaAccessibilityService.instance != null || BankMode.a11yEnabled(this)

    private fun refresh() {
        val c = this
        val cfg = ScrollGuardPrefs.load(c)
        Ui.setChecked(masterSw, cfg.enabled)
        Ui.setChecked(igSw, cfg.watchInstagram)
        Ui.setChecked(threadsSw, cfg.watchThreads)
        Ui.setChecked(ytSw, cfg.watchYoutube)

        val a11yOk = hasA11y()
        Ui.setPill(a11yPill, if (a11yOk) "已開啟" else "未開啟", if (a11yOk) Ui.green(c) else Ui.red(c))
        Ui.setSubtitle(a11yRow, if (a11yOk) "已連線（與 LINE 抓取共用）" else "點此到無障礙設定開啟「小工具箱」")

        val ovOk = Settings.canDrawOverlays(c)
        Ui.setPill(overlayPill, if (ovOk) "已允許" else "未允許", if (ovOk) Ui.green(c) else Ui.orange(c))
        Ui.setSubtitle(overlayRow, if (ovOk) "可顯示跑馬燈與互動阻擋" else "點此允許「顯示在其他應用程式上層」")

        val st = ScrollGuardPrefs.stats(c)
        statBlocked.text = "${st.blocked} 次"
        statStopped.text = "${st.stopped} 次"
        statUnlocked.text = "${st.unlocked} 次"
    }
}
