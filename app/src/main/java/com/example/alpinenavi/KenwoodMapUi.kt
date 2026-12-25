package com.example.alpinenavi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapbox.geojson.Point
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

data class KenwoodWeatherSample(
    val timeMillis: Long,
    val temperatureC: Double,
    val precipitationProbability: Int,
    val weatherCode: Int
)

data class KenwoodWeatherForecast(val samples: List<KenwoodWeatherSample>) {
    fun nearest(timeMillis: Long): KenwoodWeatherSample? =
        samples.minByOrNull { abs(it.timeMillis - timeMillis) }
}

suspend fun loadKenwoodWeatherForecast(destination: Point): KenwoodWeatherForecast? =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val latitude = String.format(Locale.US, "%.5f", destination.latitude())
        val longitude = String.format(Locale.US, "%.5f", destination.longitude())
        val url = java.net.URL(
            "https://api.open-meteo.com/v1/forecast?latitude=" + latitude + "&longitude=" + longitude +
                "&hourly=temperature_2m,precipitation_probability,weather_code&forecast_days=7&timezone=auto"
        )
        val connection = (url.openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            requestMethod = "GET"
        }
        try {
            if (connection.responseCode !in 200..299) return@withContext null
            val root = org.json.JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val hourly = root.optJSONObject("hourly") ?: return@withContext null
            val times = hourly.optJSONArray("time") ?: return@withContext null
            val temperatures = hourly.optJSONArray("temperature_2m") ?: return@withContext null
            val precipitation = hourly.optJSONArray("precipitation_probability") ?: return@withContext null
            val codes = hourly.optJSONArray("weather_code") ?: return@withContext null
            val parser = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.US)
            val zone = runCatching {
                java.time.ZoneId.of(root.optString("timezone"))
            }.getOrDefault(java.time.ZoneId.systemDefault())
            val samples = buildList {
                for (index in 0 until times.length()) {
                    val localTime = runCatching {
                        java.time.LocalDateTime.parse(times.optString(index), parser)
                    }.getOrNull() ?: continue
                    val temperature = temperatures.optDouble(index, Double.NaN)
                    val precipitationChance = precipitation.optInt(index, -1)
                    val weatherCode = codes.optInt(index, -1)
                    if (!temperature.isFinite() || precipitationChance < 0 || weatherCode < 0) continue
                    add(
                        KenwoodWeatherSample(
                            localTime.atZone(zone).toInstant().toEpochMilli(),
                            temperature,
                            precipitationChance,
                            weatherCode
                        )
                    )
                }
            }
            KenwoodWeatherForecast(samples).takeIf { it.samples.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

@Composable
fun KenwoodMapDashboard(
    route: Route?,
    arrivedVia: Int,
    progressMeters: Double,
    now: Long,
    currentSpeedKmh: Int,
    speedLimitText: String,
    currentAddress: String,
    currentPosition: Point?,
    headingDegrees: Double,
    cameraBearing: Double,
    scaleMeters: Int,
    onCompassClick: () -> Unit,
    onMenuClick: () -> Unit,
    onOpenSettings: () -> Unit,
    turnPlace: String?,
    turnDistance: String?,
    turnModifier: String?,
    weather: KenwoodWeatherForecast?,
    roadWarnings: List<RoadWarningDisplay>,
    widgetVisibility: Float,
    onHideWidgets: () -> Unit,
    onShowWidgets: () -> Unit,
    musicTitle: String,
    musicAlbum: String,
    musicArtist: String,
    musicArtwork: Bitmap?,
    musicPlaying: Boolean,
    spectrum: List<Float>,
    musicRatio: Float,
    onMusicRatioChange: (Float) -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(onOpenSettings) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                // 上端からの下向きスワイプだけを設定画面に割り当て、地図の通常操作を妨げない。
                if (down.position.y <= size.height * 0.14f) {
                    var previousY = down.position.y
                    var draggedDown = 0f
                    var opened = false
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val deltaY = change.position.y - previousY
                        previousY = change.position.y
                        if (deltaY > 0f) draggedDown += deltaY else if (deltaY < 0f) draggedDown = 0f
                        if (!opened && draggedDown >= 76.dp.toPx()) {
                            change.consume()
                            opened = true
                            onOpenSettings()
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
        }
    ) {
        val leftWidth = maxWidth * 0.445f
        val availableHeightPx = with(LocalDensity.current) { maxHeight.toPx().coerceAtLeast(1f) }
        val bottomBarHeight = 40.dp
        val ratio = musicRatio.coerceIn(0.25f, 0.72f)
        val latestRatio = rememberUpdatedState(ratio)
        val latestRatioChange = rememberUpdatedState(onMusicRatioChange)
        // 上下ウィジェットの境界全幅を大きなドラッグ領域にする。
        val handleHeight = 64.dp
        val contentHeightPx = (availableHeightPx - with(LocalDensity.current) {
            bottomBarHeight.toPx() + handleHeight.toPx()
        }).coerceAtLeast(1f)

        // 左ウィジェット表示中は、左側タッチをCompose側で受け止めMapViewへ通さない。
        // Final passで未処理イベントだけを消費するため、子のボタンや上下ドラッグはそのまま動作する。
        Box(
            Modifier.align(Alignment.TopStart).width(leftWidth).fillMaxHeight()
                .pointerInput(widgetVisibility) {
                    if (widgetVisibility > 0.04f) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Final)
                                event.changes.forEach { change ->
                                    if (!change.isConsumed) change.consume()
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                }
        ) {
            Column(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        translationX = -size.width * (1f - widgetVisibility.coerceIn(0f, 1f))
                    }
                    .padding(bottom = bottomBarHeight)
            ) {
                Box(Modifier.weight(1f - ratio).fillMaxWidth()) {
                // 上段ウィジェットは目的地未設定でも常時表示。ETA/天気のみ案内中に表示する。
                KenwoodTripWeatherWidget(
                    route = route,
                    arrivedVia = arrivedVia,
                    progressMeters = progressMeters,
                    now = now,
                    currentSpeedKmh = currentSpeedKmh,
                    speedLimitText = speedLimitText,
                    currentPosition = currentPosition,
                    headingDegrees = headingDegrees,
                    cameraBearing = cameraBearing,
                    weather = weather,
                    roadWarnings = roadWarnings
                )
            }
                Box(
                    Modifier.fillMaxWidth().height(handleHeight)
                        .background(Color(0xA90B1822))
                        .pointerInput(contentHeightPx) {
                            var startRatio = latestRatio.value
                            var totalDragPx = 0f
                            detectVerticalDragGestures(
                                onDragStart = {
                                    startRatio = latestRatio.value
                                    totalDragPx = 0f
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    totalDragPx += dragAmount
                                    val nextRatio = (startRatio - totalDragPx / contentHeightPx)
                                        .coerceIn(0.25f, 0.72f)
                                    latestRatioChange.value(nextRatio)
                                },
                                onDragEnd = { totalDragPx = 0f },
                                onDragCancel = { totalDragPx = 0f }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.width(56.dp).height(4.dp)
                            .background(Color(0xFFB5CAD8), RoundedCornerShape(50))
                    )
                }
                Box(Modifier.weight(ratio).fillMaxWidth()) {
                    KenwoodMusicWidget(
                        title = musicTitle,
                        album = musicAlbum,
                        artist = musicArtist,
                        artwork = musicArtwork,
                        playing = musicPlaying,
                        spectrum = spectrum
                    )
                }
            }
        }

        // 表示中はウィジェット右端から左スワイプで閉じ、閉じている時は左端から右スワイプで戻す。
        if (widgetVisibility > 0.96f) {
            Box(
                Modifier.align(Alignment.TopStart).offset(x = leftWidth - 20.dp)
                    .width(28.dp).fillMaxHeight().background(Color.Transparent)
                    .pointerInput(widgetVisibility) {
                        var drag = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, amount ->
                                drag += amount
                                change.consume()
                            },
                            onDragEnd = {
                                if (drag < -64f) onHideWidgets()
                                drag = 0f
                            },
                            onDragCancel = { drag = 0f }
                        )
                    }
            )
        } else if (widgetVisibility < 0.04f) {
            Box(
                Modifier.align(Alignment.TopStart).width(32.dp).fillMaxHeight()
                    .background(Color.Transparent)
                    .pointerInput(widgetVisibility) {
                        var drag = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, amount ->
                                drag += amount
                                change.consume()
                            },
                            onDragEnd = {
                                if (drag > 64f) onShowWidgets()
                                drag = 0f
                            },
                            onDragCancel = { drag = 0f }
                        )
                    }
            )
        }

        if (route != null && !turnPlace.isNullOrBlank()) {
            KenwoodTurnBanner(
                place = turnPlace,
                distance = turnDistance ?: "-- m",
                modifier = turnModifier,
                modifierBox = Modifier.align(Alignment.TopEnd)
                    .fillMaxWidth(0.455f).padding(top = 8.dp)
            )
        }

        KenwoodRightControls(
            bearing = cameraBearing,
            scaleMeters = scaleMeters,
            onCompassClick = onCompassClick,
            onZoomOut = onZoomOut,
            onZoomIn = onZoomIn,
            onMenuClick = onMenuClick,
            modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight()
                .width(84.dp).padding(top = 100.dp, bottom = bottomBarHeight)
        )
        KenwoodBottomBar(
            currentAddress = currentAddress,
            now = now,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottomBarHeight)
        )
    }
}


