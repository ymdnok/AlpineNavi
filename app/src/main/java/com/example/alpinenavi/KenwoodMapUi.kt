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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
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
import androidx.compose.ui.viewinterop.AndroidView
import com.mapbox.geojson.Point
import com.mapbox.geojson.LineString
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.ImageHolder
import com.mapbox.maps.MapView
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.plugin.LocationPuck2D
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.scalebar.scalebar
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
    turnPlace: String?,
    turnDistance: String?,
    turnDistanceMeters: Int = Int.MAX_VALUE,
    turnPoint: Point? = null,
    isNight: Boolean = false,
    turnModifier: String?,
    turnNextModifier: String?,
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
    onZoomIn: () -> Unit,
    searchMapMode: Boolean = false
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val leftWidth = maxWidth * 0.445f
        val availableHeightPx = with(LocalDensity.current) { maxHeight.toPx().coerceAtLeast(1f) }
        val bottomBarHeight = 40.dp
        val ratio = musicRatio.coerceIn(0.25f, 0.72f)
        val latestRatio = rememberUpdatedState(ratio)
        val latestRatioChange = rememberUpdatedState(onMusicRatioChange)
        // 上下ウィジェットの境界全幅を大きなドラッグ領域にする。
        val handleHeight = 32.dp
        val contentHeightPx = (availableHeightPx - with(LocalDensity.current) {
            bottomBarHeight.toPx() + handleHeight.toPx()
        }).coerceAtLeast(1f)

        if (!searchMapMode) {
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
                        roadWarnings = roadWarnings,
                        isNight = isNight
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
    
            }
        // 表示中はウィジェット右端から左スワイプで閉じ、閉じている時は左端から右スワイプで戻す。
        if (!searchMapMode && widgetVisibility > 0.96f) {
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
        } else if (!searchMapMode && widgetVisibility < 0.04f) {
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

        if (!searchMapMode && route != null && !turnDistance.isNullOrBlank()) {
            // 350mを切るまでは既存の小型案内を残し、大型矢印の開始時に置き換える。
            Row(
                Modifier.align(Alignment.TopEnd).fillMaxWidth(0.455f).height(88.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    Modifier.weight(0.70f).height(48.dp)
                        .background(Color(0xB9000710))
                        .border(width = 0.6.dp, color = Color(0x554D6678)),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        turnPlace.orEmpty(),
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                    )
                }
                KenwoodTurnBanner(
                    distance = turnDistance,
                    modifier = turnModifier,
                    nextModifier = turnNextModifier,
                    modifierBox = Modifier.weight(0.30f).fillMaxHeight()
                )
            }
        }

        if (!searchMapMode) KenwoodRightControls(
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

        // 200m未満では既存の右側MapViewを拡大せず、左側に専用MapViewを新設する。
        // 50m以上は矢印の下側に地図を先行表示し、50m未満で左側地図を全面展開する。
        if (!searchMapMode && route != null && turnDistanceMeters in 0..199) {
            val expandedMapTop = maxHeight * 0.145f
            val leftWidgetWidth = maxWidth * 0.445f
            val arrowCardHeight = (leftWidgetWidth - 16.dp).coerceAtLeast(0.dp) * 0.61f
            val previewTop = expandedMapTop + arrowCardHeight
            val mapLeft = 28.dp
            val mapRight = maxWidth - leftWidgetWidth + 8.dp
            KenwoodTurnPreviewMap(
                route = route,
                currentPosition = currentPosition,
                headingDegrees = headingDegrees,
                turnPoint = turnPoint,
                turnDistanceMeters = turnDistanceMeters,
                isNight = isNight,
                modifier = Modifier.align(Alignment.TopStart)
                    .offset(x = mapLeft, y = if (turnDistanceMeters >= 50) previewTop else expandedMapTop)
                    .width((maxWidth - mapLeft - mapRight).coerceAtLeast(120.dp))
                    .height((maxHeight - (if (turnDistanceMeters >= 50) previewTop else expandedMapTop) - bottomBarHeight).coerceAtLeast(100.dp))
                    .clip(RoundedCornerShape(2.dp))
                    .border(1.dp, Color(0xFF6D8298), RoundedCornerShape(2.dp))
            )
            KenwoodTurnPreviewRuler(
                distanceMeters = turnDistanceMeters,
                leftInset = 0.dp,
                topOffset = if (turnDistanceMeters >= 50) previewTop else expandedMapTop,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }
        // 大型矢印は左ウィジェットの上に重ねる。右側地図の中央へ移動させない。
        if (!searchMapMode && route != null && turnDistanceMeters in 50..350) {
            KenwoodBigArrowPanel(
                distanceMeters = turnDistanceMeters,
                modifierCode = turnModifier,
                placeLabel = turnPlace,
                panelWidth = maxWidth * 0.445f,
                topOffset = maxHeight * 0.145f,
                modifier = Modifier.fillMaxSize()
            )
        }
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
    roadWarnings: List<RoadWarningDisplay>,
    isNight: Boolean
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
                roadWarnings = roadWarnings,
                isNight = isNight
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
    roadWarnings: List<RoadWarningDisplay>,
    isNight: Boolean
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
    val radarAccent = if (isNight) Color(0xFF42C8B8) else Color(0xFF159B91)
    val radarTick = if (isNight) Color(0xFFB8F6E7) else Color(0xFFE0FFFA)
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
        RoadWarningKind.LANE_REDUCTION -> "この先、車線が減少します"
        null -> ""
    }
    val warningIcon = when (warning?.kind) {
        RoadWarningKind.LEVEL_CROSSING -> R.drawable.road_sign_level_crossing
        RoadWarningKind.STOP -> R.drawable.road_sign_stop
        RoadWarningKind.MERGE_LEFT -> R.drawable.road_sign_merge_left
        RoadWarningKind.MERGE_RIGHT, RoadWarningKind.MERGE -> R.drawable.road_sign_merge_right
        RoadWarningKind.LANE_REDUCTION -> R.drawable.road_sign_lane_reduction
        null -> R.drawable.road_sign_stop
    }
    Column(
        Modifier.fillMaxSize().padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {

            // 円形リングへ戻す。Canvasの配置・占有サイズは現在のまま維持する。
            Canvas(
                Modifier.fillMaxWidth(0.98f).fillMaxHeight(0.92f).graphicsLayer(rotationZ = outerRotation)
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val radius = size.minDimension * 0.475f
                drawCircle(Color(0xFF0A2737).copy(alpha = 0.72f), radius, Offset(cx, cy))
                drawCircle(
                    radarAccent.copy(alpha = 0.82f),
                    radius * 0.92f,
                    Offset(cx, cy),
                    style = Stroke(size.minDimension * 0.028f)
                )
                drawCircle(
                    radarAccent.copy(alpha = if (isNight) 0.32f else 0.20f),
                    radius * 0.83f,
                    Offset(cx, cy),
                    style = Stroke(size.minDimension * 0.012f)
                )
                for (i in 0 until 32) {
                    val angle = Math.toRadians(i * 11.25 - 90.0)
                    val major = i % 4 == 0
                    val inner = radius * if (major) 0.78f else 0.84f
                    val outer = radius * 0.91f
                    drawLine(
                        if (major) radarTick.copy(alpha = 0.92f) else radarAccent.copy(alpha = 0.66f),
                        Offset(cx + kotlin.math.cos(angle).toFloat() * inner, cy + kotlin.math.sin(angle).toFloat() * inner),
                        Offset(cx + kotlin.math.cos(angle).toFloat() * outer, cy + kotlin.math.sin(angle).toFloat() * outer),
                        if (major) size.minDimension * 0.018f else size.minDimension * 0.009f
                    )
                }
            }
            if (destination != null) {
                Canvas(
                    Modifier.fillMaxWidth(0.78f).fillMaxHeight(0.70f).graphicsLayer(rotationZ = destinationRotation)
                ) {
                    val radius = size.minDimension * 0.47f
                    val stroke = size.minDimension * 0.065f
                    for (i in 0 until 20) {
                        val color = if (i == 0) Color(0xFFB9F7FF) else Color(0xFF249FCA).copy(alpha = 0.46f)
                        if (i == 0) {
                            drawCircle(
                                Color(0xFF75E9FF).copy(alpha = 0.28f),
                                radius + stroke * 0.34f,
                                Offset(size.width / 2f, size.height / 2f),
                                style = Stroke(stroke * 1.9f)
                            )
                        }
                        drawArc(
                            color,
                            -98f + i * 18f,
                            11f,
                            false,
                            Offset(size.width / 2f - radius, size.height / 2f - radius),
                            Size(radius * 2f, radius * 2f),
                            style = Stroke(stroke)
                        )
                    }
                }
            }
            if (nextVia != null) {
                Canvas(
                    Modifier.fillMaxWidth(0.62f).fillMaxHeight(0.54f).graphicsLayer(rotationZ = viaRotation)
                ) {
                    val radius = size.minDimension * 0.47f
                    val stroke = size.minDimension * 0.075f
                    for (i in 0 until 16) {
                        val color = if (i == 0) Color(0xFF9AFFCF) else Color(0xFF10B981).copy(alpha = 0.40f)
                        if (i == 0) {
                            drawCircle(
                                Color(0xFF42F5A5).copy(alpha = 0.26f),
                                radius + stroke * 0.30f,
                                Offset(size.width / 2f, size.height / 2f),
                                style = Stroke(stroke * 1.8f)
                            )
                        }
                        drawArc(
                            color,
                            -101f + i * 22.5f,
                            14f,
                            false,
                            Offset(size.width / 2f - radius, size.height / 2f - radius),
                            Size(radius * 2f, radius * 2f),
                            style = Stroke(stroke)
                        )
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
    // Rear-facing, elevated three-quarter view of a white midsize sedan.
    // Hood, windscreen, roof, rear glass, side panels and tail lamps are layered separately
    // to preserve a convincing sense of volume at the small radar-widget scale.
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val center = Offset(cx, h * 0.5f)

        // Soft contact shadow beneath the vehicle.
        drawOval(
            Brush.radialGradient(
                colors = listOf(Color(0xB9000710), Color(0x65000710), Color.Transparent),
                center = Offset(cx + w * 0.015f, h * 0.54f),
                radius = h * 0.49f
            ),
            topLeft = Offset(w * 0.10f, h * 0.05f),
            size = Size(w * 0.82f, h * 0.91f)
        )

        // Four tyres and their dark inner sidewalls, offset to show the car's height.
        for (side in listOf(-1f, 1f)) {
            val x = if (side < 0f) w * 0.115f else w * 0.755f
            drawRoundRect(
                Brush.linearGradient(listOf(Color(0xFF111A22), Color(0xFF02070C), Color(0xFF29323A))),
                Offset(x, h * 0.29f),
                Size(w * 0.13f, h * 0.23f),
                CornerRadius(w * 0.045f)
            )
            drawRoundRect(
                Brush.linearGradient(listOf(Color(0xFF202B34), Color(0xFF05090E))),
                Offset(x, h * 0.63f),
                Size(w * 0.13f, h * 0.23f),
                CornerRadius(w * 0.045f)
            )
            // Tread highlights.
            drawLine(Color(0xFF66717A).copy(alpha = 0.42f), Offset(x + w * 0.025f, h * 0.34f),
                Offset(x + w * 0.025f, h * 0.47f), w * 0.012f)
            drawLine(Color(0xFF66717A).copy(alpha = 0.42f), Offset(x + w * 0.025f, h * 0.68f),
                Offset(x + w * 0.025f, h * 0.81f), w * 0.012f)
        }

        // Main sculpted body silhouette: narrower bonnet, broad rear shoulders and rounded bumper.
        val body = Path().apply {
            moveTo(cx - w * 0.075f, h * 0.075f)
            cubicTo(cx - w * 0.17f, h * 0.075f, w * 0.235f, h * 0.15f, w * 0.205f, h * 0.285f)
            lineTo(w * 0.155f, h * 0.705f)
            cubicTo(w * 0.142f, h * 0.815f, w * 0.218f, h * 0.925f, w * 0.345f, h * 0.947f)
            cubicTo(w * 0.435f, h * 0.962f, w * 0.565f, h * 0.962f, w * 0.655f, h * 0.947f)
            cubicTo(w * 0.782f, h * 0.925f, w * 0.858f, h * 0.815f, w * 0.845f, h * 0.705f)
            lineTo(w * 0.795f, h * 0.285f)
            cubicTo(w * 0.765f, h * 0.15f, cx + w * 0.17f, h * 0.075f, cx + w * 0.075f, h * 0.075f)
            close()
        }
        drawPath(
            body,
            Brush.linearGradient(
                colors = listOf(Color(0xFFFCFEFF), Color(0xFFDCE5EC), Color(0xFFFFFFFF), Color(0xFFAEBBC6)),
                start = Offset(w * 0.18f, h * 0.16f),
                end = Offset(w * 0.86f, h * 0.90f)
            )
        )
        drawPath(body, Color(0xFF53616C).copy(alpha = 0.78f),
            style = Stroke(width = w * 0.018f, cap = androidx.compose.ui.graphics.StrokeCap.Round))

        // Hood / bonnet, with paired character lines and a chrome front edge.
        val bonnet = Path().apply {
            moveTo(cx - w * 0.075f, h * 0.105f)
            cubicTo(cx - w * 0.14f, h * 0.105f, w * 0.285f, h * 0.16f, w * 0.265f, h * 0.285f)
            lineTo(w * 0.735f, h * 0.285f)
            cubicTo(w * 0.715f, h * 0.16f, cx + w * 0.14f, h * 0.105f, cx + w * 0.075f, h * 0.105f)
            close()
        }
        drawPath(bonnet, Brush.verticalGradient(listOf(Color.White, Color(0xFFE3EBF1), Color(0xFFBECAD4))))
        drawPath(bonnet, Color(0xFF8C9AA5).copy(alpha = 0.55f),
            style = Stroke(width = w * 0.009f))
        for (side in listOf(-1f, 1f)) {
            val x = cx + side * w * 0.085f
            drawLine(Color.White.copy(alpha = 0.95f), Offset(x, h * 0.145f),
                Offset(cx + side * w * 0.18f, h * 0.28f), w * 0.012f)
            drawLine(Color(0xFF9AA9B4).copy(alpha = 0.34f), Offset(x + side * w * 0.018f, h * 0.15f),
                Offset(cx + side * w * 0.195f, h * 0.28f), w * 0.006f)
        }

        // Front windscreen, visibly angled toward the hood.
        val windscreen = Path().apply {
            moveTo(w * 0.285f, h * 0.30f)
            quadraticTo(cx, h * 0.265f, w * 0.715f, h * 0.30f)
            lineTo(w * 0.665f, h * 0.415f)
            quadraticTo(cx, h * 0.455f, w * 0.335f, h * 0.415f)
            close()
        }
        drawPath(windscreen, Brush.linearGradient(listOf(Color(0xFF1B3449), Color(0xFF52728A), Color(0xFF102638))))
        drawPath(windscreen, Color(0xFFEAF6FF).copy(alpha = 0.78f),
            style = Stroke(width = w * 0.012f))
        drawLine(Color.White.copy(alpha = 0.55f), Offset(w * 0.37f, h * 0.32f),
            Offset(w * 0.52f, h * 0.41f), w * 0.013f)

        // Panoramic roof panel: a clear raised roof surface with a subtle glass section.
        val roof = Path().apply {
            moveTo(w * 0.335f, h * 0.435f)
            quadraticTo(cx, h * 0.405f, w * 0.665f, h * 0.435f)
            lineTo(w * 0.68f, h * 0.665f)
            quadraticTo(cx, h * 0.705f, w * 0.32f, h * 0.665f)
            close()
        }
        drawPath(roof, Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFFEAF0F4), Color(0xFFCAD5DD))))
        drawPath(roof, Color(0xFF7E8C97).copy(alpha = 0.76f),
            style = Stroke(width = w * 0.012f))
        drawRoundRect(
            Brush.linearGradient(listOf(Color(0xFF263E50), Color(0xFF7891A3), Color(0xFF20394D))),
            Offset(w * 0.405f, h * 0.475f),
            Size(w * 0.19f, h * 0.145f),
            CornerRadius(w * 0.025f)
        )
        drawRoundRect(Color.White.copy(alpha = 0.30f), Offset(w * 0.405f, h * 0.475f),
            Size(w * 0.19f, h * 0.145f), CornerRadius(w * 0.025f),
            style = Stroke(width = w * 0.008f))
        drawLine(Color(0xFF8796A1).copy(alpha = 0.55f), Offset(w * 0.50f, h * 0.44f),
            Offset(w * 0.50f, h * 0.66f), w * 0.008f)

        // Rear glass below the roof, facing the viewer.
        val rearGlass = Path().apply {
            moveTo(w * 0.32f, h * 0.69f)
            quadraticTo(cx, h * 0.66f, w * 0.68f, h * 0.69f)
            lineTo(w * 0.735f, h * 0.82f)
            quadraticTo(cx, h * 0.865f, w * 0.265f, h * 0.82f)
            close()
        }
        drawPath(rearGlass, Brush.verticalGradient(listOf(Color(0xFF213B4F), Color(0xFF526E82), Color(0xFF172F42))))
        drawPath(rearGlass, Color(0xFFE8F2F8).copy(alpha = 0.8f),
            style = Stroke(width = w * 0.012f))
        drawLine(Color.White.copy(alpha = 0.5f), Offset(w * 0.37f, h * 0.715f),
            Offset(w * 0.61f, h * 0.805f), w * 0.014f)

        // Side panels, door seams, handles and mirrors create the visible three-quarter volume.
        for (side in listOf(-1f, 1f)) {
            val seamX = if (side < 0f) w * 0.235f else w * 0.765f
            drawLine(Color(0xFF83919C).copy(alpha = 0.55f), Offset(seamX, h * 0.36f),
                Offset(if (side < 0f) w * 0.205f else w * 0.795f, h * 0.74f), w * 0.008f)
            val handleX = if (side < 0f) w * 0.215f else w * 0.755f
            drawRoundRect(Color(0xFF697985), Offset(handleX, h * 0.535f),
                Size(w * 0.045f, h * 0.018f), CornerRadius(w * 0.01f))
            drawRoundRect(Color.White.copy(alpha = 0.9f), Offset(handleX, h * 0.535f),
                Size(w * 0.045f, h * 0.006f), CornerRadius(w * 0.01f))
            val mirrorX = if (side < 0f) w * 0.12f else w * 0.82f
            drawRoundRect(
                Brush.linearGradient(listOf(Color.White, Color(0xFFB5C3CD), Color(0xFF647581))),
                Offset(mirrorX, h * 0.25f), Size(w * 0.075f, h * 0.105f),
                CornerRadius(w * 0.035f)
            )
            drawRoundRect(Color(0xFF5A6974).copy(alpha = 0.7f), Offset(mirrorX, h * 0.25f),
                Size(w * 0.075f, h * 0.105f), CornerRadius(w * 0.035f),
                style = Stroke(width = w * 0.008f))
        }

        // Rear bumper and chrome trim.
        drawRoundRect(
            Brush.verticalGradient(listOf(Color(0xFFF9FCFF), Color(0xFFB7C3CD), Color(0xFFE7EDF2))),
            Offset(w * 0.265f, h * 0.835f), Size(w * 0.47f, h * 0.105f),
            CornerRadius(w * 0.07f)
        )
        drawLine(Color.White, Offset(w * 0.33f, h * 0.875f), Offset(w * 0.67f, h * 0.875f), w * 0.012f)

        // Distinct red rear lamp housings with brighter brake-light cores.
        for (side in listOf(-1f, 1f)) {
            val lampX = if (side < 0f) w * 0.245f else w * 0.635f
            drawRoundRect(
                Brush.linearGradient(listOf(Color(0xFF7C0C18), Color(0xFFEA2639), Color(0xFF8A0A19))),
                Offset(lampX, h * 0.835f), Size(w * 0.12f, h * 0.055f),
                CornerRadius(w * 0.025f)
            )
            drawRoundRect(Color(0xFFFF6571), Offset(lampX + w * 0.012f, h * 0.848f),
                Size(w * 0.092f, h * 0.018f), CornerRadius(w * 0.012f))
            drawLine(Color(0xFFFFB2B8), Offset(lampX + w * 0.025f, h * 0.84f),
                Offset(lampX + w * 0.09f, h * 0.84f), w * 0.006f)
        }

        // License plate, rear badge, and exhaust details.
        drawRoundRect(Color(0xFF536573), Offset(w * 0.435f, h * 0.89f),
            Size(w * 0.13f, h * 0.034f), CornerRadius(w * 0.008f))
        drawRoundRect(Color(0xFFEAF0F4), Offset(w * 0.447f, h * 0.896f),
            Size(w * 0.106f, h * 0.019f), CornerRadius(w * 0.004f))
        drawCircle(Color(0xFFDDE7ED), w * 0.012f, Offset(cx, h * 0.868f))
        for (side in listOf(-1f, 1f)) {
            val x = cx + side * w * 0.135f
            drawRoundRect(Color(0xFF64717A), Offset(x - w * 0.018f, h * 0.925f),
                Size(w * 0.036f, h * 0.012f), CornerRadius(w * 0.008f))
        }

        // Narrow highlights along the fenders reinforce the 3D white paint.
        drawLine(Color.White.copy(alpha = 0.95f), Offset(w * 0.205f, h * 0.33f),
            Offset(w * 0.17f, h * 0.72f), w * 0.012f)
        drawLine(Color.White.copy(alpha = 0.95f), Offset(w * 0.795f, h * 0.33f),
            Offset(w * 0.83f, h * 0.72f), w * 0.012f)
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
    distance: String,
    modifier: String?,
    nextModifier: String?,
    modifierBox: Modifier
) {
    val trimmedDistance = distance.trim()
    val distanceUnit = if (trimmedDistance.endsWith("km")) "km" else "m"
    val distanceValue = trimmedDistance.removeSuffix("km").removeSuffix("m").trim()
    Column(
        modifierBox
            .background(Color(0xE915202B))
            .border(1.dp, Color(0x887B9CAF))
            .padding(horizontal = 5.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            Modifier.fillMaxWidth().weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            // 次の曲がり矢印は青い本体に白い縁取り。大きさを優先する。
            KenwoodTurnArrow(
                modifierCode = modifier,
                color = Color(0xFF168BFF),
                outline = Color.White,
                modifier = Modifier.weight(1f).fillMaxHeight().padding(5.dp).graphicsLayer {
                    scaleX = 0.82f
                    scaleY = 0.82f
                }
            )
            if (nextModifier != null) {
                // その次の曲がり矢印は、主矢印のちょうど半分のサイズで白く表示。
                KenwoodTurnArrow(
                    modifierCode = nextModifier,
                    color = Color.White,
                    outline = null,
                    modifier = Modifier.size(24.dp).padding(1.dp)
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().height(31.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                distanceValue,
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
            Text(
                " $distanceUnit",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 2.dp, top = 5.dp)
            )
        }
    }
}

@Composable
private fun KenwoodTurnPreviewMap(
    route: Route,
    currentPosition: Point?,
    headingDegrees: Double,
    turnPoint: Point?,
    turnDistanceMeters: Int,
    isNight: Boolean,
    modifier: Modifier = Modifier
) {
    var styleReady by remember { mutableStateOf(false) }
    var styledNight by remember { mutableStateOf<Boolean?>(null) }
    // 左側プレビュー専用の位置プロバイダー。右側本体MapViewの位置/カメラ状態を共有しない。
    val previewLocationProvider = remember { DemoLocationProvider() }
    LaunchedEffect(currentPosition, headingDegrees) {
        previewLocationProvider.update(currentPosition, headingDegrees.takeIf { it >= 0.0 })
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            MapView(context).also { view ->
                view.onStart()
                view.scalebar.enabled = false
                view.compass.enabled = false
                view.gestures.updateSettings {
                    doubleTapToZoomInEnabled = false
                    scrollEnabled = false
                    pinchToZoomEnabled = false
                    rotateEnabled = false
                    pitchEnabled = false
                }
                view.mapboxMap.loadStyle(Style.MAPBOX_STREETS) { style ->
                    colorizeKenwoodDynamic(style, isNight)
                    styledNight = isNight
                    style.addSource(geoJsonSource("kenwood-turn-preview-route") {})
                    style.addLayer(lineLayer("kenwood-turn-preview-route-casing", "kenwood-turn-preview-route") {
                        lineColor(if (isNight) "#00624E" else "#009B78")
                        lineWidth(12.0)
                        lineCap(LineCap.ROUND)
                        lineJoin(LineJoin.ROUND)
                    })
                    style.addLayer(lineLayer("kenwood-turn-preview-route-line", "kenwood-turn-preview-route") {
                        lineColor(if (isNight) "#A6CC3D" else "#C8F04A")
                        lineWidth(7.0)
                        lineCap(LineCap.ROUND)
                        lineJoin(LineJoin.ROUND)
                    })
                    view.location.setLocationProvider(previewLocationProvider)
                    view.location.updateSettings {
                        enabled = true
                        puckBearingEnabled = true
                        puckBearing = PuckBearing.COURSE
                        locationPuck = LocationPuck2D(
                            bearingImage = ImageHolder.from(R.drawable.alpine_puck_no_ring)
                        )
                    }
                    styleReady = true
                }
            }
        },
        update = { view ->
            if (styleReady) {
                val style = view.mapboxMap.style
                if (style != null && styledNight != isNight) {
                    colorizeKenwoodDynamic(style, isNight)
                    runCatching { style.setStyleLayerProperty(
                        "kenwood-turn-preview-route-casing", "line-color",
                        com.mapbox.bindgen.Value.valueOf(if (isNight) "#00624E" else "#009B78")
                    ) }
                    runCatching { style.setStyleLayerProperty(
                        "kenwood-turn-preview-route-line", "line-color",
                        com.mapbox.bindgen.Value.valueOf(if (isNight) "#A6CC3D" else "#C8F04A")
                    ) }
                    styledNight = isNight
                }
                val routeSource = style?.getSourceAs<GeoJsonSource>("kenwood-turn-preview-route")
                if (route.pts.size > 1) {
                    routeSource?.geometry(LineString.fromLngLats(route.pts))
                }
                val anchor = turnPoint ?: route.steps.firstOrNull {
                    it.type !in listOf("depart", "continue", "new name", "notification") &&
                        it.modifier != "straight"
                }?.loc ?: route.pts.lastOrNull()
                if (anchor != null && currentPosition != null && view.width > 0 && view.height > 0) {
                    // このMapView自身の表示寸法・現在地だけから縮尺を計算する。
                    // 右側本体地図のcameraStateやズーム値には一切アクセスしない。
                    val bearing = headingDegrees.takeIf { it >= 0.0 } ?: 0.0
                    val latitude = Math.toRadians(anchor.latitude())
                    val earthRadius = 6378137.0
                    val eastMeters = Math.toRadians(currentPosition.longitude() - anchor.longitude()) *
                        earthRadius * kotlin.math.cos(latitude)
                    val northMeters = Math.toRadians(currentPosition.latitude() - anchor.latitude()) * earthRadius
                    val bearingRad = Math.toRadians(bearing)
                    // 進行方向を画面上向きにしたときの、曲がり地点から現在地までの画面横/縦成分。
                    val acrossMeters = eastMeters * kotlin.math.cos(bearingRad) -
                        northMeters * kotlin.math.sin(bearingRad)
                    val forwardMeters = eastMeters * kotlin.math.sin(bearingRad) +
                        northMeters * kotlin.math.cos(bearingRad)

                    val density = view.context.resources.displayMetrics.density.toDouble()
                    val availableWidth = (view.width - 12.0 * density).coerceAtLeast(1.0)
                    val availableHeight = (view.height - 12.0 * density).coerceAtLeast(1.0)
                    val maxPixelsPerMeter = minOf(availableWidth, availableHeight) * 0.40 / 45.0
                    val fitAcross = if (kotlin.math.abs(acrossMeters) > 0.5) {
                        availableWidth * 0.40 / kotlin.math.abs(acrossMeters)
                    } else Double.MAX_VALUE
                    val fitForward = if (kotlin.math.abs(forwardMeters) > 0.5) {
                        availableHeight * 0.40 / kotlin.math.abs(forwardMeters)
                    } else Double.MAX_VALUE
                    // 現在地マークが左右/上下どちらへ離れていても、端で切れない縮尺を採用する。
                    // 接近するほどpixelsPerMeterが大きくなり、自然にズームインする。
                    val pixelsPerMeter = minOf(fitAcross, fitForward, maxPixelsPerMeter)
                        .coerceAtLeast(0.00001)
                    val worldMeters = 40075016.686 * kotlin.math.cos(latitude)
                    val zoom = kotlin.math.ln((pixelsPerMeter * worldMeters) / 512.0) / kotlin.math.ln(2.0)

                    view.mapboxMap.setCamera(
                        CameraOptions.Builder()
                            .center(anchor)
                            .zoom(zoom.coerceIn(1.0, 22.0))
                            .bearing(bearing)
                            .pitch(0.0)
                            .padding(EdgeInsets(0.0, 0.0, 0.0, 0.0))
                            .build()
                    )
                }
            }
        }
    )
}

@Composable
private fun KenwoodTurnPreviewRuler(
    distanceMeters: Int,
    leftInset: androidx.compose.ui.unit.Dp,
    topOffset: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier.offset(x = leftInset + 4.dp, y = topOffset)
            .width(28.dp).fillMaxHeight()
    ) {
        val rulerHeight = (maxHeight - topOffset - 44.dp).coerceAtLeast(90.dp)
        val fraction = ((200f - distanceMeters.coerceIn(0, 200)) / 200f).coerceIn(0f, 1f)
        Column(Modifier.fillMaxWidth().height(rulerHeight), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("0m", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            Canvas(Modifier.weight(1f).fillMaxWidth()) {
                val top = 2.dp.toPx()
                val bottom = size.height - 2.dp.toPx()
                val trackWidth = 10.dp.toPx()
                val left = (size.width - trackWidth) / 2f
                val trackHeight = bottom - top
                drawRoundRect(
                    color = Color(0xD916202A),
                    topLeft = Offset(left, top),
                    size = Size(trackWidth, trackHeight),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )
                val fillTop = bottom - trackHeight * fraction
                if (fraction > 0f) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF20E3CF), Color(0xFF2488F3)),
                            startY = fillTop,
                            endY = bottom
                        ),
                        topLeft = Offset(left + 1.dp.toPx(), fillTop),
                        size = Size(trackWidth - 2.dp.toPx(), (bottom - fillTop).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(1.5.dp.toPx())
                    )
                }
                drawRoundRect(
                    color = Color(0xFFBBC9D5),
                    topLeft = Offset(left, top),
                    size = Size(trackWidth, trackHeight),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
                val pointerY = (bottom - trackHeight * fraction).coerceIn(top, bottom)
                val pointer = Path().apply {
                    moveTo(left - 1.dp.toPx(), pointerY)
                    lineTo(left - 8.dp.toPx(), pointerY - 5.dp.toPx())
                    lineTo(left - 8.dp.toPx(), pointerY + 5.dp.toPx())
                    close()
                }
                drawPath(pointer, Color(0xFFFF554D))
                drawPath(pointer, Color.White.copy(alpha = 0.75f), style = Stroke(width = 0.8.dp.toPx()))
            }
            Text("200m", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        }
    }
}

// KENWOOD専用。Directionsの道路行先名を交差点名として誤表示しない。
fun kenwoodTurnPlaceLabel(step: Step): String {
    if (step.type == "on ramp") return "高速入口"
    if (step.type == "off ramp") return "高速出口"

    val raw = step.label.trim().ifBlank { step.text.trim() }
    val cleaned = raw
        .replace(Regex("""を(?:大きく)?(?:斜め)?(?:左|右)方向です。?$"""), "")
        .replace(Regex("""を(?:直進|Uターン)方向です。?$"""), "")
        .replace(Regex("""(?:大きく)?(?:斜め)?(?:左|右|直進|Uターン)方向です。?$"""), "")
        .trim().trimEnd('。')

    // 指定された旧出口名は周辺文字列を含めて一切表示しない。
    if (cleaned.contains("東京湾岸アンダー出口")) {
        return if (step.intersectionArmCount == 4) "交差点" else ""
    }
    // 明示的に交差点名として返されたものだけを名前として採用する。
    if (cleaned.contains("交差点")) return cleaned
    // 道路の行先・出口名は交差点名ではないため表示しない。
    if (cleaned.endsWith("出口") || cleaned.contains("方面")) return ""
    return if (step.intersectionArmCount == 4) "交差点" else ""
}

@Composable
private fun KenwoodBigArrowPanel(
    distanceMeters: Int,
    modifierCode: String?,
    placeLabel: String?,
    panelWidth: androidx.compose.ui.unit.Dp,
    topOffset: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        // 左側ウィジェットと同じ横幅に収め、右側の地図領域へはみ出させない。
        val cardWidth = (panelWidth - 16.dp).coerceAtLeast(0.dp)
        // 参照カードの幅:高さ比を保ったまま左ウィジェット幅に合わせて縮小。
        val cardHeight = cardWidth * 0.61f
        val displayDistance = distanceMeters.coerceAtLeast(0)
        val orangeMode = distanceMeters.coerceAtLeast(0) <= 90
        Box(
            Modifier.align(Alignment.TopStart)
                .offset(x = 8.dp, y = topOffset)
                .width(cardWidth).height(cardHeight)
                .background(
                    Brush.verticalGradient(
                        if (orangeMode) listOf(Color(0xFF2B2B32), Color(0xFF101522))
                        else listOf(Color(0xFF063A9A), Color(0xFF07184E))
                    ),
                    RoundedCornerShape(3.dp)
                )
                .border(1.2.dp, Color(0xFF8199C4), RoundedCornerShape(3.dp))
                .padding(horizontal = 5.dp, vertical = 4.dp)
        ) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                KenwoodBigArrowIndicator(
                    modifierCode = modifierCode,
                    distanceMeters = distanceMeters,
                    modifier = Modifier.fillMaxWidth().weight(1f)
                )
                Row(
                    Modifier.fillMaxWidth().height(25.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0m", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            displayDistance.toString(),
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 28.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            "m", color = Color.White, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 1.dp, bottom = 3.dp)
                        )
                    }
                    Text("200m", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                }
                Text(
                    placeLabel.orEmpty(),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().height(20.dp)
                )
            }
        }
    }
}

