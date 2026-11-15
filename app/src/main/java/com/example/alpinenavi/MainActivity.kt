package com.example.alpinenavi

import android.Manifest
import android.content.Context
import android.location.Location
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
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
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.addOnMoveListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.locationcomponent.location
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private val Navy = Color(0xE61B2233)
private val Teal = Color(0xFF19D3B5)
private val Blue = Color(0xFF1E9BFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

private fun dist(a: Point, b: Point): Float {
    val r = FloatArray(1)
    Location.distanceBetween(a.latitude(), a.longitude(), b.latitude(), b.longitude(), r)
    return r[0]
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NaviScreen() {
    val ctx = LocalContext.current
    val token = remember { ctx.getString(R.string.mapbox_access_token) }
    val prefs = remember { ctx.getSharedPreferences("navi", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var mv by remember { mutableStateOf<MapView?>(null) }
    var me by remember { mutableStateOf<Point?>(null) }
    var route by remember { mutableStateOf<Route?>(null) }
    var stepIdx by remember { mutableIntStateOf(0) }
    var follow by remember { mutableStateOf(true) }
    var showPanel by remember { mutableStateOf(true) }
    var showSearch by remember { mutableStateOf(false) }
    val tts = remember { TextToSpeech(ctx) { }.also { it.language = Locale.JAPAN } }
    val clock = remember { SimpleDateFormat("H:mm", Locale.JAPAN) }

    fun startRoute(dest: Point, name: String) {
        val from = me ?: run { Toast.makeText(ctx, "現在地を取得中です", Toast.LENGTH_SHORT).show(); return }
        scope.launch {
            val r = runCatching { fetchRoute(from, dest, name, token) }.getOrNull()
            if (r == null) { Toast.makeText(ctx, "ルートが見つかりません", Toast.LENGTH_SHORT).show(); return@launch }
            route = r; stepIdx = 0; follow = true
            mv?.mapboxMap?.style?.getSourceAs<GeoJsonSource>("route")?.geometry(LineString.fromLngLats(r.pts))
        }
    }
    fun cancel() {
        route = null
        mv?.mapboxMap?.style?.getSourceAs<GeoJsonSource>("route")?.geometry(LineString.fromLngLats(emptyList()))
    }

    // 案内進行: 次の案内地点に30m以内で次へ。音声案内
    LaunchedEffect(me) {
        val r = route ?: return@LaunchedEffect; val p = me ?: return@LaunchedEffect
        val s = r.steps.getOrNull(stepIdx) ?: return@LaunchedEffect
        if (dist(p, s.loc) < 30f) { stepIdx++; if (stepIdx >= r.steps.size) cancel() }
    }
    LaunchedEffect(stepIdx, route) {
        route?.steps?.getOrNull(stepIdx)?.let { tts.speak(it.text, TextToSpeech.QUEUE_FLUSH, null, "s$stepIdx") }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxSize()) {
            // ===== 左: 2D地図 =====
            Box(Modifier.weight(1f).fillMaxHeight()) {
                AndroidView(modifier =  Modifier.fillMaxSize(), factory = { c ->
                    MapView(c).also { m ->
                        mv = m
                        m.mapboxMap.loadStyle(Style.MAPBOX_STREETS) { st ->
                            st.addSource(geoJsonSource("route") {})
                            st.addLayer(lineLayer("route-casing", "route") { lineColor("#0A3D91"); lineWidth(13.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND) })
                            st.addLayer(lineLayer("route-line", "route") { lineColor("#1E9BFF"); lineWidth(8.0); lineCap(LineCap.ROUND); lineJoin(LineJoin.ROUND) })
                        }
                        m.mapboxMap.setCamera(CameraOptions.Builder().zoom(16.0).build())
                        m.location.updateSettings { enabled = true; puckBearingEnabled = true; puckBearing = PuckBearing.COURSE }
                        m.location.addOnIndicatorPositionChangedListener { p ->
                            me = p
                            if (follow) m.mapboxMap.setCamera(CameraOptions.Builder().center(p).build())
                        }
                        m.location.addOnIndicatorBearingChangedListener { b ->
                            if (follow && route != null) m.mapboxMap.setCamera(CameraOptions.Builder().bearing(b).build())
                        }
                        m.gestures.addOnMoveListener(object : OnMoveListener {
                            override fun onMoveBegin(d: MoveGestureDetector) { follow = false }
                            override fun onMove(d: MoveGestureDetector) = false
                            override fun onMoveEnd(d: MoveGestureDetector) {}
                        })
                    }
                })
                // 左上: 到着時刻・残距離 (案内中のみ)
                Column(Modifier.align(Alignment.TopStart).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    route?.let { r ->
                        Column(Modifier.background(Navy, RoundedCornerShape(6.dp)).padding(8.dp)) {
                            Text(clock.format(Date(System.currentTimeMillis() + (r.sec * 1000).toLong())),
                                color = Color(0xFF4FD8FF), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text(if (r.meters >= 1000) "%.0fkm".format(r.meters / 1000) else "${r.meters.toInt()}m",
                                color = Color(0xFFFFB020), fontSize = 18.sp)
                        }
                    }
                    MapBtn("広域表示") { mv?.mapboxMap?.let { it.setCamera(CameraOptions.Builder().zoom(it.cameraState.zoom - 1).build()) } }
                    MapBtn("詳細表示") { mv?.mapboxMap?.let { it.setCamera(CameraOptions.Builder().zoom(it.cameraState.zoom + 1).build()) } }
                }
            }
            // ===== 右: 案内パネル (案内中のみ。ここに後で3Dイラスト) =====
            val r = route
            if (r != null && showPanel) {
                Column(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF12161F)).padding(bottom = 56.dp)) {
                    Box(Modifier.fillMaxWidth().padding(8.dp).background(Color(0xFF222733), RoundedCornerShape(4.dp)).padding(6.dp), Alignment.Center) {
                        Text(r.dest, color = Color.White, fontSize = 16.sp, maxLines = 1)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).background(Color(0xFF2B303B)), Alignment.Center) {
                        Text("3Dイラスト表示エリア", color = Color.Gray)
                    }
                    val s = r.steps.getOrNull(stepIdx)
                    val d = if (s != null && me != null) dist(me!!, s.loc).toInt() else 0
                    Row(Modifier.fillMaxWidth().padding(8.dp).border(2.dp, Teal).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s?.text ?: "", color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("約 ", color = Color.White, fontSize = 16.sp)
                        Text("$d", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                        Text("m", color = Color.White, fontSize = 18.sp)
                    }
                    MapBtn("キャンセル", Modifier.padding(horizontal = 8.dp)) { cancel() }
                }
            }
        }
        // ===== 下部の帯 =====
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp).background(Navy), verticalAlignment = Alignment.CenterVertically) {
            BarBtn("切換 »") { showPanel = !showPanel }
            Box(Modifier.width(80.dp).height(56.dp).combinedClickable(
                onClick = {
                    val la = prefs.getString("home_lat", null)?.toDoubleOrNull(); val lo = prefs.getString("home_lng", null)?.toDoubleOrNull()
                    if (la == null || lo == null) Toast.makeText(ctx, "自宅を長押しで現在地を登録", Toast.LENGTH_SHORT).show()
                    else startRoute(Point.fromLngLat(lo, la), "自宅")
                },
                onLongClick = { me?.let { prefs.edit().putString("home_lat", "${it.latitude()}").putString("home_lng", "${it.longitude()}").apply()
                    Toast.makeText(ctx, "自宅を登録しました", Toast.LENGTH_SHORT).show() } }), Alignment.Center) {
                Text("🏠 自宅", color = Color.White, fontSize = 15.sp)
            }
            Box(Modifier.weight(1f).height(56.dp).clickable { showSearch = true }.padding(horizontal = 12.dp), Alignment.CenterStart) {
                Text(route?.let { "▲ ${it.dest}" } ?: "♪ 目的地を検索", color = Color.White, fontSize = 15.sp, maxLines = 1)
            }
            BarBtn("お気に入り") { Toast.makeText(ctx, "準備中", Toast.LENGTH_SHORT).show() }
            BarBtn("現在地") { follow = true; me?.let { mv?.mapboxMap?.setCamera(CameraOptions.Builder().center(it).build()) } }
        }
    }

    if (showSearch) {
        var q by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showSearch = false },
            title = { Text("目的地検索") },
            text = { OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("例: 東京駅") }) },
            confirmButton = {
                TextButton(onClick = {
                    showSearch = false
                    scope.launch {
                        val g = runCatching { geocode(q, me, token) }.getOrNull()
                        if (g == null) Toast.makeText(ctx, "見つかりません", Toast.LENGTH_SHORT).show() else startRoute(g.first, g.second)
                    }
                }) { Text("案内開始") }
            })
    }
}

@Composable
fun MapBtn(t: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.background(Navy, RoundedCornerShape(6.dp)).border(1.dp, Blue, RoundedCornerShape(6.dp))
        .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp), Alignment.Center) {
        Text(t, color = Color(0xFF4FD8FF), fontSize = 14.sp)
    }
}

@Composable
fun BarBtn(t: String, onClick: () -> Unit) {
    Box(Modifier.height(56.dp).clickable(onClick = onClick).padding(horizontal = 14.dp), Alignment.Center) {
        Text(t, color = Color.White, fontSize = 15.sp)
    }
}
