package com.example.alpinenavi

import android.location.Location
import com.mapbox.geojson.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.net.HttpURLConnection

data class Step(
    val text: String, val loc: Point, val type: String = "", val modifier: String = "",
    val signals: Int = 0, val corners: Int = 0, val turnSignal: Boolean = false,
    val lanes: Int = 0, val highway: Boolean = false,
    val label: String = "", val exits: String = "", val along: Double = 0.0, val leg: Int = 0,
    val interAlongs: List<Double> = emptyList()
)

data class Route(
    val pts: List<Point>, val sec: Double, val meters: Double, val steps: List<Step>, val dest: String,
    val tunnels: List<IntRange> = emptyList(), val cum: List<Double> = emptyList(),
    // 経由地(最大10件)。legMeters/legSecは区間ごとの長さで、要素数は vias.size + 1 (最後が目的地まで)
    val vias: List<Pair<Point, String>> = emptyList(),
    val legMeters: List<Double> = emptyList(), val legSec: List<Double> = emptyList(),
    val kind: String = "推奨"
)

fun dm(a: Point, b: Point): Double {
    val r = FloatArray(1)
    Location.distanceBetween(a.latitude(), a.longitude(), b.latitude(), b.longitude(), r)
    return r[0].toDouble()
}

private suspend fun get(u: String) = withContext(Dispatchers.IO) { URL(u).readText() }

private suspend fun getRouteResponse(u: String) = withContext(Dispatchers.IO) {
    val connection = (URL(u).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15000
        readTimeout = 15000
    }
    try {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) {
            android.util.Log.e("RouteDebug", "Mapbox Directions HTTP $code: $body")
            throw IllegalStateException("Mapbox Directions HTTP $code: $body")
        }
        body
    } finally {
        connection.disconnect()
    }
}

/** Geoapifyで日本国内の目的地・施設名を検索。地図とルート案内はMapboxを継続使用 */
suspend fun geocode(q: String, near: Point?, geoapifyKey: String): Pair<Point, String>? =
    withContext(Dispatchers.IO) {
        if (q.isBlank() || geoapifyKey.isBlank()) return@withContext null
        val query = URLEncoder.encode(q.trim(), "UTF-8")
        val bias = near?.let { "&bias=proximity:${it.longitude()},${it.latitude()}" } ?: ""

        fun fetchResults(params: String): org.json.JSONArray? {
            val url = "https://api.geoapify.com/v1/geocode/search?$params" +
                "&lang=ja&limit=10&format=json&filter=countrycode:jp$bias&apiKey=$geoapifyKey"
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 12000
                connection.readTimeout = 12000
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    android.util.Log.e("DestinationSearch", "Geoapify HTTP $code")
                    return null
                }
                return JSONObject(response).optJSONArray("results")
            } finally {
                connection.disconnect()
            }
        }

        val amenity = runCatching { fetchResults("name=$query&type=amenity") }.getOrNull()
        val general = runCatching { fetchResults("text=$query") }.getOrNull()
        val candidates = ArrayList<JSONObject>()
        if (amenity != null) for (i in 0 until amenity.length()) {
            amenity.optJSONObject(i)?.let { candidates.add(it) }
        }
        if (general != null) for (i in 0 until general.length()) {
            val item = general.optJSONObject(i) ?: continue
            if (candidates.none { it.optString("place_id") == item.optString("place_id") }) candidates.add(item)
        }
        if (candidates.isEmpty()) return@withContext null

        // 施設検索結果だけに固定せず、検索語と実際に一致する候補を優先する。
        // 「市役所」「ファミリーマート」のような検索では、近いだけの別施設を選ばない。
        val normalizedQuery = q.trim()
        val relevant = candidates.filter { item ->
            listOf(
                item.optString("name"),
                item.optString("brand"),
                item.optString("address_line1"),
                item.optString("formatted")
            ).any { value -> value.contains(normalizedQuery, ignoreCase = true) }
        }
        val pool = if (relevant.isNotEmpty()) relevant else candidates
        val chosen = if (near != null) {
            pool.minByOrNull {
                val lat = it.optDouble("lat", Double.NaN)
                val lon = it.optDouble("lon", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) Double.MAX_VALUE
                else dm(near, Point.fromLngLat(lon, lat))
            }
        } else {
            pool.maxByOrNull { it.optJSONObject("rank")?.optDouble("confidence", 0.0) ?: 0.0 }
        } ?: return@withContext null

        val lat = chosen.optDouble("lat", Double.NaN)
        val lon = chosen.optDouble("lon", Double.NaN)
        if (lat.isNaN() || lon.isNaN()) return@withContext null
        val name = chosen.optString("name").takeIf { it.isNotBlank() }
            ?: chosen.optString("address_line1").takeIf { it.isNotBlank() }
            ?: chosen.optString("formatted").takeIf { it.isNotBlank() }
            ?: q.trim()
        Point.fromLngLat(lon, lat) to name
    }

