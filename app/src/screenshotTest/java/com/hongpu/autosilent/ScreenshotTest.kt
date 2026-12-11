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

    private fun shoot(name: String, cls: Class<out Activity>, prep: (Activity) -> Unit = {}) {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        val a = Robolectric.buildActivity(cls).setup().get()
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
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun light() {
        RuntimeEnvironment.getApplication().getSharedPreferences("auto_silent", 0).edit().putBoolean("enabled", true).commit()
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
        shoot("namecard", NameCardActivity::class.java)
    }
}
