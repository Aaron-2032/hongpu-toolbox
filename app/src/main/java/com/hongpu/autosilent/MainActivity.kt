package com.hongpu.autosilent

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.hongpu.autosilent.core.AppTheme
import com.hongpu.autosilent.core.AppThemeLogic
import com.hongpu.autosilent.core.Feature
import com.hongpu.autosilent.core.Features
import com.hongpu.autosilent.core.ThemePrefs
import com.hongpu.autosilent.core.Ui
import com.hongpu.autosilent.features.bankmode.BankMode
import com.hongpu.autosilent.features.bankmode.BankModeActivity
import com.hongpu.autosilent.update.UpdateCard

/** 首頁：所有功能的入口（中樞），支援 Apple / 瑞士 / 粗獷 / lull 四種即時切換風格。 */
class MainActivity : Activity() {
    private lateinit var activeTheme: AppTheme
    private var appleList: Ui.Group? = null
    private var dynamicHost: LinearLayout? = null
    private lateinit var updateCard: UpdateCard

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeTheme = ThemePrefs.get(this)
        when (activeTheme) {
            AppTheme.APPLE -> buildAppleHome()
            AppTheme.SWISS -> buildSwissHome()
            AppTheme.BRUTAL -> buildBrutalHome()
            AppTheme.LULL -> buildLullHome()
        }
        updateCard.check(silent = true) // 打開 App 時自動檢查更新
    }

    override fun onResume() {
        super.onResume()
        if (ThemePrefs.get(this) != activeTheme) {
            recreate(); return
        }
        renderDynamic()
        updateCard.onResume()
        // v2.19：自動靜音不再發通知，清掉舊版留下的通知與頻道
        com.hongpu.autosilent.features.autosilent.AutoSilent.removeOldNotifications(this)
        try { com.hongpu.autosilent.features.spotify.MediaKey.ensureRunning(this) } catch (_: Exception) {}
        try { com.hongpu.autosilent.features.spotify.MediaKey.removeOldIdleNotification(this) } catch (_: Exception) {}
        try { com.hongpu.autosilent.features.nfccard.NfcCard.migrate(this) } catch (_: Exception) {}
        com.hongpu.autosilent.features.spotify.SpotifyVoiceActivity.restoreMusicIfLeftMuted(this)
        // 桌面跑馬燈：服務被系統收掉時，開 App 就接回來
        try { com.hongpu.autosilent.features.marquee.MarqueeService.ensure(this) } catch (_: Exception) {}
    }

    private fun switchTheme(t: AppTheme) {
        if (t == activeTheme) return
        ThemePrefs.set(this, t)
        recreate()
    }

    private fun toggleMasterSwitch() {
        val paused = BankMode.isOn(this)
        val r = if (paused) BankMode.disable(this) else BankMode.enable(this)
        Ui.toast(this, r.message)
        r.openSettings?.let { try { startActivity(it) } catch (_: Exception) {} }
        renderDynamic()
        window.decorView.postDelayed({ if (!isDestroyed) renderDynamic() }, 600)
    }

    private fun nonMasterFeatures(): List<Feature> = Features.all.filter { it.screen != BankModeActivity::class.java }

    private fun shortStatus(f: Feature): String {
        val s = f.status(this)?.trim().orEmpty()
        if (s.isEmpty()) return "待命中"
        return when {
            s.startsWith("尚未連結") -> "未連結"
            s.startsWith("尚未放到桌面") -> "未加入"
            s.startsWith("從 LINE") -> "待命中"
            s.contains("・") -> s.substringBefore("・").take(8)
            s.length <= 8 -> s
            else -> s.take(7) + "…"
        }
    }

    // ---------- 1. Apple HIG 首頁 ----------

    private fun buildAppleHome() {
        val col = Ui.page(this, "小工具箱", back = false, subtitle = "個人小工具中樞")
        val styleGroup = Ui.group(this, col, "介面風格", null)
        styleGroup.add(Ui.padded(this, Ui.themeSwitcher(this, activeTheme) { switchTheme(it) }, h = 12, vert = 10), inset = 0)
        appleList = Ui.group(this, col, "功能", null)
        updateCard = UpdateCard(this, col)
        col.addView(Ui.text(this, "v${BuildConfig.VERSION_NAME}・更多功能陸續加入", 13f, Ui.label2(this)).apply {
            gravity = Gravity.CENTER; setPadding(0, Ui.dp(context, 28), 0, 0)
        })
    }

    // ---------- 2. 瑞士字體排印風首頁 ----------

    private fun buildSwissHome() {
        Ui.applyWindowStyle(this)
        val c = this
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 20), Ui.dp(c, 12), Ui.dp(c, 20), Ui.dp(c, 32))
        }
        // 頂部元資訊列
        val meta = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, Ui.dp(c, 6))
        }
        fun metaTv(s: String, g: Int) = Ui.text(c, s, 10.5f, AppThemeLogic.SWISS_INK, bold = true).apply {
            letterSpacing = 0.12f; gravity = g
        }
        meta.addView(metaTv("PERSONAL TOOLS", Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        meta.addView(metaTv("TAIPEI · 2026", Gravity.CENTER), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        meta.addView(metaTv("INDEX 08", Gravity.END), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(meta)
        col.addView(View(c).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, Ui.dp(c, 1))))

        // 大主標＋版本標記
        val heroRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 4))
        }
        val titleSpan = SpannableString("小工具箱。").apply {
            setSpan(ForegroundColorSpan(AppThemeLogic.SWISS_RED), 4, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        heroRow.addView(Ui.text(c, titleSpan, 48f, AppThemeLogic.SWISS_INK, bold = true).apply {
            letterSpacing = -0.04f; setLineSpacing(0f, 0.98f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        heroRow.addView(Ui.text(c, "TOOLBOX\nv${BuildConfig.VERSION_NAME}", 11f, AppThemeLogic.SWISS_INK, bold = true).apply {
            gravity = Gravity.END; letterSpacing = 0.12f; setPadding(Ui.dp(c, 8), 0, 0, Ui.dp(c, 6))
        })
        col.addView(heroRow)

        val subRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(c, 2), 0, Ui.dp(c, 12))
        }
        subRow.addView(Ui.text(c, "八個個人小工具，一個總開關", 13f, AppThemeLogic.SWISS_INK_2),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        subRow.addView(Ui.text(c, "01 — 08", 13f, AppThemeLogic.SWISS_INK, bold = true).apply { letterSpacing = 0.08f })
        col.addView(subRow)

        // 三種風格切換（瑞士 0px 黑框 3 欄）
        col.addView(Ui.themeSwitcher(c, activeTheme) { switchTheme(it) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(c, 14)
            })

        // 動態區：00 總開關 + 01..05 索引列
        dynamicHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(dynamicHost)

        // 底部更新列（2dp 粗黑線）
        col.addView(View(c).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(2, Ui.dp(c, 2))).apply {
                topMargin = Ui.dp(c, 14)
            })
        val ft = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(c, 12), 0, Ui.dp(c, 4))
        }
        val ftLeft = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val verTitle = Ui.text(c, "v${BuildConfig.VERSION_NAME}", 22f, AppThemeLogic.SWISS_INK, bold = true)
        val verSub = Ui.text(c, "已是最新版本", 11.5f, AppThemeLogic.SWISS_INK_2).apply { letterSpacing = 0.04f }
        ftLeft.addView(verTitle); ftLeft.addView(verSub)
        ft.addView(ftLeft, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val updBtn = Ui.text(c, "檢查更新 →", 15.5f, AppThemeLogic.SWISS_RED, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL; minHeight = Ui.dp(c, 40)
            setPadding(Ui.dp(c, 12), Ui.dp(c, 6), 0, Ui.dp(c, 6))
            background = Ui.pressable(c, null)
        }
        ft.addView(updBtn)
        col.addView(ft)
        updateCard = UpdateCard(c, verTitle, verSub, updBtn, actionSuffix = "→")

        setContentView(ScrollView(c).apply {
            isFillViewport = true; setBackgroundColor(AppThemeLogic.SWISS_BG); addView(col)
        })
    }

    // ---------- 3. 新粗獷機能風首頁 ----------

    private fun buildBrutalHome() {
        Ui.applyWindowStyle(this)
        val c = this
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 32))
        }
        // 頂部 Logo + 版本徽章
        val top = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, Ui.dp(c, 14))
        }
        val logo = Ui.text(c, "小工具箱", 24f, AppThemeLogic.BRUTAL_BG, bold = true).apply {
            background = Ui.brutalBox(c, AppThemeLogic.BRUTAL_INK, shadowColor = AppThemeLogic.BRUTAL_ORANGE, borderDp = 2.5f, shadowDp = 4f)
            setPadding(Ui.dp(c, 14), Ui.dp(c, 7), Ui.dp(c, 14), Ui.dp(c, 7))
            letterSpacing = 0.04f
        }
        top.addView(logo)
        top.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        val verBadge = Ui.text(c, "v${BuildConfig.VERSION_NAME}", 14f, AppThemeLogic.BRUTAL_INK, bold = true).apply {
            background = Ui.brutalBox(c, AppThemeLogic.BRUTAL_BG, borderDp = 2.5f, shadowDp = 3f)
            setPadding(Ui.dp(c, 10), Ui.dp(c, 5), Ui.dp(c, 10), Ui.dp(c, 5))
        }
        top.addView(verBadge)
        col.addView(top)

        // 三種風格切換（粗獷 2.5dp 粗黑框硬陰影鍵帽）
        col.addView(Ui.themeSwitcher(c, activeTheme) { switchTheme(it) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(c, 16)
            })

        // 動態區：萊姆總開關卡 + 2 欄高彩度卡片網格
        dynamicHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(dynamicHost)

        // 底部更新列
        val foot = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(c, 18), 0, 0)
        }
        val verBox = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.brutalBox(c, AppThemeLogic.BRUTAL_BG, borderDp = 2.5f, shadowDp = 3f)
            setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8))
        }
        val verTitle = Ui.text(c, "v${BuildConfig.VERSION_NAME}", 18f, AppThemeLogic.BRUTAL_INK, bold = true)
        val verSub = Ui.text(c, "已是最新版本", 11.5f, AppThemeLogic.BRUTAL_INK_2)
        verBox.addView(verTitle); verBox.addView(verSub)
        foot.addView(verBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = Ui.dp(c, 10)
        })
        val updBtn = Ui.text(c, "檢查更新 ↻", 16f, AppThemeLogic.BRUTAL_BG, bold = true).apply {
            gravity = Gravity.CENTER; minHeight = Ui.dp(c, 52)
            background = Ui.pressable(c, Ui.brutalBox(c, AppThemeLogic.BRUTAL_INK, shadowColor = AppThemeLogic.BRUTAL_LIME, borderDp = 2.5f, shadowDp = 4f))
            setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8))
        }
        foot.addView(updBtn)
        col.addView(foot)
        updateCard = UpdateCard(c, verTitle, verSub, updBtn, actionSuffix = "↻")

        setContentView(ScrollView(c).apply {
            isFillViewport = true; background = Ui.brutalDotBg(c); addView(col)
        })
    }

    // ---------- 動態內容更新 ----------

    private fun renderDynamic() {
        when (activeTheme) {
            AppTheme.APPLE -> renderAppleFeatures()
            AppTheme.SWISS -> renderSwissContent()
            AppTheme.BRUTAL -> renderBrutalContent()
            AppTheme.LULL -> renderLullContent()
        }
    }

    private fun renderAppleFeatures() {
        val list = appleList ?: return
        list.card.removeAllViews()
        var first = true
        for (f in Features.all) {
            if (!first) list.card.addView(Ui.divider(this, Ui.dp(this, 58)))
            first = false
            val r = Ui.row(this, f.icon, getColor(f.tint), f.title, f.status(this) ?: f.description, chevron = true) {
                startActivity(Intent(this, f.screen))
            }
            r.view.minimumHeight = Ui.dp(this, 60)
            list.card.addView(r.view)
        }
    }

    private fun renderSwissContent() {
        val host = dynamicHost ?: return
        val c = this
        host.removeAllViews()

        // 2dp 頂部粗線
        host.addView(View(c).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(2, Ui.dp(c, 2))))

        // 00 MASTER SWITCH
        val running = !BankMode.isOn(c)
        val master = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val left = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 14))
            background = Ui.pressable(c, null)
            setOnClickListener { startActivity(Intent(c, BankModeActivity::class.java)) }
        }
        left.addView(Ui.text(c, "00  MASTER SWITCH", 10.5f, AppThemeLogic.SWISS_INK, bold = true).apply { letterSpacing = 0.14f })
        left.addView(Ui.text(c, "小工具總開關", 27f, AppThemeLogic.SWISS_INK, bold = true).apply {
            setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 4)); letterSpacing = -0.02f
        })
        val stTxt = if (running) "運作中 ・ 小工具正常運作" else "已暫停 ・ 可開銀行／支付 App"
        val stSpan = SpannableString(stTxt).apply {
            setSpan(ForegroundColorSpan(if (running) AppThemeLogic.SWISS_RED else AppThemeLogic.SWISS_INK), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        left.addView(Ui.text(c, stSpan, 13.5f, AppThemeLogic.SWISS_INK, bold = false))
        master.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        master.addView(View(c).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
            LinearLayout.LayoutParams(maxOf(1, Ui.dp(c, 1)), ViewGroup.LayoutParams.MATCH_PARENT))

        val right = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.END
            setPadding(Ui.dp(c, 14), Ui.dp(c, 10), 0, Ui.dp(c, 10))
            background = Ui.pressable(c, null)
            setOnClickListener { toggleMasterSwitch() }
        }
        val onBlk = Ui.text(c, if (running) "ON" else "OFF", 36f, if (running) AppThemeLogic.SWISS_BG else Color.WHITE, bold = true).apply {
            setBackgroundColor(if (running) AppThemeLogic.SWISS_INK else AppThemeLogic.SWISS_RED)
            setPadding(Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 6))
            gravity = Gravity.CENTER; minWidth = Ui.dp(c, 88)
        }
        right.addView(onBlk)
        val swBar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.swissBox(c, AppThemeLogic.SWISS_BG, borderDp = 2f)
            val b = Ui.dp(c, 2); setPadding(b, b, b, b)
        }
        swBar.addView(View(c).apply { setBackgroundColor(if (running) AppThemeLogic.SWISS_RED else AppThemeLogic.SWISS_BG) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        swBar.addView(View(c).apply { setBackgroundColor(if (running) AppThemeLogic.SWISS_BG else AppThemeLogic.SWISS_INK) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        right.addView(swBar, LinearLayout.LayoutParams(Ui.dp(c, 88), Ui.dp(c, 26)).apply { topMargin = Ui.dp(c, 8) })
        val swLbl = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        swLbl.addView(Ui.text(c, "開", 11f, AppThemeLogic.SWISS_INK, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        swLbl.addView(Ui.text(c, "關", 11f, AppThemeLogic.SWISS_INK, bold = true).apply { gravity = Gravity.END },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        right.addView(swLbl, LinearLayout.LayoutParams(Ui.dp(c, 88), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(c, 3) })
        master.addView(right)
        host.addView(master)

        host.addView(View(c).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(2, Ui.dp(c, 2))))

        // 01 .. 05 索引列
        nonMasterFeatures().forEachIndexed { idx, f ->
            val hot = idx == 2 // 第 3 項（LINE 抓取／重點項目）用瑞士紅編號點綴
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = Ui.dp(c, 72)
                setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 10))
                background = Ui.pressable(c, null)
                setOnClickListener { startActivity(Intent(c, f.screen)) }
            }
            val no = Ui.text(c, AppThemeLogic.indexLabel(idx + 1), 34f,
                if (hot) AppThemeLogic.SWISS_RED else AppThemeLogic.SWISS_INK, bold = true).apply {
                letterSpacing = -0.04f
            }
            row.addView(no, LinearLayout.LayoutParams(Ui.dp(c, 58), ViewGroup.LayoutParams.WRAP_CONTENT))
            val mid = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, Ui.dp(c, 8), 0) }
            mid.addView(Ui.text(c, f.title, 20f, AppThemeLogic.SWISS_INK, bold = true))
            mid.addView(Ui.text(c, f.status(c) ?: f.description, 12.5f, AppThemeLogic.SWISS_INK_2).apply {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, Ui.dp(c, 2), 0, 0)
            })
            row.addView(mid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val st = shortStatus(f)
            val tag = Ui.text(c, st, 11.5f, AppThemeLogic.SWISS_BG, bold = true).apply {
                setPadding(Ui.dp(c, 7), Ui.dp(c, 4), Ui.dp(c, 7), Ui.dp(c, 4))
                maxLines = 1
                when {
                    hot -> { setTextColor(Color.WHITE); setBackgroundColor(AppThemeLogic.SWISS_RED) }
                    st.contains("未") -> { setTextColor(AppThemeLogic.SWISS_INK); background = Ui.swissBox(c, AppThemeLogic.SWISS_BG, borderDp = 1.5f) }
                    else -> { setTextColor(AppThemeLogic.SWISS_BG); setBackgroundColor(AppThemeLogic.SWISS_INK) }
                }
            }
            row.addView(tag)
            host.addView(row)
            host.addView(View(c).apply { setBackgroundColor(AppThemeLogic.SWISS_INK) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, Ui.dp(c, 1))))
        }
    }

    private fun renderBrutalContent() {
        val host = dynamicHost ?: return
        val c = this
        host.removeAllViews()

        // MASTER 總開關大色塊卡
        val running = !BankMode.isOn(c)
        val masterFill = if (running) AppThemeLogic.BRUTAL_LIME else AppThemeLogic.BRUTAL_PINK
        val master = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.brutalBox(c, masterFill, borderDp = 2.5f, shadowDp = 6f)
            setPadding(Ui.dp(c, 14), Ui.dp(c, 14), Ui.dp(c, 14), Ui.dp(c, 14))
        }
        master.addView(Ui.text(c, "MASTER ・ 總開關", 11f, masterFill, bold = true).apply {
            setBackgroundColor(AppThemeLogic.BRUTAL_INK)
            setPadding(Ui.dp(c, 8), Ui.dp(c, 3), Ui.dp(c, 8), Ui.dp(c, 3))
            letterSpacing = 0.08f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val mrow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 10))
        }
        val mleft = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.pressable(c, null)
            setOnClickListener { startActivity(Intent(c, BankModeActivity::class.java)) }
        }
        mleft.addView(Ui.text(c, "小工具總開關", 27f, AppThemeLogic.BRUTAL_INK, bold = true))
        mleft.addView(Ui.text(c, if (running) "● 運作中" else "● 已暫停", 15f, AppThemeLogic.BRUTAL_INK, bold = true).apply {
            setPadding(0, Ui.dp(c, 4), 0, 0)
        })
        mrow.addView(mleft, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // 厚實「開 | 關」大開關
        val bigSw = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Ui.brutalBox(c, AppThemeLogic.BRUTAL_BG, borderDp = 2.5f, shadowDp = 3f)
            setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4))
            setOnClickListener { toggleMasterSwitch() }
        }
        fun half(lbl: String, active: Boolean) = Ui.text(c, lbl, 15f,
            if (active) masterFill else AppThemeLogic.BRUTAL_INK, bold = true).apply {
            gravity = Gravity.CENTER; minHeight = Ui.dp(c, 40)
            if (active) setBackgroundColor(AppThemeLogic.BRUTAL_INK)
        }
        bigSw.addView(half("開", running), LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 40)))
        bigSw.addView(half("關", !running), LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 40)))
        mrow.addView(bigSw)
        master.addView(mrow)

        master.addView(View(c).apply { setBackgroundColor(AppThemeLogic.BRUTAL_INK) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(2, Ui.dp(c, 2))))
        master.addView(Ui.text(c, "要開銀行、支付等 App 前 → 切到「關」暫停，用完再切回「開」", 12.5f, AppThemeLogic.BRUTAL_INK, bold = false).apply {
            setPadding(0, Ui.dp(c, 8), 0, 0)
        })
        host.addView(master, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(c, 16)
        })

        // 01 .. 04：兩欄高彩度卡片
        val feats = nonMasterFeatures()
        var i = 0
        while (i < feats.size) {
            if (i == feats.size - 1 && feats.size % 2 == 1) {
                // 最後一張全寬（像概念圖 05 粉紅卡）
                host.addView(brutalFeatureCard(feats[i], i, fullWidth = true),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                i++
            } else {
                val pair = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
                pair.addView(brutalFeatureCard(feats[i], i, fullWidth = false),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = Ui.dp(c, 12) })
                if (i + 1 < feats.size) {
                    pair.addView(brutalFeatureCard(feats[i + 1], i + 1, fullWidth = false),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
                }
                host.addView(pair, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = Ui.dp(c, 14)
                })
                i += 2
            }
        }
    }

    private fun brutalFeatureCard(f: Feature, idx: Int, fullWidth: Boolean): View {
        val c = this
        val fill = AppThemeLogic.brutalCardColor(idx)
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.pressable(c, Ui.brutalBox(c, fill, borderDp = 2.5f, shadowDp = 4f))
            setPadding(Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 12))
            if (!fullWidth) minimumHeight = Ui.dp(c, 142)
            setOnClickListener { startActivity(Intent(c, f.screen)) }
        }
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val num = Ui.text(c, AppThemeLogic.indexLabel(idx + 1), 12f, AppThemeLogic.BRUTAL_BG, bold = true).apply {
            setBackgroundColor(AppThemeLogic.BRUTAL_INK)
            gravity = Gravity.CENTER
            setPadding(Ui.dp(c, 7), Ui.dp(c, 3), Ui.dp(c, 7), Ui.dp(c, 3))
        }
        head.addView(num)
        if (fullWidth) {
            head.addView(Ui.text(c, f.title, 19f, AppThemeLogic.BRUTAL_INK, bold = true).apply {
                setPadding(Ui.dp(c, 10), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(brutalPill(shortStatus(f)))
            card.addView(head)
            card.addView(Ui.text(c, f.status(c) ?: f.description, 12.5f, AppThemeLogic.BRUTAL_INK, bold = true).apply {
                background = Ui.swissBox(c, AppThemeLogic.BRUTAL_BG, borderDp = 2f, borderColor = AppThemeLogic.BRUTAL_INK)
                setPadding(Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 6))
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(c, 10)
            })
        } else {
            card.addView(head)
            card.addView(Ui.text(c, f.title, 18.5f, AppThemeLogic.BRUTAL_INK, bold = true).apply {
                setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 4))
            })
            card.addView(Ui.text(c, f.description, 12f, AppThemeLogic.BRUTAL_INK).apply {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            })
            card.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
            card.addView(brutalPill(shortStatus(f)),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(c, 10)
                })
        }
        return card
    }

    private fun brutalPill(s: String) = Ui.text(this, s, 11.5f, AppThemeLogic.BRUTAL_INK, bold = true).apply {
        background = Ui.swissBox(this@MainActivity, AppThemeLogic.BRUTAL_BG, borderDp = 2f, borderColor = AppThemeLogic.BRUTAL_INK)
        setPadding(Ui.dp(this@MainActivity, 7), Ui.dp(this@MainActivity, 3), Ui.dp(this@MainActivity, 7), Ui.dp(this@MainActivity, 3))
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }

    // ---------- 4. lull 極簡玩心風首頁 ----------

    private fun lullGreeting(): String {
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return when (h) {
            in 4..10 -> "good morning"
            in 11..16 -> "good afternoon"
            in 17..21 -> "good evening"
            else -> "good night"
        }
    }

    private fun buildLullHome() {
        Ui.applyWindowStyle(this)
        val c = this
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 20), Ui.dp(c, 14), Ui.dp(c, 20), Ui.dp(c, 36))
        }
        col.addView(Ui.text(c, lullGreeting(), 14f, Ui.LULL_GREETING).apply {
            setPadding(Ui.dp(c, 4), Ui.dp(c, 6), 0, 0)
        })
        val hero = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 4), 0, 0, Ui.dp(c, 18))
        }
        hero.addView(Ui.text(c, "小工具箱", 40f, AppThemeLogic.LULL_INK).apply {
            typeface = Ui.lullTypeface(c, 500); letterSpacing = -0.01f
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // 圓形版本徽章（像 lull 右上角的圓形按鈕）
        hero.addView(Ui.text(c, BuildConfig.VERSION_NAME, 13f, AppThemeLogic.LULL_INK, bold = true).apply {
            gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                setShape(android.graphics.drawable.GradientDrawable.OVAL)
                setColor(Color.TRANSPARENT)
                setStroke(maxOf(1, Ui.dpf(c, 1f).toInt()), AppThemeLogic.LULL_HAIRLINE)
            }
        }, LinearLayout.LayoutParams(Ui.dp(c, 46), Ui.dp(c, 46)))
        col.addView(hero)

        col.addView(Ui.themeSwitcher(c, activeTheme) { switchTheme(it) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(c, 6)
            })

        dynamicHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(dynamicHost)

        // 底部更新列
        val foot = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 4), Ui.dp(c, 22), 0, 0)
        }
        val fl = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val verTitle = Ui.text(c, "v${BuildConfig.VERSION_NAME}", 18f, AppThemeLogic.LULL_INK, bold = true)
        val verSub = Ui.text(c, "已是最新版本", 12.5f, AppThemeLogic.LULL_INK_2)
        fl.addView(verTitle); fl.addView(verSub)
        foot.addView(fl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val updBtn = Ui.text(c, "檢查更新", 14.5f, AppThemeLogic.LULL_INK, bold = true).apply {
            gravity = Gravity.CENTER; minHeight = Ui.dp(c, 42)
            setPadding(Ui.dp(c, 18), 0, Ui.dp(c, 18), 0)
            background = Ui.pressable(c, Ui.rounded(AppThemeLogic.LULL_CARD, Ui.dpf(c, 21f)), Ui.dpf(c, 21f))
        }
        foot.addView(updBtn)
        col.addView(foot)
        updateCard = UpdateCard(c, verTitle, verSub, updBtn)

        setContentView(ScrollView(c).apply {
            isFillViewport = true; setBackgroundColor(AppThemeLogic.LULL_BG); addView(col)
        })
    }

    /** 功能狀態 → 形狀份量：未啟用／未連結為空心圓，啟用為實心圓，狀態越豐富花瓣越多。 */
    private fun lullLevel(f: Feature): Int {
        val s = f.status(this)?.trim().orEmpty()
        if (s.isEmpty()) return 1
        if (s.startsWith("未") || s.startsWith("尚未")) return 0
        val parts = s.split("・", "·").size
        return (parts + 1).coerceIn(2, 5)
    }

    private fun lullSectionLabel(label: String, trailing: View? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(context, 18), Ui.dp(context, 22), Ui.dp(context, 14), Ui.dp(context, 8))
        addView(Ui.text(context, Ui.lullParen(label), 13f, AppThemeLogic.LULL_INK_2).apply { letterSpacing = 0.06f },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) addView(trailing)
    }

    private fun renderLullContent() {
        val host = dynamicHost ?: return
        val c = this
        host.removeAllViews()
        val feats = nonMasterFeatures()

        // ( today )：總開關＋點點進度（啟用中的功能數）
        val active = feats.count { lullLevel(it) > 0 }
        val dots = View(c).apply { background = Ui.lullDots(c, feats.size, active) }
        val dotsLabel = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(dots, LinearLayout.LayoutParams(Ui.dp(c, 11 * feats.size + 3 * (feats.size - 1)), Ui.dp(c, 11)))
            addView(Ui.text(c, "  $active / ${feats.size}", 12.5f, AppThemeLogic.LULL_INK_2))
        }
        host.addView(lullSectionLabel("today", dotsLabel))

        val running = !BankMode.isOn(c)
        val master = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(AppThemeLogic.LULL_CARD, Ui.dpf(c, 28f))
            setPadding(Ui.dp(c, 18), Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 16))
        }
        val blobLevel = if (running) (active + 1).coerceIn(1, 5) else 0
        val blob = FrameLayout(c).apply {
            background = Ui.lullBlob(c, blobLevel)
            addView(Ui.text(c, "${feats.size}", 17f, if (running) Color.WHITE else AppThemeLogic.LULL_INK_2, bold = true).apply {
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        master.addView(blob, LinearLayout.LayoutParams(Ui.dp(c, 54), Ui.dp(c, 54)).apply { marginEnd = Ui.dp(c, 14) })
        val mleft = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.pressable(c, null, Ui.dpf(c, 16f))
            setOnClickListener { startActivity(Intent(c, BankModeActivity::class.java)) }
        }
        mleft.addView(Ui.text(c, "小工具總開關", 19f, AppThemeLogic.LULL_INK, bold = true))
        mleft.addView(Ui.text(c, if (running) "運作中" else "已暫停", 13.5f, AppThemeLogic.LULL_INK_2).apply {
            setPadding(0, Ui.dp(c, 2), 0, 0)
        })
        master.addView(mleft, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Ui.switch(c) { toggleMasterSwitch() }
        Ui.setChecked(sw, running)
        master.addView(sw)
        host.addView(master)

        // ( tools )：白色大圓角清單，每列左側是隨狀態變形的小圓形
        host.addView(lullSectionLabel("tools"))
        val list = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(AppThemeLogic.LULL_CARD, Ui.dpf(c, 28f))
            clipToOutline = true
        }
        feats.forEachIndexed { idx, f ->
            if (idx > 0) list.addView(Ui.divider(c, Ui.dp(c, 70)))
            val level = lullLevel(f)
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = Ui.dp(c, 68)
                setPadding(Ui.dp(c, 16), Ui.dp(c, 10), Ui.dp(c, 16), Ui.dp(c, 10))
                background = Ui.pressable(c, null)
                setOnClickListener { startActivity(Intent(c, f.screen)) }
            }
            val shape = FrameLayout(c).apply {
                background = Ui.lullBlob(c, level)
                addView(android.widget.ImageView(c).apply {
                    setImageResource(f.icon)
                    setColorFilter(if (level == 0) AppThemeLogic.LULL_INK_2 else Color.WHITE)
                }, FrameLayout.LayoutParams(Ui.dp(c, 19), Ui.dp(c, 19), Gravity.CENTER))
            }
            row.addView(shape, LinearLayout.LayoutParams(Ui.dp(c, 42), Ui.dp(c, 42)).apply { marginEnd = Ui.dp(c, 14) })
            val mid = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            mid.addView(Ui.text(c, f.title, 17f, AppThemeLogic.LULL_INK, bold = true))
            val st = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Ui.dp(c, 2), 0, 0)
            }
            st.addView(View(c).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    setShape(android.graphics.drawable.GradientDrawable.OVAL)
                    setColor(if (level == 0) AppThemeLogic.LULL_SOFT else AppThemeLogic.lullDotColor(idx))
                }
            }, LinearLayout.LayoutParams(Ui.dp(c, 6), Ui.dp(c, 6)).apply { marginEnd = Ui.dp(c, 6) })
            st.addView(Ui.text(c, f.status(c) ?: f.description, 13f, AppThemeLogic.LULL_INK_2).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            mid.addView(st)
            row.addView(mid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(Ui.text(c, "›", 22f, AppThemeLogic.LULL_INK_3).apply { setPadding(Ui.dp(c, 6), 0, 0, Ui.dp(c, 2)) })
            list.addView(row)
        }
        host.addView(list)
    }
}
