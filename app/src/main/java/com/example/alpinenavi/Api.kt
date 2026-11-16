package com.example.alpinenavi

import com.mapbox.geojson.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder

data class Step(val text: String, val loc: Point, val type: String = "", val modifier: String = "")
data class Route(val pts: List<Point>, val sec: Double, val meters: Double, val steps: List<Step>, val dest: String)

private suspend fun get(u: String) = withContext(Dispatchers.IO) { URL(u).readText() }

/** 目的地検索 (Mapbox Geocoding)。日本限定・現在地付近を優先 */
suspend fun geocode(q: String, near: Point?, token: String): Pair<Point, String>? {
    val prox = near?.let { "&proximity=${it.longitude()},${it.latitude()}" } ?: ""
    val j = JSONObject(get("https://api.mapbox.com/geocoding/v5/mapbox.places/" +
        "${URLEncoder.encode(q, "UTF-8")}.json?country=jp&language=ja&limit=1$prox&access_token=$token"))
    val f = j.getJSONArray("features").optJSONObject(0) ?: return null
    val c = f.getJSONArray("center")
    return Point.fromLngLat(c.getDouble(0), c.getDouble(1)) to f.getString("place_name")
}

/** ルート取得 (Mapbox Directions)。道路形状に沿った座標列を返す */
suspend fun fetchRoute(from: Point, to: Point, name: String, token: String): Route? {
    val j = JSONObject(get("https://api.mapbox.com/directions/v5/mapbox/driving/" +
        "${from.longitude()},${from.latitude()};${to.longitude()},${to.latitude()}" +
        "?geometries=geojson&overview=full&steps=true&language=ja&access_token=$token"))
    val r = j.getJSONArray("routes").optJSONObject(0) ?: return null
    val co = r.getJSONObject("geometry").getJSONArray("coordinates")
    val pts = List(co.length()) { Point.fromLngLat(co.getJSONArray(it).getDouble(0), co.getJSONArray(it).getDouble(1)) }
    val st = r.getJSONArray("legs").getJSONObject(0).getJSONArray("steps")
    val steps = List(st.length()) {
        val m = st.getJSONObject(it).getJSONObject("maneuver")
        val l = m.getJSONArray("location")
        Step(m.getString("instruction"), Point.fromLngLat(l.getDouble(0), l.getDouble(1)),
            m.optString("type"), m.optString("modifier"))
    }
    return Route(pts, r.getDouble("duration"), r.getDouble("distance"), steps, name)
}
