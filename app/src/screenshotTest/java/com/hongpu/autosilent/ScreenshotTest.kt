package com.hongpu.autosilent

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import com.hongpu.autosilent.features.autosilent.AutoSilentActivity
import com.hongpu.autosilent.features.marquee.MarqueeActivity
import com.hongpu.autosilent.features.nfccard.NameCardActivity
import com.hongpu.autosilent.features.nfccard.NfcCardActivity
import com.hongpu.autosilent.features.spotify.SpotifyActivity
import com.hongpu.autosilent.features.spotify.SpotifyVoiceActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** 本機產生 UI 截圖（SCREENSHOTS=1 ./gradlew testReleaseUnitTest --tests '*ScreenshotTest*'）。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ScreenshotTest {
    private val out = File(System.getenv("SCREENSHOT_DIR") ?: "/tmp/screens").apply { mkdirs() }

    private fun shoot(name: String, cls: Class<out Activity>, intent: android.content.Intent? = null, prep: (Activity) -> Unit = {}) {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        val a = (if (intent != null) Robolectric.buildActivity(cls, intent) else Robolectric.buildActivity(cls)).setup().get()
        ShadowLooper.idleMainLooper()
        prep(a)
        ShadowLooper.idleMainLooper()
        val root = a.window.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val w = 1080
        val content: View = if (root is ScrollView) root.getChildAt(0) else root
        content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            if (root is ScrollView) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            else View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY))
        val h = maxOf(content.measuredHeight, 2340)
        content.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        (root.background ?: a.window.decorView.background)?.let { it.setBounds(0, 0, w, h); it.draw(cv) }
        content.draw(cv)
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun all(suffix: String) {
        shoot("home$suffix", MainActivity::class.java)
        shoot("autosilent$suffix", AutoSilentActivity::class.java)
        shoot("spotify$suffix", SpotifyActivity::class.java)
        shoot("nfc$suffix", NfcCardActivity::class.java)
        shoot("marquee$suffix", MarqueeActivity::class.java)
        shoot("linerpa$suffix", com.hongpu.autosilent.features.linerpa.LineRpaActivity::class.java)
        shoot("bankmode$suffix", com.hongpu.autosilent.features.bankmode.BankModeActivity::class.java)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun lineCase() {
        val app = RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        val c = com.hongpu.autosilent.features.linerpa.LineCase("demo", "範例客戶 採購群", com.hongpu.autosilent.features.linerpa.CaseSource.RPA,
            now - 120_000, now - 120_000, listOf(
                com.hongpu.autosilent.features.linerpa.ChatMessage("王小明", "請報價 A 型鋼架 20 組", "上午 10:25", date = "今天"),
                com.hongpu.autosilent.features.linerpa.ChatMessage("王小明", "標單.xlsx", "上午 10:27", com.hongpu.autosilent.features.linerpa.MsgKind.FILE, "標單.xlsx", "52.3 KB", "今天"),
                com.hongpu.autosilent.features.linerpa.ChatMessage("我", "收到，今天回覆您", "上午 10:30", date = "今天", outgoing = true)), pages = 3)
        com.hongpu.autosilent.features.linerpa.LineRpa.Store.save(app, c)
        com.hongpu.autosilent.features.linerpa.LineRpa.Store.save(app, c.copy(id = "n1", chat = "陳經理", source = com.hongpu.autosilent.features.linerpa.CaseSource.NOTIFICATION, updatedAt = now - 3_600_000))
        shoot("linerpa_list", com.hongpu.autosilent.features.linerpa.LineRpaActivity::class.java)
        shoot("linecase", com.hongpu.autosilent.features.linerpa.LineCaseActivity::class.java,
            android.content.Intent(app, com.hongpu.autosilent.features.linerpa.LineCaseActivity::class.java).putExtra("case_id", "demo"))
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun light() {
        RuntimeEnvironment.getApplication().getSharedPreferences("auto_silent", 0).edit().putBoolean("enabled", true).commit()
        com.hongpu.autosilent.features.spotify.LibraryStore.save(RuntimeEnvironment.getApplication(), com.hongpu.autosilent.features.spotify.LibraryCache(
            userId = "me", lastSyncedAt = System.currentTimeMillis() - 20_000,
            playlists = listOf(
                com.hongpu.autosilent.features.spotify.LibPlaylist("p1", "spotify:playlist:p1", "Your Top Songs 2026", 100, "Spotify", "spotify", true, listOf("2026", "年度")),
                com.hongpu.autosilent.features.spotify.LibPlaylist("p2", "spotify:playlist:p2", "開車必聽", 40, "宏浦", "me", true)),
            tracks = listOf(com.hongpu.autosilent.features.spotify.LibTrack("spotify:track:t1", "晴天", "周杰倫", "已按讚的歌曲")),
            likedAliases = listOf("最愛")))
        all("_light")
    }

    @Test @Config(qualifiers = "w411dp-h891dp-night-xxhdpi") fun dark() {
        RuntimeEnvironment.getApplication().getSharedPreferences("auto_silent", 0).edit().putBoolean("enabled", true).commit()
        all("_dark")
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun voice() {
        RuntimeEnvironment.getApplication().getSharedPreferences("spotify", 0).edit().putString("refresh", "x").commit()
        shoot("voice_listening", SpotifyVoiceActivity::class.java) { a ->
            val m = a.javaClass.getDeclaredMethod("setState", String::class.java, Int::class.javaPrimitiveType, String::class.java, String::class.java)
            m.isAccessible = true
            m.invoke(a, "請說出歌名…", android.graphics.Color.WHITE, "「周杰倫 晴天」", "例如：周杰倫 晴天")
            val f = a.javaClass.getDeclaredField("retryBtn"); f.isAccessible = true
            (f.get(a) as View).visibility = View.GONE
        }
        shoot("voice_confirm", SpotifyVoiceActivity::class.java) { a ->
            val m = a.javaClass.getDeclaredMethod("setState", String::class.java, Int::class.javaPrimitiveType, String::class.java, String::class.java)
            m.isAccessible = true
            m.invoke(a, "確認回覆", android.graphics.Color.rgb(255, 214, 10), "『我十分鐘後到』", "給 IG 的小明\n說「送出」才會發送，說「取消」就不送")
            val f = a.javaClass.getDeclaredField("retryBtn"); f.isAccessible = true
            (f.get(a) as View).visibility = View.GONE
            val s = a.javaClass.getDeclaredField("sendBtn"); s.isAccessible = true
            (s.get(a) as View).visibility = View.VISIBLE
        }
        shoot("namecard", NameCardActivity::class.java)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun marquee() {
        val app = RuntimeEnvironment.getApplication()
        val i = android.content.Intent(app, com.hongpu.autosilent.features.marquee.MarqueeConfigActivity::class.java)
            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, 7)
        shoot("marquee_config", com.hongpu.autosilent.features.marquee.MarqueeConfigActivity::class.java, i)
        // 小工具實際畫面
        val M = com.hongpu.autosilent.features.marquee.MqConfig()
        val cases = listOf(
            "mq_scroll" to M.copy(text = "😀 早安\n記得喝水 💧\n今天也要加油 ✨ 這是一段比較長的跑馬燈文字", bold = true),
            "mq_fit" to M.copy(text = "🌙 早點睡", align = 0, bgColor = 0xFF1B2430.toInt(), bgAlpha = 230),
            "mq_static" to M.copy(scroll = false, text = "第一行待辦\n第二行 🍎\n第三行很長很長很長很長很長很長很長很長很長很長", shadow = true, bgAlpha = 0, textColor = 0xFFFFD54F.toInt()),
        )
        for ((n, cfg) in cases) {
            val r = com.hongpu.autosilent.features.marquee.MarqueeRenderer(app, cfg, 945, 184)
            r.frame(if (r.scrolls) 120f else 0f)
            val bmp = r.frame(if (r.scrolls) 120f else 0f)
            val out2 = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
            Canvas(out2).apply { drawColor(0xFF6A7FB0.toInt()); drawBitmap(bmp, 0f, 0f, null) }
            File(out, "$n.png").outputStream().use { out2.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun themes() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("auto_silent", 0).edit().putBoolean("enabled", true).commit()

        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.APPLE)
        shoot("home_apple", MainActivity::class.java)

        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.SWISS)
        shoot("home_swiss", MainActivity::class.java)
        shoot("bankmode_swiss", com.hongpu.autosilent.features.bankmode.BankModeActivity::class.java)
        shoot("autosilent_swiss", AutoSilentActivity::class.java)
        shoot("spotify_swiss", SpotifyActivity::class.java)

        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.BRUTAL)
        shoot("home_brutal", MainActivity::class.java)
        shoot("bankmode_brutal", com.hongpu.autosilent.features.bankmode.BankModeActivity::class.java)
        shoot("autosilent_brutal", AutoSilentActivity::class.java)
        shoot("spotify_brutal", SpotifyActivity::class.java)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-night-xxhdpi") fun themesSystemNight() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("auto_silent", 0).edit().putBoolean("enabled", true).commit()
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.SWISS)
        shoot("home_swiss_night", MainActivity::class.java)
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.BRUTAL)
        shoot("home_brutal_night", MainActivity::class.java)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun library() {
        val app = RuntimeEnvironment.getApplication()
        val themes = listOf(
            "apple" to com.hongpu.autosilent.core.AppTheme.APPLE,
            "swiss" to com.hongpu.autosilent.core.AppTheme.SWISS,
            "brutal" to com.hongpu.autosilent.core.AppTheme.BRUTAL,
        )
        for ((n, t) in themes) {
            com.hongpu.autosilent.core.ThemePrefs.set(app, t)
            com.hongpu.autosilent.features.library.LibraryQrPrefs.clearLineId(app)
            shoot("library_unset_$n", com.hongpu.autosilent.features.library.LibraryQrActivity::class.java)
            com.hongpu.autosilent.features.library.LibraryQrPrefs.setLineId(app, "U00000000000000000000000000000000")
            shoot("library_$n", com.hongpu.autosilent.features.library.LibraryQrActivity::class.java) { a ->
                // 模擬已取得的 QR（不連網）：用假字串畫 QR 並顯示倒數
                val img = a.javaClass.getDeclaredField("qrImage").apply { isAccessible = true }.get(a) as android.widget.ImageView
                img.setImageBitmap(com.hongpu.autosilent.features.library.LibraryQrBitmap.make("DEMO-QR-CODE-0001", 720))
                img.visibility = View.VISIBLE
                (a.javaClass.getDeclaredField("qrMessage").apply { isAccessible = true }.get(a) as View).visibility = View.GONE
                (a.javaClass.getDeclaredField("countdown").apply { isAccessible = true }.get(a) as android.widget.TextView).text = "剩 47 秒"
                (a.javaClass.getDeclaredField("validText").apply { isAccessible = true }.get(a) as android.widget.TextView).text = "有效至 18:41:26・歸零自動刷新"
            }
            shoot("home7_$n", MainActivity::class.java)
        }
        // 桌面小工具（App 外部畫面）
        val L = com.hongpu.autosilent.features.library.LibraryQrPrefs
        fun widget(name: String) {
            val rv = com.hongpu.autosilent.features.library.LibraryQrWidgetProvider.build(app)
            val v = rv.apply(app, android.widget.FrameLayout(app))
            val w = 720; val h = 840
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply { drawColor(0xFF6A7FB0.toInt()); v.draw(this) }
            File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        L.clearLineId(app); widget("lq_widget_unset")
        L.setLineId(app, "U00000000000000000000000000000000"); L.clearWidgetQr(app); widget("lq_widget_idle")
        L.setWidgetQr(app, "DEMO-QR-CODE-0001", System.currentTimeMillis() + 47_000); widget("lq_widget_qr")
        L.setWidgetError(app, "無法連線到圖書館系統，請確認網路"); widget("lq_widget_error")
        L.clearWidgetQr(app)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-night-xxhdpi") fun libraryNight() {
        val app = RuntimeEnvironment.getApplication()
        com.hongpu.autosilent.features.library.LibraryQrPrefs.clearLineId(app)
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.SWISS)
        shoot("library_swiss_night", com.hongpu.autosilent.features.library.LibraryQrActivity::class.java)
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.BRUTAL)
        shoot("library_brutal_night", com.hongpu.autosilent.features.library.LibraryQrActivity::class.java)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun scrollGuard() {
        val app = RuntimeEnvironment.getApplication()
        val themes = listOf(
            "apple" to com.hongpu.autosilent.core.AppTheme.APPLE,
            "swiss" to com.hongpu.autosilent.core.AppTheme.SWISS,
            "brutal" to com.hongpu.autosilent.core.AppTheme.BRUTAL,
        )
        com.hongpu.autosilent.features.scrollguard.ScrollGuardPrefs.setEnabled(app, true)
        for ((n, t) in themes) {
            com.hongpu.autosilent.core.ThemePrefs.set(app, t)
            shoot("home8_$n", MainActivity::class.java)
            shoot("scrollguard_$n", com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-night-xxhdpi") fun scrollGuardNight() {
        val app = RuntimeEnvironment.getApplication()
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.SWISS)
        shoot("scrollguard_swiss_night", com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.BRUTAL)
        shoot("scrollguard_brutal_night", com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun bankModeAuto() {
        val app = RuntimeEnvironment.getApplication()
        val themes = listOf(
            "apple" to com.hongpu.autosilent.core.AppTheme.APPLE,
            "swiss" to com.hongpu.autosilent.core.AppTheme.SWISS,
            "brutal" to com.hongpu.autosilent.core.AppTheme.BRUTAL,
        )
        com.hongpu.autosilent.features.bankmode.BankMode.setAutoPausePackages(
            app,
            setOf("com.example.app1", "com.example.app2", "com.example.app3"),
        )
        for ((n, t) in themes) {
            com.hongpu.autosilent.core.ThemePrefs.set(app, t)
            shoot("bankmode_v227_$n", com.hongpu.autosilent.features.bankmode.BankModeActivity::class.java)
        }
        // 同步拍一張總開關暫停時 ScrollGuardActivity 的橘紅提醒列
        com.hongpu.autosilent.features.bankmode.BankMode.prefs(app).edit().putBoolean("on", true).putBoolean("auto_paused", false).apply()
        com.hongpu.autosilent.features.scrollguard.ScrollGuardPrefs.setEnabled(app, true)
        for ((n, t) in themes) {
            com.hongpu.autosilent.core.ThemePrefs.set(app, t)
            shoot("scrollguard_paused_$n", com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
        }
        com.hongpu.autosilent.features.bankmode.BankMode.prefs(app).edit().putBoolean("on", false).putBoolean("auto_paused", false).apply()
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun allPagesV228() {
        val app = RuntimeEnvironment.getApplication()
        val themes = listOf(
            "apple" to com.hongpu.autosilent.core.AppTheme.APPLE,
            "swiss" to com.hongpu.autosilent.core.AppTheme.SWISS,
            "brutal" to com.hongpu.autosilent.core.AppTheme.BRUTAL,
        )
        for ((n, t) in themes) {
            com.hongpu.autosilent.core.ThemePrefs.set(app, t)
            shoot("v228_home_$n", MainActivity::class.java)
            shoot("v228_autosilent_$n", AutoSilentActivity::class.java)
            shoot("v228_spotify_$n", SpotifyActivity::class.java)
            shoot("v228_nfc_$n", NfcCardActivity::class.java)
            shoot("v228_marquee_$n", MarqueeActivity::class.java)
            shoot("v228_linerpa_$n", com.hongpu.autosilent.features.linerpa.LineRpaActivity::class.java)
            shoot("v228_library_$n", com.hongpu.autosilent.features.library.LibraryQrActivity::class.java)
        }
    }

    private fun shootView(name: String, view: View) {
        val w = 1080
        val h = 2340
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        view.draw(cv)
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun scrollGuardOverlayV230() {
        val app = RuntimeEnvironment.getApplication()
        val cfg = com.hongpu.autosilent.features.scrollguard.ScrollGuardConfig(enabled = true)

        val phraseView = com.hongpu.autosilent.features.scrollguard.ScrollGuardOverlay.buildViewForTest(
            ctx = app,
            type = com.hongpu.autosilent.features.scrollguard.ActiveBlockType.PHRASE,
            marqueeText = com.hongpu.autosilent.features.scrollguard.MarqueeTextLogic.resolve(
                cfg, com.hongpu.autosilent.features.scrollguard.GuardApp.INSTAGRAM, immediate = false,
            ),
            phraseText = com.hongpu.autosilent.features.scrollguard.ScrollGuardConfig.DEFAULT_PHRASE,
            cooldownNotice = com.hongpu.autosilent.features.scrollguard.ScrollGuardConfig.formatCooldownRemaining(582_000L),
        )
        shootView("v230_overlay_phrase", phraseView)

        val holdView = com.hongpu.autosilent.features.scrollguard.ScrollGuardOverlay.buildViewForTest(
            ctx = app,
            type = com.hongpu.autosilent.features.scrollguard.ActiveBlockType.HOLD,
            marqueeText = com.hongpu.autosilent.features.scrollguard.MarqueeTextLogic.resolve(
                cfg, com.hongpu.autosilent.features.scrollguard.GuardApp.BATTLE_CATS, immediate = true,
            ),
            holdSeconds = 10,
            holdRound = 1,
        )
        shootView("v230_overlay_hold", holdView)

        val mathView = com.hongpu.autosilent.features.scrollguard.ScrollGuardOverlay.buildViewForTest(
            ctx = app,
            type = com.hongpu.autosilent.features.scrollguard.ActiveBlockType.MATH,
            marqueeText = com.hongpu.autosilent.features.scrollguard.MarqueeTextLogic.resolve(
                cfg, com.hongpu.autosilent.features.scrollguard.GuardApp.YOUTUBE, immediate = false,
            ),
        )
        shootView("v230_overlay_math", mathView)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun scrollGuardV229() {
        val app = RuntimeEnvironment.getApplication()
        com.hongpu.autosilent.features.scrollguard.ScrollGuardPrefs.setEnabled(app, true)
        com.hongpu.autosilent.features.scrollguard.ScrollGuardPrefs.setReopenCooldownMinutes(app, 10)
        for ((n, t) in listOf(
            "apple" to com.hongpu.autosilent.core.AppTheme.APPLE,
            "swiss" to com.hongpu.autosilent.core.AppTheme.SWISS,
            "brutal" to com.hongpu.autosilent.core.AppTheme.BRUTAL,
        )) {
            com.hongpu.autosilent.core.ThemePrefs.set(app, t)
            shoot("v229_scrollguard_$n", com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun scrollGuardV231() {
        val app = RuntimeEnvironment.getApplication()
        com.hongpu.autosilent.features.scrollguard.ScrollGuardPrefs.setEnabled(app, true)
        com.hongpu.autosilent.features.scrollguard.ScrollGuardPrefs.setReopenCooldownMinutes(app, 10)
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.APPLE)
        shoot("v231_scrollguard_apple", com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun nightGuardV232() {
        val app = RuntimeEnvironment.getApplication()
                com.hongpu.autosilent.features.scrollguard.ScrollGuardPrefs.setEnabled(app, true)
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.APPLE)
        shoot("v232_night_settings", com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
        val phrase = com.hongpu.autosilent.features.scrollguard.ScrollGuardOverlay.buildViewForTest(
            ctx = app,
            type = com.hongpu.autosilent.features.scrollguard.ActiveBlockType.PHRASE,
            marqueeText = com.hongpu.autosilent.features.scrollguard.NightGuardLogic.NIGHT_MARQUEE,
            phraseText = com.hongpu.autosilent.features.scrollguard.ScrollGuardConfig.DEFAULT_PHRASE,
            nightMode = true,
        )
        shootView("v232_night_overlay", phrase)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun nightGuardV233() {
        val app = RuntimeEnvironment.getApplication()
        val phrase = com.hongpu.autosilent.features.scrollguard.ScrollGuardOverlay.buildViewForTest(
            ctx = app,
            type = com.hongpu.autosilent.features.scrollguard.ActiveBlockType.PHRASE,
            marqueeText = com.hongpu.autosilent.features.scrollguard.NightGuardLogic.NIGHT_MARQUEE,
            phraseText = com.hongpu.autosilent.features.scrollguard.ScrollGuardConfig.DEFAULT_PHRASE,
            nightMode = true,
        )
        fun contains(v: View, text: String): Boolean {
            if (v is android.widget.TextView && v.text.toString() == text) return true
            if (v is ViewGroup) for (i in 0 until v.childCount) if (contains(v.getChildAt(i), text)) return true
            return false
        }
        org.junit.Assert.assertTrue(contains(phrase, "Back to Home"))
        org.junit.Assert.assertFalse(contains(phrase, "Go to Sleep"))
        shootView("v233_night_overlay", phrase)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun lullV234() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("auto_silent", 0).edit().putBoolean("enabled", true).commit()
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.LULL)
        shoot("v234_lull_home", MainActivity::class.java)
        shoot("v234_lull_scrollguard", com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
        shoot("v234_lull_spotify", SpotifyActivity::class.java)
        shoot("v234_lull_autosilent", AutoSilentActivity::class.java)
        shoot("v234_lull_marquee", MarqueeActivity::class.java)
        shoot("v234_lull_nfc", NfcCardActivity::class.java)
        shoot("v234_lull_namecard", NameCardActivity::class.java)
        shoot("v234_lull_linerpa", com.hongpu.autosilent.features.linerpa.LineRpaActivity::class.java)
        shoot("v234_lull_bankmode", com.hongpu.autosilent.features.bankmode.BankModeActivity::class.java)
        shoot("v234_lull_library", com.hongpu.autosilent.features.library.LibraryQrActivity::class.java)
        // 其他三種風格的首頁：確認四選一切換器沒有截斷
        for ((n, t) in listOf("apple" to com.hongpu.autosilent.core.AppTheme.APPLE, "swiss" to com.hongpu.autosilent.core.AppTheme.SWISS, "brutal" to com.hongpu.autosilent.core.AppTheme.BRUTAL)) {
            com.hongpu.autosilent.core.ThemePrefs.set(app, t)
            shoot("v234_home_$n", MainActivity::class.java)
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun openConfirmV235() {
        val app = RuntimeEnvironment.getApplication()
        val v = com.hongpu.autosilent.features.scrollguard.ScrollGuardOverlay.buildConfirmView(
            app, com.hongpu.autosilent.features.scrollguard.GuardApp.INSTAGRAM,
        )
        shootView("v235_open_confirm", v)
        for (t in com.hongpu.autosilent.core.AppTheme.values()) {
            com.hongpu.autosilent.core.ThemePrefs.set(app, t)
            shoot("v235_settings_" + t.name.lowercase(), com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-night-xxhdpi") fun lullV234Night() {
        val app = RuntimeEnvironment.getApplication()
        com.hongpu.autosilent.core.ThemePrefs.set(app, com.hongpu.autosilent.core.AppTheme.LULL)
        shoot("v234_lull_home_night", MainActivity::class.java)
        shoot("v234_lull_scrollguard_night", com.hongpu.autosilent.features.scrollguard.ScrollGuardActivity::class.java)
    }
}
