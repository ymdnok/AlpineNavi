package com.example.alpinenavi

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.layout.ContentScale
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
    turnPlace: String?,
    turnDistance: String?,
    turnModifier: String?,
    weather: KenwoodWeatherForecast?,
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val leftWidth = maxWidth * 0.445f
        val availableHeightPx = with(LocalDensity.current) { maxHeight.toPx().coerceAtLeast(1f) }
        val bottomBarHeight = 40.dp
        val ratio = musicRatio.coerceIn(0.25f, 0.72f)
        Column(
            Modifier.align(Alignment.TopStart).width(leftWidth).fillMaxHeight()
                .padding(bottom = bottomBarHeight)
        ) {
            val upperRatio = 1f - ratio
            if (route != null) {
                Box(Modifier.weight(upperRatio).fillMaxWidth()) {
                    KenwoodTripWeatherWidget(
                        route = route,
                        arrivedVia = arrivedVia,
                        progressMeters = progressMeters,
                        now = now,
                        currentSpeedKmh = currentSpeedKmh,
                        speedLimitText = speedLimitText,
                        currentPosition = currentPosition,
                        headingDegrees = headingDegrees,
                        weather = weather
                    )
                }
            } else {
                Spacer(Modifier.weight(upperRatio).fillMaxWidth())
            }
            Box(
                Modifier.fillMaxWidth().height(16.dp)
                    .background(Color(0xA90B1822))
                    .pointerInput(ratio, availableHeightPx) {
                        detectVerticalDragGestures { change, dragAmount ->
                            change.consume()
                            val delta = dragAmount / availableHeightPx
                            onMusicRatioChange((ratio - delta).coerceIn(0.25f, 0.72f))
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("◆  ⇅  ◆", color = Color(0xFFD5E6EF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
    route: Route,
    arrivedVia: Int,
    progressMeters: Double,
    now: Long,
    currentSpeedKmh: Int,
    speedLimitText: String,
    currentPosition: Point?,
    headingDegrees: Double,
    weather: KenwoodWeatherForecast?
) {
    val remainingVias = route.vias.drop(arrivedVia.coerceAtLeast(0))
    val nextVia = remainingVias.firstOrNull()
    val viaLegIndex = arrivedVia.coerceAtLeast(0)
    val viaStartMeters = route.legMeters.take(viaLegIndex).sum()
    val viaLengthMeters = route.legMeters.getOrNull(viaLegIndex)
        ?: (route.meters - viaStartMeters).coerceAtLeast(0.0)
    val viaRemainMeters = (viaStartMeters + viaLengthMeters - progressMeters).coerceAtLeast(0.0)
    val viaLegSeconds = route.legSec.getOrNull(viaLegIndex) ?: 0.0
    val viaRemainSeconds = if (viaLengthMeters > 0.0) {
        viaLegSeconds * (viaRemainMeters / viaLengthMeters)
    } else 0.0
    val viaArrival = now + (viaRemainSeconds.coerceAtLeast(0.0) * 1000.0).toLong()

    val destinationRemainMeters = (route.meters - progressMeters).coerceAtLeast(0.0)
    val destinationRemainSeconds = if (route.meters > 0.0) {
        route.sec * destinationRemainMeters / route.meters
    } else 0.0
    val destinationArrival = now + (destinationRemainSeconds.coerceAtLeast(0.0) * 1000.0).toLong()
    val destinationWeather = weather?.nearest(destinationArrival)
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
        Row(
            Modifier.weight(0.64f).fillMaxHeight()
                .padding(start = 8.dp, end = 5.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (nextVia != null) {
                KenwoodEtaCard(
                    title = nextVia.second.ifBlank { "経由地" },
                    arrival = arrivalClock.format(Date(viaArrival)),
                    direction = kenwoodDirectionArrow(currentPosition, nextVia.first, headingDegrees),
                    flagCount = remainingVias.size.takeIf { it >= 2 },
                    isDestination = false,
                    highlight = Color(0xFFFFD15A),
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
            }
            KenwoodEtaCard(
                title = route.dest.ifBlank { "目的地" },
                arrival = arrivalClock.format(Date(destinationArrival)),
                direction = kenwoodDirectionArrow(currentPosition, route.pts.lastOrNull(), headingDegrees),
                flagCount = null,
                isDestination = true,
                highlight = Color(0xFF63D7FF),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
        Column(
            Modifier.weight(0.36f).fillMaxHeight()
                .background(Color(0x68101820))
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(currentSpeedKmh.toString(), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("km/h", color = Color(0xFFB5CAD7), fontSize = 9.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("制限速度", color = Color(0xFFB5CAD7), fontSize = 9.sp)
                    Text(speedLimitText.ifBlank { "--" }, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .background(Color(0x4F07131D), RoundedCornerShape(3.dp))
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "目的地  " + arrivalHour.format(Date(destinationArrival)) + "時",
                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(weatherIcon(destinationWeather?.weatherCode ?: -1), color = Color(0xFFFFD45C), fontSize = 24.sp)
                    Text(
                        destinationWeather?.let { it.temperatureC.toInt().toString() + "℃" } ?: "--℃",
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("☂", color = Color(0xFF9EDCFF), fontSize = 17.sp)
                    Text(
                        destinationWeather?.let { it.precipitationProbability.toString() + "%" } ?: "--%",
                        color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium
                    )
                }
                Column {
                    Text(monthDay.format(Date(destinationArrival)), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(weekday.format(Date(destinationArrival)), color = Color(0xFFB9CED9), fontSize = 11.sp)
                }
            }
        }
    }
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
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            place, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Column(Modifier.width(126.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(turnArrow(modifier), color = Color(0xFF259BFF), fontSize = 46.sp, fontWeight = FontWeight.Black, lineHeight = 46.sp)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(distanceValue, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(distanceUnit, color = Color.White, fontSize = 17.sp, modifier = Modifier.padding(start = 3.dp, bottom = 4.dp))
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
                .border(2.dp, Color(0xFF11A8C8)),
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