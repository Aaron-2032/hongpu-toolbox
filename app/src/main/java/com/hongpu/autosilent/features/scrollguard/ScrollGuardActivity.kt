package com.hongpu.autosilent.features.scrollguard

import android.app.Activity
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui
import com.hongpu.autosilent.features.bankmode.BankMode
import com.hongpu.autosilent.features.linerpa.LineRpaAccessibilityService

/** 「防無意識滑動」設定頁（極簡常駐文字＋圓形 i 詳情彈窗，完整支援 Apple／瑞士／粗獷／lull 四種風格）。 */
class ScrollGuardActivity : Activity() {
    private lateinit var masterSw: Switch
    private lateinit var pausedRow: Ui.Row
    private lateinit var pausedPill: TextView
    private var pausedDivider: View? = null
    private lateinit var a11yPill: TextView
    private lateinit var a11yRow: Ui.Row
    private lateinit var overlayPill: TextView
    private lateinit var overlayRow: Ui.Row
    private val appSwitches = HashMap<GuardApp, Switch>()
    private val appRows = HashMap<GuardApp, Ui.Row>()
    private lateinit var marqueeEdit: EditText
    private lateinit var phraseEdit: EditText
    private lateinit var textMsg: TextView
    private lateinit var nightSw: Switch
    private lateinit var openConfirmSw: Switch
    private lateinit var nightStartPill: TextView
    private lateinit var nightEndPill: TextView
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
        val col = Ui.page(c, "防無意識滑動", subtitle = "開就擋或滿時阻擋")

        // 1. 開關與權限
        val g0 = Ui.group(
            c, col, "開關與權限",
            info = "• 複用小工具箱的無障礙服務，不需另外開第二個。\n" +
                "• 實際攔截優先以無障礙最高層級顯示，可蓋過全螢幕遊戲與遊戲工具列。\n" +
                "• 若顯示「需重開」，請到無障礙設定將「小工具箱」關閉再重新開啟。\n" +
                "• 懸浮視窗權限用於頁內預覽測試與備援顯示。\n" +
                "• 小工具總開關暫停時，防滑動也會一併暫停。\n" +
                "• 「開啟前確認」預設開啟：進入已啟用的監控 App 時，先詢問「${OpenConfirmEngine.QUESTION}」。Continue 會關閉詢問並照原本規則；Back to Home 會計入停手統計，但不啟動冷卻。\n" +
                "• 離開同一 App 不到 60 秒再回來，不會重複詢問。若進入時本來就會立刻阻擋（開就擋、冷卻中、半夜防滑），直接顯示互動阻擋。IG 私訊不會詢問，離開私訊進入一般畫面時才詢問；通話、LINE 抓取中或暫停時不詢問。",
        )
        masterSw = Ui.switch(c) { on ->
            if (on && !hasA11y()) {
                Ui.toast(c, "請先開啟下方「無障礙服務」")
            }
            ScrollGuardPrefs.setEnabled(c, on)
            ScrollGuardRuntime.onConfigChanged(c)
            refresh()
        }
        pausedPill = Ui.pill(c)
        pausedRow = Ui.row(c, R.drawable.ic_bank, Ui.red(c), "小工具總開關已暫停", "防滑動同步暫停中", pausedPill) {
            val r = BankMode.disable(c)
            Ui.toast(c, r.message)
            r.openSettings?.let { try { startActivity(it) } catch (_: Exception) {} }
            refresh()
        }
        Ui.setPill(pausedPill, "恢復", Ui.red(c))
        g0.add(pausedRow.view)
        g0.add(Ui.row(c, R.drawable.ic_touch, Ui.orange(c), "啟用防無意識滑動", null, masterSw).view)
        // 記住緊接在 pausedRow 後面的分隔線，未暫停時一併隱藏
        pausedDivider = if (g0.card.childCount >= 2) g0.card.getChildAt(1) else null

        openConfirmSw = Ui.switch(c) { on ->
            ScrollGuardPrefs.setOpenConfirmEnabled(c, on)
            ScrollGuardRuntime.onConfigChanged(c)
        }
        g0.add(Ui.row(c, R.drawable.ic_bell, Ui.orange(c), "開啟前確認", null, openConfirmSw).view)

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