@Composable
private fun KenwoodBigArrowIndicator(
    modifierCode: String?,
    distanceMeters: Int,
    modifier: Modifier = Modifier
) {
    Canvas(modifier) {
        val displayDistance = distanceMeters.coerceIn(0, 200)
        val orangeMode = distanceMeters.coerceAtLeast(0) <= 90
        val ovalLeft = size.width * 0.045f
        val ovalTop = size.height * 0.07f
        val ovalSize = Size(size.width * 0.91f, size.height * 0.84f)
        val ovalOffset = Offset(ovalLeft, ovalTop)
        val center = Offset(size.width * 0.50f, size.height * 0.49f)
        drawOval(
            brush = Brush.radialGradient(
                if (orangeMode) listOf(Color(0xFFFFB52E), Color(0xFFB85D12), Color(0xFF49270F))
                else listOf(Color(0xFF20BDEB), Color(0xFF0873C5), Color(0xFF062B76)),
                center = center,
                radius = size.width * 0.72f
            ),
            topLeft = ovalOffset,
            size = ovalSize
        )
        drawOval(
            color = if (orangeMode) Color(0xFFFFD47B).copy(alpha = 0.55f) else Color(0xFF61DFFF).copy(alpha = 0.52f),
            topLeft = ovalOffset,
            size = ovalSize,
            style = Stroke(width = 1.1.dp.toPx())
        )

        // 動画の分割ゲージをカードの外周近くまで広げ、線幅分の余白を残して欠けを防ぐ。
        // 200mを10m刻みの20区画に分け、表示距離とゲージの変化量を一致させる。
        val segmentCount = 200
        val sweepTotal = 280f
        val segmentStep = sweepTotal / segmentCount
        val litSegments = displayDistance.coerceIn(0, segmentCount)
        val segmentStroke = minOf(size.height * 0.12f, size.width * 0.034f).coerceAtLeast(3.dp.toPx())
        val gaugeInset = segmentStroke * 0.55f + 0.5.dp.toPx()
        val gaugeTopLeft = Offset(gaugeInset, gaugeInset)
        val gaugeSize = Size(
            (size.width - gaugeInset * 2f).coerceAtLeast(1f),
            (size.height - gaugeInset * 2f).coerceAtLeast(1f)
        )
        for (index in 0 until segmentCount) {
            val active = index < litSegments
            val color = when {
                !active && orangeMode -> Color(0xFF80502A).copy(alpha = 0.50f)
                !active -> Color(0xFF17385F).copy(alpha = 0.68f)
                orangeMode -> if (index < segmentCount / 2) Color(0xFFFFE064) else Color(0xFFFF982E)
                index < segmentCount / 2 -> Color(0xFF38F0D7)
                else -> Color(0xFF238FFF)
            }
            drawArc(
                color = color,
                startAngle = 130f + index * segmentStep,
                sweepAngle = segmentStep - 0.35f,
                useCenter = false,
                topLeft = gaugeTopLeft,
                size = gaugeSize,
                style = Stroke(width = segmentStroke)
            )
        }

        val code = modifierCode.orEmpty().lowercase()
        val linePath = Path()
        val headPath = Path()
        when {
            code.contains("uturn") -> {
                linePath.moveTo(size.width * 0.66f, size.height * 0.88f)
                linePath.lineTo(size.width * 0.66f, size.height * 0.48f)
                linePath.cubicTo(size.width * 0.66f, size.height * 0.18f,
                    size.width * 0.29f, size.height * 0.15f, size.width * 0.27f, size.height * 0.46f)
                headPath.moveTo(size.width * 0.27f, size.height * 0.17f)
                headPath.lineTo(size.width * 0.10f, size.height * 0.46f)
                headPath.lineTo(size.width * 0.45f, size.height * 0.46f)
                headPath.close()
            }
            code.contains("left") -> {
                linePath.moveTo(size.width * 0.68f, size.height * 0.88f)
                if (code.contains("slight")) {
                    linePath.lineTo(size.width * 0.68f, size.height * 0.61f)
                    linePath.lineTo(size.width * 0.40f, size.height * 0.34f)
                    headPath.moveTo(size.width * 0.16f, size.height * 0.28f)
                    headPath.lineTo(size.width * 0.45f, size.height * 0.19f)
                    headPath.lineTo(size.width * 0.38f, size.height * 0.51f)
                } else {
                    linePath.lineTo(size.width * 0.68f, size.height * 0.47f)
                    linePath.lineTo(size.width * 0.34f, size.height * 0.47f)
                    headPath.moveTo(size.width * 0.12f, size.height * 0.47f)
                    headPath.lineTo(size.width * 0.38f, size.height * 0.22f)
                    headPath.lineTo(size.width * 0.38f, size.height * 0.72f)
                }
                headPath.close()
            }
            code.contains("right") -> {
                linePath.moveTo(size.width * 0.32f, size.height * 0.88f)
                if (code.contains("slight")) {
                    linePath.lineTo(size.width * 0.32f, size.height * 0.61f)
                    linePath.lineTo(size.width * 0.60f, size.height * 0.34f)
                    headPath.moveTo(size.width * 0.84f, size.height * 0.28f)
                    headPath.lineTo(size.width * 0.55f, size.height * 0.19f)
                    headPath.lineTo(size.width * 0.62f, size.height * 0.51f)
                } else {
                    linePath.lineTo(size.width * 0.32f, size.height * 0.47f)
                    linePath.lineTo(size.width * 0.66f, size.height * 0.47f)
                    headPath.moveTo(size.width * 0.88f, size.height * 0.47f)
                    headPath.lineTo(size.width * 0.62f, size.height * 0.22f)
                    headPath.lineTo(size.width * 0.62f, size.height * 0.72f)
                }
                headPath.close()
            }
            else -> {
                linePath.moveTo(size.width * 0.50f, size.height * 0.88f)
                linePath.lineTo(size.width * 0.50f, size.height * 0.32f)
                headPath.moveTo(size.width * 0.25f, size.height * 0.44f)
                headPath.lineTo(size.width * 0.50f, size.height * 0.17f)
                headPath.lineTo(size.width * 0.75f, size.height * 0.44f)
                headPath.close()
            }
        }
        // 矢印はゲージの内側に余白を残すサイズへ縮小。
        val arrowStroke = minOf(size.width, size.height) * 0.082f
        val arrowStyle = Stroke(width = arrowStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        withTransform({
            scale(scaleX = 0.82f, scaleY = 0.82f, pivot = Offset(size.width * 0.5f, size.height * 0.51f))
        }) {
            drawPath(linePath, Color(0xFFB9D6F1).copy(alpha = 0.42f), style = Stroke(width = arrowStroke * 1.35f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(linePath, Color.White, style = arrowStyle)
            drawPath(headPath, Color.White)
            drawPath(headPath, Color(0xFFB9D6F1).copy(alpha = 0.38f), style = Stroke(width = 1.dp.toPx()))
        }
    }
}

@Composable
private fun KenwoodTurnArrow(
    modifierCode: String?,
    color: Color,
    outline: Color?,
    modifier: Modifier
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = minOf(w, h) * 0.16f
        val arrowPath = Path()
        val headPath = Path()
        val code = modifierCode.orEmpty().lowercase()
        when {
            code.contains("uturn") -> {
                arrowPath.moveTo(w * 0.78f, h * 0.94f)
                arrowPath.lineTo(w * 0.78f, h * 0.42f)
                arrowPath.cubicTo(w * 0.78f, h * 0.13f, w * 0.31f, h * 0.10f, w * 0.27f, h * 0.41f)
                headPath.moveTo(w * 0.27f, h * 0.12f)
                headPath.lineTo(w * 0.07f, h * 0.42f)
                headPath.lineTo(w * 0.46f, h * 0.42f)
            }
            code.contains("left") && code.contains("slight") -> {
                arrowPath.moveTo(w * 0.70f, h * 0.96f)
                arrowPath.lineTo(w * 0.70f, h * 0.70f)
                arrowPath.lineTo(w * 0.32f, h * 0.30f)
                headPath.moveTo(w * 0.05f, h * 0.30f)
                headPath.lineTo(w * 0.33f, h * 0.06f)
                headPath.lineTo(w * 0.55f, h * 0.48f)
            }
            code.contains("right") && code.contains("slight") -> {
                arrowPath.moveTo(w * 0.30f, h * 0.96f)
                arrowPath.lineTo(w * 0.30f, h * 0.70f)
                arrowPath.lineTo(w * 0.68f, h * 0.30f)
                headPath.moveTo(w * 0.95f, h * 0.30f)
                headPath.lineTo(w * 0.67f, h * 0.06f)
                headPath.lineTo(w * 0.45f, h * 0.48f)
            }
            code.contains("left") -> {
                arrowPath.moveTo(w * 0.76f, h * 0.96f)
                arrowPath.lineTo(w * 0.76f, h * 0.56f)
                arrowPath.lineTo(w * 0.38f, h * 0.56f)
                headPath.moveTo(w * 0.10f, h * 0.56f)
                headPath.lineTo(w * 0.40f, h * 0.25f)
                headPath.moveTo(w * 0.10f, h * 0.56f)
                headPath.lineTo(w * 0.40f, h * 0.87f)
            }
            code.contains("right") -> {
                arrowPath.moveTo(w * 0.24f, h * 0.96f)
                arrowPath.lineTo(w * 0.24f, h * 0.56f)
                arrowPath.lineTo(w * 0.62f, h * 0.56f)
                headPath.moveTo(w * 0.90f, h * 0.56f)
                headPath.lineTo(w * 0.60f, h * 0.25f)
                headPath.moveTo(w * 0.90f, h * 0.56f)
                headPath.lineTo(w * 0.60f, h * 0.87f)
            }
            else -> {
                arrowPath.moveTo(w * 0.50f, h * 0.96f)
                arrowPath.lineTo(w * 0.50f, h * 0.22f)
                headPath.moveTo(w * 0.18f, h * 0.48f)
                headPath.lineTo(w * 0.50f, h * 0.12f)
                headPath.lineTo(w * 0.82f, h * 0.48f)
            }
        }
        val strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
        val strokeJoin = androidx.compose.ui.graphics.StrokeJoin.Round
        if (outline != null) {
            val outlineStyle = Stroke(width = stroke + 3.dp.toPx(), cap = strokeCap, join = strokeJoin)
            drawPath(arrowPath, outline, style = outlineStyle)
            drawPath(headPath, outline, style = outlineStyle)
        }
        val innerStyle = Stroke(width = stroke, cap = strokeCap, join = strokeJoin)
        drawPath(arrowPath, color, style = innerStyle)
        drawPath(headPath, color, style = innerStyle)
    }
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
            Modifier.fillMaxWidth().height(46.dp).clickable { Sfx.play(Sfx.CLICK); onCompassClick() }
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
            Modifier.fillMaxWidth().height(82.dp).background(Color(0xE9275267))
                .border(2.dp, Color(0xFF55D9F0)).clickable(onClick = onMenuClick),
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
            .border(1.dp, Color(0xFF8B9AA8)).clickable { Sfx.play(Sfx.CLICK); onClick() },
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