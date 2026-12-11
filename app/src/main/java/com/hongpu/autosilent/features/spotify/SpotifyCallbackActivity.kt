package com.hongpu.autosilent.features.spotify

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.hongpu.autosilent.core.Ui
import kotlin.concurrent.thread

/** 接收 Spotify 登入完成後的轉址（com.hongpu.autosilent://spotify-callback?code=…&state=…）。 */
class SpotifyCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.page(this, "連結 Spotify", back = false, subtitle = "正在完成連結…")
        val uri = intent?.data
        if (uri == null || uri.scheme != "com.hongpu.autosilent" || uri.host != "spotify-callback") { finish(); return }
        thread {
            val err = Spotify.handleCallback(applicationContext, uri)
            runOnUiThread {
                Ui.toast(this, err ?: "已連結 Spotify")
                startActivity(Intent(this, SpotifyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            }
        }
    }
}
