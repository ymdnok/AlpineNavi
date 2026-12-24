package com.simoneluconi.betterauto.projection

import com.simoneluconi.betterauto.R

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.graphics.BitmapFactory
import android.util.Base64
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
    val kenwoodStartupImage = remember(context) {
        runCatching {
            val encoded = listOf<Int>(
                R.raw.kenwood_splash_b64_1,
                R.raw.kenwood_splash_b64_2,
                R.raw.kenwood_splash_b64_3,
                R.raw.kenwood_splash_b64_4,
                R.raw.kenwood_splash_b64_5,
                R.raw.kenwood_splash_b64_6,
                R.raw.kenwood_splash_b64_7,
                R.raw.kenwood_splash_b64_8a,
                R.raw.kenwood_splash_b64_8b,
                R.raw.kenwood_splash_b64_8c,
                R.raw.kenwood_splash_b64_9a,
                R.raw.kenwood_splash_b64_9b,
                R.raw.kenwood_splash_b64_9c,
                R.raw.kenwood_splash_b64_10a,
                R.raw.kenwood_splash_b64_10b,
                R.raw.kenwood_splash_b64_10c,
                R.raw.kenwood_splash_b64_11,
            ).joinToString("") { id ->
                context.resources.openRawResource(id).bufferedReader().use { it.readText().trim() }
            }
            val imageBytes = Base64.decode(encoded, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)?.asImageBitmap()
        }.getOrNull()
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
        MediaPlayer.create(context, com.simoneluconi.betterauto.R.raw.alpicar_startup)?.also { player ->
            player.setOnCompletionListener { it.release() }
            player.start()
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
                    onCarAudioSection = if (phonePreview) ({ section: String -> previewAudioSection = section }) else null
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
                if (kenwoodStartupSelected && kenwoodStartupImage != null) {
                    Image(
                        bitmap = kenwoodStartupImage,
                        contentDescription = "KENWOOD opening screen",
                        modifier = Modifier.fillMaxSize().alpha(animatedSplashAlpha)
                            .zIndex(10f).background(Color.Black),
                        contentScale = ContentScale.Fit,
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