@Composable
private fun KenwoodTripWeatherWidget(
    route: Route?,
    arrivedVia: Int,
    progressMeters: Double,
    now: Long,
    currentSpeedKmh: Int,
    speedLimitText: String,
    currentPosition: Point?,
    headingDegrees: Double,
    cameraBearing: Double,
    weather: KenwoodWeatherForecast?,
    roadWarnings: List<RoadWarningDisplay>
) {
    val remainingVias = route?.vias?.drop(arrivedVia.coerceAtLeast(0)).orEmpty()
    val nextVia = remainingVias.firstOrNull()
    val viaLegIndex = arrivedVia.coerceAtLeast(0)
    val viaStartMeters = route?.legMeters?.take(viaLegIndex)?.sum() ?: 0.0
    val viaLengthMeters = route?.legMeters?.getOrNull(viaLegIndex)
        ?: ((route?.meters ?: 0.0) - viaStartMeters).coerceAtLeast(0.0)
    val viaRemainMeters = (viaStartMeters + viaLengthMeters - progressMeters).coerceAtLeast(0.0)
    val viaLegSeconds = route?.legSec?.getOrNull(viaLegIndex) ?: 0.0
    val viaRemainSeconds = if (viaLengthMeters > 0.0) {
        viaLegSeconds * (viaRemainMeters / viaLengthMeters)
    } else 0.0
    val viaArrival = now + (viaRemainSeconds.coerceAtLeast(0.0) * 1000.0).toLong()

    val destinationRemainMeters = ((route?.meters ?: 0.0) - progressMeters).coerceAtLeast(0.0)
    val destinationRemainSeconds = if ((route?.meters ?: 0.0) > 0.0) {
        (route?.sec ?: 0.0) * destinationRemainMeters / (route?.meters ?: 1.0)
    } else 0.0
    val destinationArrival = now + (destinationRemainSeconds.coerceAtLeast(0.0) * 1000.0).toLong()

    // 経由地があれば次の経由地、なければ目的地までの距離と到着時刻を右上に出す。
    // 目的地のみのルートでもこの帯は消さない。
    val targetName = nextVia?.second?.ifBlank { "経由地" } ?: route?.dest?.ifBlank { "目的地" }.orEmpty()
    val targetMeters = if (nextVia != null) viaRemainMeters else destinationRemainMeters
    val targetArrival = if (nextVia != null) viaArrival else destinationArrival
    val targetColor = if (nextVia != null) Color(0xFF42E8B0) else Color(0xFF63D7FF)
    val targetLabel = if (nextVia != null) "経由地" else "目的地"
    val targetDistanceText = if (targetMeters >= 1000.0) {
        String.format(Locale.JAPAN, "%.1f km", targetMeters / 1000.0)
    } else {
        "${targetMeters.roundToInt().coerceAtLeast(0)} m"
    }

    // 目的地未設定時は現在地の予報を使い、設定中は目的地到着時刻の予報を使う。
    val weatherTime = if (route != null) destinationArrival else now
    val displayWeather = weather?.nearest(weatherTime)
    val displayDate = if (route != null) destinationArrival else now
    val arrivalClock = remember { SimpleDateFormat("H:mm", Locale.JAPAN) }
    val arrivalHour = remember { SimpleDateFormat("H", Locale.JAPAN) }
    val monthDay = remember { SimpleDateFormat("M月 d日", Locale.JAPAN) }
    val weekday = remember { SimpleDateFormat("EEEE", Locale.JAPAN) }

    Row(
        Modifier.fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xD90A3547), Color(0xB8112634), Color(0xCF081B28))
                )
            )
            .border(1.dp, Color(0x6674B7C9)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 左側は写真1枚目に合わせて円形ではなく横長の楕円レーダーにする。
        Box(Modifier.weight(0.52f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            KenwoodVehicleRadar(
                currentPosition = currentPosition,
                headingDegrees = headingDegrees,
                cameraBearing = cameraBearing,
                destination = route?.pts?.lastOrNull(),
                nextVia = nextVia?.first,
                roadWarnings = roadWarnings
            )
        }

        Column(
            Modifier.weight(0.48f).fillMaxHeight()
                .background(Color(0x68101820))
                .padding(horizontal = 7.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (route != null) {
                Row(
                    Modifier.fillMaxWidth().weight(0.43f)
                        .background(
                            Brush.horizontalGradient(
                                listOf(targetColor.copy(alpha = 0.27f), Color(0x44101820), targetColor.copy(alpha = 0.10f))
                            ),
                            RoundedCornerShape(3.dp)
                        )
                        .border(1.dp, targetColor.copy(alpha = 0.50f), RoundedCornerShape(3.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                        Text(targetLabel, color = targetColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(
                            targetName,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                        Text(
                            targetDistanceText,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            arrivalClock.format(Date(targetArrival)),
                            color = targetColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().weight(if (route != null) 0.57f else 1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Column(
                    Modifier.weight(0.38f).fillMaxHeight()
                        .background(Color(0x4F07131D), RoundedCornerShape(3.dp))
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        currentSpeedKmh.toString(),
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text("km/h", color = Color(0xFFB5CAD7), fontSize = 9.sp)
                    Spacer(Modifier.height(5.dp))
                    Text("制限速度", color = Color(0xFFB5CAD7), fontSize = 9.sp)
                    Text(
                        speedLimitText.ifBlank { "--" },
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(
                    Modifier.weight(0.62f).fillMaxHeight()
                        .background(Color(0x4F07131D), RoundedCornerShape(3.dp))
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (route != null) "目的地" else "現在地",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            arrivalHour.format(Date(displayDate)) + "時",
                            color = Color(0xFFB9CED9),
                            fontSize = 10.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(weatherIcon(displayWeather?.weatherCode ?: -1), color = Color(0xFFFFD45C), fontSize = 21.sp)
                        Text(
                            displayWeather?.let { it.temperatureC.toInt().toString() + "℃" } ?: "--℃",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("☂", color = Color(0xFF9EDCFF), fontSize = 15.sp)
                        Text(
                            displayWeather?.let { it.precipitationProbability.toString() + "%" } ?: "--%",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Column {
                        Text(monthDay.format(Date(displayDate)), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(weekday.format(Date(displayDate)), color = Color(0xFFB9CED9), fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun KenwoodVehicleRadar(
    currentPosition: Point?,
    headingDegrees: Double,
    cameraBearing: Double,
    destination: Point?,
    nextVia: Point?,
    roadWarnings: List<RoadWarningDisplay>
) {
    val safeHeading = headingDegrees.takeIf { it >= 0.0 } ?: cameraBearing
    val outerRotation by animateFloatAsState(
        targetValue = safeHeading.toFloat(),
        animationSpec = tween(450),
        label = "kenwoodCompassRotation"
    )
    val destinationBearing = kenwoodBearing(currentPosition, destination)
    val destinationRotation by animateFloatAsState(
        targetValue = (destinationBearing - safeHeading).toFloat(),
        animationSpec = tween(520),
        label = "kenwoodDestinationRotation"
    )
    val viaBearing = kenwoodBearing(currentPosition, nextVia)
    val viaRotation by animateFloatAsState(
        targetValue = (viaBearing - safeHeading).toFloat(),
        animationSpec = tween(520),
        label = "kenwoodViaRotation"
    )
    val warning = roadWarnings.firstOrNull()
    val signAlpha by animateFloatAsState(
        targetValue = if (warning == null) 0f else 1f,
        animationSpec = tween(380),
        label = "kenwoodWarningSignFade"
    )
    val carAlpha = 1f - signAlpha
    val pulse by rememberInfiniteTransition(label = "kenwoodWarningPulse").animateFloat(
        initialValue = 0.62f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1050), repeatMode = RepeatMode.Reverse),
        label = "kenwoodWarningTextPulse"
    )
    val warningText = when (warning?.kind) {
        RoadWarningKind.LEVEL_CROSSING -> "この先、踏切があります"
        RoadWarningKind.STOP -> "この先、一時停止です"
        RoadWarningKind.MERGE_LEFT, RoadWarningKind.MERGE_RIGHT, RoadWarningKind.MERGE -> "この先、合流があります"
        null -> ""
    }
    val warningIcon = when (warning?.kind) {
        RoadWarningKind.LEVEL_CROSSING -> R.drawable.road_sign_level_crossing
        RoadWarningKind.STOP -> R.drawable.road_sign_stop
        RoadWarningKind.MERGE_LEFT -> R.drawable.road_sign_merge_left
        RoadWarningKind.MERGE_RIGHT, RoadWarningKind.MERGE -> R.drawable.road_sign_merge_right
        null -> R.drawable.road_sign_stop
    }
    Column(
        Modifier.fillMaxSize().padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {

            Canvas(
                Modifier.fillMaxWidth(0.98f).fillMaxHeight(0.92f).graphicsLayer(rotationZ = outerRotation)
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val rx = size.width * 0.475f
                val ry = size.height * 0.46f
                val ovalTopLeft = Offset(cx - rx, cy - ry)
                val ovalSize = Size(rx * 2f, ry * 2f)
                // 外周の色・光り方は維持し、写真のような横長リングにする。
                drawOval(Color(0xFF0A2737).copy(alpha = 0.72f), ovalTopLeft, ovalSize)
                drawOval(Color(0xFF42B8B0).copy(alpha = 0.72f), ovalTopLeft, ovalSize,
                    style = Stroke(size.minDimension * 0.028f))
                val innerInsetX = rx * 0.10f
                val innerInsetY = ry * 0.10f
                drawOval(
                    Color(0xFF8DE8D2).copy(alpha = 0.26f),
                    Offset(cx - rx + innerInsetX, cy - ry + innerInsetY),
                    Size((rx - innerInsetX) * 2f, (ry - innerInsetY) * 2f),
                    style = Stroke(size.minDimension * 0.012f)
                )
                for (i in 0 until 32) {
                    val angle = Math.toRadians(i * 11.25 - 90.0)
                    val major = i % 4 == 0
                    val inner = if (major) 0.78f else 0.84f
                    val outer = 0.91f
                    drawLine(
                        if (major) Color(0xFFB8F6E7).copy(alpha = 0.88f) else Color(0xFF79CDBE).copy(alpha = 0.52f),
                        Offset(cx + kotlin.math.cos(angle).toFloat() * rx * inner, cy + kotlin.math.sin(angle).toFloat() * ry * inner),
                        Offset(cx + kotlin.math.cos(angle).toFloat() * rx * outer, cy + kotlin.math.sin(angle).toFloat() * ry * outer),
                        if (major) size.minDimension * 0.018f else size.minDimension * 0.009f
                    )
                }
            }
            if (destination != null) {
                Canvas(
                    Modifier.fillMaxWidth(0.78f).fillMaxHeight(0.70f).graphicsLayer(rotationZ = destinationRotation)
                ) {
                    val rx = size.width * 0.47f
                    val ry = size.height * 0.47f
                    val stroke = size.minDimension * 0.065f
                    val topLeft = Offset(size.width / 2f - rx, size.height / 2f - ry)
                    val ringSize = Size(rx * 2f, ry * 2f)
                    for (i in 0 until 20) {
                        val color = if (i == 0) Color(0xFFB9F7FF) else Color(0xFF249FCA).copy(alpha = 0.46f)
                        if (i == 0) {
                            drawArc(
                                Color(0xFF75E9FF).copy(alpha = 0.28f), -99f, 18f, false,
                                Offset(topLeft.x - stroke * 0.34f, topLeft.y - stroke * 0.34f),
                                Size(ringSize.width + stroke * 0.68f, ringSize.height + stroke * 0.68f),
                                style = Stroke(stroke * 1.9f)
                            )
                        }
                        drawArc(color, -98f + i * 18f, 11f, false, topLeft, ringSize, style = Stroke(stroke))
                    }
                }
            }
            if (nextVia != null) {
                Canvas(
                    Modifier.fillMaxWidth(0.62f).fillMaxHeight(0.54f).graphicsLayer(rotationZ = viaRotation)
                ) {
                    val rx = size.width * 0.47f
                    val ry = size.height * 0.47f
                    val stroke = size.minDimension * 0.075f
                    val topLeft = Offset(size.width / 2f - rx, size.height / 2f - ry)
                    val ringSize = Size(rx * 2f, ry * 2f)
                    for (i in 0 until 16) {
                        val color = if (i == 0) Color(0xFF9AFFCF) else Color(0xFF10B981).copy(alpha = 0.40f)
                        if (i == 0) {
                            drawArc(
                                Color(0xFF42F5A5).copy(alpha = 0.26f), -101f, 23f, false,
                                Offset(topLeft.x - stroke * 0.30f, topLeft.y - stroke * 0.30f),
                                Size(ringSize.width + stroke * 0.60f, ringSize.height + stroke * 0.60f),
                                style = Stroke(stroke * 1.8f)
                            )
                        }
                        drawArc(color, -101f + i * 22.5f, 14f, false, topLeft, ringSize, style = Stroke(stroke))
                    }
                }
            }
            KenwoodTopViewCar(
                Modifier.fillMaxHeight(0.28f).aspectRatio(0.62f).alpha(carAlpha)
            )
            if (warning != null) {
                Image(
                    painter = painterResource(warningIcon),
                    contentDescription = warningText,
                    modifier = Modifier.fillMaxHeight(0.48f).aspectRatio(1f).alpha(signAlpha),
                    contentScale = ContentScale.Fit
                )
            }
        }
        if (warning != null) {
            Text(
                warningText,
                color = Color(0xFFFFB347).copy(alpha = pulse),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().alpha(signAlpha * pulse)
            )
        } else {
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun KenwoodTopViewCar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val vehicleImage = remember(context) {
        runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.kenwood_vehicle_photo)?.asImageBitmap()
        }.getOrNull()
    }
    if (vehicleImage != null) {
        Image(
            bitmap = vehicleImage,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Fit
        )
    } else {
        Canvas(modifier) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                Color(0xFF101A23),
                Offset(w * 0.14f, h * 0.04f),
                Size(w * 0.72f, h * 0.92f),
                CornerRadius(w * 0.20f, w * 0.20f)
            )
            drawRoundRect(
                Color(0xFFD8E0E5),
                Offset(w * 0.20f, h * 0.04f),
                Size(w * 0.60f, h * 0.92f),
                CornerRadius(w * 0.18f, w * 0.18f)
            )
            drawRoundRect(
                Color(0xFF233C4B),
                Offset(w * 0.27f, h * 0.20f),
                Size(w * 0.46f, h * 0.34f),
                CornerRadius(w * 0.12f, w * 0.12f)
            )
            drawRoundRect(
                Color(0xFF8FA5B3),
                Offset(w * 0.28f, h * 0.59f),
                Size(w * 0.44f, h * 0.20f),
                CornerRadius(w * 0.08f, w * 0.08f)
            )
            drawRoundRect(Color(0xFFB3C1C9), Offset(w * 0.31f, h * 0.09f), Size(w * 0.38f, h * 0.08f), CornerRadius(w * 0.04f, w * 0.04f))
            drawRoundRect(Color(0xFFB3C1C9), Offset(w * 0.31f, h * 0.83f), Size(w * 0.38f, h * 0.08f), CornerRadius(w * 0.04f, w * 0.04f))
            for (y in listOf(0.19f, 0.68f)) {
                drawRoundRect(Color(0xFF17232C), Offset(w * 0.08f, h * y), Size(w * 0.12f, h * 0.17f), CornerRadius(w * 0.05f, w * 0.05f))
                drawRoundRect(Color(0xFF17232C), Offset(w * 0.80f, h * y), Size(w * 0.12f, h * 0.17f), CornerRadius(w * 0.05f, w * 0.05f))
            }
        }
    }
}

private fun kenwoodBearing(from: Point?, to: Point?): Double {
    if (from == null || to == null) return 0.0
    val lat1 = Math.toRadians(from.latitude())
    val lat2 = Math.toRadians(to.latitude())
    val deltaLon = Math.toRadians(to.longitude() - from.longitude())
    val y = sin(deltaLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(deltaLon)
    return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
}

@Composable
private fun KenwoodEtaCard(
    title: String,
    arrival: String,
    direction: String,
    flagCount: Int?,
    isDestination: Boolean,
    highlight: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.background(Color(0x64101925), RoundedCornerShape(4.dp))
            .border(1.dp, Color(0x446C8797), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val poleX = size.width * 0.22f
                    drawLine(highlight, Offset(poleX, size.height * 0.08f),
                        Offset(poleX, size.height * 0.94f), 1.8.dp.toPx())
                    if (isDestination) {
                        val left = size.width * 0.28f
                        val top = size.height * 0.13f
                        val cellW = size.width * 0.25f
                        val cellH = size.height * 0.19f
                        for (row in 0..2) for (col in 0..2) {
                            val dark = (row + col) % 2 == 0
                            drawRect(
                                if (dark) Color(0xFFEAF7FF) else Color(0xFF247BB2),
                                topLeft = Offset(left + col * cellW, top + row * cellH),
                                size = Size(cellW, cellH)
                            )
                        }
                    } else {
                        val pennant = Path().apply {
                            moveTo(poleX, size.height * 0.12f)
                            lineTo(size.width * 0.93f, size.height * 0.25f)
                            lineTo(poleX, size.height * 0.57f)
                            close()
                        }
                        drawPath(pennant, highlight)
                    }
                }
                flagCount?.let {
                    Text(it.toString(), color = Color(0xFF152735), fontSize = 9.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.offset(x = 3.dp, y = (-2).dp), maxLines = 1)
                }
            }
            Text(direction, color = Color(0xFF55D5FF), fontSize = 25.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(arrival, color = highlight, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun KenwoodMusicWidget(
    title: String,
    album: String,
    artist: String,
    artwork: Bitmap?,
    playing: Boolean,
    spectrum: List<Float>
) {
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .background(Color(0xD9081A2B))
            .border(1.dp, Color(0x66516B82))
            .clip(RoundedCornerShape(2.dp))
    ) {
        if (artwork != null) {
            Image(
                artwork.asImageBitmap(),
                contentDescription = "音楽ジャケット",
                modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(0.58f).fillMaxHeight(),
                contentScale = ContentScale.Crop
            )
            Box(
                Modifier.align(Alignment.CenterStart).fillMaxWidth(0.69f).fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, Color(0xA8081A2B), Color(0xF2081A2B)),
                            startX = 0f,
                            endX = maxWidth.value * 0.69f * 2.8f
                        )
                    )
            )
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SD", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(Color(0x99304455), RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
            Text("Bluetooth Audio", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(Color(0x99304455), RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Column(
            Modifier.fillMaxWidth().align(Alignment.CenterStart)
                .padding(start = maxWidth * 0.285f, end = 8.dp, top = 28.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            KenwoodMusicLine("artist", artist.ifBlank { "アーティスト" })
            KenwoodMusicLine("album", album.ifBlank { "アルバム" })
            KenwoodMusicLine("title", title.ifBlank { if (playing) "タイトル取得中" else "再生中の曲はありません" })
        }
        Canvas(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(34.dp)
                .padding(horizontal = 8.dp, vertical = 1.dp)
        ) {
            val count = spectrum.size.coerceAtLeast(1)
            val gap = size.width * 0.006f
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1f)
            spectrum.forEachIndexed { index, value ->
                val level = value.coerceIn(0f, 1f)
                val barHeight = (size.height * (0.08f + level * 0.92f)).coerceAtLeast(2f)
                val left = index * (barWidth + gap)
                drawRoundRect(
                    Color(0xFF9BEAFF).copy(alpha = 0.42f + level * 0.55f),
                    topLeft = Offset(left, size.height - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 3f, barWidth / 3f)
                )
            }
        }
    }
}

@Composable
private fun KenwoodMusicLine(icon: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(22.dp)) {
            val ink = Color(0xFFE9F4FA)
            when (icon) {
                "artist" -> {
                    drawCircle(ink, radius = size.minDimension * 0.19f,
                        center = Offset(size.width * 0.50f, size.height * 0.27f))
                    drawRoundRect(
                        ink,
                        topLeft = Offset(size.width * 0.17f, size.height * 0.55f),
                        size = Size(size.width * 0.66f, size.height * 0.38f),
                        cornerRadius = CornerRadius(size.width * 0.22f, size.width * 0.22f)
                    )
                }
                "album" -> {
                    drawCircle(ink, radius = size.minDimension * 0.45f, center = Offset(size.width / 2f, size.height / 2f))
                    drawCircle(Color(0xFF193044), radius = size.minDimension * 0.24f, center = Offset(size.width / 2f, size.height / 2f))
                    drawCircle(ink, radius = size.minDimension * 0.075f, center = Offset(size.width / 2f, size.height / 2f))
                }
                else -> {
                    val stemX = size.width * 0.64f
                    val note = Path().apply {
                        moveTo(stemX, size.height * 0.10f)
                        lineTo(stemX, size.height * 0.70f)
                        lineTo(size.width * 0.92f, size.height * 0.60f)
                    }
                    drawPath(note, ink, style = Stroke(width = 2.2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    drawCircle(ink, radius = size.width * 0.15f, center = Offset(size.width * 0.36f, size.height * 0.79f))
                    drawCircle(ink, radius = size.width * 0.13f, center = Offset(size.width * 0.80f, size.height * 0.67f))
                }
            }
        }
        Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}


@Composable
private fun KenwoodTurnBanner(
    place: String,
    distance: String,
    modifier: String?,
    modifierBox: Modifier
) {
    val trimmedDistance = distance.trim()
    val distanceUnit = if (trimmedDistance.endsWith("km")) "km" else "m"
    val distanceValue = trimmedDistance.removeSuffix("km").removeSuffix("m").trim()
    Row(
        modifierBox.background(Color(0xE9000000)).border(1.dp, Color(0x665E8498))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 曲がる地点の名称は左側に細く一行で置く。
        Text(
            place,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        // 矢印と距離は写真2枚目のように、ひとまとまりの横長パネルへ。
        Row(
            Modifier.width(164.dp).height(58.dp)
                .background(Color(0xAA12202C), RoundedCornerShape(2.dp))
                .border(1.dp, Color(0x887CA9C4), RoundedCornerShape(2.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(
                turnArrow(modifier),
                color = Color(0xFF259BFF),
                fontSize = 39.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 40.sp
            )
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(distanceValue, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(distanceUnit, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(start = 3.dp, bottom = 3.dp))
                }
            }
        }
    }
}

private fun turnArrow(modifier: String?): String = when (modifier) {
    "uturn" -> "↶"
    "sharp left" -> "↙"
    "sharp right" -> "↘"
    "slight left" -> "↖"
    "slight right" -> "↗"
    "left" -> "↰"
    "right" -> "↱"
    else -> "↑"
}

@Composable
private fun KenwoodRightControls(
    bearing: Double,
    scaleMeters: Int,
    onCompassClick: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Top) {
        Row(
            Modifier.fillMaxWidth().height(46.dp).clickable(onClick = onCompassClick)
                .background(Color(0xDB161D25), RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                .border(1.dp, Color(0xFF9BA7B1), RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Canvas(Modifier.size(36.dp, 32.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                drawCircle(Color(0xFF0C131A), radius = size.height * 0.46f, center = Offset(cx, cy))
                drawCircle(Color(0xFFADBCC7), radius = size.height * 0.46f, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
                val radians = Math.toRadians(bearing).toFloat()
                val tip = Offset(cx + sin(radians) * size.height * 0.30f, cy - cos(radians) * size.height * 0.30f)
                val rear = Offset(cx - sin(radians) * size.height * 0.24f, cy + cos(radians) * size.height * 0.24f)
                drawLine(Color(0xFFFF4B44), Offset(cx, cy), tip, strokeWidth = 3.dp.toPx())
                drawLine(Color.White, Offset(cx, cy), rear, strokeWidth = 2.dp.toPx())
                drawCircle(Color.White, radius = 2.dp.toPx(), center = Offset(cx, cy))
            }
            Text(bearing.toInt().toString() + "°", color = Color(0xFF4FD8FF), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        KenwoodScaleButton("広域", onZoomOut)
        Box(
            Modifier.fillMaxWidth().height(43.dp).background(Color(0xD91A2029))
                .border(1.dp, Color(0xFF8B9AA8)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (scaleMeters >= 1000) "%.1fkm".format(scaleMeters / 1000.0) else scaleMeters.toString() + "m",
                    color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium
                )
                Canvas(Modifier.width(58.dp).height(6.dp)) {
                    val y = size.height / 2f
                    drawLine(Color.White, Offset(2.dp.toPx(), y), Offset(size.width - 2.dp.toPx(), y), 2.dp.toPx())
                    drawLine(Color.White, Offset(2.dp.toPx(), 0f), Offset(2.dp.toPx(), size.height), 2.dp.toPx())
                    drawLine(Color.White, Offset(size.width - 2.dp.toPx(), 0f), Offset(size.width - 2.dp.toPx(), size.height), 2.dp.toPx())
                }
            }
        }
        KenwoodScaleButton("詳細", onZoomIn)
        Spacer(Modifier.weight(1f))
        Column(
            Modifier.fillMaxWidth().height(82.dp).background(Color(0xE9001C2B))
                .border(2.dp, Color(0xFF11A8C8)).clickable(onClick = onMenuClick),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("▦", color = Color(0xFFDFFAFF), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("メニュー", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun KenwoodScaleButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(44.dp).background(Color(0xD91A2029))
            .border(1.dp, Color(0xFF8B9AA8)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun KenwoodBottomBar(currentAddress: String, now: Long, modifier: Modifier = Modifier) {
    Row(
        modifier.background(Brush.verticalGradient(listOf(Color(0xE4142634), Color(0xF4000000))))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BluetoothLogo(Modifier.size(22.dp, 24.dp))
        Spacer(Modifier.width(9.dp))
        WifiLogo(Modifier.size(25.dp, 24.dp))
        Text(
            currentAddress.ifBlank { "現在地を取得中です" },
            color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp)
        )
        Text(
            SimpleDateFormat("H:mm", Locale.JAPAN).format(Date(now)),
            color = Color.White, fontSize = 33.sp, fontWeight = FontWeight.Light
        )
    }
}

@Composable
private fun BluetoothLogo(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.50f, size.height * 0.04f)
            lineTo(size.width * 0.83f, size.height * 0.29f)
            lineTo(size.width * 0.50f, size.height * 0.50f)
            lineTo(size.width * 0.83f, size.height * 0.71f)
            lineTo(size.width * 0.50f, size.height * 0.96f)
            moveTo(size.width * 0.50f, size.height * 0.04f)
            lineTo(size.width * 0.50f, size.height * 0.96f)
            moveTo(size.width * 0.13f, size.height * 0.27f)
            lineTo(size.width * 0.50f, size.height * 0.50f)
            moveTo(size.width * 0.13f, size.height * 0.73f)
            lineTo(size.width * 0.50f, size.height * 0.50f)
        }
        drawPath(path, Color.White, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
private fun WifiLogo(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = 2.dp.toPx()
        drawArc(Color.White, 225f, 90f, false,
            topLeft = Offset(size.width * 0.08f, size.height * 0.03f),
            size = Size(size.width * 0.84f, size.height * 0.84f),
            style = Stroke(stroke))
        drawArc(Color.White, 225f, 90f, false,
            topLeft = Offset(size.width * 0.26f, size.height * 0.26f),
            size = Size(size.width * 0.48f, size.height * 0.48f),
            style = Stroke(stroke))
        drawCircle(Color.White, radius = 2.dp.toPx(), center = Offset(size.width * 0.50f, size.height * 0.88f))
    }
}

private fun weatherIcon(code: Int): String = when {
    code == 0 -> "☀"
    code in 1..3 -> "☁"
    code in 45..48 -> "≋"
    code in 51..67 || code in 80..82 -> "☂"
    code in 71..77 -> "❄"
    code in 95..99 -> "⚡"
    else -> "－"
}

private fun kenwoodDirectionArrow(from: Point?, to: Point?, heading: Double): String {
    if (from == null || to == null || heading < 0.0) return "↑"
    val lat1 = Math.toRadians(from.latitude())
    val lat2 = Math.toRadians(to.latitude())
    val deltaLon = Math.toRadians(to.longitude() - from.longitude())
    val y = sin(deltaLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(deltaLon)
    val bearing = (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    val relative = ((bearing - heading + 540.0) % 360.0) - 180.0
    return when {
        relative < -157.5 -> "↓"
        relative < -112.5 -> "↙"
        relative < -67.5 -> "←"
        relative < -22.5 -> "↖"
        relative < 22.5 -> "↑"
        relative < 67.5 -> "↗"
        relative < 112.5 -> "→"
        relative < 157.5 -> "↘"
        else -> "↓"
    }
}