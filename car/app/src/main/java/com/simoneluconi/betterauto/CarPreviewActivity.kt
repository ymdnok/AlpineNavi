package com.simoneluconi.betterauto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.ui.launcher.LauncherRoot
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.mirror.MirrorLinkCapture

/** Development aid: the car launcher full screen on the phone, to iterate on the UI without a head unit. */
class CarPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val initialSection = when (intent.getStringExtra(EXTRA_SECTION)) {
            "MIRROR" -> Section.MIRROR
            "MUSIC" -> Section.MUSIC
            "SD" -> Section.SD
            "PHONE" -> Section.PHONE
            else -> Section.APPS
        }
        LauncherSettings.get(this).setSection(initialSection)
        setContent { LauncherRoot(onExit = { finish() }) }
        if (savedInstanceState == null && initialSection == Section.MIRROR) {
            MirrorLinkCapture.request(this)
        }
    }

    companion object { const val EXTRA_SECTION = "alpicar_initial_section" }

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
