package com.hongpu.autosilent.features.marquee

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.LinearLayout
import com.hongpu.autosilent.R
import com.hongpu.autosilent.core.Ui

/**
 * 單一跑馬燈小工具的設定（放到桌面時自動開啟；之後點一下小工具、或長按小工具 →「設定」也會到這裡）。
 * 一放上桌面就先存好預設值，按返回也不會讓小工具消失；改了沒按「儲存」就不套用。
 */
class MarqueeConfigActivity : Activity() {
    private var id = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var cfg: MqConfig
    private lateinit var preview: MarqueePreview
    private lateinit var scrollBox: LinearLayout
    private lateinit var staticBox: LinearLayout
    private var dirty = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val isNew = !MarqueeStore.exists(this, id)
        cfg = MarqueeStore.load(this, id)
        if (isNew) { MarqueeStore.save(this, id, cfg); MarqueeWidgets.pushStill(this, id); MarqueeService.ensure(this) }
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        build()
    }

    private fun build() {
        val c = this
        val col = Ui.page(this, "跑馬燈設定", subtitle = "自訂樣式與速度")

        val gp = Ui.group(c, col, "預覽", info = "• 與桌面上的外觀與捲動速度相同。")
        preview = MarqueePreview(c).apply {
            val (w, h) = MarqueeStore.sizePx(c, id); widgetW = w; widgetH = h
            setPadding(Ui.dp(c, 14), Ui.dp(c, 14), Ui.dp(c, 14), Ui.dp(c, 14))
            cfg = this@MarqueeConfigActivity.cfg
        }
        gp.card.addView(preview)

        // 內容
        val gt = Ui.group(c, col, "內容", info = "• 一行一項。\n• 跑馬燈模式會以分隔符號接成一整條；靜態模式保留換行。\n• 表情符號以彩色顯示。")
        gt.add(Ui.field(c, "在這裡輸入要顯示的文字").apply {
            setText(cfg.text); minLines = 2; maxLines = 8
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            watch { set(cfg.copy(text = it)) }
        }, Ui.dp(c, 16))

        // 顯示模式
        val gm = Ui.group(c, col, "顯示模式", null)
        gm.add(Ui.padded(c, Ui.segmented(c, listOf(true to "跑馬燈捲動", false to "靜態多行"), cfg.scroll) {
            set(cfg.copy(scroll = it)); syncMode()
        }), Ui.dp(c, 16))
        scrollBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        scrollBox.addView(MqUi.slider(c, "捲動速度", 10, 200, cfg.speedDp, { "$it dp/秒" }) { set(cfg.copy(speedDp = it)) })
        scrollBox.addView(MqUi.slider(c, "每輪之間的空白", 10, 250, cfg.gapDp, { "$it dp" }) { set(cfg.copy(gapDp = it)) })
        scrollBox.addView(MqUi.labeled(c, "分隔符號", Ui.field(c, "例如 · 或 ｜").apply {
            setText(cfg.separator); setSingleLine(); setPadding(0, 0, 0, 0); watch { set(cfg.copy(separator = it)) }
        }))
        scrollBox.addView(switchRow("邊緣淡出", null, cfg.edgeFade) { set(cfg.copy(edgeFade = it)) })
        gm.add(scrollBox, Ui.dp(c, 16))
        staticBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        staticBox.addView(MqUi.slider(c, "行距", 80, 220, (cfg.lineSpacing * 100).toInt(), { "%.2f 倍".format(it / 100f) }) { set(cfg.copy(lineSpacing = it / 100f)) })
        gm.add(staticBox, Ui.dp(c, 16))

        // 文字
        val gx = Ui.group(c, col, "文字", null)
        gx.add(MqUi.slider(c, "字級", 8, 60, cfg.textSizeSp, { "$it sp" }) { set(cfg.copy(textSizeSp = it)) }, Ui.dp(c, 16))
        gx.add(MqUi.labeled(c, "字型", Ui.segmented(c, listOf(0 to "黑體", 1 to "明體", 2 to "等寬"), cfg.font) { set(cfg.copy(font = it)) }), Ui.dp(c, 16))
        gx.add(switchRow("粗體", null, cfg.bold) { set(cfg.copy(bold = it)) }, Ui.dp(c, 16))
        gx.add(switchRow("文字陰影", "淺色桌布上比較看得清楚", cfg.shadow) { set(cfg.copy(shadow = it)) }, Ui.dp(c, 16))
        gx.add(MqUi.labeled(c, "對齊（塞得下或靜態時）", Ui.segmented(c, listOf(0 to "靠左", 1 to "置中", 2 to "靠右"), cfg.align) { set(cfg.copy(align = it)) }), Ui.dp(c, 16))

        // 顏色
        val gc = Ui.group(c, col, "顏色", null)
        gc.add(MqUi.labeled(c, "文字顏色", MqUi.colorPicker(c, cfg.textColor) { set(cfg.copy(textColor = it)) }), Ui.dp(c, 16))
        gc.add(MqUi.labeled(c, "背景顏色", MqUi.colorPicker(c, cfg.bgColor) { set(cfg.copy(bgColor = it)) }), Ui.dp(c, 16))
        gc.add(MqUi.slider(c, "背景不透明度", 0, 255, cfg.bgAlpha, { "${it * 100 / 255}%" }) { set(cfg.copy(bgAlpha = it)) }, Ui.dp(c, 16))

        // 外框
        val gf = Ui.group(c, col, "外框", null)
        gf.add(MqUi.slider(c, "圓角", 0, 60, cfg.cornerDp, { "$it dp" }) { set(cfg.copy(cornerDp = it)) }, Ui.dp(c, 16))
        gf.add(MqUi.slider(c, "內距", 0, 48, cfg.paddingDp, { "$it dp" }) { set(cfg.copy(paddingDp = it)) }, Ui.dp(c, 16))

        // 行為
        val gb = Ui.group(c, col, "行為", info = "• 捲動流暢度為全部跑馬燈共用，越流暢越耗電。\n• 螢幕關閉或鎖定時會完全停止捲動。")
        gb.add(switchRow("點一下小工具開啟設定", null, cfg.tapToConfig) { set(cfg.copy(tapToConfig = it)) })
        gb.add(MqUi.labeled(c, "捲動流暢度", Ui.segmented(c, MqMath.FPS_LEVELS.map { it.first to "${it.second} ${it.first}fps" },
            MqMath.FPS_LEVELS.minByOrNull { kotlin.math.abs(it.first - MarqueeStore.fps(c)) }!!.first) { MarqueeStore.setFps(c, it) }), Ui.dp(c, 16))

        // 套用到其他跑馬燈
        val others = MarqueeStore.ids(c).filter { it != id }
        if (others.isNotEmpty()) {
            val go = Ui.group(c, col, "批次套用", info = "• 將目前樣式（不含文字內容）套用到桌面上其他 ${others.size} 個跑馬燈。")
            go.add(Ui.actionRow(c, "樣式套用到其他跑馬燈", Ui.blue(c), R.drawable.ic_copy) {
                save(close = false)
                others.forEach { o -> MarqueeStore.save(c, o, cfg.copy(text = MarqueeStore.load(c, o).text)); MarqueeWidgets.pushStill(c, o) }
                MarqueeService.ensure(c)
                Ui.toast(c, "已套用到其他 ${others.size} 個跑馬燈")
            }.view)
        }

        col.addView(Ui.primaryButton(c, "儲存") { save(close = true) }.apply {
            (layoutParams as? LinearLayout.LayoutParams)?.topMargin = Ui.dp(c, 24)
        })
        col.addView(Ui.tintedButton(c, "取消", Ui.gray(c)) { finish() })
        syncMode()
    }

    private fun switchRow(title: String, sub: String?, on: Boolean, change: (Boolean) -> Unit): View {
        val sw = Ui.switch(this) { change(it) }
        Ui.setChecked(sw, on)
        return Ui.row(this, null, 0, title, sub, sw).view
    }

    private fun android.widget.EditText.watch(f: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
        override fun afterTextChanged(e: Editable?) { f(e?.toString() ?: "") }
    })

    private fun syncMode() {
        scrollBox.visibility = if (cfg.scroll) View.VISIBLE else View.GONE
        staticBox.visibility = if (cfg.scroll) View.GONE else View.VISIBLE
    }

    private fun set(n: MqConfig) { cfg = n.sanitized(); preview.cfg = cfg; dirty = true }

    private fun save(close: Boolean) {
        MarqueeStore.save(this, id, cfg)
        MarqueeWidgets.pushStill(this, id)
        MarqueeService.ensure(this)
        dirty = false
        if (close) { Ui.toast(this, "已套用到桌面"); finish() }
    }
}
