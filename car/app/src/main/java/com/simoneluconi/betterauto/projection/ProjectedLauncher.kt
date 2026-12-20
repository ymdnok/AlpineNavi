package com.simoneluconi.betterauto.projection

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import android.media.MediaPlayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.ui.launcher.LauncherFocus
import com.example.alpinenavi.CarAudioPanelBridge
import com.example.alpinenavi.NaviScreen

/** ALPICar projection viewport. AUDIO is rendered by ALPICar's own surface, not Better Auto's launcher. */
@Composable
fun ProjectedLauncher(focus: LauncherFocus) {
    var mapReady by remember { mutableStateOf(false) }
    var splashVisible by remember { mutableStateOf(true) }
    var splashAlpha by remember { mutableFloatStateOf(0f) }
    val animatedSplashAlpha by animateFloatAsState(splashAlpha, animationSpec = tween(650), label = "alpicarSplashFadeIn")
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        splashAlpha = 1f
        MediaPlayer.create(context, com.example.alpinenavi.R.raw.snd_menu)?.also { player ->
            player.setOnCompletionListener { it.release() }
            player.start()
        }
    }
    LaunchedEffect(mapReady) { if (mapReady) splashVisible = false }
    val real by CarState.viewport.collectAsStateWithLifecycle()
    val simulated by CarState.simulatedScreen.collectAsStateWithLifecycle()
    val audioSection = CarAudioPanelBridge.section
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
            NaviScreen(carProjection = true, onMapReady = { mapReady = true })

            // ALPICar startup screen stays above the map until Mapbox reports its first loaded frame.
            if (splashVisible && !mapReady) {
                Box(
                    Modifier.fillMaxSize().alpha(animatedSplashAlpha)
                        .background(Color(0xFF020713)),
                ) {
                    Box(Modifier.fillMaxWidth().height(2.dp).background(Color(0xFF168CFF)))
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                    ) {
                        BasicText("ALPINE", style = TextStyle(color = Color.White, fontSize = 54.sp, fontWeight = FontWeight.Bold, letterSpacing = 7.sp))
                        Box(Modifier.fillMaxWidth(0.72f).height(2.dp).background(Color(0xFF168CFF)))
                        BasicText("安全運転のために", style = TextStyle(color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(top = 28.dp, bottom = 24.dp))
                        BasicText("運転中の操作は危険です。\n必ず安全な場所に停車してから操作してください。", style = TextStyle(color = Color(0xFFE8EDF7), fontSize = 19.sp, textAlign = TextAlign.Center))
                        BasicText("運転者は、走行中に画面を注視しないでください。\n前方の安全を優先してください。", style = TextStyle(color = Color(0xFFE8EDF7), fontSize = 19.sp, textAlign = TextAlign.Center), modifier = Modifier.padding(top = 22.dp))
                        BasicText("ALPINE ELECTRONICS, INC.", style = TextStyle(color = Color.White, fontSize = 16.sp, letterSpacing = 2.sp), modifier = Modifier.padding(top = 48.dp))
                    }
                }
            // Draw the selected ALPICar feature over the still-mounted navigation UI.
            // When ↩ clears CarAudioPanelBridge.section, this overlay disappears and
            // the original AUDIO sidebar + independent panel is revealed unchanged.
            if (audioSection != null) {
                key(audioSection) {
                    CarAudioHome(
                        onNavi = { CarAudioPanelBridge.close() },
                        initialSection = audioSection
                    )
                }
            }
        }
    }
}
