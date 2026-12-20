package com.simoneluconi.betterauto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.simoneluconi.betterauto.projection.ProjectedLauncher
import com.simoneluconi.betterauto.ui.launcher.LauncherFocus

/**
 * Phone-accessible ALPICar test preview.
 * Render the exact same car-only projection surface as the head-unit presentation,
 * including its startup screen/animation and AUDIO feature overlays. This is a test
 * entry point only; the regular ALPINAVI phone app is not changed.
 */
class CarPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // The phone-side AUDIO launcher can open a particular ALPICar section for testing.
        intent.getStringExtra("alpicar_initial_section")?.takeIf { it.isNotBlank() }?.let {
            com.example.alpinenavi.CarAudioPanelBridge.open(it)
        }
        setContent {
            ProjectedLauncher(LauncherFocus())
        }
    }
}
