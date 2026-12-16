package com.simoneluconi.betterauto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.simoneluconi.betterauto.projection.CarAudioHome
import com.simoneluconi.betterauto.ui.launcher.LauncherRoot
import com.simoneluconi.betterauto.ui.theme.CarTheme

/** Phone-side preview of the complete ALPICar UI and its separate AUDIO source surface. */
class CarPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val initialSection = intent.getStringExtra("alpicar_initial_section")
        setContent {
            var showAudioSources by rememberSaveable { mutableStateOf(initialSection != null) }
            BackHandler(enabled = showAudioSources) { showAudioSources = false }
            if (showAudioSources) {
                CarTheme(night = true, album = null) {
                    CarAudioHome(
                        onNavi = { showAudioSources = false },
                        initialSection = initialSection,
                    )
                }
            } else {
                // LauncherRoot is the same complete screen used by ALPICar on the projected display.
                // Its return action opens the dedicated six-source AUDIO surface in this preview.
                LauncherRoot(onExit = { showAudioSources = true })
            }
        }
    }
}
