package com.simoneluconi.betterauto.projection

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.sin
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
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
fun ProjectedLauncher(focus: LauncherFocus, phonePreview: Boolean = false, initialAudioSection: String? = null) {
    // Phone preview owns its own section state; never write to the process-wide bridge used by the head unit.
    var previewAudioSection by remember(phonePreview) { mutableStateOf(if (phonePreview) initialAudioSection else null) }
    var mapReady by remember { mutableStateOf(false) }
    // The opening belongs only to the phone-side ALPICar preview. The head-unit
    // projection and the normal ALPINAVI app must not show it or wait for it.
    var splashMinimumTimeElapsed by remember(phonePreview) { mutableStateOf(!phonePreview) }
    var splashAlpha by remember { mutableFloatStateOf(0f) }
    val animatedSplashAlpha by animateFloatAsState(splashAlpha, animationSpec = tween(650), label = "alpicarSplashFadeIn")
    val wavePhase by rememberInfiniteTransition(label = "alpicarWave").animateFloat(
        initialValue = 0f, targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(6_800), repeatMode = RepeatMode.Restart), label = "wavePhase"
    )
    val pulse by rememberInfiniteTransition(label = "alpicarPulse").animateFloat(
        initialValue = 0.25f, targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(1800), repeatMode = RepeatMode.Reverse), label = "pulse"
    )
    val context = LocalContext.current
    LaunchedEffect(phonePreview) {
        if (!phonePreview) {
            splashAlpha = 0f
            splashMinimumTimeElapsed = true
            return@LaunchedEffect
        }
        splashAlpha = 1f
        MediaPlayer.create(context, com.example.alpinenavi.R.raw.snd_menu)?.also { player ->
            player.setOnCompletionListener { it.release() }
            player.start()
        }
        // In the phone-only preview, keep the opening visible for about 7 seconds.
        // NaviScreen keeps loading the map underneath; after 7 seconds the first
        // loaded map frame is revealed immediately (or as soon as it becomes ready).
        delay(7_000)
        splashMinimumTimeElapsed = true
    }
    val real by CarState.viewport.collectAsStateWithLifecycle()
    val simulated by CarState.simulatedScreen.collectAsStateWithLifecycle()
    val audioSection = if (phonePreview) previewAudioSection else CarAudioPanelBridge.section
    val closeAudio = { if (phonePreview) previewAudioSection = null else CarAudioPanelBridge.close() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        // A phone preview always fills the phone display. Head-unit negotiated/simulated
        // viewport values must never letterbox or resize the independent preview.
        val viewport = if (phonePreview) com.simoneluconi.betterauto.car.Viewport.full(constraints.maxWidth, constraints.maxHeight)
            else CarState.viewportFor(constraints.maxWidth, constraints.maxHeight, real, simulated)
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
            NaviScreen(
                carProjection = true,
                onMapReady = { mapReady = true },
                onCarAudioSection = if (phonePreview) ({ section: String -> previewAudioSection = section }) else null
            )

            // Draw the selected ALPICar feature over the still-mounted navigation UI.
            // When ↩ clears CarAudioPanelBridge.section, this overlay disappears and
            // the original AUDIO sidebar + independent panel is revealed unchanged.
            if (audioSection != null) {
                key(audioSection) {
                    CarAudioHome(
                        onNavi = closeAudio,
                        initialSection = audioSection
                    )
                }
            }
            // Only the phone preview gets this topmost opening, including launches into AUDIO.
            // Keep it in front of CarAudioHome as well as the map so it cannot be hidden by
            // an initially selected AUDIO section.
            if (phonePreview && (!splashMinimumTimeElapsed || !mapReady)) {
                Box(
                    Modifier.fillMaxSize().alpha(animatedSplashAlpha).zIndex(10f)
                        .background(Color(0xFF020713)),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        drawCircle(Color(0xFF0756A8).copy(alpha = 0.12f * pulse), radius = w * 0.42f, center = Offset(w * 0.78f, h * 0.45f))

                        // Soft blue ribbons travel across the opening like slow rolling waves.
                        // Keep the existing navy/blue palette; only the motion changes.
                        val tau = (2.0 * PI).toFloat()
                        for (layer in 0..5) {
                            val baseY = h * (0.10f + layer * 0.155f)
                            val amplitude = h * (0.020f + (layer % 3) * 0.006f)
                            val path = Path()
                            for (step in 0..72) {
                                val progress = step / 72f
                                val x = w * progress
                                val mainWave = sin(progress * tau * 1.35f + wavePhase + layer * 0.58f)
                                val slowWave = sin(progress * tau * 0.62f - wavePhase * 0.72f + layer * 0.41f) * 0.42f
                                val y = baseY + (mainWave + slowWave) * amplitude
                                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path,
                                color = Color(0xFF087DFF).copy(alpha = 0.095f * pulse),
                                style = Stroke(width = 16f)
                            )
                            drawPath(
                                path,
                                color = Color(0xFF58B8FF).copy(alpha = 0.16f * pulse),
                                style = Stroke(width = 2.2f)
                            )
                        }
                    }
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
            }
        }
    }
}
