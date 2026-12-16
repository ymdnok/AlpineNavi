package com.simoneluconi.betterauto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.isSystemInDarkTheme
import com.example.alpinenavi.CarAudioPanelBridge
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.projection.CarAudioHome
import com.simoneluconi.betterauto.ui.theme.CarTheme

/** Temporary phone-side development preview of the exact ALPICar full-screen AUDIO UI. */
class CarPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        CarAudioPanelBridge.close()
        setContent {
            CarTheme(night = true, album = null) {
                CarAudioHome(onNavi = { finish() })
            }
        }
    }

    override fun onStart() {
        super.onStart()
        NowPlaying.acquire(this)
        CarNotifications.acquire(this)
    }

    override fun onStop() {
        NowPlaying.release()
        CarNotifications.release()
        super.onStop()
    }
}
