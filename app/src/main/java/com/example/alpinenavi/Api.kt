package com.example.alpinenavi

import android.location.Location
import com.mapbox.geojson.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder

data class Step(
    val text: String, val loc: Point, val type: String = "", val modifier: String = "",
    val signals: Int = 0, val corners: Int = 0, val turnSignal: Boolean = false,
    val lanes: Int = 0, val highway: Boolean = false,
    val label: String = "", val exits: String = "", val along: Double = 0.0, val leg: Int = 0
)
data class Route(
    val pts: List<Point>, val sec: Double, val meters: Double, val steps: List<Step>, val dest: String,
    val tunnels: List<IntRange> = emptyList(), val cum: List<Double> = emptyList(),
    val via: Point? = null, val viaName: String = "", val viaSec: Double = 0.0, val viaMeters: Double = 0.0
)

private suspend fun get(u: String) = withContext(Dispatchers.IO) { URL(u).readText() }

suspend fun geocode(q: String, near: Point?, token: String): Pair<Point, String>? {
    val prox = near?.let { "&proximity=${it.longitude()},${it.latitude()}" } ?: ""
    val j = JSONObject(get("https://api.mapbox.com/geocoding/v5/mapbox.places/" +
        "${URLEncoder.encode(q, "UTF-8")}.json?country=jp&language=ja&limit=1$prox&access_token=$token"))
    val f = j.getJSONArray("features").optJSONObject(0) ?: return null
    val c = f.getJSONArray("center")
    return Point.fromLngLat(c.getDouble(0), c.getDouble(1)) to f.getString("place_name")
}

private class Ix(val loc: Point, val signal: Boolean, val tunnel: Boolean, val lanes: Int = 0, val motorway: Boolean = false)

private fun dm(a: Point, b: Point): Double {
    val r = FloatArray(1)
    Location.distanceBetween(a.latitude(), a.longitude(), b.latitude(), b.longitude(), r)
    return r[0].toDouble()
}

private fun nearestIdx(pts: List<Point>, p: Point): Int {
    var best = 0; var bd = Double.MAX_VALUE
    for (i in pts.indices) {
        val dx = pts[i].longitude() - p.longitude(); val dy = pts[i].latitude() - p.latitude()
        val d = dx * dx + dy * dy
        if (d < bd) { bd = d; best = i }
    }
    return best
}

private suspend fun fetchRouteRaw(from: Point, to: Point, name: String, token: String, bq: String, via: Point?, viaName: String): Route? {
    val j = JSONObject(get("https://api.mapbox.com/directions/v5/mapbox/driving/" +
        "${from.longitude()},${from.latitude()};" + (if (via != null) "${via.longitude()},${via.latitude()};" else "") +
        "${to.longitude()},${to.latitude()}" +
        "?geometries=geojson&overview=full&steps=true&language=ja$bq&access_token=$token"))
    val r = j.getJSONArray("routes").optJSONObject(0) ?: return null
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
        Step(if (via != null && stepObjs[i].first == 0 && m.optString("type") == "arrive") "経由地に到着しました" else m.getString("instruction"),
            Point.fromLngLat(l.getDouble(0), l.getDouble(1)),
            m.optString("type"), m.optString("modifier"),
            prev.count { it.signal } + (if (turnSig) 1 else 0), prev.size + 1, turnSig,
            ixs[i].firstOrNull()?.lanes ?: 0, i > 0 && ixs[i - 1].any { it.motorway },
            leg = stepObjs[i].first,
            label = so.optString("destinations").ifEmpty { so.optString("name") },
            exits = so.optString("exits"),
            along = cum[nearestIdx(pts, Point.fromLngLat(l.getDouble(0), l.getDouble(1)))])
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

    val hasVia = via != null && legs.length() > 1
    return Route(pts, r.getDouble("duration"), r.getDouble("distance"), steps, name, tunnels, cum,
        if (hasVia) via else null, viaName,
        if (hasVia) legs.getJSONObject(0).getDouble("duration") else 0.0,
        if (hasVia) legs.getJSONObject(0).getDouble("distance") else 0.0)
}

/** 進行方向(bearing)を渡すと、今走っている道と同じ向きの道を優先して探す。失敗したら向きなしでやり直す */
suspend fun fetchRoute(
    from: Point, to: Point, name: String, token: String, bearing: Double? = null,
    via: Point? = null, viaName: String = ""
): Route? {
    if (bearing != null) {
        val b = (((bearing % 360) + 360) % 360).toInt()
        val sep = if (via != null) ";;" else ";"
        val r = runCatching { fetchRouteRaw(from, to, name, token, "&bearings=$b,50$sep", via, viaName) }.getOrNull()
        if (r != null) return r
    }
    return fetchRouteRaw(from, to, name, token, "", via, viaName)
}

/** 曲がる地点の近くにある目印(ガソリンスタンド・コンビニなど)の名前を探す */
suspend fun nearbyLandmark(p: Point, token: String): String? {
    val j = JSONObject(get("https://api.mapbox.com/geocoding/v5/mapbox.places/" +
        "${p.longitude()},${p.latitude()}.json?types=poi&limit=10&language=ja&access_token=$token"))
    val fs = j.optJSONArray("features") ?: return null
    val want = setOf("fuel", "convenience", "grocery", "bank", "bank-JP", "post", "post-JP", "restaurant",
        "fast-food", "cafe", "hospital", "school", "college", "pharmacy", "religious-shinto", "religious-buddhist")
    var best: String? = null
    var bd = 70.0
    for (i in 0 until fs.length()) {
        val f = fs.getJSONObject(i)
        val maki = f.optJSONObject("properties")?.optString("maki") ?: ""
        if (maki !in want) continue
        val c = f.optJSONArray("center") ?: continue
        val d = dm(Point.fromLngLat(c.getDouble(0), c.getDouble(1)), p)
        if (d < bd) { bd = d; best = f.optString("text") }
    }
    return best?.takeIf { it.isNotBlank() }
}