private class Ix(val loc: Point, val signal: Boolean, val tunnel: Boolean, val lanes: Int = 0, val motorway: Boolean = false)

private fun nearestIdx(pts: List<Point>, p: Point): Int {
    var best = 0; var bd = Double.MAX_VALUE
    for (i in pts.indices) {
        val dx = pts[i].longitude() - p.longitude(); val dy = pts[i].latitude() - p.latitude()
        val d = dx * dx + dy * dy
        if (d < bd) { bd = d; best = i }
    }
    return best
}

private suspend fun fetchRouteRaw(
    from: Point, to: Point, name: String, token: String, bq: String,
    vias: List<Pair<Point, String>>, exclude: String?
): Route? {
    val mid = vias.joinToString("") { "${it.first.longitude()},${it.first.latitude()};" }
    val ex = if (exclude != null) "&exclude=$exclude" else ""
    val j = JSONObject(getRouteResponse("https://api.mapbox.com/directions/v5/mapbox/driving/" +
        "${from.longitude()},${from.latitude()};$mid${to.longitude()},${to.latitude()}" +
        "?geometries=geojson&overview=full&steps=true&language=ja$ex$bq&access_token=$token"))
    val routes = j.optJSONArray("routes")
    val r = routes?.optJSONObject(0) ?: run {
        android.util.Log.e("RouteDebug", "Mapbox returned no routes: ${j.optString("message", "unknown error")}")
        return null
    }
    val co = r.getJSONObject("geometry").getJSONArray("coordinates")
    val pts = List(co.length()) { Point.fromLngLat(co.getJSONArray(it).getDouble(0), co.getJSONArray(it).getDouble(1)) }
    val legs = r.getJSONArray("legs")
    val stepObjs = ArrayList<Pair<Int, JSONObject>>()
    for (lg in 0 until legs.length()) {
        val arr = legs.getJSONObject(lg).getJSONArray("steps")
        for (k in 0 until arr.length()) stepObjs.add(lg to arr.getJSONObject(k))
    }

    // 各ステップの交差点(信号・トンネル情報)
    val ixs = List(stepObjs.size) { i ->
        val arr = stepObjs[i].second.optJSONArray("intersections")
        if (arr == null) emptyList() else List(arr.length()) { k ->
            val o = arr.getJSONObject(k)
            val l = o.getJSONArray("location")
            val cl = o.optJSONArray("classes")
            var tun = false
            var mot = false
            if (cl != null) for (c in 0 until cl.length()) {
                if (cl.getString(c) == "tunnel") tun = true
                if (cl.getString(c) == "motorway") mot = true
            }
            Ix(Point.fromLngLat(l.getDouble(0), l.getDouble(1)), o.optBoolean("traffic_signal", false), tun,
                o.optJSONArray("lanes")?.length() ?: 0, mot)
        }
    }

    val cum = ArrayList<Double>(pts.size)
    var acc = 0.0
    cum.add(0.0)
    for (k in 1 until pts.size) { acc += dm(pts[k - 1], pts[k]); cum.add(acc) }

    val steps = List(stepObjs.size) { i ->
        val so = stepObjs[i].second
        val m = so.getJSONObject("maneuver")
        val l = m.getJSONArray("location")
        val prev = if (i > 0) ixs[i - 1].drop(1) else emptyList()
        val turnSig = ixs[i].firstOrNull()?.signal == true
        val leg = stepObjs[i].first
        val viaName = vias.getOrNull(leg)?.second ?: ""
        Step(
            if (leg < vias.size && m.optString("type") == "arrive") "${viaName}に到着しました".let { if (viaName.isEmpty()) "経由地に到着しました" else it } else m.getString("instruction"),
            Point.fromLngLat(l.getDouble(0), l.getDouble(1)),
            m.optString("type"), m.optString("modifier"),
            prev.count { it.signal } + (if (turnSig) 1 else 0), prev.size + 1, turnSig,
            ixs[i].firstOrNull()?.lanes ?: 0, i > 0 && ixs[i - 1].any { it.motorway },
            leg = leg,
            label = so.optString("destinations").ifEmpty { so.optString("name") },
            exits = so.optString("exits"),
            along = cum[nearestIdx(pts, Point.fromLngLat(l.getDouble(0), l.getDouble(1)))],
            interAlongs = prev.map { cum[nearestIdx(pts, it.loc)] }
        )
    }

    // トンネル区間 (ルート座標のインデックス範囲)
    val tunnels = ArrayList<IntRange>()
    var start = -1
    for (list in ixs) for (x in list) {
        val idx = nearestIdx(pts, x.loc)
        if (x.tunnel && start < 0) start = idx
        else if (!x.tunnel && start >= 0) { if (idx > start) tunnels.add(start..idx); start = -1 }
    }
    if (start >= 0) tunnels.add(start..pts.lastIndex)

    val legMeters = (0 until legs.length()).map { legs.getJSONObject(it).getDouble("distance") }
    val legSec = (0 until legs.length()).map { legs.getJSONObject(it).getDouble("duration") }

    return Route(pts, r.getDouble("duration"), r.getDouble("distance"), steps, name, tunnels, cum,
        vias, legMeters, legSec)
}

