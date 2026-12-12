package com.example.alpinenavi

import android.Manifest
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlin.math.atan2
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
import android.media.session.PlaybackState
import android.provider.Settings
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.bindgen.Value
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.ImageHolder
import com.mapbox.maps.MapView
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.generated.circleLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.plugin.LocationPuck2D
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.addOnMoveListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.scalebar.scalebar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private val Navy = Color(0xE61B2233)
private val Teal = Color(0xFF19D3B5)
private val Blue = Color(0xFF1E9BFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            LaunchedEffect(Unit) { req.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
            if (ok) NaviScreen() else Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                Text("位置情報を許可してください", color = Color.White)
            }
        }
    }
}

private fun guideText(s: Step): String {
    val dir = when (s.modifier) {
        "left" -> "左"; "right" -> "右"; "slight left" -> "やや左"; "slight right" -> "やや右"
        "sharp left" -> "大きく左"; "sharp right" -> "大きく右"; else -> ""
    }
    val n = if (s.turnSignal) s.signals else s.corners
    if (dir == "" || s.type == "arrive" || n < 1 || n > 8) return s.text
    val place = if (s.turnSignal) "信号" else "角"
    val head = if (n == 1) "次の$place" else "${n}つ目の$place"
    return "${head}を${dir}方向です"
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

private fun midpoint(a: Point, b: Point) =
    Point.fromLngLat((a.longitude() + b.longitude()) / 2, (a.latitude() + b.latitude()) / 2)

@Composable
fun NaviScreen() {
    val cfg = LocalConfiguration.current
    val base = LocalDensity.current
    // ミラーリングやAndroid Autoでの表示比率に合わせて、全体の大きさを自動調整する
    val k = minOf(cfg.screenWidthDp / 800f, cfg.screenHeightDp / 400f).coerceIn(0.85f, 1.7f)
    CompositionLocalProvider(LocalDensity provides Density(base.density * k, base.fontScale)) {
        NaviScreenInner()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NaviScreenInner() {
    val ctx = LocalContext.current
    val token = remember { ctx.getString(R.string.mapbox_access_token) }
    val prefs = remember { ctx.getSharedPreferences("navi", Context.MODE_PRIVATE) }
    remember { Sfx.init(ctx) }
    val scope = rememberCoroutineScope()
    var mv by remember { mutableStateOf<MapView?>(null) }
    var me by remember { mutableStateOf<Point?>(null) }
    var route by remember { mutableStateOf<Route?>(null) }
    var stepIdx by remember { mutableIntStateOf(0) }
    var follow by remember { mutableStateOf(true) }
    var showSearch by remember { mutableStateOf(false) }
    var dismissedIdx by remember { mutableIntStateOf(-1) }
    var inTunnel by remember { mutableStateOf(false) }
    val spoken = remember { mutableSetOf<String>() }
    var minD by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    var lastFixMs by remember { mutableLongStateOf(0L) }
    var anchor by remember { mutableStateOf<Point?>(null) }
    var anchorMs by remember { mutableLongStateOf(0L) }
    var speedMps by remember { mutableFloatStateOf(0f) }
    var estimating by remember { mutableStateOf(false) }
    var myAlong by remember { mutableDoubleStateOf(0.0) }
    var routeIdx by remember { mutableIntStateOf(0) }
    var offSince by remember { mutableLongStateOf(0L) }
    var heading by remember { mutableDoubleStateOf(-1.0) }
    var turningUntil by remember { mutableLongStateOf(0L) }
    var showLm by remember { mutableStateOf(false) }
    var arrivedVia by remember { mutableIntStateOf(0) }
    var showDest by remember { mutableStateOf(false) }
    var pendingVias by remember { mutableStateOf<List<Pair<Point, String>>>(emptyList()) }
    var camTick by remember { mutableIntStateOf(0) }
    var hwPage by remember { mutableIntStateOf(0) }
    val landmarks = remember { mutableMapOf<Int, Pair<String, Point>>() }
    val lmAsked = remember { mutableSetOf<Int>() }
    var lmSet by remember { mutableStateOf(loadLm(prefs)) }
    var nowPlaying by remember { mutableStateOf("") }
    var currentAddress by remember { mutableStateOf("") }
    var dayMode by remember { mutableStateOf(prefs.getString("daynight", "auto") ?: "auto") }
    var autoNight by remember { mutableStateOf(false) }
    val isNight = when (dayMode) { "day" -> false; "night" -> true; else -> autoNight }
    var showSettings by remember { mutableStateOf(false) }
    var showApps by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showRouteOptions by remember { mutableStateOf(false) }
    var routeOptions by remember { mutableStateOf<List<Route>>(emptyList()) }
    var voiceOn by remember { mutableStateOf(prefs.getBoolean("voice", true)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastReroute by remember { mutableLongStateOf(0L) }
    var demoMode by remember { mutableStateOf(false) }
    val clock = remember { SimpleDateFormat("H:mm", Locale.JAPAN) }

    val attrs = remember {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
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
                override fun onDone(id: String?) { am.abandonAudioFocusRequest(focus) }
                override fun onError(id: String?) { am.abandonAudioFocusRequest(focus) }
            })
        }
    }
    fun say(text: String, id: String) {
        if (!voiceOn) return
        am.requestAudioFocus(focus)
        val speech = text.replace("角", "かど")
        val mp = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(attrs)
                val afd = ctx.resources.openRawResourceFd(R.raw.snd_guide)
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                prepare()
            }
        }.getOrNull()
        if (mp == null) {
            tts.speak(speech, TextToSpeech.QUEUE_FLUSH, null, id)
        } else {
            mp.setOnCompletionListener { it.release(); tts.speak(speech, TextToSpeech.QUEUE_FLUSH, null, id) }
            mp.start()
        }
    }

    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    LaunchedEffect(Unit) {
        while (true) {
            nowPlaying = runCatching {
                val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val c = msm.getActiveSessions(ComponentName(ctx, MusicListener::class.java))
                    .firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                val md = c?.metadata
                val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
                val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                if (title.isNullOrBlank()) "" else if (artist.isNullOrBlank()) title else "$title - $artist"
            }.getOrDefault("")
            delay(2000)
        }
    }
    LaunchedEffect(me == null, now / 60000) {
        autoNight = isNightNow(me?.latitude() ?: 35.68, me?.longitude() ?: 139.77)
    }
    LaunchedEffect(now / 10000) {
        me?.let { p -> currentAddress = runCatching { reverseGeocode(p, token) }.getOrNull() ?: currentAddress }
    }
    LaunchedEffect(isNight, lmSet) { mv?.let { applyStyle(it, isNight, route?.pts ?: emptyList(), if (lmSet.size == LM.size) null else lmSet) } }
    LaunchedEffect(showRouteOptions, routeOptions) {
        val m = mv ?: return@LaunchedEffect
        val st = m.mapboxMap.style ?: return@LaunchedEffect
        val recR = routeOptions.firstOrNull { it.kind == "推奨" }
        val genR = routeOptions.firstOrNull { it.kind == "一般道" } ?: recR
        fun put(id: String, r: Route?) {
            st.getSourceAs<GeoJsonSource>(id)?.geometry(
                if (showRouteOptions && r != null) LineString.fromLngLats(r.pts) else LineString.fromLngLats(emptyList()))
        }
        put("preview-rec", recR); put("preview-toll", recR)
        put("preview-gen", genR); put("preview-arterial", genR)
        if (showRouteOptions && recR != null) {
            runCatching {
                val cam = m.mapboxMap.cameraForCoordinates(recR.pts, EdgeInsets(60.0, 60.0, 60.0, 60.0), null, null)
                m.mapboxMap.setCamera(cam)
            }
        }
    }

    fun drawRoute(r: Route?) {
        val pts = r?.pts ?: emptyList()
        mv?.mapboxMap?.style?.getSourceAs<GeoJsonSource>("route")?.geometry(LineString.fromLngLats(pts))
    }
    fun resetRouteState() {
        stepIdx = 0; follow = true; dismissedIdx = -1; arrivedVia = 0; showDest = false
        hwPage = 0; minD = Float.MAX_VALUE; spoken.clear(); routeIdx = 0; offSince = 0L
        landmarks.clear(); lmAsked.clear()
    }
    fun startRoute(dest: Point, name: String) {
        val from = me ?: run { Toast.makeText(ctx, "現在地を取得中です", Toast.LENGTH_SHORT).show(); return }
        val vias = pendingVias
        scope.launch {
            val r = runCatching { fetchRoute(from, dest, name, token, null, vias) }.getOrNull()
            if (r == null) { Toast.makeText(ctx, "ルートが見つかりません", Toast.LENGTH_SHORT).show(); return@launch }
            route = r
            resetRouteState()
            pendingVias = emptyList()
            drawRoute(r)
        }
    }
    fun chooseRoute(r: Route, demo: Boolean = false) {
        route = r
        resetRouteState()
        showRouteOptions = false
        demoMode = demo
        if (demo) {
            estimating = true
            mv?.location?.updateSettings { enabled = false }
        }
        drawRoute(r)
    }
    fun startRouteWithOptions(dest: Point, name: String) {
        val from = me ?: run { Toast.makeText(ctx, "現在地を取得中です", Toast.LENGTH_SHORT).show(); return }
        scope.launch {
            val opts = runCatching { fetchRouteOptions(from, dest, name, token) }.getOrDefault(emptyList())
            if (opts.isEmpty()) { Toast.makeText(ctx, "ルートが見つかりません", Toast.LENGTH_SHORT).show(); return@launch }
            routeOptions = opts
            showRouteOptions = true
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
        scope.launch {
            val n = runCatching { fetchRoute(from, r.pts.last(), r.dest, token, null, remain + (vp to vname)) }.getOrNull()
            if (n == null) { Toast.makeText(ctx, "ルートが見つかりません", Toast.LENGTH_SHORT).show(); return@launch }
            route = n
            resetRouteState()
            drawRoute(n)
        }
    }
    fun cancel() {
        route = null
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
                locationPuck = LocationPuck2D(bearingImage = ImageHolder.from(R.drawable.alpine_puck))
            }
        }
        drawRoute(null)
    }

    LaunchedEffect(me) {
        val r = route ?: return@LaunchedEffect
        val p = me ?: return@LaunchedEffect
        // 曲がった直後の0.5秒は、位置の照合を休ませる(向きが落ち着くまで待つ)
        if (System.currentTimeMillis() < turningUntil) return@LaunchedEffect

        // 今走っている道を保つ: ルート上の「少し前後」だけを、進行方向が近い区間を優先して探す
        // (高架の下の道や、Uターン・合流で対向側の区間に飛ばないようにする)
        val lo = maxOf(0, routeIdx - 3)
        var hi = minOf(r.pts.lastIndex, routeIdx + 3)
        val limit = r.cum.getOrElse(routeIdx) { 0.0 } + 600.0
        while (hi < r.pts.lastIndex && r.cum.getOrElse(hi) { 0.0 } < limit) hi++
        var nearI = lo
        var best = Float.MAX_VALUE
        var nearIAligned = -1
        var bestAligned = Float.MAX_VALUE
        for (k in lo..hi) {
            val dd = dist(p, r.pts[k])
            if (dd < best) { best = dd; nearI = k }
            if (heading >= 0 && k < r.pts.lastIndex) {
                val segB = bearingDeg(r.pts[k], r.pts[k + 1])
                if (angDiff(segB, heading) < 100.0 && dd < bestAligned) { bestAligned = dd; nearIAligned = k }
            }
        }
        if (nearIAligned >= 0 && bestAligned <= 150f) { nearI = nearIAligned; best = bestAligned }
        if (best <= 120f) {
            routeIdx = nearI
            myAlong = r.cum.getOrElse(nearI) { 0.0 }
        }
        if (r.tunnels.isNotEmpty()) {
            val ix = r.pts.indices.minByOrNull { dist(p, r.pts[it]) } ?: 0
            inTunnel = r.tunnels.any { ix in it }
        } else inTunnel = false
        val s = r.steps.getOrNull(stepIdx)
        if (s != null) {
            val dd = dist(p, s.loc)
            if (dd < minD) minD = dd
            if (dd < 12f || (minD < 60f && dd > minD + 30f)) {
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
                scope.launch { runCatching { nearbyLandmark(loc, token) }.getOrNull()?.let { landmarks[idxL] = it } }
            }
            val dir = dirWord(cur.modifier)
            val side = sideOnly(cur.modifier)
            if (cur.highway) {
                if (dir != "" && dd <= 700f && spoken.add("$stepIdx-700")) {
                    val lane = if (side != "") "${side}側の車線にお進みください" else ""
                    val lmk = landmarks[stepIdx]?.let { "${it.first}が目印です。" } ?: ""
                    say("間もなく${dir}方向です。$lane$lmk", "near$stepIdx")
                }
            } else {
                // 一般道: 300m→200m→100mで段階的に予告し、30m付近で「この信号/角」を案内する
                for (stage in intArrayOf(300, 200, 100)) {
                    if (dir != "" && dd <= stage && spoken.add("$stepIdx-$stage")) {
                        val extra = if (stage == 100) {
                            val lane = if (side != "" && cur.lanes >= 3) "${side}の車線にお進みください。" else ""
                            val lmk = landmarks[stepIdx]?.let { "${it.first}が目印です。" } ?: ""
                            "$lane$lmk"
                        } else ""
                        say("間もなく${stage}m先${dir}方向です。$extra", "near$stepIdx-$stage")
                    }
                }
                val place = if (cur.turnSignal) "信号" else "角"
                if (dir != "" && dd <= 30f && spoken.add("$stepIdx-near")) {
                    say("この${place}を${dir}方向です", "here$stepIdx")
                }
            }
        }
        if (cur != null && cur.highway && cur.type == "off ramp" &&
            dist(p, cur.loc) <= 2000f && spoken.add("$stepIdx-fare")) {
            say("おおよそのETC料金は約${etcFare(highwayMeters(r))}円です", "fare$stepIdx")
        }
        val now2 = System.currentTimeMillis()
        if (best > 85f) { if (offSince == 0L) offSince = now2 } else offSince = 0L
        if (offSince != 0L && now2 - offSince > 1500 && now2 - lastReroute > 8000) {
            lastReroute = now2
            offSince = 0L
            say("ルートを再検索します", "reroute")
            val hd = if (heading >= 0) heading else null
            val goal = r.pts.last()
            val gname = r.dest
            val remainVias = r.vias.drop(arrivedVia)
            // 位置が更新されるたびにこの処理が中断されないよう、別のスコープで実行する
            scope.launch {
                val n = runCatching { fetchRoute(p, goal, gname, token, hd, remainVias) }.getOrNull()
                if (n != null) { route = n; resetRouteState(); drawRoute(n) }
            }
        }
    }
    LaunchedEffect(estimating) {
        mv?.location?.updateSettings {
            enabled = !estimating
            puckBearingEnabled = true
            puckBearing = PuckBearing.COURSE
            locationPuck = LocationPuck2D(bearingImage = ImageHolder.from(R.drawable.alpine_puck))
        }
    }
    LaunchedEffect(demoMode, route) {
        if (!demoMode) return@LaunchedEffect
        val r = route ?: return@LaunchedEffect
        var idx = 0
        var pos = r.pts.first()
        val stepMeters = (50f / 3.6f) * 0.3f  // 時速50km固定
        while (demoMode) {
            delay(300)
            val (np, hd, nIdx) = advanceAlong(r.pts, idx, pos, stepMeters)
            idx = nIdx
            pos = np
            me = np
            heading = hd.toDouble()
            if (follow) mv?.mapboxMap?.setCamera(CameraOptions.Builder().center(np).bearing(hd.toDouble()).build())
            if (idx >= r.pts.lastIndex && dist(np, r.pts.last()) < 15f) demoMode = false
        }
    }
    LaunchedEffect(route) {
        while (true) {
            delay(500)
            val r = route ?: continue
            val p = me ?: continue
            if (System.currentTimeMillis() - lastFixMs > 3000 && speedMps > 2f) {
                estimating = true
                val i0 = r.pts.indices.minByOrNull { dist(p, r.pts[it]) } ?: 0
                val (np, hd, _) = advanceAlong(r.pts, i0, p, speedMps * 0.5f)
                me = np
                follow = true
                mv?.mapboxMap?.setCamera(CameraOptions.Builder().center(np).bearing(hd.toDouble()).build())
            }
        }
    }
    LaunchedEffect(stepIdx, route) {
        route?.steps?.getOrNull(stepIdx)?.let { st ->
            if (st.highway) return@let
            val dd = me?.let { dist(it, st.loc) } ?: Float.MAX_VALUE
            if (dd > 150f) say(guideText(st), "s$stepIdx")
        }
    }

    val pNext = route?.steps?.getOrNull(stepIdx)
    val pD = if (pNext != null && me != null) dist(me!!, pNext.loc) else Float.MAX_VALUE
    val pRemain = pNext?.interAlongs?.count { it > myAlong }?.plus(1) ?: Int.MAX_VALUE
    val navPanelShow = route != null && pNext != null &&
        (pNext.highway || (isTurn(pNext) && (pD < 305f || pRemain <= 3))) && dismissedIdx != stepIdx
    LaunchedEffect(navPanelShow) { if (navPanelShow) Sfx.play(Sfx.PANEL) }
    LaunchedEffect(navPanelShow, route) { if (navPanelShow) hwPage = 0 }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                    MapView(c).also { m ->
                        mv = m
                        m.scalebar.enabled = false
                        // 地図とルート線を先に用意してから、現在地マーク(パック)を有効にする
                        // (順番が逆だと、現在地マークがルート線の下に隠れることがある)
                        applyStyle(m, isNight, route?.pts ?: emptyList(), if (lmSet.size == LM.size) null else lmSet) {
                            m.mapboxMap.setCamera(CameraOptions.Builder().zoom(16.0).build())
                            m.location.updateSettings {
                                enabled = true
                                puckBearingEnabled = true
                                puckBearing = PuckBearing.COURSE
                                locationPuck = LocationPuck2D(bearingImage = ImageHolder.from(R.drawable.alpine_puck))
                            }
                        }
                        m.location.addOnIndicatorPositionChangedListener { p ->
                            val t = System.currentTimeMillis()
                            val prev = me
                            val movedM = if (prev != null) dist(prev, p) else 999f
                            // 止まっているときの小さなブレ(GPSジッター)は無視する
                            if (speedMps < 0.6f && prev != null && movedM < 8f) {
                                lastFixMs = t
                            } else {
                                val a = anchor
                                if (a == null) { anchor = p; anchorMs = t }
                                else if (t - anchorMs > 800) {
                                    val v = dist(a, p) / ((t - anchorMs) / 1000f)
                                    if (v < 70f) speedMps = speedMps * 0.5f + v * 0.5f
                                    anchor = p; anchorMs = t
                                }
                                lastFixMs = t
                                estimating = false
                                me = p
                                if (follow) m.mapboxMap.setCamera(CameraOptions.Builder().center(p).build())
                            }
                        }
                        m.location.addOnIndicatorBearingChangedListener { b ->
                            val prevH = heading
                            if (prevH >= 0 && angDiff(b, prevH) > 28.0) turningUntil = System.currentTimeMillis() + 500
                            // 止まっている・ごく低速のときは、向きがぐるぐる回って見えるのを防ぐため更新しない
                            if (speedMps > 1.2f) {
                                heading = b
                                if (follow && route != null) m.mapboxMap.setCamera(CameraOptions.Builder().bearing(b).build())
                            }
                        }
                        m.gestures.addOnMoveListener(object : OnMoveListener {
                            override fun onMoveBegin(d: MoveGestureDetector) { follow = false }
                            override fun onMove(d: MoveGestureDetector): Boolean { camTick++; return false }
                            override fun onMoveEnd(d: MoveGestureDetector) {}
                        })
                    }
                })
                if (inTunnel) Box(Modifier.fillMaxSize().background(Color(0xAA000000)))
                if (estimating) Image(painterResource(R.drawable.alpine_puck), null, Modifier.size(64.dp).align(Alignment.Center))
                route?.let { rt ->
                    val t1 = camTick
                    val t2 = me
                    MapFlag(mv, rt.pts.last(), Color(0xFFE53935), null, t1, t2)
                    for ((i, v) in rt.vias.withIndex()) {
                        if (i < arrivedVia) continue
                        val num = if (rt.vias.size >= 2) (i + 2).toString() else null
                        MapFlag(mv, v.first, Color(0xFFFFC107), num, t1, t2)
                    }
                }
                Column(Modifier.align(Alignment.TopStart).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!showRouteOptions) {
                        Box(Modifier.background(Navy, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                            Text(clock.format(Date(now)), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        // ルート選択画面のみ時計を隠し、高速ルートで入口IC名を確認できた場合だけ表示
                        val highwayCandidate = routeOptions.firstOrNull { it.kind != "一般道" }
                        val entranceIcName = highwayCandidate
                            ?.takeIf { candidate -> candidate.steps.any { it.highway } }
                            ?.steps
                            ?.firstOrNull { step ->
                                step.type == "on ramp" &&
                                    (step.label.contains("IC", ignoreCase = true) ||
                                     step.label.contains("インター") ||
                                     step.label.contains("入口"))
                            }?.label?.takeIf { it.isNotBlank() }
                        if (entranceIcName != null) {
                            Column(
                                Modifier.fillMaxWidth(0.78f)
                                    .background(Color(0xFF00A91C), RoundedCornerShape(6.dp))
                                    .border(2.dp, Color(0xFFB8F4C0), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text("入口", color = Color(0xFF08751A), fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.background(Color.White, RoundedCornerShape(2.dp))
                                        .padding(horizontal = 8.dp, vertical = 1.dp))
                                Text(entranceIcName, color = Color.White, fontSize = 23.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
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
                        // キャンセル中は、次の曲がり角を2段で表示。下を押すと右パネルに戻る
                        if (dismissedIdx == stepIdx) {
                            val turns = r.steps.drop(stepIdx).filter { isTurn(it) }
                            val t1 = turns.getOrNull(0)
                            val t2 = turns.getOrNull(1)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (t2 != null) TurnChip(t2, t2.along - myAlong, false) { }
                                if (t1 != null) TurnChip(t1, t1.along - myAlong, true) { Sfx.play(Sfx.CLICK); dismissedIdx = -1 }
                            }
                        }
                    }
                    MapBtn("広域表示") { mv?.mapboxMap?.let { it.setCamera(CameraOptions.Builder().zoom(it.cameraState.zoom - 1).build()) }; camTick++ }
                    MapBtn("詳細表示") { mv?.mapboxMap?.let { it.setCamera(CameraOptions.Builder().zoom(it.cameraState.zoom + 1).build()) }; camTick++ }
                    if (route != null) MapBtn("案内中止") { cancel() }
                }
            }
            val r = route
            val nextStep = r?.steps?.getOrNull(stepIdx)
            val dNext = if (nextStep != null && me != null) dist(me!!, nextStep.loc).toInt() else Int.MAX_VALUE
            if (navPanelShow && r != null && nextStep != null) {
                Column(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF12161F)).padding(bottom = 56.dp)) {
                    Box(Modifier.fillMaxWidth().padding(8.dp).background(Color(0xFF222733), RoundedCornerShape(4.dp)).padding(6.dp), Alignment.Center) {
                        Text(r.dest, color = Color.White, fontSize = 16.sp, maxLines = 1)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), Alignment.Center) {
                        if (nextStep.highway && dNext < 1000 && nextStep.type in setOf("fork", "off ramp", "on ramp", "merge")) {
                            JunctionIllust(nextStep)
                        } else if (nextStep.highway) {
                            HighwayList(r, stepIdx, myAlong, hwPage) { hwPage = it }
                        } else {
                            TurnMap(nextStep.loc, me, r.pts, isNight, heading, landmarks[stepIdx]?.second)
                            Box(Modifier.size(30.dp).border(3.dp, Color(0xFFFFB020), CircleShape))
                        }
                    }
                    val s = r.steps.getOrNull(stepIdx)
                    val d = if (s != null && me != null) dist(me!!, s.loc).toInt() else 0
                    Row(Modifier.fillMaxWidth().padding(8.dp).border(2.dp, Teal).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s?.let { guideText(it) } ?: "", color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        val isHw = s?.highway == true
                        val shown = ((d + 25) / 50) * 50
                        if (d < 10) {
                            Text("ここです", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Text("約 ", color = Color.White, fontSize = 16.sp)
                            if (d >= 1000) {
                                Text("%.1f".format(d / 1000f), color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                                Text("km", color = Color.White, fontSize = 18.sp)
                            } else {
                                Text("$shown", color = Color.White.copy(alpha = 0.86f), fontSize = 40.sp, fontWeight = FontWeight.Bold)
                                Text("m", color = Color.White, fontSize = 18.sp)
                            }
                        }
                    }
                    MapBtn("キャンセル", Modifier.padding(horizontal = 8.dp)) { dismissedIdx = stepIdx }
                }
            } else if (showRouteOptions) {
                Column(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF12161F)).padding(8.dp)) {
                    Text("ルートを選択", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    val recRoute = routeOptions.firstOrNull { it.kind == "推奨" }
                    val genRoute = routeOptions.firstOrNull { it.kind == "一般道" } ?: recRoute
                    Text("タップで案内開始・長押しでデモ走行", color = Color.LightGray, fontSize = 11.sp)
                    for (r2 in routeOptions) {
                        RouteOptionRow(r2, previewColor(r2.kind), onClick = { chooseRoute(r2) }, onLongClick = { chooseRoute(r2, demo = true) })
                    }
                    recRoute?.let { rr -> RouteOptionRow(rr.copy(kind = "有料"), previewColor("有料"), onClick = { chooseRoute(rr) }, onLongClick = { chooseRoute(rr, demo = true) }) }
                    genRoute?.let { gr -> RouteOptionRow(gr.copy(kind = "幹線"), previewColor("幹線"), onClick = { chooseRoute(gr) }, onLongClick = { chooseRoute(gr, demo = true) }) }
                    Spacer(Modifier.weight(1f))
                    MapBtn("キャンセル") { showRouteOptions = false }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp).background(Navy), verticalAlignment = Alignment.CenterVertically) {
            BarBtn("MENU", sound = Sfx.MENU) { showMenu = true }
            Box(Modifier.width(80.dp).height(56.dp).combinedClickable(
                onClick = {
                    Sfx.play(Sfx.CLICK)
                    val la = prefs.getString("home_lat", null)?.toDoubleOrNull(); val lo = prefs.getString("home_lng", null)?.toDoubleOrNull()
                    if (la == null || lo == null) Toast.makeText(ctx, "自宅を長押しで現在地を登録", Toast.LENGTH_SHORT).show()
                    else startRouteWithOptions(Point.fromLngLat(lo, la), "自宅")
                },
                onLongClick = { me?.let { prefs.edit().putString("home_lat", "${it.latitude()}").putString("home_lng", "${it.longitude()}").apply()
                    Toast.makeText(ctx, "自宅を登録しました", Toast.LENGTH_SHORT).show() } }), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HomeIcon()
                        Text("自宅", color = Color.White, fontSize = 12.sp)
                    }
            }
            Box(Modifier.weight(1f).height(56.dp).clickable { Sfx.play(Sfx.MENU); showSearch = true }.padding(horizontal = 12.dp), Alignment.CenterStart) {
                Text(currentAddress.ifEmpty { "現在地を取得中です" }, color = Color.White, fontSize = 15.sp, maxLines = 1)
            }
            BarBtn("現在地") { follow = true; me?.let { mv?.mapboxMap?.setCamera(CameraOptions.Builder().center(it).build()) } }
            Box(Modifier.width(80.dp).height(56.dp).clickable { Sfx.play(Sfx.MENU); showSearch = true }, Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    NaviIcon()
                    Text("NAVI", color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }

    if (showMenu) {
        AlertDialog(onDismissRequest = { showMenu = false },
            title = { Text("MENU") },
            text = {
                Column {
                    TextButton(onClick = { Sfx.play(Sfx.CLICK); showMenu = false; showSettings = true }) { Text("設定") }
                    TextButton(onClick = { Sfx.play(Sfx.CLICK); showMenu = false; showApps = true }) { Text("アプリ一覧") }
                }
            },
            confirmButton = { TextButton(onClick = { Sfx.play(Sfx.CLICK); showMenu = false }) { Text("閉じる") } })
    }

    if (showSettings) {
        AlertDialog(onDismissRequest = { showSettings = false },
            title = { Text("設定") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("音声案内", modifier = Modifier.weight(1f))
                        Switch(checked = voiceOn, onCheckedChange = {
                            voiceOn = it
                            prefs.edit().putBoolean("voice", it).apply()
                        })
                    }
                    TextButton(onClick = { Sfx.play(Sfx.CLICK); showSettings = false; showLm = true }) { Text("ランドマークの設定") }
                    TextButton(onClick = { Sfx.play(Sfx.CLICK); runCatching { ctx.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } }) {
                        Text("ホームアプリに設定する")
                    }
                    TextButton(onClick = { Sfx.play(Sfx.CLICK); ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                        Text("曲名表示: 通知へのアクセスを許可する")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("昼夜モード", fontSize = 14.sp)
                    Row {
                        for ((k, label) in listOf("auto" to "自動", "day" to "昼", "night" to "夜")) {
                            TextButton(onClick = { Sfx.play(Sfx.CLICK); dayMode = k; prefs.edit().putString("daynight", k).apply() }) {
                                Text(if (dayMode == k) "●$label" else label)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("オーディオは準備中です", fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton(onClick = { Sfx.play(Sfx.CLICK); showSettings = false }) { Text("閉じる") } })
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

    if (showApps) {
        val pm = ctx.packageManager
        val apps = remember {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .filter { it.activityInfo.packageName != ctx.packageName }
                .sortedBy { it.loadLabel(pm).toString() }
        }
        AlertDialog(onDismissRequest = { showApps = false },
            title = { Text("アプリ一覧") },
            text = {
                LazyVerticalGrid(GridCells.Adaptive(84.dp), modifier = Modifier.heightIn(max = 260.dp)) {
                    items(apps) { ri ->
                        val icon = remember(ri) { ri.loadIcon(pm).toBitmap(96, 96).asImageBitmap() }
                        Column(Modifier.clickable {
                            pm.getLaunchIntentForPackage(ri.activityInfo.packageName)?.let { ctx.startActivity(it) }
                            showApps = false
                        }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(icon, null, Modifier.size(44.dp))
                            Text(ri.loadLabel(pm).toString(), fontSize = 11.sp, maxLines = 2)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { Sfx.play(Sfx.CLICK); showApps = false }) { Text("閉じる") } })
    }

    if (showSearch) {
        var q by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showSearch = false },
            title = { Text("目的地検索") },
            text = { OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("例: 川越駅") }) },
            confirmButton = {
                TextButton(onClick = { Sfx.play(Sfx.CLICK)
                    showSearch = false
                    scope.launch {
                        val g = runCatching { geocode(q, me, token) }.getOrNull()
                        if (g == null) Toast.makeText(ctx, "見つかりません", Toast.LENGTH_SHORT).show() else startRouteWithOptions(g.first, g.second)
                    }
                }) { Text("目的地にして案内開始") }
            },
            dismissButton = {
                TextButton(onClick = { Sfx.play(Sfx.CLICK)
                    showSearch = false
                    scope.launch {
                        val g = runCatching { geocode(q, me, token) }.getOrNull()
                        if (g == null) Toast.makeText(ctx, "見つかりません", Toast.LENGTH_SHORT).show() else addVia(g.first, g.second)
                    }
                }) { Text("経由地に追加") }
            })
    }
}

@Composable
fun MapBtn(t: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.background(Navy, RoundedCornerShape(6.dp)).border(1.dp, Blue, RoundedCornerShape(6.dp))
        .clickable { Sfx.play(Sfx.CLICK); onClick() }.padding(horizontal = 10.dp, vertical = 8.dp), Alignment.Center) {
        Text(t, color = Color(0xFF4FD8FF), fontSize = 14.sp)
    }
}

@Composable
fun BarBtn(t: String, sound: Int = Sfx.CLICK, onClick: () -> Unit) {
    Box(Modifier.height(56.dp).clickable { if (sound >= 0) Sfx.play(sound); onClick() }.padding(horizontal = 14.dp), Alignment.Center) {
        Text(t, color = Color.White, fontSize = 15.sp)
    }
}

@Composable
fun NaviIcon() {
    Canvas(Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val tri = Path().apply {
            moveTo(w * 0.5f, h * 0.05f); lineTo(w * 0.86f, h * 0.9f)
            lineTo(w * 0.5f, h * 0.68f); lineTo(w * 0.14f, h * 0.9f); close()
        }
        drawPath(tri, Color.White)
    }
}

@Composable
fun HomeIcon() {
    Canvas(Modifier.size(24.dp)) {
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
private fun applyStyle(m: MapView, night: Boolean, pts: List<Point>, lm: Set<String>? = null, onReady: () -> Unit = {}) {
    m.mapboxMap.loadStyle(Style.MAPBOX_STREETS) { st ->
        colorize(st, night)
        labelsAndLandmarks(st, lm)
        st.addSource(geoJsonSource("route") { if (pts.isNotEmpty()) geometry(LineString.fromLngLats(pts)) })
        st.addLayer(lineLayer("route-casing", "route") { lineColor("#0A3D91"); lineWidth(13.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND) })
        st.addLayer(lineLayer("route-line", "route") { lineColor("#1E9BFF"); lineWidth(8.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND) })
        st.addSource(geoJsonSource("lm") {})
        st.addLayer(circleLayer("lm-c", "lm") { circleColor("#FFC107"); circleRadius(7.0); circleStrokeColor("#222222"); circleStrokeWidth(1.5) })
        // 目的地検索後のルート候補プレビュー(推奨=オレンジ、一般道=青、有料=緑、幹線=黄)
        for ((id, color) in listOf("preview-rec" to "#FF8A1E", "preview-gen" to "#1E6BFF", "preview-toll" to "#1EBF5A", "preview-arterial" to "#F2D11E")) {
            st.addSource(geoJsonSource(id) {})
            st.addLayer(lineLayer("$id-line", id) { lineColor(color); lineWidth(6.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND) })
        }
        onReady()
    }
}

// 右パネルの曲がる位置の地図: 進行方向を上にして、現在地との距離に応じて自動でズームする。操作は効かない
@Composable
fun TurnMap(center: Point, me: Point?, pts: List<Point>, night: Boolean, heading: Double, landmark: Point?) {
    val distNow = if (me != null) dist(me, center) else 80f
    val z = (18.8 - (distNow.coerceIn(15f, 260f) / 260f) * 3.0).toDouble()
    // 曲がる地点を常に中心に置き、現在地は外側から近づくように見せる(前は中間地点にしていて分かりにくかった)
    val camCenter = center
    val bearing = if (heading >= 0) heading else 0.0
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
        MapView(c).also { m ->
            m.scalebar.enabled = false
            m.gestures.updateSettings {
                scrollEnabled = false; pinchToZoomEnabled = false; rotateEnabled = false
                pitchEnabled = false; doubleTapToZoomInEnabled = false; quickZoomEnabled = false
            }
            applyStyle(m, night, pts) {
                m.location.updateSettings {
                    enabled = true
                    puckBearingEnabled = true
                    puckBearing = PuckBearing.COURSE
                    locationPuck = LocationPuck2D(bearingImage = ImageHolder.from(R.drawable.alpine_puck))
                }
                m.mapboxMap.setCamera(CameraOptions.Builder().center(camCenter).zoom(z).bearing(bearing).build())
            }
        }
    }, update = { m ->
        m.mapboxMap.setCamera(CameraOptions.Builder().center(camCenter).zoom(z).bearing(bearing).build())
        val lmSrc = m.mapboxMap.style?.getSourceAs<GeoJsonSource>("lm")
        if (landmark != null) lmSrc?.geometry(landmark) else lmSrc?.geometry(LineString.fromLngLats(emptyList()))
    })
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

// ALPINE風の色分け: 高速=緑、国道=オレンジ、主要道=黄、建物=薄白。夜は同じ地図を暗い配色にする
private fun colorize(st: Style, night: Boolean) {
    val land = if (night) "#161F2E" else "#D6E8F7"
    val water = if (night) "#0B2A4A" else "#8EC3EE"
    val bld = if (night) "#2A3850" else "#F7FAFD"
    fun set(id: String, prop: String, v: String) { runCatching { st.setStyleLayerProperty(id, prop, Value.valueOf(v)) } }
    fun setExpr(id: String, prop: String, json: String) {
        runCatching { Value.fromJson(json).value?.let { st.setStyleLayerProperty(id, prop, it) } }
    }
    set("land", "background-color", land)
    set("water", "fill-color", water)
    val fill = "[\"match\",[\"get\",\"class\"],\"motorway\",\"#2BB35F\",\"trunk\",\"#F28C28\",\"#F28C28\"]"
    val edge = "[\"match\",[\"get\",\"class\"],\"motorway\",\"#157A3A\",\"trunk\",\"#B8600F\",\"#B8600F\"]"
    for (l in st.styleLayers) {
        val id = l.id
        when (l.type) {
            "fill" -> if (id.contains("building")) set(id, "fill-color", bld)
            "line" -> {
                val isCase = id.contains("case")
                if (id.contains("motorway") || id.contains("trunk")) setExpr(id, "line-color", if (isCase) edge else fill)
                else if (id.contains("primary")) set(id, "line-color", if (isCase) "#B89A12" else "#F5D547")
            }
            "symbol" -> if (night && id.contains("label")) {
                set(id, "text-color", "#E8EEF6")
                set(id, "text-halo-color", "#101826")
            }
        }
    }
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

// 地図の文字を日本語に / 表示するランドマークの種類を絞る
private fun labelsAndLandmarks(st: Style, lm: Set<String>?) {
    val ja = "[\"coalesce\",[\"get\",\"name_ja\"],[\"get\",\"name\"]]"
    for (l in st.styleLayers) {
        if (l.type == "symbol" && l.id.contains("label") && !l.id.contains("shield")) {
            runCatching { Value.fromJson(ja).value?.let { st.setStyleLayerProperty(l.id, "text-field", it) } }
        }
    }
    if (lm != null) {
        val makis = LM.filter { it.first in lm }.flatMap { it.third }.joinToString(",") { "\"$it\"" }
        val f = "[\"in\",[\"get\",\"maki\"],[\"literal\",[$makis]]]"
        runCatching { Value.fromJson(f).value?.let { st.setStyleLayerProperty("poi-label", "filter", it) } }
    }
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

// 高速モード: ALPINE風の縦型施設リスト
@Composable
fun HighwayList(r: Route, idx: Int, myAlong: Double, page: Int, onPage: (Int) -> Unit) {
    val all = r.steps.drop(idx).filter {
        it.type in setOf("off ramp", "fork", "on ramp", "merge") ||
            it.exits.isNotEmpty() ||
            Regex("(?i)\\b(IC|JCT|SA|PA)\\b|サービスエリア|パーキングエリア|インター").containsMatchIn(it.label + " " + it.text)
    }
    val pages = maxOf(1, (all.size + 2) / 3)
    val p = page.coerceIn(0, pages - 1)
    val items = all.drop(p * 3).take(3)
    val avg = if (r.sec > 0) r.meters / r.sec else 20.0

    Box(Modifier.fillMaxSize().background(Color(0xFF080D13))) {
        // 静止した風切りライン。リストや矢印の背面にのみ敷く
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val c1 = Color(0xFF28445D).copy(alpha = 0.22f)
            val c2 = Color(0xFF6A879B).copy(alpha = 0.13f)
            for (i in 0..5) {
                val y = h * (0.68f + i * 0.055f)
                val path = Path().apply {
                    moveTo(w * (0.38f - i * 0.035f), y)
                    cubicTo(w * 0.55f, y - 22f, w * 0.78f, y + 14f, w * 1.08f, y - 10f)
                }
                drawPath(path, if (i % 2 == 0) c1 else c2,
                    style = Stroke(width = if (i % 2 == 0) 3f else 1.5f, cap = StrokeCap.Round))
            }
            drawLine(Color(0xFF3D566C).copy(alpha = 0.10f),
                Offset(0f, h * 0.88f), Offset(w, h * 0.72f), strokeWidth = 18f)
        }

        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 7.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("高速道路", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                if (pages > 1) {
                    Text("▲", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { Sfx.play(Sfx.CLICK); onPage((p + 1) % pages) }
                            .padding(horizontal = 9.dp, vertical = 1.dp))
                }
            }
            if (items.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                    Text("この先の高速道路施設情報はありません", color = Color.LightGray, fontSize = 15.sp)
                }
            } else {
                // ルート線は施設カードの裏側を通し、種類ラベルと施設名の間に配置
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Canvas(Modifier.fillMaxSize()) {
                        val x = 55.dp.toPx()
                        val top = 20.dp.toPx()
                        val bottom = size.height - 24.dp.toPx()
                        if (bottom > top) {
                            drawLine(Color(0xFF1688FF), Offset(x, top), Offset(x, bottom),
                                strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        items.forEach { st ->
                            val d = (st.along - myAlong).coerceAtLeast(0.0)
                            val min = (d / avg / 60).roundToInt()
                            val rawName = st.label.ifEmpty { st.text }.ifBlank { "施設名未取得" }
                            val name = rawName.replace(Regex("(?i)\\bJC\\b"), "JCT")
                            val facilityText = rawName + " " + st.text + " " + st.exits
                            val kind = when {
                                st.type in setOf("fork", "merge") ||
                                    Regex("(?i)\\bJCT\\b|ジャンクション").containsMatchIn(facilityText) -> "JCT"
                                Regex("(?i)\\bSA\\b|サービスエリア").containsMatchIn(facilityText) -> "SA"
                                Regex("(?i)\\bPA\\b|パーキングエリア").containsMatchIn(facilityText) -> "PA"
                                st.type in setOf("on ramp", "off ramp") ||
                                    st.exits.isNotBlank() ||
                                    Regex("(?i)\\bIC\\b|インター").containsMatchIn(facilityText) -> "IC"
                                else -> "IC"
                            }
                            Row(
                                Modifier.fillMaxWidth().height(72.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.width(47.dp).height(42.dp)
                                        .background(Color(0xFF147D37), RoundedCornerShape(4.dp))
                                        .border(0.8.dp, Color.White, RoundedCornerShape(4.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(kind, color = Color.White, fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                Spacer(Modifier.width(18.dp))
                                Text(name, color = Color.White, fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 2,
                                    modifier = Modifier.weight(1f).padding(end = 5.dp))
                                Column(
                                    Modifier.width(83.dp).height(72.dp)
                                        .background(Color(0xFF151B22).copy(alpha = 0.96f), RoundedCornerShape(5.dp))
                                        .border(0.8.dp, Color.White, RoundedCornerShape(5.dp))
                                        .padding(horizontal = 3.dp, vertical = 5.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text("${min}分", color = Color.White, fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold, maxLines = 1)
                                    Spacer(Modifier.height(3.dp))
                                    Text(if (d >= 1000) "${"%.1f".format(d / 1000)}km"
                                        else "${d.toInt()}m",
                                        color = Color.White, fontSize = 16.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                    // ルート線の終端に現在地マーク。外周リングは付けない
                    if (items.isNotEmpty()) {
                        Row(
                            Modifier.align(Alignment.BottomStart).padding(start = 45.dp, bottom = 0.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Canvas(Modifier.size(18.dp)) {
                                val center = Offset(size.width / 2, size.height / 2)
                                drawCircle(Color(0xFFFF4545), radius = size.minDimension * 0.38f, center = center)
                                val pointer = Path().apply {
                                    moveTo(center.x, 0f)
                                    lineTo(center.x - size.width * 0.28f, center.y)
                                    lineTo(center.x + size.width * 0.28f, center.y)
                                    close()
                                }
                                drawPath(pointer, Color(0xFFFF4545))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("▼", color = Color(0xFFB9D7F2), fontSize = 19.sp,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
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

// 地図の上の旗(地図の位置に合わせて動く)
@Composable
fun MapFlag(mv: MapView?, p: Point, color: Color, number: String?, tick1: Int, tick2: Point?) {
    val m = mv ?: return
    val sc = runCatching { m.mapboxMap.pixelForCoordinate(p) }.getOrNull() ?: return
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
    Row(Modifier.background(Navy, RoundedCornerShape(6.dp)).clickable { onClick() }
        .padding(horizontal = 8.dp, vertical = if (big) 6.dp else 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(arrow, color = Teal, fontSize = if (big) 36.sp else 22.sp, fontWeight = FontWeight.Bold)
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
    private var pool: SoundPool? = null
    private val ids = IntArray(4)

    fun init(ctx: Context) {
        if (pool != null) return
        val p = SoundPool.Builder().setMaxStreams(4)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
        ids[PANEL] = p.load(ctx, R.raw.snd_panel, 1)
        ids[MENU] = p.load(ctx, R.raw.snd_menu, 1)
        ids[CLICK] = p.load(ctx, R.raw.snd_click, 1)
        pool = p
    }

    fun play(i: Int) {
        val id = ids[i]
        if (id != 0) pool?.play(id, 1f, 1f, 1, 0, 1f)
    }
}
