package com.simoneluconi.betterauto.projection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.ui.launcher.LauncherFocus
import com.example.alpinenavi.CarAudioPanelBridge
import com.example.alpinenavi.NaviScreen

/** ALPICar projection viewport. AUDIO is rendered by ALPICar's own surface, not Better Auto's launcher. */
@Composable
fun ProjectedLauncher(focus: LauncherFocus) {
    val real by CarState.viewport.collectAsStateWithLifecycle()
    val simulated by CarState.simulatedScreen.collectAsStateWithLifecycle()
    var audioSection by remember { mutableStateOf<String?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val viewport = CarState.viewportFor(constraints.maxWidth, constraints.maxHeight, real, simulated)
        val density = LocalDensity.current
        Box(
            Modifier
                .offset { IntOffset(viewport.left, viewport.top) }
                .size(with(density) { viewport.width.toDp() }, with(density) { viewport.height.toDp() })
        ) {
            // Keep NaviScreen composed while an AUDIO feature is open. It owns the
            // AUDIO sidebar + independent panel state. Removing it here used to
            // destroy that state; returning from CarAudioHome then recreated NaviScreen
            // on the map instead of restoring the exact AUDIO menu the driver opened.
            NaviScreen(carProjection = true, onCarAudioSectionSelected = { audioSection = it })

            // Draw the selected ALPICar feature over the still-mounted navigation UI.
            // When ↩ clears CarAudioPanelBridge.section, this overlay disappears and
            // the original AUDIO sidebar + independent panel is revealed unchanged.
            if (audioSection != null) {
                key(audioSection) {
                    CarAudioHome(
                        onNavi = { audioSection = null },
                        initialSection = audioSection
                    )
                }
            }
        }
    }
}
