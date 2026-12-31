package com.hongpu.autosilent.features.nfccard

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.nfc.cardemulation.CardEmulation
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.hongpu.autosilent.core.AppTheme
import com.hongpu.autosilent.core.AppThemeLogic
import com.hongpu.autosilent.core.ThemePrefs
import com.hongpu.autosilent.core.Ui

/** 全螢幕「名片模式」：NFC 碰一下＋QR Code 備案＋計數（支援三種前端風格）。 */
class NameCardActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var countText: TextView
    private lateinit var nfcWarn: TextView
    private lateinit var nfcBtn: TextView
    private lateinit var qr: ImageView
    private lateinit var urlText: TextView
    private lateinit var igToggle: LinearLayout
    private lateinit var optFormal: TextView
    private lateinit var optIg: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var lastCount = -1
    private var theme: AppTheme = AppTheme.APPLE
    private var bg = Color.BLACK

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == NfcCard.KEY_TAPS) runOnUiThread { onCount() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        theme = ThemePrefs.get(this)
        bg = when (theme) {
            AppTheme.APPLE -> Color.BLACK
            AppTheme.SWISS -> AppThemeLogic.SWISS_BG
            AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_BG
            AppTheme.LULL -> AppThemeLogic.LULL_BG
        }
        if (theme != AppTheme.APPLE) Ui.applyWindowStyle(this)

        // 亮螢幕、最大亮度、可顯示在鎖定畫面上
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)

        // 進入名片模式就自動開啟感應
        if (!NfcCard.isServiceEnabled(this)) NfcCard.setServiceEnabled(this, true)
        // 每次打開名片模式都先回到給客戶的正式版，避免上次切到含 IG 忘了切回來
        if (savedInstanceState == null) NfcCard.setWithIg(this, false)

        val c = this
        val fg = when (theme) {
            AppTheme.APPLE -> Color.WHITE
            AppTheme.SWISS -> AppThemeLogic.SWISS_INK
            AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK
            AppTheme.LULL -> AppThemeLogic.LULL_INK
        }
        val fg2 = when (theme) {
            AppTheme.APPLE -> Color.LTGRAY
            AppTheme.SWISS -> AppThemeLogic.SWISS_INK_2
            AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK_2
            AppTheme.LULL -> AppThemeLogic.LULL_INK_2
        }
        fun tv(t: String, size: Float, color: Int = fg, bold: Boolean = false) = TextView(c).apply {
            text = t; textSize = size; setTextColor(color); gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(c, 20), Ui.dp(c, 24), Ui.dp(c, 20), Ui.dp(c, 24))
            if (theme == AppTheme.BRUTAL) background = Ui.brutalDotBg(c) else setBackgroundColor(bg)
        }
        root.addView(tv("碰一下，或掃 QR Code", 24f, fg, bold = true))
        root.addView(tv("背面中間靠近，或掃碼", 15f, fg2).apply { setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 12)) })

        // 切換：正式版（給客戶，沒有 IG）／含 IG（朋友）
        fun opt(t: String, ig: Boolean) = tv(t, 16f, fg, bold = true).apply {
            minHeight = Ui.dp(c, 40); setOnClickListener { NfcCard.setWithIg(c, ig); showUrl() }
        }
        optFormal = opt("正式版", false); optIg = opt("含 IG", true)
        igToggle = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = when (theme) {
                AppTheme.APPLE -> Ui.rounded(Color.rgb(44, 44, 46), Ui.dpf(c, 12f))
                AppTheme.SWISS -> Ui.swissBox(c, AppThemeLogic.SWISS_BG, borderDp = 1.5f)
                AppTheme.BRUTAL -> Ui.brutalBox(c, AppThemeLogic.BRUTAL_BG, borderDp = 2.5f, shadowDp = 3f)
                AppTheme.LULL -> Ui.rounded(AppThemeLogic.LULL_SOFT, Ui.dpf(c, 22f))
            }
            val p = Ui.dp(c, if (theme == AppTheme.SWISS) 2 else 3); setPadding(p, p, p, p)
            val lp = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
            addView(optFormal, lp()); addView(optIg, lp())
        }
        root.addView(igToggle, LinearLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.78).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Ui.dp(c, 12) })

        val side = (resources.displayMetrics.widthPixels * 0.78).toInt()
        qr = ImageView(c).apply {
            background = when (theme) {
                AppTheme.APPLE -> Ui.rounded(Color.WHITE, Ui.dpf(c, 20f))
                AppTheme.SWISS -> Ui.swissBox(c, Color.WHITE, borderDp = 2f)
                AppTheme.BRUTAL -> Ui.brutalBox(c, Color.WHITE, borderDp = 2.5f, shadowDp = 5f)
                AppTheme.LULL -> Ui.rounded(Color.WHITE, Ui.dpf(c, 28f))
            }
            val p = Ui.dp(c, 14); setPadding(p, p, p, p)
        }
        root.addView(qr, LinearLayout.LayoutParams(side, side))
        urlText = tv("", 15f, fg2).apply { setPadding(0, Ui.dp(c, 8), 0, 0) }
        root.addView(urlText)

        val countColor = when (theme) {
            AppTheme.APPLE -> Color.rgb(48, 209, 88)
            AppTheme.SWISS -> AppThemeLogic.SWISS_RED
            AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK
            AppTheme.LULL -> AppThemeLogic.LULL_INK
        }
        countText = tv("", 22f, countColor, bold = true).apply { setPadding(0, Ui.dp(c, 16), 0, Ui.dp(c, 4)) }
        root.addView(countText)
        nfcWarn = tv("NFC 未開啟，現在只能用 QR Code", 16f, when (theme) { AppTheme.APPLE -> Color.rgb(255, 159, 10); AppTheme.LULL -> AppThemeLogic.LULL_ORANGE; else -> AppThemeLogic.SWISS_RED }, bold = theme != AppTheme.APPLE)
        root.addView(nfcWarn)
        nfcBtn = Ui.tintedButton(c, "開啟 NFC 設定", if (theme == AppTheme.APPLE) Color.rgb(10, 132, 255) else Ui.blue(c)) {
            try { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) } catch (_: Exception) {}
        }
        root.addView(nfcBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 8) })

        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, Ui.dp(c, 12), 0, 0) }
        row.addView(tv("感應位置：手機背面中間", 14f, fg2))
        row.addView(Ui.infoButton(
            c, "感應位置說明",
            "• 感應位置：手機背面中間（相機下方）。\n" +
                "• 三星手機的 NFC 天線在背面中央。\n" +
                "• iPhone 請用「頂端背面」靠近，跳出通知後點一下即可開啟。",
        ))
        root.addView(row)

        val closeBtn = tv("結束名片模式", 18f, when (theme) {
            AppTheme.APPLE -> Color.WHITE
            AppTheme.SWISS -> AppThemeLogic.SWISS_BG
            AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_INK
            AppTheme.LULL -> Color.WHITE
        }, bold = true).apply {
            background = when (theme) {
                AppTheme.APPLE -> Ui.rounded(Color.rgb(44, 44, 46), Ui.dpf(c, 14f))
                AppTheme.SWISS -> Ui.swissBox(c, AppThemeLogic.SWISS_INK, borderDp = 2f)
                AppTheme.BRUTAL -> Ui.brutalBox(c, AppThemeLogic.BRUTAL_LIME, borderDp = 2.5f, shadowDp = 4f)
                AppTheme.LULL -> Ui.rounded(AppThemeLogic.LULL_INK, Ui.dpf(c, 28f))
            }
            setOnClickListener { finish() }
        }
        root.addView(closeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, 56)).apply { topMargin = Ui.dp(c, 24) })

        setContentView(ScrollView(c).apply {
            if (theme == AppTheme.BRUTAL) background = Ui.brutalDotBg(c) else setBackgroundColor(bg)
            isFillViewport = true; addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        showUrl()
        val nfcOk = NfcCard.nfcOn(this) && NfcCard.hasHce(this)
        nfcWarn.visibility = if (nfcOk) View.GONE else View.VISIBLE
        nfcBtn.visibility = if (NfcCard.adapter(this) != null && !NfcCard.nfcOn(this)) View.VISIBLE else View.GONE
        if (NfcCard.adapter(this) == null) nfcWarn.text = "這支手機不支援 NFC，請用 QR Code"
        lastCount = NfcCard.taps(this)
        showCount()
        NfcCard.prefs(this).registerOnSharedPreferenceChangeListener(listener)
        // 名片模式在前景時，優先由本 App 回應（避免和其他 App 搶）
        try {
            NfcCard.adapter(this)?.let {
                CardEmulation.getInstance(it).setPreferredService(this, ComponentName(this, CardHceService::class.java))
            }
        } catch (_: Exception) {}
    }

    override fun onPause() {
        super.onPause()
        NfcCard.prefs(this).unregisterOnSharedPreferenceChangeListener(listener)
        try { NfcCard.adapter(this)?.let { CardEmulation.getInstance(it).unsetPreferredService(this) } } catch (_: Exception) {}
    }

    /** 依目前選的版本更新切換鈕、QR Code 與網址；自訂網址沒有兩種版本，就不顯示切換。 */
    private fun showUrl() {
        val canSwitch = NfcCard.meUrl(NfcCard.url(this)) != null
        igToggle.visibility = if (canSwitch) View.VISIBLE else View.GONE
        val ig = NfcCard.withIg(this)
        for ((v, on) in listOf(optFormal to !ig, optIg to ig)) {
            when (theme) {
                AppTheme.APPLE -> {
                    v.background = if (on) Ui.rounded(Color.WHITE, Ui.dpf(this, 9f)) else null
                    v.setTextColor(if (on) Color.BLACK else Color.LTGRAY)
                }
                AppTheme.SWISS -> {
                    v.setBackgroundColor(if (on) AppThemeLogic.SWISS_INK else Color.TRANSPARENT)
                    v.setTextColor(if (on) AppThemeLogic.SWISS_BG else AppThemeLogic.SWISS_INK)
                }
                AppTheme.BRUTAL -> {
                    v.setBackgroundColor(if (on) AppThemeLogic.BRUTAL_LIME else Color.TRANSPARENT)
                    v.setTextColor(AppThemeLogic.BRUTAL_INK)
                }
                AppTheme.LULL -> {
                    v.background = if (on) Ui.rounded(AppThemeLogic.LULL_CARD, Ui.dpf(this, 19f)) else null
                    v.setTextColor(if (on) AppThemeLogic.LULL_INK else AppThemeLogic.LULL_INK_2)
                }
            }
        }
        val url = NfcCard.shareUrl(this)
        qr.setImageBitmap(Qr.bitmap(url, 600))
        urlText.text = url.removePrefix("https://") + if (canSwitch) (if (ig) "　含 IG" else "　正式版") else ""
    }

    private fun showCount() {
        countText.text = "已分享 ${NfcCard.taps(this)} 次"
    }

    /** 有人讀取成功：閃高亮色＋震動，1.5 秒後自動回到待命。 */
    private fun onCount() {
        val n = NfcCard.taps(this)
        if (n <= lastCount) { lastCount = n; showCount(); return }
        lastCount = n
        countText.text = "已傳送・第 $n 位"
        root.setBackgroundColor(when (theme) {
            AppTheme.APPLE -> Color.rgb(16, 92, 40)
            AppTheme.SWISS -> AppThemeLogic.SWISS_RED
            AppTheme.BRUTAL -> AppThemeLogic.BRUTAL_LIME
            AppTheme.LULL -> 0xFFDDF1E9.toInt()
        })
        try {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {}
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (theme == AppTheme.BRUTAL) root.background = Ui.brutalDotBg(this) else root.setBackgroundColor(bg)
            showCount()
        }, 1500)
    }
}
