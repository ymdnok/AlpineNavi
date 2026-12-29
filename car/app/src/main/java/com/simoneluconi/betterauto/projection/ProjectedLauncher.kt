package com.simoneluconi.betterauto.projection

import com.simoneluconi.betterauto.R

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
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
fun ProjectedLauncher(focus: LauncherFocus, phonePreview: Boolean = false, initialAudioSection: String? = null, headUnitSession: Boolean = false) {
    // The head-unit opening is bound to this Presentation instance: a new Android Auto
    // connection creates a new Presentation, while switching AUDIO / car screens does not.
    // The phone preview remains its own independent session and never touches the head unit.
    val openingEnabled = phonePreview || headUnitSession
    var previewAudioSection by remember(phonePreview) { mutableStateOf(if (phonePreview) initialAudioSection else null) }
    var mapReady by remember(openingEnabled) { mutableStateOf(false) }
    // Do not even compose the map until the opening has become visible.
    // This prevents a first-frame map flash before Compose starts the splash effect.
    var mapContentStarted by remember(openingEnabled) { mutableStateOf(!openingEnabled) }
    var splashMinimumTimeElapsed by remember(openingEnabled) { mutableStateOf(!openingEnabled) }
    var splashAlpha by remember(openingEnabled) { mutableFloatStateOf(0f) }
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
    var kenwoodStartupSelected by remember(context) {
        mutableStateOf(
            context.getSharedPreferences("navi", android.content.Context.MODE_PRIVATE)
                .getString("effect_sound_profile", "ALPINE") == "KENWOOD"
        )
    }
    androidx.compose.runtime.DisposableEffect(context) {
        val preferences = context.getSharedPreferences("navi", android.content.Context.MODE_PRIVATE)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == "effect_sound_profile") {
                kenwoodStartupSelected = shared?.getString(key, "ALPINE") == "KENWOOD"
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(openingEnabled) {
        if (!openingEnabled) {
            splashAlpha = 0f
            mapContentStarted = true
            splashMinimumTimeElapsed = true
            return@LaunchedEffect
        }

        // Both entry points display the opening before any map UI is composed.
        // On the head unit this effect runs once for each new Android Auto Presentation.
        splashAlpha = 1f
        delay(650)
        // KENWOOD opening is silent; the ALPINE startup sound belongs only to ALPINE profile.
        if (!kenwoodStartupSelected) {
            MediaPlayer.create(context, com.simoneluconi.betterauto.R.raw.alpicar_startup)?.also { player ->
                player.setOnCompletionListener { it.release() }
                player.start()
            }
        }
        mapContentStarted = true

        // Keep the opening for about 7 seconds from its first visible fade-in.
        delay(6_350)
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
            // The phone preview and head-unit projection both start loading only after
            // the opening is fully visible. Other uses retain immediate composition.
            if (mapContentStarted || !openingEnabled) {
                NaviScreen(
                    carProjection = true,
                    onMapReady = { mapReady = true },
                    onCarAudioSection = if (phonePreview) ({ section: String -> previewAudioSection = section }) else null,
                    allowActivityResults = phonePreview
                )

                // Keep NaviScreen mounted while an AUDIO feature is open so its own
                // sidebar/panel state is preserved when the feature overlay is closed.
                if (audioSection != null) {
                    key(audioSection) {
                        CarAudioHome(
                            onNavi = closeAudio,
                            initialSection = audioSection
                        )
                    }
                }
            }
            // The opening is topmost for both the phone preview and the head-unit session.
            // It remains above the map / AUDIO overlay until the minimum duration and map load finish.
            if (openingEnabled && (!splashMinimumTimeElapsed || !mapReady)) {
                if (kenwoodStartupSelected) {
                    KenwoodIllustratedOpeningScreen(
                        Modifier.fillMaxSize().alpha(animatedSplashAlpha).zIndex(10f)
                    )
                } else {
                Box(
                    Modifier.fillMaxSize().alpha(animatedSplashAlpha).zIndex(10f)
                        .background(Color(0xFF020713)),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        // Preserve the original upper navy/blue atmosphere.
                        drawCircle(
                            Color(0xFF0756A8).copy(alpha = 0.12f * pulse),
                            radius = w * 0.42f,
                            center = Offset(w * 0.78f, h * 0.45f)
                        )

                        // One soft moving wave. The area below it receives a subtle
                        // aqua tint; the area above remains the original dark treatment.
                        val tau = (2.0 * PI).toFloat()
                        val wave = Path()
                        val lowerTint = Path()
                        for (step in 0..96) {
                            val progress = step / 96f
                            val x = w * progress
                            val y = h * 0.52f + sin(progress * tau * 1.18f + wavePhase) * h * 0.026f
                            if (step == 0) {
                                wave.moveTo(x, y)
                                lowerTint.moveTo(0f, h)
                                lowerTint.lineTo(0f, y)
                            } else {
                                wave.lineTo(x, y)
                                lowerTint.lineTo(x, y)
                            }
                        }
                        lowerTint.lineTo(w, h)
                        lowerTint.close()
                        drawPath(
                            lowerTint,
                            color = Color(0xFF58B8FF).copy(alpha = 0.085f)
                        )
                        drawPath(
                            wave,
                            color = Color(0xFF168CFF).copy(alpha = 0.42f),
                            style = Stroke(width = 3f)
                        )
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
}

@Composable
private fun KenwoodIllustratedOpeningScreen(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.background(Color(0xFF02091C))) {
        val w = maxWidth
        val h = maxHeight
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                Brush.verticalGradient(
                    listOf(Color(0xFF010718), Color(0xFF06143C), Color(0xFF020A26))
                )
            )
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFF075FE6).copy(alpha = 0.62f), Color(0xFF063B9B).copy(alpha = 0.20f), Color.Transparent)
                ),
                radius = size.width * 0.82f,
                center = Offset(size.width * 0.77f, size.height * 0.68f)
            )
            // Broad cobalt light ribbons recreate the sweeping blue illumination of the reference.
            val upperSweep = Path().apply {
                moveTo(size.width * 0.47f, size.height * 0.42f)
                cubicTo(size.width * 0.70f, size.height * 0.34f, size.width * 0.84f, size.height * 0.21f, size.width * 1.08f, -size.height * 0.06f)
            }
            drawPath(
                upperSweep,
                Brush.linearGradient(listOf(Color(0xFF082B89).copy(alpha = 0.12f), Color(0xFF075CFA).copy(alpha = 0.72f), Color(0xFF159BFF).copy(alpha = 0.16f))),
                style = Stroke(width = size.height * 0.16f, cap = StrokeCap.Round)
            )
            val mainSweep = Path().apply {
                moveTo(-size.width * 0.08f, size.height * 0.82f)
                cubicTo(size.width * 0.28f, size.height * 0.73f, size.width * 0.43f, size.height * 0.56f, size.width * 0.78f, size.height * 0.54f)
                cubicTo(size.width * 0.94f, size.height * 0.53f, size.width * 1.00f, size.height * 0.44f, size.width * 1.08f, size.height * 0.39f)
            }
            drawPath(
                mainSweep,
                Brush.linearGradient(listOf(Color(0xFF063BCE).copy(alpha = 0.10f), Color(0xFF006BFF).copy(alpha = 0.80f), Color(0xFF28B8FF).copy(alpha = 0.34f))),
                style = Stroke(width = size.height * 0.105f, cap = StrokeCap.Round)
            )
            val lowerSweep = Path().apply {
                moveTo(-size.width * 0.08f, size.height * 1.02f)
                cubicTo(size.width * 0.23f, size.height * 0.89f, size.width * 0.43f, size.height * 0.68f, size.width * 0.68f, size.height * 0.72f)
                cubicTo(size.width * 0.85f, size.height * 0.75f, size.width * 0.95f, size.height * 0.86f, size.width * 1.08f, size.height * 0.77f)
            }
            drawPath(
                lowerSweep,
                Brush.linearGradient(listOf(Color(0xFF003CBE).copy(alpha = 0.18f), Color(0xFF087DFF).copy(alpha = 0.55f), Color(0xFF20B4FF).copy(alpha = 0.20f))),
                style = Stroke(width = size.height * 0.075f, cap = StrokeCap.Round)
            )
            // Fine luminous filaments sit on top of the soft ribbons.
            for (i in 0..4) {
                val path = Path().apply {
                    moveTo(-size.width * 0.05f, size.height * (0.78f + i * 0.035f))
                    cubicTo(size.width * 0.26f, size.height * (0.69f + i * 0.025f), size.width * 0.52f, size.height * (0.63f + i * 0.018f), size.width * 1.06f, size.height * (0.48f + i * 0.02f))
                }
                drawPath(
                    path,
                    Color(0xFF2C9DFF).copy(alpha = 0.15f + (4 - i) * 0.035f),
                    style = Stroke(width = (1.2f + (4 - i) * 0.55f).dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        BasicText(
            "KENWOOD",
            style = TextStyle(
                color = Color.White,
                fontSize = (h.value * 0.125f).coerceIn(40f, 88f).sp,
                fontWeight = FontWeight.Light,
                letterSpacing = 2.4.sp
            ),
            modifier = Modifier.align(androidx.compose.ui.Alignment.TopStart)
                .padding(start = w * 0.055f, top = h * 0.055f)
        )
        Canvas(
            Modifier.align(androidx.compose.ui.Alignment.TopStart)
                // Center the small red mark directly above the W in KENWOOD.
                .offset(x = w * 0.055f + h * 0.33f - w * 0.0065f, y = h * 0.028f)
                .size(w * 0.013f, h * 0.024f)
        ) {
            val mark = Path().apply {
                moveTo(size.width * 0.06f, 0f)
                lineTo(size.width * 0.94f, 0f)
                lineTo(size.width * 0.50f, size.height)
                close()
            }
            drawPath(mark, Color(0xFFE53945))
        }
        BasicText(
            "安全のために、運転される方は\n走行中に操作しないでください。\n走行する際は、実際の交通規制に\n必ず従ってください。",
            style = TextStyle(
                color = Color(0xFFF8F9FF),
                fontSize = (h.value * 0.052f).coerceIn(17f, 34f).sp,
                lineHeight = (h.value * 0.102f).coerceIn(32f, 66f).sp,
                fontWeight = FontWeight.Normal
            ),
            modifier = Modifier.align(androidx.compose.ui.Alignment.CenterStart)
                .padding(start = w * 0.215f)
                .offset(y = h * 0.045f)
        )
        BasicText(
            "© 2023 JVCKENWOOD Corporation",
            style = TextStyle(
                color = Color(0xFFDAE2F2).copy(alpha = 0.72f),
                fontSize = (h.value * 0.025f).coerceIn(10f, 18f).sp,
                letterSpacing = 0.3.sp
            ),
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                .padding(bottom = h * 0.045f)
        )
    }
}
