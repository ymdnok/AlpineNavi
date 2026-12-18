package com.simoneluconi.betterauto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.alpinenavi.CarAudioPanelBridge
import com.example.alpinenavi.NaviScreen
import com.simoneluconi.betterauto.projection.CarAudioHome

/** ALPICar preview: show ALPINAVI directly; never show BetterAuto's original launcher dashboard. */
class CarPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // The phone-side AUDIO launcher passes the requested section when opening preview.
        intent.getStringExtra("alpicar_initial_section")?.takeIf { it.isNotBlank() }?.let {
            CarAudioPanelBridge.open(it)
        }
        setContent {
            CarPreviewContent()
        }
    }
}

@Composable
private fun CarPreviewContent() {
    val audioSection = CarAudioPanelBridge.section
    Box(Modifier.fillMaxSize()) {
        NaviScreen(carProjection = true)
        if (audioSection != null) {
            key(audioSection) {
                CarAudioHome(
                    onNavi = { CarAudioPanelBridge.close() },
                    initialSection = audioSection,
                )
            }
        }
    }
}
