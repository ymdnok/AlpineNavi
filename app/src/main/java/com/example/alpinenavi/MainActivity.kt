package com.example.alpinenavi

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.log2
import kotlin.math.cos
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.location.Location
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.provider.Settings
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.PermissionRequest
import android.view.ViewGroup
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.bindgen.Value
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraChangedCallback
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.ImageHolder
import com.mapbox.maps.MapView
import com.mapbox.maps.Style
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.addLayerBelow
import com.mapbox.maps.extension.style.layers.generated.circleLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.generated.vectorSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.plugin.LocationPuck2D
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.addOnMoveListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.animation.easeTo
import com.mapbox.maps.plugin.scalebar.scalebar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.net.URL
import java.util.*

private val Navy = Color(0xFF1D2735)
private val Teal = Color(0xFF19D3B5)
private val Blue = Color(0xFF1E9BFF)

// 外部投影(大画面)では現在地マークだけを拡大する。スマートフォンは従来サイズを維持。
private fun navigationLocationPuck(ctx: Context, kenwoodProfile: Boolean): LocationPuck2D {
    val cfg = ctx.resources.configuration
    val projectedDisplay = cfg.smallestScreenWidthDp >= 600 || cfg.screenWidthDp >= 1000
    return LocationPuck2D(
        bearingImage = ImageHolder.from(
            if (kenwoodProfile) R.drawable.alpine_puck_no_ring else R.drawable.alpine_puck
        ),
        scaleExpression = if (projectedDisplay) "1.6" else null
    )
}

class MainActivity : ComponentActivity() {
    // Keeps the phone notification permission available for ALPICar's update-ready alerts.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installRouteCrashDiagnostics()
        // フルスクリーン表示: ステータスバー(と、あれば下のナビゲーションバー)を隠す
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.decorView.setOnApplyWindowInsetsListener { v, insets ->
            // 画面の端から指でスワイプして出したバーも、少し待つとまた自動で隠れるようにする
            v.postDelayed({
                WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
            }, 2000)
            v.onApplyWindowInsets(insets)
        }
        setContent {
            var ok by remember { mutableStateOf(false) }
            val req = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                ok = it[Manifest.permission.ACCESS_FINE_LOCATION] == true
            }
            LaunchedEffect(Unit) {
                val permissions = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    val prefs = getSharedPreferences("navi", MODE_PRIVATE)
                    if (!prefs.getBoolean("alpicar_notification_permission_asked", false)) {
                        prefs.edit().putBoolean("alpicar_notification_permission_asked", true).apply()
                        permissions += Manifest.permission.POST_NOTIFICATIONS
                    }
                }
                req.launch(permissions.toTypedArray())
            }
            if (ok) NaviScreen() else Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                Text("位置情報を許可してください", color = Color.White)
            }
        }
    }

    private fun installRouteCrashDiagnostics() {
        val prefs = getSharedPreferences("navi", Context.MODE_PRIVATE)
        // 起動時のクラッシュ通知・共有ダイアログは表示しない。
        // クラッシュ発生時の内部ログ記録は下の UncaughtExceptionHandler で継続する。
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val trace = java.io.StringWriter().also { writer ->
                error.printStackTrace(java.io.PrintWriter(writer))
            }.toString()
            val stage = prefs.getString("route_debug_stage", "不明") ?: "不明"
            val destination = prefs.getString("route_debug_destination", "不明") ?: "不明"
            prefs.edit().putString(
                "route_crash_report",
                "ALPINAV crash report\\n目的地: $destination\\n処理段階: $stage\\nThread: ${thread.name}\\n\\n$trace"
            ).commit()
            previousHandler?.uncaughtException(thread, error)
        }
    }
}


// Mapboxの読み込み失敗をLogcatへ記録する（地図が黒くなる原因の調査用）
private fun attachMapDebugLogging(m: MapView, onMessage: (String) -> Unit = {}) {
    m.mapboxMap.subscribeMapLoadingError { error ->
        val message = "ERROR type=${error.type} message=${error.message} source=${error.sourceId}"
        Log.e("MapboxDebug", message)
        onMessage(message)
    }
    m.mapboxMap.subscribeMapLoaded {
        Log.d("MapboxDebug", "Map loaded successfully")
        onMessage("Map loaded successfully")
    }
}

// 右パネル上部は案内方向の文章を付けず、交差点名・住所・道路名だけを表示する。
private fun turnPanelPlaceLabel(step: Step): String {
    val raw = step.label.trim().ifBlank { step.text.trim() }
    val placeOnly = raw
        .replace(Regex("""を(?:大きく)?(?:斜め)?(?:左|右)方向です。?$"""), "")
        .replace(Regex("""を(?:直進|Uターン)方向です。?$"""), "")
        .replace(Regex("""(?:大きく)?(?:斜め)?(?:左|右|直進|Uターン)方向です。?$"""), "")
        .trim()
        .trimEnd('。')
    return placeOnly.ifBlank { raw.trimEnd('。') }
}

private fun guideText(s: Step, remainingMeters: Double): String {
    if (s.type == "arrive") {
        val rounded = ((remainingMeters.coerceAtLeast(0.0) / 100.0).roundToInt() * 100).coerceAtLeast(100)
        return "${rounded}m先、目的地です。"
    }
    val dir = when (s.modifier) {
        "left" -> "左"; "right" -> "右"; "slight left" -> "斜め左"; "slight right" -> "斜め右"
        "sharp left" -> "大きく左"; "sharp right" -> "大きく右"; "uturn" -> "${sideOnly(s.modifier)}斜め後方"
        else -> ""
    }
    if (dir.isBlank()) return s.text
    val meters = remainingMeters.coerceAtLeast(0.0)
    val distanceText = if (meters >= 1000.0) {
        val km = meters / 1000.0
        if (km >= 10.0) "${km.toInt()}km" else "%.1fkm".format(km)
    } else "${((meters / 100.0).roundToInt() * 100).coerceAtLeast(100)}m"
    return "${distanceText}先${dir}方向です"
}

private fun countdownGuideText(s: Step, remaining: Int): String {
    val side = sideOnly(s.modifier)
    val named = s.label.trim().takeIf { it.isNotBlank() }
    val place = if (s.turnSignal) "信号" else "角"
    val target = if (remaining <= 1) {
        "この$place"
    } else {
        "${remaining}つ目の「${named ?: place}」"
    }
    val direction = when (s.modifier) {
        "left" -> "左です"
        "right" -> "右です"
        "slight left" -> "斜め左です"
        "slight right" -> "斜め右です"
        "sharp left" -> "大きく左です"
        "sharp right" -> "大きく右です"
        "uturn" -> "Uターンです。"
        else -> "${dirWord(s.modifier)}方向です"
    }
    return "${target}を${direction}"
}

private fun nextIntersectionGuideText(s: Step): String {
    val place = if (s.turnSignal) "信号" else "角"
    val direction = when (s.modifier) {
        "left" -> "左です"
        "right" -> "右です"
        "slight left" -> "斜め左です"
        "slight right" -> "斜め右です"
        "sharp left" -> "大きく左です"
        "sharp right" -> "大きく右です"
        "uturn" -> "Uターンです"
        else -> "${dirWord(s.modifier)}方向です"
    }
    return "次の${place}を${direction}"
}

private fun currentIntersectionGuideText(s: Step): String {
    val place = if (s.turnSignal) "信号" else "角"
    return "この${place}です"
}

private fun dirWord(m: String) = when (m) {
    "left" -> "左"; "right" -> "右"; "slight left" -> "やや左"; "slight right" -> "やや右"
    "sharp left" -> "大きく左"; "sharp right" -> "大きく右"; else -> ""
}

private fun sideOnly(m: String) = if (m.contains("left")) "左" else if (m.contains("right")) "右" else ""

private fun isTurn(s: Step): Boolean =
    s.type !in listOf("depart", "continue", "new name", "notification") && s.modifier != "straight"

private fun dist(a: Point, b: Point): Float {
    val r = FloatArray(1)
    Location.distanceBetween(a.latitude(), a.longitude(), b.latitude(), b.longitude(), r)
    return r[0]
}

private data class RouteProgressProjection(
    val segmentIndex: Int,
    val alongMeters: Double,
    val distanceMeters: Double
)

// Project the GPS point onto the actual route segment, rather than snapping it to a route vertex.
private fun projectRouteProgress(
    point: Point,
    route: Route,
    startSegment: Int,
    endSegment: Int,
    headingDegrees: Double
): RouteProgressProjection? {
    if (route.pts.size < 2) return null
    val lastSegment = route.pts.lastIndex - 1
    val first = startSegment.coerceIn(0, lastSegment)
    val last = endSegment.coerceIn(first, lastSegment)
    val pointLat = Math.toRadians(point.latitude())
    val metresPerLon = 111320.0 * kotlin.math.cos(pointLat)
    val metresPerLat = 111320.0
    var nearest: RouteProgressProjection? = null
    var nearestAligned: RouteProgressProjection? = null

    for (index in first..last) {
        val a = route.pts[index]
        val b = route.pts[index + 1]
        val ax = (a.longitude() - point.longitude()) * metresPerLon
        val ay = (a.latitude() - point.latitude()) * metresPerLat
        val bx = (b.longitude() - point.longitude()) * metresPerLon
        val by = (b.latitude() - point.latitude()) * metresPerLat
        val dx = bx - ax
        val dy = by - ay
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared < 0.0001) continue
        val fraction = ((-(ax * dx + ay * dy)) / lengthSquared).coerceIn(0.0, 1.0)
        val nearestX = ax + dx * fraction
        val nearestY = ay + dy * fraction
        val distance = kotlin.math.sqrt(nearestX * nearestX + nearestY * nearestY)
        val alongStart = route.cum.getOrElse(index) { 0.0 }
        val alongEnd = route.cum.getOrElse(index + 1) { alongStart + dist(a, b).toDouble() }
        val candidate = RouteProgressProjection(
            segmentIndex = index,
            alongMeters = alongStart + (alongEnd - alongStart).coerceAtLeast(0.0) * fraction,
            distanceMeters = distance
        )
        if (nearest == null || distance < nearest.distanceMeters) nearest = candidate
        if (headingDegrees >= 0.0 && angDiff(bearingDeg(a, b), headingDegrees) <= 100.0 &&
            (nearestAligned == null || distance < nearestAligned.distanceMeters)
        ) {
            nearestAligned = candidate
        }
    }
    return nearestAligned?.takeIf { it.distanceMeters <= 150.0 } ?: nearest
}

// 2点を結ぶ向き(度)。ルート区間の向きと、今の進行方向を見比べるのに使う
private fun bearingDeg(a: Point, b: Point): Double {
    val r = FloatArray(2)
    Location.distanceBetween(a.latitude(), a.longitude(), b.latitude(), b.longitude(), r)
    val y = Math.sin(Math.toRadians(b.longitude() - a.longitude())) * Math.cos(Math.toRadians(b.latitude()))
    val x = Math.cos(Math.toRadians(a.latitude())) * Math.sin(Math.toRadians(b.latitude())) -
        Math.sin(Math.toRadians(a.latitude())) * Math.cos(Math.toRadians(b.latitude())) * Math.cos(Math.toRadians(b.longitude() - a.longitude()))
    return (Math.toDegrees(atan2(y, x)) + 360) % 360
}

private fun angDiff(a: Double, b: Double): Double {
    val d = abs(a - b) % 360
    return if (d > 180) 360 - d else d
}

// 住所の文字列から「日本」と郵便番号(〒や3桁-4桁の数字)を取り除く
private fun formatRouteDuration(seconds: Double): String {
    val totalMinutes = (seconds / 60.0).roundToInt().coerceAtLeast(0)
    return if (totalMinutes >= 60) {
        "${totalMinutes / 60}時間${totalMinutes % 60}分"
    } else {
        "${totalMinutes}分"
    }
}

// かなキーボードの小書き・濁点・半濁点。変換できない場合は入力内容を変えない。
private fun applyKanaModifier(current: String, key: String): String {
    val last = current.lastOrNull() ?: return current
    val converted = when (key) {
        "小" -> when (last) {
            'あ' -> "ぁ"; 'い' -> "ぃ"; 'う' -> "ぅ"; 'え' -> "ぇ"; 'お' -> "ぉ"
            'や' -> "ゃ"; 'ゆ' -> "ゅ"; 'よ' -> "ょ"; 'つ' -> "っ"
            else -> null
        }
        "゛" -> when (last) {
            'か' -> "が"; 'き' -> "ぎ"; 'く' -> "ぐ"; 'け' -> "げ"; 'こ' -> "ご"
            'さ' -> "ざ"; 'し' -> "じ"; 'す' -> "ず"; 'せ' -> "ぜ"; 'そ' -> "ぞ"
            'た' -> "だ"; 'ち' -> "ぢ"; 'つ' -> "づ"; 'て' -> "で"; 'と' -> "ど"
            'は' -> "ば"; 'ひ' -> "び"; 'ふ' -> "ぶ"; 'へ' -> "べ"; 'ほ' -> "ぼ"
            else -> null
        }
        "゜" -> when (last) {
            'は' -> "ぱ"; 'ひ' -> "ぴ"; 'ふ' -> "ぷ"; 'へ' -> "ぺ"; 'ほ' -> "ぽ"
            else -> null
        }
        else -> null
    } ?: return current
    return current.dropLast(1) + converted
}

private fun activeMusicController(context: Context): MediaController? = runCatching {
    val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    manager.getActiveSessions(ComponentName(context, MusicListener::class.java))
        .sortedByDescending { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        .firstOrNull { !it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() }
}.getOrNull()

private fun cleanAddress(raw: String): String {
    var s = raw
    s = s.replace(Regex("〒?\\s*\\d{3}-?\\d{4}"), "")
    s = s.replace("日本", "")
    s = s.split(",", "、").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    return s.ifBlank { raw }
}

/** 下部バー用。都道府県と市区町村だけを表示し、町名・丁目・番地は表示しない。 */
private fun cleanCurrentLocationAddress(raw: String): String {
    val parts = raw.replace("日本", "")
        .split(",", "、", " ")
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.matches(Regex("〒?\\d{3}-?\\d{4}")) }
    val prefectureIndex = parts.indexOfFirst {
        it == "北海道" || it.endsWith("都") || it.endsWith("道") ||
            it.endsWith("府") || it.endsWith("県")
    }
    val municipality = parts.firstOrNull {
        it.endsWith("市") || it.endsWith("区") || it.endsWith("町") || it.endsWith("村")
    }
    if (prefectureIndex < 0) return municipality ?: cleanAddress(raw)
    val prefecture = parts[prefectureIndex]
    val resolvedMunicipality = parts.drop(prefectureIndex + 1).firstOrNull {
        it.endsWith("市") || it.endsWith("区") || it.endsWith("町") || it.endsWith("村")
    } ?: municipality
    return if (resolvedMunicipality != null) "$prefecture $resolvedMunicipality" else prefecture
}

private fun midpoint(a: Point, b: Point) =
    Point.fromLngLat((a.longitude() + b.longitude()) / 2, (a.latitude() + b.latitude()) / 2)

// 現在地マークの進行方向先端から目的地線を始めるため、進行方向へ数mだけ進めた座標を返す。
private fun pointAhead(origin: Point, bearingDegrees: Double, distanceMeters: Double): Point {
    val earthRadius = 6371000.0
    val angularDistance = distanceMeters / earthRadius
    val bearing = Math.toRadians(bearingDegrees)
    val lat1 = Math.toRadians(origin.latitude())
    val lon1 = Math.toRadians(origin.longitude())
    val lat2 = kotlin.math.asin(
        kotlin.math.sin(lat1) * kotlin.math.cos(angularDistance) +
            kotlin.math.cos(lat1) * kotlin.math.sin(angularDistance) * kotlin.math.cos(bearing)
    )
    val lon2 = lon1 + kotlin.math.atan2(
        kotlin.math.sin(bearing) * kotlin.math.sin(angularDistance) * kotlin.math.cos(lat1),
        kotlin.math.cos(angularDistance) - kotlin.math.sin(lat1) * kotlin.math.sin(lat2)
    )
    return Point.fromLngLat(Math.toDegrees(lon2), Math.toDegrees(lat2))
}

@Composable
private fun SearchMenuIcon(label: String, carHeadUnitDisplay: Boolean = false) {
    Canvas(Modifier.size(if (carHeadUnitDisplay) 38.dp else 32.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val stroke = 2.8.dp.toPx()
        when (label) {
            "検索" -> {
                drawCircle(Color.White, radius = size.minDimension * 0.27f,
                    center = Offset(cx - size.width * 0.08f, cy - size.height * 0.08f),
                    style = Stroke(width = stroke))
                drawLine(Color.White, Offset(cx + size.width * 0.12f, cy + size.height * 0.12f),
                    Offset(cx + size.width * 0.36f, cy + size.height * 0.36f), stroke, cap = StrokeCap.Round)
            }
            "履歴" -> {
                drawCircle(Color.White, radius = size.minDimension * 0.36f,
                    center = Offset(cx, cy), style = Stroke(width = stroke))
                drawLine(Color.White, Offset(cx, cy), Offset(cx, cy - size.height * 0.22f), stroke, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(cx, cy), Offset(cx + size.width * 0.20f, cy + size.height * 0.10f), stroke, cap = StrokeCap.Round)
            }
            "登録地点" -> {
                val pin = Path().apply {
                    moveTo(cx, size.height * 0.94f)
                    cubicTo(size.width * 0.38f, size.height * 0.63f, size.width * 0.17f, size.height * 0.48f, size.width * 0.17f, size.height * 0.34f)
                    cubicTo(size.width * 0.17f, size.height * 0.08f, size.width * 0.83f, size.height * 0.08f, size.width * 0.83f, size.height * 0.34f)
                    cubicTo(size.width * 0.83f, size.height * 0.48f, size.width * 0.62f, size.height * 0.63f, cx, size.height * 0.94f)
                    close()
                }
                drawPath(pin, Color.White)
                drawCircle(Color(0xFF1D2735), radius = size.minDimension * 0.105f,
                    center = Offset(cx, size.height * 0.34f))
            }
        }
    }
}

@Composable
fun NaviScreen(carProjection: Boolean = false, onMapReady: (() -> Unit)? = null, onCarAudioSection: ((String) -> Unit)? = null, allowActivityResults: Boolean = true) {
    val cfg = LocalConfiguration.current
    val base = LocalDensity.current
    // ATOTO等の9〜11インチ横長カーナビは、スマホより低いdp幅で報告される機種がある。
    // 16:9前後かつ十分な横幅・高さがある画面を車載ディスプレイとして判定する。
    // 20:9前後の一般的な横長スマートフォンはこの条件に入れず、従来表示を維持する。
    val displayAspect = cfg.screenWidthDp.toFloat() / cfg.screenHeightDp.coerceAtLeast(1)
    val carHeadUnitDisplay = cfg.screenWidthDp >= 640 &&
        cfg.screenHeightDp >= 360 && displayAspect in 1.62f..1.95f
    val largeDisplay = cfg.smallestScreenWidthDp >= 600 ||
        cfg.screenWidthDp >= 1000 || carHeadUnitDisplay
    val widthScale = cfg.screenWidthDp / 850f
    val heightScale = cfg.screenHeightDp / 400f
    val baseScale = kotlin.math.sqrt(widthScale * heightScale).coerceIn(0.85f, 1.65f)
    // 車載16:9画面は操作部・文字を少し大きくしつつ、地図領域を圧迫しすぎない倍率に制限。
    val k = when {
        carHeadUnitDisplay -> baseScale.coerceIn(1.08f, 1.32f)
        largeDisplay -> baseScale
        else -> 1f
    }
    CompositionLocalProvider(LocalDensity provides Density(base.density * k, base.fontScale)) {
        NaviScreenInner(carProjection = carProjection, onMapReady = onMapReady, onCarAudioSection = onCarAudioSection, allowActivityResults = allowActivityResults)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NaviScreenInner(carProjection: Boolean = false, onMapReady: (() -> Unit)? = null, onCarAudioSection: ((String) -> Unit)? = null, allowActivityResults: Boolean = true) {
    val displayConfig = LocalConfiguration.current
    val displayAspect = displayConfig.screenWidthDp.toFloat() / displayConfig.screenHeightDp.coerceAtLeast(1)
    val carHeadUnitDisplay = displayConfig.screenWidthDp >= 640 &&
        displayConfig.screenHeightDp >= 360 && displayAspect in 1.62f..1.95f
    val portraitDisplay = displayConfig.screenHeightDp > displayConfig.screenWidthDp
    val sideControlWidth = if (carHeadUnitDisplay) 92.dp else 80.dp
    val ctx = LocalContext.current
    val carPackageCountdownUi = ctx.packageName == "com.simoneluconi.betterauto"
    val token = remember { ctx.getString(R.string.mapbox_access_token) }
    val prefs = remember { ctx.getSharedPreferences("navi", Context.MODE_PRIVATE) }
    remember { Sfx.init(ctx) }
    val scope = rememberCoroutineScope()
    val filteredLocationProvider = remember(ctx) { FilteredLocationProvider(ctx) }
    val demoLocationProvider = remember { DemoLocationProvider() }
    var mv by remember { mutableStateOf<MapView?>(null) }
    var me by remember { mutableStateOf<Point?>(null) }
    var route by remember { mutableStateOf<Route?>(null) }
    var routeRequestGeneration by remember { mutableLongStateOf(0L) }
    var stepIdx by remember { mutableIntStateOf(0) }
    var follow by remember { mutableStateOf(true) }
    val currentFollow by rememberUpdatedState(follow)
    var mapBrowseMode by remember { mutableStateOf(false) }
    var mapBrowseMoving by remember { mutableStateOf(false) }
    var mapBrowseCenter by remember { mutableStateOf<Point?>(null) }
    var searchStartsNearby by remember { mutableStateOf(false) }
    var kenwoodMenuStartPage by remember { mutableIntStateOf(0) }
    // KENWOOD名称検索はALPINE検索パネルと独立した画面状態で管理する。
    var showKenwoodNameSearch by remember { mutableStateOf(false) }
    var kenwoodNamePage by remember { mutableStateOf("input") }
    var kenwoodNameQuery by remember { mutableStateOf("") }
    var kenwoodNameInputMode by remember { mutableStateOf("ひらがな") }
    var kenwoodNameFreeWordMode by remember { mutableStateOf(false) }
    var kenwoodNameSearchReady by remember { mutableStateOf(false) }
    var kenwoodNameBusy by remember { mutableStateOf(false) }
    var kenwoodNameMatchCount by remember { mutableIntStateOf(0) }
    var kenwoodNameResults by remember { mutableStateOf<List<DestinationCandidate>>(emptyList()) }
    var kenwoodNameSelected by remember { mutableStateOf<DestinationCandidate?>(null) }
    var kenwoodNameSelectedIndex by remember { mutableIntStateOf(0) }
    var kenwoodNameOrigin by remember { mutableStateOf<Point?>(null) }
    var kenwoodNameShowDetails by remember { mutableStateOf(false) }
    var kenwoodNameShowNearbyChooser by remember { mutableStateOf(false) }
    var mapBrowseTick by remember { mutableIntStateOf(0) }
    var showBrowseSaveDialog by remember { mutableStateOf(false) }
    var browseSavePoint by remember { mutableStateOf<Point?>(null) }
    var floatingNotice by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showFacilityList by remember { mutableStateOf(false) }
    var searchCandidates by remember { mutableStateOf<List<DestinationCandidate>>(emptyList()) }
    var nearbyPins by remember { mutableStateOf<List<DestinationCandidate>>(emptyList()) }
    var focusedNearbyPinKey by remember { mutableStateOf<String?>(null) }
    var searchingDestinations by remember { mutableStateOf(false) }
    var dismissedIdx by remember { mutableIntStateOf(-1) }
    var countdownPanelStartedStep by remember { mutableIntStateOf(-1) }
    var inTunnel by remember { mutableStateOf(false) }
    val spoken = remember { mutableSetOf<String>() }
    var minD by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    var lastFixMs by remember { mutableLongStateOf(0L) }
    var anchor by remember { mutableStateOf<Point?>(null) }
    var anchorMs by remember { mutableLongStateOf(0L) }
    var speedMps by remember { mutableFloatStateOf(0f) }
    var estimating by remember { mutableStateOf(false) }
    var myAlong by remember { mutableDoubleStateOf(0.0) }
    // GPS測位間隔のあいだを、最後のルート位置と速度で1m刻みに補間する。
    var gpsProgressAnchorMeters by remember { mutableDoubleStateOf(0.0) }
    var gpsProgressAnchorMs by remember { mutableLongStateOf(0L) }
    var routeIdx by remember { mutableIntStateOf(0) }
    var offSince by remember { mutableLongStateOf(0L) }
    var heading by remember { mutableDoubleStateOf(-1.0) }
    var turningUntil by remember { mutableLongStateOf(0L) }
    var showLm by remember { mutableStateOf(false) }
    var arrivedVia by remember { mutableIntStateOf(0) }
    var showDest by remember { mutableStateOf(false) }
    var pendingVias by remember { mutableStateOf<List<Pair<Point, String>>>(emptyList()) }
    var camTick by remember { mutableIntStateOf(0) }
    var mapStyleTick by remember { mutableIntStateOf(0) }
    var trafficOverlayVisible by remember {
        mutableStateOf(prefs.getBoolean("traffic_overlay_visible", true))
    }
    var mapOrientationMode by remember { mutableIntStateOf(0) } // 0:2D進行方向 1:3D進行方向 2:2D北向き
    var hwPage by remember { mutableIntStateOf(0) }
    var mapHighwayFacilities by remember { mutableStateOf<List<HighwayFacility>>(emptyList()) }
    var highwayFacilityLookup by remember { mutableStateOf<HighwayFacilityLookup?>(null) }
    var highwayFacilityLoading by remember { mutableStateOf(false) }
    var selectedHighwayFacilityIndex by remember { mutableIntStateOf(0) }
    var navBarPattern by remember { mutableIntStateOf(0) }
    var mapDisplayMode by remember { mutableStateOf("map") }
    var showDisplayPicker by remember { mutableStateOf(false) }
        val landmarks = remember { mutableMapOf<Int, Pair<String, Point>>() }
    val lmAsked = remember { mutableSetOf<Int>() }
    var lmSet by remember { mutableStateOf(loadLm(prefs)) }
    var nowPlaying by remember { mutableStateOf("") }
    var musicIsPlaying by remember { mutableStateOf(false) }
    var musicLastConfirmedPlayingAt by remember { mutableStateOf(0L) }
    var currentAddress by remember { mutableStateOf(prefs.getString("reverse_geocode_address", "") ?: "") }
    var currentRoadName by remember { mutableStateOf(prefs.getString("reverse_geocode_road", "") ?: "") }
    var showSongOnBar by remember { mutableStateOf(false) }
    var showClock by remember { mutableStateOf(true) }
    var dayMode by remember { mutableStateOf(prefs.getString("daynight", "auto") ?: "auto") }
    // 初回の地図スタイル読込より先に現在時刻から夜判定を初期化する。
    var autoNight by remember {
        mutableStateOf(isNightNow(me?.latitude() ?: 35.68, me?.longitude() ?: 139.77))
    }
    // トンネル内は昼モードでも夜配色へ切り替える。夜モードは夜配色のまま維持。
    val baseNight = when (dayMode) { "day" -> false; "night" -> true; else -> autoNight }
    val isNight = baseNight || inTunnel
    var showSettings by remember { mutableStateOf(false) }
    var showGuidanceSettings by remember { mutableStateOf(false) }
    var showIcSettings by remember { mutableStateOf(false) }
    var icPattern by remember { mutableIntStateOf(1) }
    var icPage by remember { mutableIntStateOf(0) }
    var selectedEntryIc by remember { mutableStateOf<HighwayFacility?>(null) }
    var selectedExitIc by remember { mutableStateOf<HighwayFacility?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    BackHandler(enabled = showKenwoodNameSearch) {
        when (kenwoodNamePage) {
            "pin_actions" -> kenwoodNamePage = "map"
            "map" -> kenwoodNamePage = "results"
            "results" -> kenwoodNamePage = "input"
            else -> {
                showKenwoodNameSearch = false
                kenwoodMenuStartPage = 2
                showMenu = true
            }
        }
    }
    var showRouteOptions by remember { mutableStateOf(false) }
    var icRoutePreview by remember { mutableStateOf(false) }
    var routeOptionsLoading by remember { mutableStateOf(false) }
    var routeOptions by remember { mutableStateOf<List<Route>>(emptyList()) }
    var selectedRoute by remember { mutableStateOf<Route?>(null) }
    var verifiedEntranceIcName by remember { mutableStateOf<String?>(null) }
    var routeOptionsFromBrowse by remember { mutableStateOf(false) }
    var voiceOn by remember { mutableStateOf(prefs.getBoolean("voice", true)) }
    var roadWarningSnapshot by remember { mutableStateOf(RoadWarningSnapshot.EMPTY) }
    var roadWarningDisplays by remember { mutableStateOf<List<RoadWarningDisplay>>(emptyList()) }
    var roadDirectionSign by remember { mutableStateOf<RoadDirectionSign?>(null) }
    var roadWarningRoadId by remember { mutableStateOf<String?>(null) }
    var roadWarningRoadIdMatchedAtMs by remember { mutableStateOf(0L) }
    val roadWarningSpokenAt = remember { mutableMapOf<String, Long>() }
    val latestRoadWarningPosition by rememberUpdatedState(me)

    LaunchedEffect(Unit) {
        var lastLoadedLatitude = Double.NaN
        var lastLoadedLongitude = Double.NaN
        var lastAttemptAt = 0L
        while (true) {
            val position = latestRoadWarningPosition
            val nowMs = System.currentTimeMillis()
            if (position != null) {
                val movedMeters = if (lastLoadedLatitude.isNaN()) Double.MAX_VALUE else {
                    val result = FloatArray(1)
                    android.location.Location.distanceBetween(
                        lastLoadedLatitude, lastLoadedLongitude,
                        position.latitude(), position.longitude(), result
                    )
                    result[0].toDouble()
                }
                if ((movedMeters >= 300.0 && nowMs - lastAttemptAt >= 12_000L) ||
                    nowMs - lastAttemptAt >= 45_000L
                ) {
                    lastAttemptAt = nowMs
                    try {
                        roadWarningSnapshot = RoadWarningSigns.load(position.latitude(), position.longitude())
                        lastLoadedLatitude = position.latitude()
                        lastLoadedLongitude = position.longitude()
                    } catch (error: Exception) {
                        android.util.Log.w("RoadWarningSigns", "標識データの更新に失敗しました", error)
                    }
                }
            }
            delay(4_000L)
        }
    }

    LaunchedEffect(me, heading, roadWarningSnapshot) {
        val position = me
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        val previousRoadId = roadWarningRoadId.takeIf {
            it != null && nowElapsed - roadWarningRoadIdMatchedAtMs <= 20_000L
        }
        if (position == null || heading < 0.0) {
            roadWarningDisplays = emptyList()
            roadDirectionSign = null
            if (previousRoadId == null) {
                roadWarningRoadId = null
                roadWarningRoadIdMatchedAtMs = 0L
            }
        } else {
            val evaluated = RoadWarningSigns.evaluate(
                roadWarningSnapshot,
                position.latitude(),
                position.longitude(),
                heading,
                previousRoadId
            )
            // Preserve the previous road briefly across GPS/compass dropouts, but
            // never treat a stale road ID from a past stop/trip as a new turn-in.
            if (evaluated.currentRoadId != null) {
                roadWarningRoadId = evaluated.currentRoadId
                roadWarningRoadIdMatchedAtMs = nowElapsed
            } else if (previousRoadId == null) {
                roadWarningRoadId = null
                roadWarningRoadIdMatchedAtMs = 0L
            }
            roadWarningDisplays = evaluated.visible
            roadDirectionSign = evaluated.directionSign
        }
    }
    var navigationVolume by remember { mutableFloatStateOf(prefs.getFloat("navigation_volume", 0.85f)) }
    var effectsVolume by remember { mutableFloatStateOf(prefs.getFloat("effects_volume", 0.75f)) }
    var effectSoundProfile by remember {
        mutableStateOf(
            prefs.getString("effect_sound_profile", "ALPINE")
                ?.takeIf { it == "ALPINE" || it == "KENWOOD" } ?: "ALPINE"
        )
    }
    SideEffect {
        Sfx.setVolume(effectsVolume)
        Sfx.setProfile(effectSoundProfile)
    }
    // ALPICarの実機表示とスマホ上の車載プレビューの両方で、KENWOODは通常ナビUIを完全に差し替える。
    // 物理ディスプレイのLocalConfigurationがスマホ寸法でもcarProjectionなら車載画面として扱う。
    val kenwoodSystemActive = (carProjection || carHeadUnitDisplay) && effectSoundProfile == "KENWOOD"
    val useKenwoodMapUi = kenwoodSystemActive &&
        !showRouteOptions && !showSearch && !showMenu && !mapBrowseMode && !mapBrowseMoving
    // KENWOODモード中は、名称検索・候補地図・ルート確認など全ての画面でALPINE地図コントロールを表示しない。
    // kenwoodSystemActiveは車載/投影時だけtrueのため、スマホ通常版には影響しない。
    val showAlpineMapControls = !kenwoodSystemActive
    // 名称検索から候補地図/ピン操作へ進んだ間は、通常のKENWOOD画面UIを隠す。
    val kenwoodDestinationMapMode = kenwoodSystemActive && showKenwoodNameSearch &&
        (kenwoodNamePage == "map" || kenwoodNamePage == "pin_actions")
    var kenwoodWidgetsVisible by remember { mutableStateOf(true) }
    val kenwoodWidgetProgress by animateFloatAsState(
        targetValue = if (kenwoodWidgetsVisible) 1f else 0f,
        animationSpec = tween(420),
        label = "kenwoodWidgetMapSync"
    )
    // Demo loop captures the helper function; read the latest animated widget progress from inside it.
    val currentKenwoodWidgetProgress = rememberUpdatedState(kenwoodWidgetProgress)
    // MapView listeners and the demo coroutine outlive recompositions; always read the latest KENWOOD map layout.
    val currentKenwoodMapLayout = rememberUpdatedState(useKenwoodMapUi && !portraitDisplay)
    var musicTitle by remember { mutableStateOf("") }
    var musicArtist by remember { mutableStateOf("") }
    var musicAlbum by remember { mutableStateOf("") }
    var musicArtwork by remember { mutableStateOf<Bitmap?>(null) }
    var kenwoodMusicRatio by remember { mutableFloatStateOf(0.48f) }
    var kenwoodAudioPermission by remember {
        mutableStateOf(ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var kenwoodAudioPermissionAsked by remember {
        mutableStateOf(prefs.getBoolean("kenwood_fft_permission_asked", false))
    }
    // Presentation has no ActivityResultRegistryOwner. Only register this launcher
    // on real Activity-backed surfaces (phone app / phone preview).
    val kenwoodAudioPermissionLauncher = if (allowActivityResults) {
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted -> kenwoodAudioPermission = granted }
    } else null
    val kenwoodSpectrum by KenwoodSpectrum.levels.collectAsState()
    // Only the projected-display NaviScreen observes this signal. The phone-side
    // NaviScreen is composed in the same process and must not overwrite the
    // projected screen's return destination through a process-global callback.
    val audioMenuReturnRequest =
        if (carProjection) CarAudioPanelBridge.audioMenuReturnRequest else 0
    var handledAudioMenuReturnRequest by remember(carProjection) {
        mutableIntStateOf(audioMenuReturnRequest)
    }
    LaunchedEffect(audioMenuReturnRequest) {
        if (carProjection && audioMenuReturnRequest != handledAudioMenuReturnRequest) {
            handledAudioMenuReturnRequest = audioMenuReturnRequest
            showMenu = true
            showSearch = false
        }
    }
    val entranceIcTarget = routeOptions.firstOrNull { it.kind == selectedRoute?.kind }
        ?: routeOptions.firstOrNull { it.kind == "推奨" }
        ?: routeOptions.firstOrNull()
    LaunchedEffect(showRouteOptions, entranceIcTarget) {
        verifiedEntranceIcName = null
        if (showRouteOptions && entranceIcTarget != null &&
            entranceIcTarget.steps.any { it.highway || it.type == "on ramp" || it.type == "off ramp" }
        ) {
            val target = entranceIcTarget
            val resolvedName = withContext(Dispatchers.Default) {
                findVerifiedEntranceIc(ctx, target)
            }
            // 検索中にルート候補が差し替わっていない場合だけ結果を反映する。
            val stillSelected = routeOptions.firstOrNull { it.kind == selectedRoute?.kind }
                ?: routeOptions.firstOrNull { it.kind == "推奨" }
                ?: routeOptions.firstOrNull()
            if (showRouteOptions && stillSelected == target) {
                verifiedEntranceIcName = resolvedName
            }
        }
    }
    var startAnnouncementPending by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastReroute by remember { mutableLongStateOf(0L) }
    var demoMode by remember { mutableStateOf(false) }
    val currentDemoMode by rememberUpdatedState(demoMode)
    val currentDemoStepIndex = rememberUpdatedState(stepIdx)
    val demoModeState = rememberUpdatedState(demoMode)
    val currentKenwoodUiMode = rememberUpdatedState(useKenwoodMapUi && kenwoodWidgetsVisible)
    val clock = remember { SimpleDateFormat("H:mm", Locale.JAPAN) }

    val attrs = remember {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
    val am = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val focus = remember {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
    }
    val tts = remember {
        TextToSpeech(ctx) { }.also { t ->
            t.language = Locale.JAPAN
            t.setAudioAttributes(attrs)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    am.abandonAudioFocusRequest(focus)
                    if (id == "route_start") startAnnouncementPending = false
                }
                override fun onError(id: String?) {
                    am.abandonAudioFocusRequest(focus)
                    if (id == "route_start") startAnnouncementPending = false
                }
            })
        }
    }
    fun say(text: String, id: String) {
        if (!voiceOn || (startAnnouncementPending && id != "route_start")) return
        am.requestAudioFocus(focus)
        val speech = text.replace("角", "かど")
        // The pre-guidance sound follows the navigation-volume slider, not effects volume.
        val guideVolume = navigationVolume.coerceIn(0f, 1f)
        val guideSoundVolume = if (Sfx.isKenwood) {
            (guideVolume * 1.45f).coerceAtMost(1f)
        } else guideVolume
        val mp = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(attrs)
                val guideSoundRes = if (Sfx.isKenwood) R.raw.snd_guide_kenwood else R.raw.snd_guide
                val afd = ctx.resources.openRawResourceFd(guideSoundRes)
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                prepare()
            }
        }.getOrNull()
        if (mp == null) {
            tts.speak(speech, TextToSpeech.QUEUE_FLUSH, Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, guideVolume)
            }, id)
        } else {
            mp.setVolume(guideSoundVolume, guideSoundVolume)
            mp.setOnCompletionListener { it.release(); tts.speak(speech, TextToSpeech.QUEUE_FLUSH, Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, guideVolume)
            }, id) }
            mp.start()
        }
    }

    fun announceRouteStart(r: Route) {
        if (!voiceOn) { startAnnouncementPending = false; return }
        val arrival = SimpleDateFormat("a hh時mm分", Locale.JAPAN)
            .format(Date(System.currentTimeMillis() + (r.sec * 1000.0).toLong()))
        startAnnouncementPending = true
        say("ルート案内を開始します。目的地への到着予想時刻は${arrival}です。", "route_start")
    }

    fun sayRoadWarning(text: String, id: String) {
        if (!voiceOn) return
        // Road-sign speech is media audio: it must follow media volume and remain audible in silent mode.
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        am.requestAudioFocus(focus)
        tts.speak(text, TextToSpeech.QUEUE_ADD, Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, navigationVolume.coerceIn(0f, 1f))
        }, id)
    }

    // 時計・到着予定時刻・住所キャッシュ判定は10秒単位で十分。毎秒の画面全体再描画を避ける。
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(10_000) } }
    LaunchedEffect(Unit) {
        while (true) {
            val controller = if (carHeadUnitDisplay) {
                activeMusicController(ctx)
            } else {
                runCatching {
                    val manager = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                    manager.getActiveSessions(ComponentName(ctx, MusicListener::class.java))
                        .firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                }.getOrNull()
            }
            val metadata = controller?.metadata
            val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
            musicTitle = title
            musicArtist = artist
            musicAlbum = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
            musicArtwork = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            nowPlaying = if (title.isBlank()) "" else if (artist.isBlank()) title else "$title - $artist"
            if (carHeadUnitDisplay) {
                val playbackState = controller?.playbackState?.state
                val nowElapsed = android.os.SystemClock.elapsedRealtime()
                when (playbackState) {
                    PlaybackState.STATE_PLAYING -> {
                        musicLastConfirmedPlayingAt = nowElapsed
                        musicIsPlaying = true
                    }
                    PlaybackState.STATE_BUFFERING,
                    PlaybackState.STATE_CONNECTING,
                    null -> {
                        // Some car head units briefly drop/replace the MediaSession while a track
                        // changes or a player buffers. Keep the spectrum alive during that gap.
                        musicIsPlaying = isWithinKenwoodPlaybackGracePeriod(
                            musicLastConfirmedPlayingAt, nowElapsed
                        )
                    }
                    else -> musicIsPlaying = false
                }
            }
            delay(if (carHeadUnitDisplay) 2_000 else 10_000)
        }
    }
    LaunchedEffect(useKenwoodMapUi, musicIsPlaying, kenwoodAudioPermission) {
        if (useKenwoodMapUi && musicIsPlaying && !kenwoodAudioPermission &&
            !kenwoodAudioPermissionAsked && kenwoodAudioPermissionLauncher != null
        ) {
            kenwoodAudioPermissionAsked = true
            prefs.edit().putBoolean("kenwood_fft_permission_asked", true).apply()
            kenwoodAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    LaunchedEffect(useKenwoodMapUi, musicIsPlaying, kenwoodAudioPermission) {
        when {
            !useKenwoodMapUi -> KenwoodSpectrum.stop()
            musicIsPlaying -> KenwoodSpectrum.start(allowOutputMixCapture = kenwoodAudioPermission)
            else -> {
                // Ignore short MediaSession transitions. A real pause still clears the bars
                // after a short grace period; changing away from KENWOOD stops immediately.
                delay(3_000L)
                if (useKenwoodMapUi && !musicIsPlaying) KenwoodSpectrum.stop()
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { KenwoodSpectrum.stop() }
    }
    LaunchedEffect(
        me?.latitude()?.let { (it * 100.0).toInt() },
        me?.longitude()?.let { (it * 100.0).toInt() },
        now / 60000
    ) {
        autoNight = isNightNow(me?.latitude() ?: 35.68, me?.longitude() ?: 139.77)
    }
    LaunchedEffect(now / 10000) {
        me?.let { p ->
            // 住所APIの結果は端末内に最大3時間保存し、同じ場所での再起動・再取得を抑制する。
            // 250m以内では同じ住所キャッシュを利用し、移動中も10秒ごとの連続API呼び出しを防ぐ。
            val cachedAddress = prefs.getString("reverse_geocode_address", null)
            val cachedAt = prefs.getLong("reverse_geocode_at", 0L)
            val cachedLat = prefs.getFloat("reverse_geocode_lat", Float.NaN).toDouble()
            val cachedLon = prefs.getFloat("reverse_geocode_lon", Float.NaN).toDouble()
            val cacheAge = System.currentTimeMillis() - cachedAt
            val cacheDistance = if (cachedLat.isFinite() && cachedLon.isFinite()) {
                val result = FloatArray(1)
                Location.distanceBetween(cachedLat, cachedLon, p.latitude(), p.longitude(), result)
                result[0]
            } else Float.MAX_VALUE
            val addressCacheVersion = prefs.getInt("reverse_geocode_address_version", 0)
            if (!cachedAddress.isNullOrBlank() && addressCacheVersion == 2 &&
                cacheAge in 0..(3L * 60L * 60L * 1000L) && cacheDistance <= 250f) {
                currentAddress = cleanCurrentLocationAddress(cachedAddress)
                currentRoadName = prefs.getString("reverse_geocode_road", "") ?: ""
            } else {
                val raw = runSuspendCatching { reverseGeocode(p, token) }.getOrNull()
                if (raw != null) {
                    val cleaned = cleanCurrentLocationAddress(raw)
                    currentAddress = cleaned
                    val road = runSuspendCatching { reverseGeocodeRoadName(p, token) }.getOrNull().orEmpty()
                    currentRoadName = road
                    prefs.edit()
                        .putString("reverse_geocode_address", cleaned)
                        .putInt("reverse_geocode_address_version", 2)
                        .putString("reverse_geocode_road", road)
                        .putLong("reverse_geocode_at", System.currentTimeMillis())
                        .putFloat("reverse_geocode_lat", p.latitude().toFloat())
                        .putFloat("reverse_geocode_lon", p.longitude().toFloat())
                        .apply()
                }
            }
        }
    }
    // テーマ・ランドマーク設定の変更ではスタイル全体を再読込せず、読み込み済みStyleだけを更新する。
    // loadStyle()を再度呼ぶと地図タイルやラベルの再読み込みが発生するため、初回生成時だけに限定する。
    LaunchedEffect(isNight, lmSet, effectSoundProfile, mapStyleTick) {
        val kenwoodProfile = effectSoundProfile == "KENWOOD"
        // KENWOOD中はWikimedia Commons由来のブランドロゴを使わず、Mapbox純正Makiへ戻す。
        commonsBrandLogosEnabled = !kenwoodProfile
        mv?.mapboxMap?.style?.let { style ->
            if (kenwoodProfile) {
                colorizeKenwoodDynamic(style, isNight)
                applyBrandIconExpression(style)
            } else {
                colorize(style, isNight)
                BRAND_LOGOS.forEach { logo -> mv?.let { loadBrandLogo(it, logo) } }
            }
            // KENWOODではカテゴリ設定でMapbox POIを間引かず、Mapbox標準のランドマークを残す。
            labelsAndLandmarks(style, if (kenwoodProfile || lmSet.size == LM.size) null else lmSet)
        }
    }
    LaunchedEffect(trafficOverlayVisible, mapStyleTick) {
        mv?.mapboxMap?.style?.let { style ->
            setYahooStyleTrafficOverlayVisible(style, trafficOverlayVisible)
        }
    }
    // 案内ルートはKENWOOD選択時だけ一般道・高速道路を別色で描画する。
    LaunchedEffect(route, mapStyleTick, effectSoundProfile) {
        mv?.mapboxMap?.style?.let { style ->
            updateKenwoodRouteLayers(style, route, effectSoundProfile == "KENWOOD")
        }
    }
    LaunchedEffect(nearbyPins) { mv?.mapboxMap?.style?.getSourceAs<GeoJsonSource>("nearby-poi")?.featureCollection(FeatureCollection.fromFeatures(nearbyPins.map { Feature.fromGeometry(it.point) })) }
    // ALPINE風に現在地を画面中央より下へ置き、進行方向の地図を広く見せる。
    // カウントダウンパネルの案内中心位置にも同じ値を使用し、地図の現在地マークと縦位置を揃える。
    fun navigationMapPadding(view: MapView, rightInset: Double = 0.0): EdgeInsets {
        // KENWOOD画面では左側ウィジェットの幅を避け、地図の視覚中心を右側エリアの中央へ移す。
        val kenwoodMapLayout = currentKenwoodMapLayout.value
        val kenwoodLeftInset = if (kenwoodMapLayout) {
            view.width.toDouble() * 0.445 * currentKenwoodWidgetProgress.value.coerceIn(0f, 1f)
        } else 0.0
        // The vertical KENWOOD controls cover 84dp on the right; center the puck in the actually visible map area,
        // not in the underlying full-width MapView (left widget and right control rail are both excluded).
        val kenwoodRightInset = if (kenwoodMapLayout) {
            84.0 * view.context.resources.displayMetrics.density
        } else 0.0
        return EdgeInsets(
            view.height.toDouble() * NAVIGATION_MAP_TOP_PADDING_FRACTION,
            kenwoodLeftInset,
            0.0,
            maxOf(rightInset, kenwoodRightInset)
        )
    }
    // KENWOODの左ウィジェットのスライドと、Mapboxの現在地表示位置を同じ進捗値で同期させる。
    // 16msごとのComposeアニメーション進捗に合わせて左右余白を更新することで、地図だけ遅れて動くのを防ぐ。
    LaunchedEffect(useKenwoodMapUi, kenwoodWidgetProgress, mv, me) {
        val view = mv
        val position = me
        if (useKenwoodMapUi && view != null && position != null && view.width > 0 && view.height > 0) {
            view.mapboxMap.setCamera(
                CameraOptions.Builder().center(position).padding(navigationMapPadding(view)).build()
            )
            camTick++
        }
    }
    // 施設リスト表示中は左側地図の100dpが地上610mになる縮尺に固定する。
    var wasAuxiliaryScreenOpen by remember { mutableStateOf(false) }
    // AndroidViewの位置更新リスナーは生成時の値を捕捉するため、最新の表示状態を参照する。
    val facilityListVisible = rememberUpdatedState(showFacilityList)
    val auxiliaryScreenOpen = showSearch || showMenu || showSettings || showGuidanceSettings || showIcSettings || showLm ||
        showRouteOptions || showDest
    // 検索・施設画面を離れて地図へ戻る全経路で、施設用の十字と閲覧状態を同時に解除する。
    fun clearFacilityMapBrowseState() {
        showFacilityList = false
        nearbyPins = emptyList()
        mapBrowseMode = false
        mapBrowseMoving = false
        mapBrowseCenter = null
        follow = true
        val view = mv
        val position = me
        if (view != null && position != null) {
            val lat = Math.toRadians(position.latitude())
            val density = ctx.resources.displayMetrics.density.toDouble()
            val zoom = kotlin.math.ln((40075016.686 * kotlin.math.cos(lat) * (100.0 * density)) /
                (512.0 * 210.0)) / kotlin.math.ln(2.0)
            view.mapboxMap.setCamera(CameraOptions.Builder().center(position)
                .zoom(zoom.coerceIn(1.0, 22.0))
                .padding(navigationMapPadding(view)).build())
            camTick++
        }
    }
    LaunchedEffect(useKenwoodMapUi, me, mv) {
        val view = mv
        val position = me
        if (useKenwoodMapUi && view != null && position != null) {
            view.mapboxMap.setCamera(
                CameraOptions.Builder().center(position).padding(navigationMapPadding(view)).build()
            )
            camTick++
        }
    }
    LaunchedEffect(auxiliaryScreenOpen, me, mv) {
        if (auxiliaryScreenOpen) {
            wasAuxiliaryScreenOpen = true
        } else if (wasAuxiliaryScreenOpen) {
            wasAuxiliaryScreenOpen = false
            // 補助画面から自動で地図へ戻る場合も十字を残さない。
            clearFacilityMapBrowseState()
        }
    }
    LaunchedEffect(showFacilityList, mv) {
        val view = mv ?: return@LaunchedEffect
        val map = view.mapboxMap
        if (showFacilityList) {
            // 施設リストが右半分を覆うので、右余白を確保して左半分の中心へ合わせる。
            val lat = Math.toRadians(map.cameraState.center.latitude())
            val density = ctx.resources.displayMetrics.density.toDouble()
            val zoom = kotlin.math.ln((40075016.686 * kotlin.math.cos(lat) * (100.0 * density)) / (512.0 * 610.0)) / kotlin.math.ln(2.0)
            val rightInset = if (portraitDisplay) 0.0 else view.width.toDouble() * 0.5
            map.setCamera(CameraOptions.Builder().padding(navigationMapPadding(view, rightInset))
                .zoom(zoom.coerceIn(1.0, 22.0)).build())
        } else {
            map.setCamera(CameraOptions.Builder().padding(navigationMapPadding(view)).build())
        }
        camTick++
    }
    // MapboxのStyle読み込みが検索APIより遅れた場合も、読み込み完了後に候補線を必ず反映する。
    LaunchedEffect(showRouteOptions, routeOptions, selectedRoute, icRoutePreview, mapStyleTick) {
        val m = mv ?: return@LaunchedEffect
        val st = m.mapboxMap.style ?: return@LaunchedEffect
        val recR = routeOptions.firstOrNull { it.kind == "推奨" }
        val genR = routeOptions.firstOrNull { it.kind == "一般道" } ?: recR
        if (showRouteOptions) {
            prefs.edit().putString("route_debug_stage", "地図プレビュー描画中").commit()
        }
        // ルート選択画面は表示専用の間引き座標を使う。
        // 長距離ルートの全座標を複数のGeoJSONソースへ複製すると、
        // Mapboxのネイティブ側メモリ・描画負荷が急増してクラッシュするため。
        fun previewLine(r: Route?): LineString {
            if (!showRouteOptions || r == null || r.pts.isEmpty()) {
                return LineString.fromLngLats(emptyList())
            }
            val source = r.pts
            val stride = kotlin.math.ceil(source.size / 600.0).toInt().coerceAtLeast(1)
            val reduced = if (stride == 1) source else buildList {
                add(source.first())
                for (i in stride until source.lastIndex step stride) add(source[i])
                if (last() != source.last()) add(source.last())
            }
            return LineString.fromLngLats(reduced)
        }
        val recLine = previewLine(recR)
        val genLine = previewLine(genR)
        st.getSourceAs<GeoJsonSource>("preview-rec")?.geometry(recLine)
        st.getSourceAs<GeoJsonSource>("preview-gen")?.geometry(genLine)

        // ルート選択画面では現在地から目的地までの全ルートが左側地図に収まるように表示する。
        // 右側の候補パネル分を除いた表示領域で縮尺を計算し、長距離でも全体を見渡せるようにする。
        // ルート選択・IC変更後プレビューでは、現在選択されているルート全体を表示範囲の基準にする。
        val fitRoute = selectedRoute ?: recR ?: routeOptions.firstOrNull()
        if (showRouteOptions && fitRoute != null && fitRoute.pts.isNotEmpty() && m.width > 0 && m.height > 0) {
            // ルート形状の全点に、実際の現在地マークと経由地マークの座標も加えて範囲を求める。
            // 目的地マークはルート終点に置かれるため、fitRoute.pts.last() がその座標を含む。
            val points = buildList {
                addAll(fitRoute.pts)
                me?.let { add(it) }
                fitRoute.vias.forEach { add(it.first) }
            }.filter { point ->
                point.longitude().isFinite() && point.latitude().isFinite() &&
                    point.longitude() in -180.0..180.0 && point.latitude() in -90.0..90.0
            }
            if (points.isNotEmpty()) {
                val minLat = points.minOf { it.latitude() }.coerceIn(-85.0, 85.0)
                val maxLat = points.maxOf { it.latitude() }.coerceIn(-85.0, 85.0)
                val minLon = points.minOf { it.longitude() }
                val maxLon = points.maxOf { it.longitude() }
                fun mercatorY(lat: Double): Double {
                    val rad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
                    return (1.0 - kotlin.math.ln(kotlin.math.tan(rad) + 1.0 / kotlin.math.cos(rad)) / Math.PI) / 2.0
                }
                val left = (minLon + 180.0) / 360.0
                val right = (maxLon + 180.0) / 360.0
                // Mercator Yは北へ行くほど小さくなる。top=北端、bottom=南端の順で必ず正の幅にする。
                val top = mercatorY(maxLat)
                val bottom = mercatorY(minLat)
                val spanX = (right - left).coerceAtLeast(1e-7)
                val spanY = (bottom - top).coerceAtLeast(1e-7)
                val density = ctx.resources.displayMetrics.density.toDouble()
                // MapView自体が左側地図の全表示領域。右パネル分をさらに半分にしない。
                // 車載16:9は左側地図の実寸に合わせ、左操作列・入口IC表示を避けつつ縦方向を広く使う。
                // スマートフォン側の従来余白・縮尺は変更しない。
                val safeRight = (if (carHeadUnitDisplay) 18.0 else 16.0) * density
                val safeTopDp = if (carHeadUnitDisplay) 140.0 else 132.0
                val safeBottomDp = if (carHeadUnitDisplay) 28.0 else 52.0
                val safeLeftDp = if (carHeadUnitDisplay) 108.0 else 112.0
                val safeTop = (safeTopDp * density).coerceAtMost(m.height * 0.30)
                val safeBottom = safeBottomDp * density
                val safeLeft = (safeLeftDp * density).coerceAtMost(m.width * 0.42)
                val availableWidth = (m.width - safeLeft - safeRight).coerceAtLeast(120.0)
                val availableHeight = (m.height - safeTop - safeBottom).coerceAtLeast(120.0)
                // 端点マーカーの安全余白。車載16:9では地図の縦横比に合わせて表示範囲を少し広く使う。
                val fitScale = if (carHeadUnitDisplay) 0.82 / 1.32 else 0.78 / 1.40
                val zoomX = kotlin.math.ln((availableWidth * fitScale) / (512.0 * spanX)) / kotlin.math.ln(2.0)
                val zoomY = kotlin.math.ln((availableHeight * fitScale) / (512.0 * spanY)) / kotlin.math.ln(2.0)
                val zoom = (minOf(zoomX, zoomY) - 0.12).coerceIn(0.0, 17.0)
                val worldScale = 512.0 * Math.pow(2.0, zoom)
                // ルート全体の外接範囲の中心を安全表示領域の中心へ合わせる。
                // 現在地・目的地のどちらか一方を画面中央に固定しない。
                val safeCenterX = (safeLeft + m.width - safeRight) / 2.0
                val safeCenterY = (safeTop + m.height - safeBottom) / 2.0
                val centerX = (left + right) / 2.0 + (m.width / 2.0 - safeCenterX) / worldScale
                val centerY = (top + bottom) / 2.0 + (m.height / 2.0 - safeCenterY) / worldScale
                val centerLon = centerX * 360.0 - 180.0
                val centerLat = Math.toDegrees(kotlin.math.atan(kotlin.math.sinh(Math.PI * (1.0 - 2.0 * centerY))))
                m.mapboxMap.setCamera(CameraOptions.Builder()
                    .center(Point.fromLngLat(centerLon, centerLat))
                    .zoom(zoom)
                    .bearing(0.0)
                    .pitch(0.0)
                    .padding(EdgeInsets(0.0, 0.0, 0.0, 0.0))
                    .build())
                camTick++
            }
        }
        // ルート候補ごとに1つのGeoJSONソースだけを更新する。
    }

    fun drawRoute(r: Route?) {
        val pts = r?.pts ?: emptyList()
        mv?.mapboxMap?.style?.getSourceAs<GeoJsonSource>("route")?.geometry(LineString.fromLngLats(pts))
    }
    fun resetRouteState(resetFollow: Boolean = true) {
        stepIdx = 0; if (resetFollow) follow = true; dismissedIdx = -1; countdownPanelStartedStep = -1; arrivedVia = 0; showDest = false
        hwPage = 0; minD = Float.MAX_VALUE; spoken.clear(); routeIdx = 0; myAlong = 0.0
        gpsProgressAnchorMeters = 0.0; gpsProgressAnchorMs = 0L; offSince = 0L
        landmarks.clear(); lmAsked.clear()
    }
    fun startRoute(dest: Point, name: String) {
        val from = me ?: run { Toast.makeText(ctx, "現在地を取得中です", Toast.LENGTH_SHORT).show(); return }
        val vias = pendingVias
        val requestId = ++routeRequestGeneration
        routeOptionsLoading = false
        scope.launch {
            val result = runSuspendCatching { fetchRoute(from, dest, name, token, null, vias) }.getOrNull()
            if (requestId != routeRequestGeneration) return@launch
            if (result == null) { Toast.makeText(ctx, "ルートが見つかりません", Toast.LENGTH_SHORT).show(); return@launch }
            route = result
            resetRouteState()
            pendingVias = emptyList()
            drawRoute(result)
            announceRouteStart(result)
        }
    }
    fun chooseRoute(r: Route, demo: Boolean = false) {
        ++routeRequestGeneration
        routeOptionsLoading = false
        // デモ開始を先に確定し、残っているGPS更新が逸脱判定へ入らないようにする。
        demoMode = demo
        offSince = 0L
        mapBrowseMode = false
        mapBrowseCenter = null
        routeOptionsFromBrowse = false
        route = r
        resetRouteState()
        announceRouteStart(r)
        showRouteOptions = false
        if (demo) {
            estimating = true
            mv?.location?.updateSettings { enabled = false }
        }
        drawRoute(r)
    }
    fun startRouteWithOptions(
        dest: Point, name: String,
        vias: List<Pair<Point, String>> = emptyList(),
        fromBrowse: Boolean = false,
        keepSearchUntilRouteOptions: Boolean = false
    ) {
        val from = me ?: run { floatingNotice = "現在地を取得中です"; return }
        // 候補決定の連続タップで複数の画面遷移・ルート取得が走らないようにする。
        if (routeOptionsLoading) return
        val requestId = ++routeRequestGeneration
        routeOptionsLoading = true
        // 施設リストから目的地を確定した場合、検索画面が破棄されると
        // onResultsVisibility(false) が実行されないため、親側の表示状態を先に解除する。
        if (keepSearchUntilRouteOptions) {
            showFacilityList = false
            nearbyPins = emptyList()
            mapBrowseMode = false
            mapBrowseMoving = false
            mapBrowseCenter = null
            follow = true
        }
        prefs.edit()
            .putString("route_debug_destination", name)
            .putString("route_debug_stage", "施設選択後・ルート取得開始")
            .commit()
        scope.launch {
            try {
                prefs.edit().putString("route_debug_stage", "推奨ルート・一般道ルート取得中").commit()
                val rawOptions = runSuspendCatching { fetchRouteOptions(from, dest, name, token, vias) }
                    .onFailure { error ->
                        Log.e("RouteDebug", "Route options failed for $name", error)
                        prefs.edit().putString("route_debug_stage", "ルート取得例外: ${error.javaClass.simpleName}: ${error.message}").commit()
                    }
                    .getOrDefault(emptyList())
                if (requestId != routeRequestGeneration) return@launch
                prefs.edit().putString("route_debug_stage", "ルート取得完了・候補検証中").commit()
                val opts = rawOptions.filter { candidate ->
                        candidate.pts.size >= 2 &&
                            candidate.pts.all { p ->
                                p.longitude().isFinite() && p.latitude().isFinite() &&
                                    p.longitude() in -180.0..180.0 && p.latitude() in -90.0..90.0
                            }
                    }
                if (opts.isEmpty()) {
                    floatingNotice = "ルートが見つかりません"
                    return@launch
                }
                prefs.edit().putString("route_debug_stage", "ルート候補を画面へ反映中").commit()
                routeOptions = opts
                selectedRoute = opts.firstOrNull { it.kind == "推奨" } ?: opts.firstOrNull()
                routeOptionsFromBrowse = fromBrowse
                // 1回目の候補タップで行った地図閲覧フォーカスを解除してから画面を切り替える。
                mapBrowseMode = false
                mapBrowseMoving = false
                mapBrowseCenter = null
                // ルート選択中はGPS追従を止め、全ルート表示カメラを維持する。
                follow = false
                drawRoute(null)

                // 目的地をセットしたことだけを簡潔に通知する。
                floatingNotice = name + "に目的地をセットしました"
                showRouteOptions = true
                if (keepSearchUntilRouteOptions) showSearch = false
            } finally {
                if (requestId == routeRequestGeneration) routeOptionsLoading = false
            }
        }
    }
    fun addVia(vp: Point, vname: String) {
        val r = route
        val from = me
        if (r == null || from == null) {
            if (pendingVias.size >= 10) { Toast.makeText(ctx, "経由地は10件までです", Toast.LENGTH_SHORT).show(); return }
            pendingVias = pendingVias + (vp to vname)
            Toast.makeText(ctx, "経由地を設定しました。続けて目的地を検索してください", Toast.LENGTH_SHORT).show()
            return
        }
        val remain = r.vias.drop(arrivedVia)
        if (remain.size >= 10) { Toast.makeText(ctx, "経由地は10件までです", Toast.LENGTH_SHORT).show(); return }
        val requestId = ++routeRequestGeneration
        routeOptionsLoading = false
        scope.launch {
            val updatedRoute = runSuspendCatching {
                fetchRoute(from, r.pts.last(), r.dest, token, null, remain + (vp to vname))
            }.getOrNull()
            if (requestId != routeRequestGeneration || route !== r) return@launch
            if (updatedRoute == null) { Toast.makeText(ctx, "ルートが見つかりません", Toast.LENGTH_SHORT).show(); return@launch }
            route = updatedRoute
            resetRouteState()
            drawRoute(updatedRoute)
        }
    }
    fun cancel() {
        ++routeRequestGeneration
        routeOptionsLoading = false
        route = null
        icRoutePreview = false
        selectedEntryIc = null
        selectedExitIc = null
        verifiedEntranceIcName = null
        pendingVias = emptyList()
        resetRouteState()
        inTunnel = false
        if (demoMode) {
            demoMode = false
            estimating = false
            mv?.location?.updateSettings {
                enabled = true
                puckBearingEnabled = true
                puckBearing = PuckBearing.COURSE
                locationPuck = navigationLocationPuck(ctx, effectSoundProfile == "KENWOOD")
            }
        }
        drawRoute(null)
    }

    // デモだけを終了し、設定済みルートは保持して通常のGPS案内へ戻す。
    fun stopDemo() {
        if (!demoMode && !estimating) return
        demoMode = false
        estimating = false
    }

    // MENU/NAVIはデモ走行を終了させず、押された側のパネルだけを開く。
    // 車版ではAUDIOを同じ投影画面内の独立ランチャーへ切り替える。スマホ版の従来メニューは維持。
    fun openMenuOrNavi(openNavi: Boolean = false) {
        if (!openNavi && ctx.packageName != "com.example.alpinenavi") {
            // ALPICarは投影画面を切り替えず、従来MENUと同じサイドバー＋独立パネルを表示する。
            CarAudioPanelBridge.close()
            showMenu = true
            showSearch = false
            return
        }
        showMenu = !openNavi
        showSearch = openNavi
    }

    // 地図の施設名称はルートの有無に依存させず、全国データを起動時に一度読み込む。
    LaunchedEffect(ctx) {
        mapHighwayFacilities = withContext(Dispatchers.IO) {
            runCatching { loadNationwideMapHighwayFacilities(ctx) }
                .onFailure { Log.e("HighwayMapLabels", "Nationwide facility assets failed to load", it) }
                .getOrDefault(emptyList())
        }
    }

    LaunchedEffect(route) {
        val selected = route
        if (!icRoutePreview || selected == null) {
            selectedEntryIc = null
            selectedExitIc = null
        }
        highwayFacilityLookup = null
        highwayFacilityLoading = false
        selectedHighwayFacilityIndex = 0
        if (selected != null && selected.steps.any {
                it.highway || it.type == "on ramp" || it.type == "off ramp"
            }) {
            highwayFacilityLoading = true
            try {
                // 端末内の全国IC/JCT・SA/PAデータを先に照合し、通信待ちの間も既存パネルへ表示する。
                val localLookup = withContext(Dispatchers.IO) {
                    HighwayFacilityRegistry(
                        providers = listOf(
                            MapboxRouteRestStopProvider(),
                            MlItHighwayJointProvider(ctx),
                            HighwayOrderedSapaProvider(
                                ctx,
                                includeMotorwayLinkAccess = carPackageCountdownUi
                            )
                        )
                    ).findAlongRoute(selected)
                }
                // A superseded route lookup must never publish into the new route's state.
                if (route != selected) return@LaunchedEffect
                selectedHighwayFacilityIndex = resolveHighwayFacilitySelectionIndex(
                    facilities = localLookup.facilities,
                    previouslySelected = null,
                    currentProgressMeters = myAlong
                )
                highwayFacilityLookup = localLookup

                // OSMの応答が遅くても、ローカル施設一覧を消したりパネル表示を待たせたりしない。
                val completeLookup = withContext(Dispatchers.IO) {
                    kotlinx.coroutines.withTimeoutOrNull(45_000L) {
                        createHighwayFacilityProvider(ctx, localLookup).findAlongRoute(selected)
                    }
                }
                if (route != selected) return@LaunchedEffect
                if (completeLookup != null) {
                    // OSM enrichment can change the merged facility list and its ordering.
                    // Preserve the facility the user selected while the network lookup ran,
                    // rather than reusing an index that may now point at a different facility.
                    val previouslySelected = highwayFacilityLookup?.facilities
                        ?.getOrNull(selectedHighwayFacilityIndex)
                    val resolvedSelectionIndex = resolveHighwayFacilitySelectionIndex(
                        facilities = completeLookup.facilities,
                        previouslySelected = previouslySelected,
                        currentProgressMeters = myAlong
                    )
                    highwayFacilityLookup = completeLookup
                    selectedHighwayFacilityIndex = resolvedSelectionIndex
                } else {
                    // Preserve the local provider's actual status and data. An AVAILABLE
                    // lookup with zero facilities is valid; an optional OSM timeout must
                    // not relabel that empty result as a failed lookup.
                    highwayFacilityLookup = localLookup
                }
                if (highwayFacilityLookup?.status == FacilityLookupStatus.FAILED) {
                    Log.w("HighwayOSM", highwayFacilityLookup?.message ?: "Highway facility lookup failed")
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // A route change cancels the previous lookup; do not swallow that signal
                // or let an old route's facility refresh continue as if it were current.
                throw cancelled
            } catch (error: Exception) {
                if (route == selected) {
                    Log.e("HighwayOSM", "Facility lookup failed", error)
                    if (highwayFacilityLookup == null) {
                        highwayFacilityLookup = HighwayFacilityLookup(
                            status = FacilityLookupStatus.FAILED,
                            message = error.message ?: "施設情報を取得できませんでした"
                        )
                    }
                }
            } finally {
                // A cancelled older route must not clear the new route's loading state.
                if (route == selected) highwayFacilityLoading = false
            }
        }
    }

    LaunchedEffect(me, demoMode, route) {
        val r = route ?: return@LaunchedEffect
        val p = me ?: return@LaunchedEffect
        // スマホ版の既存挙動は維持。車版は曲がり後の次案内を遅らせないため待機しない。
        if (!carPackageCountdownUi && System.currentTimeMillis() < turningUntil) return@LaunchedEffect

        // 今走っている道を保つ: ルート上の「少し前後」だけを、進行方向が近い区間を優先して探す
        // (高架の下の道や、Uターン・合流で対向側の区間に飛ばないようにする)
        var best = Float.MAX_VALUE
        if (!demoMode) {
            val lastSegment = (r.pts.lastIndex - 1).coerceAtLeast(0)
            val progressIndex = routeIdx.coerceIn(0, r.cum.lastIndex.coerceAtLeast(0))
            val lo = (routeIdx - 3).coerceIn(0, lastSegment)
            var hi = minOf(lastSegment, routeIdx + 3)
            val limit = r.cum.getOrElse(progressIndex) { 0.0 } + 600.0
            while (hi < lastSegment && r.cum.getOrElse(hi + 1) { Double.MAX_VALUE } < limit) hi++
            val projection = projectRouteProgress(p, r, lo, hi, heading)
            if (projection != null) {
                best = projection.distanceMeters.toFloat()
                if (best <= 120f) {
                    routeIdx = projection.segmentIndex
                    if (best <= 60f && speedMps >= 0.35f) {
                        // 新しい測位を補間の基準点にする。GPSの揺れで進捗を後退させない。
                        gpsProgressAnchorMeters = maxOf(myAlong, projection.alongMeters)
                        gpsProgressAnchorMs = System.currentTimeMillis()
                        val wholeMeters = kotlin.math.floor(gpsProgressAnchorMeters)
                        if (wholeMeters > myAlong) myAlong = wholeMeters
                    } else {
                        gpsProgressAnchorMs = 0L
                    }
                } else {
                    gpsProgressAnchorMs = 0L
                }
            } else {
                // Do not keep interpolating from an old on-route anchor when the
                // newest GPS fix cannot be projected onto the active route.
                gpsProgressAnchorMs = 0L
            }
        }
        if (r.tunnels.isNotEmpty()) {
            val ix = r.pts.indices.minByOrNull { dist(p, r.pts[it]) } ?: 0
            inTunnel = r.tunnels.any { ix in it }
        } else inTunnel = false
        val s = r.steps.getOrNull(stepIdx)
        if (s != null) {
            val dd = dist(p, s.loc)
            if (dd < minD) minD = dd
            val stepReached = if (
                demoMode && carPackageCountdownUi && s.type !in setOf("depart", "arrive")
            ) {
                // デモ位置はルート上を進むため、端末の方位センサーに依存せず
                // マヌーバ地点を通過したら次の案内ステップへ進める。
                isDemoRouteStepReached(myAlong, s.along)
            } else if (carPackageCountdownUi && !s.highway && isTurn(s)) {
                // 実GPSではマヌーバ地点を通過し、曲がった先の方位が合った最初の測位で進む。
                // maneuver地点からの直線距離(dd)は、カーブで離れるほど増えるため完了条件に使わない。
                val passedManeuver = myAlong >= s.along + 3.0
                val expectedAlong = (s.along + 8.0).coerceAtMost(r.cum.lastOrNull() ?: (s.along + 8.0))
                val outgoingIndex = (r.cum.indexOfFirst { it >= expectedAlong }
                    .takeIf { it >= 0 } ?: (r.pts.lastIndex - 1)).coerceIn(0, r.pts.lastIndex - 1)
                val outgoingBearing = bearingDeg(r.pts[outgoingIndex], r.pts[outgoingIndex + 1])
                // 位置センサーは1.2m/s以上で方位を更新するため、低速時は古い方位を使わない。
                val headingConfirmed = heading >= 0.0 && speedMps >= 1.2f &&
                    angDiff(heading, outgoingBearing) <= 80.0
                // 低速で方位が更新されないときだけ、曲がった先へ十分進んだ進捗で補完。
                val progressFallback = isLowSpeedTurnProgressFallback(
                    speedMps, myAlong, s.along, dd.toDouble()
                )
                passedManeuver && (headingConfirmed || progressFallback)
            } else {
                dd < 12f || (minD < 60f && dd > minD + 30f)
            }
            if (stepReached) {
                stepIdx++
                if (s.type == "arrive" && s.leg == arrivedVia && s.leg < r.vias.size) arrivedVia++
                minD = Float.MAX_VALUE
                if (stepIdx >= r.steps.size) { cancel(); return@LaunchedEffect }
            }
        }
        val cur = r.steps.getOrNull(stepIdx)
        if (cur != null && isTurn(cur)) {
            val dd = dist(p, cur.loc)
            if (!cur.highway && dd <= 310f && lmAsked.add(stepIdx)) {
                val idxL = stepIdx
                val loc = cur.loc
                scope.launch {
                    val landmark = runSuspendCatching { nearbyLandmark(loc, token) }.getOrNull()
                    if (route === r && landmark != null) landmarks[idxL] = landmark
                }
            }
            val dir = dirWord(cur.modifier)
            val side = sideOnly(cur.modifier)
            val entranceStep = r.steps.drop(stepIdx).firstOrNull { it.type == "on ramp" }
            val entranceMeters = entranceStep?.let { (it.along - myAlong).coerceAtLeast(0.0) }
            val isHighwayEntranceApproach = entranceStep != null &&
                (entranceStep == cur || r.steps.getOrNull(stepIdx + 1) == entranceStep)
            val guidingToHighwayEntrance = isHighwayEntranceApproach && entranceMeters != null &&
                entranceMeters <= 3000.0 && entranceMeters > 0.0
            if (guidingToHighwayEntrance && entranceStep != null && entranceMeters != null) {
                val approachModifier = if (entranceStep == cur) entranceStep.modifier else cur.modifier
                val entranceDirection = when (approachModifier) {
                    "slight left", "sharp left" -> "斜め左"
                    "slight right", "sharp right" -> "斜め右"
                    "left" -> "左"
                    "right" -> "右"
                    "uturn" -> "Uターン"
                    else -> "直進"
                }
                for (stage in intArrayOf(3000, 1000, 700, 500, 300)) {
                    if (entranceMeters <= stage && entranceMeters > stage - 100.0 &&
                        spoken.add("$stepIdx-highway-entry-$stage")) {
                        val roundedDistance = ((entranceMeters / 100.0).roundToInt() * 100).coerceAtLeast(100)
                        say("およそ${roundedDistance}メートル先、${entranceDirection}方向、高速入口です。",
                            "highwayEntry$stepIdx-$stage")
                    }
                }
            } else if (cur.highway) {
                if (dir != "" && dd <= 700f && spoken.add("$stepIdx-700")) {
                    val lane = if (side != "") "${side}側の車線にお進みください" else ""
                    val lmk = landmarks[stepIdx]?.let { "${it.first}が目印です。" } ?: ""
                    say("間もなく${dir}方向です。$lane$lmk", "near$stepIdx")
                }
            } else {
                // 一般道: 3km→1km→500m。500m以降は3つ目の信号/角が近づくなら
                // カウントダウン、そうでなければ300m案内の後にカウントダウンへ移行する。
                // 現在地マークを画面下側へ移動した表示位置に合わせ、音声案内を従来より50m遅らせる。
                // 距離計算そのものやルート進捗は変更せず、音声の発火判定だけを後ろへずらす。
                val remainingMeters = (cur.along - myAlong - 50.0).coerceAtLeast(0.0)
                // 交差点の表示カウントは地図と同じ進捗を使い、音声の発火距離だけを50m遅らせる。
                val countdownState = cur.countdownGuidanceState(myAlong, remainingMeters, dd.toDouble())
                val remainingIntersections = countdownState.remainingIntersections
                if (remainingMeters > 3000.0 && spoken.add("$stepIdx-straight")) {
                    say("この先、しばらく道なりです。次の案内ポイントに近づいたら案内します。", "straight$stepIdx")
                }
                // 距離案内は3km→1km→700m→500m→300m。
                // 4つ目以降の信号・角はカウントダウンで案内せず、3つ目になってから開始する。
                val distanceStages = intArrayOf(3000, 1000, 700, 500, 300)
                for (stage in distanceStages) {
                    val countdownAlreadyStarted = spoken.any { it.startsWith("$stepIdx-count-") }
                    if (dir != "" && remainingMeters <= stage && remainingMeters > stage - 100.0 &&
                        !(stage == 300 && countdownAlreadyStarted) && spoken.add("$stepIdx-$stage")) {
                        val distanceText = when (stage) {
                            3000 -> "3キロ"
                            1000 -> "1キロ"
                            700 -> "700メートル"
                            500 -> "500メートル"
                            else -> "300メートル"
                        }
                        say("およそ${distanceText}先、${dir}方向です。", "near$stepIdx-$stage")
                    }
                }
                // 右パネル下部の帯色と音声を同期する。
                // 水色: 従来の交差点数カウント、黄色:「次の信号/角」、オレンジ:「この信号/角」。
                if (dir != "" && remainingIntersections in 1..3) {
                    if (countdownState.numberStage &&
                        spoken.add("$stepIdx-count-blue-$remainingIntersections")) {
                        say(countdownGuideText(cur, remainingIntersections),
                            "count$stepIdx-blue-$remainingIntersections")
                    }
                    if (countdownState.nextStage &&
                        spoken.add("$stepIdx-count-yellow")) {
                        say(nextIntersectionGuideText(cur), "count$stepIdx-yellow")
                    }
                    if (countdownState.currentStage &&
                        spoken.add("$stepIdx-count-orange")) {
                        say(currentIntersectionGuideText(cur), "count$stepIdx-orange")
                    }
                }
                if (dir != "" && remainingMeters <= 100.0 && spoken.add("$stepIdx-final")) {
                    val lane = if (side != "" && cur.lanes >= 3) "${side}の車線にお進みください。" else ""
                    val lmk = landmarks[stepIdx]?.let { "${it.first}が目印です。" } ?: ""
                    if (lane.isNotBlank() || lmk.isNotBlank()) say("$lane$lmk", "extra$stepIdx")
                }
            }
        }
        // 高速道路走行中に次の出口ランプを先読みし、料金所案内を5km・1km・300mに固定する。
        if (cur?.highway == true || cur?.type == "on ramp") {
            val nextExit = r.steps.withIndex().firstOrNull { (index, step) ->
                index >= stepIdx && step.highway && step.type == "off ramp"
            }
            if (nextExit != null) {
                val tollRemaining = (nextExit.value.along - myAlong).coerceAtLeast(0.0)
                val fare = etcFare(highwayMeters(r))
                for (stage in intArrayOf(5000, 1000, 300)) {
                    if (tollRemaining <= stage && tollRemaining > stage - 100.0 &&
                        spoken.add("exit-${nextExit.index}-toll-$stage")) {
                        val phrase = if (stage == 5000) {
                            "この先、料金所です。料金は、${fare}円です。"
                        } else {
                            "まもなく料金所です。料金はおよそ、${fare}円です。"
                        }
                        say(phrase, "toll${nextExit.index}-$stage")
                    }
                }
            }
        }
        // 最後の曲がり角を越えて到着区間が直進になった時点で最初の目的地案内。
        if (cur != null && cur.type == "arrive" && cur.leg >= r.vias.size) {
            val destinationRemaining = (cur.along - myAlong).coerceAtLeast(0.0)
            if (spoken.add("$stepIdx-destination-straight")) {
                val initialMeters = if (destinationRemaining >= 100.0) {
                    (destinationRemaining / 100.0).roundToInt() * 100
                } else {
                    ((destinationRemaining / 10.0).roundToInt() * 10).coerceAtLeast(10)
                }
                say("${initialMeters}m先、目的地です。", "destinationStraight$stepIdx")
                intArrayOf(1000, 700, 500, 300, 200, 100).filter {
                    it.toDouble() >= destinationRemaining
                }.forEach { spoken.add("$stepIdx-destination-$it") }
            }
            for (stage in intArrayOf(1000, 700, 500, 300, 200, 100)) {
                if (destinationRemaining <= stage && destinationRemaining > stage - 80.0 &&
                    spoken.add("$stepIdx-destination-$stage")) {
                    val distancePhrase = if (stage == 1000) "1キロ先" else "${stage}m先"
                    say("${distancePhrase}、目的地です。", "destination$stepIdx-$stage")
                }
            }
        }
        // デモ走行はルート上の仮想位置だけで進む。GPS逸脱判定・再探索は実行しない。
        if (demoMode || currentDemoMode) {
            offSince = 0L
        } else {
            val now2 = System.currentTimeMillis()
            if (best > 50f) { if (offSince == 0L) offSince = now2 } else offSince = 0L
            if (offSince != 0L && now2 - offSince >= 750 && now2 - lastReroute > 8000) {
                lastReroute = now2
                offSince = 0L
                say("ルートを外れました。新しいルートを探索します。", "reroute")
                val hd = if (heading >= 0) heading else null
                val goal = r.pts.last()
                val gname = r.dest
                val remainVias = r.vias.drop(arrivedVia)
                // 位置が更新されるたびにこの処理が中断されないよう、別のスコープで実行する。
                // ただし取得中に目的地・ルートが変更されたら古い結果を破棄する。
                val rerouteRequestId = ++routeRequestGeneration
                routeOptionsLoading = false
                scope.launch {
                    val updatedRoute = runSuspendCatching {
                        fetchRoute(p, goal, gname, token, hd, remainVias)
                    }.getOrNull()
                    if (rerouteRequestId == routeRequestGeneration && route === r && updatedRoute != null) {
                        route = updatedRoute
                        resetRouteState(resetFollow = false)
                        drawRoute(updatedRoute)
                    }
                }
            }
        }
    }

    // GPSが1秒間隔でも、最新測位が有効な間は速度で補間して表示進捗を1mずつ進める。
    // 測位が2秒以上途絶えたら推測で進めず、次の実測位を待つ。
    LaunchedEffect(route, demoMode) {
        val activeRoute = route ?: return@LaunchedEffect
        if (demoMode) return@LaunchedEffect
        while (true) {
            delay(20L)
            if (demoModeState.value) return@LaunchedEffect
            val nowMs = System.currentTimeMillis()
            val fixAgeMs = nowMs - lastFixMs
            val anchorTimeMs = gpsProgressAnchorMs
            if (anchorTimeMs <= 0L || fixAgeMs !in 0L..2000L || speedMps < 0.35f) continue
            val elapsedSeconds = (nowMs - anchorTimeMs).coerceAtLeast(0L) / 1000.0
            val estimatedAlong = (gpsProgressAnchorMeters + speedMps * elapsedSeconds)
                .coerceIn(0.0, activeRoute.meters)
            val wholeMeters = kotlin.math.floor(estimatedAlong)
            if (wholeMeters > myAlong) myAlong = wholeMeters
        }
    }

    // KENWOOD turn alert is independent of spoken-voice enablement.
    // It plays once when the active route maneuver enters the 30m zone,
    // and is suppressed while browsing the map or selecting a route.
    LaunchedEffect(
        me, route, stepIdx, effectSoundProfile, startAnnouncementPending,
        mapBrowseMode, mapBrowseMoving, showRouteOptions
    ) {
        if (!Sfx.isKenwood || startAnnouncementPending ||
            mapBrowseMode || mapBrowseMoving || showRouteOptions
        ) return@LaunchedEffect
        val position = me ?: return@LaunchedEffect
        val activeRoute = route ?: return@LaunchedEffect
        val step = activeRoute.steps.getOrNull(stepIdx) ?: return@LaunchedEffect
        if (isTurn(step) && step.type != "arrive" &&
            dist(position, step.loc) <= 30f &&
            spoken.add("$stepIdx-kenwood-turn-warning")
        ) {
            Sfx.play(Sfx.TURN_WARNING)
        }
    }

    LaunchedEffect(estimating, effectSoundProfile, demoMode, mv) {
        val mapView = mv ?: return@LaunchedEffect
        // デモ中は専用Providerから現在地パックへ座標・方位を流し込む。
        mapView.location.setLocationProvider(
            if (demoMode) demoLocationProvider else filteredLocationProvider
        )
        mapView.location.updateSettings {
            enabled = !estimating || demoMode
            puckBearingEnabled = true
            puckBearing = PuckBearing.COURSE
            locationPuck = navigationLocationPuck(ctx, effectSoundProfile == "KENWOOD")
        }
    }
    LaunchedEffect(demoMode, route) {
        if (!demoMode) return@LaunchedEffect
        val r = route ?: return@LaunchedEffect
        var idx = 0
        var pos = r.pts.first()
        var lastPublishedMeter = myAlong.toInt()
        var lastCameraUpdateMs = 0L
        demoLocationProvider.update(pos, heading.takeIf { it >= 0.0 })
        me = pos
        while (demoMode) {
            val activeDemoStepIndex = if (carPackageCountdownUi) currentDemoStepIndex.value else stepIdx
            val demoHighway = r.steps.getOrNull(activeDemoStepIndex)?.highway == true
            // 100km/hでも1フレームで1mを超えない刻み。進捗は整数mに同期する。
            val frameMillis = if (demoHighway) 30L else 80L
            delay(frameMillis)
            val demoSpeedKmh = if (demoHighway) 100.0 else 30.0
            val stepMeters = ((demoSpeedKmh / 3.6) * (frameMillis / 1000.0)).toFloat()
            val (np, hd, nIdx) = advanceAlong(r.pts, idx, pos, stepMeters)
            idx = nIdx
            pos = np
            speedMps = (demoSpeedKmh / 3.6).toFloat()
            demoLocationProvider.update(np, hd.toDouble())
            val cameraNowMs = System.currentTimeMillis()
            if (currentFollow && cameraNowMs - lastCameraUpdateMs >= 50L) {
                lastCameraUpdateMs = cameraNowMs
                mv?.let { view ->
                    view.mapboxMap.setCamera(CameraOptions.Builder().center(np)
                        .bearing(if (mapOrientationMode == 2) 0.0 else hd.toDouble())
                        .pitch(if (mapOrientationMode == 1) 55.0 else 0.0)
                        .padding(navigationMapPadding(view)).build())
                }
            }

            val segmentStart = r.cum.getOrElse(idx) { 0.0 }
            val alongNow = if (idx < r.pts.lastIndex) {
                val segmentLength = dist(r.pts[idx], r.pts[idx + 1]).toDouble()
                val alongLength = (r.cum.getOrElse(idx + 1) { segmentStart + segmentLength } - segmentStart)
                    .coerceAtLeast(0.0)
                val fraction = if (segmentLength > 0.01) {
                    (dist(r.pts[idx], np).toDouble() / segmentLength).coerceIn(0.0, 1.0)
                } else 0.0
                segmentStart + alongLength * fraction
            } else r.cum.lastOrNull() ?: segmentStart
            val wholeMeters = kotlin.math.floor(alongNow.coerceAtLeast(0.0)).toInt()
            if (wholeMeters > lastPublishedMeter) {
                lastPublishedMeter = wholeMeters
                routeIdx = idx
                myAlong = wholeMeters.toDouble()
                me = np
                heading = hd.toDouble()
            }
            if (idx >= r.pts.lastIndex && dist(np, r.pts.last()) < 15f) {
                demoMode = false
                estimating = false
                speedMps = 0f
            }
        }
    }
    // 通常のナビ画面ではGPSが途絶えても現在地を推測で進めない。
    // 推測移動は明示的なデモ走行モードだけに限定する。
    LaunchedEffect(stepIdx, route, startAnnouncementPending) {
        if (startAnnouncementPending) return@LaunchedEffect
        route?.steps?.getOrNull(stepIdx)?.let { st ->
            if (st.highway) return@let
            val dd = me?.let { dist(it, st.loc) } ?: Float.MAX_VALUE
            if (dd > 150f && st.type != "arrive") {
                say(guideText(st, (st.along - myAlong).coerceAtLeast(0.0)), "s$stepIdx")
            }
        }
    }

    val currentRouteStep = route?.steps?.getOrNull(stepIdx)
    // The panel cue follows the active voice-guidance step, not the panel's look-ahead arrow step.
    val voiceCountdownCue = currentRouteStep?.let { voiceStep ->
        if (!voiceStep.highway && isTurn(voiceStep) && dirWord(voiceStep.modifier).isNotBlank()) {
            val distanceToVoiceStep = me?.let { dist(it, voiceStep.loc).toDouble() } ?: Double.MAX_VALUE
            val voiceRemainingMeters = (voiceStep.along - myAlong - 50.0).coerceAtLeast(0.0)
            voiceStep.countdownGuidanceState(myAlong, voiceRemainingMeters, distanceToVoiceStep).panelCue
        } else CountdownPanelCue.NONE
    } ?: CountdownPanelCue.NONE
    val routeStepsForCountdown = route?.steps.orEmpty()
    // 車版はstepIdxの直後にcontinue/new-name等が挟まっていても、次の右左折地点を先読みする。
    val carCountdownTargetStepIndex = if (
        carPackageCountdownUi && currentRouteStep?.highway != true
    ) {
        routeStepsForCountdown.indices.firstOrNull { index ->
            index >= stepIdx && routeStepsForCountdown[index].let { isTurn(it) && !it.highway }
        }
    } else null
    val panelStepIndex = if (
        carPackageCountdownUi && currentRouteStep?.highway != true
    ) carCountdownTargetStepIndex ?: stepIdx else stepIdx
    val pNext = route?.steps?.getOrNull(panelStepIndex)
    val pD = if (pNext != null && me != null) dist(me!!, pNext.loc) else Float.MAX_VALUE
    val pRemainingJunctions = pNext?.countdownIntersectionCount(myAlong) ?: Int.MAX_VALUE
    LaunchedEffect(route, stepIdx, panelStepIndex, pRemainingJunctions, pD, carPackageCountdownUi) {
        if (!carPackageCountdownUi) {
            countdownPanelStartedStep = -1
        } else if (pNext != null && !pNext.highway && isTurn(pNext) &&
            (pRemainingJunctions in 1..3 || pD <= 300f)
        ) {
            // 3つ目手前、または曲がり地点まで300mを切った時点で表示を確定。
            countdownPanelStartedStep = panelStepIndex
        } else if (countdownPanelStartedStep != panelStepIndex) {
            countdownPanelStartedStep = -1
        }
    }
    val carCountdownPanelReady = carPackageCountdownUi && pNext != null && isTurn(pNext) &&
        (pRemainingJunctions in 1..3 || pD <= 300f || countdownPanelStartedStep == panelStepIndex)
    val navPanelDismissIndex = if (carPackageCountdownUi && currentRouteStep?.highway != true) panelStepIndex else stepIdx
    val navPanelShow = route != null && (
        if (carPackageCountdownUi) {
            currentRouteStep?.highway == true || carCountdownPanelReady
        } else {
            pNext != null && (pNext.highway || (isTurn(pNext) && pD <= 300f))
        }
    ) && dismissedIdx != navPanelDismissIndex
    // 高速道路区間を走行中かどうかも、現在のStep単位で縦画面の上下分割判定に含める。
    val portraitHighwayModeActive = route?.isHighwayAtProgress(myAlong) == true
    // 縦画面は通常時に地図を全画面化し、案内・施設一覧・全ルートプレビュー時だけ上下分割する。
    val portraitSplitLayout = portraitDisplay && !showFacilityList && !mapBrowseMode && !mapBrowseMoving && !showSearch &&
        (showRouteOptions || icRoutePreview || portraitHighwayModeActive || navPanelShow)
    // 全画面地図で目的地設定中だけ、現在地の進行方向先端から目的地へピンク線を表示。
    // 右パネル・ハイウェイモード・検索/メニュー画面では線を消す。
    LaunchedEffect(me, route, navPanelShow, mapDisplayMode, showRouteOptions, showSearch, showMenu,
        showSettings, showGuidanceSettings, showIcSettings, showDest, mapStyleTick, heading) {
        val source = mv?.mapboxMap?.style?.getSourceAs<GeoJsonSource>("destination-guide")
            ?: return@LaunchedEffect
        val activeRoute = route
        val current = me
        // 右パネル・ハイウェイモード表示中も、地図上の目的地ガイド線は継続表示する。
        val shouldShow = activeRoute != null && current != null && !showRouteOptions && !showSearch && !showMenu &&
            !showSettings && !showGuidanceSettings && !showIcSettings && !showDest
        if (shouldShow && activeRoute != null && current != null) {
            val course = heading.takeIf { it >= 0.0 } ?: bearingDeg(current, activeRoute.pts.last())
            val lineStart = pointAhead(current, course, 6.0)
            source.geometry(LineString.fromLngLats(listOf(lineStart, activeRoute.pts.last())))
        } else {
            source.featureCollection(FeatureCollection.fromFeatures(emptyList()))
        }
    }
    LaunchedEffect(navPanelShow) { if (navPanelShow) Sfx.play(Sfx.PANEL) }
    LaunchedEffect(navPanelShow, route) { if (navPanelShow) hwPage = 0 }

    // 縦画面の全画面/上下分割切替後、MapViewの新しい高さに合わせて現在地を再配置する。
    // ルート選択・IC変更プレビューの全ルートフィットは既存処理を優先して上書きしない。
    LaunchedEffect(portraitSplitLayout, navPanelShow, mv, showSearch, mapBrowseMode, mapBrowseMoving) {
        if (portraitSplitLayout && !showRouteOptions && !showFacilityList && follow &&
            (navPanelShow || portraitHighwayModeActive || facilityListVisible.value)) {
            delay(100)
            val view = mv
            val position = me
            if (view != null && position != null && view.height > 0) {
                view.mapboxMap.setCamera(
                    CameraOptions.Builder().center(position)
                        .padding(navigationMapPadding(view)).build()
                )
                camTick++
            }
        } else if (portraitDisplay && !portraitSplitLayout && !showSearch && !mapBrowseMode &&
            !mapBrowseMoving && !showRouteOptions && !showFacilityList && follow
        ) {
            delay(100)
            val view = mv
            val position = me
            if (view != null && position != null && view.height > 0) {
                view.mapboxMap.setCamera(
                    CameraOptions.Builder().center(position)
                        .padding(navigationMapPadding(view)).build()
                )
                camTick++
            }
        }
    }

    // MapViewと地図上UIを独立したComposableに分割し、Kotlinのメソッドサイズ上限を回避する。
    @Composable
    fun NavigationMapArea(modifier: Modifier) {
        // Recalculate screen-projected facility labels when the MapView receives
        // its first non-zero size or is resized for a split/auxiliary layout.
        Box(modifier.onSizeChanged { size ->
            if (size.width > 0 && size.height > 0) camTick++
        }) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                MapView(c).also { m ->
                    mv = m
                    attachMapDebugLogging(m)
                    m.mapboxMap.subscribeMapLoaded { onMapReady?.invoke() }
                    m.scalebar.enabled = false
                    // Mapbox純正コンパスは独自コンパスUIと重なるため、生成時から無効化する。
                    m.compass.enabled = false
                    m.gestures.updateSettings { doubleTapToZoomInEnabled = false }
                    // 地図とルート線を先に用意してから、現在地マーク(パック)を有効にする
                    // (順番が逆だと、現在地マークがルート線の下に隠れることがある)
                    applyStyle(
                        m,
                        isNight,
                        route?.pts ?: emptyList(),
                        if (lmSet.size == LM.size) null else lmSet,
                        kenwoodProfile = effectSoundProfile == "KENWOOD",
                        trafficOverlayVisible = trafficOverlayVisible
                    ) {
                        // 画面サイズや表示先のDPIに左右されず、スマホと同じ100dp=約200mを基準にする。
                        val initialLat = Math.toRadians(35.68)
                        val mapDensity = c.resources.displayMetrics.density.toDouble()
                        val initialZoom = kotlin.math.ln(
                            (40075016.686 * kotlin.math.cos(initialLat) * (100.0 * mapDensity)) /
                                (512.0 * 200.0)
                        ) / kotlin.math.ln(2.0)
                        m.mapboxMap.setCamera(CameraOptions.Builder().zoom(initialZoom.coerceIn(1.0, 22.0)).build())
                        m.location.setLocationProvider(filteredLocationProvider)
                        m.location.updateSettings {
                            enabled = true
                            puckBearingEnabled = true
                            puckBearing = PuckBearing.COURSE
                            locationPuck = navigationLocationPuck(ctx, effectSoundProfile == "KENWOOD")
                        }
                        mapStyleTick++
                    }
                    m.location.addOnIndicatorPositionChangedListener { p ->
                        // デモ位置は専用ループが1m単位で案内状態を更新する。
                        // Mapboxから来る高頻度の位置通知で案内処理を毎フレーム再起動しない。
                        if (!demoModeState.value) {
                            val t = System.currentTimeMillis()
                            val prev = me
                            val movedM = if (prev != null) dist(prev, p) else Float.MAX_VALUE
                            val elapsedSec = if (anchorMs > 0L) ((t - anchorMs) / 1000f).coerceAtLeast(0.1f) else 0f
                            val measuredSpeed = if (anchor != null && elapsedSec > 0f) dist(anchor!!, p) / elapsedSec else 0f
                            val implausibleJump = prev != null && elapsedSec in 0.1f..5f && measuredSpeed > 45f

                            if (!implausibleJump && (prev == null || movedM >= 0.15f || t - lastFixMs >= 1500L)) {
                                if (anchor == null) {
                                    anchor = p
                                    anchorMs = t
                                } else if (elapsedSec >= 0.8f) {
                                    if (measuredSpeed < 0.35f) {
                                        speedMps *= 0.55f
                                    } else if (measuredSpeed <= 45f) {
                                        speedMps = if (speedMps < 0.35f) measuredSpeed
                                            else speedMps * 0.65f + measuredSpeed * 0.35f
                                    }
                                    anchor = p
                                    anchorMs = t
                                }
                                lastFixMs = t
                                estimating = false
                                me = p
                                if (follow && !showRouteOptions) {
                                    val rightInset = if (!portraitDisplay && facilityListVisible.value) m.width.toDouble() * 0.5 else 0.0
                                    m.mapboxMap.setCamera(CameraOptions.Builder().center(p)
                                        .padding(navigationMapPadding(m, rightInset)).build())
                                }
                            }
                        }
                    }
                    m.location.addOnIndicatorBearingChangedListener { b ->
                        // デモ中の方位もデモループ側で1m更新に同期させる。
                        if (!demoModeState.value) {
                            val prevH = heading
                            if (prevH >= 0 && angDiff(b, prevH) > 28.0) turningUntil = System.currentTimeMillis() + 500
                            // 止まっている・ごく低速のときは、向きがぐるぐる回って見えるのを防ぐため更新しない
                            if (speedMps > 1.2f) {
                                heading = b
                                if (follow && mapOrientationMode != 2) {
                                    m.mapboxMap.easeTo(
                                        CameraOptions.Builder().bearing(b)
                                            .pitch(if (mapOrientationMode == 1) 55.0 else 0.0).build(),
                                        MapAnimationOptions.Builder().duration(280).build()
                                    )
                                }
                            }
                        }
                    }
                    m.gestures.addOnMoveListener(object : OnMoveListener {
                        override fun onMoveBegin(d: MoveGestureDetector) {
                            follow = false
                            mapBrowseMode = true
                            mapBrowseMoving = true
                        }
                        // CameraChangedCallback updates projected overlays for every camera gesture.
                        override fun onMove(d: MoveGestureDetector): Boolean = false
                        override fun onMoveEnd(d: MoveGestureDetector) {
                            scope.launch {
                                var previous = m.mapboxMap.cameraState.center
                                repeat(10) {
                                    delay(150)
                                    val current = m.mapboxMap.cameraState.center
                                    if (dist(previous, current) < 1.5f) {
                                        mapBrowseCenter = current
                                        mapBrowseTick++
                                        camTick++
                                        mapBrowseMoving = false
                                        return@launch
                                    }
                                    previous = current
                                }
                                mapBrowseCenter = m.mapboxMap.cameraState.center
                                mapBrowseTick++
                                camTick++
                                mapBrowseMoving = false
                            }
                        }
                    })
                }
            })
            // Bind the listener to the Compose MapView lifetime so split-screen
            // changes and Activity recreation cannot leave a stale map callback.
            DisposableEffect(mv) {
                val map = mv?.mapboxMap
                var lastOverlayUpdateMs = 0L
                val subscription = map?.subscribeCameraChanged(CameraChangedCallback {
                    val nowMs = android.os.SystemClock.elapsedRealtime()
                    if (nowMs - lastOverlayUpdateMs >= 40L) {
                        lastOverlayUpdateMs = nowMs
                        camTick++
                    }
                })
                onDispose { subscription?.cancel() }
            }
            // 目的地候補のピンは候補画面だけに表示し、ルート選択画面では全て消す。
            if ((!useKenwoodMapUi || showFacilityList ||
                    (showKenwoodNameSearch && (kenwoodNamePage == "map" || kenwoodNamePage == "pin_actions"))) &&
                !showRouteOptions) {
                // 検索リストの全件は維持し、地図上のピン描画だけ最大40件に制限する。
                // 大量の施設検索結果を一度にMapboxへ渡してUIが詰まるのを防ぐ。
                nearbyPins.take(40).forEach { candidate ->
                    val candidateKey = "${candidate.point.longitude()},${candidate.point.latitude()}"
                    MapPinFlag(mv, candidate.point, camTick, me,
                        selected = candidateKey == focusedNearbyPinKey,
                        parking = candidate.featureType == "osm_parking",
                        kenwoodStyle = useKenwoodMapUi)
                }
            } else if (showRouteOptions && !mapBrowseMode && !mapBrowseMoving) {
                // ルート選択・乗り降りIC変更後プレビューでは、表示対象ルートの終点に目的地の旗を表示する。
                val previewRouteForFlag = selectedRoute ?: routeOptions.firstOrNull { it.kind == "推奨" } ?: routeOptions.firstOrNull()
                previewRouteForFlag?.pts?.lastOrNull()?.let { destination ->
                    MapFlag(mv, destination, Color(0xFFE53935), null, camTick, me)
                }
            }
            // 目的地ピンは地図操作中も地理座標に追従させる。
            // camTickをキーにカメラ移動のたびに画面座標を再計算する。
            if (showAlpineMapControls) route?.let { rt ->
                MapFlag(mv, rt.pts.last(), Color(0xFFE53935), null, camTick, me)
                rt.steps.drop(stepIdx).firstOrNull { isTurn(it) }?.let { nextTurn ->
                    MapTurnPointMarker(mv, nextTurn.loc, camTick, me)
                }
            }
            // 全国の名称に加え、選択ルート上でMapbox/OSMが返したSA/PAも地図に描画する。
            // 静的データと同じ施設なら静的側を残し、重複ラベルを出さない。
            val routeFacilitiesForMap = highwayFacilityLookup?.facilities.orEmpty().filter {
                // Every provider can return route-matched coordinates. Do not limit
                // marker enrichment to Mapbox/OSM: local MLIT and HighwayOrderedDS
                // records also carry progress and must promote their static labels.
                it.routeProgressMeters?.let { progress -> progress.isFinite() && progress >= 0.0 } == true &&
                    it.isHighwayMapLabelFacility()
            }
            val mapFacilitiesForDisplay = remember(mapHighwayFacilities, routeFacilitiesForMap) {
                mergeRouteMatchedMapHighwayFacilities(mapHighwayFacilities, routeFacilitiesForMap)
            }
            val visibleMapFacilities = remember(mapFacilitiesForDisplay, camTick, mapStyleTick, mv) {
                val view = mv
                val cameraState = runCatching { view?.mapboxMap?.cameraState }.getOrNull()
                if (view == null || cameraState == null) emptyList()
                else filterMapHighwayFacilitiesToViewport(
                    facilities = mapFacilitiesForDisplay,
                    centerLongitude = cameraState.center.longitude(),
                    centerLatitude = cameraState.center.latitude(),
                    zoom = cameraState.zoom,
                    widthPixels = view.width,
                    heightPixels = view.height,
                    bearingDegrees = cameraState.bearing,
                    pitchDegrees = cameraState.pitch
                )
            }
            val selectedMapFacility = highwayFacilityLookup?.facilities
                ?.getOrNull(selectedHighwayFacilityIndex)
            visibleMapFacilities.forEach { facility ->
                MapHighwayFacilityMarker(
                    mv = mv,
                    facility = facility,
                    selected = selectedMapFacility?.let { selected ->
                        areSameHighwayFacilitiesForMapSelection(selected, facility)
                    } == true,
                    tick = camTick,
                    gpsPoint = me,
                    onClick = {
                        val index = highwayFacilityLookup?.facilities
                            ?.indexOfFirst { candidate ->
                                areSameHighwayFacilitiesForMapSelection(candidate, facility)
                            } ?: -1
                        if (index >= 0) {
                            Sfx.play(Sfx.CLICK)
                            selectedHighwayFacilityIndex = index
                        }
                    }
                )
            }
            // 地図操作中は十字とズーム操作だけを残し、その他の地図UIを一時的に隠す。
            if (!mapBrowseMoving && !mapBrowseMode) {
            // MapView上には診断表示を置かず、親Boxの最前面に表示する
            if (inTunnel) Box(Modifier.fillMaxSize().background(Color(0xAA000000)))
            if (estimating && !demoMode) Image(
                painterResource(if (effectSoundProfile == "KENWOOD") R.drawable.alpine_puck_no_ring else R.drawable.alpine_puck), null,
                Modifier.size(64.dp).align(Alignment.Center)
                    .offset { IntOffset(0, (mv?.height ?: 0) * 15 / 100) }
            )
            if (showAlpineMapControls) route?.let { rt ->
                val t1 = camTick
                val t2 = me
                for ((i, v) in rt.vias.withIndex()) {
                    if (i < arrivedVia) continue
                    val num = if (rt.vias.size >= 2) (i + 2).toString() else null
                    MapFlag(mv, v.first, Color(0xFFFFC107), num, t1, t2)
                }
            }
            val routeForEntry = routeOptions.firstOrNull { it.kind == selectedRoute?.kind }
                ?: routeOptions.firstOrNull { it.kind == "推奨" }
                ?: routeOptions.firstOrNull()
            // 推奨ルートでも、実際に高速道路区間を通る場合だけ入口ICを表示する。
            // 「推奨」というルート種別だけでは高速道路利用の根拠にしない。
            // motorwayクラスが交差点属性に付かない場合でも、入口/出口ランプが
            // ルートに含まれていれば高速利用ルートとして入口IC欄を表示する。
            val usesHighway = routeForEntry?.steps?.any {
                it.highway || it.type == "on ramp" || it.type == "off ramp"
            } == true
            val showEntranceIcPanel = showRouteOptions && usesHighway
            // 案内文の文字列だけで判定せず、確認済み入口座標と選択ルートを照合する。
            val entranceIcName = if (showEntranceIcPanel) {
                if (icRoutePreview) selectedEntryIc?.name ?: verifiedEntranceIcName else verifiedEntranceIcName
            } else null
            if (showEntranceIcPanel) {
                Column(Modifier.align(Alignment.TopStart).zIndex(2f).padding(start = 8.dp, top = 8.dp)
                    .widthIn(min = 220.dp, max = 340.dp).background(Color(0xFF078C32), RoundedCornerShape(5.dp))
                    .border(2.dp, Color.White, RoundedCornerShape(5.dp)).padding(horizontal = 18.dp, vertical = 11.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.background(Color.White).padding(horizontal = 18.dp, vertical = 1.dp)) {
                        Text("入口", color = Color(0xFF075B25), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(Modifier.heightIn(min = 31.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (!entranceIcName.isNullOrBlank()) {
                            Text(entranceIcName, color = Color.White, fontSize = 23.sp,
                                fontWeight = FontWeight.Normal, maxLines = 2, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            if (showAlpineMapControls) Column(Modifier.align(Alignment.TopStart)
                .padding(start = 8.dp, top = if (showEntranceIcPanel) 112.dp else 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // 時計を隠しても同じ42dpの領域を確保し、案内中の到着時刻・距離を動かさない。
                if (!portraitDisplay && !showRouteOptions && !showSearch && showClock && !mapBrowseMode) {
                    Box(Modifier.width(if (carHeadUnitDisplay) 128.dp else 108.dp).height(if (carHeadUnitDisplay) 50.dp else 42.dp).background(Color(0xCC353535), RoundedCornerShape(7.dp))
                        .clickable { Sfx.play(Sfx.CLICK); showClock = false }
                        .padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                        Text(clock.format(Date(now)), color = Color.White, fontSize = if (carHeadUnitDisplay) 34.sp else 30.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    // 時計非表示中も、時計と同じサイズの空き領域を維持する。
                    Box(Modifier.width(if (carHeadUnitDisplay) 128.dp else 108.dp).height(if (carHeadUnitDisplay) 50.dp else 42.dp).clickable(enabled = !showClock && !showSearch && !showRouteOptions && !mapBrowseMode) {
                        Sfx.play(Sfx.CLICK); showClock = true
                    })
                }
                route?.let { r ->
                    val remainVias = r.vias.drop(arrivedVia)
                    val hasVia = remainVias.isNotEmpty()
                    val toVia = hasVia && !showDest
                    // 次の立ち寄り先(経由地 or 目的地)までの残り。区間ごとの距離・時間を積み上げる
                    val legIdx = arrivedVia
                    val startAlongOfLeg = (0 until legIdx).sumOf { r.legMeters.getOrElse(it) { 0.0 } }
                    val legLenHere = r.legMeters.getOrElse(legIdx) { r.meters }
                    val legSecHere = r.legSec.getOrElse(legIdx) { r.sec }
                    val remToStop = if (toVia) (startAlongOfLeg + legLenHere - myAlong).coerceAtLeast(0.0)
                        else (r.meters - myAlong).coerceAtLeast(0.0)
                    val remSToStop = if (toVia) { if (legLenHere > 0) legSecHere * remToStop / legLenHere else 0.0 }
                        else { if (r.meters > 0) r.sec * remToStop / r.meters else 0.0 }
                    Column(Modifier.background(Navy, RoundedCornerShape(6.dp))
                        .clickable { if (hasVia) { Sfx.play(Sfx.CLICK); showDest = !showDest } }.padding(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FlagIcon(if (toVia) Color(0xFFFFC107) else Color(0xFFE53935), 22.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(clock.format(Date(now + (remSToStop * 1000).toLong())),
                                color = Color(0xFF4FD8FF), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(if (remToStop >= 1000) "%.1fkm".format(remToStop / 1000) else "${remToStop.toInt()}m",
                            color = Color(0xFFFFB020), fontSize = 18.sp)
                    }
                }

            }
            }
            // 地図を閲覧・移動している間は、右上の案内ポップアップも時計と同期して隠す。
            if (showAlpineMapControls && route != null && !showRouteOptions && !showSearch && !mapBrowseMode && !mapBrowseMoving) {
                val upcomingTurns = route!!.steps.drop(stepIdx).filter { isTurn(it) }.take(2)
                Column(
                    Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    upcomingTurns.asReversed().forEachIndexed { index, turn ->
                        val isNext = index == upcomingTurns.lastIndex
                        val meters = (turn.along - myAlong).coerceAtLeast(0.0)
                        val distance = if (meters >= 1000.0) "%.1fkm".format(meters / 1000.0)
                            else "${((meters + 5.0) / 10.0).toInt() * 10}m"
                        val arrow = when (turn.modifier) {
                            "uturn" -> "↶"
                            "sharp left" -> "↙"; "sharp right" -> "↘"
                            "slight left" -> "↖"; "slight right" -> "↗"
                            "left" -> "↰"; "right" -> "↱"
                            else -> "↑"
                        }
                        Row(
                            Modifier.widthIn(min = if (isNext) 174.dp else 154.dp)
                                .height(54.dp)
                                .background(Navy, RoundedCornerShape(5.dp))
                                .border(2.dp, Color(0xFF73899B), RoundedCornerShape(5.dp))
                                .clickable { Sfx.play(Sfx.CLICK); dismissedIdx = -1 }
                                .padding(horizontal = if (isNext) 16.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Start
                        ) {
                            Text(arrow, color = Color(0xFF4FD8FF), fontSize = 29.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.width(if (isNext) 16.dp else 12.dp))
                            Text(distance, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1)
                        }
                    }
                }
            }
            LaunchedEffect(roadWarningDisplays, voiceOn) {
                if (voiceOn) {
                    val nowMs = android.os.SystemClock.elapsedRealtime()
                    for (warning in roadWarningDisplays) {
                        val lastSpokenAt = roadWarningSpokenAt[warning.eventKey] ?: 0L
                        if (nowMs - lastSpokenAt < 5 * 60 * 1000L) continue
                        val phrase = when (warning.kind) {
                            RoadWarningKind.LEVEL_CROSSING -> "この先、踏切です。"
                            RoadWarningKind.STOP -> "この先、一時停止です。"
                            RoadWarningKind.MERGE_LEFT -> "この先、左からの合流があります"
                            RoadWarningKind.MERGE_RIGHT -> "この先、右からの合流があります"
                            RoadWarningKind.LANE_REDUCTION -> "この先、車線数が減少します。"
                            RoadWarningKind.MERGE -> "この先、合流があります。"
                        }
                        roadWarningSpokenAt[warning.eventKey] = nowMs
                        sayRoadWarning(phrase, "road_warning_${warning.eventKey}")
                    }
                }
                val cutoff = android.os.SystemClock.elapsedRealtime() - 30 * 60 * 1000L
                roadWarningSpokenAt.entries.removeAll { it.value < cutoff }
            }

            // 地図エリア内に重ねるため、右パネル表示中も時計や案内ポップアップの位置は変えない。
            val roadWarningCanShow = showAlpineMapControls && !showRouteOptions && !showSearch && !mapBrowseMode && !mapBrowseMoving
            val roadWarningTurnCount = if (route != null && roadWarningCanShow) {
                route!!.steps.drop(stepIdx).filter { isTurn(it) }.take(2).size
            } else 0
            val roadWarningTop = if (roadWarningTurnCount > 0) {
                (12 + roadWarningTurnCount * 54 + (roadWarningTurnCount - 1) * 6 + 6).dp
            } else 12.dp
            val roadWarningSignSize = if (carHeadUnitDisplay) 128.dp else 108.dp
            if (roadWarningCanShow && roadWarningDisplays.isNotEmpty()) {
                Row(
                    Modifier.align(Alignment.TopEnd)
                        .padding(top = roadWarningTop, end = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    roadWarningDisplays.forEach { warning ->
                        val icon = when (warning.kind) {
                            RoadWarningKind.MERGE_LEFT -> R.drawable.road_sign_merge_left
                            RoadWarningKind.MERGE_RIGHT -> R.drawable.road_sign_merge_right
                            RoadWarningKind.LEVEL_CROSSING -> R.drawable.road_sign_level_crossing
                            RoadWarningKind.STOP -> R.drawable.road_sign_stop
                            RoadWarningKind.LANE_REDUCTION -> R.drawable.road_sign_lane_reduction
                            RoadWarningKind.MERGE -> R.drawable.road_sign_merge_generic
                        }
                        Box(Modifier.size(roadWarningSignSize).background(Color.Black)) {
                            Image(
                                painter = painterResource(id = icon),
                                contentDescription = when (warning.kind) {
                                    RoadWarningKind.MERGE_LEFT, RoadWarningKind.MERGE_RIGHT, RoadWarningKind.MERGE -> "合流注意"
                                    RoadWarningKind.LEVEL_CROSSING -> "踏切注意"
                                    RoadWarningKind.STOP -> "一時停止"
                                    RoadWarningKind.LANE_REDUCTION -> "車線数減少"
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            roadDirectionSign?.takeIf { roadWarningCanShow }?.let { sign ->
                RoadDirectionSignPanel(
                    sign = sign,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                )
            }

            if (mapBrowseMode && !showSearch && !showFacilityList && !showRouteOptions) {
                // 施設リスト中は左半分の地図領域の中央、それ以外は全画面中央に表示。
                // 施設リストが右半分を覆うため、見えている左半分の中央に十字を置く。
                val crosshairModifier = if (showFacilityList) {
                    Modifier.align(Alignment.CenterStart).fillMaxWidth(0.5f)
                } else {
                    Modifier.align(Alignment.Center).fillMaxWidth()
                }
                Box(crosshairModifier, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(38.dp).background(Color(0xAA182536), CircleShape)
                        .border(2.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                        Text("+", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Light)
                    }
                }
            }
            if (!mapBrowseMoving && mapBrowseMode && !showSearch && !showFacilityList) {
                val center = mapBrowseCenter ?: mv?.mapboxMap?.cameraState?.center
                val offsetMeters = if (center != null && me != null) dist(me!!, center).toInt() else 0
                val offsetLabel = if (offsetMeters >= 1000) "%.1fkm".format(offsetMeters / 1000.0) else "${offsetMeters}m"
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("現在地から $offsetLabel", color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.background(Color(0xCC182536), RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                            BrowseActionButton("登録", Color(0xFF7956B8), true) {
                                browseSavePoint = center
                                showBrowseSaveDialog = center != null
                            }
                            BrowseActionButton("周辺", Color(0xFFE28B32), true) {
                                mapBrowseCenter = center
                                searchStartsNearby = true
                                showSearch = true
                            }
                            BrowseActionButton("経由地", Color(0xFF159B83), route != null) {
                                val current = route
                                val point = center
                                if (current != null && point != null) {
                                    val vias = current.vias.drop(arrivedVia) + (point to "地図上の経由地")
                                    startRouteWithOptions(current.pts.last(), current.dest, vias, fromBrowse = true)
                                }
                            }
                            BrowseActionButton("目的地", Color(0xFF2386D8), true) {
                                center?.let { startRouteWithOptions(it, "地図上の地点", fromBrowse = true) }
                            }
                        }
                    }
                }
                Box(
                    Modifier.align(Alignment.TopEnd).padding(10.dp)
                        .size(width = 54.dp, height = 46.dp)
                        .background(Color(0xDD263548), RoundedCornerShape(7.dp))
                        .border(1.dp, Color.White, RoundedCornerShape(7.dp))
                        .clickable {
                            Sfx.play(Sfx.CLICK)
                            // ↩ボタンでも施設用十字と地図閲覧状態をまとめて解除する。
                            clearFacilityMapBrowseState()
                        },
                    contentAlignment = Alignment.Center
                ) { Text("↩", modifier = Modifier.offset(y = (-5).dp), color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold) }
            }
            if ((mapBrowseMode || !mapBrowseMoving) && showAlpineMapControls) {
                val density = LocalDensity.current.density
                val map = mv?.mapboxMap
                val camera = map?.cameraState
                val scaleTick = camTick
                val latRad = Math.toRadians(camera?.center?.latitude() ?: 0.0)
                // 画面上の100dpが地上で何mに相当するかをズーム・緯度から算出
                val scaleMeters = if (camera != null) {
                    (40075016.686 * kotlin.math.cos(latRad) * (100.0 * density) /
                        (512.0 * Math.pow(2.0, camera.zoom))).roundToInt().coerceAtLeast(1)
                } else 100
                val scaleText = if (scaleMeters >= 1000) {
                    if (scaleMeters % 1000 == 0) "${scaleMeters / 1000}km" else "%.1fkm".format(scaleMeters / 1000.0)
                } else "${scaleMeters}m"
                Column(
                    Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 86.dp),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    // 渋滞情報はAPI接続前のUI。通常時・案内時とも同じ位置に表示.
                    Column(Modifier.width(sideControlWidth).background(Color(0xE018202B), RoundedCornerShape(5.dp))
                        .border(1.dp, Blue, RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 5.dp)) {
                        Text("渋滞情報", color = Color(0xFF4FD8FF), fontSize = if (carHeadUnitDisplay) 15.sp else 13.sp, fontWeight = FontWeight.Bold)
                        Text("情報なし", color = Color.LightGray, fontSize = if (carHeadUnitDisplay) 13.sp else 11.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    // 2D進行方向→3D進行方向→2D北向きを順番に切り替える独自コンパス。
                    val compassIconRotation by animateFloatAsState(
                        targetValue = when (mapOrientationMode) { 0 -> 0f; 1 -> 90f; else -> 180f },
                        animationSpec = tween(420), label = "compass-mode-rotation"
                    )
                    Box(Modifier.width(sideControlWidth).height(30.dp)
                        .background(Color(0xE018202B), RoundedCornerShape(3.dp))
                        .clickable {
                            Sfx.play(Sfx.CLICK)
                            mapOrientationMode = (mapOrientationMode + 1) % 3
                            val mapNow = mv?.mapboxMap
                            if (mapNow != null) {
                                val cameraNow = mapNow.cameraState
                                val targetBearing = if (mapOrientationMode == 2) 0.0
                                    else heading.takeIf { it >= 0.0 } ?: cameraNow.bearing
                                val targetPitch = if (mapOrientationMode == 1) 55.0 else 0.0
                                mapNow.easeTo(
                                    CameraOptions.Builder().bearing(targetBearing).pitch(targetPitch).build(),
                                    MapAnimationOptions.Builder().duration(650).build()
                                )
                                camTick++
                            }
                        },
                        contentAlignment = Alignment.Center) {
                        androidx.compose.foundation.Canvas(Modifier.width(if (carHeadUnitDisplay) 74.dp else 66.dp).height(if (carHeadUnitDisplay) 24.dp else 22.dp)
                            .graphicsLayer { rotationZ = compassIconRotation }) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val rx = size.width * 0.43f
                            val ry = size.height * 0.40f
                            drawOval(Color(0xFF101820),
                                topLeft = Offset(cx - rx, cy - ry),
                                size = androidx.compose.ui.geometry.Size(rx * 2f, ry * 2f))
                            drawOval(Color(0xFFB8C5D1),
                                topLeft = Offset(cx - rx, cy - ry),
                                size = androidx.compose.ui.geometry.Size(rx * 2f, ry * 2f),
                                style = Stroke(width = 2.dp.toPx()))
                            for (i in 0 until 32) {
                                val angle = Math.toRadians(i * 11.25).toFloat()
                                val factor = if (i % 4 == 0) 0.72f else 0.84f
                                val x1 = cx + kotlin.math.sin(angle) * rx * factor
                                val y1 = cy - kotlin.math.cos(angle) * ry * factor
                                val x2 = cx + kotlin.math.sin(angle) * rx * 0.94f
                                val y2 = cy - kotlin.math.cos(angle) * ry * 0.94f
                                drawLine(Color(0xFFB8C5D1), Offset(x1, y1), Offset(x2, y2),
                                    strokeWidth = if (i % 4 == 0) 1.5.dp.toPx() else 0.7.dp.toPx())
                            }
                            val bearing = Math.toRadians(camera?.bearing ?: 0.0).toFloat()
                            val tip = Offset(cx + kotlin.math.sin(bearing) * rx * 0.72f,
                                cy - kotlin.math.cos(bearing) * ry * 0.72f)
                            val tail = Offset(cx - kotlin.math.sin(bearing) * rx * 0.42f,
                                cy + kotlin.math.cos(bearing) * ry * 0.42f)
                            drawLine(Color(0xFFFF4D45), Offset(cx, cy), tip, strokeWidth = 3.dp.toPx())
                            drawLine(Color(0xFFE2E8EF), Offset(cx, cy), tail, strokeWidth = 2.dp.toPx())
                            drawCircle(Color.White, radius = 2.dp.toPx(), center = Offset(cx, cy))
                        }
                        Text(when (mapOrientationMode) { 0 -> "2D"; 1 -> "3D"; else -> "N" },
                            color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 1.dp))
                    }
                    Spacer(Modifier.height(18.dp))
                    ScaleMapButton("広域表示", -1, scaleMeters, onStep = {
                        val m = mv?.mapboxMap
                        if (m != null) {
                            val cs = m.cameraState
                            val lat = Math.toRadians(cs.center.latitude())
                            val current = 40075016.686 * kotlin.math.cos(lat) * (100.0 * density) /
                                (512.0 * Math.pow(2.0, cs.zoom))
                            val target = current + 100.0
                            val zoom = kotlin.math.ln((40075016.686 * kotlin.math.cos(lat) * (100.0 * density)) /
                                (512.0 * target)) / kotlin.math.ln(2.0)
                            m.setCamera(CameraOptions.Builder().zoom(zoom.coerceIn(1.0, 22.0)).build())
                            camTick++
                        }
                    }, onLongStep = {
                        val m = mv?.mapboxMap
                        if (m != null) {
                            val cs = m.cameraState
                            val lat = Math.toRadians(cs.center.latitude())
                            val current = 40075016.686 * kotlin.math.cos(lat) * (100.0 * density) /
                                (512.0 * Math.pow(2.0, cs.zoom))
                            val target = current + 200.0
                            val zoom = kotlin.math.ln((40075016.686 * kotlin.math.cos(lat) * (100.0 * density)) /
                                (512.0 * target)) / kotlin.math.ln(2.0)
                            m.setCamera(CameraOptions.Builder().zoom(zoom.coerceIn(1.0, 22.0)).build())
                            camTick++
                        }
                    })
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.width(sideControlWidth), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(68.dp).background(Color(0xD91A2029), RoundedCornerShape(4.dp))
                            .border(1.dp, Color(0xFF8B9AA8), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(scaleText, color = Color.White, fontSize = if (carHeadUnitDisplay) 17.sp else 15.sp, fontWeight = FontWeight.Medium)
                                androidx.compose.foundation.Canvas(Modifier.width(54.dp).height(7.dp)) {
                                val y = size.height / 2f
                                drawLine(Color.White, Offset(2.dp.toPx(), y), Offset(size.width - 2.dp.toPx(), y), 2.dp.toPx())
                                drawLine(Color.White, Offset(2.dp.toPx(), 0f), Offset(2.dp.toPx(), size.height), 2.dp.toPx())
                                drawLine(Color.White, Offset(size.width - 2.dp.toPx(), 0f), Offset(size.width - 2.dp.toPx(), size.height), 2.dp.toPx())
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    ScaleMapButton("詳細表示", 1, scaleMeters, onStep = {
                        val m = mv?.mapboxMap
                        if (m != null) {
                            val cs = m.cameraState
                            val lat = Math.toRadians(cs.center.latitude())
                            val current = 40075016.686 * kotlin.math.cos(lat) * (100.0 * density) /
                                (512.0 * Math.pow(2.0, cs.zoom))
                            val target = (current - 100.0).coerceAtLeast(10.0)
                            val zoom = kotlin.math.ln((40075016.686 * kotlin.math.cos(lat) * (100.0 * density)) /
                                (512.0 * target)) / kotlin.math.ln(2.0)
                            m.setCamera(CameraOptions.Builder().zoom(zoom.coerceIn(1.0, 22.0)).build())
                            camTick++
                        }
                    }, onLongStep = {
                        val m = mv?.mapboxMap
                        if (m != null) {
                            val cs = m.cameraState
                            val lat = Math.toRadians(cs.center.latitude())
                            val current = 40075016.686 * kotlin.math.cos(lat) * (100.0 * density) /
                                (512.0 * Math.pow(2.0, cs.zoom))
                            val target = (current - 200.0).coerceAtLeast(10.0)
                            val zoom = kotlin.math.ln((40075016.686 * kotlin.math.cos(lat) * (100.0 * density)) /
                                (512.0 * target)) / kotlin.math.ln(2.0)
                            m.setCamera(CameraOptions.Builder().zoom(zoom.coerceIn(1.0, 22.0)).build())
                            camTick++
                        }
                    })
                }
            }            }
    }

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(1f)) {
            val portraitPanelHeight = maxHeight * 0.50f
            // 投影先の縦横比と実表示幅の両方から右パネル幅を決める。
            // 横長ほど地図を広く、縦に近い投影ほど右パネルを少し広くする。
            val projectionAspect = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
            val responsiveCarPanelFraction = when {
                projectionAspect >= 2.25f && maxWidth >= 1280.dp -> 0.31f
                projectionAspect >= 2.10f -> 0.33f
                projectionAspect >= 1.85f -> 0.35f
                projectionAspect >= 1.65f && maxWidth >= 900.dp -> 0.38f
                projectionAspect >= 1.45f -> 0.40f
                maxWidth >= 1280.dp -> 0.41f
                else -> 0.43f
            }
            val r = route
            val nextStep = r?.steps?.getOrNull(stepIdx)
            val dNext = if (nextStep != null && me != null) dist(me!!, nextStep.loc).toInt() else Int.MAX_VALUE
            // 現在の進捗位置に対応するStepだけで判定し、途中に挟まる一般道では解除する。
            val highwayModeActive = r?.isHighwayAtProgress(myAlong) == true
            val landscapePanelVisible = showAlpineMapControls && !mapBrowseMode && !mapBrowseMoving && (navPanelShow || highwayModeActive)
            // 車版のルート選択も右パネル幅を含めて同じ比率で分割し、地図とパネルの間に空白を作らない。
            val landscapeMapFraction = if (useKenwoodMapUi) 1f else when {
                carPackageCountdownUi && (landscapePanelVisible || showRouteOptions) -> 1f - responsiveCarPanelFraction
                carHeadUnitDisplay && (landscapePanelVisible || showRouteOptions) -> 1.55f / 2.55f
                else -> 0.50f
            }
            NavigationMapArea(
                if (portraitDisplay) {
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .height(if (portraitSplitLayout) portraitPanelHeight else maxHeight).clipToBounds()
                } else {
                    Modifier.align(Alignment.CenterStart).fillMaxHeight()
                        .fillMaxWidth(if (landscapePanelVisible || (showRouteOptions && !mapBrowseMode && !mapBrowseMoving)) landscapeMapFraction else 1f)
                        .clipToBounds()
                }
            )
            val panelStepIndexForDisplay = if (carPackageCountdownUi && !highwayModeActive) {
                carCountdownTargetStepIndex ?: stepIdx
            } else stepIdx
            val panelStepForDisplay = r?.steps?.getOrNull(panelStepIndexForDisplay) ?: nextStep
            if (showAlpineMapControls && !mapBrowseMoving && !mapBrowseMode && r != null &&
                (nextStep != null || panelStepForDisplay != null)
            ) {
                // キャンセル中もTurnMapをComposition内に保持し、再表示時にMapView/地図タイルを再生成しない。
                Column(
                    (if (portraitDisplay) {
                        Modifier.align(Alignment.TopCenter).fillMaxWidth()
                            .height(portraitPanelHeight)
                    } else {
                        Modifier.align(Alignment.CenterEnd)
                            .width(if (landscapePanelVisible) maxWidth * (1f - landscapeMapFraction) else 0.dp)
                            .fillMaxHeight()
                    }).padding(bottom = 0.dp)
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), Alignment.Center) {
                        if (highwayModeActive) {
                            HighwayFacilityPanel(
                                facilities = highwayFacilityLookup?.facilities.orEmpty(),
                                selectedIndex = selectedHighwayFacilityIndex,
                                onSelectedIndexChange = { selectedHighwayFacilityIndex = it },
                                modifier = Modifier.fillMaxSize(),
                                loading = highwayFacilityLoading,
                                lookupStatus = highwayFacilityLookup?.status,
                                currentProgressMeters = myAlong,
                                currentSpeedMetersPerSecond = speedMps.toDouble(),
                                plannedSecondsPerMeter = r.meters.takeIf { it.isFinite() && it > 0.0 }
                                    ?.let { r.sec / it },
                                lookupMessage = highwayFacilityLookup?.message,
                                // Homemade OSM road sketches are not Yahoo!/AgentNavi branch guidance.
                                // Keep the slot disabled until licensed junction illustration data is integrated.
                                junctionStep = null,
                                junctionDistanceMeters = dNext.takeIf { it in 1..3500 }
                            )
                        } else {
                            val turnStep = panelStepForDisplay ?: nextStep
                            if (turnStep != null) {
                                TurnMap(
                                    turnStep, me, r.pts, isNight, heading,
                                    landmarks[panelStepIndexForDisplay]?.second, myAlong, demoMode,
                                    currentAddress, carPackageCountdownUi, voiceCountdownCue
                                ) { dismissedIdx = panelStepIndexForDisplay }
                            }
                        }
                    }

                }
            } else if (showRouteOptions) {
                Column((if (portraitDisplay) {
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(portraitPanelHeight)
                } else {
                    Modifier.align(Alignment.CenterEnd).width(if (carHeadUnitDisplay) maxWidth * (1f - landscapeMapFraction) else 300.dp)
                        .fillMaxHeight()
                }).padding(bottom = if (showRouteOptions) 0.dp else 56.dp)
                    .background(Color(0xB8222935)).padding(if (portraitDisplay) 5.dp else 10.dp)) {
                    if (icRoutePreview) {
                        val preview = selectedRoute ?: routeOptions.firstOrNull()
                        Text("乗り降りIC変更", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 10.dp))
                        Text("入口ICまで一般道で走行し、入口ICから高速道路を利用します。",
                            color = Color.LightGray, fontSize = 12.sp)
                        Spacer(Modifier.height(18.dp))
                        Text("入口IC", color = Color(0xFFFFD36A), fontSize = 13.sp)
                        Text(preview?.vias?.firstOrNull()?.second ?: "選択した入口IC",
                            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp))
                        selectedExitIc?.let { facility ->
                            Text("出口IC：" + facility.name, color = Color.LightGray, fontSize = 14.sp,
                                modifier = Modifier.padding(top = 12.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        preview?.let { r ->
                            Text("目的地　" + r.dest, color = Color.White, fontSize = 14.sp)
                            Text("所要時間　" + formatRouteDuration(r.sec),
                                color = Color(0xFFFFD36A), fontSize = 16.sp,
                                modifier = Modifier.padding(top = 6.dp))
                            Text("距離　%.1f km".format(r.meters / 1000.0),
                                color = Color.White, fontSize = 14.sp,
                                modifier = Modifier.padding(top = 3.dp))
                        }
                        Box(
                            Modifier.fillMaxWidth().padding(top = 18.dp)
                                .background(Color(0xCC8A5B00), RoundedCornerShape(6.dp))
                                .clickable {
                                    Sfx.play(Sfx.CLICK)
                                    preview?.let {
                                        icRoutePreview = false
                                        chooseRoute(it)
                                    }
                                }.padding(vertical = 16.dp),
                            Alignment.Center
                        ) {
                            Text("案内開始", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        }
                        MapBtn("戻る", Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Sfx.play(Sfx.CLICK)
                            showRouteOptions = false
                            icRoutePreview = false
                            showGuidanceSettings = true
                        }
                    } else {
                    val chosen = selectedRoute ?: routeOptions.firstOrNull()
                    Text("ルート選択", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 8.dp))
                    Text("候補を選択してください", color = Color.LightGray, fontSize = 11.sp)
                    for (r2 in routeOptions) {
                        val color = previewColor(r2.kind)
                        val isSelected = chosen == r2
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                .background(if (isSelected) Color(0xCC66501B) else Color(0xA8303946),
                                    RoundedCornerShape(5.dp))
                                .border(if (isSelected) 2.dp else 1.dp,
                                    if (isSelected) color else Color(0xFF657080), RoundedCornerShape(5.dp))
                                .clickable { Sfx.play(Sfx.CLICK); selectedRoute = r2 }
                                .padding(9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.width(8.dp).height(48.dp).background(color, RoundedCornerShape(4.dp)))
                            Spacer(Modifier.width(9.dp))
                            val usesHighway = r2.steps.any {
                                it.highway || it.type == "on ramp" || it.type == "off ramp"
                            }
                            Column(Modifier.weight(1f)) {
                                // オレンジ枠は「推奨」固定。青枠はルート内に高速区間があれば「高速道路」。
                                Text(if (r2.kind == "推奨") "推奨" else if (usesHighway) "高速道路" else "一般道",
                                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text(formatRouteDuration(r2.sec), color = Color(0xFFFFD36A), fontSize = 13.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("%.1fkm".format(r2.meters / 1000), color = Color.White, fontSize = 17.sp)
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                                        Box(
                        Modifier.fillMaxWidth().padding(top = 6.dp)
                            .background(Color(0xCC8A5B00), RoundedCornerShape(6.dp))
                            .clickable {
                                Sfx.play(Sfx.CLICK)
                                chosen?.let { chooseRoute(it) }
                            }.padding(vertical = 14.dp),
                        Alignment.Center
                    ) {
                        Text("案内開始", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    }
                    MapBtn("戻る", Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        showRouteOptions = false
                        selectedRoute = null
                        if (routeOptionsFromBrowse) {
                            mapBrowseMode = true
                            mapBrowseCenter = mv?.mapboxMap?.cameraState?.center
                        }
                        routeOptionsFromBrowse = false
                    }
                    }
                }
            }
        }
        if (showAlpineMapControls && !mapBrowseMoving && !showRouteOptions && !mapBrowseMode && !showSearch) Row(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth(if (portraitDisplay) 1f else if (navPanelShow) { if (carHeadUnitDisplay) 0.61f else 0.18f } else 1f)
                .height(if (carHeadUnitDisplay) 82.dp else 72.dp).background(Brush.verticalGradient(listOf(Color(0xFF858585), Color(0xFF353535)))),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (navPanelShow && !portraitDisplay) {
                BarBtn("切替", sound = Sfx.CLICK) { navBarPattern = (navBarPattern + 1) % 4 }
                Box(Modifier.width(1.dp).height(46.dp).background(Color(0xFFBFC3C7)))
                when (navBarPattern) {
                    0 -> run {
                        val homeSrc = remember { MutableInteractionSource() }
                        val homePressed by homeSrc.collectIsPressedAsState()
                        val hasHome = prefs.getString("home_lat", null) != null
                        Box(Modifier.width(if (carHeadUnitDisplay) 92.dp else 80.dp).height(if (carHeadUnitDisplay) 82.dp else 72.dp)
                            .background(if (homePressed) Color(0xFFFFD700) else Color.Transparent)
                            .combinedClickable(interactionSource = homeSrc, indication = null,
                                onClick = {
                                    val la = prefs.getString("home_lat", null)?.toDoubleOrNull()
                                    val lo = prefs.getString("home_lng", null)?.toDoubleOrNull()
                                    if (la == null || lo == null) Toast.makeText(ctx, "自宅を長押しで現在地を登録", Toast.LENGTH_SHORT).show()
                                    else { Sfx.play(Sfx.CLICK); startRouteWithOptions(Point.fromLngLat(lo, la), "自宅") }
                                },
                                onLongClick = {
                                    Sfx.play(Sfx.LONGPRESS)
                                    me?.let { prefs.edit().putString("home_lat", "${it.latitude()}").putString("home_lng", "${it.longitude()}").apply()
                                        Toast.makeText(ctx, "自宅を登録しました", Toast.LENGTH_SHORT).show() }
                                }), Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                HomeIcon(Modifier.size(30.dp))
                                Text("自宅", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                    1 -> BarBtn("画面", sound = Sfx.CLICK) { showDisplayPicker = true }
                    2 -> run {
                        val naviPatternSrc = remember { MutableInteractionSource() }
                        val naviPatternPressed by naviPatternSrc.collectIsPressedAsState()
                        BarBtn("NAVI", sound = Sfx.CLICK) { if (demoMode) openMenuOrNavi(openNavi = true) else showSearch = true }
                    }
                    3 -> BarBtn("AUDIO", sound = Sfx.CLICK) { openMenuOrNavi() }
                }
            } else {
                BarBtn("AUDIO", sound = Sfx.MENU) {
                openMenuOrNavi()
            }
            Box(Modifier.width(1.dp).height(46.dp).background(Color(0xFFBFC3C7)))
            run {
                val songMode = carHeadUnitDisplay && showSongOnBar && nowPlaying.isNotEmpty()
                if (songMode) {
                    Box(Modifier.width(92.dp).height(82.dp)
                        .clickable {
                            Sfx.play(Sfx.CLICK)
                            activeMusicController(ctx)?.let { controller ->
                                if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                                    controller.transportControls.pause()
                                    musicIsPlaying = false
                                } else {
                                    controller.transportControls.play()
                                    musicIsPlaying = true
                                }
                            }
                        }, contentAlignment = Alignment.Center) {
                        Text(if (musicIsPlaying) "Ⅱ" else "▶", color = Color.White, fontSize = 31.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    val homeSrc = remember { MutableInteractionSource() }
                    val homePressed by homeSrc.collectIsPressedAsState()
                    val hasHome = prefs.getString("home_lat", null) != null
                    val homeBg = if (homePressed) { if (hasHome) Color(0xFFFFD700) else Color(0xFF555555) } else Color.Transparent
                    Box(Modifier.width(if (carHeadUnitDisplay) 92.dp else 80.dp).height(if (carHeadUnitDisplay) 82.dp else 72.dp).background(homeBg).combinedClickable(
                        interactionSource = homeSrc, indication = null,
                        onClick = {
                            val la = prefs.getString("home_lat", null)?.toDoubleOrNull(); val lo = prefs.getString("home_lng", null)?.toDoubleOrNull()
                            if (la == null || lo == null) { Toast.makeText(ctx, "自宅を長押しで現在地を登録", Toast.LENGTH_SHORT).show() }
                            else { Sfx.play(Sfx.CLICK); startRouteWithOptions(Point.fromLngLat(lo, la), "自宅") }
                        },
                        onLongClick = {
                            Sfx.play(Sfx.CLICK)
                            scope.launch { delay(500); Sfx.play(Sfx.LONGPRESS) }
                            me?.let { prefs.edit().putString("home_lat", "${it.latitude()}").putString("home_lng", "${it.longitude()}").apply()
                                Toast.makeText(ctx, "自宅を登録しました", Toast.LENGTH_SHORT).show() }
                        }), Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            HomeIcon(Modifier.size(30.dp))
                            Text("自宅", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
            Box(Modifier.width(1.dp).height(46.dp).background(Color(0xFFBFC3C7)))
            run {
                if (!portraitDisplay) {
                    val barEnabled = nowPlaying.isNotEmpty()
                    Box(Modifier.weight(1f).height(34.dp).offset(y = (-12).dp)
                        .padding(horizontal = 18.dp)
                        .background(Color(0xE6292929), RoundedCornerShape(3.dp))
                        .clickable {
                            if (barEnabled) { Sfx.play(Sfx.CLICK); showSongOnBar = !showSongOnBar }
                        }.padding(horizontal = 10.dp), Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            if (showSongOnBar && nowPlaying.isNotEmpty()) {
                                NaviIcon(Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("⇄", color = Color.White, fontSize = 12.sp)
                                Spacer(Modifier.width(3.dp))
                                Text("♪", color = Color.White, fontSize = 15.sp)
                            } else {
                                Text("♪", color = Color.White, fontSize = 15.sp)
                                Spacer(Modifier.width(3.dp))
                                Text("⇄", color = Color.White, fontSize = 12.sp)
                                Spacer(Modifier.width(3.dp))
                                NaviIcon(Modifier.size(15.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            val barText = if (showSongOnBar && nowPlaying.isNotEmpty()) nowPlaying
                                else currentRoadName.ifEmpty { currentAddress.ifEmpty { "現在地を取得中です" } }
                            Text(barText, color = Color.White, fontSize = 15.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    }
                } else {
                    // 縦画面では帯を非表示にするが、帯の幅は確保して下部ボタンの位置を変えない。
                    Spacer(Modifier.weight(1f).height(34.dp).padding(horizontal = 18.dp))
                }
            }
            Box(Modifier.width(1.dp).height(46.dp).background(Color(0xFFBFC3C7)))
            if (carHeadUnitDisplay && showSongOnBar && nowPlaying.isNotEmpty()) {
                Box(Modifier.width(92.dp).height(82.dp).clickable {
                    Sfx.play(Sfx.CLICK)
                    activeMusicController(ctx)?.transportControls?.skipToPrevious()
                }, contentAlignment = Alignment.Center) {
                    Text("⏮", color = Color.White, fontSize = 29.sp)
                }
            } else {
                BarBtn("現在地") {
                    follow = true
                    me?.let { point ->
                        mv?.let { view ->
                            val rightInset = if (!portraitDisplay && facilityListVisible.value) view.width.toDouble() * 0.5 else 0.0
                            view.mapboxMap.setCamera(CameraOptions.Builder().center(point)
                                .padding(navigationMapPadding(view, rightInset)).build())
                        }
                    }
                }
            }
            Box(Modifier.width(1.dp).height(46.dp).background(Color(0xFFBFC3C7)))
            if (carHeadUnitDisplay && showSongOnBar && nowPlaying.isNotEmpty()) {
                Box(Modifier.width(108.dp).height(82.dp).clickable {
                    Sfx.play(Sfx.CLICK)
                    activeMusicController(ctx)?.transportControls?.skipToNext()
                }, contentAlignment = Alignment.Center) {
                    Text("⏭", color = Color.White, fontSize = 29.sp)
                }
            } else {
                BarBtn("NAVI", sound = Sfx.MENU) { if (demoMode) openMenuOrNavi(openNavi = true) else showSearch = true }
            }
            }
        }
        if (useKenwoodMapUi) {
            val cameraStateForKenwood = mv?.mapboxMap?.cameraState
            val densityForKenwood = LocalDensity.current.density
            val centerLatForKenwood = Math.toRadians(cameraStateForKenwood?.center?.latitude() ?: 0.0)
            val scaleMetersForKenwood = if (cameraStateForKenwood != null) {
                (40075016.686 * kotlin.math.cos(centerLatForKenwood) * (100.0 * densityForKenwood) /
                    (512.0 * Math.pow(2.0, cameraStateForKenwood.zoom))).roundToInt().coerceAtLeast(1)
            } else 100
            val kenwoodRouteForTurns = route
            val nextTurnStepIndexForKenwood = kenwoodRouteForTurns?.steps?.let { steps ->
                steps.indices.firstOrNull { index ->
                    index >= stepIdx && isTurn(steps[index])
                }
            }
            val nextTurnForKenwood = nextTurnStepIndexForKenwood?.let {
                kenwoodRouteForTurns?.steps?.getOrNull(it)
            }
            // 次の次に曲がる地点も同じルート進行順から取得。直進ステップを誤って次矢印にしない。
            val nextNextTurnForKenwood = nextTurnStepIndexForKenwood?.let { index ->
                kenwoodRouteForTurns?.steps?.drop(index + 1)?.firstOrNull { isTurn(it) }
            }
            val turnMetersForKenwood = if (nextTurnForKenwood != null) {
                (nextTurnForKenwood.along - myAlong).coerceAtLeast(0.0).roundToInt()
            } else Int.MAX_VALUE
            // 案内距離は整数メートル単位で表示する。10m単位には丸めない。
            val roundedTurnMetersForKenwood = turnMetersForKenwood
            val turnDistanceForKenwood = if (roundedTurnMetersForKenwood == Int.MAX_VALUE) null else {
                if (roundedTurnMetersForKenwood >= 1000) "%.3f km".format(roundedTurnMetersForKenwood / 1000.0)
                else roundedTurnMetersForKenwood.toString() + " m"
            }
            var kenwoodWeather by remember { mutableStateOf<KenwoodWeatherForecast?>(null) }
            val destinationPointForKenwood = route?.pts?.lastOrNull()
            // 目的地未設定時は現在地を予報地点にする。0.01度単位に丸め、GPS更新ごとの再取得を防ぐ。
            val weatherPointForKenwood = (destinationPointForKenwood ?: me)?.let { point ->
                Point.fromLngLat(
                    Math.round(point.longitude() * 100.0) / 100.0,
                    Math.round(point.latitude() * 100.0) / 100.0
                )
            }
            val destinationWeatherKey = weatherPointForKenwood?.let {
                it.longitude().toString() + "," + it.latitude().toString()
            }
            LaunchedEffect(destinationWeatherKey) {
                kenwoodWeather = weatherPointForKenwood?.let { loadKenwoodWeatherForecast(it) }
            }
            KenwoodMapDashboard(
                searchMapMode = kenwoodDestinationMapMode,
                route = route,
                arrivedVia = arrivedVia,
                progressMeters = myAlong,
                now = now,
                currentSpeedKmh = (speedMps * 3.6f).roundToInt().coerceAtLeast(0),
                speedLimitText = "--",
                currentAddress = listOf(currentAddress, currentRoadName).filter { it.isNotBlank() }.joinToString(" "),
                currentPosition = me,
                headingDegrees = heading,
                cameraBearing = cameraStateForKenwood?.bearing ?: heading.coerceAtLeast(0.0),
                scaleMeters = scaleMetersForKenwood,
                roadWarnings = roadWarningDisplays,
                widgetVisibility = kenwoodWidgetProgress,
                onHideWidgets = { kenwoodWidgetsVisible = false },
                onShowWidgets = {
                    Sfx.play(Sfx.MENU)
                    kenwoodWidgetsVisible = true
                },
                onMenuClick = {
                    Sfx.play(Sfx.CLICK)
                    showMenu = true
                    showSearch = false
                },
                onCompassClick = {
                    mapOrientationMode = (mapOrientationMode + 1) % 3
                    val mapNow = mv?.mapboxMap
                    if (mapNow != null) {
                        val cameraNow = mapNow.cameraState
                        val targetBearing = if (mapOrientationMode == 2) 0.0
                            else heading.takeIf { it >= 0.0 } ?: cameraNow.bearing
                        val targetPitch = if (mapOrientationMode == 1) 55.0 else 0.0
                        mapNow.easeTo(
                            CameraOptions.Builder().bearing(targetBearing).pitch(targetPitch).build(),
                            MapAnimationOptions.Builder().duration(650).build()
                        )
                        camTick++
                    }
                },
                turnPlace = nextTurnForKenwood?.let(::kenwoodTurnPlaceLabel),
                turnDistance = turnDistanceForKenwood,
                turnPoint = nextTurnForKenwood?.loc,
                turnDistanceMeters = turnMetersForKenwood,
                turnModifier = nextTurnForKenwood?.modifier,
                turnNextModifier = nextNextTurnForKenwood?.modifier,
                weather = kenwoodWeather,
                isNight = isNight,
                musicTitle = musicTitle,
                musicAlbum = musicAlbum,
                musicArtist = musicArtist,
                musicArtwork = musicArtwork,
                musicPlaying = musicIsPlaying,
                spectrum = kenwoodSpectrum,
                musicRatio = kenwoodMusicRatio,
                onMusicRatioChange = { kenwoodMusicRatio = it },
                onZoomOut = {
                    mv?.mapboxMap?.let { map ->
                        val cs = map.cameraState
                        val lat = Math.toRadians(cs.center.latitude())
                        val current = 40075016.686 * kotlin.math.cos(lat) * (100.0 * densityForKenwood) /
                            (512.0 * Math.pow(2.0, cs.zoom))
                        val target = current + 100.0
                        val zoom = kotlin.math.ln((40075016.686 * kotlin.math.cos(lat) * (100.0 * densityForKenwood)) /
                            (512.0 * target)) / kotlin.math.ln(2.0)
                        map.setCamera(CameraOptions.Builder().zoom(zoom.coerceIn(1.0, 22.0)).build())
                        camTick++
                    }
                },
                onZoomIn = {
                    mv?.mapboxMap?.let { map ->
                        val cs = map.cameraState
                        val lat = Math.toRadians(cs.center.latitude())
                        val current = 40075016.686 * kotlin.math.cos(lat) * (100.0 * densityForKenwood) /
                            (512.0 * Math.pow(2.0, cs.zoom))
                        val target = (current - 100.0).coerceAtLeast(10.0)
                        val zoom = kotlin.math.ln((40075016.686 * kotlin.math.cos(lat) * (100.0 * densityForKenwood)) /
                            (512.0 * target)) / kotlin.math.ln(2.0)
                        map.setCamera(CameraOptions.Builder().zoom(zoom.coerceIn(1.0, 22.0)).build())
                        camTick++
                    }
                }
            )
        }
        if (portraitDisplay && showAlpineMapControls) {
            Row(
                Modifier.align(Alignment.TopStart).zIndex(100f).fillMaxWidth().height(52.dp)
                    .background(Color.Transparent).padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.width(108.dp).height(42.dp)
                        .background(if (showClock) Color(0x88353535) else Color.Transparent, RoundedCornerShape(7.dp))
                        .clickable { Sfx.play(Sfx.CLICK); showClock = !showClock },
                    contentAlignment = Alignment.Center
                ) {
                    if (showClock) {
                        Text(clock.format(Date(now)), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    } else {
                        // 非表示時は空欄のまま。「時計」などの代替文字は表示しない。
                        Spacer(Modifier.fillMaxSize())
                    }
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.weight(1f).height(34.dp)
                        .background(Color(0x99292929), RoundedCornerShape(3.dp))
                        .clickable { if (nowPlaying.isNotEmpty()) { Sfx.play(Sfx.CLICK); showSongOnBar = !showSongOnBar } }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        if (showSongOnBar && nowPlaying.isNotEmpty()) {
                            NaviIcon(Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("⇄", color = Color.White, fontSize = 12.sp)
                            Spacer(Modifier.width(3.dp))
                            Text("♪", color = Color.White, fontSize = 15.sp)
                        } else {
                            Text("♪", color = Color.White, fontSize = 15.sp)
                            Spacer(Modifier.width(3.dp))
                            Text("⇄", color = Color.White, fontSize = 12.sp)
                            Spacer(Modifier.width(3.dp))
                            NaviIcon(Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        val barText = if (showSongOnBar && nowPlaying.isNotEmpty()) nowPlaying
                            else currentRoadName.ifEmpty { currentAddress.ifEmpty { "現在地を取得中です" } }
                        Text(barText, color = Color.White, fontSize = 15.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
            }
        }
        LaunchedEffect(floatingNotice) {
            if (floatingNotice.isNotBlank()) {
                val shown = floatingNotice
                delay(3000)
                if (floatingNotice == shown) floatingNotice = ""
            }
        }
        if (showDisplayPicker) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Column(Modifier.fillMaxWidth(0.90f).background(Color(0xE91A2634), RoundedCornerShape(12.dp))
                    .border(1.5.dp, Color(0xFF8EA4B8), RoundedCornerShape(12.dp)).padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("画面表示", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("閉じる", color = Color(0xFFB8DFFF), fontSize = 14.sp,
                            modifier = Modifier.clickable { showDisplayPicker = false }.padding(6.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf(Triple("map", "地図表示", "通常の地図"), Triple("highway", "ハイウェイモード", "高速道路専用")).forEach { item ->
                            Column(Modifier.weight(1f).background(Color(0xCC0B1420), RoundedCornerShape(8.dp))
                                .border(1.dp, if (mapDisplayMode == item.first) Color(0xFF4FD8FF) else Color(0xFF526477), RoundedCornerShape(8.dp))
                                .clickable {
                                    when (item.first) {
                                        "map" -> { mapDisplayMode = "map"; showDisplayPicker = false }
                                        else -> {
                                            val highwaySteps = route?.steps.orEmpty().filter { it.highway }
                                            val active = highwaySteps.isNotEmpty() && myAlong >= highwaySteps.first().along && myAlong <= highwaySteps.last().along + 80.0
                                            if (active) { mapDisplayMode = "highway"; showDisplayPicker = false }
                                            else Toast.makeText(ctx, "一般道では利用できません\n高速道路で作動します", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                DisplayModePreview(item.first)
                                Spacer(Modifier.height(8.dp))
                                Text(item.second, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                Text(item.third, color = Color(0xFFB7C5D3), fontSize = 10.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
        if (floatingNotice.isNotBlank()) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.padding(top = maxHeight * 0.12f).fillMaxWidth(0.78f)
                        .background(Color(0xFF34434E), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFF6C7C87), RoundedCornerShape(8.dp))
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(floatingNotice, color = Color.White, fontSize = 21.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }

    if (showMenu && kenwoodSystemActive) {
        KenwoodSystemMenu(
            navigating = route != null,
            startPage = kenwoodMenuStartPage,
            onClose = { showMenu = false; kenwoodMenuStartPage = 0 },
            onSettings = {
                showMenu = false
                showSettings = true
            },
            onEndGuidance = {
                showMenu = false
                cancel()
            },
            onRoute = {
                showMenu = false
                if (routeOptions.isNotEmpty()) {
                    selectedRoute = route
                    showRouteOptions = true
                    follow = false
                } else {
                    floatingNotice = "ルート情報を取得できません"
                }
            },
            onDestinationSearch = {
                // KENWOOD専用名称検索画面へ直接遷移。ALPINE検索パネルは開かない。
                showMenu = false
                showSearch = false
                showKenwoodNameSearch = true
                kenwoodNamePage = "input"
                kenwoodNameQuery = ""
                kenwoodNameInputMode = "ひらがな"
                kenwoodNameFreeWordMode = false
                kenwoodNameSearchReady = false
                kenwoodNameBusy = false
                kenwoodNameMatchCount = 0
                kenwoodNameResults = emptyList()
                kenwoodNameSelected = null
                kenwoodNameSelectedIndex = 0
                kenwoodNameOrigin = me
                nearbyPins = emptyList()
                focusedNearbyPinKey = null
                kenwoodMenuStartPage = 2
            },
            onGuidanceSettings = {
                showMenu = false
                showGuidanceSettings = true
            },
            onAudioSection = { section ->
                showMenu = false
                if (onCarAudioSection != null) onCarAudioSection(section)
                else CarAudioPanelBridge.open(section)
            }
        )
    } else if (showMenu) {
        AlpineMainMenu(
            animateEntrance = !navPanelShow,
            onClose = { showMenu = false },
            onSettings = { showMenu = false; showSettings = true },
            onGuidanceSettings = { showMenu = false; showGuidanceSettings = true },
            onCarAudioSection = onCarAudioSection,
        )
    }

    if (showGuidanceSettings) {
        GuidanceSettingsScreen(
            isDemoMode = demoMode,
            onClose = { showGuidanceSettings = false },
            onDemo = {
                if (demoMode) {
                    // デモだけ停止。ルートと案内地点は保持して通常GPS案内へ戻す。
                    stopDemo()
                    floatingNotice = "デモ走行を終了しました"
                    showGuidanceSettings = false
                } else if (route != null) {
                    resetRouteState()
                    demoMode = true
                    estimating = true
                    floatingNotice = "デモ走行を開始します\n案内設定から終了できます"
                    mv?.location?.updateSettings { enabled = false }
                    showGuidanceSettings = false
                } else floatingNotice = "案内中のルートがありません"
            },
            onIcSettings = {
                icPattern = 1
                icPage = 0
                showGuidanceSettings = false
                showIcSettings = true
            }
        )
    }
    if (showIcSettings) {
        val routeIcList = orderFacilitiesAlongRoute(highwayFacilityLookup?.facilities.orEmpty())
            .filter { it.isUpcomingHighwayIc(myAlong) }
        IcSelectionScreen(
            facilities = routeIcList,
            pattern = icPattern,
            page = icPage,
            roadName = routeIcList.firstNotNullOfOrNull { it.roadName?.takeIf { name -> name.isNotBlank() } }
                ?: route?.steps?.firstOrNull { it.highway }?.label?.takeIf { it.isNotBlank() }
                ?: "高速道路",
            selectedEntry = selectedEntryIc,
            selectedExit = selectedExitIc,
            onPatternChange = { icPattern = it; icPage = 0 },
            onPageChange = { icPage = it },
            onSelect = { facility ->
                if (icPattern == 1) selectedEntryIc = facility else selectedExitIc = facility
            },
            onBack = { showIcSettings = false; showGuidanceSettings = true },
            onConfirm = {
                val activeRoute = route
                val entry = selectedEntryIc
                val exitFacility = selectedExitIc
                val entryPoint = entry?.let { facility ->
                    val lat = facility.latitude
                    val lon = facility.longitude
                    if (lat != null && lon != null) Point.fromLngLat(lon, lat) else null
                }
                if (activeRoute == null) {
                    floatingNotice = "ルート情報を取得できません"
                } else if (entry == null || entryPoint == null) {
                    floatingNotice = "入口ICを選択してください"
                } else if (!entry.isUpcomingHighwayIc(myAlong) ||
                    entry.routeProgressMeters?.let { routePointAtProgress(activeRoute, it) } == null
                ) {
                    floatingNotice = "選択した入口ICの進行方向を確認できません。ICを選び直してください"
                } else if (exitFacility != null && (
                    exitFacility.routeProgressMeters == null ||
                    exitFacility.routeProgressMeters <= entry.routeProgressMeters + 100.0 ||
                    routePointAtProgress(activeRoute, exitFacility.routeProgressMeters) == null
                )) {
                    floatingNotice = "出口ICは入口ICより先のICを選択してください"
                } else if (routeOptionsLoading) {
                    // 二重取得を防止
                } else {
                    // Use the matched along-route position rather than the source's
                    // representative IC coordinate, which may be hundreds of metres
                    // away from the actual carriageway/ramp.
                    val exitVia = exitFacility?.let { facility ->
                        routePointAtProgress(activeRoute, facility.routeProgressMeters!!)?.first
                            ?.let { point -> point to facility.name }
                    }
                    val requestId = ++routeRequestGeneration
                    routeOptionsLoading = true
                    showIcSettings = false
                    floatingNotice = "入口ICまで一般道のルートを検索しています"
                    scope.launch {
                        try {
                            val combined = runSuspendCatching {
                                fetchRouteViaEntranceIc(
                                    me ?: activeRoute.pts.first(),
                                    entryPoint,
                                    activeRoute,
                                    entry.routeProgressMeters!!,
                                    entry.name,
                                    token,
                                    listOfNotNull(exitVia)
                                )
                            }.onFailure { Log.e("RouteDebug", "IC route preview failed", it) }.getOrNull()
                            if (requestId != routeRequestGeneration || route !== activeRoute) return@launch
                            if (combined == null) {
                                floatingNotice = "入口IC経由のルートが見つかりません"
                                showGuidanceSettings = true
                            } else {
                                route = combined
                                resetRouteState()
                                drawRoute(combined)
                                routeOptions = listOf(combined)
                                selectedRoute = combined
                                routeOptionsFromBrowse = false
                                icRoutePreview = true
                                mapBrowseMode = false
                                mapBrowseMoving = false
                                mapBrowseCenter = null
                                follow = true
                                showRouteOptions = true
                                floatingNotice = "入口IC経由のルートを確認してください"
                            }
                        } finally {
                            if (requestId == routeRequestGeneration) routeOptionsLoading = false
                        }
                    }
                }
            }
        )
    }


    val settingsContent: @Composable () -> Unit = {
        AlpineSettingsScreen(
            dayMode = dayMode,
                landmarkSet = lmSet,
                landmarkOptions = LM.map { it.first to it.second },
                navigationVolume = navigationVolume,
                effectsVolume = effectsVolume,
                effectSoundProfile = effectSoundProfile,
                onClose = { showSettings = false },
                enableKenwoodSwipeClose = kenwoodSystemActive,
                onDayModeChange = { mode ->
                    dayMode = mode
                    prefs.edit().putString("daynight", mode).apply()
                },
                onLandmarkChange = { key, enabled ->
                    lmSet = if (enabled) lmSet + key else lmSet - key
                    prefs.edit().putString("lm", if (lmSet.size == LM.size) "ALL" else lmSet.joinToString(",")).apply()
                },
                onHomeLauncher = {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
                        .onFailure { Toast.makeText(ctx, "ホームアプリ設定を開けませんでした", Toast.LENGTH_SHORT).show() }
                },
                onNavigationVolumeChange = { value ->
                    navigationVolume = value.coerceIn(0f, 1f)
                    prefs.edit().putFloat("navigation_volume", navigationVolume).apply()
                    runCatching {
                        val player = MediaPlayer()
                        val guidePreviewRes = if (Sfx.isKenwood) R.raw.snd_guide_kenwood else R.raw.snd_guide
                        val afd = ctx.resources.openRawResourceFd(guidePreviewRes)
                        player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                        afd.close()
                        player.setVolume(navigationVolume.coerceIn(0f, 1f),
                            navigationVolume.coerceIn(0f, 1f))
                        player.setOnCompletionListener { mp ->
                            mp.release()
                            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, navigationVolume) }
                            tts.speak("この音量で案内します。", TextToSpeech.QUEUE_FLUSH, params, "settings_volume_preview")
                        }
                        player.prepare()
                        player.start()
                    }
                },
                onEffectsVolumeChange = { value ->
                    effectsVolume = value.coerceIn(0f, 1f)
                    prefs.edit().putFloat("effects_volume", effectsVolume).apply()
                    Sfx.setVolume(effectsVolume)
                    Sfx.play(Sfx.MENU)
                },
                onEffectSoundProfileChange = { value ->
                    effectSoundProfile = if (value == "KENWOOD") "KENWOOD" else "ALPINE"
                    prefs.edit().putString("effect_sound_profile", effectSoundProfile).apply()
                    Sfx.setProfile(effectSoundProfile)
                },
                onUiClick = { Sfx.play(Sfx.CLICK) }
            )
    }
    if (kenwoodSystemActive) {
        androidx.compose.animation.AnimatedVisibility(
            visible = showSettings,
            enter = androidx.compose.animation.slideInVertically(
                animationSpec = tween(420)
            ) { -it } + androidx.compose.animation.fadeIn(animationSpec = tween(260)),
            exit = androidx.compose.animation.slideOutVertically(
                animationSpec = tween(420)
            ) { -it } + androidx.compose.animation.fadeOut(animationSpec = tween(200))
        ) {
            settingsContent()
        }
    } else if (showSettings) {
        settingsContent()
    }

    if (showLm) {
        AlertDialog(onDismissRequest = { showLm = false },
            title = { Text("ランドマークの設定") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for ((key, label, _) in LM) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = key in lmSet, onCheckedChange = { on ->
                                lmSet = if (on) lmSet + key else lmSet - key
                                prefs.edit().putString("lm", if (lmSet.size == LM.size) "ALL" else lmSet.joinToString(",")).apply()
                            })
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { Sfx.play(Sfx.CLICK); showLm = false }) { Text("閉じる") } })
    }

    if (showBrowseSaveDialog) {
        AlertDialog(
            onDismissRequest = { showBrowseSaveDialog = false; browseSavePoint = null },
            title = { Text("登録地点", color = Color.White, fontWeight = FontWeight.Bold) },
            text = { Text("この地点の登録先を選択してください", color = Color(0xFFD5DCE4)) },
            containerColor = Color(0xFF1D2735),
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        Sfx.play(Sfx.CLICK)
                        browseSavePoint?.let { p ->
                            val count = prefs.getInt("map_saved_place_count", 0)
                            prefs.edit()
                                .putString("map_saved_place_${count}_lat", p.latitude().toString())
                                .putString("map_saved_place_${count}_lon", p.longitude().toString())
                                .putString("map_saved_place_${count}_name", "登録地点 ${count + 1}")
                                .putString("map_saved_place_${count}_address", "")
                                .putString("map_saved_place_${count}_reading", "")
                                .putString("map_saved_place_${count}_phone", "")
                                .putString("map_saved_place_${count}_memo", "")
                                .putString("map_saved_place_${count}_marker", "📍")
                                .putString("map_saved_place_${count}_category", "特別")
                                .putInt("map_saved_place_count", count + 1).apply()
                            scope.launch {
                                val address = runSuspendCatching { reverseGeocode(p, token) }.getOrNull()?.let { cleanAddress(it) }.orEmpty()
                                if (address.isNotBlank()) prefs.edit()
                                    .putString("map_saved_place_${count}_name", address)
                                    .putString("map_saved_place_${count}_address", address).apply()
                            }
                        }
                        showBrowseSaveDialog = false
                        browseSavePoint = null
                        floatingNotice = "特別地点に登録しました"
                    }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                        modifier = Modifier.background(Color(0xFFB78A35), RoundedCornerShape(4.dp))) { Text("特別地点") }
                    TextButton(onClick = {
                        Sfx.play(Sfx.CLICK)
                        browseSavePoint?.let { p ->
                            val count = prefs.getInt("map_saved_place_count", 0)
                            prefs.edit()
                                .putString("map_saved_place_${count}_lat", p.latitude().toString())
                                .putString("map_saved_place_${count}_lon", p.longitude().toString())
                                .putString("map_saved_place_${count}_name", "登録地点 ${count + 1}")
                                .putString("map_saved_place_${count}_address", "")
                                .putString("map_saved_place_${count}_reading", "")
                                .putString("map_saved_place_${count}_phone", "")
                                .putString("map_saved_place_${count}_memo", "")
                                .putString("map_saved_place_${count}_marker", "📍")
                                .putString("map_saved_place_${count}_category", "その他")
                                .putInt("map_saved_place_count", count + 1).apply()
                            scope.launch {
                                val address = runSuspendCatching { reverseGeocode(p, token) }.getOrNull()?.let { cleanAddress(it) }.orEmpty()
                                if (address.isNotBlank()) prefs.edit()
                                    .putString("map_saved_place_${count}_name", address)
                                    .putString("map_saved_place_${count}_address", address).apply()
                            }
                        }
                        showBrowseSaveDialog = false
                        browseSavePoint = null
                        floatingNotice = "その他に登録しました"
                    }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                        modifier = Modifier.background(Color(0xFF40566D), RoundedCornerShape(4.dp))) { Text("その他") }
                }
            },
            dismissButton = { TextButton(onClick = { Sfx.play(Sfx.CLICK); showBrowseSaveDialog = false; browseSavePoint = null }) { Text("キャンセル", color = Color.LightGray) } }
        )
    }

    if (showSearch && (carHeadUnitDisplay || !(showFacilityList && mapBrowseMoving))) {
        // 車版では地図ドラッグ中だけ検索/施設パネルを地図の背面へ移す。
        // Compositionから外さないことで、指を離した後も施設一覧のページ状態を維持する。
        Box(Modifier.fillMaxSize().zIndex(if (carHeadUnitDisplay && showFacilityList && mapBrowseMoving) -1f else 1f)) {
        AlpineSearchPanel(token, if (mapBrowseMode) (mapBrowseCenter ?: mv?.mapboxMap?.cameraState?.center) else me, route != null,
            {
                showSearch = false
                searchStartsNearby = false
                nearbyPins = emptyList()
                showFacilityList = false
                mapBrowseMode = false
                mapBrowseMoving = false
                mapBrowseCenter = null
                follow = true
                cancel()
                routeOptions = emptyList()
                selectedRoute = null
                showRouteOptions = false
                routeOptionsFromBrowse = false
            },
            {
                // ALPINE検索パネルを閉じる処理。KENWOOD名称検索は別画面で扱う。
                clearFacilityMapBrowseState()
                showSearch = false
                searchStartsNearby = false
            },
            { c -> startRouteWithOptions(c.point, c.name, keepSearchUntilRouteOptions = true) },
            { c -> clearFacilityMapBrowseState(); addVia(c.point, c.name); showSearch = false },
            {
                val lat = prefs.getString("home_lat", null)?.toDoubleOrNull()
                val lon = prefs.getString("home_lng", null)?.toDoubleOrNull()
                if (lat == null || lon == null) Toast.makeText(ctx, "自宅が登録されていません", Toast.LENGTH_SHORT).show()
                else {
                    clearFacilityMapBrowseState()
                    showSearch = false
                    startRouteWithOptions(Point.fromLngLat(lon, lat), "自宅")
                }
            },
            { found -> nearbyPins = found },
            if (searchStartsNearby) "nearby" else "menu",
            if (mapBrowseMode) "地図中央" else "現在地",
            { clearFacilityMapBrowseState(); showSearch = false; showSettings = true },
            onGuidanceSettings = { clearFacilityMapBrowseState(); showSearch = false; showGuidanceSettings = true },
            animateEntrance = !navPanelShow && !searchStartsNearby,
            nearbyCenter = if (mapBrowseMode) (mapBrowseCenter ?: mv?.mapboxMap?.cameraState?.center) else me,
            nearbySearchTick = mapBrowseTick,
            onResultsVisibility = { visible ->
                val wasVisible = showFacilityList
                showFacilityList = visible
                if (!wasVisible && visible) {
                    // 施設リストを開いた瞬間、現在地に最も近い検索結果ピンへ地図だけを移動。
                    // GPS座標(me)や現在地マーク自体は変更しない。
                    val currentPosition: Point? = me
                    val nearest: DestinationCandidate? = if (currentPosition != null) {
                        nearbyPins.minByOrNull { candidate: DestinationCandidate ->
                            dm(currentPosition, candidate.point)
                        }
                    } else {
                        nearbyPins.firstOrNull()
                    }
                    if (nearest != null) {
                        follow = false
                        mapBrowseMode = true
                        mapBrowseMoving = false
                        mapBrowseCenter = nearest.point
                        val view = mv
                        val rightInset = if (portraitDisplay) 0.0 else view?.width?.toDouble()?.times(0.5) ?: 0.0
                        view?.mapboxMap?.setCamera(CameraOptions.Builder().center(nearest.point)
                            .padding(EdgeInsets(0.0, 0.0, 0.0, rightInset)).build())
                        mapBrowseTick++
                        camTick++
                    }
                }
                if (wasVisible && !visible) {
                    // 施設リストを閉じたら十字UIと地図閲覧状態を必ず解除する。
                    mapBrowseMode = false
                    mapBrowseMoving = false
                    mapBrowseCenter = null
                    follow = true
                    val position = me
                    val view = mv
                    if (position != null && view != null) {
                        val lat = Math.toRadians(position.latitude())
                        val density = ctx.resources.displayMetrics.density.toDouble()
                        val zoom = kotlin.math.ln((40075016.686 * kotlin.math.cos(lat) * (100.0 * density)) /
                            (512.0 * 210.0)) / kotlin.math.ln(2.0)
                        view.mapboxMap.setCamera(CameraOptions.Builder().center(position)
                            .zoom(zoom.coerceIn(1.0, 22.0))
                            .padding(EdgeInsets(0.0, 0.0, 0.0, 0.0)).build())
                        camTick++
                    }
                }
            },
            onFocusCandidate = { candidate ->
                focusedNearbyPinKey = "${candidate.point.longitude()},${candidate.point.latitude()}"
                follow = false
                mapBrowseMode = true
                mapBrowseCenter = candidate.point
                // 検索結果全件のピンは維持し、選択地点だけを地図中央へ移動する。
                val view = mv
                // 右側の施設リストを避け、選択地点を左側地図の中心に投影する。
                val rightInset = if (!portraitDisplay && showFacilityList && view != null) view.width.toDouble() * 0.5 else 0.0
                view?.mapboxMap?.setCamera(CameraOptions.Builder().center(candidate.point)
                    .padding(EdgeInsets(0.0, 0.0, 0.0, rightInset)).build())
                mapBrowseTick++
                camTick++
            }
        )
        }
    }

    // KENWOOD名称検索専用UI。ALPINE検索パネルとは別レイヤー・別状態で表示する。
    if (showKenwoodNameSearch) {
            Box(Modifier.fillMaxSize().zIndex(1200f)) {
                when (kenwoodNamePage) {
                    "input" -> KenwoodNameSearchScreen(
                        query = kenwoodNameQuery,
                        inputMode = kenwoodNameInputMode,
                        freeWordMode = kenwoodNameFreeWordMode,
                        searchReady = kenwoodNameSearchReady && !kenwoodNameBusy,
                        matchCount = kenwoodNameMatchCount,
                        onBack = {
                            Sfx.play(Sfx.CLICK)
                            showKenwoodNameSearch = false
                            kenwoodMenuStartPage = 2
                            showMenu = true
                        },
                        onToggleFreeWord = {
                            kenwoodNameFreeWordMode = !kenwoodNameFreeWordMode
                            Sfx.play(Sfx.CLICK)
                        },
                        onToggleInput = {
                            val nextMode = if (kenwoodNameInputMode == "ひらがな") "カタカナ" else "ひらがな"
                            val converter = android.icu.text.Transliterator.getInstance(
                                if (nextMode == "カタカナ") "Hiragana-Katakana" else "Katakana-Hiragana"
                            )
                            kenwoodNameQuery = converter.transliterate(kenwoodNameQuery)
                            kenwoodNameInputMode = nextMode
                            kenwoodNameSearchReady = false
                            Sfx.play(Sfx.CLICK)
                        },
                        onKanaInput = { kana ->
                            val value = if (kenwoodNameInputMode == "カタカナ") {
                                android.icu.text.Transliterator.getInstance("Hiragana-Katakana").transliterate(kana)
                            } else kana
                            kenwoodNameQuery += value
                            kenwoodNameSearchReady = false
                        },
                        onBackspace = {
                            kenwoodNameQuery = kenwoodNameQuery.dropLast(1)
                            kenwoodNameSearchReady = false
                            Sfx.play(Sfx.CLICK)
                        },
                        onModifier = { modifier ->
                            val asHiragana = if (kenwoodNameInputMode == "カタカナ") {
                                android.icu.text.Transliterator.getInstance("Katakana-Hiragana").transliterate(kenwoodNameQuery)
                            } else kenwoodNameQuery
                            val adjusted = applyKanaModifier(asHiragana, modifier)
                            kenwoodNameQuery = if (kenwoodNameInputMode == "カタカナ") {
                                android.icu.text.Transliterator.getInstance("Hiragana-Katakana").transliterate(adjusted)
                            } else adjusted
                            kenwoodNameSearchReady = false
                            Sfx.play(Sfx.CLICK)
                        },
                        onSend = {
                            val term = kenwoodNameQuery.trim()
                            if (term.isBlank()) {
                                floatingNotice = "名称を入力してください"
                            } else if (!kenwoodNameBusy && !(kenwoodNameSearchReady && kenwoodNameQuery.trim() == term)) {
                                scope.launch {
                                    kenwoodNameBusy = true
                                    kenwoodNameSearchReady = false
                                    val found = runSuspendCatching { searchDestinations(term, me, token) }
                                        .onFailure { Log.e("KenwoodNameSearch", "Search failed", it) }
                                        .getOrDefault(emptyList())
                                        .sortedBy { candidate -> me?.let { dm(it, candidate.point) } ?: 0.0 }
                                    kenwoodNameResults = found
                                    kenwoodNameOrigin = me
                                    kenwoodNameMatchCount = found.size
                                    kenwoodNameSearchReady = true
                                    nearbyPins = found
                                    kenwoodNameBusy = false
                                    if (Sfx.isKenwood && found.isNotEmpty()) {
                                        repeat(minOf(found.size, 6)) {
                                            delay(112)
                                            Sfx.play(Sfx.PIN_SET)
                                        }
                                    }
                                    if (found.isEmpty()) floatingNotice = "候補が見つかりませんでした"
                                }
                            }
                        },
                        onSearch = {
                            if (kenwoodNameSearchReady && !kenwoodNameBusy) {
                                kenwoodNamePage = "results"
                                kenwoodNameOrigin = me
                                nearbyPins = kenwoodNameResults
                                Sfx.play(Sfx.CLICK)
                            }
                        }
                    )
                    "results" -> KenwoodNameResultsScreen(
                        results = kenwoodNameResults,
                        currentPosition = kenwoodNameOrigin ?: me,
                        onBack = { kenwoodNamePage = "input"; Sfx.play(Sfx.CLICK) },
                        onSelect = { candidate ->
                            val index = kenwoodNameResults.indexOfFirst {
                                it.point.longitude() == candidate.point.longitude() &&
                                    it.point.latitude() == candidate.point.latitude()
                            }.coerceAtLeast(0)
                            kenwoodNameSelectedIndex = index
                            kenwoodNameSelected = candidate
                            focusedNearbyPinKey = "${candidate.point.longitude()},${candidate.point.latitude()}"
                            nearbyPins = kenwoodNameResults
                            follow = false
                            mv?.mapboxMap?.setCamera(
                                CameraOptions.Builder().center(candidate.point).zoom(16.0).build()
                            )
                            camTick++
                            kenwoodNamePage = "map"
                            Sfx.play(Sfx.CLICK)
                        },
                        onAreaSelect = {
                            kenwoodNameResults.firstOrNull()?.let { candidate ->
                                val index = kenwoodNameResults.indexOf(candidate).coerceAtLeast(0)
                                kenwoodNameSelectedIndex = index
                                kenwoodNameSelected = candidate
                                focusedNearbyPinKey = "${candidate.point.longitude()},${candidate.point.latitude()}"
                                mv?.mapboxMap?.setCamera(
                                    CameraOptions.Builder().center(candidate.point).zoom(15.0).build()
                                )
                                camTick++
                                kenwoodNamePage = "map"
                            }
                        }
                    )
                    "map" -> kenwoodNameSelected?.let { candidate ->
                        KenwoodCandidateMapOverlay(
                            candidate = candidate,
                            currentPosition = kenwoodNameOrigin ?: me,
                            index = kenwoodNameSelectedIndex,
                            count = kenwoodNameResults.size,
                            onBack = { kenwoodNamePage = "results"; Sfx.play(Sfx.CLICK) },
                            onList = { kenwoodNamePage = "results"; Sfx.play(Sfx.CLICK) },
                            onPrevious = {
                                if (kenwoodNameResults.isNotEmpty()) {
                                    val index = (kenwoodNameSelectedIndex - 1 + kenwoodNameResults.size) % kenwoodNameResults.size
                                    kenwoodNameSelectedIndex = index
                                    kenwoodNameSelected = kenwoodNameResults[index]
                                    focusedNearbyPinKey = "${kenwoodNameResults[index].point.longitude()},${kenwoodNameResults[index].point.latitude()}"
                                    mv?.mapboxMap?.setCamera(CameraOptions.Builder()
                                        .center(kenwoodNameResults[index].point).zoom(16.0).build())
                                    camTick++
                                    Sfx.play(Sfx.CLICK)
                                }
                            },
                            onNext = {
                                if (kenwoodNameResults.isNotEmpty()) {
                                    val index = (kenwoodNameSelectedIndex + 1) % kenwoodNameResults.size
                                    kenwoodNameSelectedIndex = index
                                    kenwoodNameSelected = kenwoodNameResults[index]
                                    focusedNearbyPinKey = "${kenwoodNameResults[index].point.longitude()},${kenwoodNameResults[index].point.latitude()}"
                                    mv?.mapboxMap?.setCamera(CameraOptions.Builder()
                                        .center(kenwoodNameResults[index].point).zoom(16.0).build())
                                    camTick++
                                    Sfx.play(Sfx.CLICK)
                                }
                            },
                            onSelectPin = { kenwoodNamePage = "pin_actions"; Sfx.play(Sfx.CLICK) }
                        )
                    }
                    "pin_actions" -> kenwoodNameSelected?.let { candidate ->
                        KenwoodPinActionsOverlay(
                            candidate = candidate,
                            currentPosition = kenwoodNameOrigin ?: me,
                            onDestination = {
                                showKenwoodNameSearch = false
                                nearbyPins = emptyList()
                                focusedNearbyPinKey = null
                                startRouteWithOptions(candidate.point, candidate.name)
                            },
                            onDetails = { kenwoodNameShowDetails = true; Sfx.play(Sfx.CLICK) },
                            onRegister = {
                                val count = prefs.getInt("map_saved_place_count", 0)
                                prefs.edit()
                                    .putString("map_saved_place_${count}_lat", candidate.point.latitude().toString())
                                    .putString("map_saved_place_${count}_lon", candidate.point.longitude().toString())
                                    .putString("map_saved_place_${count}_name", candidate.name)
                                    .putString("map_saved_place_${count}_address", candidate.address)
                                    .putString("map_saved_place_${count}_reading", "")
                                    .putString("map_saved_place_${count}_phone", "")
                                    .putString("map_saved_place_${count}_memo", "")
                                    .putString("map_saved_place_${count}_marker", "📍")
                                    .putString("map_saved_place_${count}_category", "特別")
                                    .putInt("map_saved_place_count", count + 1).apply()
                                floatingNotice = "登録地点に保存しました"
                                Sfx.play(Sfx.CLICK)
                            },
                            onNearby = { kenwoodNameShowNearbyChooser = true },
                            onTraffic = {
                                trafficOverlayVisible = !trafficOverlayVisible
                                prefs.edit().putBoolean("traffic_overlay_visible", trafficOverlayVisible).apply()
                                floatingNotice = if (trafficOverlayVisible) "交通情報 ON" else "交通情報 OFF"
                                Sfx.play(Sfx.CLICK)
                            },
                            onClose = { kenwoodNamePage = "map"; Sfx.play(Sfx.CLICK) }
                        )
                    }
                }
            }
            if (kenwoodNameShowDetails) {
                val candidate = kenwoodNameSelected
                AlertDialog(
                    onDismissRequest = { kenwoodNameShowDetails = false },
                    containerColor = Color(0xFF1B2D82),
                    title = { Text(candidate?.name ?: "施設詳細", color = Color.White) },
                    text = {
                        Column {
                            Text(candidate?.address.orEmpty(), color = Color.White)
                            Text(candidate?.featureType.orEmpty(), color = Color(0xFF9DE8E8))
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { kenwoodNameShowDetails = false }) {
                            Text("閉じる", color = Color.White)
                        }
                    }
                )
            }
            if (kenwoodNameShowNearbyChooser) {
                AlertDialog(
                    onDismissRequest = { kenwoodNameShowNearbyChooser = false },
                    containerColor = Color(0xFF1B2D82),
                    title = { Text("周辺施設", color = Color.White) },
                    text = {
                        Column {
                            listOf(
                                "コンビニ" to "convenience_store",
                                "ガソリンスタンド" to "gas_station",
                                "スーパー" to "supermarket",
                                "レストラン" to "restaurant",
                                "駐車場" to "parking"
                            ).forEach { (label, category) ->
                                TextButton(onClick = {
                                    val origin = kenwoodNameSelected?.point
                                    kenwoodNameShowNearbyChooser = false
                                    if (origin != null) {
                                        kenwoodNameOrigin = origin
                                        scope.launch {
                                            kenwoodNameBusy = true
                                            val found = runSuspendCatching {
                                                searchNearbyDestinations(category, origin, token)
                                            }.getOrDefault(emptyList())
                                            kenwoodNameResults = found.sortedBy {
                                                dm(origin, it.point)
                                            }
                                            nearbyPins = kenwoodNameResults
                                            kenwoodNameSelected = null
                                            kenwoodNamePage = "results"
                                            kenwoodNameBusy = false
                                        }
                                    }
                                }) { Text(label, color = Color.White) }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { kenwoodNameShowNearbyChooser = false }) {
                            Text("閉じる", color = Color.White)
                        }
                    }
                )
            }
        }
    }

@Composable
private fun AlpineMainMenu(
    onClose: () -> Unit,
    onSettings: () -> Unit,
    onGuidanceSettings: () -> Unit,
    animateEntrance: Boolean = true,
    onCarAudioSection: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    // 車版も従来MENUの外部サイドバー＋独立パネル構造を使用する。
    // AUDIO source selection in ALPICar must stay within the current preview Activity.
    // phone版の表示・操作は既存分岐のまま維持する。
    AlpineMainMenuLegacyPhone(onClose, onSettings, onGuidanceSettings, animateEntrance, onCarAudioSection)
    return
    val displayConfig = LocalConfiguration.current
    val displayAspect = displayConfig.screenWidthDp.toFloat() / displayConfig.screenHeightDp.coerceAtLeast(1)
    val carHeadUnitDisplay = displayConfig.screenWidthDp >= 640 &&
        displayConfig.screenHeightDp >= 360 && displayAspect in 1.62f..1.95f
    val portraitDisplay = displayConfig.screenHeightDp > displayConfig.screenWidthDp
    val entries = listOf(
        Triple("Mirror Link", "↗", Color(0xFF35E4D0)),
        Triple("Bluetooth AUDIO", "ᛒ", Color(0xFFD66BFF)),
        Triple("SD", "SD", Color(0xFF1685FF)),
        Triple("電話帳", "☎", Color(0xFF28D76D)),
        Triple("開発中", "", Color(0xFFFF414B)),
        Triple("開発中", "", Color.White)
    )
    var overlayVisible by remember { mutableStateOf(false) }
    LaunchedEffect(animateEntrance) {
        overlayVisible = true
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (overlayVisible) 0xB8 / 255f else 0f)),
        contentAlignment = Alignment.Center
    ) {
        val panelShape = RoundedCornerShape(topStart = 0.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 0.dp)
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(if (portraitDisplay) 0.76f else 0.94f)
                .padding(start = if (portraitDisplay) 0.dp else 12.dp, end = 12.dp)
                .clip(panelShape)
                .background(Color(0xB81D2735), panelShape)
                .border(2.dp, Color(0xFF667D91), panelShape)
                .padding(if (carHeadUnitDisplay) 10.dp else 8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xB8202A38)).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("AUDIO", color = Color.White, fontSize = if (carHeadUnitDisplay) 22.sp else 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.width(if (carHeadUnitDisplay) 84.dp else 72.dp).height(if (carHeadUnitDisplay) 40.dp else 34.dp)
                        .border(1.dp, Color.White, RoundedCornerShape(4.dp))
                        .clickable { Sfx.play(Sfx.CLICK); onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("閉じる", color = Color.White, fontSize = if (carHeadUnitDisplay) 17.sp else 15.sp)
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
                for (rowIndex in 0..1) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        for (columnIndex in 0..2) {
                            val item = entries[rowIndex * 3 + columnIndex]
                            val (label, logo, accent) = item
                            val tileShape = RoundedCornerShape(10.dp)
                            Column(
                                Modifier.weight(1f).fillMaxHeight().padding(5.dp)
                                    .clip(tileShape)
                                    .background(Color(0xA0182433), tileShape)
                                    .border(if (carHeadUnitDisplay) 2.dp else 1.5.dp, accent, tileShape)
                                    .clickable {
                                        Sfx.play(Sfx.CLICK)
                                        val targetSection = when (label) {
                                            "Mirror Link" -> "MIRROR"
                                            "Bluetooth AUDIO" -> "MUSIC"
                                            "SD" -> "SD"
                                            "電話帳" -> "PHONE"
                                            else -> null
                                        }
                                        if (targetSection == null) {
                                            Toast.makeText(ctx, "この機能は開発中です", Toast.LENGTH_SHORT).show()
                                        } else {
                                            // In the ALPICar preview/projected NaviScreen, switch the AUDIO overlay in-place.
                                            // Only the ordinary phone app should launch the separate preview Activity.
                                            when {
                                                onCarAudioSection != null -> onCarAudioSection(targetSection)
                                                carHeadUnitDisplay -> CarAudioPanelBridge.open(targetSection)
                                                else -> runCatching {
                                                    ctx.startActivity(
                                                        Intent().setClassName(
                                                            "com.simoneluconi.betterauto",
                                                            "com.simoneluconi.betterauto.CarPreviewActivity"
                                                        ).putExtra("alpicar_initial_section", targetSection)
                                                    )
                                                }.onFailure {
                                                    Toast.makeText(ctx, "ALPICarプレビューを開けません。ALPICarを最新版に更新してください。", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    }
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                if (logo.isNotEmpty()) {
                                    Box(
                                        Modifier.size(if (carHeadUnitDisplay) 78.dp else 58.dp)
                                            .background(Color(0xFF07131D), RoundedCornerShape(12.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(logo, color = accent, fontSize = if (logo == "SD") 27.sp else 43.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Spacer(Modifier.size(if (carHeadUnitDisplay) 78.dp else 58.dp))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(label, color = Color.White, fontSize = if (carHeadUnitDisplay) 21.sp else 16.sp,
                                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(if (carHeadUnitDisplay) 52.dp else 44.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.weight(1f).fillMaxHeight().border(1.dp, Color.White, RoundedCornerShape(5.dp))
                        .clickable { Sfx.play(Sfx.CLICK); onSettings() },
                    contentAlignment = Alignment.Center
                ) { Text("⚙ 設定", color = Color.White, fontSize = if (carHeadUnitDisplay) 18.sp else 15.sp, fontWeight = FontWeight.Bold) }
                Box(
                    Modifier.weight(1f).fillMaxHeight().border(1.dp, Color.White, RoundedCornerShape(5.dp))
                        .clickable { Sfx.play(Sfx.CLICK); onGuidanceSettings() },
                    contentAlignment = Alignment.Center
                ) { Text("案内設定", color = Color.White, fontSize = if (carHeadUnitDisplay) 18.sp else 15.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun CarStreamingBrowserOverlay(
    title: String,
    url: String,
    onBackToAudio: () -> Unit,
    onNavi: () -> Unit
) {
    val context = LocalContext.current
    var backVisible by remember { mutableStateOf(true) }
    var customView by remember(url) { mutableStateOf<android.view.View?>(null) }
    var exitFullscreen by remember(url) { mutableStateOf<(() -> Unit)?>(null) }
    val webContainer = remember(url) { android.widget.FrameLayout(context) }
    var revealVersion by remember { mutableIntStateOf(0) }
    var currentTime by remember { mutableStateOf(SimpleDateFormat("H:mm", Locale.JAPAN).format(Date())) }
    val density = LocalDensity.current
    val backOffset by animateFloatAsState(
        targetValue = if (backVisible) 0f else with(density) { -180.dp.toPx() },
        animationSpec = tween(300),
        label = "streamingBackButton"
    )
    LaunchedEffect(Unit) {
        while (true) {
            currentTime = SimpleDateFormat("H:mm", Locale.JAPAN).format(Date())
            delay(1000)
        }
    }
    LaunchedEffect(revealVersion) {
        backVisible = true
        delay(3000)
        backVisible = false
    }
    val webView = remember(url) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(false)
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = WebViewClient()
            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: android.view.View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    (view.parent as? android.view.ViewGroup)?.removeView(view)
                    webContainer.removeView(this@apply)
                    webContainer.addView(view, android.widget.FrameLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    ))
                    customView = view
                    exitFullscreen = {
                        webContainer.removeView(view)
                        customView = null
                        webContainer.addView(this@apply, android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT
                        ))
                        callback?.onCustomViewHidden()
                        exitFullscreen = null
                    }
                }

                override fun onHideCustomView() {
                    exitFullscreen?.invoke()
                }

                // Widevine L3 の保護メディアID要求を、許可したHTTPS配信元に限って許可する。
                // マイク・カメラなど、その他のWeb権限は許可しない。
                override fun onPermissionRequest(request: PermissionRequest?) {
                    if (request == null) return
                    val origin = request.origin
                    val host = origin.host?.lowercase(Locale.ROOT).orEmpty()
                    val trustedDomains = listOf(
                        "youtube.com", "googlevideo.com", "primevideo.com", "amazon.com",
                        "disneyplus.com", "tver.jp", "dazn.com"
                    )
                    val trustedOrigin = origin.scheme.equals("https", ignoreCase = true) &&
                        trustedDomains.any { host == it || host.endsWith(".$it") }
                    val protectedMediaOnly = request.resources.filter {
                        it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                    }
                    if (trustedOrigin && protectedMediaOnly.isNotEmpty()) {
                        Log.d("ALPICarWebView", "Grant protected media ID to $host")
                        request.grant(protectedMediaOnly.toTypedArray())
                    } else {
                        Log.w("ALPICarWebView", "Deny WebView permission from $origin")
                        request.deny()
                    }
                }

                override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                    Log.d("ALPICarWebView", "WebView permission request canceled")
                }
            }
            setBackgroundColor(android.graphics.Color.BLACK)
            loadUrl(url)
        }
    }
    DisposableEffect(webView) {
        onDispose {
            CookieManager.getInstance().flush()
            webView.stopLoading()
            webView.destroy()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                if (webView.parent == null) webContainer.addView(webView, android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                ))
                webContainer
            },
            modifier = Modifier.fillMaxSize(),
            update = { }
        )
        androidx.activity.compose.BackHandler(enabled = customView != null) {
            exitFullscreen?.invoke()
        }
        // 画面最下端の細い領域だけでスワイプを検出し、Webサイト内の縦スクロールを妨げない。
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(44.dp)
                .pointerInput(Unit) {
                    var totalDrag = 0f
                    detectVerticalDragGestures(
                        onDragStart = { totalDrag = 0f },
                        onVerticalDrag = { change, dragAmount ->
                            totalDrag += dragAmount
                            change.consume()
                        },
                        onDragEnd = { if (kotlin.math.abs(totalDrag) > 18f) revealVersion++ }
                    )
                }
        )
        if (customView == null) Row(
            Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 8.dp)
                .graphicsLayer { translationX = backOffset },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier.background(Color(0xCC101820), RoundedCornerShape(5.dp))
                    .border(1.dp, Color.White, RoundedCornerShape(5.dp))
                    .clickable { Sfx.play(Sfx.CLICK); onBackToAudio() }
                    .padding(horizontal = 15.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("戻る", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                Modifier.background(Color(0xCC101820), RoundedCornerShape(5.dp))
                    .border(1.dp, Color.White, RoundedCornerShape(5.dp))
                    .padding(horizontal = 13.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(currentTime, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun StreamingServiceFavicon(domain: String) {
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, domain) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val endpoint = "https://www.google.com/s2/favicons?domain=$domain&sz=128"
                URL(endpoint).openStream().use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    if (icon != null) {
        Image(icon!!, contentDescription = domain, modifier = Modifier.fillMaxSize())
    } else {
        Text("▶", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun AlpineMainMenuLegacyPhone(
    onClose: () -> Unit,
    onSettings: () -> Unit,
    onGuidanceSettings: () -> Unit,
    animateEntrance: Boolean = true,
    onCarAudioSection: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val displayConfig = LocalConfiguration.current
    val displayAspect = displayConfig.screenWidthDp.toFloat() / displayConfig.screenHeightDp.coerceAtLeast(1)
    val carHeadUnitDisplay = displayConfig.screenWidthDp >= 640 &&
        displayConfig.screenHeightDp >= 360 && displayAspect in 1.62f..1.95f
    val portraitDisplay = displayConfig.screenHeightDp > displayConfig.screenWidthDp
    val sidebarWidth = if (carHeadUnitDisplay) 160.dp else 120.dp
    val mainPanelGap = if (carHeadUnitDisplay) 166.dp else 126.dp
    val pm = ctx.packageManager
    val isCarPackage = ctx.packageName != "com.example.alpinenavi"
    var category by remember { mutableStateOf("ソース") }
    var entranceStage by remember { mutableIntStateOf(0) }
    var overlayVisible by remember { mutableStateOf(false) }
    var activeStreaming by remember { mutableStateOf<Pair<String, String>?>(null) }
    val streamingServices = listOf(
        Triple("YouTube", "https://www.youtube.com", "youtube.com"),
        Triple("Amazonプライム", "https://www.primevideo.com/-/ja/", "primevideo.com"),
        Triple("Disney +", "https://www.disneyplus.com/ja-jp", "disneyplus.com"),
        Triple("TVer", "https://tver.jp/", "tver.jp"),
        Triple("DAZN", "https://www.dazn.com", "dazn.com"),
        Triple("道路情報", "https://www.jartic.or.jp/", "jartic.or.jp")
    )

    val launcherApps = remember {
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(pm).toString() }
    }
    val mediaPackages = remember {
        val musicCategory = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC), 0
        ).map { it.activityInfo.packageName }
        val mediaBrowserServices = pm.queryIntentServices(
            Intent("android.media.browse.MediaBrowserService"), 0
        ).mapNotNull { it.serviceInfo?.packageName }
        (musicCategory + mediaBrowserServices).toSet()
    }
    val visibleApps = remember(category, launcherApps, mediaPackages) {
        if (category == "ソース") launcherApps.filter { it.activityInfo.packageName in mediaPackages }
        else launcherApps
    }

    LaunchedEffect(animateEntrance) {
        if (animateEntrance) {
            overlayVisible = true
            kotlinx.coroutines.delay(375)
            entranceStage = 1
            kotlinx.coroutines.delay(375)
            entranceStage = 2
        } else {
            overlayVisible = true
            entranceStage = 2
        }
    }

    if (isCarPackage && activeStreaming != null) {
        val selected = activeStreaming!!
        CarStreamingBrowserOverlay(selected.first, selected.second,
            onBackToAudio = { activeStreaming = null; category = "ソース" },
            onNavi = { activeStreaming = null; onClose() })
        return
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(
            Color.Black.copy(alpha = if (animateEntrance) animateFloatAsState(
                if (overlayVisible) 0xB8 / 255f else 0f, tween(750), label = "mainMenuOverlayAlpha"
            ).value else if (overlayVisible) 0xB8 / 255f else 0f)
        ),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        // 目的地メニューの出現アニメーションを左右反転
        val startX = with(density) { -maxWidth.toPx() * 0.42f }
        val startY = with(density) { maxHeight.toPx() * 0.40f }
        val panelX = if (animateEntrance) animateFloatAsState(if (entranceStage >= 2) 0f else startX, tween(375), label = "mainMenuPanelX").value else 0f
        val panelY = if (animateEntrance) animateFloatAsState(if (entranceStage >= 1) 0f else startY, tween(375), label = "mainMenuPanelY").value else 0f
        val panelScale = if (animateEntrance) animateFloatAsState(if (entranceStage >= 2) 1f else 0.10f, tween(375), label = "mainMenuPanelScale").value else 1f

        Column(
            (if (portraitDisplay) Modifier.fillMaxWidth().fillMaxHeight(0.76f).align(Alignment.TopCenter)
             else Modifier.width(maxWidth - mainPanelGap).fillMaxHeight(0.94f).align(Alignment.CenterEnd))
                .graphicsLayer {
                    translationX = panelX
                    translationY = panelY
                    scaleX = panelScale
                    scaleY = panelScale
                    transformOrigin = TransformOrigin(0f, 1f)
                }
                .clip(RoundedCornerShape(topStart = 0.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 0.dp))
                .background(Color(0xB81D2735), RoundedCornerShape(topStart = 0.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 0.dp))
                .border(2.dp, Color(0xFF667D91), RoundedCornerShape(topStart = 0.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 0.dp))
        ) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xB8202A38)).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.width(if (carHeadUnitDisplay) 84.dp else 72.dp).height(if (carHeadUnitDisplay) 40.dp else 34.dp)
                        .border(1.dp, Color.White, RoundedCornerShape(4.dp))
                        .clickable { Sfx.play(Sfx.CLICK); onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("閉じる", color = Color.White, fontSize = if (carHeadUnitDisplay) 17.sp else 15.sp)
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.weight(1f).fillMaxHeight().padding(6.dp)) {
                    if (visibleApps.isEmpty() && !(isCarPackage && category == "アプリ")) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("アプリが見つかりません", color = Color.LightGray, fontSize = 16.sp)
                        }
                    } else {
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                            val tileSize = minOf(maxWidth / if (portraitDisplay) 2f else 3f,
                                maxHeight / if (portraitDisplay) 3f else 2f)
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(if (portraitDisplay) 2 else 3),
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(0.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                if (isCarPackage && category == "ソース") {
                                    val sourceEntries = listOf(
                                        Triple("Mirror Link", "↗", "MIRROR"),
                                        Triple("Bluetooth AUDIO", "ᛒ", "MUSIC"),
                                        Triple("SD", "SD", "SD"),
                                        Triple("電話帳", "☎", "PHONE"),
                                        Triple("DEVELOPMENT", "⚙", "DEV1"),
                                        Triple("DEVELOPMENT", "⚙", "DEV2")
                                    )
                                    items(sourceEntries) { entry ->
                                        val (label, logo, targetSection) = entry
                                        val accent = when (targetSection) {
                                            "MIRROR" -> Color(0xFF35E4D0)
                                            "MUSIC" -> Color(0xFFD66BFF)
                                            "SD" -> Color(0xFF1685FF)
                                            "PHONE" -> Color(0xFF28D76D)
                                            else -> Color(0xFFFF414B)
                                        }
                                        Box(Modifier.fillMaxWidth().height(tileSize), contentAlignment = Alignment.Center) {
                                            Column(
                                                Modifier.size(tileSize).padding(3.dp)
                                                    .background(Color(0xA0182433), RoundedCornerShape(7.dp))
                                                    .border(if (carHeadUnitDisplay) 2.dp else 1.dp, accent, RoundedCornerShape(7.dp))
                                                    .clickable {
                                                        Sfx.play(Sfx.CLICK)
                                                        when {
                                                            onCarAudioSection != null -> {
                                                                onCarAudioSection(targetSection)
                                                                onClose()
                                                            }
                                                            carHeadUnitDisplay -> {
                                                                CarAudioPanelBridge.open(targetSection)
                                                                onClose()
                                                            }
                                                            else -> runCatching {
                                                                ctx.startActivity(
                                                                    Intent().setClassName(
                                                                        "com.simoneluconi.betterauto",
                                                                        "com.simoneluconi.betterauto.CarPreviewActivity"
                                                                    ).putExtra("alpicar_initial_section", targetSection)
                                                                )
                                                            }.onFailure {
                                                                Toast.makeText(ctx, "ALPICarプレビューを開けません。ALPICarを最新版に更新してください。", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                    }.padding(8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Box(
                                                    Modifier.weight(1f).fillMaxWidth()
                                                        .background(Color(0xFF07131D), RoundedCornerShape(10.dp)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(logo, color = accent, fontSize = if (logo == "SD") 27.sp else 40.sp,
                                                        fontWeight = FontWeight.Bold)
                                                }
                                                Spacer(Modifier.height(8.dp))
                                                Text(label, color = Color.White, fontSize = if (carHeadUnitDisplay) 19.sp else 14.sp,
                                                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
                                            }
                                        }
                                    }
                                } else if (isCarPackage && category == "アプリ") {
                                    items(streamingServices) { service ->
                                        val (label, targetUrl, domain) = service
                                        Box(Modifier.fillMaxWidth().height(tileSize), contentAlignment = Alignment.Center) {
                                            Column(
                                                Modifier.size(tileSize).padding(3.dp)
                                                    .background(Color(0xA0182433), RoundedCornerShape(7.dp))
                                                    .border(if (carHeadUnitDisplay) 2.dp else 1.dp, Color(0xFF4C718C), RoundedCornerShape(7.dp))
                                                    .clickable {
                                                        Sfx.play(Sfx.CLICK)
                                                        activeStreaming = label to targetUrl
                                                    }.padding(8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Box(
                                                    Modifier.weight(1f).fillMaxWidth()
                                                        .background(Color(0xFF07131D), RoundedCornerShape(10.dp))
                                                        .padding(10.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    StreamingServiceFavicon(domain)
                                                }
                                                Spacer(Modifier.height(8.dp))
                                                Text(label, color = Color.White, fontSize = if (carHeadUnitDisplay) 19.sp else 14.sp,
                                                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
                                            }
                                        }
                                    }
                                } else {
                                    items(visibleApps, key = { it.activityInfo.packageName }) { app ->
                                        val label = app.loadLabel(pm).toString()
                                        val icon = remember(app) { app.loadIcon(pm).toBitmap(128, 128).asImageBitmap() }
                                        Box(Modifier.fillMaxWidth().height(tileSize), contentAlignment = Alignment.Center) {
                                            Column(
                                                Modifier.size(tileSize).padding(3.dp)
                                                    .background(Color(0xA0182433), RoundedCornerShape(7.dp))
                                                    .border(1.dp, Color(0xFF4C718C), RoundedCornerShape(7.dp))
                                                    .clickable {
                                                        Sfx.play(Sfx.CLICK)
                                                        pm.getLaunchIntentForPackage(app.activityInfo.packageName)?.let { ctx.startActivity(it) }
                                                        onClose()
                                                    }.padding(8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Image(icon, contentDescription = label, modifier = Modifier.weight(1f).fillMaxWidth())
                                                Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                                    maxLines = 2)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Column((if (portraitDisplay) Modifier.fillMaxWidth().fillMaxHeight(0.22f).align(Alignment.BottomStart)
            else Modifier.align(Alignment.CenterStart).width(sidebarWidth).fillMaxHeight(0.94f))
            .graphicsLayer {
                translationX = panelX
                translationY = panelY
                scaleX = panelScale
                scaleY = panelScale
                transformOrigin = TransformOrigin(1f, 1f)
            }
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 16.dp))
            .background(Color(0xA0182433), RoundedCornerShape(topStart = 16.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 16.dp))
            .border(2.dp, Color(0xFF667D91), RoundedCornerShape(topStart = 16.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 16.dp)).padding(6.dp)) {
            if (portraitDisplay) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    listOf("ソース", "アプリ").forEach { label ->
                        val selected = category == label
                        Column(Modifier.weight(1f).fillMaxHeight()
                            .background(if (selected) Color(0xCC805800) else Color(0xA8303B49), RoundedCornerShape(5.dp))
                            .border(1.dp, if (selected) Color(0xFFFFD36A) else Color(0xFF667D91), RoundedCornerShape(5.dp))
                            .clickable { Sfx.play(Sfx.CLICK); category = label },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(if (label == "ソース") "♫" else "▦", color = Color.White, fontSize = 22.sp)
                            Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()
                        .background(Color(0xA0182433), RoundedCornerShape(5.dp))
                        .border(1.dp, Color.White, RoundedCornerShape(5.dp))
                        .clickable { Sfx.play(Sfx.CLICK); onSettings() },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("⚙", color = Color.White, fontSize = 22.sp)
                        Text("設定", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
            Text(if (isCarPackage) "AUDIO" else "MENU", color = Color.White, fontSize = if (carHeadUnitDisplay) 20.sp else 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(8.dp))
            listOf("ソース", "アプリ").forEach { label ->
                val selected = category == label
                Column(
                    Modifier.fillMaxWidth().weight(1f)
                        .background(if (selected) Color(0xCC805800) else Color(0xA8303B49), RoundedCornerShape(6.dp))
                        .border(1.dp, if (selected) Color(0xFFFFD36A) else Color(0xFF667D91), RoundedCornerShape(6.dp))
                        .clickable { Sfx.play(Sfx.CLICK); category = label }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(if (label == "ソース") "♫" else "▦",
                        color = if (selected) Color.White else Color(0xFFB8C8D8), fontSize = if (carHeadUnitDisplay) 40.sp else 34.sp)
                    Text(label, color = Color.White, fontSize = if (carHeadUnitDisplay) 20.sp else 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier.fillMaxWidth().height(if (carHeadUnitDisplay) 48.dp else 44.dp)
                    .border(1.dp, Color.White, RoundedCornerShape(4.dp))
                    .clickable { Sfx.play(Sfx.CLICK); onSettings() },
                contentAlignment = Alignment.Center
            ) {
                Text("⚙ 設定", color = Color.White, fontSize = if (carHeadUnitDisplay) 18.sp else 16.sp, fontWeight = FontWeight.Bold)
            }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScaleMapButton(label: String, direction: Int, scaleMeters: Int, onStep: () -> Unit, onLongStep: () -> Unit = onStep) {
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val displayAspect = cfg.screenWidthDp.toFloat() / cfg.screenHeightDp.coerceAtLeast(1)
    val carHeadUnitDisplay = cfg.screenWidthDp >= 640 && cfg.screenHeightDp >= 360 &&
        displayAspect in 1.62f..1.95f
    val largeDisplay = cfg.smallestScreenWidthDp >= 600 || cfg.screenWidthDp >= 1000 || carHeadUnitDisplay
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var longPressConsumed by remember { mutableStateOf(false) }
    val currentOnLongStep by rememberUpdatedState(onLongStep)
    // 0.5秒押し続けたら長押し開始。その後は指を離すまで180ms間隔で繰り返す。
    LaunchedEffect(isPressed) {
        if (!isPressed) return@LaunchedEffect
        longPressConsumed = false
        delay(500)
        if (isPressed) {
            longPressConsumed = true
            Sfx.play(Sfx.LONGPRESS)
            while (isPressed) {
                currentOnLongStep()
                delay(180)
            }
        }
    }
    Box(Modifier.width(if (carHeadUnitDisplay) 104.dp else if (largeDisplay) 112.dp else 80.dp)
        .background(Color(0xE018202B), RoundedCornerShape(5.dp))
        .border(1.dp, Blue, RoundedCornerShape(5.dp))
        .clickable(
            interactionSource = interactionSource,
            indication = null
        ) {
            if (!longPressConsumed) {
                Sfx.play(Sfx.CLICK)
                onStep()
            }
        }
        .padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, color = Color(0xFF4FD8FF), fontSize = if (carHeadUnitDisplay) 16.sp else 14.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false)
    }
}

@Composable
fun MapBtn(t: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val displayAspect = cfg.screenWidthDp.toFloat() / cfg.screenHeightDp.coerceAtLeast(1)
    val carHeadUnitDisplay = cfg.screenWidthDp >= 640 && cfg.screenHeightDp >= 360 &&
        displayAspect in 1.62f..1.95f
    val pressed by src.collectIsPressedAsState()
    val txtColor = if (pressed) { if (enabled) Color.White else Color(0xFF777777) } else Color(0xFF4FD8FF)
    val bgColor = if (pressed && enabled) Color(0xFF7A5A00) else Navy
    Box(modifier.background(bgColor, RoundedCornerShape(6.dp)).border(1.dp, Blue, RoundedCornerShape(6.dp))
        .clickable(interactionSource = src, indication = null) {
            if (enabled) Sfx.play(Sfx.CLICK)
            onClick()
        }.padding(horizontal = if (carHeadUnitDisplay) 12.dp else 10.dp, vertical = if (carHeadUnitDisplay) 9.dp else 8.dp), Alignment.Center) {
        Text(t, color = txtColor, fontSize = if (carHeadUnitDisplay) 16.sp else 14.sp)
    }
}

@Composable
fun BarBtn(t: String, sound: Int = Sfx.CLICK, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val displayAspect = cfg.screenWidthDp.toFloat() / cfg.screenHeightDp.coerceAtLeast(1)
    val carHeadUnitDisplay = cfg.screenWidthDp >= 640 && cfg.screenHeightDp >= 360 &&
        displayAspect in 1.62f..1.95f
    if (t == "AUDIO" || t == "NAVI") {
        Box(
            Modifier.height(if (carHeadUnitDisplay) 82.dp else 72.dp)
                .width(if (carHeadUnitDisplay) 108.dp else 98.dp)
                .clickable(interactionSource = src, indication = null) {
                    if (sound >= 0 && enabled) Sfx.play(sound)
                    onClick()
                }
                .background(Color.White, RoundedCornerShape(1.dp)).padding(3.dp)
                .background(Brush.verticalGradient(listOf(Color(0xFF777777), Color(0xFF3C3C3C))), RoundedCornerShape(1.dp)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (t == "AUDIO") Text("♪", color = Color.White, fontSize = if (carHeadUnitDisplay) 31.sp else 27.sp, fontWeight = FontWeight.Bold)
                else NaviIcon(Modifier.size(if (carHeadUnitDisplay) 31.dp else 27.dp))
                Text(t, color = Color.White, fontSize = if (carHeadUnitDisplay) 15.sp else 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    } else {
        val bgColor = if (pressed) { if (enabled) Color(0xFFFFD700) else Color(0xFF555555) } else Color.Transparent
        Box(Modifier.height(if (carHeadUnitDisplay) 82.dp else 72.dp).background(bgColor).clickable(interactionSource = src, indication = null) {
            if (sound >= 0 && enabled) Sfx.play(sound)
            onClick()
        }.padding(horizontal = 14.dp), Alignment.Center) {
            Text(t, color = Color.White, fontSize = if (carHeadUnitDisplay) 17.sp else 15.sp)
        }
    }
}

@Composable
fun NaviIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        drawCircle(Color.White, radius = minOf(w, h) * 0.46f, style = Stroke(width = minOf(w, h) * 0.075f))
        val arrow = Path().apply {
            moveTo(w * 0.5f, h * 0.16f)
            lineTo(w * 0.79f, h * 0.82f)
            lineTo(w * 0.5f, h * 0.66f)
            lineTo(w * 0.21f, h * 0.82f)
            close()
        }
        drawPath(arrow, Color.White)
    }
}

@Composable
fun AudioIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val stemX = w * 0.62f
        drawLine(Color.White, Offset(stemX, h * 0.16f), Offset(stemX, h * 0.70f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        val flag = Path().apply {
            moveTo(stemX, h * 0.16f)
            lineTo(w * 0.88f, h * 0.27f)
            lineTo(w * 0.88f, h * 0.48f)
            lineTo(stemX, h * 0.38f)
            close()
        }
        drawPath(flag, Color.White)
        drawCircle(Color.White, radius = w * 0.17f, center = Offset(w * 0.34f, h * 0.76f))
    }
}

@Composable
fun HomeIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val roof = Path().apply {
            moveTo(w * 0.5f, h * 0.05f); lineTo(w * 0.98f, h * 0.48f); lineTo(w * 0.02f, h * 0.48f); close()
        }
        drawPath(roof, Color.White)
        val body = Path().apply {
            moveTo(w * 0.16f, h * 0.48f); lineTo(w * 0.84f, h * 0.48f); lineTo(w * 0.84f, h * 0.95f)
            lineTo(w * 0.60f, h * 0.95f); lineTo(w * 0.60f, h * 0.68f); lineTo(w * 0.40f, h * 0.68f)
            lineTo(w * 0.40f, h * 0.95f); lineTo(w * 0.16f, h * 0.95f); close()
        }
        drawPath(body, Color.White)
    }
}

// 地図のスタイルとルート線を先に用意してから、onReady で現在地マークなどを有効にする
/**
 * Show only meaningful congestion (moderate/heavy/severe) and closures.
 * Low/normal traffic is deliberately hidden so dense urban roads are not painted
 * green when there is no congestion. Yahoo's private endpoints are not accessed.
 */
private fun addYahooStyleTrafficOverlays(style: Style, trafficOverlayVisible: Boolean) {
    // Add each source independently. A previously-added source must not prevent
    // missing layers from being repaired after a partial style initialization.
    if (!style.styleSourceExists("alpine-live-traffic-source")) {
        style.addSource(
            vectorSource("alpine-live-traffic-source") {
                url("mapbox://mapbox.mapbox-traffic-v1")
            }
        )
    }
    if (!style.styleSourceExists("alpine-jartic-traffic-source")) {
        style.addSource(geoJsonSource("alpine-jartic-traffic-source") {})
    }
    if (!style.styleSourceExists("alpine-probe-traffic-source")) {
        style.addSource(geoJsonSource("alpine-probe-traffic-source") {})
    }

    val firstSymbolLayerId = style.styleLayers.firstOrNull { it.type == "symbol" }?.id
    if (style.styleLayers.none { it.id == "alpine-live-traffic-casing" }) {
        val layer = lineLayer("alpine-live-traffic-casing", "alpine-live-traffic-source") {
            sourceLayer("traffic")
            lineColor("#24313A")
            lineWidth(3.8)
            lineOpacity(0.78)
            lineCap(LineCap.ROUND)
            lineJoin(LineJoin.ROUND)
            minZoom(9.5)
            maxZoom(22.0)
        }
        if (firstSymbolLayerId != null) style.addLayerBelow(layer, firstSymbolLayerId) else style.addLayer(layer)
    }
    if (style.styleLayers.none { it.id == "alpine-live-traffic-line" }) {
        val layer = lineLayer("alpine-live-traffic-line", "alpine-live-traffic-source") {
            sourceLayer("traffic")
            lineColor("#F3D44A")
            lineWidth(2.4)
            lineOpacity(0.98)
            lineCap(LineCap.ROUND)
            lineJoin(LineJoin.ROUND)
            minZoom(9.5)
            maxZoom(22.0)
        }
        if (firstSymbolLayerId != null) style.addLayerBelow(layer, firstSymbolLayerId) else style.addLayer(layer)
    }
    if (style.styleLayers.none { it.id == "alpine-jartic-traffic-line" }) {
        val layer = lineLayer("alpine-jartic-traffic-line", "alpine-jartic-traffic-source") {
            lineColor("#E34A42")
            lineWidth(4.6)
            lineOpacity(1.0)
            lineCap(LineCap.ROUND)
            lineJoin(LineJoin.ROUND)
            minZoom(6.0)
            maxZoom(22.0)
        }
        if (firstSymbolLayerId != null) style.addLayerBelow(layer, firstSymbolLayerId) else style.addLayer(layer)
    }
    if (style.styleLayers.none { it.id == "alpine-probe-traffic-line" }) {
        val layer = lineLayer("alpine-probe-traffic-line", "alpine-probe-traffic-source") {
            lineColor("#E34A42")
            lineWidth(4.6)
            lineOpacity(1.0)
            lineCap(LineCap.ROUND)
            lineJoin(LineJoin.ROUND)
            minZoom(6.0)
            maxZoom(22.0)
        }
        if (firstSymbolLayerId != null) style.addLayerBelow(layer, firstSymbolLayerId) else style.addLayer(layer)
    }
    // Low/normal traffic is not a congestion warning. Only draw moderate,
    // heavy, severe and closed segments; otherwise dense urban maps become green
    // carpets even when there is no congestion.
    runCatching {
        val filter = Value.fromJson(
            """["any",
                ["==",["get","closed"],"yes"],
                ["in",["get","congestion"],["literal",["moderate","heavy","severe"]]]
            ]"""
        ).value ?: return@runCatching
        listOf("alpine-live-traffic-casing", "alpine-live-traffic-line").forEach { id ->
            style.setStyleLayerProperty(id, "filter", filter)
        }
    }.onFailure {
        Log.w("MapboxTraffic", "Could not apply congestion-only filter", it)
    }
    // Thin, zoom-responsive strokes prevent the traffic overlay from masking the
    // actual road geometry and junction markings.
    runCatching {
        Value.fromJson(
            """["interpolate",["linear"],["zoom"],
                9.5,1.25,12.0,1.9,15.0,2.8,18.0,3.6]"""
        ).value?.let {
            style.setStyleLayerProperty("alpine-live-traffic-line", "line-width", it)
        }
    }.onFailure {
        Log.w("MapboxTraffic", "Could not apply traffic line width", it)
    }
    runCatching {
        Value.fromJson(
            """["interpolate",["linear"],["zoom"],
                9.5,2.4,12.0,3.1,15.0,4.0,18.0,4.9]"""
        ).value?.let {
            style.setStyleLayerProperty("alpine-live-traffic-casing", "line-width", it)
        }
    }.onFailure {
        Log.w("MapboxTraffic", "Could not apply traffic casing width", it)
    }
    // Japanese navigation-map palette: yellow = moderate, orange = heavy, red = severe.
    runCatching {
        Value.fromJson(
            """["case",
                ["==",["get","closed"],"yes"],"#C51F35",
                ["match",["get","congestion"],
                    "moderate","#F3D44A",
                    "heavy","#F28A32",
                    "severe","#D93636",
                    "#F3D44A"
                ]
            ]"""
        ).value?.let {
            style.setStyleLayerProperty("alpine-live-traffic-line", "line-color", it)
        }
    }.onFailure {
        Log.w("MapboxTraffic", "Could not apply congestion colors", it)
    }
    runCatching {
        Value.fromJson(
            """["match",["get","closed"],
                "yes","#A91F2B",
                "#24313A"]"""
        ).value?.let {
            style.setStyleLayerProperty("alpine-live-traffic-casing", "line-color", it)
        }
    }.onFailure {
        Log.w("MapboxTraffic", "Could not apply closure casing", it)
    }

    Log.d(
        "MapboxTraffic",
        "Traffic overlay ready: source=${style.styleSourceExists("alpine-live-traffic-source")}, " +
            "line=${style.styleLayers.any { it.id == "alpine-live-traffic-line" }}, " +
            "visible=$trafficOverlayVisible, zoomRange=6..22"
    )
    setYahooStyleTrafficOverlayVisible(style, trafficOverlayVisible)
}

private fun setYahooStyleTrafficOverlayVisible(style: Style, visible: Boolean) {
    val value = Value.valueOf(if (visible) "visible" else "none")
    listOf(
        "alpine-live-traffic-casing",
        "alpine-live-traffic-line",
        "alpine-jartic-traffic-line",
        "alpine-probe-traffic-line"
    ).forEach { id ->
        if (style.styleLayers.any { it.id == id }) {
            runCatching { style.setStyleLayerProperty(id, "visibility", value) }
                .onFailure { Log.w("MapboxTraffic", "Could not change visibility for $id", it) }
        }
    }
}

private fun applyStyle(
    m: MapView,
    night: Boolean,
    pts: List<Point>,
    lm: Set<String>? = null,
    hideTextLabels: Boolean = false,
    kenwoodProfile: Boolean = false,
    trafficOverlayVisible: Boolean = true,
    onReady: () -> Unit = {}
) {
    // スタイル再読込後にもMapbox標準コンパスを表示させない。
    m.compass.enabled = false
    commonsBrandLogosEnabled = !kenwoodProfile
    m.mapboxMap.loadStyle(Style.MAPBOX_STREETS) { st ->
        m.compass.enabled = false
        Log.d("MapboxDebug", "Mapbox style loaded: ${Style.MAPBOX_STREETS}")
        if (kenwoodProfile) {
            colorizeKenwoodDynamic(st, night)
            applyBrandIconExpression(st)
        } else {
            colorize(st, night)
            // ALPINE選択中は従来どおりCommons掲載ロゴを使い、未対応ブランドはMapbox標準Makiへ。
            BRAND_LOGOS.forEach { logo -> loadBrandLogo(m, logo) }
        }
        labelsAndLandmarks(st, if (kenwoodProfile || lm?.size == LM.size) null else lm)
        // Congested road segments sit above road strokes and below road labels and route graphics.
        addYahooStyleTrafficOverlays(st, trafficOverlayVisible)
        if (hideTextLabels) {
            st.styleLayers.filter { it.type == "symbol" }.forEach { layer ->
                st.setStyleLayerProperty(layer.id, "text-opacity", Value(0.0))
            }
        }
        st.addSource(geoJsonSource("route") { if (pts.isNotEmpty()) geometry(LineString.fromLngLats(pts)) })
        st.addLayer(lineLayer("route-casing", "route") { lineColor("#0A3D91"); lineWidth(13.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND) })
        st.addLayer(lineLayer("route-line", "route") { lineColor("#1E9BFF"); lineWidth(8.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND) })
        // KENWOOD専用ルート線。一般道＝エメラルド＋濃緑、高速道路＝水色＋紺。
        st.addSource(geoJsonSource("route-kenwood-general") {})
        st.addLayer(lineLayer("route-kenwood-general-casing", "route-kenwood-general") {
            lineColor("#009B78"); lineWidth(13.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND)
        })
        st.addLayer(lineLayer("route-kenwood-general-line", "route-kenwood-general") {
            lineColor("#C8F04A"); lineWidth(8.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND)
        })
        st.addSource(geoJsonSource("route-kenwood-highway") {})
        st.addLayer(lineLayer("route-kenwood-highway-casing", "route-kenwood-highway") {
            lineColor("#1769D2"); lineWidth(13.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND)
        })
        st.addLayer(lineLayer("route-kenwood-highway-line", "route-kenwood-highway") {
            lineColor("#8DEBFF"); lineWidth(8.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND)
        })
        // KENWOOD専用レイヤーは初期状態では隠し、プロファイルに応じて切り替える。
        listOf(
            "route-kenwood-general-casing", "route-kenwood-general-line",
            "route-kenwood-highway-casing", "route-kenwood-highway-line"
        ).forEach { id ->
            st.setStyleLayerProperty(id, "visibility", Value.valueOf("none"))
        }
        // 全画面地図用。現在地マークの先端付近から目的地へ細いピンク線を引く。
        st.addSource(geoJsonSource("destination-guide") {})
        st.addLayer(lineLayer("destination-guide-line", "destination-guide") {
            lineColor("#FF4FA3"); lineWidth(2.5); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND)
        })
        st.addSource(geoJsonSource("lm") {})
        st.addLayer(circleLayer("lm-c", "lm") { circleColor("#FFC107"); circleRadius(7.0); circleStrokeColor("#222222"); circleStrokeWidth(1.5) })
        st.addSource(geoJsonSource("nearby-poi") {})
        // 検索結果の地点マークは Compose 側で住所メニューと同じ 📍 アイコンを表示する。
        // ルート選択画面の候補線は推奨1本・一般道1本だけを描画し、重複ソースを作らない。
        for ((id, color) in listOf("preview-rec" to "#FF8A1E", "preview-gen" to "#1E6BFF")) {
            st.addSource(geoJsonSource(id) {})
            // 候補線の縁取りと本線を同じ色系で描き、ルート選択カードの色と視認性を統一する。
            st.addLayer(lineLayer("$id-casing", id) { lineColor("#17212D"); lineWidth(11.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND) })
            st.addLayer(lineLayer("$id-line", id) { lineColor(color); lineWidth(7.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND) })
        }
        onReady()
    }
}

@Composable
private fun TurnPointMarker(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = 5.dp.toPx())
        for (i in 0 until 4) {
            drawArc(
                color = Color(0xFFFFA000),
                startAngle = i * 90f + 12f,
                sweepAngle = 54f,
                useCenter = false,
                style = stroke
            )
        }
    }
}

// Car版だけ動画の交差点カウントダウンUIを使用する。ALPINAVI(スマホ版)は従来のTurnMapを維持。
@Composable
fun TurnMap(
    step: Step, me: Point?, pts: List<Point>, night: Boolean, heading: Double,
    landmark: Point?, currentProgressMeters: Double, demoMode: Boolean, currentAddress: String,
    carPackageUi: Boolean = false,
    countdownCue: CountdownPanelCue = CountdownPanelCue.NONE,
    onCancel: () -> Unit
) {
    if (carPackageUi) {
        CarCountdownTurnPanel(step, me, currentProgressMeters, countdownCue, onCancel)
    } else {
        TurnMapLegacy(step, me, pts, night, heading, landmark, currentProgressMeters, demoMode, currentAddress, onCancel)
    }
}

private const val NAVIGATION_MAP_TOP_PADDING_FRACTION = 0.30f

@Composable
private fun CarCountdownTurnPanel(
    step: Step,
    me: Point?,
    currentProgressMeters: Double,
    countdownCue: CountdownPanelCue,
    onCancel: () -> Unit
) {
    val distNow = if (me != null) dist(me, step.loc) else 80f
    val guideColor = when {
        distNow >= 110f -> Color(0xFF20DCA0)
        distNow >= 30f -> Color(0xFFE6D92B)
        else -> Color(0xFFFF913C)
    }
    // Count/Next/Current is driven by the active voice step and its exact speech thresholds.
    val junctionWord = if (step.turnSignal) "信号" else "角"
    val isCurrentJunction = distNow < 30f
    val countdownLabel = when (countdownCue) {
        CountdownPanelCue.THIRD -> "3"
        CountdownPanelCue.SECOND -> "2"
        CountdownPanelCue.CURRENT -> "この$junctionWord"
        CountdownPanelCue.NEXT -> "次"
        CountdownPanelCue.NONE -> ""
    }
    val distanceMeters = ((distNow / 10f).roundToInt() * 10).coerceAtLeast(0)
    val isLeft = step.modifier.contains("left")
    val isRight = step.modifier.contains("right")
    // 右左折側の端だけを光らせる既存フェードはそのまま維持。
    val edgeBrush = Brush.horizontalGradient(
        when {
            isLeft -> listOf(guideColor.copy(alpha = 0.92f), guideColor.copy(alpha = 0.62f), guideColor.copy(alpha = 0.22f), Color.Transparent, Color.Transparent)
            isRight -> listOf(Color.Transparent, Color.Transparent, guideColor.copy(alpha = 0.22f), guideColor.copy(alpha = 0.62f), guideColor.copy(alpha = 0.92f))
            step.modifier == "uturn" -> listOf(guideColor.copy(alpha = 0.55f), guideColor.copy(alpha = 0.30f), Color.Transparent, guideColor.copy(alpha = 0.30f), guideColor.copy(alpha = 0.55f))
            else -> listOf(Color.Transparent, Color.Transparent)
        }
    )

    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))) {
        val scale = minOf(maxWidth.value / 350f, maxHeight.value / 470f).coerceIn(0.62f, 1.28f)
        val pad = (10f * scale).dp
        val headerHeight = (44f * scale).dp
        val laneHeight = (56f * scale).dp
        val signalHeight = (42f * scale).dp
        val footerHeight = (68f * scale).dp
        val countHeight = minOf(maxHeight * 0.34f, maxWidth * 0.36f).coerceIn(72.dp, 154.dp)

        // 案内UIの表示位置は変更前の位置を維持する。地図の現在地マークに合わせてUI全体を移動しない。
        val aboveCenterOffset = -(maxHeight * 0.045f)

        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF050912), Color(0xFF0B1426), Color(0xFF111B30))))
                .background(edgeBrush)
        )
        Column(
            Modifier.fillMaxSize().padding(horizontal = pad, vertical = pad * 0.75f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.fillMaxWidth().height(headerHeight)
                    .background(Color(0xFF45474F), RoundedCornerShape(6.dp))
                    .border(1.2.dp * scale, Color(0xFFE6E3DF), RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "交差点",
                    color = Color(0xFFF4F0EA),
                    fontSize = (25f * scale).sp,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            Spacer(Modifier.height((4f * scale).dp))
            Box(Modifier.fillMaxWidth().height(laneHeight), contentAlignment = Alignment.Center) {
                CarCountdownLaneGuidance(step.laneGuidance, step.modifier, scale)
            }
            if (step.turnSignal) {
                Box(Modifier.fillMaxWidth().height(signalHeight), contentAlignment = Alignment.Center) {
                    CarCountdownTrafficLight(scale)
                }
            } else {
                Spacer(Modifier.height((4f * scale).dp))
            }

            Box(Modifier.fillMaxWidth().weight(1f)) {
                CarCountdownDirectionArrow(
                    step.modifier,
                    guideColor,
                    Modifier.fillMaxSize().offset(y = aboveCenterOffset)
                )

                Row(
                    Modifier.fillMaxWidth().align(Alignment.Center)
                        .offset(y = aboveCenterOffset),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (countdownCue == CountdownPanelCue.CURRENT) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    countdownLabel,
                                    color = guideColor,
                                    style = androidx.compose.ui.text.TextStyle(
                                        drawStyle = Stroke(width = 4.5f * scale)
                                    ),
                                    fontSize = (53f * scale).sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    countdownLabel,
                                    color = Color(0xFFFFF8EE),
                                    fontSize = (53f * scale).sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        } else if (countdownCue == CountdownPanelCue.NONE) {
                            Spacer(Modifier.size(1.dp))
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (countdownCue == CountdownPanelCue.NEXT) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            "次",
                                            color = guideColor,
                                            style = androidx.compose.ui.text.TextStyle(drawStyle = Stroke(width = 4.2f * scale)),
                                            fontSize = (88f * scale).sp,
                                            fontWeight = FontWeight.Black
                                        )
                                        Text(
                                            "次",
                                            color = Color(0xFFFFF9F0),
                                            fontSize = (88f * scale).sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                    Text(
                                        "の$junctionWord",
                                        color = Color(0xFFE0D9D1),
                                        fontSize = (25f * scale).sp,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = (2f * scale).dp, top = (18f * scale).dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                } else {
                                    // 曲がる地点のカウント数字の専用フォントは変更しない。
                                    SevenSegmentNumber(
                                        countdownLabel,
                                        height = countHeight,
                                        fillColor = Color(0xFFF5F7ED),
                                        borderColor = guideColor,
                                        inactiveColor = Color.Transparent
                                    )
                                    Text(
                                        "個目の$junctionWord",
                                        color = Color(0xFFE0D9D1),
                                        fontSize = (24f * scale).sp,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = (8f * scale).dp, top = (18f * scale).dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 距離は独立した帯の中へ。キャンセルは帯の右上に置き、数字と重ねない。
            Box(
                Modifier.fillMaxWidth().height(footerHeight)
                    .background(Color(0xE90A192B), RoundedCornerShape(7.dp))
                    .border(1.5.dp * scale, guideColor.copy(alpha = 0.82f), RoundedCornerShape(7.dp))
            ) {
                if (isCurrentJunction) {
                    Text(
                        "ここです",
                        modifier = Modifier.align(Alignment.Center).padding(end = (84f * scale).dp),
                        color = Color.White,
                        fontSize = (31f * scale).sp,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                } else {
                    Row(
                        Modifier.align(Alignment.Center).padding(end = (88f * scale).dp)
                            .offset(y = (5f * scale).dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            distanceMeters.toString(),
                            color = guideColor,
                            fontSize = (43f * scale).sp,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            "m",
                            color = guideColor,
                            fontSize = (27f * scale).sp,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = (5f * scale).dp, top = (8f * scale).dp)
                        )
                    }
                }
                CarCountdownCancelBubble(
                    scale = scale,
                    onClick = onCancel,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(end = (5f * scale).dp, top = (3f * scale).dp)
                )
            }
        }
    }
}

@Composable
private fun CarCountdownLaneGuidance(
    lanes: List<RouteLane>,
    maneuverModifier: String,
    scale: Float
) {
    if (lanes.isEmpty()) {
        Text(
            "レーン情報なし",
            color = Color(0xFF8390A0),
            fontSize = (14f * scale).sp,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        return
    }
    val hasRecommendedLane = lanes.any { it.active == true }
    val preferredDirection = when {
        maneuverModifier.contains("left") -> maneuverModifier
        maneuverModifier.contains("right") -> maneuverModifier
        maneuverModifier == "straight" -> "straight"
        maneuverModifier == "uturn" -> "uturn"
        else -> ""
    }
    Row(
        Modifier.fillMaxWidth().height((54f * scale).dp),
        horizontalArrangement = Arrangement.spacedBy((2f * scale).dp)
    ) {
        lanes.forEach { lane ->
            val highlighted = if (hasRecommendedLane) lane.active == true else lane.valid
            val laneDirections = when {
                highlighted && !lane.validIndication.isNullOrBlank() ->
                    listOf(lane.validIndication)
                highlighted && preferredDirection in lane.indications ->
                    listOf(preferredDirection)
                else -> lane.indications
            }.filter { it != "none" }.take(2)
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .background(
                        if (highlighted) Color(0xFF126BD0) else Color(0xFF344357),
                        RoundedCornerShape((3f * scale).dp)
                    )
                    .border(
                        (1f * scale).dp,
                        if (highlighted) Color(0xFFE7F3FF) else Color(0xFF8291A3).copy(alpha = 0.72f),
                        RoundedCornerShape((3f * scale).dp)
                    )
                    .padding(horizontal = (2f * scale).dp, vertical = (4f * scale).dp),
                contentAlignment = Alignment.Center
            ) {
                if (laneDirections.isEmpty()) {
                    Text(
                        "—",
                        color = if (highlighted) Color.White else Color(0xFF8997A8),
                        fontSize = (16f * scale).sp,
                        fontFamily = FontFamily.SansSerif
                    )
                } else {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy((1f * scale).dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        laneDirections.forEach { direction ->
                            CarCountdownLaneArrow(
                                direction,
                                if (highlighted) Color.White else Color(0xFF91A0B2),
                                Modifier.weight(1f).fillMaxHeight()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CarCountdownLaneArrow(
    indication: String,
    color: Color,
    modifier: Modifier
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val shaft = minOf(w, h) * 0.13f
        val mirror = indication.contains("left")
        fun x(value: Float) = if (mirror) w * (1f - value) else w * value
        val path = Path()
        val head = Path()
        when {
            indication == "straight" -> {
                path.moveTo(x(0.5f), h * 0.93f)
                path.lineTo(x(0.5f), h * 0.30f)
                head.moveTo(x(0.22f), h * 0.40f)
                head.lineTo(x(0.5f), h * 0.08f)
                head.lineTo(x(0.78f), h * 0.40f)
                head.close()
            }
            indication == "uturn" -> {
                path.moveTo(x(0.72f), h * 0.94f)
                path.lineTo(x(0.72f), h * 0.34f)
                path.lineTo(x(0.32f), h * 0.34f)
                path.lineTo(x(0.32f), h * 0.72f)
                head.moveTo(x(0.10f), h * 0.72f)
                head.lineTo(x(0.32f), h * 0.96f)
                head.lineTo(x(0.54f), h * 0.72f)
                head.close()
            }
            indication.contains("slight") -> {
                path.moveTo(x(0.34f), h * 0.94f)
                path.lineTo(x(0.34f), h * 0.65f)
                path.lineTo(x(0.66f), h * 0.34f)
                head.moveTo(x(0.66f), h * 0.08f)
                head.lineTo(x(0.94f), h * 0.35f)
                head.lineTo(x(0.66f), h * 0.60f)
                head.close()
            }
            indication.contains("sharp") -> {
                path.moveTo(x(0.28f), h * 0.94f)
                path.lineTo(x(0.28f), h * 0.58f)
                path.lineTo(x(0.66f), h * 0.20f)
                head.moveTo(x(0.66f), h * 0.00f)
                head.lineTo(x(0.98f), h * 0.20f)
                head.lineTo(x(0.66f), h * 0.43f)
                head.close()
            }
            else -> {
                path.moveTo(x(0.28f), h * 0.94f)
                path.lineTo(x(0.28f), h * 0.45f)
                path.lineTo(x(0.72f), h * 0.45f)
                head.moveTo(x(0.72f), h * 0.16f)
                head.lineTo(x(0.99f), h * 0.45f)
                head.lineTo(x(0.72f), h * 0.74f)
                head.close()
            }
        }
        val style = Stroke(
            width = shaft,
            cap = StrokeCap.Square,
            join = androidx.compose.ui.graphics.StrokeJoin.Miter
        )
        drawPath(path, color, style = style)
        drawPath(head, color)
    }
}

@Composable
private fun CarCountdownRoadSigns(modifierCode: String, scale: Float) {
    Canvas(Modifier.width((126f * scale).dp).height((46f * scale).dp)) {
        val gap = size.width * 0.035f
        val tileWidth = (size.width - gap) / 2f
        val tileHeight = size.height * 0.92f
        val corner = androidx.compose.ui.geometry.CornerRadius(size.height * 0.08f)
        drawRoundRect(Color(0xFF34455E), Offset(0f, 0f), androidx.compose.ui.geometry.Size(tileWidth, tileHeight), corner)
        drawRoundRect(Color(0xFF70849A), Offset(0f, 0f), androidx.compose.ui.geometry.Size(tileWidth, tileHeight), corner,
            style = Stroke(width = 1.5f))
        drawRoundRect(Color(0xFF1767CF), Offset(tileWidth + gap, 0f), androidx.compose.ui.geometry.Size(tileWidth, tileHeight), corner)
        drawRoundRect(Color(0xFFEAF4FF), Offset(tileWidth + gap, 0f), androidx.compose.ui.geometry.Size(tileWidth, tileHeight), corner,
            style = Stroke(width = 1.8f))

        val muted = Color(0xFF9BA8B8)
        val active = Color.White
        // 左側の補助標識(直進＋分岐)。
        val lx = tileWidth * 0.30f
        val midY = tileHeight * 0.56f
        drawLine(muted, Offset(lx, tileHeight * 0.82f), Offset(lx, tileHeight * 0.22f), size.height * 0.12f, cap = StrokeCap.Square)
        drawLine(muted, Offset(lx, tileHeight * 0.22f), Offset(lx - tileWidth * 0.13f, tileHeight * 0.39f), size.height * 0.12f, cap = StrokeCap.Square)
        drawLine(muted, Offset(lx, tileHeight * 0.22f), Offset(lx + tileWidth * 0.13f, tileHeight * 0.39f), size.height * 0.12f, cap = StrokeCap.Square)
        drawLine(muted, Offset(tileWidth * 0.66f, midY), Offset(tileWidth * 0.66f, tileHeight * 0.28f), size.height * 0.12f, cap = StrokeCap.Square)
        drawLine(muted, Offset(tileWidth * 0.66f, tileHeight * 0.28f), Offset(tileWidth * 0.52f, tileHeight * 0.42f), size.height * 0.12f, cap = StrokeCap.Square)

        // 右側の青い標識は今回の曲がる方向を太い白線で表示。
        val ox = tileWidth + gap
        val path = Path().apply {
            when {
                modifierCode.contains("left") -> {
                    moveTo(ox + tileWidth * 0.78f, tileHeight * 0.84f)
                    lineTo(ox + tileWidth * 0.78f, tileHeight * 0.42f)
                    cubicTo(ox + tileWidth * 0.78f, tileHeight * 0.29f, ox + tileWidth * 0.69f, tileHeight * 0.23f, ox + tileWidth * 0.54f, tileHeight * 0.23f)
                    lineTo(ox + tileWidth * 0.30f, tileHeight * 0.23f)
                }
                modifierCode == "straight" || modifierCode.isBlank() -> {
                    moveTo(ox + tileWidth * 0.50f, tileHeight * 0.84f)
                    lineTo(ox + tileWidth * 0.50f, tileHeight * 0.26f)
                }
                else -> {
                    moveTo(ox + tileWidth * 0.23f, tileHeight * 0.84f)
                    lineTo(ox + tileWidth * 0.23f, tileHeight * 0.42f)
                    cubicTo(ox + tileWidth * 0.23f, tileHeight * 0.29f, ox + tileWidth * 0.32f, tileHeight * 0.23f, ox + tileWidth * 0.46f, tileHeight * 0.23f)
                    lineTo(ox + tileWidth * 0.70f, tileHeight * 0.23f)
                }
            }
        }
        drawPath(path, active, style = Stroke(width = size.height * 0.12f, cap = StrokeCap.Square))
        val head = Path().apply {
            when {
                modifierCode.contains("left") -> {
                    moveTo(ox + tileWidth * 0.30f, tileHeight * 0.23f)
                    lineTo(ox + tileWidth * 0.48f, tileHeight * 0.08f)
                    lineTo(ox + tileWidth * 0.48f, tileHeight * 0.38f)
                    close()
                }
                modifierCode == "straight" || modifierCode.isBlank() -> {
                    moveTo(ox + tileWidth * 0.50f, tileHeight * 0.08f)
                    lineTo(ox + tileWidth * 0.32f, tileHeight * 0.30f)
                    lineTo(ox + tileWidth * 0.68f, tileHeight * 0.30f)
                    close()
                }
                else -> {
                    moveTo(ox + tileWidth * 0.70f, tileHeight * 0.23f)
                    lineTo(ox + tileWidth * 0.52f, tileHeight * 0.08f)
                    lineTo(ox + tileWidth * 0.52f, tileHeight * 0.38f)
                    close()
                }
            }
        }
        drawPath(head, active)
    }
}

@Composable
private fun CarCountdownTrafficLight(scale: Float) {
    Canvas(Modifier.fillMaxWidth().height((48f * scale).dp)) {
        val h = size.height
        val centerX = size.width * 0.5f
        val housingWidth = (128f * scale).dp.toPx()
        val housingHeight = h * 0.72f
        val housingLeft = centerX - housingWidth * 0.5f
        // 信号機の下に、動画と同じ交差点の支柱と左側へ伸びる道路ライン。
        val roadY = h * 0.78f
        val support = Path().apply {
            moveTo(centerX - housingWidth * 0.15f, roadY)
            lineTo(centerX, h)
            lineTo(centerX + housingWidth * 0.15f, roadY)
            close()
        }
        drawPath(support, Color(0xFF737984).copy(alpha = 0.72f))
        val housingTop = h * 0.02f
        drawRoundRect(
            Color(0xFF111A29),
            Offset(housingLeft, housingTop),
            androidx.compose.ui.geometry.Size(housingWidth, housingHeight),
            androidx.compose.ui.geometry.CornerRadius(housingHeight * 0.42f)
        )
        drawRoundRect(
            Color(0xFF9AA8B6),
            Offset(housingLeft, housingTop),
            androidx.compose.ui.geometry.Size(housingWidth, housingHeight),
            androidx.compose.ui.geometry.CornerRadius(housingHeight * 0.42f),
            style = Stroke(width = h * 0.045f)
        )
        val radius = housingHeight * 0.25f
        val colors = listOf(Color(0xFF39D9D3), Color(0xFFFFD12B), Color(0xFFE83256))
        colors.forEachIndexed { index, color ->
            val x = housingLeft + housingWidth * (0.25f + index * 0.25f)
            val y = housingTop + housingHeight * 0.50f
            drawCircle(color.copy(alpha = 0.28f), radius * 1.5f, Offset(x, y))
            drawCircle(color, radius, Offset(x, y))
            drawCircle(Color.White.copy(alpha = 0.35f), radius * 0.28f, Offset(x - radius * 0.24f, y - radius * 0.24f))
        }
    }
}

@Composable
private fun CarCountdownDirectionArrow(modifierCode: String, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val mirror = modifierCode.contains("left")
        fun x(value: Float) = if (mirror) w * (1f - value) else w * value
        val path = Path()
        val head = Path()
        val stroke = minOf(w, h) * 0.115f
        val bendY = when {
            modifierCode.startsWith("sharp") -> 0.62f
            modifierCode.startsWith("slight") -> 0.39f
            else -> 0.48f
        }

        when {
            modifierCode == "straight" || modifierCode.isBlank() -> {
                path.moveTo(w * 0.50f, h * 0.94f)
                path.lineTo(w * 0.50f, h * 0.30f)
                head.moveTo(w * 0.28f, h * 0.44f)
                head.lineTo(w * 0.50f, h * 0.06f)
                head.lineTo(w * 0.72f, h * 0.44f)
                head.close()
            }
            modifierCode == "uturn" -> {
                path.moveTo(x(0.75f), h * 0.95f)
                path.lineTo(x(0.75f), h * 0.28f)
                path.lineTo(x(0.30f), h * 0.28f)
                path.lineTo(x(0.30f), h * 0.68f)
                head.moveTo(x(0.08f), h * 0.68f)
                head.lineTo(x(0.30f), h * 0.98f)
                head.lineTo(x(0.52f), h * 0.68f)
                head.close()
            }
            else -> {
                // 曲線ではなく、縦→横の明確な折れ線。左折はX座標だけ反転する。
                val startX = if (modifierCode.startsWith("sharp")) 0.26f else 0.22f
                val endX = if (modifierCode.startsWith("sharp")) 0.70f else 0.73f
                path.moveTo(x(startX), h * 0.96f)
                path.lineTo(x(startX), h * bendY)
                if (modifierCode.startsWith("slight")) {
                    path.lineTo(x(startX + 0.16f), h * (bendY - 0.10f))
                }
                path.lineTo(x(endX - 0.10f), h * bendY)
                path.lineTo(x(endX), h * bendY)

                head.moveTo(x(endX - 0.12f), h * (bendY - 0.25f))
                head.lineTo(x(0.98f), h * bendY)
                head.lineTo(x(endX - 0.12f), h * (bendY + 0.25f))
                head.close()
            }
        }

        // 角張った輪郭を優先し、発光は視認性を損なわない薄い縁だけにする。
        val glowStyle = Stroke(
            width = stroke * 1.42f,
            cap = StrokeCap.Square,
            join = androidx.compose.ui.graphics.StrokeJoin.Miter
        )
        val mainStyle = Stroke(
            width = stroke,
            cap = StrokeCap.Square,
            join = androidx.compose.ui.graphics.StrokeJoin.Miter
        )
        drawPath(path, color.copy(alpha = 0.14f), style = glowStyle)
        drawPath(path, color, style = mainStyle)
        drawPath(head, color.copy(alpha = 0.14f))
        drawPath(head, color)
    }
}

@Composable
private fun SevenSegmentNumber(
    value: String,
    height: Dp,
    fillColor: Color,
    borderColor: Color?,
    inactiveColor: Color
) {
    val segmentMap = mapOf(
        '0' to setOf(0, 1, 2, 4, 5, 6),
        '1' to setOf(1, 2),
        '2' to setOf(0, 1, 3, 4, 6),
        '3' to setOf(0, 1, 2, 3, 6),
        '4' to setOf(1, 2, 3, 5),
        '5' to setOf(0, 2, 3, 5, 6),
        '6' to setOf(0, 2, 3, 4, 5, 6),
        '7' to setOf(0, 1, 2),
        '8' to setOf(0, 1, 2, 3, 4, 5, 6),
        '9' to setOf(0, 1, 2, 3, 5, 6)
    )
    Row(horizontalArrangement = Arrangement.spacedBy(height * 0.08f), verticalAlignment = Alignment.CenterVertically) {
        value.forEach { digit ->
            val active = segmentMap[digit] ?: emptySet()
            Canvas(Modifier.width(height * 0.62f).height(height)) {
                val w = size.width
                val h = size.height
                val thickness = minOf(w * 0.19f, h * 0.115f)
                val radius = androidx.compose.ui.geometry.CornerRadius(thickness * 0.42f)
                val rects = listOf(
                    androidx.compose.ui.geometry.Rect(w * 0.20f, h * 0.035f, w * 0.80f, h * 0.035f + thickness),
                    androidx.compose.ui.geometry.Rect(w * 0.79f, h * 0.11f, w * 0.79f + thickness, h * 0.45f),
                    androidx.compose.ui.geometry.Rect(w * 0.79f, h * 0.55f, w * 0.79f + thickness, h * 0.89f),
                    androidx.compose.ui.geometry.Rect(w * 0.20f, h * 0.89f - thickness, w * 0.80f, h * 0.89f),
                    androidx.compose.ui.geometry.Rect(w * 0.04f, h * 0.55f, w * 0.04f + thickness, h * 0.89f),
                    androidx.compose.ui.geometry.Rect(w * 0.04f, h * 0.11f, w * 0.04f + thickness, h * 0.45f),
                    androidx.compose.ui.geometry.Rect(w * 0.20f, h * 0.47f - thickness * 0.5f, w * 0.80f, h * 0.47f + thickness * 0.5f)
                )
                rects.forEachIndexed { index, rect ->
                    val on = index in active
                    val color = if (on) fillColor else inactiveColor
                    if (color.alpha > 0f) {
                        if (on && borderColor != null) {
                            drawRoundRect(fillColor, rect.topLeft, rect.size, radius)
                            drawRoundRect(
                                borderColor,
                                rect.topLeft,
                                rect.size,
                                radius,
                                style = Stroke(width = thickness * 0.36f)
                            )
                        } else {
                            drawRoundRect(color, rect.topLeft, rect.size, radius)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CarCountdownCancelBubble(scale: Float, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .width((94f * scale).dp)
            .height((43f * scale).dp)
            .clickable { Sfx.play(Sfx.CLICK); onClick() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val radius = h * 0.19f
            val bubble = Path().apply {
                moveTo(radius, 0f)
                lineTo(w - radius, 0f)
                quadraticTo(w, 0f, w, radius)
                lineTo(w, h * 0.57f)
                quadraticTo(w, h * 0.76f, w - radius, h * 0.76f)
                lineTo(w * 0.84f, h * 0.76f)
                lineTo(w * 0.91f, h * 0.98f)
                lineTo(w * 0.66f, h * 0.76f)
                lineTo(radius, h * 0.76f)
                quadraticTo(0f, h * 0.76f, 0f, h * 0.76f - radius)
                lineTo(0f, radius)
                quadraticTo(0f, 0f, radius, 0f)
                close()
            }
            drawPath(bubble, Color(0xCC08172A))
            drawPath(bubble, Color(0xFF167DFF), style = Stroke(width = 1.6f * scale))
        }
        Text(
            "キャンセル",
            color = Color(0xFF55B7FF),
            fontSize = (14f * scale).sp,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(bottom = (5f * scale).dp)
        )
    }
}

// 右パネルの曲がる位置の地図: 進行方向を上にして、現在地との距離に応じて自動でズームする。操作は効かない
@Composable
private fun TurnMapLegacy(
    step: Step, me: Point?, pts: List<Point>, night: Boolean, heading: Double,
    landmark: Point?, currentProgressMeters: Double, demoMode: Boolean, currentAddress: String, onCancel: () -> Unit
) {
    val displayConfig = LocalConfiguration.current
    val displayAspect = displayConfig.screenWidthDp.toFloat() / displayConfig.screenHeightDp.coerceAtLeast(1)
    val carHeadUnitDisplay = displayConfig.screenWidthDp >= 640 &&
        displayConfig.screenHeightDp >= 360 && displayAspect in 1.62f..1.95f
    val portraitDisplay = displayConfig.screenHeightDp > displayConfig.screenWidthDp
    var distanceRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(500); distanceRefresh++ } }
    val distNow = if (me != null) dist(me, step.loc) else 80f
    @Suppress("UNUSED_VARIABLE") val refreshDistanceLabel = distanceRefresh
    val guideColor = when {
        distNow >= 110f -> Color(0xFF20DCC0)
        distNow >= 30f -> Color(0xFFE6ED28)
        else -> Color(0xFFFFA000)
    }
    val junctionAlongs = remember(step.signalAlongs, step.cornerAlongs) {
        (step.signalAlongs + step.cornerAlongs).filter { it.isFinite() && it >= 0.0 }.sorted()
            .fold(mutableListOf<Double>()) { unique, along ->
                if (unique.isEmpty() || along - unique.last() > 20.0) unique.add(along)
                unique
            }
    }
    val visibleJunctions = junctionAlongs.filter { it > currentProgressMeters + 5.0 }
    val countdownLabel = when {
        visibleJunctions.size >= 3 -> "3"
        visibleJunctions.size == 2 -> "2"
        else -> "次"
    }
    val roundedMeters = (distNow / 100f).roundToInt() * 100
    val countdownMeters = ((distNow / 10f).toInt() * 10).coerceIn(30, 90)
    val distanceLabel = if (distNow >= 1000f) "約 %.1fkm".format(distNow / 1000f)
        else if (distNow < 30f) "ここです" else "約 ${if (distNow < 100f) countdownMeters else roundedMeters}m"
    val direction = when (step.modifier) {
        "left" -> "↰"
        "right" -> "↱"
        "slight left" -> "↖"
        "slight right" -> "↗"
        "sharp left" -> "↙"
        "sharp right" -> "↘"
        "uturn" -> "↶"
        else -> "↑"
    }
    val directionLabel = when (step.modifier) {
        "left" -> "左折"
        "right" -> "右折"
        "slight left" -> "斜め左"
        "slight right" -> "斜め右"
        "sharp left" -> "大きく左"
        "sharp right" -> "大きく右"
        "uturn" -> "Uターン"
        else -> "直進"
    }
    val isLeft = step.modifier.contains("left")
    val isRight = step.modifier.contains("right")
    // 曲がる方向側の端を強く光らせ、中央付近へ滑らかにフェードアウト。
    val edgeBrush = Brush.horizontalGradient(
        when {
            isLeft -> listOf(guideColor.copy(alpha = 0.92f), guideColor.copy(alpha = 0.62f), guideColor.copy(alpha = 0.22f), Color.Transparent, Color.Transparent)
            isRight -> listOf(Color.Transparent, Color.Transparent, guideColor.copy(alpha = 0.22f), guideColor.copy(alpha = 0.62f), guideColor.copy(alpha = 0.92f))
            step.modifier == "uturn" -> listOf(guideColor.copy(alpha = 0.55f), guideColor.copy(alpha = 0.30f), Color.Transparent, guideColor.copy(alpha = 0.30f), guideColor.copy(alpha = 0.55f))
            else -> listOf(Color.Transparent, Color.Transparent)
        }
    )
    val arrowGlow = Brush.radialGradient(
        colors = listOf(guideColor.copy(alpha = 0.38f), guideColor.copy(alpha = 0.16f), Color.Transparent)
    )
    val countdownStrokeWidth = with(LocalDensity.current) { 4.dp.toPx() }
    Box(
        Modifier.fillMaxSize()
            .background(Color.Black)
            // グラデーションは親Boxの背景として描き、住所帯・🚥・矢印・数字より後ろに置く。
            .background(edgeBrush)
            .clip(RoundedCornerShape(8.dp))
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().height(if (portraitDisplay) 28.dp else if (carHeadUnitDisplay) 42.dp else 38.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxHeight()
                    .background(Color(0xE9101B2A), RoundedCornerShape(5.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.75f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                    Text(currentAddress.ifBlank { "住所を取得中です" },
                        color = Color.White, fontSize = if (portraitDisplay) 10.sp else if (carHeadUnitDisplay) 25.sp else 21.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            if (step.turnSignal) {
                Box(Modifier.fillMaxWidth().height(if (portraitDisplay) 34.dp else if (carHeadUnitDisplay) 60.dp else 48.dp), contentAlignment = Alignment.Center) {
                    Text("🚥", fontSize = if (portraitDisplay) 28.sp else if (carHeadUnitDisplay) 54.sp else 38.sp)
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                // 矢印は右パネルの中央、距離数値は中央より少し下へ配置。
                Box(Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.align(Alignment.Center)
                        .offset(y = if (carHeadUnitDisplay) (-34).dp else 0.dp)
                        .size(if (portraitDisplay) 280.dp else if (carHeadUnitDisplay) 560.dp else 500.dp)
                        .background(arrowGlow))
                    Text(direction,
                        color = guideColor,
                        fontSize = if (portraitDisplay) 190.sp else if (carHeadUnitDisplay) 390.sp else 350.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.align(Alignment.Center)
                            .offset(y = if (carHeadUnitDisplay) (-34).dp else 0.dp)
                            .graphicsLayer {
                                shadowElevation = 18.dp.toPx()
                                ambientShadowColor = guideColor
                                spotShadowColor = guideColor
                            }
                    )
                    // 文字の塗りは背景になじむ暗い色、縁取りは距離に応じた案内色。
                    Text(countdownLabel,
                        style = androidx.compose.ui.text.TextStyle(
                            drawStyle = Stroke(width = countdownStrokeWidth)
                        ),
                        color = guideColor,
                        fontSize = if (portraitDisplay) { if (countdownLabel == "次") 96.sp else 108.sp } else if (countdownLabel == "次") 145.sp else 165.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.Center)
                            .offset(y = if (portraitDisplay) 54.dp else if (carHeadUnitDisplay) 112.dp else 138.dp)
                    )
                    Text(countdownLabel,
                        color = androidx.compose.ui.graphics.lerp(guideColor, Color.White, 0.30f),
                        fontSize = if (portraitDisplay) { if (countdownLabel == "次") 96.sp else 108.sp } else if (countdownLabel == "次") 145.sp else 165.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.Center)
                            .offset(y = if (portraitDisplay) 54.dp else if (carHeadUnitDisplay) 112.dp else 138.dp)
                    )
                }
            }
            // 下段の帯は距離表示専用。カウントダウンは矢印上に集約する。
            Box(Modifier.fillMaxWidth().height(if (portraitDisplay) 42.dp else if (carHeadUnitDisplay) 82.dp else 72.dp)
                .background(Color(0xE9101B2A), RoundedCornerShape(6.dp))
                .border(1.5.dp, guideColor, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center) {
                Text(distanceLabel, color = Color.White,
                    fontSize = if (portraitDisplay) 17.sp else if (carHeadUnitDisplay) 42.sp else 38.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold, maxLines = 1)
                // キャンセルは従来の濃紺背景・白枠の配色で、下段帯の右上へ移動する。
                Box(Modifier.align(Alignment.TopEnd)
                    .background(Color(0xCC353535), RoundedCornerShape(4.dp))
                    .border(1.dp, Color.White, RoundedCornerShape(4.dp))
                    .clickable { Sfx.play(Sfx.CLICK); onCancel() }
                    .padding(horizontal = 9.dp, vertical = 4.dp)) {
                    Text("キャンセル", color = Color.White,
                        fontSize = if (portraitDisplay) 10.sp else 12.sp, maxLines = 1)
                }
            }
        }
    }
}

// 日の出・日の入り(現在地と日付から計算)。夜なら true
private fun sunHours(lat: Double, lon: Double, day: Int, tz: Double, rising: Boolean): Double? {
    val rad = Math.PI / 180
    val lngHour = lon / 15
    val t = day + ((if (rising) 6 else 18) - lngHour) / 24
    val mm = 0.9856 * t - 3.289
    var l = mm + 1.916 * Math.sin(mm * rad) + 0.020 * Math.sin(2 * mm * rad) + 282.634
    l = ((l % 360) + 360) % 360
    var ra = Math.atan(0.91764 * Math.tan(l * rad)) / rad
    ra = ((ra % 360) + 360) % 360
    ra += (Math.floor(l / 90) * 90) - (Math.floor(ra / 90) * 90)
    ra /= 15
    val sinDec = 0.39782 * Math.sin(l * rad)
    val cosDec = Math.cos(Math.asin(sinDec))
    val cosH = (Math.cos(90.833 * rad) - sinDec * Math.sin(lat * rad)) / (cosDec * Math.cos(lat * rad))
    if (cosH > 1 || cosH < -1) return null
    var h = Math.acos(cosH) / rad
    if (rising) h = 360 - h
    h /= 15
    val tt = h + ra - 0.06571 * t - 6.622
    var ut = tt - lngHour
    ut = ((ut % 24) + 24) % 24
    return (((ut + tz) % 24) + 24) % 24
}

private fun isNightNow(lat: Double, lon: Double): Boolean {
    val cal = Calendar.getInstance()
    val tz = (cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET)) / 3600000.0
    val day = cal.get(Calendar.DAY_OF_YEAR)
    val rise = sunHours(lat, lon, day, tz, true) ?: return false
    val set = sunHours(lat, lon, day, tz, false) ?: return false
    val nowH = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0
    return nowH < rise || nowH >= set
}

// ALPINE風の昼夜別道路配色。Mapbox Streetsの道路クラスに応じて色を割り当てる
private fun colorize(st: Style, night: Boolean) {
    val land = if (night) "#17243A" else "#D9DDE2"
    val water = if (night) "#102B46" else "#B8CAD8"
    val building = if (night) "#26364D" else "#E7EAED"

    fun set(id: String, prop: String, value: String) {
        runCatching { st.setStyleLayerProperty(id, prop, Value.valueOf(value)) }
    }
    fun setExpr(id: String, prop: String, json: String) {
        runCatching { Value.fromJson(json).value?.let { st.setStyleLayerProperty(id, prop, it) } }
    }

    // 背景・水面・建物・学校敷地
    set("land", "background-color", land)
    set("background", "background-color", land)
    set("water", "fill-color", water)

    // 学校敷地は従来の明るい建物色にし、周囲の土地面は昼夜の地図背景色へ。
    // 住宅地などの広いクリーム色の土地面は透明化し、細かな建物形状を隠さない。
    // Mapbox Streetsのスタイル差でclass / kind / typeのどれに学校種別が入っても拾う。
    val landuseKind = """["coalesce",["get","class"],["get","kind"],["get","type"]]"""
    val schoolAndLanduse = """["match",$landuseKind,"school","$building","kindergarten","$building","college","$building","education","$building", "$land"]"""
    val landuseOpacity = """["match",["get","class"],"residential",0,"commercial",0,"industrial",0,1]"""

    // Yahoo!カーナビの公開デザイン記事にある「縮尺ごとの道路階層」の考え方を参考にする。
    // 広域では高速道路を常に強調し、主要道路を次に見せ、細街路は抑える。
    // 詳細図では交差点形状が読めるよう、一般道も明るく見せる。KENWOOD配色には適用しない。
    fun roadPalette(
        motorway: String,
        trunk: String,
        primary: String,
        secondary: String,
        tertiary: String,
        street: String,
        fallback: String
    ): String = """["match",["get","class"],
        "motorway","$motorway",
        "trunk","$trunk",
        "primary","$primary",
        "secondary","$secondary",
        "tertiary","$tertiary",
        "street","$street",
        "street_limited","$street",
        "service","$street",
        "$fallback"]"""

    // 高速道路は昼夜とも青看板を連想する緑系を維持し、広域でも色を落とさない。
    // 低倍率の細街路は彩度・明度を落とし、広域案内の情報ノイズを減らす。
    val roadColorWide = if (night) {
        roadPalette("#32947B", "#806B5B", "#897767", "#68737B", "#56636D", "#46535E", "#46535E")
    } else {
        roadPalette("#44A586", "#9B7B63", "#9B8068", "#827D78", "#737D84", "#65717A", "#65717A")
    }
    val roadColorMid = if (night) {
        roadPalette("#379D83", "#A88970", "#A98D74", "#85847F", "#697782", "#586873", "#586873")
    } else {
        roadPalette("#44A586", "#B18A69", "#BA9674", "#A99987", "#A0A9AD", "#89959B", "#89959B")
    }
    val roadColorDetail = if (night) {
        roadPalette("#3EA88D", "#B38F73", "#B69B82", "#9FA09D", "#85939A", "#74838C", "#74838C")
    } else {
        roadPalette("#44A586", "#C59B78", "#CFAC8C", "#D6C4B1", "#E9EEED", "#F4F5F3", "#F4F5F3")
    }
    val roadColor = """["step",["zoom"],$roadColorWide,11.5,$roadColorMid,14.0,$roadColorDetail]"""

    val casingWide = if (night) {
        roadPalette("#1F6958", "#514538", "#5C4B3F", "#424A50", "#38444D", "#303C45", "#303C45")
    } else {
        roadPalette("#287A64", "#6F5945", "#705A45", "#625D58", "#59636A", "#505B62", "#505B62")
    }
    val casingMid = if (night) {
        roadPalette("#246E5B", "#6A5443", "#6C5745", "#555651", "#45525A", "#3B4851", "#3B4851")
    } else {
        roadPalette("#2C856D", "#8F6D50", "#987757", "#8D7F70", "#838E92", "#747F85", "#747F85")
    }
    val casingDetail = if (night) {
        roadPalette("#2B7B66", "#81664F", "#8B755F", "#73746F", "#5C6A71", "#4D5C65", "#4D5C65")
    } else {
        roadPalette("#2E8A71", "#A27B5D", "#AC8A6B", "#B6A48E", "#C6CDCF", "#D2D8DA", "#D2D8DA")
    }
    val roadCasing = """["step",["zoom"],$casingWide,11.5,$casingMid,14.0,$casingDetail]"""

    for (layer in st.styleLayers) {
        val id = layer.id
        when (layer.type) {
            "fill" -> {
                if (id.contains("building")) set(id, "fill-color", building)
                if (id.contains("school") || id.contains("education")) {
                    // 学校専用の塗りレイヤーはclass式に依存せず建物色を直接適用。
                    set(id, "fill-color", building)
                    set(id, "fill-opacity", "1")
                }
                if (id.contains("landuse")) {
                    setExpr(id, "fill-color", schoolAndLanduse)
                    setExpr(id, "fill-opacity", landuseOpacity)
                }
            }
            "line" -> if (id.startsWith("road-") || id.contains("motorway") ||
                id.contains("trunk") || id.contains("primary") ||
                id.contains("secondary") || id.contains("street")) {
                val casing = id.contains("case")
                setExpr(id, "line-color", if (casing) roadCasing else roadColor)
            }
            "symbol" -> if (night && id.contains("label")) {
                set(id, "text-color", "#E8EEF6")
                set(id, "text-halo-color", "#17243A")
            }
        }
    }
}
// KENWOOD公式「ダイナミックカラー（地図色2）」を参考にした専用配色。
// Mapbox Streetsのfeature classを使い、背景・土地利用・道路クラスを個別に着色する。
// カラーコードは公式RGB値ではなく、公式掲載地図の見た目に合わせた実装用近似値。
fun colorizeKenwoodDynamic(st: Style, night: Boolean) {
    val land = if (night) "#27343C" else "#E7E9E8"
    val water = if (night) "#183F55" else "#B5CEDD"
    val building = if (night) "#3D414B" else "#E8D8DE"
    val school = if (night) "#514D4B" else "#EDE0C9"
    val park = if (night) "#284C3D" else "#BBD8C1"
    val grass = if (night) "#315442" else "#CBE2C6"
    val wood = if (night) "#294A37" else "#B0CFAF"
    val cemetery = if (night) "#354D3B" else "#C8DCC3"
    val residential = if (night) "#3E3F4A" else "#E7E0E5"
    val commercial = if (night) "#494352" else "#E5DDED"
    val industrial = if (night) "#41474D" else "#E3E6E8"
    val farmland = if (night) "#4B4A3B" else "#E9E3C7"

    fun set(id: String, prop: String, value: String) {
        runCatching { st.setStyleLayerProperty(id, prop, Value.valueOf(value)) }
    }
    fun setExpr(id: String, prop: String, json: String) {
        runCatching { Value.fromJson(json).value?.let { st.setStyleLayerProperty(id, prop, it) } }
    }

    set("land", "background-color", land)
    set("background", "background-color", land)
    set("water", "fill-color", water)

    val landuseKind = """["coalesce",["get","class"],["get","type"],["get","kind"]]"""
    val landuseColor = """["match",$landuseKind,
        "park","$park",
        "grass","$grass",
        "wood","$wood",
        "forest","$wood",
        "cemetery","$cemetery",
        "school","$school",
        "kindergarten","$school",
        "college","$school",
        "education","$school",
        "residential","$residential",
        "commercial","$commercial",
        "industrial","$industrial",
        "farmland","$farmland",
        "agriculture","$farmland",
        "$land"]"""

    val roadColor = if (night) {
        """["match",["get","class"],
            "motorway","#E78D4C",
            "trunk","#789EC3",
            "primary","#9890CD",
            "secondary","#95A8B6",
            "tertiary","#7F909A",
            "street","#7F909A",
            "street_limited","#7F909A",
            "service","#7F909A",
            "#7F909A"]"""
    } else {
        """["match",["get","class"],
            "motorway","#E98A43",
            "trunk","#7DA9D2",
            "primary","#9B94D2",
            "secondary","#B4C6D2",
            "tertiary","#D7DEE2",
            "street","#F5F6F6",
            "street_limited","#F0F2F3",
            "service","#F5F6F6",
            "#F5F6F6"]"""
    }
    val roadCasing = if (night) {
        """["match",["get","class"],
            "motorway","#9E6036",
            "trunk","#4A6889",
            "primary","#665E9A",
            "secondary","#667985",
            "#495963"]"""
    } else {
        """["match",["get","class"],
            "motorway","#B56B36",
            "trunk","#567C9F",
            "primary","#726EAB",
            "secondary","#8C9FAD",
            "#B7C0C5"]"""
    }

    for (layer in st.styleLayers) {
        val id = layer.id.lowercase()
        when (layer.type) {
            "background" -> set(layer.id, "background-color", land)
            "fill" -> {
                when {
                    id.contains("water") -> set(layer.id, "fill-color", water)
                    id.contains("building") -> set(layer.id, "fill-color", building)
                    id.contains("school") || id.contains("education") ->
                        set(layer.id, "fill-color", school)
                    id.contains("landuse") || id.contains("landcover") || id.contains("park") -> {
                        setExpr(layer.id, "fill-color", landuseColor)
                        if (id.contains("landuse")) set(layer.id, "fill-opacity", "1")
                    }
                }
            }
            "line" -> {
                when {
                    id.startsWith("road-") || id.contains("motorway") ||
                        id.contains("trunk") || id.contains("primary") ||
                        id.contains("secondary") || id.contains("tertiary") ||
                        id.contains("street") -> {
                        val casing = id.contains("case")
                        setExpr(layer.id, "line-color", if (casing) roadCasing else roadColor)
                    }
                    id.contains("waterway") ->
                        set(layer.id, "line-color", if (night) "#2A5368" else "#A9C5D5")
                }
            }
            "symbol" -> if (id.contains("label")) {
                set(layer.id, "text-color", if (night) "#E4EBEF" else "#45515A")
                set(layer.id, "text-halo-color", if (night) "#283640" else "#F7F8F8")
            }
        }
    }
}

// ルート座標をMapboxの累積距離で走査し、直前のDirections stepに付くhighway判定で色分けする。
private fun updateKenwoodRouteLayers(st: Style, route: Route?, kenwoodEnabled: Boolean) {
    fun visibility(id: String, visible: Boolean) {
        runCatching {
            st.setStyleLayerProperty(id, "visibility", Value.valueOf(if (visible) "visible" else "none"))
        }
    }

    val baseVisible = !kenwoodEnabled
    visibility("route-casing", baseVisible)
    visibility("route-line", baseVisible)
    visibility("route-kenwood-general-casing", kenwoodEnabled)
    visibility("route-kenwood-general-line", kenwoodEnabled)
    visibility("route-kenwood-highway-casing", kenwoodEnabled)
    visibility("route-kenwood-highway-line", kenwoodEnabled)

    if (!kenwoodEnabled) return

    val points = route?.pts.orEmpty()
    val generalFeatures = ArrayList<Feature>()
    val highwayFeatures = ArrayList<Feature>()
    if (points.size >= 2) {
        val savedCum = route?.cum.orEmpty()
        val cumulative = if (
            savedCum.size == points.size &&
            savedCum.firstOrNull()?.let { it.isFinite() && it >= 0.0 } == true &&
            savedCum.zipWithNext().all { (a, b) -> a.isFinite() && b.isFinite() && b >= a }
        ) {
            savedCum
        } else {
            buildList {
                add(0.0)
                for (index in 1 until points.size) {
                    add(last() + dm(points[index - 1], points[index]))
                }
            }
        }

        val steps = route?.steps.orEmpty().filter { it.along.isFinite() }.sortedBy { it.along }
        var stepIndex = -1
        var segmentIsHighway: Boolean? = null
        var segmentPoints = ArrayList<Point>()

        fun flushSegment() {
            if (segmentPoints.size >= 2) {
                val feature = Feature.fromGeometry(LineString.fromLngLats(segmentPoints))
                if (segmentIsHighway == true) highwayFeatures.add(feature)
                else generalFeatures.add(feature)
            }
            segmentPoints = ArrayList()
        }

        for (index in 0 until points.lastIndex) {
            val midpointProgress = (cumulative[index] + cumulative[index + 1]) / 2.0
            while (stepIndex + 1 < steps.size && steps[stepIndex + 1].along <= midpointProgress) {
                stepIndex++
            }
            val step = steps.getOrNull(stepIndex)
            // ランプ区間も高速道路色に含める。通常の一般道はエメラルドで表示。
            val isHighway = step?.let {
                it.highway || it.type == "on ramp" || it.type == "off ramp"
            } ?: false

            if (segmentIsHighway == null || segmentIsHighway != isHighway) {
                flushSegment()
                segmentIsHighway = isHighway
                segmentPoints.add(points[index])
                segmentPoints.add(points[index + 1])
            } else {
                segmentPoints.add(points[index + 1])
            }
        }
        flushSegment()
    }

    st.getSourceAs<GeoJsonSource>("route-kenwood-general")
        ?.featureCollection(FeatureCollection.fromFeatures(generalFeatures))
    st.getSourceAs<GeoJsonSource>("route-kenwood-highway")
        ?.featureCollection(FeatureCollection.fromFeatures(highwayFeatures))
}

private val LM = listOf(
    Triple("conv", "コンビニ・スーパー", listOf("convenience", "grocery", "shop")),
    Triple("fuel", "ガソリンスタンド・充電", listOf("fuel", "charging-station")),
    Triple("park", "駐車場", listOf("parking", "parking-garage")),
    Triple("food", "飲食店", listOf("restaurant", "cafe", "fast-food", "bar", "bakery", "ice-cream")),
    Triple("rail", "駅・バス停", listOf("rail", "rail-metro", "rail-light", "bus")),
    Triple("school", "学校", listOf("school", "college", "kindergarten")),
    Triple("med", "病院・薬局", listOf("hospital", "doctor", "pharmacy", "dentist")),
    Triple("green", "公園", listOf("park", "garden", "playground")),
    Triple("bank", "銀行・郵便局", listOf("bank", "bank-JP", "post", "post-JP"))
)

private fun loadLm(prefs: android.content.SharedPreferences): Set<String> {
    val v = prefs.getString("lm", "ALL") ?: "ALL"
    return if (v == "ALL") LM.map { it.first }.toSet() else v.split(",").filter { it.isNotEmpty() }.toSet()
}

// Wikimedia Commonsから取得する日本国内の施設・店舗ブランドロゴ。
// Mapbox Streets v8のbrand値に対応。Commonsに画像がない場合はMakiアイコンへ戻す。
private data class BrandLogo(val keys: List<String>, val fileName: String)

private val BRAND_LOGOS = listOf(
    BrandLogo(listOf("7-eleven", "seven-eleven"), "Seven-Eleven Japan Logo.svg"),
    BrandLogo(listOf("familymart", "family mart"), "FamilyMart Logo (2016-).svg"),
    BrandLogo(listOf("lawson"), "Lawson.svg"),
    BrandLogo(listOf("seicomart"), "Seicomart Logo (2010-).svg"),
    BrandLogo(listOf("daily-yamazaki"), "Daily yamazaki logo.svg"),
    BrandLogo(listOf("eneos"), "ENEOS Symbol.svg"),
    BrandLogo(listOf("cosmo-oil"), "Cosmo Oil company logo.svg"),
    BrandLogo(listOf("aeon"), "AEON logo.svg"),
    BrandLogo(listOf("abc-mart"), "ABC MART logo.svg"),
    BrandLogo(listOf("bic-camera"), "BICCAMERA logo.svg"),
    BrandLogo(listOf("edion"), "Edion logo.svg"),
    BrandLogo(listOf("yamada-denki"), "Yamada Denki Logo.svg"),
    BrandLogo(listOf("yodobashi-camera"), "ヨドバシカメラ.svg"),
    BrandLogo(listOf("daiso"), "ダイソー.svg"),
    BrandLogo(listOf("welcia"), "ウエルシアロゴ.svg"),
    BrandLogo(listOf("tsuruha"), "Tsuruha Holdings Logo.svg"),
    BrandLogo(listOf("cocos"), "Coco's.svg"),
    BrandLogo(listOf("denny's", "dennys"), "Denny’s Japan logo.svg"),
    BrandLogo(listOf("sushiro"), "Sushiro.svg"),
    BrandLogo(listOf("kura-sushi"), "Kura sushi.svg"),
    BrandLogo(listOf("marugame-seimen"), "Marugame Seimen logo.svg"),
    BrandLogo(listOf("chateraise"), "Chateraise logo (2022).svg"),
    BrandLogo(listOf("gusto"), "すかいらーくロゴsvg.svg")
)

@Volatile private var commonsBrandLogosEnabled = true
private val brandLogoCache = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()

// 透過余白を先に切り取り、横長ロゴも正方形に押し込まず読み取れる大きさで表示する。
private fun fitBrandLogo(source: Bitmap): Bitmap {
    var left = source.width
    var top = source.height
    var right = -1
    var bottom = -1
    for (y in 0 until source.height) {
        for (x in 0 until source.width) {
            if ((source.getPixel(x, y) ushr 24) > 16) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
    }
    val cropped = if (right >= left && bottom >= top) {
        Bitmap.createBitmap(source, left, top, right - left + 1, bottom - top + 1)
    } else source
    // 96px × 96pxのアイコン枠。ロゴの縦横比を保ち、最大88pxに収める。
    val widthPx = 96
    val heightPx = 96
    val result = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val scale = minOf(88f / cropped.width.coerceAtLeast(1), 88f / cropped.height.coerceAtLeast(1))
    val drawWidth = cropped.width * scale
    val drawHeight = cropped.height * scale
    val dstLeft = (widthPx - drawWidth) / 2f
    val dstTop = (heightPx - drawHeight) / 2f
    Canvas(result).drawBitmap(cropped, null,
        RectF(dstLeft, dstTop, dstLeft + drawWidth, dstTop + drawHeight),
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    if (cropped !== source && cropped !== result) cropped.recycle()
    return result
}

// 専用アイコンを持つMakiカテゴリ。これ以外の施設はアイコンを出さず名称を表示する。
private val DEDICATED_MAKI = listOf(
    "convenience", "grocery", "supermarket", "shop", "fuel", "charging-station",
    "parking", "parking-garage", "restaurant", "cafe", "fast-food", "bar", "bakery",
    "ice-cream", "rail", "rail-metro", "rail-light", "bus", "school", "college",
    "kindergarten", "hospital", "doctor", "pharmacy", "dentist", "park", "garden",
    "playground", "bank", "bank-JP", "post", "post-JP", "atm", "toilets",
    "library", "museum", "theatre", "cinema", "stadium", "swimming", "fitness",
    "hotel", "lodging", "information", " monument", "attraction", "zoo",
    "airport", "ferry", "harbor", "heliport", "police", "fire-station",
    "town-hall", "place-of-worship", "church", "mountain", "viewpoint",
    "bicycle", "bicycle-share", "car", "car-rental", "car-repair", "car-wash",
    "bus-stop", "railway", "shelter", "recycling", "waste-basket"
).map { it.trim() }.distinct()

// 専用Makiアイコンまたは取得済みブランドロゴがある施設だけアイコン表示。
private fun applyBrandIconExpression(st: Style) {
    if (!commonsBrandLogosEnabled) {
        // KENWOODでは外部ロゴを使わず、Mapbox Streets標準のMakiアイコンだけを表示する。
        val nativeMaki = Value.fromJson("""["image",["get","maki"]]""").value
        if (nativeMaki != null) {
            st.setStyleLayerProperty("poi-label", "icon-image", nativeMaki)
        } else {
            Log.w("BrandLogo", "Native Mapbox Maki icon expression could not be parsed")
        }
        return
    }
    val pairs = BRAND_LOGOS.flatMap { logo ->
        logo.keys.map { key ->
            key to ("brand-" + key.replace(Regex("[^a-z0-9-]"), ""))
        }
    }.distinctBy { it.first }
    val brandCases = pairs.joinToString(",") { (brand, imageId) ->
        "\"$brand\",[\"coalesce\",[\"image\",\"$imageId\"],[\"image\",[\"get\",\"maki\"]]]"
    }
    val makiLiteral = DEDICATED_MAKI.joinToString(",") { "\"$it\"" }
    val fallback = "[\"case\",[\"in\",[\"get\",\"maki\"],[\"literal\",[$makiLiteral]]],[\"image\",[\"get\",\"maki\"]],\"\"]"
    val expression = "[\"match\",[\"get\",\"brand\"],$brandCases,$fallback]"
    val value = Value.fromJson(expression).value
    if (value == null) {
        Log.w("BrandLogo", "Facility icon expression could not be parsed")
        return
    }
    st.setStyleLayerProperty("poi-label", "icon-image", value)
}

// アイコンがある施設は名称を隠し、専用アイコンがない施設はランドマーク名を表示。
private fun applyFacilityTextExpression(st: Style) {
    val makiLiteral = DEDICATED_MAKI.joinToString(",") { "\"$it\"" }
    val brandLiteral = BRAND_LOGOS.flatMap { it.keys }.distinct().joinToString(",") { "\"$it\"" }
    val hasDedicatedIcon = "[\"any\",[\"in\",[\"get\",\"maki\"],[\"literal\",[$makiLiteral]]],[\"in\",[\"get\",\"brand\"],[\"literal\",[$brandLiteral]]]]"
    val expression = "[\"case\",$hasDedicatedIcon,\"\",[\"coalesce\",[\"get\",\"name_ja\"],[\"get\",\"name\"],\"\"]]"
    val value = Value.fromJson(expression).value
    if (value == null) {
        Log.w("POI", "Facility text expression could not be parsed")
        return
    }
    st.setStyleLayerProperty("poi-label", "text-field", value)
}

// Commons APIからPNGサムネイルURLを取得してBitmap化する。取得失敗時は標準アイコンを維持。
private fun loadBrandLogo(mapView: MapView, logo: BrandLogo) {
    if (!commonsBrandLogosEnabled) return
    for (key in logo.keys) {
        val imageId = "brand-" + key.replace(Regex("[^a-z0-9-]"), "")
        val cached = brandLogoCache[logo.fileName]
        if (cached != null) {
            mapView.post {
                mapView.mapboxMap.style?.let { style ->
                    runCatching {
                        style.addImage(imageId, cached)
                        applyBrandIconExpression(style)
                    }.onFailure { Log.w("BrandLogo", "Could not add $imageId", it) }
                }
            }
            continue
        }
        Thread {
            runCatching {
                val encoded = java.net.URLEncoder.encode("File:" + logo.fileName, "UTF-8")
                val api = URL("https://commons.wikimedia.org/w/api.php?action=query&titles=$encoded&prop=imageinfo&iiprop=url&iiurlwidth=512&format=json")
                val connection = api.openConnection()
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.setRequestProperty("User-Agent", "AlpineNavi/1.0 (Wikimedia Commons logo thumbnails)")
                val jsonText = connection.getInputStream().bufferedReader().use { it.readText() }
                val root = org.json.JSONObject(jsonText)
                val pages = root.getJSONObject("query").getJSONObject("pages")
                val pageKey = pages.keys().asSequence().first()
                val thumbUrl = pages.getJSONObject(pageKey).getJSONArray("imageinfo")
                    .getJSONObject(0).getString("thumburl")
                val imageConnection = URL(thumbUrl).openConnection()
                imageConnection.connectTimeout = 8000
                imageConnection.readTimeout = 8000
                imageConnection.setRequestProperty("User-Agent", "AlpineNavi/1.0")
                val decoded = imageConnection.getInputStream().use { BitmapFactory.decodeStream(it) }
                    ?: error("Could not decode Commons thumbnail: ${logo.fileName}")
                val bitmap = fitBrandLogo(decoded)
                brandLogoCache[logo.fileName] = bitmap
                mapView.post {
                    mapView.mapboxMap.style?.let { style ->
                        runCatching {
                            style.addImage(imageId, bitmap)
                            applyBrandIconExpression(style)
                        }.onFailure { Log.w("BrandLogo", "Could not add $imageId", it) }
                    }
                }
            }.onFailure { Log.w("BrandLogo", "Could not load ${logo.fileName}", it) }
        }.start()
    }
}

// 地図の文字を日本語に / 表示するランドマークの種類を絞る
private fun labelsAndLandmarks(st: Style, lm: Set<String>?) {
    val ja = "[\"coalesce\",[\"get\",\"name_ja\"],[\"get\",\"name\"]]"
    for (l in st.styleLayers) {
        if (l.type == "symbol" && l.id.contains("label") && !l.id.contains("shield") && l.id != "poi-label") {
            // 道路名と細かな地区名は地図上に重ねず、道路名は下部バーに集約する。
            val id = l.id.lowercase()
            val hideLabel = id.contains("road") || id.contains("street") || id.contains("settlement-subdivision") ||
                id.contains("neighborhood") || id.contains("locality") || id.contains("district")
            runCatching {
                if (hideLabel) st.setStyleLayerProperty(l.id, "visibility", Value("none"))
                else Value.fromJson(ja).value?.let { st.setStyleLayerProperty(l.id, "text-field", it) }
            }
        }
    }
    // Mapbox標準のIC/JCT名称と、高速道路番号を含むシールド表示をすべて非表示にする。
    // 施設名・施設種別はCompose側の独自ラベルで表示する。
    for (l in st.styleLayers) {
        val id = l.id.lowercase()
        if (l.type == "symbol" &&
            (id.contains("junction") || id.contains("interchange") ||
             id.contains("motorway-exit") || id.contains("shield") ||
             id.contains("road-number"))) {
            runCatching { st.setStyleLayerProperty(l.id, "visibility", Value("none")) }
                .onFailure { Log.w("MapLabels", "Could not hide native road shield/label: ${l.id}", it) }
        }
    }
    // POIレイヤー全体は表示する。一般道の施設マーカー・ランドマークは従来どおり残す。
    // 高速道路専用としてMapbox Streetsが明示するサービスエリア/休憩施設マーカーだけを除外する。
    // 名前も専用アイコンもないPOI（住宅地に出る小さな点など）は除外する。
    val makis = DEDICATED_MAKI.joinToString(",") { "\"$it\"" }
    val namedOrIcon = "[\"any\",[\"has\",\"name\"],[\"has\",\"name_ja\"],[\"has\",\"brand\"],[\"in\",[\"get\",\"maki\"],[\"literal\",[$makis]]]]"
    val selected = if (lm != null) {
        val selectedMakis = LM.filter { it.first in lm }.flatMap { it.third }.distinct().joinToString(",") { "\"$it\"" }
        "[\"in\",[\"get\",\"maki\"],[\"literal\",[$selectedMakis]]]"
    } else "true"
    val highwayFacilityOnly = "[\"!\",[\"in\",[\"get\",\"maki_beta\"],[\"literal\",[\"highway-services\",\"highway-rest-area\"]]]]"
    // 「ビル」という名称だけは施設種別に関係なく地図上から除外する。
    val notGenericBuildingLabel = """["!=",["coalesce",["get","name_ja"],["get","name"]],"ビル"]"""
    val filter = "[\"all\",$namedOrIcon,[\"any\",$selected,[\"all\",[\"has\",\"name\"],[\"!\",[\"in\",[\"get\",\"maki\"],[\"literal\",[$makis]]]]]],$highwayFacilityOnly,$notGenericBuildingLabel]"
    runCatching {
        Value.fromJson(ja).value?.let { st.setStyleLayerProperty("poi-label", "text-field", it) }
        Value.fromJson(filter).value?.let { st.setStyleLayerProperty("poi-label", "filter", it) }
    }.onFailure { Log.w("POI", "Could not apply Japanese POI labels/filter", it) }
        .onFailure { Log.w("POI", "Could not filter unnamed generic POI dots", it) }
}

// 電波が切れたとき: ルートに沿って、直前の速度で現在地を進める
private fun advanceAlong(pts: List<Point>, i0: Int, start: Point, meters: Float): Triple<Point, Float, Int> {
    var pos = start
    var idx = i0
    var left = meters
    while (left > 0 && idx < pts.size - 1) {
        val nx = pts[idx + 1]
        val d = dist(pos, nx)
        if (d <= left) { left -= d; pos = nx; idx++ }
        else {
            val f = (left / d).toDouble()
            pos = Point.fromLngLat(
                pos.longitude() + (nx.longitude() - pos.longitude()) * f,
                pos.latitude() + (nx.latitude() - pos.latitude()) * f)
            left = 0f
        }
    }
    val tgt = pts[minOf(idx + 1, pts.size - 1)]
    val r = FloatArray(3)
    Location.distanceBetween(pos.latitude(), pos.longitude(), tgt.latitude(), tgt.longitude(), r)
    return Triple(pos, r[1], idx)
}

// 高速モード: ルート上の出口・分岐と、施設データの取得状態を表示する。
@Composable
fun HighwayList(r: Route, idx: Int, myAlong: Double, page: Int, onPage: (Int) -> Unit) {
    val all = r.steps.drop(idx).filter {
        it.type in setOf("off ramp", "fork", "on ramp", "merge") || it.exits.isNotEmpty()
    }
    val pages = maxOf(1, (all.size + 2) / 3)
    val p = page.coerceIn(0, pages - 1)
    val items = all.drop(p * 3).take(3)
    val avg = if (r.sec > 0) r.meters / r.sec else 20.0
    var facilityIndex by remember(r) { mutableIntStateOf(0) }
    // Official facility provider is not configured yet: never invent facilities or amenities.
    val facilities = emptyList<HighwayFacility>()
    Column(Modifier.fillMaxSize().background(Color(0xFF0E2A1A)).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("高速道路", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (pages > 1) {
                Text("↑", color = Color.White, fontSize = 18.sp, modifier = Modifier
                    .clickable { Sfx.play(Sfx.CLICK); onPage((p + 1) % pages) }
                    .padding(horizontal = 6.dp))
            }
        }
        for (st in items) {
            val d = (st.along - myAlong).coerceAtLeast(0.0)
            val min = (d / avg / 60).roundToInt()
            val name = st.label.ifEmpty { st.text }
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)
                .background(Color(0xFF138A3D), RoundedCornerShape(4.dp)).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text("${min}分 " + "%.1f".format(d / 1000) + "km", color = Color.White, fontSize = 12.sp)
            }
        }
        if (items.isEmpty()) Text("この先、出口はありません", color = Color.LightGray, fontSize = 13.sp)
        HighwayFacilityPanel(
            facilities = facilities,
            selectedIndex = facilityIndex,
            onSelectedIndexChange = { facilityIndex = it },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun BrowseActionButton(label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(76.dp).height(64.dp)
            .background(if (enabled) Color(0xE51C2B3D) else Color(0xAA555B63), RoundedCornerShape(6.dp))
            .border(2.dp, if (enabled) color else Color(0xFF777777), RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = { Sfx.play(Sfx.CLICK); onClick() })
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(label, color = if (enabled) Color(0xFF4FD8FF) else Color(0xFFAAAAAA), fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

private fun previewColor(kind: String) = when (kind) {
    "推奨" -> Color(0xFFFF8A1E)
    "一般道" -> Color(0xFF1E6BFF)
    "有料" -> Color(0xFF1EBF5A)
    "幹線" -> Color(0xFFF2D11E)
    else -> Color.White
}

// 目的地検索後のルート候補の一行
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RouteOptionRow(r: Route, lineColor: Color, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)
        .background(Color(0xFF1C2838), RoundedCornerShape(6.dp))
        .combinedClickable(onClick = { Sfx.play(Sfx.CLICK); onClick() }, onLongClick = { Sfx.play(Sfx.CLICK); onLongClick() })
        .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).background(lineColor, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(8.dp))
        Text(r.kind, color = Color(0xFF4FD8FF), fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text("%.1fkm".format(r.meters / 1000), color = Color.White, fontSize = 14.sp)
            Text("${(r.sec / 60).roundToInt()}分", color = Color(0xFFFFB020), fontSize = 12.sp)
        }
    }
}

// ETC料金(概算): 150円 + 24.6円/km を10円単位に丸める。実際の料金とは異なります
private fun highwayMeters(r: Route): Double {
    var sum = 0.0
    for (i in 1 until r.steps.size) {
        if (r.steps[i].highway) sum += (r.steps[i].along - r.steps[i - 1].along).coerceAtLeast(0.0)
    }
    return sum
}

private fun etcFare(m: Double): Int = ((150 + 24.6 * m / 1000) / 10).roundToInt() * 10

// 高速の分岐・出口のイラスト(直進のときも表示)。緑の案内板と、青い進路の矢印
@Composable
fun JunctionIllust(step: Step) {
    val dir = when {
        step.modifier.contains("left") -> -1
        step.modifier.contains("right") -> 1
        else -> 0
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF1A1F29))) {
        Box(Modifier.fillMaxWidth().padding(6.dp)
            .background(Color(0xFF0E7A3A), RoundedCornerShape(4.dp)).padding(8.dp), Alignment.Center) {
            Text(step.label.ifEmpty { step.text }, color = Color.White, fontSize = 18.sp,
                fontWeight = FontWeight.Bold, maxLines = 2)
        }
        Canvas(Modifier.weight(1f).fillMaxWidth()) {
            val w = size.width
            val h = size.height
            val road = Path().apply {
                moveTo(w * 0.42f, h * 0.05f); lineTo(w * 0.58f, h * 0.05f)
                lineTo(w * 0.92f, h); lineTo(w * 0.08f, h); close()
            }
            drawPath(road, Color(0xFF3A3F49))
            for (k in 1..2) {
                val t = k / 3f
                drawLine(Color.White,
                    Offset(w * (0.42f + 0.16f * t), h * 0.05f), Offset(w * (0.08f + 0.84f * t), h),
                    strokeWidth = 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(24f, 24f)))
            }
            val endX = w * (0.5f + 0.24f * dir)
            val route = Path().apply {
                moveTo(w * 0.5f, h * 0.95f)
                cubicTo(w * 0.5f, h * 0.6f, endX, h * 0.55f, endX, h * 0.22f)
            }
            drawPath(route, Color(0xFF1E9BFF), style = Stroke(width = 18f, cap = StrokeCap.Round))
            val head = Path().apply {
                moveTo(endX, h * 0.10f); lineTo(endX - 22f, h * 0.24f); lineTo(endX + 22f, h * 0.24f); close()
            }
            drawPath(head, Color(0xFF1E9BFF))
        }
    }
}

// 旗のアイコン(赤=目的地、黄=経由地)。経由地が2件以上のときは数字を添える
@Composable
fun FlagIcon(color: Color, dp: Dp = 22.dp, number: String? = null) {
    Box {
        Canvas(Modifier.size(dp)) {
            val w = this.size.width
            val h = this.size.height
            drawLine(Color.White, Offset(w * 0.22f, h * 0.1f), Offset(w * 0.22f, h * 0.95f), strokeWidth = w * 0.1f)
            val flag = Path().apply {
                moveTo(w * 0.22f, h * 0.1f); lineTo(w * 0.95f, h * 0.32f); lineTo(w * 0.22f, h * 0.55f); close()
            }
            drawPath(flag, color)
        }
        if (number != null) {
            Text(number, color = Color.Black, fontSize = (dp.value * 0.38f).sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center).offset(x = dp * 0.12f, y = -dp * 0.08f))
        }
    }
}

// 検索結果の地図ピン。📍と同じピン形状を描き、中心の丸だけ選択状態で色分けする。
@Composable
fun MapPinFlag(
    mv: MapView?, p: Point, tick1: Int, tick2: Point?,
    selected: Boolean = false, parking: Boolean = false, kenwoodStyle: Boolean = false
) {
    val m = mv ?: return
    // カメラ移動(camTick)とGPS更新(tick2)の両方で座標を再計算する。
    val sc = remember(m, p, tick1, tick2) { runCatching { m.mapboxMap.pixelForCoordinate(p) }.getOrNull() } ?: return
    val w = with(LocalDensity.current) { 30.dp.roundToPx() }
    val pinColor = when {
        kenwoodStyle && selected -> Color(0xFF16D58A)
        kenwoodStyle -> Color(0xFF657B94)
        selected -> Color(0xFFE53935)
        else -> Color(0xFF424A54)
    }
    if (parking) {
        Box(
            Modifier.offset { IntOffset(sc.x.toInt() - w / 2, sc.y.toInt() - w / 2) }
                .size(30.dp)
                .background(Color(0xFF176DB5), RoundedCornerShape(6.dp))
                .border(2.dp, Color.White, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("P", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
        }
    } else Box(Modifier.offset { IntOffset(sc.x.toInt() - w / 2, sc.y.toInt() - w) }) {
        Canvas(Modifier.size(30.dp)) {
            val pinOutline = Path().apply {
                moveTo(size.width * .5f, size.height * .96f)
                cubicTo(size.width * .42f, size.height * .78f, size.width * .12f, size.height * .51f,
                    size.width * .12f, size.height * .34f)
                cubicTo(size.width * .12f, size.height * .02f, size.width * .88f, size.height * .02f,
                    size.width * .88f, size.height * .34f)
                cubicTo(size.width * .88f, size.height * .51f, size.width * .58f, size.height * .78f,
                    size.width * .5f, size.height * .96f)
                close()
            }
            val pinWithTransparentHole = Path().apply {
                fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                addPath(pinOutline)
                addOval(androidx.compose.ui.geometry.Rect(
                    size.width * .355f, size.height * .175f,
                    size.width * .645f, size.height * .465f
                ))
            }
            drawPath(pinWithTransparentHole, pinColor)
            drawPath(pinOutline, Color(0xFF17212D),
                style = Stroke(width = size.minDimension * .055f))
        }
    }
}

// 次に曲がる地点を左側地図上に1つだけ表示する。案内ステップが進むと自動で移動する。
@Composable

// ルート上の距離(m)を地理座標へ変換。カウント数字を実際の交差点位置に固定する。
private fun routePointAtDistance(points: List<Point>, targetMeters: Double): Point? {
    if (points.size < 2 || !targetMeters.isFinite() || targetMeters < 0.0) return null
    var passed = 0.0
    for (i in 0 until points.lastIndex) {
        val a = points[i]
        val b = points[i + 1]
        val segment = dm(a, b)
        if (segment <= 0.01) continue
        if (passed + segment >= targetMeters) {
            val fraction = ((targetMeters - passed) / segment).coerceIn(0.0, 1.0)
            return Point.fromLngLat(
                a.longitude() + (b.longitude() - a.longitude()) * fraction,
                a.latitude() + (b.latitude() - a.latitude()) * fraction
            )
        }
        passed += segment
    }
    return points.lastOrNull()
}

@Composable
private fun MapCountdownNumberMarker(
    mv: MapView?, point: Point, number: Int, tick: Int, gpsPoint: Point?
) {
    val mapView = mv ?: return
    val screen = remember(mapView, point, number, tick, gpsPoint) {
        runCatching { mapView.mapboxMap.pixelForCoordinate(point) }.getOrNull()
    } ?: return
    if (screen.x < -48.0 || screen.y < -48.0 ||
        screen.x > mapView.width + 48.0 || screen.y > mapView.height + 48.0) return
    Box(
        Modifier.offset { IntOffset(screen.x.toInt() - 18, screen.y.toInt() - 18) }
            .size(36.dp)
            .background(Color(0xE91B2735), CircleShape)
            .border(2.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(number.toString(), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MapTurnPointMarker(mv: MapView?, point: Point, tick: Int, gpsPoint: Point?) {
    val mapView = mv ?: return
    val screen = remember(mapView, point, tick, gpsPoint) {
        runCatching { mapView.mapboxMap.pixelForCoordinate(point) }.getOrNull()
    } ?: return
    val size = with(LocalDensity.current) { 22.dp.roundToPx() }
    Box(
        Modifier.offset { IntOffset(screen.x.toInt() - size / 2, screen.y.toInt() - size / 2) }
            .size(22.dp)
            .background(Color(0xFFFF9A24), CircleShape)
            .border(2.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(7.dp).background(Color.White, CircleShape))
    }
}

// 高速道路施設マーカー。位置情報が確認できた施設だけ地図上に描画する。
@Composable
private fun MapHighwayFacilityMarker(
    mv: MapView?,
    facility: HighwayFacility,
    selected: Boolean,
    tick: Int,
    gpsPoint: Point?,
    onClick: () -> Unit
) {
    val mapView = mv ?: return
    val lat = facility.latitude ?: return
    val lon = facility.longitude ?: return
    val point = remember(facility.facilityId, lat, lon) { Point.fromLngLat(lon, lat) }
    val screen = remember(mapView, point, tick, gpsPoint) {
        runCatching { mapView.mapboxMap.pixelForCoordinate(point) }.getOrNull()
    } ?: return
    // 地図をパンした際、表示領域に入った施設だけ名称ラベルを描画する。
    // 画面外の施設はCompose要素を作らず、地図操作時の負荷も抑える。
    if (screen.x < -120.0 || screen.y < -70.0 ||
        screen.x > mapView.width + 120.0 || screen.y > mapView.height + 70.0) return
    // 施設名末尾に付くPA・SA・SIC表記は名称から除去し、種別は下段に統一表示する。
    // スマートICも画面上は通常の「IC」として扱い、SIC表記は一切出さない。
    val rawName = facility.name.trim()
    val suffixType = when (highwayRestAreaTypeFromName(rawName)) {
        HighwayFacilityType.SA -> "SA"
        HighwayFacilityType.PA -> "PA"
        else -> null
    }
    val isSmartIc = facility.type == HighwayFacilityType.SMART_IC
    // SA/PAの方向表記を保ちつつ、IC/JCTなどの種別接尾辞は下段ラベルに統一する。
    val displayName = displayHighwayFacilityLabelName(rawName, facility.type, facility.direction)
    val label = when (facility.type) {
        HighwayFacilityType.IC -> "IC"
        HighwayFacilityType.SMART_IC -> ""
        HighwayFacilityType.JCT -> "JCT"
        HighwayFacilityType.SA -> "SA"
        HighwayFacilityType.PA -> "PA"
        // SA/PAの種別が確定できない施設は、誤った複合ラベルを出さず地図にも表示しない。
        HighwayFacilityType.REST_AREA -> suffixType ?: return
    }
    val color = when (facility.type) {
        HighwayFacilityType.IC, HighwayFacilityType.SMART_IC, HighwayFacilityType.JCT -> Color(0xFF245B9B)
        HighwayFacilityType.SA, HighwayFacilityType.PA, HighwayFacilityType.REST_AREA -> Color(0xFF16834A)
    }
    val width = with(LocalDensity.current) { 42.dp.roundToPx() }
    val smartOffsetPx = with(LocalDensity.current) { 8.dp.roundToPx() }
    Column(
        Modifier.offset {
            val smartOffset = if (isSmartIc) width / 2 + smartOffsetPx else -width / 2
            IntOffset(screen.x.toInt() + smartOffset, screen.y.toInt() - width)
        }
            .widthIn(max = 150.dp)
            .clickable(onClick = onClick)
            .background(if (selected) Color(0xFF06451B) else Color(0xE91A2635), RoundedCornerShape(5.dp))
            .border(1.dp, if (selected) Color.White else color, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(displayName, color = Color.White,
            fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        if (isSmartIc) {
            Text("スマートIC", color = Color.White,
                fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        } else if (label.isNotBlank()) {
            Text(label, color = Color.White,
                fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        }
    }
}

// 地図の上の旗(地図の位置に合わせて動く)
@Composable
fun MapFlag(mv: MapView?, p: Point, color: Color, number: String?, tick1: Int, tick2: Point?) {
    val m = mv ?: return
    // カメラ移動(camTick)・GPS更新のたびに地図座標から画面座標を取り直す。
    val sc = remember(m, p, tick1, tick2) {
        runCatching { m.mapboxMap.pixelForCoordinate(p) }.getOrNull()
    } ?: return
    val w = with(LocalDensity.current) { 28.dp.roundToPx() }
    Box(Modifier.offset { IntOffset(sc.x.toInt() - w / 4, sc.y.toInt() - w) }) { FlagIcon(color, 28.dp, number) }
}

// 次の曲がる方向と距離(左上の2段表示)
@Composable
fun TurnChip(st: Step, meters: Double, big: Boolean, onClick: () -> Unit) {
    val arrow = when {
        st.type == "arrive" -> "●"
        st.modifier == "uturn" -> "↶"
        st.modifier == "sharp left" -> "↙"
        st.modifier == "sharp right" -> "↘"
        st.modifier == "slight left" -> "↖"
        st.modifier == "slight right" -> "↗"
        st.modifier == "left" -> "←"
        st.modifier == "right" -> "→"
        else -> "↑"
    }
    val d = meters.coerceAtLeast(0.0)
    val txt = if (d >= 1000) "%.1fkm".format(d / 1000) else "${((d + 5) / 10).toInt() * 10}m"
    Row(Modifier.background(Color(0xFFB5B5B5), RoundedCornerShape(6.dp)).clickable { onClick() }
        .padding(horizontal = 8.dp, vertical = if (big) 6.dp else 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(arrow, color = Teal, fontSize = if (big) 28.sp else 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        Text(txt, color = Color.White, fontSize = if (big) 22.sp else 14.sp, fontWeight = FontWeight.Bold)
    }
}

// 効果音(案内前の音はMediaPlayerで鳴らし終わってから声を出す)
object Sfx {
    const val GUIDE = 0
    const val PANEL = 1
    const val MENU = 2
    const val CLICK = 3
    const val LONGPRESS = 4
    const val TURN_WARNING = 5
    const val PIN_SET = 6

    private var pool: SoundPool? = null
    private val alpineIds = IntArray(7)
    private val kenwoodIds = IntArray(7)
    @Volatile private var volume = 0.75f
    @Volatile private var activeProfile = "ALPINE"

    val isKenwood: Boolean
        get() = activeProfile == "KENWOOD"

    fun setProfile(value: String) {
        activeProfile = if (value == "KENWOOD") "KENWOOD" else "ALPINE"
    }

    fun setVolume(value: Float) {
        volume = value.coerceIn(0f, 1f)
    }

    @Synchronized
    fun init(ctx: Context) {
        if (pool != null) return
        val p = SoundPool.Builder().setMaxStreams(6)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()

        // ALPINE: retain the existing sounds unchanged.
        alpineIds[PANEL] = p.load(ctx, R.raw.snd_panel, 1)
        alpineIds[MENU] = p.load(ctx, R.raw.snd_menu, 1)
        alpineIds[CLICK] = p.load(ctx, R.raw.snd_click, 1)
        alpineIds[LONGPRESS] = p.load(ctx, R.raw.snd_longpress, 1)

        // KENWOOD: its own click/menu/turn-warning sounds.
        // PANEL and LONGPRESS intentionally stay zero (silent) in this profile.
        kenwoodIds[MENU] = p.load(ctx, R.raw.snd_menu_kenwood, 1)
        kenwoodIds[CLICK] = p.load(ctx, R.raw.snd_click_kenwood, 1)
        kenwoodIds[TURN_WARNING] = p.load(ctx, R.raw.snd_turn_warning_kenwood, 1)
        // The short pin sound is taken from the user-provided KENWOOD reference video.
        kenwoodIds[PIN_SET] = p.load(ctx, R.raw.snd_destination_pin, 1)
        pool = p
    }

    fun play(i: Int) {
        if (i !in 0 until 7) return
        val id = if (isKenwood) kenwoodIds[i] else alpineIds[i]
        // KENWOOD source clips were noticeably quieter; use a stronger playback gain while retaining mute.
        val v = if (isKenwood) {
            if (volume <= 0f) 0f else (volume * 1.60f).coerceAtMost(1f)
        } else volume
        if (id != 0) pool?.play(id, v, v, 1, 0, 1f)
    }
}


private val JAPAN_PREFECTURES = listOf(
"北海道","青森県","岩手県","宮城県","秋田県","山形県","福島県","茨城県","栃木県","群馬県",
"埼玉県","千葉県","東京都","神奈川県","新潟県","富山県","石川県","福井県","山梨県","長野県",
"岐阜県","静岡県","愛知県","三重県","滋賀県","京都府","大阪府","兵庫県","奈良県","和歌山県",
"鳥取県","島根県","岡山県","広島県","山口県","徳島県","香川県","愛媛県","高知県","福岡県",
"佐賀県","長崎県","熊本県","大分県","宮崎県","鹿児島県","沖縄県")

@Composable
private fun AlpineSearchPanel(
    token: String, me: Point?, canClearRoute: Boolean, onClearRoute: () -> Unit, onClose: () -> Unit,
    onPick: (DestinationCandidate) -> Unit, onVia: (DestinationCandidate) -> Unit,
    onHome: () -> Unit, onNearby: (List<DestinationCandidate>) -> Unit,
    initialPage: String = "menu",
    originLabel: String = "現在地",
    onSettings: () -> Unit = {},
    onGuidanceSettings: () -> Unit = onSettings,
    animateEntrance: Boolean = true,
    nearbyCenter: Point? = me,
    nearbySearchTick: Int = 0,
    onFocusCandidate: (DestinationCandidate) -> Unit = {},
    onResultsVisibility: (Boolean) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val displayConfig = LocalConfiguration.current
    val portraitDisplay = displayConfig.screenHeightDp > displayConfig.screenWidthDp
    val displayAspect = displayConfig.screenWidthDp.toFloat() / displayConfig.screenHeightDp.coerceAtLeast(1)
    val carHeadUnitDisplay = displayConfig.screenWidthDp >= 640 &&
        displayConfig.screenHeightDp >= 360 && displayAspect in 1.62f..1.95f
    val sidebarWidth = if (carHeadUnitDisplay) 160.dp else 120.dp
    val mainPanelGap = if (carHeadUnitDisplay) 166.dp else 126.dp
    val savedPrefs = remember { ctx.getSharedPreferences("navi", Context.MODE_PRIVATE) }
    var savedCategory by remember { mutableStateOf("特別") }
    var selectedSavedIndex by remember { mutableIntStateOf(-1) }
    var savedDetailTab by remember { mutableIntStateOf(0) }
    var savedAddress by remember { mutableStateOf("") }
    var savedReading by remember { mutableStateOf("") }
    var savedPhone by remember { mutableStateOf("") }
    var savedMemo by remember { mutableStateOf("") }
    var savedKeyboardTarget by remember { mutableStateOf("名称") }
    fun updateSavedText(value: String) {
        when (savedKeyboardTarget) {
            "名称" -> savedAddress = value
            "読み" -> savedReading = value
            "TEL" -> savedPhone = value
            "メモ" -> savedMemo = value
        }
    }
    fun currentSavedKeyboardText(): String = when (savedKeyboardTarget) {
        "名称" -> savedAddress
        "読み" -> savedReading
        "TEL" -> savedPhone
        else -> savedMemo
    }
    fun appendSavedNumber(key: String) {
        val current = savedPhone
        updateSavedText(when (key) {
            "⌫" -> current.dropLast(1)
            "クリア" -> ""
            else -> current + key
        })
    }
    fun appendSavedKana(key: String) {
        val current = currentSavedKeyboardText()
        val next = when (key) {
            "⌫" -> current.dropLast(1)
            "小", "゛", "゜" -> applyKanaModifier(current, key)
            else -> current + key
        }
        updateSavedText(next)
    }
    var savedMarker by remember { mutableStateOf("📍") }
    var savedLat by remember { mutableStateOf("") }
    var savedLon by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(initialPage) }
    var destinationSearchGeneration by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    // 通常の「戻る」は画面遷移履歴をたどらず、NAVIを開いた直後の検索画面へ戻す。
    // 登録地点の専用キーボードだけは、開いた元のフルスクリーン編集画面へ戻す。
    val rootSearchPage = initialPage
    var savedKeyboardReturnPage by remember { mutableStateOf("saved_detail") }
    fun navigateTo(nextPage: String) {
        if (page != nextPage) {
            if (nextPage == "saved_keyboard") savedKeyboardReturnPage = page
            ++destinationSearchGeneration
            busy = false
            page = nextPage
        }
    }
    fun returnFromSavedKeyboard() {
        navigateTo(savedKeyboardReturnPage)
    }
    fun goBack() {
        if (page == "saved_keyboard") {
            returnFromSavedKeyboard()
        } else {
            navigateTo(rootSearchPage)
        }
    }
    LaunchedEffect(page) {
        onResultsVisibility(page in setOf("results", "nearby_results", "candidate_map", "pin_actions"))
    }
    var query by remember { mutableStateOf("") }
    var nameSearchPreparedQuery by remember { mutableStateOf("") }
    var nameSearchReady by remember { mutableStateOf(false) }
    var nameSearchMatchCount by remember { mutableIntStateOf(0) }
    var freeWordMode by remember { mutableStateOf(false) }
    var inputMode by remember { mutableStateOf("ひらがな") }
    var selectedCandidate by remember { mutableStateOf<DestinationCandidate?>(null) }
    var selectedResultIndex by remember { mutableIntStateOf(0) }
    var arrivalCandidates by remember { mutableStateOf<List<DestinationCandidate>>(emptyList()) }
    var showArrivalChoice by remember { mutableStateOf(false) }
    var showCandidateDetails by remember { mutableStateOf(false) }
    var searchHistory by remember { mutableStateOf(runCatching {
        val raw = savedPrefs.getString("destination_search_history", "[]") ?: "[]"
        val arr = org.json.JSONArray(raw)
        List(arr.length()) { arr.getString(it) }
    }.getOrDefault(emptyList())) }
    fun addSearchHistory(value: String) {
        val item = value.trim()
        if (item.isBlank()) return
        searchHistory = (listOf(item) + searchHistory.filterNot { it.equals(item, true) }).take(100)
        val arr = org.json.JSONArray()
        searchHistory.forEach { arr.put(it) }
        savedPrefs.edit().putString("destination_search_history", arr.toString()).apply()
    }
    var prefecture by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<DestinationCandidate>>(emptyList()) }
    var focusedResultKey by remember { mutableStateOf<String?>(null) }
    var searchOriginPage by remember { mutableStateOf("") }
    var parkingByFacility by remember { mutableStateOf<Map<String, List<DestinationCandidate>>>(emptyMap()) }
    var parkingLookupBusy by remember { mutableStateOf(false) }
    var parkingLookupGeneration by remember { mutableIntStateOf(0) }
    fun resultKey(candidate: DestinationCandidate) =
        "${candidate.point.longitude()},${candidate.point.latitude()}"
    LaunchedEffect(page, results, searchOriginPage) {
        val requestId = ++parkingLookupGeneration
        if (page != "results" || searchOriginPage != "name" || results.isEmpty()) {
            parkingByFacility = emptyMap()
            parkingLookupBusy = false
            return@LaunchedEffect
        }
        val facilities = results
        parkingLookupBusy = true
        parkingByFacility = emptyMap()
        try {
            val attempt = runSuspendCatching { searchOsmParkingNearFacilities(facilities) }
            if (requestId != parkingLookupGeneration) return@LaunchedEffect
            val parking = attempt.getOrElse { error ->
                android.util.Log.e("DestinationSearch", "Nearby parking lookup failed", error)
                emptyList()
            }
            parkingByFacility = facilities.associate { facility ->
                val key = resultKey(facility)
                key to parking.filter { dm(facility.point, it.point) <= 500.0 }
                    .sortedBy { dm(facility.point, it.point) }.take(2)
            }
            // 施設ピンは維持し、駐車場だけを追加して地図上にも同時表示する。
            onNearby(facilities + parking)
        } finally {
            if (requestId == parkingLookupGeneration) parkingLookupBusy = false
        }
    }
    var message by remember { mutableStateOf("") }
    var nearbyCategory by remember { mutableStateOf("") }
    val kana = listOf(
        "わ","ら","や","ま","は","な","た","さ","か","あ",
        "を","り","ゆ","み","ひ","に","ち","し","き","い",
        "ん","る","よ","む","ふ","ぬ","つ","す","く","う",
        "ー","れ","","め","へ","ね","て","せ","け","え",
        "","ろ","","も","ほ","の","と","そ","こ","お"
    )
    // 参考画像どおり5行×10列。゜・゛・小の操作キーは下段の元クリア位置に維持。
    val kanaGrid = kana
    // 登録地点のかな入力用・端末内予測変換辞書。入力途中は読みの前方一致で候補を絞る。
    val savedConversionDictionary = listOf(
        "とうきょう" to "東京", "さいたま" to "埼玉", "かわごえ" to "川越", "しんじゅく" to "新宿",
        "しぶや" to "渋谷", "よこはま" to "横浜", "おおさか" to "大阪", "なごや" to "名古屋",
        "ほっかいどう" to "北海道", "あいち" to "愛知", "かながわ" to "神奈川", "ちば" to "千葉",
        "ふくおか" to "福岡", "ひろしま" to "広島", "きょうと" to "京都", "こうべ" to "神戸",
        "にほん" to "日本", "にっぽん" to "日本", "かんとう" to "関東", "かんさい" to "関西",
        "とうほく" to "東北", "しこく" to "四国", "きゅうしゅう" to "九州", "ちゅうぶ" to "中部",
        "どうろ" to "道路", "こうそく" to "高速", "じゅうしょ" to "住所", "なまえ" to "名前",
        "めいしょう" to "名称", "えき" to "駅", "こうえん" to "公園", "びょういん" to "病院",
        "がっこう" to "学校", "しやくしょ" to "市役所", "ゆうびんきょく" to "郵便局", "こんびに" to "コンビニ",
        "すーぱー" to "スーパー", "ほてる" to "ホテル", "れすとらん" to "レストラン", "じどうしゃ" to "自動車",
        "かいしゃ" to "会社", "じたく" to "自宅", "きた" to "北", "みなみ" to "南",
        "ひがし" to "東", "にし" to "西", "ちゅうおう" to "中央", "しん" to "新",
        "ひがしぐち" to "東口", "にしぐち" to "西口", "みなみぐち" to "南口", "きたぐち" to "北口"
    )
    fun search(text: String) {
        if (text.isBlank()) return
        val requestId = ++destinationSearchGeneration
        val originPage = page
        focusedResultKey = null
        searchOriginPage = page
        parkingByFacility = emptyMap()
        parkingLookupBusy = false
        addSearchHistory(text)
        // 「送り」で名称候補を先に取得済みなら、検索ボタンでは通信を繰り返さず候補一覧を開く。
        if (page == "name" && nameSearchReady && nameSearchPreparedQuery == text.trim()) {
            nameSearchReady = false
            message = if (results.isEmpty()) "候補が見つかりませんでした" else ""
            navigateTo("results")
            return
        }
        nameSearchReady = false
        nameSearchPreparedQuery = ""
        scope.launch {
            busy = true
            message = "検索中…"
            try {
                val attempt = runSuspendCatching { searchDestinations(text, me, token) }
                    .onFailure { android.util.Log.e("DestinationSearch", "Search failed", it) }
                if (requestId != destinationSearchGeneration || page != originPage) return@launch
                results = attempt.getOrDefault(emptyList())
                    .sortedBy { candidate -> me?.let { dm(it, candidate.point) } ?: 0.0 }
                // 名称・住所・電話番号など、検索方法に関係なく全結果を地図へピン表示する。
                onNearby(results)
                message = if (results.isEmpty()) "候補が見つかりませんでした" else ""
                navigateTo("results")
            } finally {
                if (requestId == destinationSearchGeneration) busy = false
            }
        }
    }
    fun prepareNameSearch() {
        val text = query.trim()
        if (text.isBlank()) {
            message = "入力してください"
            return
        }
        if (busy || (nameSearchReady && nameSearchPreparedQuery == text)) return
        val requestId = ++destinationSearchGeneration
        val originPage = page
        scope.launch {
            busy = true
            message = "検索中…"
            try {
                val found = runSuspendCatching { searchDestinations(text, me, token) }
                    .onFailure { android.util.Log.e("DestinationSearch", "Name preview search failed", it) }
                    .getOrDefault(emptyList())
                    .sortedBy { candidate -> me?.let { dm(it, candidate.point) } ?: 0.0 }
                if (requestId != destinationSearchGeneration || page != originPage) return@launch
                results = found
                searchOriginPage = "name"
                nameSearchPreparedQuery = text
                nameSearchMatchCount = found.size
                nameSearchReady = true
                onNearby(found)
                message = if (found.isEmpty()) "候補が見つかりませんでした" else ""
                // ピンが地図に現れるタイミングに合わせ、動画から抽出した短い音を連続再生。
                if (carHeadUnitDisplay && Sfx.isKenwood && found.isNotEmpty()) {
                    repeat(minOf(found.size, 6)) {
                        kotlinx.coroutines.delay(112)
                        if (requestId != destinationSearchGeneration || page != originPage) return@launch
                        Sfx.play(Sfx.PIN_SET)
                    }
                }
            } finally {
                if (requestId == destinationSearchGeneration) busy = false
            }
        }
    }
    fun focusMapCandidate(index: Int, list: List<DestinationCandidate> = results) {
        if (list.isEmpty()) return
        val safeIndex = index.coerceIn(0, list.lastIndex)
        selectedResultIndex = safeIndex
        selectedCandidate = list[safeIndex]
        focusedResultKey = resultKey(list[safeIndex])
        onFocusCandidate(list[safeIndex])
        message = ""
    }
    fun openCandidateMap(candidate: DestinationCandidate) {
        arrivalCandidates = emptyList()
        val index = results.indexOfFirst { resultKey(it) == resultKey(candidate) }.coerceAtLeast(0)
        focusMapCandidate(index)
        navigateTo("candidate_map")
    }
    fun requestCandidateDestination() {
        val candidate = selectedCandidate ?: return
        val sameName = results.filter {
            it.name.trim().equals(candidate.name.trim(), ignoreCase = true)
        }.distinctBy { resultKey(it) }
        if (sameName.size > 1) {
            arrivalCandidates = sameName
            selectedResultIndex = sameName.indexOfFirst { resultKey(it) == resultKey(candidate) }.coerceAtLeast(0)
            showArrivalChoice = true
        } else {
            onPick(candidate)
        }
    }
    fun saveCandidatePlace() {
        val candidate = selectedCandidate ?: return
        val count = savedPrefs.getInt("map_saved_place_count", 0)
        savedPrefs.edit()
            .putString("map_saved_place_${count}_lat", candidate.point.latitude().toString())
            .putString("map_saved_place_${count}_lon", candidate.point.longitude().toString())
            .putString("map_saved_place_${count}_name", candidate.name)
            .putString("map_saved_place_${count}_address", candidate.address)
            .putString("map_saved_place_${count}_reading", "")
            .putString("map_saved_place_${count}_phone", "")
            .putString("map_saved_place_${count}_memo", "")
            .putString("map_saved_place_${count}_marker", "📍")
            .putString("map_saved_place_${count}_category", "特別")
            .putInt("map_saved_place_count", count + 1)
            .apply()
        Sfx.play(Sfx.CLICK)
        message = "登録地点に保存しました"
    }
    var nearbyCategoryId by remember { mutableStateOf("") }
    var nearbyActive by remember { mutableStateOf(false) }
    var nearbyRequestGeneration by remember { mutableIntStateOf(0) }
    fun nearby(id: String, label: String) {
        if (nearbyCenter == null) { message = "現在地を取得中です"; return }
        focusedResultKey = null
        nearbyCategoryId = id
        nearbyCategory = label
        nearbyActive = true
        navigateTo("nearby_results")
    }
    LaunchedEffect(nearbyActive, nearbyCategoryId, nearbyCenter, nearbySearchTick, page) {
        val requestId = ++nearbyRequestGeneration
        if (page != "nearby_results" || !nearbyActive || nearbyCategoryId.isBlank()) {
            busy = false
            return@LaunchedEffect
        }
        val origin = nearbyCenter
        if (origin == null) {
            busy = false
            return@LaunchedEffect
        }
        busy = true
        message = "周辺500mの施設を検索中…"
        try {
            val attempt = runSuspendCatching {
                searchNearbyDestinations(nearbyCategoryId, origin, token)
            }
            if (requestId != nearbyRequestGeneration) return@LaunchedEffect
            val failure = attempt.exceptionOrNull()
            if (failure != null) {
                android.util.Log.e(
                    "DestinationSearch",
                    "Nearby search failed category=$nearbyCategoryId center=${origin.latitude()},${origin.longitude()}",
                    failure
                )
                results = emptyList()
                onNearby(emptyList())
                val detail = generateSequence(failure as Throwable?) { it.cause }
                    .mapNotNull { it.message?.takeIf(String::isNotBlank) }
                    .firstOrNull()
                message = if (nearbyCategoryId == "parking") {
                    "駐車場データの取得に失敗しました${detail?.let { "：$it" } ?: ""}"
                } else {
                    "周辺検索に失敗しました${detail?.let { "：$it" } ?: ""}"
                }
                return@LaunchedEffect
            }
            val found = attempt.getOrDefault(emptyList())
                .filter { dm(origin, it.point) <= 500.0 }
                .sortedBy { dm(origin, it.point) }
            results = found
            onNearby(found)
            message = if (found.isEmpty()) {
                if (nearbyCategoryId == "parking") "OSMに登録された駐車場が半径500m以内にありません"
                else "半径500m以内に施設がありません"
            } else ""
        } finally {
            if (requestId == nearbyRequestGeneration) busy = false
        }
    }
    @Composable
    fun header(label: String, back: Boolean = page != rootSearchPage && page !in setOf("search_history", "saved_places")) {
        Row(Modifier.fillMaxWidth().background(Color(0xB8202A38)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (back) {
                Box(
                    Modifier.width(64.dp).height(34.dp)
                        .border(1.dp, Color.White, RoundedCornerShape(4.dp))
                        .clickable {
                            Sfx.play(Sfx.CLICK)
                            if (page in setOf("results", "nearby_results", "search_history", "saved_places")) {
                                onNearby(emptyList())
                                nearbyActive = false
                                // LaunchedEffect(page)の反映を待たず、戻る操作と同時に施設リスト表示状態を解除する。
                                onResultsVisibility(false)
                            }
                            goBack()
                            message = ""
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("戻る", color = Color.White, fontSize = 14.sp)
                }
                Spacer(Modifier.width(6.dp))
            }
            if (label.isNotEmpty()) Text(label, color = Color.White, fontSize = if (carHeadUnitDisplay) 20.sp else 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            Box(
                Modifier.width(if (carHeadUnitDisplay) 84.dp else 72.dp).height(if (carHeadUnitDisplay) 40.dp else 34.dp)
                    .border(1.dp, Color.White, RoundedCornerShape(4.dp))
                    .clickable { Sfx.play(Sfx.CLICK); onClose() },
                contentAlignment = Alignment.Center
            ) {
                Text("閉じる", color = Color.White, fontSize = if (carHeadUnitDisplay) 16.sp else 14.sp)
            }
        }
    }
    @Composable
    fun SearchMenuIcon(label: String, fallback: String) {
        if (label == "自宅") {
            Canvas(Modifier.size(58.dp)) {
                val w = size.width
                val h = size.height
                val roof = Path().apply {
                    moveTo(w * .5f, h * .06f); lineTo(w * .96f, h * .47f)
                    lineTo(w * .04f, h * .47f); close()
                }
                val body = Path().apply {
                    moveTo(w * .15f, h * .45f); lineTo(w * .85f, h * .45f)
                    lineTo(w * .85f, h * .94f); lineTo(w * .60f, h * .94f)
                    lineTo(w * .60f, h * .68f); lineTo(w * .40f, h * .68f)
                    lineTo(w * .40f, h * .94f); lineTo(w * .15f, h * .94f); close()
                }
                val outline = Stroke(width = 0.7.dp.toPx())
                drawPath(roof, Color(0xFF167BFF))
                drawPath(roof, Color.White, style = outline)
                drawPath(body, Color(0xFF167BFF))
                drawPath(body, Color.White, style = outline)
            }
            return
        }
        Box(
            Modifier.size(if (carHeadUnitDisplay) 66.dp else 58.dp)
                .background(Color(0xFF07151D), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            when (label) {
                "住所" -> Canvas(Modifier.size(if (carHeadUnitDisplay) 50.dp else 46.dp)) {
                    val w = size.width; val h = size.height
                    val pin = Path().apply {
                        moveTo(w * .5f, h * .96f)
                        cubicTo(w * .42f, h * .78f, w * .12f, h * .51f, w * .12f, h * .34f)
                        cubicTo(w * .12f, h * .02f, w * .88f, h * .02f, w * .88f, h * .34f)
                        cubicTo(w * .88f, h * .51f, w * .58f, h * .78f, w * .5f, h * .96f)
                        close()
                    }
                    drawPath(pin, Color(0xFF42E6D2))
                    drawCircle(Color(0xFF07151D), radius = size.minDimension * .105f,
                        center = Offset(w * .5f, h * .32f))
                }
                "名称" -> Text("あ", color = Color(0xFFE66BFF), fontSize = if (carHeadUnitDisplay) 48.sp else 44.sp, fontWeight = FontWeight.Bold)
                "電話番号" -> Canvas(Modifier.size(if (carHeadUnitDisplay) 50.dp else 46.dp).graphicsLayer(scaleX = -1f)) {
                    // 受話器のスピーカー・マイク側が左に来るよう左右反転。緑の配色と拡大後のサイズを維持する。
                    val handset = Path().apply {
                        moveTo(size.width * .20f, size.height * .13f)
                        cubicTo(size.width * .10f, size.height * .22f, size.width * .12f, size.height * .43f,
                            size.width * .30f, size.height * .63f)
                        cubicTo(size.width * .49f, size.height * .83f, size.width * .72f, size.height * .91f,
                            size.width * .83f, size.height * .79f)
                        lineTo(size.width * .94f, size.height * .65f)
                        cubicTo(size.width * .98f, size.height * .60f, size.width * .96f, size.height * .54f,
                            size.width * .90f, size.height * .50f)
                        lineTo(size.width * .73f, size.height * .39f)
                        cubicTo(size.width * .67f, size.height * .35f, size.width * .61f, size.height * .37f,
                            size.width * .57f, size.height * .43f)
                        lineTo(size.width * .49f, size.height * .53f)
                        cubicTo(size.width * .40f, size.height * .49f, size.width * .32f, size.height * .41f,
                            size.width * .28f, size.height * .32f)
                        lineTo(size.width * .37f, size.height * .24f)
                        cubicTo(size.width * .42f, size.height * .20f, size.width * .43f, size.height * .14f,
                            size.width * .38f, size.height * .09f)
                        lineTo(size.width * .27f, size.height * .04f)
                        cubicTo(size.width * .24f, size.height * .03f, size.width * .21f, size.height * .07f,
                            size.width * .20f, size.height * .13f)
                        close()
                    }
                    drawPath(handset, Color(0xFF36D66B))
                }
                "周辺" -> Image(
                    painter = painterResource(R.drawable.alpine_puck),
                    contentDescription = null,
                    modifier = Modifier.size(if (carHeadUnitDisplay) 52.dp else 48.dp),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFFFF3030))
                )
                "ジャンル" -> Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(Modifier.size(22.dp, 20.dp).background(Color(0xFF087F4C), RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                            Text("24", color = Color(0xFF42F59B), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(Modifier.size(22.dp, 20.dp).background(Color(0xFF44321B), RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                            Text("🍴", fontSize = 13.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(Modifier.size(22.dp, 20.dp).background(Color(0xFF501326), RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                            Text("⛽", fontSize = 13.sp)
                        }
                        Box(Modifier.size(22.dp, 20.dp).background(Color(0xFF102F58), RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                            Text("P", color = Color(0xFF31B8FF), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                else -> Text(fallback, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    @Composable
    fun tile(label: String, icon: String, square: Boolean = false, tileSize: Dp? = null, clickableTile: Boolean = true, action: () -> Unit) {
        val tileEdge = when (label) {
            "住所" -> Color(0xFF42E6D2)
            "名称" -> Color(0xFFD77BFF)
            "自宅" -> Color(0xFF167BFF)
            "電話番号" -> Color(0xFF36D66B)
            "周辺" -> Color(0xFFFF4545)
            "ジャンル" -> Color.White
            else -> Color(0xFF6BCBFF)
        }
        val tileModifier = when {
            tileSize != null -> Modifier.size(tileSize)
            square -> Modifier.fillMaxWidth().aspectRatio(1f)
            else -> Modifier.fillMaxWidth().height(100.dp)
        }
        Column(tileModifier.padding(if (carHeadUnitDisplay) 4.dp else 3.dp)
            .background(Color(0xA0182433), RoundedCornerShape(7.dp))
            .border(2.dp, tileEdge, RoundedCornerShape(7.dp))
            .then(if (clickableTile) Modifier.clickable(onClick = { Sfx.play(Sfx.CLICK); action() }) else Modifier)
            .padding(if (carHeadUnitDisplay) 8.dp else 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            SearchMenuIcon(label, icon)
            Text(label, color = Color.White, fontSize = if (carHeadUnitDisplay) 17.sp else 15.sp, fontWeight = FontWeight.Bold)
        }
    }
    @Composable
    fun keyboard(numbers: Boolean = false, modifier: Modifier = Modifier) {
        // 縦画面の検索かな入力はスマートフォン標準の12キー配列にする。
        // 横画面は従来の5行×10列を維持し、登録地点用キーボードにも影響させない。
        val kana12Rows = listOf(
            listOf("あ", "か", "さ"),
            listOf("た", "な", "は"),
            listOf("ま", "や", "ら"),
            listOf("わ", "記号", "空白")
        )
        val kana12Values = mapOf(
            "あ" to listOf("あ", "い", "う", "え", "お"),
            "か" to listOf("か", "き", "く", "け", "こ"),
            "さ" to listOf("さ", "し", "す", "せ", "そ"),
            "た" to listOf("た", "ち", "つ", "て", "と"),
            "な" to listOf("な", "に", "ぬ", "ね", "の"),
            "は" to listOf("は", "ひ", "ふ", "へ", "ほ"),
            "ま" to listOf("ま", "み", "む", "め", "も"),
            "や" to listOf("や", "ゆ", "よ"),
            "ら" to listOf("ら", "り", "る", "れ", "ろ"),
            "わ" to listOf("わ", "を", "ん", "ー"),
            "記号" to listOf("、", "。", "？", "！", "・")
        )
        var lastKanaKey by remember { mutableStateOf("") }
        var lastKanaTapMs by remember { mutableStateOf(0L) }
        var lastKanaCycleIndex by remember { mutableIntStateOf(0) }
        val rows = when {
            numbers -> listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("クリア", "0", "⌫")
            )
            portraitDisplay -> kana12Rows
            else -> kanaGrid.chunked(10)
        }
        Column(modifier.fillMaxWidth()) {
            rows.forEach { rowKeys ->
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    rowKeys.forEach { key ->
                        TextButton(
                            onClick = {
                                Sfx.play(Sfx.CLICK)
                                if (numbers) {
                                    query = when (key) {
                                        "⌫" -> query.dropLast(1)
                                        "クリア" -> ""
                                        else -> query + key
                                    }
                                } else if (portraitDisplay) {
                                    when (key) {
                                        "空白" -> {
                                            query += " "
                                            lastKanaKey = ""
                                        }
                                        else -> {
                                            val values = kana12Values[key].orEmpty()
                                            if (values.isNotEmpty()) {
                                                val tappedAt = System.currentTimeMillis()
                                                if (lastKanaKey == key && tappedAt - lastKanaTapMs < 700L && query.isNotEmpty()) {
                                                    lastKanaCycleIndex = (lastKanaCycleIndex + 1) % values.size
                                                    query = query.dropLast(1) + values[lastKanaCycleIndex]
                                                } else {
                                                    lastKanaCycleIndex = 0
                                                    query += values.first()
                                                }
                                                lastKanaKey = key
                                                lastKanaTapMs = tappedAt
                                            }
                                        }
                                    }
                                } else {
                                    when (key) {
                                        "小" -> query = applyKanaModifier(query, "小")
                                        "゛" -> query = applyKanaModifier(query, "゛")
                                        "゜" -> query = applyKanaModifier(query, "゜")
                                        "" -> Unit
                                        else -> query += key
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).fillMaxHeight().padding(2.dp)
                                .background(if (numbers) Color(0xA8263342) else Color(0xA81B2735))
                        ) {
                            if (!numbers && portraitDisplay) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(key, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                                    Text(kana12Values[key]?.joinToString("") ?: if (key == "空白") "space" else "記号",
                                        color = Color(0xFFB8C5D1), fontSize = 9.sp, maxLines = 1)
                                }
                            } else {
                                Text(key, color = Color.White, fontSize = if (numbers) 22.sp else 15.sp)
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.weight(0.85f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (numbers) {
                    Spacer(Modifier.weight(1f).fillMaxHeight())
                    TextButton(
                        onClick = { Sfx.play(Sfx.CLICK); search(query) },
                        modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xCC805800))
                    ) { Text("完了", color = Color.White) }
                } else {
                    TextButton(
                        onClick = { Sfx.play(Sfx.CLICK); query = query.dropLast(1); lastKanaKey = "" },
                        modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xA8303B49))
                    ) { Text("一文字削除", color = Color.White) }
                    Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf("゜", "゛", "小").forEach { key ->
                            TextButton(
                                onClick = {
                                    Sfx.play(Sfx.CLICK)
                                    lastKanaKey = ""
                                    when (key) {
                                        "小" -> query = applyKanaModifier(query, "小")
                                        "゛" -> query = applyKanaModifier(query, "゛")
                                        "゜" -> query = applyKanaModifier(query, "゜")
                                    }
                                },
                                modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xA8303B49))
                            ) { Text(key, color = Color.White, fontSize = 18.sp) }
                        }
                    }
                    TextButton(
                        onClick = { Sfx.play(Sfx.CLICK); search(if (page == "address_input") prefecture + query else query) },
                        modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xCC805800))
                    ) { Text("完了", color = Color.White) }
                }
            }
        }
    }
    var entranceStage by remember { mutableIntStateOf(0) }
    var overlayVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        overlayVisible = true
        kotlinx.coroutines.delay(375)
        entranceStage = 1
        kotlinx.coroutines.delay(375)
        entranceStage = 2
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds().background(
            if (page in setOf("results", "nearby_results", "candidate_map", "pin_actions") ||
                (carHeadUnitDisplay && page == "name")) Color.Transparent else Color.Black.copy(
                alpha = if (animateEntrance) animateFloatAsState(
                    if (overlayVisible) 0xB8 / 255f else 0f,
                    tween(750),
                    label = "searchOverlayAlpha"
                ).value else if (overlayVisible) 0xB8 / 255f else 0f
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val startX = with(density) { maxWidth.toPx() * 0.42f }
        val startY = with(density) { maxHeight.toPx() * 0.40f }
        val panelX = if (animateEntrance) animateFloatAsState(if (entranceStage >= 2) 0f else startX, tween(375), label = "searchPanelX").value else 0f
        val panelY = if (animateEntrance) animateFloatAsState(if (entranceStage >= 1) 0f else startY, tween(375), label = "searchPanelY").value else 0f
        val panelScale = if (animateEntrance) animateFloatAsState(if (entranceStage >= 2) 1f else 0.10f, tween(375), label = "searchPanelScale").value else 1f
        val mapPickerPage = page in setOf("candidate_map", "pin_actions")
        val fullKenwoodNamePage = carHeadUnitDisplay && page == "name"
        val fullKenwoodResultsPage = carHeadUnitDisplay && page == "results" && searchOriginPage == "name"
        val isRightEdgePanel = page in setOf("results", "nearby_results", "menu", "search_history", "saved_places") &&
            !fullKenwoodResultsPage
        val searchPanelShape = if (isRightEdgePanel) {
            RoundedCornerShape(topStart = 0.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 0.dp)
        } else RoundedCornerShape(10.dp)
        Column(
            (if (mapPickerPage || fullKenwoodNamePage || fullKenwoodResultsPage) {
                Modifier.fillMaxSize()
            } else if (page in setOf("results", "nearby_results")) {
                if (maxHeight > maxWidth) Modifier.fillMaxWidth().fillMaxHeight(0.50f).align(Alignment.TopCenter).clipToBounds()
                else Modifier.fillMaxWidth(if (carHeadUnitDisplay) 0.44f else 0.50f).fillMaxHeight().align(Alignment.CenterEnd).clipToBounds()
            } else if (page == "saved_keyboard") {
                Modifier.fillMaxSize()
            } else if (page in setOf("menu", "search_history", "saved_places")) {
                if (portraitDisplay) Modifier.fillMaxWidth().fillMaxHeight(0.76f).align(Alignment.TopCenter)
                else Modifier.width(maxWidth - mainPanelGap).fillMaxHeight(0.94f).align(Alignment.CenterEnd)
            } else {
                Modifier.fillMaxWidth(0.96f).fillMaxHeight(if (page in setOf("address_input", "name", "phone")) 0.99f else 0.94f)
            }).graphicsLayer {
                translationX = panelX
                translationY = panelY
                scaleX = panelScale
                scaleY = panelScale
                transformOrigin = TransformOrigin(1f, 1f)
            }
            .clip(searchPanelShape)
            .background(
                when {
                    mapPickerPage || fullKenwoodResultsPage || fullKenwoodNamePage -> Color.Transparent
                    else -> Color(0xB81D2735)
                }, searchPanelShape
            )
            .then(if (mapPickerPage || fullKenwoodResultsPage || fullKenwoodNamePage) Modifier
                else Modifier.border(2.dp, Color(0xFF667D91), searchPanelShape))) {
            when (page) {
                "menu" -> {
                    header("")
                    Column(Modifier.weight(1f).fillMaxWidth().padding(if (portraitDisplay) 0.dp else 6.dp)) {
                        Column(Modifier.weight(1f).fillMaxHeight().padding(0.dp)) {
                            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                                val tileSize = minOf(maxWidth / if (portraitDisplay) 2f else 3f,
                                    maxHeight / if (portraitDisplay) 3f else 2f)
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(if (portraitDisplay) 2 else 3),
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(0.dp),
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    items(listOf("住所","名称","自宅","電話番号","周辺","ジャンル")) { label ->
                                        val icon = when(label) {
                                            "住所" -> "●"; "名称" -> "あ"; "自宅" -> "⌂"; "電話番号" -> "☎"; "周辺" -> "➤"; else -> "▦"
                                        }
                                        Box(
                                            Modifier.fillMaxWidth().height(tileSize)
                                                .clickable {
                                                    Sfx.play(Sfx.CLICK)
                                                    when (label) {
                                                        "住所" -> { navigateTo("address_pref"); query = ""; message = "" }
                                                        "名称" -> {
                                                            // タイルの表示部分だけでなく、セル全体をタップ対象にする。
                                                            navigateTo("name")
                                                            query = ""
                                                            nameSearchReady = false
                                                            nameSearchPreparedQuery = ""
                                                            nameSearchMatchCount = 0
                                                            inputMode = "ひらがな"
                                                            freeWordMode = false
                                                            message = ""
                                                        }
                                                        "自宅" -> onHome()
                                                        "電話番号" -> { navigateTo("phone"); query = ""; message = "" }
                                                        "周辺" -> { navigateTo("nearby"); message = "" }
                                                        else -> message = "開発中です"
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            tile(label, icon, square = true, tileSize = tileSize, clickableTile = false) {}
                                        }
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth().height(if (carHeadUnitDisplay) 48.dp else 40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(
                                    onClick = {
                                        Sfx.play(Sfx.CLICK)
                                        if (canClearRoute) onGuidanceSettings() else message = "その他検索は準備中です"
                                    },
                                    modifier = Modifier.weight(1f).fillMaxHeight()
                                        .background(Color(0xA8303B49), RoundedCornerShape(5.dp))
                                        .border(1.dp, Color(0xFF667D91), RoundedCornerShape(5.dp))) {
                                    Text(if (canClearRoute) "案内設定" else "その他検索", color = Color.White, maxLines = 1)
                                }
                                TextButton(
                                    onClick = { if (canClearRoute) { Sfx.play(Sfx.CLICK); onClearRoute() } },
                                    enabled = canClearRoute,
                                    modifier = Modifier.weight(1f).fillMaxHeight()
                                        .background(if (canClearRoute) Color(0xCC805800) else Color(0x66303B49), RoundedCornerShape(5.dp))
                                        .border(1.dp, if (canClearRoute) Color(0xFFFFD36A) else Color(0xFF59616A), RoundedCornerShape(5.dp))
                                ) {
                                    Text("ルート消去", color = if (canClearRoute) Color.White else Color(0xFF858B92), maxLines = 1)
                                }
                            }
                        }
                    }
                }
                "search_history" -> {
                    header("検索履歴")
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("最大100件・新しい順", color = Color.LightGray, modifier = Modifier.weight(1f), fontSize = 12.sp)
                        TextButton(onClick = {
                            Sfx.play(Sfx.CLICK)
                            searchHistory = emptyList()
                            savedPrefs.edit().remove("destination_search_history").apply()
                        }) { Text("全消去", color = Color(0xFFFF8A80)) }
                    }
                    if (searchHistory.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("検索履歴はありません", color = Color.LightGray)
                        }
                    } else {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                            searchHistory.forEachIndexed { index, term ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                    .background(Color(0xB8303B49), RoundedCornerShape(5.dp))
                                    .clickable { Sfx.play(Sfx.CLICK); query = term; search(term) }
                                    .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("⌕", color = Color(0xFF4FD8FF), fontSize = 22.sp)
                                    Text(term, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                                    TextButton(onClick = {
                                        Sfx.play(Sfx.CLICK)
                                        searchHistory = searchHistory.toMutableList().also { it.removeAt(index) }
                                        val arr = org.json.JSONArray()
                                        searchHistory.forEach { arr.put(it) }
                                        savedPrefs.edit().putString("destination_search_history", arr.toString()).apply()
                                    }) { Text("削除", color = Color.LightGray) }
                                }
                            }
                        }
                    }
                }
                "saved_places" -> {
                    header("登録地点")
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (category in listOf("特別", "その他")) {
                            TextButton(onClick = { Sfx.play(Sfx.CLICK); savedCategory = category },
                                modifier = Modifier.weight(1f).background(if (savedCategory == category) Color(0xCC246A9B) else Color(0xA8303B49), RoundedCornerShape(5.dp))) {
                                Text(category, color = Color.White)
                            }
                        }
                        TextButton(onClick = { Sfx.play(Sfx.CLICK) }, modifier = Modifier.background(Color(0xA8303B49), RoundedCornerShape(5.dp))) {
                            Text("登録順▼", color = Color.White)
                        }
                    }
                    val savedCount = savedPrefs.getInt("map_saved_place_count", 0)
                    val savedItems = (0 until savedCount).mapNotNull { index ->
                        val category = savedPrefs.getString("map_saved_place_${index}_category", "その他") ?: "その他"
                        val lat = savedPrefs.getString("map_saved_place_${index}_lat", null)?.toDoubleOrNull()
                        val lon = savedPrefs.getString("map_saved_place_${index}_lon", null)?.toDoubleOrNull()
                        if (category != savedCategory || lat == null || lon == null) null
                        else Triple(index, savedPrefs.getString("map_saved_place_${index}_name", "登録地点 ${index + 1}") ?: "登録地点 ${index + 1}", Point.fromLngLat(lon, lat))
                    }
                    if (savedItems.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("登録地点はありません", color = Color.LightGray)
                        }
                    } else {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                            savedItems.forEach { item ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                    .background(Color(0xB8303B49), RoundedCornerShape(5.dp))
                                    .clickable {
                                        Sfx.play(Sfx.CLICK)
                                        selectedSavedIndex = item.first
                                        savedAddress = savedPrefs.getString("map_saved_place_${item.first}_address", item.second) ?: item.second
                                        savedReading = savedPrefs.getString("map_saved_place_${item.first}_reading", "") ?: ""
                                        savedPhone = savedPrefs.getString("map_saved_place_${item.first}_phone", "") ?: ""
                                        savedMemo = savedPrefs.getString("map_saved_place_${item.first}_memo", "") ?: ""
                                        savedMarker = savedPrefs.getString("map_saved_place_${item.first}_marker", "📍") ?: "📍"
                                        savedLat = item.third.latitude().toString()
                                        savedLon = item.third.longitude().toString()
                                        savedDetailTab = 0
                                        navigateTo("saved_detail")
                                    }
                                    .padding(horizontal = 10.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(savedPrefs.getString("map_saved_place_${item.first}_marker", "📍") ?: "📍", fontSize = 20.sp)
                                    Text(item.second, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                                    TextButton(onClick = {
                                        Sfx.play(Sfx.CLICK)
                                        val all = (0 until savedCount).mapNotNull { i ->
                                            val lat = savedPrefs.getString("map_saved_place_${i}_lat", null)
                                            val lon = savedPrefs.getString("map_saved_place_${i}_lon", null)
                                            if (i == item.first || lat == null || lon == null) null else Triple(
                                                savedPrefs.getString("map_saved_place_${i}_name", "登録地点 ${i + 1}"),
                                                savedPrefs.getString("map_saved_place_${i}_category", "その他"),
                                                lat to lon
                                            )
                                        }
                                        // ナビ設定には触れず、登録地点のキーだけを詰め直す。
                                        val edit = savedPrefs.edit()
                                        for (i in 0 until savedCount) {
                                            edit.remove("map_saved_place_${i}_name")
                                                .remove("map_saved_place_${i}_category")
                                                .remove("map_saved_place_${i}_lat")
                                                .remove("map_saved_place_${i}_lon")
                                        }
                                        all.forEachIndexed { n, entry ->
                                            edit.putString("map_saved_place_${n}_name", entry.first)
                                                .putString("map_saved_place_${n}_category", entry.second)
                                                .putString("map_saved_place_${n}_lat", entry.third.first)
                                                .putString("map_saved_place_${n}_lon", entry.third.second)
                                        }
                                        edit.putInt("map_saved_place_count", all.size).apply()
                                    }) { Text("消去", color = Color(0xFFFF8A80)) }
                                }
                            }
                        }
                    }
                }
                "saved_keyboard" -> {
                    Column(Modifier.fillMaxSize().background(Color(0xFF111A25)).padding(12.dp)) {
                        header("登録地点", back = true)
                        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).background(Color(0xFF263342), RoundedCornerShape(6.dp)).padding(14.dp)) {
                            Text(currentSavedKeyboardText().ifBlank { "入力してください" }, color = if (currentSavedKeyboardText().isBlank()) Color.LightGray else Color.White, fontSize = 22.sp)
                        }
                        if (savedKeyboardTarget == "TEL") {
                            val phoneKeys = listOf("1","2","3","4","5","6","7","8","9","クリア","0","⌫")
                            LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.weight(1f).fillMaxWidth()) {
                                items(phoneKeys) { key ->
                                    TextButton(onClick = { Sfx.play(Sfx.CLICK); appendSavedNumber(key) },
                                        modifier = Modifier.padding(3.dp).fillMaxWidth().height(64.dp).background(Color(0xFF253447), RoundedCornerShape(5.dp))) {
                                        Text(key, color = Color.White, fontSize = if (key == "クリア") 16.sp else 25.sp)
                                    }
                                }
                            }
                        } else {
                            LazyVerticalGrid(columns = GridCells.Fixed(10), modifier = Modifier.weight(1f).fillMaxWidth()) {
                                items(kanaGrid) { key ->
                                    TextButton(onClick = { Sfx.play(Sfx.CLICK); if (key.isNotEmpty()) appendSavedKana(key) },
                                        modifier = Modifier.padding(2.dp).fillMaxWidth().height(42.dp).background(Color(0xFF253447), RoundedCornerShape(5.dp))) {
                                        Text(key, color = Color.White, fontSize = 18.sp)
                                    }
                                }
                            }
                            val composing = currentSavedKeyboardText()
                            val conversionCandidates = remember(composing) {
                                if (composing.isBlank()) emptyList() else {
                                    val exact = savedConversionDictionary.filter { it.first == composing }.map { it.second }
                                    val prefix = savedConversionDictionary.filter { it.first.startsWith(composing) && it.first != composing }.map { it.second }
                                    (exact + prefix + composing + android.icu.text.Transliterator
                                        .getInstance("Hiragana-Katakana").transliterate(composing))
                                        .distinct().take(6)
                                }
                            }
                            Row(Modifier.fillMaxWidth().height(48.dp).background(Color(0xFF202A38), RoundedCornerShape(5.dp))
                                .padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (conversionCandidates.isEmpty()) {
                                    Text("予測変換", color = Color(0xFF9EADBD), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp))
                                } else {
                                    conversionCandidates.forEach { candidate ->
                                        TextButton(onClick = {
                                            Sfx.play(Sfx.CLICK)
                                            updateSavedText(candidate)
                                        }, modifier = Modifier.weight(1f).height(40.dp)) {
                                            Text(candidate, color = Color.White, fontSize = 15.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            TextButton(onClick = { Sfx.play(Sfx.CLICK); if (savedKeyboardTarget == "TEL") appendSavedNumber("⌫") else appendSavedKana("⌫") },
                                modifier = Modifier.weight(1f).height(54.dp).background(Color(0xFF3A4655), RoundedCornerShape(5.dp))) { Text("一文字削除", color = Color.White, fontSize = 16.sp) }
                            if (savedKeyboardTarget == "TEL") {
                                TextButton(onClick = { Sfx.play(Sfx.CLICK); returnFromSavedKeyboard() },
                                    modifier = Modifier.weight(1f).height(54.dp).background(Color(0xFF805800), RoundedCornerShape(5.dp))) { Text("完了", color = Color.White, fontSize = 16.sp) }
                            } else {
                                Row(Modifier.weight(1f).height(54.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    listOf("゜", "゛", "小").forEach { key ->
                                        TextButton(onClick = { Sfx.play(Sfx.CLICK); appendSavedKana(key) },
                                            modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFF3A4655), RoundedCornerShape(5.dp))) {
                                            Text(key, color = Color.White, fontSize = 18.sp)
                                        }
                                    }
                                }
                                TextButton(onClick = { Sfx.play(Sfx.CLICK); navigateTo("saved_detail") },
                                    modifier = Modifier.weight(1f).height(54.dp).background(Color(0xFF805800), RoundedCornerShape(5.dp))) { Text("完了", color = Color.White, fontSize = 16.sp) }
                            }
                        }
                    }
                }
                "saved_detail" -> {
                    header("登録地点")
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf("基本情報", "マーク情報", "位置情報", "詳細情報").forEachIndexed { index, label ->
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                .background(if (savedDetailTab == index) Color(0xFFB78A35) else Color(0xFF303B49))
                                .clickable { Sfx.play(Sfx.CLICK); savedDetailTab = index }
                                .padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                    when (savedDetailTab) {
                        0 -> {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
                                @Composable
                                fun detailField(label: String, value: String, onValue: (String) -> Unit, keyboard: KeyboardType = KeyboardType.Text, multiline: Boolean = false, appKeyboard: Boolean = false) {
                                    Row(Modifier.fillMaxWidth().heightIn(min = if (multiline) 76.dp else 54.dp)
                                        .border(width = 0.5.dp, color = if (appKeyboard && savedKeyboardTarget == label) Color(0xFFFFD36A) else Color(0xFF536273))
                                        .clickable(enabled = appKeyboard) { savedKeyboardTarget = label; navigateTo("saved_keyboard"); Sfx.play(Sfx.CLICK) }
                                        .padding(horizontal = 7.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.width(76.dp).background(Color(0xFF52677D), RoundedCornerShape(3.dp)).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                            Text(label, color = Color.White, fontSize = 14.sp)
                                        }
                                        BasicTextField(
                                            value = value, onValueChange = onValue,
                                            modifier = Modifier.weight(1f).padding(horizontal = 9.dp).onFocusChanged { if (it.isFocused && !appKeyboard) Sfx.play(Sfx.CLICK) },
                                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 15.sp),
                                            readOnly = appKeyboard,
                                            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                                            singleLine = !multiline,
                                            decorationBox = { inner ->
                                                Box {
                                                    if (value.isBlank()) Text(if (label == "読み") "カタカナで入力" else "タップして編集", color = Color(0xFF8995A2), fontSize = 13.sp)
                                                    inner()
                                                }
                                            }
                                        )
                                    }
                                }
                                detailField("名称", savedAddress, { savedAddress = it }, appKeyboard = true)
                                detailField("読み", savedReading, { savedReading = it }, appKeyboard = true)
                                detailField("TEL", savedPhone, { savedPhone = it }, KeyboardType.Phone, appKeyboard = true)
                                detailField("メモ", savedMemo, { savedMemo = it }, multiline = true, appKeyboard = true)

                            }
                        }
                        1 -> {
                            Column(Modifier.weight(1f).padding(14.dp)) {
                                Text("地図上に表示するマーク", color = Color.White, fontSize = 15.sp)
                                Spacer(Modifier.height(12.dp))
                                val markerChoices = listOf("🏠" to "自宅", "🏫" to "学校", "🏢" to "職場", "📍" to "一般", "⭐" to "お気に入り")
                                markerChoices.chunked(3).forEach { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { (symbol, label) ->
                                            Column(Modifier.weight(1f).padding(vertical = 5.dp)
                                                .background(if (savedMarker == symbol) Color(0xFF315D7B) else Color(0xFF263342), RoundedCornerShape(7.dp))
                                                .border(1.dp, if (savedMarker == symbol) Color(0xFFFFC45C) else Color(0xFF536273), RoundedCornerShape(7.dp))
                                                .clickable { Sfx.play(Sfx.CLICK); savedMarker = symbol }.padding(10.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(symbol, fontSize = 30.sp)
                                                Text(label, color = Color.White, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                                Text("※ マーク画像は専用アイコン素材に差し替え予定", color = Color.LightGray, fontSize = 10.sp)
                            }
                        }
                        2 -> {
                            Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("緯度　$savedLat", color = Color.White, fontSize = 16.sp)
                                Text("経度　$savedLon", color = Color.White, fontSize = 16.sp)
                                Text("この情報は編集できません", color = Color.LightGray, fontSize = 12.sp)
                            }
                        }
                        else -> {
                            Column(Modifier.weight(1f).padding(16.dp)) {
                                Text("詳細情報", color = Color.White, fontSize = 16.sp)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            Sfx.play(Sfx.CLICK)
                            if (selectedSavedIndex >= 0) savedPrefs.edit()
                                .putString("map_saved_place_${selectedSavedIndex}_name", savedAddress.ifBlank { "登録地点 ${selectedSavedIndex + 1}" })
                                .putString("map_saved_place_${selectedSavedIndex}_address", savedAddress)
                                .putString("map_saved_place_${selectedSavedIndex}_reading", savedReading)
                                .putString("map_saved_place_${selectedSavedIndex}_phone", savedPhone)
                                .putString("map_saved_place_${selectedSavedIndex}_memo", savedMemo)
                                .putString("map_saved_place_${selectedSavedIndex}_marker", savedMarker)
                                .apply()
                            navigateTo("saved_places")
                            message = "登録地点を保存しました"
                        }) { Text("保存", color = Color(0xFFFFD36A)) }
                        TextButton(onClick = {
                            Sfx.play(Sfx.CLICK)
                            val lat = savedLat.toDoubleOrNull()
                            val lon = savedLon.toDoubleOrNull()
                            if (lat != null && lon != null) onPick(DestinationCandidate(Point.fromLngLat(lon, lat), savedAddress.ifBlank { "登録地点" }, savedAddress, "saved"))
                        }) { Text("目的地に設定", color = Color.White) }
                    }
                }
                "address_pref" -> {
                    header("住所：都道府県を選択")
                    LazyVerticalGrid(columns = GridCells.Fixed(4), modifier = Modifier.weight(1f).padding(8.dp)) {
                        items(JAPAN_PREFECTURES) { pref ->
                            TextButton(onClick = { Sfx.play(Sfx.CLICK); prefecture = pref; query = ""; navigateTo("address_input") },
                                modifier = Modifier.padding(2.dp).background(Color(0xA8263442))) {
                                Text(pref, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
                "name" -> {
                    if (carHeadUnitDisplay) {
                        KenwoodNameSearchScreen(
                            query = query,
                            inputMode = inputMode,
                            freeWordMode = freeWordMode,
                            searchReady = nameSearchReady,
                            matchCount = nameSearchMatchCount,
                            onBack = {
                                Sfx.play(Sfx.CLICK)
                                if (rootSearchPage == "name") onClose() else goBack()
                            },
                            onToggleFreeWord = { freeWordMode = !freeWordMode; Sfx.play(Sfx.CLICK) },
                            onToggleInput = {
                                val nextMode = if (inputMode == "ひらがな") "カタカナ" else "ひらがな"
                                val converter = android.icu.text.Transliterator.getInstance(
                                    if (nextMode == "カタカナ") "Hiragana-Katakana" else "Katakana-Hiragana"
                                )
                                query = converter.transliterate(query)
                                inputMode = nextMode
                                nameSearchReady = false
                                nameSearchPreparedQuery = ""
                                Sfx.play(Sfx.CLICK)
                            },
                            onKanaInput = { kana ->
                                val value = if (inputMode == "カタカナ") {
                                    android.icu.text.Transliterator.getInstance("Hiragana-Katakana").transliterate(kana)
                                } else kana
                                query += value
                                nameSearchReady = false
                                nameSearchPreparedQuery = ""
                            },
                            onBackspace = {
                                query = query.dropLast(1)
                                nameSearchReady = false
                                nameSearchPreparedQuery = ""
                                Sfx.play(Sfx.CLICK)
                            },
                            onModifier = { modifier ->
                                query = applyKanaModifier(query, modifier)
                                nameSearchReady = false
                                nameSearchPreparedQuery = ""
                                Sfx.play(Sfx.CLICK)
                            },
                            onSend = { prepareNameSearch() },
                            onSearch = { search(query) }
                        )
                    } else {
                        header("名称で探す")
                        Box(Modifier.fillMaxWidth().padding(10.dp).background(Color(0xB8111A25), RoundedCornerShape(4.dp)).padding(12.dp)) {
                            Text(if (query.isBlank()) "入力してください" else query,
                                color = if (query.isBlank()) Color.LightGray else Color.White, fontSize = 20.sp)
                        }
                        keyboard(modifier = Modifier.weight(1f).fillMaxWidth())
                    }
                }
                "address_input", "phone" -> {
                    header(if (page == "address_input") prefecture + "：住所入力" else "電話番号で探す")
                    Box(Modifier.fillMaxWidth().padding(10.dp).background(Color(0xB8111A25), RoundedCornerShape(4.dp)).padding(12.dp)) {
                        Text(if (query.isBlank()) "入力してください" else query,
                            color = if (query.isBlank()) Color.LightGray else Color.White, fontSize = 20.sp)
                    }
                    keyboard(numbers = page == "phone", modifier = Modifier.weight(1f).fillMaxWidth())
                }
                "nearby" -> {
                    header("周辺施設")
                    Column(Modifier.weight(1f).padding(12.dp)) {
                        Text("${originLabel}周辺の施設を地図に表示します", color = Color.White)
                        LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.weight(1f)) {
                            items(listOf("コンビニ","ガソリンスタンド","スーパー","レストラン","駐車場")) { label ->
                                val pair = when(label) {
                                    "コンビニ" -> "convenience_store" to "🏪"
                                    "ガソリンスタンド" -> "gas_station" to "⛽"
                                    "スーパー" -> "supermarket" to "▤"
                                    "レストラン" -> "restaurant" to "♨"
                                    else -> "parking" to "🅿️"
                                }
                                tile(label, pair.second) { nearby(pair.first, label) }
                            }
                        }
                    }
                }
                "results", "nearby_results" -> {
                    if (carHeadUnitDisplay && page == "results" && searchOriginPage == "name") {
                        KenwoodNameResultsScreen(
                            results = results,
                            currentPosition = me,
                            onBack = { page = "name"; Sfx.play(Sfx.CLICK) },
                            onSelect = { candidate -> Sfx.play(Sfx.CLICK); openCandidateMap(candidate) },
                            onAreaSelect = {
                                if (results.isNotEmpty()) openCandidateMap(results.first())
                                else message = "地図に表示できる候補がありません"
                            }
                        )
                    } else {
                    header(if (page == "results") "施設リスト" else nearbyCategory + "：施設リスト")
                    Row(Modifier.fillMaxWidth().padding(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(results.size.toString() + "件", color = Color.White)
                            if ((page == "nearby_results" && nearbyCategoryId == "parking") ||
                                (page == "results" && searchOriginPage == "name" &&
                                    (parkingLookupBusy || parkingByFacility.isNotEmpty()))) {
                                Text("© OpenStreetMap contributors", color = Color.LightGray, fontSize = 9.sp)
                            }
                        }
                        Text("距離順", color = Color(0xFFFFD36A))
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).clipToBounds().padding(horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(results, key = { index, candidate -> "$index:${resultKey(candidate)}" }) { _, candidate ->
                            val candidateKey = resultKey(candidate)
                            val isFocused = focusedResultKey == candidateKey
                            val parkingForFacility = parkingByFacility[candidateKey].orEmpty()
                            val measureOrigin = if (page == "nearby_results") nearbyCenter else me
                            val meters = measureOrigin?.let { dm(it, candidate.point) } ?: 0.0
                            val bearing = measureOrigin?.let { bearingDeg(it, candidate.point) } ?: 0.0
                            val compass = listOf("↑","↗","→","↘","↓","↙","←","↖")[
                                (((bearing / 45.0).roundToInt() % 8) + 8) % 8]
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                .background(if (isFocused) Color(0xCC66501B) else Color(0xB8303B49), RoundedCornerShape(5.dp))
                                .border(if (isFocused) 2.dp else 1.dp, if (isFocused) Color(0xFFFFD36A) else Color(0xFF536273), RoundedCornerShape(5.dp))
                                .clickable {
                                    Sfx.play(Sfx.CLICK)
                                    if (focusedResultKey == candidateKey) {
                                        focusedResultKey = null
                                        onPick(candidate)
                                    } else {
                                        focusedResultKey = candidateKey
                                        onFocusCandidate(candidate)
                                        message = ""
                                    }
                                }.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.width(46.dp).height(26.dp)
                                        .background(Color(0xFF172633), RoundedCornerShape(5.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(compass, color = Color(0xFF4FD8FF), fontSize = 23.sp)
                                }
                                Text("📍", color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 6.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(candidate.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    if (candidate.address.isNotBlank()) Text(candidate.address, color = Color.LightGray, fontSize = 10.sp, maxLines = 2)
                                    if (page == "results" && searchOriginPage == "name") {
                                        when {
                                            parkingLookupBusy -> Text("近くの駐車場を検索中…",
                                                color = Color(0xFF9CCBFF), fontSize = 10.sp, maxLines = 1)
                                            parkingForFacility.isNotEmpty() -> Text(
                                                "🅿 " + parkingForFacility.joinToString(" ・ ") {
                                                    "${it.name}（${dm(candidate.point, it.point).roundToInt()}m）"
                                                },
                                                color = Color(0xFF9CCBFF), fontSize = 10.sp, maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            else -> Text("近くの駐車場データなし",
                                                color = Color.LightGray, fontSize = 10.sp, maxLines = 1)
                                        }
                                    }
                                }
                                Text(if (meters >= 1000) "%.1fkm".format(meters/1000) else meters.toInt().toString()+"m",
                                    color = Color(0xFFFFD36A), fontSize = 12.sp)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { Sfx.play(Sfx.CLICK); onVia(candidate) }) { Text("経由地", color = Color.LightGray) }
                            }
                        }
                    }
                    }
                }
                "candidate_map" -> {
                    val candidateList = if (arrivalCandidates.isNotEmpty()) arrivalCandidates else results
                    val candidate = selectedCandidate
                    if (candidate != null && candidateList.isNotEmpty()) {
                        KenwoodCandidateMapOverlay(
                            candidate = candidate,
                            currentPosition = me,
                            index = selectedResultIndex,
                            count = candidateList.size,
                            onBack = { page = "results"; arrivalCandidates = emptyList(); Sfx.play(Sfx.CLICK) },
                            onList = { page = "results"; arrivalCandidates = emptyList(); Sfx.play(Sfx.CLICK) },
                            onPrevious = {
                                val next = (selectedResultIndex - 1 + candidateList.size) % candidateList.size
                                focusMapCandidate(next, candidateList)
                                Sfx.play(Sfx.CLICK)
                            },
                            onNext = {
                                val next = (selectedResultIndex + 1) % candidateList.size
                                focusMapCandidate(next, candidateList)
                                Sfx.play(Sfx.CLICK)
                            },
                            onSelectPin = { Sfx.play(Sfx.CLICK); navigateTo("pin_actions") }
                        )
                    }
                }
                "pin_actions" -> {
                    selectedCandidate?.let { candidate ->
                        KenwoodPinActionsOverlay(
                            candidate = candidate,
                            currentPosition = me,
                            onDestination = { requestCandidateDestination() },
                            onDetails = { showCandidateDetails = true; Sfx.play(Sfx.CLICK) },
                            onRegister = { saveCandidatePlace() },
                            onNearby = { nearbyCategory = ""; navigateTo("nearby"); Sfx.play(Sfx.CLICK) },
                            onTraffic = {
                                message = "交通情報の切替は地図画面で行えます"
                                Sfx.play(Sfx.CLICK)
                            },
                            onClose = { navigateTo("candidate_map"); Sfx.play(Sfx.CLICK) }
                        )
                    }
                }
            }
        }
        if (showArrivalChoice && arrivalCandidates.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { showArrivalChoice = false; arrivalCandidates = emptyList() },
                containerColor = Color(0xFF1D2C75),
                title = { Text("到着地点の選択", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Text("この施設には複数の到着地点情報があります。到着地点を選択しますか？",
                        color = Color.White)
                },
                confirmButton = {
                    TextButton(onClick = {
                        showArrivalChoice = false
                        selectedResultIndex = arrivalCandidates.indexOfFirst {
                            resultKey(it) == selectedCandidate?.let(::resultKey)
                        }.coerceAtLeast(0)
                        focusMapCandidate(selectedResultIndex, arrivalCandidates)
                        navigateTo("candidate_map")
                        Sfx.play(Sfx.CLICK)
                    }) { Text("はい", color = Color(0xFF54F5D0)) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showArrivalChoice = false
                        val candidate = selectedCandidate
                        arrivalCandidates = emptyList()
                        if (candidate != null) onPick(candidate)
                    }) { Text("いいえ", color = Color.White) }
                }
            )
        }
        if (showCandidateDetails) {
            val candidate = selectedCandidate
            AlertDialog(
                onDismissRequest = { showCandidateDetails = false },
                containerColor = Color(0xFF1D2C75),
                title = { Text(candidate?.name ?: "地点詳細", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(candidate?.address.orEmpty(), color = Color.White)
                        candidate?.let {
                            Text("緯度  %.6f".format(it.point.latitude()), color = Color(0xFFB7E7F2))
                            Text("経度  %.6f".format(it.point.longitude()), color = Color(0xFFB7E7F2))
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showCandidateDetails = false }) { Text("閉じる", color = Color.White) }
                }
            )
        }
        if (page in setOf("menu", "search_history", "saved_places")) {
            Column((if (portraitDisplay) Modifier.fillMaxWidth().fillMaxHeight(0.22f).align(Alignment.BottomStart)
                else Modifier.align(Alignment.CenterStart).width(sidebarWidth).fillMaxHeight(0.94f))
                .graphicsLayer {
                    translationX = panelX
                    translationY = panelY
                    scaleX = panelScale
                    scaleY = panelScale
                    // 独立パネルと同じ画面右下を拡大縮小の基準点にする
                    transformOrigin = TransformOrigin((maxWidth / sidebarWidth), 1f)
                }
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 16.dp))
                .background(Color(0xA0182433), RoundedCornerShape(topStart = 16.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 16.dp))
                .border(2.dp, Color(0xFF667D91), RoundedCornerShape(topStart = 16.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 16.dp)).padding(6.dp)) {
                if (portraitDisplay) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf("検索", "履歴", "登録地点").forEach { label ->
                            val selected = (label == "検索" && page == "menu") ||
                                (label == "履歴" && page == "search_history") ||
                                (label == "登録地点" && page == "saved_places")
                            Column(Modifier.weight(1f).fillMaxHeight()
                                .background(if (selected) Color(0xCC805800) else Color(0xA8303B49), RoundedCornerShape(5.dp))
                                .clickable {
                                    Sfx.play(Sfx.CLICK)
                                    when (label) {
                                        "検索" -> navigateTo("menu")
                                        "履歴" -> {
                                            searchHistory = runCatching {
                                                val arr = org.json.JSONArray(savedPrefs.getString("destination_search_history", "[]") ?: "[]")
                                                List(arr.length()) { arr.getString(it) }
                                            }.getOrDefault(emptyList())
                                            navigateTo("search_history")
                                        }
                                        "登録地点" -> { savedCategory = "特別"; navigateTo("saved_places") }
                                    }
                                }, horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center) {
                                SearchMenuIcon(label, carHeadUnitDisplay)
                                Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        Column(Modifier.weight(1f).fillMaxHeight()
                            .background(Color(0xA0182433), RoundedCornerShape(5.dp))
                            .border(1.dp, Color.White, RoundedCornerShape(5.dp))
                            .clickable { Sfx.play(Sfx.CLICK); onSettings() },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("⚙", color = Color.White, fontSize = 22.sp)
                            Text("設定", color = Color.White, fontSize = 12.sp)
                        }
                    }
                } else {
                Text("目的地検索", color = Color.White, fontSize = if (carHeadUnitDisplay) 20.sp else 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().padding(8.dp))
                listOf("検索", "履歴", "登録地点").forEachIndexed { index, label ->
                    val selected = (label == "検索" && page == "menu") ||
                        (label == "履歴" && page == "search_history") ||
                        (label == "登録地点" && page == "saved_places")
                    Column(Modifier.fillMaxWidth().weight(1f)) {
                        Column(Modifier.fillMaxWidth().weight(1f)
                            .background(if (selected) Color(0xCC805800) else Color.Transparent)
                            .clickable {
                                Sfx.play(Sfx.CLICK)
                                when (label) {
                                    "検索" -> navigateTo("menu")
                                    "履歴" -> {
                                        searchHistory = runCatching {
                                            val arr = org.json.JSONArray(savedPrefs.getString("destination_search_history", "[]") ?: "[]")
                                            List(arr.length()) { arr.getString(it) }
                                        }.getOrDefault(emptyList())
                                        navigateTo("search_history")
                                    }
                                    "登録地点" -> { savedCategory = "特別"; navigateTo("saved_places") }
                                    else -> onSettings()
                                }
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            SearchMenuIcon(label, carHeadUnitDisplay)
                            Spacer(Modifier.height(3.dp))
                            Text(label, color = Color.White, fontSize = if (carHeadUnitDisplay) 15.sp else 13.sp, maxLines = 1)
                        }
                        if (index < 2) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF89929C)))
                    }
                }
                Box(Modifier.fillMaxWidth().height(if (carHeadUnitDisplay) 48.dp else 44.dp).background(Color(0xA0182433), RoundedCornerShape(4.dp))
                    .border(1.dp, Color.White, RoundedCornerShape(4.dp))
                    .clickable { Sfx.play(Sfx.CLICK); onSettings() }, contentAlignment = Alignment.Center) {
                    Text("⚙ 設定", color = Color.White, fontSize = if (carHeadUnitDisplay) 17.sp else 15.sp)
                }
                }
            }
        }
        // 検索・周辺検索・エラー・操作案内を、画面下ではなく中央のフローティングポップアップに統一する。
        LaunchedEffect(message, busy) {
            if (message.isNotBlank() && !busy) {
                val shown = message
                kotlinx.coroutines.delay(2600)
                if (message == shown && !busy) message = ""
            }
        }
        if (busy || message.isNotBlank()) {
            Box(
                Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {
                    if (!busy) message = ""
                }.padding(top = maxHeight * 0.12f),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    Modifier.fillMaxWidth(0.78f)
                        .background(Color(0xFF34434E), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFF6C7C87), RoundedCornerShape(8.dp))
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (busy) "検索中です" else message,
                        color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Medium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    if (busy) {
                        Text("しばらくお待ちください", color = Color.White, fontSize = 19.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            color = Color(0xFFB8D9EA),
                            strokeWidth = 2.5.dp
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun DisplayModePreview(mode: String) {
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(5.dp))) {
        val w = size.width; val h = size.height
        drawRect(Color(0xFF10283A))
        for (i in 1..5) {
            val x = w * i / 6f
            drawLine(Color(0xFF36566B), Offset(x, 0f), Offset(x + w * 0.08f, h), 2.dp.toPx())
            val y = h * i / 6f
            drawLine(Color(0xFF36566B), Offset(0f, y), Offset(w, y - h * 0.05f), 2.dp.toPx())
        }
        val road = Path().apply {
            moveTo(w * 0.12f, h * 0.95f); cubicTo(w * 0.28f, h * 0.65f, w * 0.58f, h * 0.5f, w * 0.88f, h * 0.04f)
        }
        drawPath(road, Color(0xFF167FE8), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5.dp.toPx()))
        if (mode == "highway") {
            drawRect(Color(0xCC087D3C), topLeft = Offset(w * 0.53f, h * 0.05f), size = androidx.compose.ui.geometry.Size(w * 0.43f, h * 0.35f))
            for (i in 0..2) drawLine(Color.White, Offset(w * (0.62f + i * 0.12f), h * 0.25f), Offset(w * (0.62f + i * 0.12f), h * 0.1f), 2.dp.toPx())
        } else {
            drawCircle(Color(0xFF29A9FF), 6.dp.toPx(), Offset(w * 0.5f, h * 0.72f))
        }
    }
}


@Composable
private fun GuidanceSettingsScreen(
    isDemoMode: Boolean, onClose: () -> Unit, onDemo: () -> Unit, onIcSettings: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(Color(0xB8000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.94f)
                .background(Color(0xB81D2735), RoundedCornerShape(10.dp))
                .border(2.dp, Color(0xFF667D91), RoundedCornerShape(10.dp)).padding(14.dp)
        ) {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("案内設定", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(width = 48.dp, height = 36.dp)
                        .border(1.dp, Color.White, RoundedCornerShape(4.dp))
                        .clickable { Sfx.play(Sfx.CLICK); onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("↩", color = Color.White, fontSize = 34.sp,
                        modifier = Modifier.offset(y = (-3).dp))
                }
            }
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    Modifier.weight(1f).fillMaxHeight(0.78f)
                        .background(Color(0xCC263545), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFF8196AA), RoundedCornerShape(8.dp))
                        .clickable { Sfx.play(Sfx.CLICK); onDemo() }.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(Modifier.size(width = 88.dp, height = 54.dp)
                        .background(Color.Black, RoundedCornerShape(3.dp))
                        .border(2.dp, Color.White, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                        Text("DEMO", color = Color(0xFF4FD8FF), fontSize = 23.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(if (isDemoMode) "デモ走行終了" else "デモ走行",
                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight(0.78f)
                        .background(Color(0xCC263545), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFF8196AA), RoundedCornerShape(8.dp))
                        .clickable { Sfx.play(Sfx.CLICK); onIcSettings() }.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(Modifier.size(width = 88.dp, height = 54.dp)
                        .background(Color(0xFF202B3B), RoundedCornerShape(3.dp))
                        .border(2.dp, Color.White, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                        Text("IC", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("乗り降りIC変更", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun IcSelectionScreen(
    facilities: List<HighwayFacility>, pattern: Int, page: Int, roadName: String,
    selectedEntry: HighwayFacility?, selectedExit: HighwayFacility?,
    onPatternChange: (Int) -> Unit, onPageChange: (Int) -> Unit,
    onSelect: (HighwayFacility) -> Unit, onBack: () -> Unit, onConfirm: () -> Unit
) {
    val pages = ((facilities.size + 4) / 5).coerceAtLeast(1)
    val currentPage = page.coerceIn(0, pages - 1)
    val visible = facilities.drop(currentPage * 5).take(5)
    val selected = if (pattern == 1) selectedEntry else selectedExit
    val muted = Color(0xFF20242B)
    val panel = Color(0xFF11151B)
    val line = Color(0xFF68717C)
    Box(Modifier.fillMaxSize().background(Color(0xFF090C11)).padding(8.dp)) {
        Column(Modifier.fillMaxSize().border(1.dp, line).background(panel).padding(8.dp)) {
            Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("IC設定", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(width = 48.dp, height = 36.dp).background(muted).border(1.dp, Color.White)
                    .clickable { Sfx.play(Sfx.CLICK); onBack() }, contentAlignment = Alignment.Center) {
                    Text("↩", color = Color.White, fontSize = 32.sp, modifier = Modifier.offset(y = (-3).dp))
                }
            }
            Row(Modifier.fillMaxWidth().height(42.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("出入口切換", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(0.8f))
                Box(Modifier.weight(1.5f).fillMaxHeight().background(muted).border(1.dp, line), contentAlignment = Alignment.Center) {
                    Text(roadName, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Text(if (pattern == 1) "▶" else "◀", color = Color.White, fontSize = 22.sp,
                    modifier = Modifier.clickable { Sfx.play(Sfx.CLICK); onPatternChange(if (pattern == 1) 2 else 1) }.padding(horizontal = 12.dp))
            }
            Row(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1.05f).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).fillMaxHeight().background(muted).border(1.dp, line)
                            .clickable { Sfx.play(Sfx.CLICK); if (currentPage > 0) onPageChange(currentPage - 1) },
                            contentAlignment = Alignment.Center) { Text("▲", color = Color.White, fontSize = 19.sp) }
                        Spacer(Modifier.width(5.dp))
                        Box(Modifier.weight(1f).fillMaxHeight().background(muted).border(1.dp, line)
                            .clickable { Sfx.play(Sfx.CLICK); if (currentPage < pages - 1) onPageChange(currentPage + 1) },
                            contentAlignment = Alignment.Center) { Text("▼", color = Color.White, fontSize = 19.sp) }
                    }
                    Text(if (pattern == 1) "入口ICを選択" else "出口ICを選択",
                        color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))
                    visible.forEach { facility ->
                        val active = selected?.let {
                            it.sourceName == facility.sourceName && it.facilityId == facility.facilityId
                        } == true
                        Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 2.dp)
                            .background(if (active) Color(0xFF68737F) else muted, RoundedCornerShape(2.dp))
                            .border(if (active) 2.dp else 1.dp, if (active) Color.White else line)
                            .clickable { Sfx.play(Sfx.CLICK); onSelect(facility) }.padding(horizontal = 9.dp),
                            contentAlignment = Alignment.CenterStart) {
                            Text(facility.name, color = Color.White, fontSize = 15.sp, maxLines = 1)
                        }
                    }
                    if (visible.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("IC情報を取得できません", color = Color.LightGray, fontSize = 13.sp)
                        }
                    }
                }
                Column(Modifier.weight(0.95f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f).fillMaxWidth().background(muted).border(1.dp, line).padding(10.dp)) {
                        Column {
                            Text("IN", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(selectedEntry?.name ?: "未選択", color = Color.White, fontSize = 17.sp, maxLines = 2)
                        }
                    }
                    Box(Modifier.height(28.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("▼", color = Color.White, fontSize = 22.sp)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().background(muted).border(1.dp, line).padding(10.dp)) {
                        Column {
                            Text("OUT", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(selectedExit?.name ?: "未選択", color = Color.White, fontSize = 17.sp, maxLines = 2)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(42.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(112.dp).fillMaxHeight().background(Color(0xFF303A46)).border(1.dp, Color.White)
                    .clickable { Sfx.play(Sfx.CLICK); onConfirm() }, contentAlignment = Alignment.Center) {
                    Text("決定", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun IcChoiceCard(kind: String, name: String, selected: Boolean) {
    Row(
        Modifier.fillMaxWidth().height(78.dp)
            .background(Color(0xFF263545), RoundedCornerShape(6.dp))
            .border(1.dp, if (selected) Color(0xFFFFD36A) else Color(0xFF71869A), RoundedCornerShape(6.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(kind, color = Color(0xFFFFD36A), fontSize = 18.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(14.dp))
        Text(name, color = Color.White, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