        // 2. 監控 App
        val gApps = Ui.group(
            c, col, "監控 App",
            info = "• 「開就擋」：一打開就跳出阻擋，解鎖放行 3 或 5 分鐘。\n" +
                "• IG／Threads／Facebook／YouTube 計時模式：只計滑動與看影片，打字、私訊、發文時暫停。\n" +
                "• 貓咪大戰爭（台／日／英版）計時模式：依停留前景時間累計。\n" +
                "• 離開 App 超過 60 秒自動重置計時。",
        )

        val appVisuals = listOf(
            Triple(GuardApp.INSTAGRAM, R.drawable.ic_apps, Ui.pink(c)),
            Triple(GuardApp.THREADS, R.drawable.ic_chat, Ui.indigo(c)),
            Triple(GuardApp.YOUTUBE, R.drawable.ic_music, Ui.red(c)),
            Triple(GuardApp.FACEBOOK, R.drawable.ic_apps, Color.rgb(24, 119, 242)),
            Triple(GuardApp.BATTLE_CATS, R.drawable.ic_touch, Ui.orange(c)),
        )
        val limitOpts = ScrollGuardConfig.LIMIT_OPTIONS.map { it to ScrollGuardConfig.limitShortLabel(it) }

        for ((app, icon, tint) in appVisuals) {
            val sw = Ui.switch(c) { on ->
                ScrollGuardPrefs.setWatchApp(c, app, on)
                ScrollGuardRuntime.onConfigChanged(c)
                refreshAppRow(app)
            }
            appSwitches[app] = sw
            val row = Ui.row(c, icon, tint, app.label, "", sw)
            appRows[app] = row

            val seg = Ui.segmented(c, limitOpts, cfg.limitMinutesFor(app)) { mins ->
                ScrollGuardPrefs.setAppLimitMinutes(c, app, mins)
                ScrollGuardRuntime.onConfigChanged(c)
                refreshAppRow(app)
            }
            compactSegment(seg)

            val block = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(row.view)
                addView(Ui.padded(c, seg, h = 10, vert = 6))
            }
            gApps.add(block, inset = 0)
        }

        // 2.4 半夜防滑
        val gNight = Ui.group(
            c, col, "半夜防滑",
            info = "• 每天在設定時段內（預設 01:30–07:00，可跨午夜），只有打開已啟用的監控 App 才會跳出阻擋；桌面與其他 App 不擋。\n" +
                "• 通過驗證後 5 分鐘內不再擋，之後若仍在監控 App 內會再跳；此模式不提供 +3／+5 分鐘選擇。\n" +
                "• 底部按鈕會回到桌面（Back to Home）；沒通過就回桌面或關螢幕，時段內再開監控 App 會立刻再跳。\n" +
                "• IG 私訊全天不計時、不阻擋；通話、鬧鐘與時鐘、小工具箱本身也不會跳出。\n" +
                "• 需開啟「啟用防無意識滑動」，小工具總開關暫停時也會一併暫停。",
        )
        nightSw = Ui.switch(c) { on ->
            ScrollGuardPrefs.setNightEnabled(c, on)
            ScrollGuardRuntime.onConfigChanged(c)
        }
        gNight.add(Ui.row(c, R.drawable.ic_moon, Ui.indigo(c), "啟用半夜防滑", null, nightSw).view)
        nightStartPill = Ui.pill(c)
        nightEndPill = Ui.pill(c)
        gNight.add(Ui.row(c, null, 0, "開始", null, nightStartPill, chevron = true) {
            val n = ScrollGuardPrefs.loadNight(c)
            TimePickerDialog(c, { _, h, m ->
                ScrollGuardPrefs.setNightStart(c, h * 60 + m)
                refresh()
            }, n.startMinute / 60, n.startMinute % 60, true).show()
        }.view)
        gNight.add(Ui.row(c, null, 0, "結束", null, nightEndPill, chevron = true) {
            val n = ScrollGuardPrefs.loadNight(c)
            TimePickerDialog(c, { _, h, m ->
                ScrollGuardPrefs.setNightEnd(c, h * 60 + m)
                refresh()
            }, n.endMinute / 60, n.endMinute % 60, true).show()
        }.view)

        // 2.5 停手冷卻鎖
        val gCool = Ui.group(
            c, col, "停手冷卻鎖",
            info = "• 按下「不滑了，回桌面」後，該 App 會立即進入冷卻期。\n" +
                "• 冷卻期內再次打開同一 App 會立刻跳出阻擋，不再給予原本的 1～10 分鐘計時寬限。\n" +
                "• 完成一次解鎖驗證即解除冷卻；各 App 冷卻彼此獨立。\n" +
                "• 設為「關閉」則維持按回桌面後歸零重計。",
        )
        val coolOpts = ScrollGuardConfig.COOLDOWN_OPTIONS.map { it to ScrollGuardConfig.cooldownShortLabel(it) }
        val coolSeg = Ui.segmented(c, coolOpts, cfg.reopenCooldownMinutes) { mins ->
            ScrollGuardPrefs.setReopenCooldownMinutes(c, mins)
            ScrollGuardRuntime.onConfigChanged(c)
        }
        compactSegment(coolSeg)
        gCool.add(Ui.padded(c, coolSeg, h = 12, vert = 10), inset = 0)

        // 3. 阻擋方式
        val gMode = Ui.group(
            c, col, "阻擋方式",
            info = "• 輪流（預設）：三種方式依序交替出現。\n" +
                "• 長按：長按不放 10 → 20 → 30 秒遞增，離開 15 分鐘後歸零。\n" +
                "• 清醒句：手打指定句子（禁止貼上），可選續看 3 或 5 分鐘。\n" +
                "• 心算：連續答對 3 題才解鎖。",
        )
        val modeSeg = Ui.segmented(c, BlockMode.values().map { it to it.shortLabel }, cfg.mode) { m ->
            ScrollGuardPrefs.setMode(c, m)
            ScrollGuardRuntime.onConfigChanged(c)
        }
        gMode.add(Ui.padded(c, modeSeg, h = 12, vert = 10), inset = 0)

        // 4. 跑馬燈與清醒句
        val gText = Ui.group(
            c, col, "跑馬燈與清醒句",
            info = "• 跑馬燈留空時，會自動依 App 與模式顯示貼合提示（例如「確定現在要打開貓咪大戰爭嗎？」）。\n" +
                "• 填入自訂文字後，所有攔截畫面一律顯示你的文字。\n" +
                "• 清醒句用於「手打清醒句」模式，輸入時禁止貼上。",
        )
        marqueeEdit = Ui.field(c, "留空＝自動智慧提示").apply { setText(cfg.customMarqueeText) }
        phraseEdit = Ui.field(c, "輸入清醒句").apply { setText(cfg.phraseText); setSingleLine() }
        gText.add(Ui.row(c, null, 0, "跑馬燈文字（選填）").view, Ui.dp(c, 16))
        gText.add(marqueeEdit, Ui.dp(c, 16))
        gText.add(Ui.row(c, null, 0, "手打清醒句").view, Ui.dp(c, 16))
        gText.add(phraseEdit, Ui.dp(c, 16))
        gText.add(Ui.actionRow(c, "儲存", Ui.blue(c)) {
            ScrollGuardPrefs.setCustomMarqueeText(c, marqueeEdit.text.toString())
            ScrollGuardPrefs.setPhraseText(c, phraseEdit.text.toString())
            textMsg.text = "已儲存"
            textMsg.setTextColor(Ui.green(c))
        }.view, Ui.dp(c, 16))
        textMsg = Ui.text(c, "", 13f, Ui.label2(c)).apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 6), Ui.dp(c, 16), 0) }
        col.addView(textMsg)

        // 5. 預覽測試
        val gPreview = Ui.group(
            c, col, "預覽測試",
            info = "• 立即體驗三種互動阻擋與跑馬燈效果。\n" +
                "• 預覽不計入今日統計，也不會真的切回桌面。\n" +
                "• 預覽測試需要開啟「懸浮視窗權限」。",
        )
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
        val b1 = previewBtn("長按", Ui.orange(c), ActiveBlockType.HOLD)
        val b2 = previewBtn("清醒句", Ui.blue(c), ActiveBlockType.PHRASE)
        val b3 = previewBtn("心算", Ui.indigo(c), ActiveBlockType.MATH)
        row.addView(b1, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(c, 6) })
        row.addView(b2, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(c, 6) })
        row.addView(b3, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        gPreview.add(Ui.padded(c, row, h = 12, vert = 10), inset = 0)

        // 6. 今日統計
        val gStat = Ui.group(
            c, col, "今日統計",
            info = "• 記錄今日的攔截、成功停手回桌面與解鎖續看次數。\n" +
                "• 跨日自動歸零，資料僅存於本機。",
        )
        statBlocked = Ui.value(c)
        statStopped = Ui.value(c)
        statUnlocked = Ui.value(c)
        gStat.add(Ui.row(c, R.drawable.ic_bell_off, Ui.orange(c), "今日攔截", null, statBlocked).view)
        gStat.add(Ui.row(c, R.drawable.ic_sun, Ui.green(c), "停手回桌面", null, statStopped).view)
        gStat.add(Ui.row(c, R.drawable.ic_refresh, Ui.blue(c), "解鎖續看", null, statUnlocked).view)
    }

    private fun compactSegment(vg: ViewGroup) {
        val padH = Ui.dp(this, 2)
        for (i in 0 until vg.childCount) {
            val child = vg.getChildAt(i)
            if (child is TextView) {
                child.textSize = 12f
                child.maxLines = 1
                child.setPadding(padH, child.paddingTop, padH, child.paddingBottom)
            } else if (child is ViewGroup) {
                compactSegment(child)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun hasA11y(): Boolean =
        LineRpaAccessibilityService.instance != null || BankMode.a11yEnabled(this)

    private fun refreshAppRow(app: GuardApp) {
        val cfg = ScrollGuardPrefs.load(this)
        val row = appRows[app] ?: return
        val on = cfg.isWatching(app)
        val sub = if (!on) "已關閉" else ScrollGuardConfig.limitShortLabel(cfg.limitMinutesFor(app))
        Ui.setSubtitle(row, sub)
    }

    private fun refresh() {
        val c = this
        val cfg = ScrollGuardPrefs.load(c)
        val masterPaused = BankMode.isOn(c)
        val vis = if (masterPaused) View.VISIBLE else View.GONE
        pausedRow.view.visibility = vis
        pausedDivider?.visibility = vis
        if (masterPaused) {
            Ui.setSubtitle(pausedRow, if (BankMode.isAutoPaused(c)) "自動暫停中・點此立即恢復" else "防滑動同步暫停中・點此恢復")
        }
        Ui.setChecked(masterSw, cfg.enabled)
        Ui.setChecked(openConfirmSw, cfg.openConfirmEnabled)
        val night = ScrollGuardPrefs.loadNight(c)
        Ui.setChecked(nightSw, night.enabled)
        Ui.setPill(nightStartPill, NightGuardLogic.formatMinute(night.startMinute), Ui.blue(c))
        Ui.setPill(nightEndPill, NightGuardLogic.formatMinute(night.endMinute), Ui.blue(c))
        for (app in GuardApp.values()) {
            appSwitches[app]?.let { Ui.setChecked(it, cfg.isWatching(app)) }
            refreshAppRow(app)
        }

        val live = LineRpaAccessibilityService.instance != null
        val enabledInSys = BankMode.a11yEnabled(c)
        when {
            live -> {
                Ui.setPill(a11yPill, "已連線", Ui.green(c))
                val lastPkg = ScrollGuardRuntime.lastDetectedPackage
                val lastLabel = lastPkg?.let { GuardApp.fromPackage(it)?.label ?: it.substringAfterLast('.') }
                Ui.setSubtitle(a11yRow, if (lastLabel != null) "最近：$lastLabel" else "運作中")
            }
            enabledInSys -> {
                Ui.setPill(a11yPill, "需重開", Ui.orange(c))
                Ui.setSubtitle(a11yRow, "請關閉再重開服務")
            }
            else -> {
                Ui.setPill(a11yPill, "未開啟", Ui.red(c))
                Ui.setSubtitle(a11yRow, "點此開啟")
            }
        }

        val ovOk = Settings.canDrawOverlays(c)
        Ui.setPill(overlayPill, if (ovOk) "已允許" else "未允許", if (ovOk) Ui.green(c) else Ui.orange(c))
        Ui.setSubtitle(overlayRow, if (ovOk) "預覽與備援" else "點此開啟")

        val st = ScrollGuardPrefs.stats(c)
        statBlocked.text = "${st.blocked} 次"
        statStopped.text = "${st.stopped} 次"
        statUnlocked.text = "${st.unlocked} 次"
    }
}