/** 進行方向(bearing)を渡すと、今走っている道と同じ向きの道を優先して探す。失敗したら向きなしでやり直す */
suspend fun fetchRoute(
    from: Point, to: Point, name: String, token: String, bearing: Double? = null,
    vias: List<Pair<Point, String>> = emptyList(), exclude: String? = null
): Route? {
    if (bearing != null) {
        val b = (((bearing % 360) + 360) % 360).toInt()
        val r = runCatching { fetchRouteRaw(from, to, name, token, "&bearings=$b,50;", vias, exclude) }.getOrNull()
        if (r != null) return r
    }
    return fetchRouteRaw(from, to, name, token, "", vias, exclude)
}

/** 推奨ルートと、高速を使わない一般道ルートの両方を取る(目的地検索後の候補用) */
suspend fun fetchRouteOptions(from: Point, to: Point, name: String, token: String): List<Route> {
    val rec = runCatching { fetchRoute(from, to, name, token) }.getOrNull()
    val gen = runCatching { fetchRoute(from, to, name, token, exclude = "motorway") }.getOrNull()
    val out = ArrayList<Route>()
    if (rec != null) out.add(rec.copy(kind = "推奨"))
    if (gen != null && (rec == null || gen.meters != rec.meters)) out.add(gen.copy(kind = "一般道"))
    return out
}

/** 曲がる地点の近くにある目印(ガソリンスタンド・コンビニなど)の名前と位置 */
suspend fun nearbyLandmark(p: Point, token: String): Pair<String, Point>? {
    val j = JSONObject(get("https://api.mapbox.com/geocoding/v5/mapbox.places/" +
        "${p.longitude()},${p.latitude()}.json?types=poi&limit=10&language=ja&access_token=$token"))
    val fs = j.optJSONArray("features") ?: return null
    val want = setOf("fuel", "convenience", "grocery", "bank", "bank-JP", "post", "post-JP", "restaurant",
        "fast-food", "cafe", "hospital", "school", "college", "pharmacy", "religious-shinto", "religious-buddhist")
    var best: String? = null
    var bestPt: Point? = null
    var bd = 70.0
    for (i in 0 until fs.length()) {
        val f = fs.getJSONObject(i)
        val maki = f.optJSONObject("properties")?.optString("maki") ?: ""
        if (maki !in want) continue
        val c = f.optJSONArray("center") ?: continue
        val pt = Point.fromLngLat(c.getDouble(0), c.getDouble(1))
        val d = dm(pt, p)
        if (d < bd) { bd = d; best = f.optString("text"); bestPt = pt }
    }
    val name = best?.takeIf { it.isNotBlank() } ?: return null
    return name to (bestPt ?: p)
}

/** 現在地の緯度経度から、住所らしき文字列を1つ取る */
suspend fun reverseGeocode(p: Point, token: String): String? {
    val j = JSONObject(get("https://api.mapbox.com/geocoding/v5/mapbox.places/" +
        "${p.longitude()},${p.latitude()}.json?language=ja&limit=1&access_token=$token"))
    val f = j.optJSONArray("features")?.optJSONObject(0) ?: return null
    return f.optString("place_name").takeIf { it.isNotBlank() }
}
