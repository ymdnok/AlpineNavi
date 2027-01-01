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
    val interAlongs: List<Double> = emptyList(),
    val signalAlongs: List<Double> = emptyList(),
    val cornerAlongs: List<Double> = emptyList(),
    val laneGuidance: List<RouteLane> = emptyList(),
    // KENWOODの曲がり地点表示で、十字交差点とT字路を区別する。
    val intersectionArmCount: Int = 0,
    // 高速道路の本線と接続ランプを分け、SA/PAの誤スナップを防ぐ。
    val motorwayLink: Boolean = false,
    // Directions intersectionsのbearings/entry/in/outから作る分岐イラスト用。
    val junctionArms: List<RouteJunctionArm> = emptyList()
)

data class RouteJunctionArm(
    val bearingDegrees: Int,
    val entryAllowed: Boolean?,
    val isApproach: Boolean,
    val isRoute: Boolean
)

/** Keep Mapbox's original bearings indexes intact; invalid or incomplete topology is not guessed. */
internal fun buildRouteJunctionArms(
    bearings: List<Int>,
    entries: List<Boolean?>,
    inIndex: Int,
    outIndex: Int
): List<RouteJunctionArm> {
    if (bearings.size !in 3..12) return emptyList()
    if (bearings.any { it !in 0..359 }) return emptyList()
    if (entries.isNotEmpty() && entries.size != bearings.size) return emptyList()
    if (inIndex !in bearings.indices || outIndex !in bearings.indices || inIndex == outIndex) {
        return emptyList()
    }
    return bearings.mapIndexed { index, bearing ->
        RouteJunctionArm(
            bearingDegrees = bearing,
            entryAllowed = entries.getOrNull(index),
            isApproach = index == inIndex,
            isRoute = index == outIndex
        )
    }
}

data class RouteLane(
    val indications: List<String>,
    val valid: Boolean,
    val active: Boolean?,
    val validIndication: String?
)

// 音声案内と右パネルで同じ交差点列を参照する。
// 信号のある交差点と、進入可能な枝道(entry=true)がある交差点を統合する。
// 片方だけを選ぶと「信号がある案内地点では枝道を無視」してしまうため、
// 同じ地点を距離20m以内で重複排除してから残数を数える。
// 鉄道線路はDirectionsの自動車用intersections/entryに道路枝として含まれないため対象外。
fun Step.countdownIntersectionCount(progressMeters: Double): Int {
    val junctions = (signalAlongs + cornerAlongs)
        .filter { it.isFinite() && it >= 0.0 }
        .sorted()
        .fold(mutableListOf<Double>()) { unique, along ->
            if (unique.isEmpty() || along - unique.last() > 20.0) unique.add(along)
            unique
        }
    return junctions.count { it > progressMeters + 5.0 }
}

// The panel reads the exact same stage boundaries as voice guidance.
// Distance-number announcements (3km/1km/700m/500m/300m) intentionally remain separate.
enum class CountdownPanelCue { NONE, THIRD, SECOND, CURRENT, NEXT }

data class CountdownGuidanceState(
    val remainingIntersections: Int,
    val numberStage: Boolean,
    val nextStage: Boolean,
    val currentStage: Boolean
) {
    val panelCue: CountdownPanelCue
        get() = when {
            currentStage -> CountdownPanelCue.CURRENT
            nextStage -> CountdownPanelCue.NEXT
            numberStage -> when (remainingIntersections) {
                3 -> CountdownPanelCue.THIRD
                2 -> CountdownPanelCue.SECOND
                1 -> CountdownPanelCue.CURRENT
                else -> CountdownPanelCue.NONE
            }
            else -> CountdownPanelCue.NONE
        }
}

fun Step.countdownGuidanceState(
    progressMeters: Double,
    remainingMeters: Double,
    distanceToManeuverMeters: Double
): CountdownGuidanceState {
    val remaining = countdownIntersectionCount(progressMeters)
    val eligible = remaining in 1..3
    return CountdownGuidanceState(
        remainingIntersections = remaining,
        numberStage = eligible && remainingMeters <= 500.0 && remainingMeters > 110.0,
        nextStage = eligible && remainingMeters <= 110.0 && remainingMeters > 30.0,
        currentStage = eligible && distanceToManeuverMeters <= 30.0
    )
}


data class Route(
    val pts: List<Point>, val sec: Double, val meters: Double, val steps: List<Step>, val dest: String,
    val tunnels: List<IntRange> = emptyList(), val cum: List<Double> = emptyList(),
    // 経由地(最大10件)。legMeters/legSecは区間ごとの長さで、要素数は vias.size + 1 (最後が目的地まで)
    val vias: List<Pair<Point, String>> = emptyList(),
    val legMeters: List<Double> = emptyList(), val legSec: List<Double> = emptyList(),
    val kind: String = "推奨",
    /** Rest stops returned directly by the driving Directions response. */
    val restStops: List<RouteRestStop> = emptyList()
)

data class RouteRestStop(
    val name: String,
    /** Mapbox Directions values: rest_area or service_area. */
    val sourceType: String,
    val location: Point,
    val alongMeters: Double
)

/** Mapbox's rest_stop name is optional; keep a confirmed stop with a safe fallback label. */
fun normalizeMapboxRestStopName(value: String?): String =
    value?.trim()?.takeIf { it.isNotBlank() } ?: "名称未登録"

/**
 * Return the road class of the route step currently occupied by route progress.
 * The first-to-last-highway range incorrectly kept highway mode active across
 * ordinary-road gaps between separate motorway sections.
 */
internal fun isDemoRouteStepReached(
    progressMeters: Double,
    maneuverAlongMeters: Double,
    passedMeters: Double = 3.0
): Boolean {
    if (!progressMeters.isFinite() || progressMeters < 0.0 ||
        !maneuverAlongMeters.isFinite() || maneuverAlongMeters < 0.0 ||
        !passedMeters.isFinite() || passedMeters < 0.0
    ) return false
    return progressMeters >= maneuverAlongMeters + passedMeters
}

fun Route.isHighwayAtProgress(progressMeters: Double): Boolean {
    if (!progressMeters.isFinite() || progressMeters < 0.0) return false
    val validCumulativeEnd = if (
        isValidRouteCumulativeDistances(cum, pts.size) &&
        pts.all { isValidGeographicCoordinate(it.latitude(), it.longitude()) }
    ) cum.last() else 0.0
    val knownRouteEnd = maxOf(
        meters.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
        validCumulativeEnd
    )
    // Once progress has passed the actual route endpoint, do not keep the last
    // motorway step active because of a stray Step.along value.
    if (knownRouteEnd > 0.0 && progressMeters > knownRouteEnd + 1.0) return false
    // Step lists can contain duplicate or out-of-order along values after route
    // refreshes. Resolve the road class from the greatest valid progress instead
    // of depending on the provider's original list order.
    val activeStep = steps.withIndex().asSequence()
        .filter { (_, step) ->
            step.along.isFinite() && step.along >= 0.0 &&
                step.along <= progressMeters &&
                (knownRouteEnd <= 0.0 || step.along <= knownRouteEnd + 1.0)
        }
        .maxWithOrNull(compareBy<IndexedValue<Step>>({ it.value.along }, { it.index }))
        ?.value
    return activeStep?.highway == true
}

/**
 * Progress intervals occupied by motorway steps. Facility lookup must be snapped
 * to these intervals, not to a nearby parallel ordinary road in the same route.
 * A small expansion is available for interchange points located on their ramps.
 */
fun Route.highwayProgressRanges(
    expandMeters: Double = 0.0,
    includeRamps: Boolean = true
): List<ClosedFloatingPointRange<Double>> {
    if (!expandMeters.isFinite() || expandMeters < 0.0) return emptyList()
    val cumulativeRouteEnd = if (
        isValidRouteCumulativeDistances(cum, pts.size) &&
        pts.all { isValidGeographicCoordinate(it.latitude(), it.longitude()) }
    ) cum.last() else 0.0
    val declaredRouteEnd = maxOf(
        meters.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
        cumulativeRouteEnd
    )
    // A malformed step far beyond the actual route length must not stretch the
    // highway range indefinitely. When no route length is known, keep valid steps
    // as the only available boundary source.
    val validSteps = steps.filter {
        it.along.isFinite() && it.along >= 0.0 &&
            (declaredRouteEnd <= 0.0 || it.along <= declaredRouteEnd + 1.0)
    }
    val routeEnd = maxOf(
        declaredRouteEnd,
        validSteps.maxOfOrNull { it.along } ?: 0.0
    )
    if (routeEnd <= 0.0) return emptyList()

    val ordered = validSteps.sortedBy { it.along }
        .groupBy { it.along }
        .values
        .map { it.last() }

    // The ordered steps already contain each unique along position. Read the next
    // boundary by index instead of repeatedly dropping/scanning the remaining list;
    // route matching can call this during multiple provider lookups.
    val merged = mutableListOf<Pair<Double, Double>>()
    for (index in ordered.indices) {
        val step = ordered[index]
        if (!step.highway || (!includeRamps && step.motorwayLink)) continue
        val start = step.along.coerceIn(0.0, routeEnd)
        val next = ordered.getOrNull(index + 1)?.along ?: routeEnd
        val end = next.coerceIn(0.0, routeEnd)
        if (end <= start) continue

        val expandedStart = (start - expandMeters).coerceAtLeast(0.0)
        val expandedEnd = (end + expandMeters).coerceAtMost(routeEnd)
        val last = merged.lastOrNull()
        if (last != null && expandedStart <= last.second + 1.0) {
            merged[merged.lastIndex] = last.first to maxOf(last.second, expandedEnd)
        } else {
            merged += expandedStart to expandedEnd
        }
    }
    return merged.map { it.first..it.second }
}

fun dm(a: Point, b: Point): Double {
    val r = FloatArray(1)
    Location.distanceBetween(a.latitude(), a.longitude(), b.latitude(), b.longitude(), r)
    return r[0].toDouble()
}

private suspend fun get(u: String): String = withContext(Dispatchers.IO) {
    val connection = (URL(u).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 12_000
        readTimeout = 12_000
        setRequestProperty("User-Agent", "AlpineNavi/0.1 (Mapbox reverse geocoding)")
    }
    try {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException("Mapbox geocoding HTTP $code: ${body.take(240)}")
        }
        body
    } finally {
        connection.disconnect()
    }
}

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

/** Mapbox Search Boxで日本国内の施設・住所を検索。地図とルート案内もMapboxを継続使用 */
data class DestinationCandidate(
    val point: Point,
    val name: String,
    val address: String,
    val featureType: String
)

suspend fun searchDestinations(q: String, near: Point?, token: String): List<DestinationCandidate> =
    withContext(Dispatchers.IO) {
        if (q.isBlank() || token.isBlank() ||
            (near != null && !isValidGeographicCoordinate(near.latitude(), near.longitude()))
        ) return@withContext emptyList()
        val query = URLEncoder.encode(q.trim(), "UTF-8")
        val proximity = near?.let { "&proximity=${it.longitude()},${it.latitude()}" } ?: ""
        val url = "https://api.mapbox.com/search/searchbox/v1/forward?q=$query" +
            "&language=ja&country=JP&limit=10$proximity&access_token=$token"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 12000
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                android.util.Log.e("DestinationSearch", "Mapbox Search Box HTTP $code: $body")
                return@withContext emptyList()
            }
            val features = JSONObject(body).optJSONArray("features") ?: return@withContext emptyList()
            val results = ArrayList<DestinationCandidate>()
            for (i in 0 until features.length()) {
                val feature = features.optJSONObject(i) ?: continue
                val geometry = feature.optJSONObject("geometry") ?: continue
                val coordinates = geometry.optJSONArray("coordinates") ?: continue
                if (coordinates.length() < 2) continue
                val lon = coordinates.optDouble(0, Double.NaN)
                val lat = coordinates.optDouble(1, Double.NaN)
                if (!isValidGeographicCoordinate(lat, lon)) continue
                val properties = feature.optJSONObject("properties") ?: continue
                // 実在名が返っていない候補は表示しない。検索語を施設名として捏造しない。
                val name = properties.optString("name").trim()
                if (name.isBlank()) continue
                val address = properties.optString("full_address").takeIf { it.isNotBlank() }
                    ?: properties.optString("place_formatted").takeIf { it.isNotBlank() }.orEmpty()
                val type = properties.optString("feature_type")
                results.add(DestinationCandidate(Point.fromLngLat(lon, lat), name, address, type))
            }
            results.distinctBy { "${it.name}|${it.point.longitude()}|${it.point.latitude()}" }
        } finally {
            connection.disconnect()
        }
    }


/** OpenStreetMap Overpass APIで周辺の自動車用駐車場を検索する。 */
private suspend fun searchNearbyOsmParking(near: Point): List<DestinationCandidate> =
    withContext(Dispatchers.IO) {
        val lat = near.latitude()
        val lon = near.longitude()
        if (!isValidGeographicCoordinate(lat, lon)) return@withContext emptyList()
        val query = """
            [out:json][timeout:20];
            (
              node(around:500,$lat,$lon)["amenity"="parking"];
              way(around:500,$lat,$lon)["amenity"="parking"];
              relation(around:500,$lat,$lon)["amenity"="parking"];
            );
            out center tags;
        """.trimIndent()
        val connection = (URL("https://overpass.private.coffee/api/interpreter").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12000
            readTimeout = 25000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", "ALPINAVI/0.1 (OpenStreetMap parking search)")
        }
        try {
            val body = "data=" + URLEncoder.encode(query, "UTF-8")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val detail = response.take(240).replace(Regex("\\s+"), " ")
                android.util.Log.e("DestinationSearch", "OpenStreetMap Overpass HTTP $code: $detail")
                throw IllegalStateException("Overpass HTTP $code${if (detail.isNotBlank()) ": $detail" else ""}")
            }
            val elements = JSONObject(response).optJSONArray("elements") ?: return@withContext emptyList()
            val results = ArrayList<DestinationCandidate>()
            for (i in 0 until elements.length()) {
                val element = elements.optJSONObject(i) ?: continue
                val tags = element.optJSONObject("tags") ?: continue
                if (!isUsableOpenStreetMapFeature(
                        access = tags.optString("access"),
                        disused = tags.optString("disused"),
                        abandoned = tags.optString("abandoned"),
                        vehicle = tags.optString("vehicle"),
                        motorVehicle = tags.optString("motor_vehicle"),
                        motorcar = tags.optString("motorcar")
                    )
                ) continue
                val center = element.optJSONObject("center")
                val elementLat = element.optDouble("lat", Double.NaN).takeIf { it.isFinite() }
                    ?: center?.optDouble("lat", Double.NaN)?.takeIf { it.isFinite() }
                    ?: continue
                val elementLon = element.optDouble("lon", Double.NaN).takeIf { it.isFinite() }
                    ?: center?.optDouble("lon", Double.NaN)?.takeIf { it.isFinite() }
                    ?: continue
                if (!isValidGeographicCoordinate(elementLat, elementLon)) continue
                val point = Point.fromLngLat(elementLon, elementLat)
                if (dm(near, point) > 500.0) continue
                val name = tags.optString("name").trim()
                    .ifBlank { tags.optString("operator").trim() }
                    .ifBlank { "駐車場" }
                val address = tags.optString("addr:full").takeIf { it.isNotBlank() }
                    ?: listOf("addr:prefecture", "addr:city", "addr:street", "addr:housenumber")
                        .mapNotNull { key -> tags.optString(key).takeIf { it.isNotBlank() } }
                        .joinToString("")
                results.add(DestinationCandidate(point, name, address, "osm_parking"))
            }
            results.distinctBy { "${it.point.longitude()},${it.point.latitude()}" }
                .sortedBy { dm(near, it.point) }
        } finally {
            connection.disconnect()
        }
    }

/** 複数の検索施設を中心に、周辺500mの駐車場をOverpassへ一括問い合わせする。 */
suspend fun searchOsmParkingNearFacilities(facilities: List<DestinationCandidate>): List<DestinationCandidate> =
    withContext(Dispatchers.IO) {
        val centers = facilities.asSequence()
            .filter { isValidGeographicCoordinate(it.point.latitude(), it.point.longitude()) }
            .take(10)
            .distinctBy { "${it.point.longitude()},${it.point.latitude()}" }
            .toList()
        if (centers.isEmpty()) return@withContext emptyList()
        val aroundQueries = centers.joinToString("\n") { facility ->
            val lat = facility.point.latitude()
            val lon = facility.point.longitude()
            """
              node(around:500,$lat,$lon)["amenity"="parking"];
              way(around:500,$lat,$lon)["amenity"="parking"];
              relation(around:500,$lat,$lon)["amenity"="parking"];
            """.trimIndent()
        }
        val query = "[out:json][timeout:25];(\n$aroundQueries\n);out center tags;"
        val connection = (URL("https://overpass.private.coffee/api/interpreter").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", "ALPINAVI/0.1 (OpenStreetMap parking search)")
        }
        try {
            val body = "data=" + URLEncoder.encode(query, "UTF-8")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val detail = response.take(240).replace(Regex("\\s+"), " ")
                android.util.Log.e("DestinationSearch", "OpenStreetMap parking batch HTTP $code: $detail")
                throw IllegalStateException("Overpass HTTP $code${if (detail.isNotBlank()) ": $detail" else ""}")
            }
            val elements = JSONObject(response).optJSONArray("elements") ?: return@withContext emptyList()
            val results = ArrayList<DestinationCandidate>()
            for (i in 0 until elements.length()) {
                val element = elements.optJSONObject(i) ?: continue
                val tags = element.optJSONObject("tags") ?: continue
                if (!isUsableOpenStreetMapFeature(
                        access = tags.optString("access"),
                        disused = tags.optString("disused"),
                        abandoned = tags.optString("abandoned"),
                        vehicle = tags.optString("vehicle"),
                        motorVehicle = tags.optString("motor_vehicle"),
                        motorcar = tags.optString("motorcar")
                    )
                ) continue
                val center = element.optJSONObject("center")
                val lat = element.optDouble("lat", Double.NaN).takeIf { it.isFinite() }
                    ?: center?.optDouble("lat", Double.NaN)?.takeIf { it.isFinite() }
                    ?: continue
                val lon = element.optDouble("lon", Double.NaN).takeIf { it.isFinite() }
                    ?: center?.optDouble("lon", Double.NaN)?.takeIf { it.isFinite() }
                    ?: continue
                if (!isValidGeographicCoordinate(lat, lon)) continue
                val point = Point.fromLngLat(lon, lat)
                if (centers.none { dm(it.point, point) <= 500.0 }) continue
                val name = tags.optString("name").trim()
                    .ifBlank { tags.optString("operator").trim() }
                    .ifBlank { "駐車場" }
                val address = tags.optString("addr:full").takeIf { it.isNotBlank() }
                    ?: listOf("addr:prefecture", "addr:city", "addr:street", "addr:housenumber")
                        .mapNotNull { key -> tags.optString(key).takeIf { it.isNotBlank() } }
                        .joinToString("")
                results.add(DestinationCandidate(point, name, address, "osm_parking"))
            }
            results.distinctBy { "${it.point.longitude()},${it.point.latitude()}" }
                .sortedBy { parking -> centers.minOf { dm(it.point, parking.point) } }
        } finally {
            connection.disconnect()
        }
    }

/** Search Boxカテゴリ検索。駐車場だけはOpenStreetMapを検索元にする。 */
suspend fun searchNearbyDestinations(categoryId: String, near: Point, token: String): List<DestinationCandidate> {
    if (!isValidGeographicCoordinate(near.latitude(), near.longitude())) return emptyList()
    if (categoryId == "parking") return searchNearbyOsmParking(near)
    if (token.isBlank()) return emptyList()
    return withContext(Dispatchers.IO) {
        val proximity = "${near.longitude()},${near.latitude()}"
        val url = "https://api.mapbox.com/search/searchbox/v1/category/$categoryId" +
            "?proximity=$proximity&limit=25&language=ja&access_token=$token"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 12000
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                android.util.Log.e("DestinationSearch", "Category HTTP $code: $body")
                return@withContext emptyList()
            }
            val features = JSONObject(body).optJSONArray("features") ?: return@withContext emptyList()
            val results = ArrayList<DestinationCandidate>()
            for (i in 0 until features.length()) {
                val feature = features.optJSONObject(i) ?: continue
                val geometry = feature.optJSONObject("geometry") ?: continue
                val coordinates = geometry.optJSONArray("coordinates") ?: continue
                if (coordinates.length() < 2) continue
                val lon = coordinates.optDouble(0, Double.NaN)
                val lat = coordinates.optDouble(1, Double.NaN)
                if (!isValidGeographicCoordinate(lat, lon)) continue
                val properties = feature.optJSONObject("properties") ?: continue
                val name = properties.optString("name_preferred").takeIf { it.isNotBlank() }
                    ?: properties.optString("name").takeIf { it.isNotBlank() }
                    ?: continue
                val address = properties.optString("full_address").ifBlank {
                    properties.optString("place_formatted")
                }
                results.add(DestinationCandidate(Point.fromLngLat(lon, lat), name, address,
                    properties.optString("feature_type", "poi")))
            }
            results.distinctBy { "${it.name}|${it.point.longitude()}|${it.point.latitude()}" }
                .filter { dm(near, it.point) <= 500.0 }
                .sortedBy { dm(near, it.point) }
        } finally {
            connection.disconnect()
        }
    }
}

private class Ix(
    val loc: Point,
    val signal: Boolean,
    val tunnel: Boolean,
    val lanes: Int = 0,
    val motorway: Boolean = false,
    val hasCrossRoad: Boolean = false,
    val armCount: Int = 0,
    val laneGuidance: List<RouteLane> = emptyList(),
    val roadClass: String? = null,
    val restStopType: String? = null,
    val restStopName: String? = null,
    val junctionArms: List<RouteJunctionArm> = emptyList()
)

internal class RoutePointIndex(private val pts: List<Point>) {
    private val cellSize = 0.002
    private companion object {
        // Step/intersection points should lie close to the driving geometry.
        // A corrupt but geographically valid point must not trigger an unbounded ring scan.
        const val MAX_SEARCH_RINGS = 32
        const val MAX_SNAP_DISTANCE_METERS = 2_000.0
    }
    private val buckets = HashMap<Long, MutableList<Int>>()
    private var minX = 0
    private var maxX = 0
    private var minY = 0
    private var maxY = 0
    private val pointsAreValid = pts.isNotEmpty() &&
        pts.all { isValidGeographicCoordinate(it.latitude(), it.longitude()) }
    private fun cellX(lon: Double) = kotlin.math.floor((lon + 180.0) / cellSize).toInt()
    private fun cellY(lat: Double) = kotlin.math.floor((lat + 90.0) / cellSize).toInt()
    private fun key(x: Int, y: Int) = (x.toLong() shl 32) xor (y.toLong() and 0xffffffffL)

    init {
        if (pointsAreValid) {
            minX = pts.minOf { cellX(it.longitude()) }
            maxX = pts.maxOf { cellX(it.longitude()) }
            minY = pts.minOf { cellY(it.latitude()) }
            maxY = pts.maxOf { cellY(it.latitude()) }
            pts.forEachIndexed { i, point ->
                buckets.getOrPut(key(cellX(point.longitude()), cellY(point.latitude()))) { ArrayList() }.add(i)
            }
        }
    }

    // 近傍セルだけを探索し、探索範囲の外側が現在の最短距離より遠くなった時点で終了する。
    // 長距離ルートでも、案内地点ごとに全ルート座標を走査しない。
    fun nearest(p: Point): Int? {
        if (!pointsAreValid ||
            !isValidGeographicCoordinate(p.latitude(), p.longitude())
        ) return null
        val qx = p.longitude()
        val qy = p.latitude()
        val cx = cellX(qx)
        val cy = cellY(qy)
        val cosLat = kotlin.math.cos(Math.toRadians(qy)).coerceAtLeast(0.01)
        var best = 0
        var bestD2 = Double.POSITIVE_INFINITY
        val maxRing = minOf(
            maxOf(
                kotlin.math.abs(minX - cx), kotlin.math.abs(maxX - cx),
                kotlin.math.abs(minY - cy), kotlin.math.abs(maxY - cy)
            ),
            MAX_SEARCH_RINGS
        )
        val maximumDistanceSquared = MAX_SNAP_DISTANCE_METERS * MAX_SNAP_DISTANCE_METERS
        for (ring in 0..maxRing) {
            fun inspect(x: Int, y: Int) {
                buckets[key(x, y)]?.forEach { i ->
                    val point = pts[i]
                    val dx = (point.longitude() - qx) * 111320.0 * cosLat
                    val dy = (point.latitude() - qy) * 110540.0
                    val d2 = dx * dx + dy * dy
                    if (d2 < bestD2) { bestD2 = d2; best = i }
                }
            }
            if (ring == 0) {
                inspect(cx, cy)
            } else {
                val left = cx - ring
                val right = cx + ring
                val bottom = cy - ring
                val top = cy + ring
                for (x in left..right) {
                    inspect(x, bottom)
                    inspect(x, top)
                }
                for (y in (bottom + 1) until top) {
                    inspect(left, y)
                    inspect(right, y)
                }
            }
            if (bestD2.isFinite()) {
                val leftGap = (qx - ((cx - ring) * cellSize - 180.0)).coerceAtLeast(0.0) * 111320.0 * cosLat
                val rightGap = (((cx + ring + 1) * cellSize - 180.0) - qx).coerceAtLeast(0.0) * 111320.0 * cosLat
                val bottomGap = (qy - ((cy - ring) * cellSize - 90.0)).coerceAtLeast(0.0) * 110540.0
                val topGap = (((cy + ring + 1) * cellSize - 90.0) - qy).coerceAtLeast(0.0) * 110540.0
                val outsideD2 = minOf(leftGap * leftGap, rightGap * rightGap, bottomGap * bottomGap, topGap * topGap)
                if (bestD2 <= outsideD2) {
                    return best.takeIf { bestD2 <= maximumDistanceSquared }
                }
            }
        }
        return best.takeIf { bestD2.isFinite() && bestD2 <= maximumDistanceSquared }
    }
}

/**
 * Catch ordinary request failures without converting coroutine cancellation
 * into an empty result. A cancelled search/route request must stop immediately.
 */
internal suspend fun <T> runSuspendCatching(
    block: suspend () -> T
): Result<T> = try {
    Result.success(block())
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}

/**
 * Use route-progress-only turn completion only while GPS bearing updates are
 * intentionally suppressed at low speed. At higher speed, an actual heading
 * change must confirm that the vehicle took the planned turn.
 */
internal fun isLowSpeedTurnProgressFallback(
    speedMetersPerSecond: Float,
    currentProgressMeters: Double,
    maneuverProgressMeters: Double,
    distanceToManeuverMeters: Double
): Boolean =
    speedMetersPerSecond.isFinite() && speedMetersPerSecond < 1.2f &&
        currentProgressMeters.isFinite() && maneuverProgressMeters.isFinite() &&
        distanceToManeuverMeters.isFinite() &&
        currentProgressMeters >= maneuverProgressMeters + 14.0 &&
        distanceToManeuverMeters >= 6.0

/** Validate Mapbox Directions summary metrics before using them for route guidance. */
internal fun isValidDirectionsRouteMetrics(distanceMeters: Double, durationSeconds: Double): Boolean =
    distanceMeters.isFinite() && distanceMeters > 0.0 &&
        durationSeconds.isFinite() && durationSeconds >= 0.0

private suspend fun fetchRouteRaw(
    from: Point, to: Point, name: String, token: String, bq: String,
    vias: List<Pair<Point, String>>, exclude: String?
): Route? {
    if (token.isBlank() ||
        !isValidGeographicCoordinate(from.latitude(), from.longitude()) ||
        !isValidGeographicCoordinate(to.latitude(), to.longitude()) ||
        vias.any { !isValidGeographicCoordinate(it.first.latitude(), it.first.longitude()) }
    ) return null
    val mid = vias.joinToString("") { "${it.first.longitude()},${it.first.latitude()};" }
    val ex = if (exclude != null) "&exclude=$exclude" else ""
    val response = getRouteResponse("https://api.mapbox.com/directions/v5/mapbox/driving/" +
        "${from.longitude()},${from.latitude()};$mid${to.longitude()},${to.latitude()}" +
        "?geometries=geojson&overview=full&steps=true&language=ja$ex$bq&access_token=$token")
    // 長距離ルートは座標・交差点データが大きくなるため、JSON解析と距離計算をUIスレッドで実行しない。
    return withContext(Dispatchers.Default) {
    val j = JSONObject(response)
    val routes = j.optJSONArray("routes")
    val r = routes?.optJSONObject(0) ?: run {
        android.util.Log.e("RouteDebug", "Mapbox returned no routes: ${j.optString("message", "unknown error")}")
        return@withContext null
    }
    val totalDistance = r.optDouble("distance", Double.NaN)
    val totalDuration = r.optDouble("duration", Double.NaN)
    if (!isValidDirectionsRouteMetrics(totalDistance, totalDuration)) {
        android.util.Log.e("RouteDebug", "Rejected route with invalid distance or duration")
        return@withContext null
    }
    val co = r.getJSONObject("geometry").getJSONArray("coordinates")
    // ルート選択画面へ渡す前に、空・不正なGeometryを除外する。
    if (co.length() < 2) {
        android.util.Log.e("RouteDebug", "Mapbox returned an incomplete route geometry")
        return@withContext null
    }
    val pts = List(co.length()) {
        val coordinate = co.getJSONArray(it)
        val lon = coordinate.getDouble(0)
        val lat = coordinate.getDouble(1)
        require(lon.isFinite() && lat.isFinite() && lon in -180.0..180.0 && lat in -90.0..90.0) {
            "Invalid route coordinate at index $it"
        }
        Point.fromLngLat(lon, lat)
    }
    val pointIndex = RoutePointIndex(pts)
    val legs = r.getJSONArray("legs")
    if (legs.length() == 0) return@withContext null
    val legMeters = (0 until legs.length()).map {
        legs.getJSONObject(it).optDouble("distance", Double.NaN)
    }
    val legSec = (0 until legs.length()).map {
        legs.getJSONObject(it).optDouble("duration", Double.NaN)
    }
    if (legMeters.any { !it.isFinite() || it < 0.0 } ||
        legSec.any { !it.isFinite() || it < 0.0 }
    ) {
        android.util.Log.e("RouteDebug", "Rejected route with invalid leg metrics")
        return@withContext null
    }
    val stepObjs = ArrayList<Pair<Int, JSONObject>>()
    for (lg in 0 until legs.length()) {
        val arr = legs.getJSONObject(lg).getJSONArray("steps")
        for (k in 0 until arr.length()) stepObjs.add(lg to arr.getJSONObject(k))
    }
    if (stepObjs.isEmpty()) return@withContext null

    // 各ステップの交差点(信号・トンネル情報)
    // Intersection records are supplemental; skip a malformed location rather than
    // discarding an otherwise valid driving route.
    val ixs: List<List<Ix?>> = List(stepObjs.size) { i ->
        val arr = stepObjs[i].second.optJSONArray("intersections")
        if (arr == null) {
            emptyList()
        } else {
            buildList {
                for (k in 0 until arr.length()) {
                    val o = arr.optJSONObject(k)
                    if (o == null) {
                        add(null)
                        continue
                    }
                    val location = o.optJSONArray("location")
                    if (location == null || location.length() < 2) {
                        add(null)
                        continue
                    }
                    val lon = location.optDouble(0, Double.NaN)
                    val lat = location.optDouble(1, Double.NaN)
                    if (!isValidGeographicCoordinate(lat, lon)) {
                        add(null)
                        continue
                    }
                    val cl = o.optJSONArray("classes")
                    val roadClass = o.optJSONObject("mapbox_streets_v8")
                        ?.optString("class")
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() && it != "null" }
                    val restStop = o.optJSONObject("rest_stop")
                    val restStopType = restStop?.optString("type")
                        ?.trim()
                        ?.takeIf { it == "rest_area" || it == "service_area" }
                    val restStopName = restStop?.optString("name")
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() && it != "null" }
                        .orEmpty()
                    var tun = false
                    var mot = false
                    if (cl != null) for (classIndex in 0 until cl.length()) {
                        val roadClassTag = cl.optString(classIndex)
                        if (roadClassTag == "tunnel") tun = true
                        if (roadClassTag == "motorway") mot = true
                    }
                    // 「角」として数えるのは、進入・退出方向以外に進入可能な枝道がある交差点だけ。
                    // access制限で進入不可の枝道(entry=false)はカウントしない。
                    val entry = o.optJSONArray("entry")
                    val inIndex = o.optInt("in", -1)
                    val outIndex = o.optInt("out", -1)
                    val hasCrossRoad = entry != null && (0 until entry.length()).any { roadIndex ->
                        entry.optBoolean(roadIndex, false) && roadIndex != inIndex && roadIndex != outIndex
                    }
                    // Mapbox Directions の intersection.lanes は道路上の左→右順。
                    // valid はルートを進めるレーン、active は特に推奨されるレーンを示す。
                    val laneArray = o.optJSONArray("lanes")
                    val laneGuidance = if (laneArray == null) emptyList() else buildList {
                        for (laneIndex in 0 until laneArray.length()) {
                            val lane = laneArray.optJSONObject(laneIndex) ?: continue
                            val indications = lane.optJSONArray("indications")?.let { indicationsArray ->
                                List(indicationsArray.length()) {
                                    indicationsArray.optString(it).trim()
                                }.filter { it.isNotBlank() && it != "none" }
                            }.orEmpty()
                            val active = if (lane.has("active") && !lane.isNull("active")) {
                                lane.optBoolean("active")
                            } else null
                            val validIndication = lane.optString("valid_indication")
                                .trim()
                                .takeIf { it.isNotBlank() }
                            add(
                                RouteLane(
                                    indications = indications,
                                    valid = lane.optBoolean("valid", false),
                                    active = active,
                                    validIndication = validIndication
                                )
                            )
                        }
                    }
                    val bearingsArray = o.optJSONArray("bearings")
                    val bearingValues = bearingsArray?.let { array ->
                        List(array.length()) { index -> array.optInt(index, -1) }
                    }.orEmpty()
                    val entryValues = entry?.let { array ->
                        List(array.length()) { index ->
                            if (array.isNull(index)) null else array.optBoolean(index)
                        }
                    }.orEmpty()
                    val junctionArms = buildRouteJunctionArms(
                        bearingValues, entryValues, inIndex, outIndex
                    )
                    val armCount = bearingsArray?.length() ?: 0
                    add(
                        Ix(
                            Point.fromLngLat(lon, lat),
                            o.optBoolean("traffic_signal", false),
                            tun,
                            laneGuidance.size,
                            mot,
                            hasCrossRoad,
                            armCount,
                            laneGuidance,
                            roadClass,
                            restStopType,
                            restStopName,
                            junctionArms
                        )
                    )
                }
            }
        }
    }

    val cum = ArrayList<Double>(pts.size)
    var acc = 0.0
    cum.add(0.0)
    for (k in 1 until pts.size) { acc += dm(pts[k - 1], pts[k]); cum.add(acc) }

    // 自動車用ルートに通行不能と返されたステップが混在する場合は案内に使わない。
    if (stepObjs.any { it.second.optString("mode") == "unaccessible" }) {
        android.util.Log.e("RouteDebug", "Rejected route containing an unaccessible driving step")
        return@withContext null
    }

    val steps = List(stepObjs.size) { i ->
        val so = stepObjs[i].second
        val m = so.getJSONObject("maneuver")
        val location = m.getJSONArray("location")
        require(location.length() >= 2 &&
            isValidGeographicCoordinate(
                location.optDouble(1, Double.NaN),
                location.optDouble(0, Double.NaN)
            )
        ) { "Invalid maneuver coordinate at step $i" }
        val maneuverPoint = Point.fromLngLat(location.getDouble(0), location.getDouble(1))
        val maneuverPointIndex = pointIndex.nearest(maneuverPoint) ?: return@withContext null
        val prevAll = if (i > 0) ixs[i - 1].drop(1).filterNotNull() else emptyList()
        val prevCorners = prevAll.filter { it.hasCrossRoad }
        val turnIntersection = ixs[i].firstOrNull()
        val turnSig = turnIntersection?.signal == true
        // MapboxのStep.intersections先頭はそのStepの開始交差点(直前のマヌーバ地点)。
        // 欠損している場合は前Stepの末尾の有効な交差点だけを補助参照する。
        val previousTurnIntersection = ixs.getOrNull(i - 1)?.lastOrNull { it != null }
        val turnLaneGuidance = turnIntersection?.laneGuidance.orEmpty()
            .ifEmpty { previousTurnIntersection?.laneGuidance.orEmpty() }
        val leg = stepObjs[i].first
        val viaName = vias.getOrNull(leg)?.second ?: ""
        Step(
            if (leg < vias.size && m.optString("type") == "arrive") "${viaName}に到着しました".let { if (viaName.isEmpty()) "経由地に到着しました" else it } else m.getString("instruction"),
            maneuverPoint,
            m.optString("type"), m.optString("modifier"),
            prevAll.count { it.signal } + (if (turnSig) 1 else 0), prevCorners.size + 1, turnSig,
            turnIntersection?.lanes ?: previousTurnIntersection?.lanes ?: 0,
            // Mapbox Streets v8 は交差点からルートが進む道路のクラスを返す。
            // これを優先し、出口後の一般道へ前ステップの motorway 判定が漏れるのを防ぐ。
            // 旧形式の classes しかない応答では、当該Step内の情報に限って補完する。
            run {
                val stepType = m.optString("type")
                val roadClass = turnIntersection?.roadClass
                    ?.lowercase(java.util.Locale.ROOT)
                val isRamp = stepType == "on ramp" || stepType == "off ramp" ||
                    roadClass == "motorway_link"
                val isHighway = when {
                    isRamp -> true
                    roadClass != null -> roadClass == "motorway"
                    else -> ixs[i].any { it?.motorway == true }
                }
                isHighway
            },
            leg = leg,
            label = so.optString("destinations").ifEmpty { so.optString("name") },
            exits = so.optString("exits"),
            along = cum[maneuverPointIndex],
            interAlongs = prevCorners.mapNotNull { mark ->
                pointIndex.nearest(mark.loc)?.let { cum[it] }
            },
            signalAlongs = prevAll.filter { it.signal }.mapNotNull { mark ->
                pointIndex.nearest(mark.loc)?.let { cum[it] }
            },
            cornerAlongs = prevCorners.mapNotNull { mark ->
                pointIndex.nearest(mark.loc)?.let { cum[it] }
            },
            laneGuidance = turnLaneGuidance,
            intersectionArmCount = turnIntersection?.armCount ?: previousTurnIntersection?.armCount ?: 0,
            junctionArms = turnIntersection?.junctionArms.orEmpty()
                .ifEmpty { previousTurnIntersection?.junctionArms.orEmpty() },
            motorwayLink = m.optString("type") == "on ramp" ||
                m.optString("type") == "off ramp" ||
                turnIntersection?.roadClass?.equals("motorway_link", ignoreCase = true) == true
        )
    }

    // トンネル区間 (ルート座標のインデックス範囲)
    val tunnels = ArrayList<IntRange>()
    var start = -1
    for (list in ixs) for (x in list) {
        if (x == null) continue
        val idx = pointIndex.nearest(x.loc) ?: continue
        if (x.tunnel && start < 0) start = idx
        else if (!x.tunnel && start >= 0) { if (idx > start) tunnels.add(start..idx); start = -1 }
    }
    if (start >= 0) tunnels.add(start..pts.lastIndex)

    val routeRestStops = ixs.asSequence()
        .flatten()
        .filterNotNull()
        .mapNotNull { intersection ->
            val sourceType = intersection.restStopType ?: return@mapNotNull null
            // Project onto the route segment, not just the nearest geometry vertex.
            // This keeps rest-stop progress accurate on long/curved geometry segments.
            val alongMeters = routeProgressForPoint(pts, cum, intersection.loc)
                ?: return@mapNotNull null
            // A confirmed Mapbox rest_stop with a type and route position remains
            // useful even when its optional name is absent.
            val stopName = normalizeMapboxRestStopName(intersection.restStopName)
            RouteRestStop(
                name = stopName,
                sourceType = sourceType,
                location = intersection.loc,
                alongMeters = alongMeters
            )
        }
        // A stop can be repeated in adjacent steps at the same intersection.
        .groupBy {
            "${it.sourceType}:${(it.location.longitude() * 100_000.0).toLong()}:${(it.location.latitude() * 100_000.0).toLong()}"
        }
        // The same stop may appear in adjacent steps; keep the most informative name.
        .values
        .mapNotNull { records -> records.maxByOrNull { it.name.length } }
        .sortedBy { it.alongMeters }
        .toList()

    Route(pts, r.getDouble("duration"), r.getDouble("distance"), steps, name, tunnels, cum,
        vias, legMeters, legSec, restStops = routeRestStops)
    }
}

/** 進行方向(bearing)を渡すと、今走っている道と同じ向きの道を優先して探す。失敗したら向きなしでやり直す */
suspend fun fetchRoute(
    from: Point, to: Point, name: String, token: String, bearing: Double? = null,
    vias: List<Pair<Point, String>> = emptyList(), exclude: String? = null
): Route? {
    if (token.isBlank() ||
        !isValidGeographicCoordinate(from.latitude(), from.longitude()) ||
        !isValidGeographicCoordinate(to.latitude(), to.longitude()) ||
        vias.any { !isValidGeographicCoordinate(it.first.latitude(), it.first.longitude()) }
    ) return null
    val validBearing = bearing?.takeIf { it.isFinite() }
    if (validBearing != null) {
        val b = (((validBearing % 360) + 360) % 360).toInt()
        val r = runSuspendCatching { fetchRouteRaw(from, to, name, token, "&bearings=$b,50;", vias, exclude) }.getOrNull()
        if (r != null) return r
    }
    return fetchRouteRaw(from, to, name, token, "", vias, exclude)
}


/** 選択した入口ICから、元ルートの同じ進行方向の区間へ接続する。 */
fun routePointAtProgress(route: Route, progressMeters: Double): Pair<Point, Int>? {
    if (route.pts.size < 2 || !progressMeters.isFinite() || progressMeters < 0.0 ||
        route.pts.any { !isValidGeographicCoordinate(it.latitude(), it.longitude()) }
    ) return null
    val cumulative = if (
        isValidRouteCumulativeDistances(route.cum, route.pts.size)
    ) route.cum else buildList {
        add(0.0)
        for (i in 1 until route.pts.size) add(last() + dm(route.pts[i - 1], route.pts[i]))
    }
    val routeEnd = cumulative.lastOrNull()?.takeIf { it.isFinite() } ?: return null
    // Never clamp an out-of-route IC/exit position to the destination point.
    if (progressMeters > routeEnd + 0.5) return null
    val progress = progressMeters.coerceIn(0.0, routeEnd)
    val segment = (0 until route.pts.lastIndex).firstOrNull { cumulative[it + 1] >= progress }
        ?: route.pts.lastIndex - 1
    val span = cumulative[segment + 1] - cumulative[segment]
    val fraction = if (span > 0.0) ((progress - cumulative[segment]) / span).coerceIn(0.0, 1.0) else 0.0
    val a = route.pts[segment]
    val b = route.pts[segment + 1]
    return Point.fromLngLat(
        a.longitude() + (b.longitude() - a.longitude()) * fraction,
        a.latitude() + (b.latitude() - a.latitude()) * fraction
    ) to segment
}

private fun routeProgressForPoint(route: Route, point: Point): Double? {
    if (route.pts.size < 2 ||
        !isValidGeographicCoordinate(point.latitude(), point.longitude()) ||
        route.pts.any { !isValidGeographicCoordinate(it.latitude(), it.longitude()) }
    ) return null
    val cumulative = if (
        isValidRouteCumulativeDistances(route.cum, route.pts.size) &&
        route.pts.all { isValidGeographicCoordinate(it.latitude(), it.longitude()) }
    ) route.cum else buildList {
        add(0.0)
        for (i in 1 until route.pts.size) add(last() + dm(route.pts[i - 1], route.pts[i]))
    }
    return routeProgressForPoint(route.pts, cumulative, point)
}

/** Project a coordinate onto the nearest route segment and return exact along-route progress. */
private fun routeProgressForPoint(
    points: List<Point>,
    cumulative: List<Double>,
    point: Point
): Double? {
    if (points.size < 2 ||
        !isValidRouteCumulativeDistances(cumulative, points.size) ||
        !isValidGeographicCoordinate(point.latitude(), point.longitude()) ||
        points.any { !isValidGeographicCoordinate(it.latitude(), it.longitude()) }
    ) return null
    var bestDistance = Double.POSITIVE_INFINITY
    var bestProgress: Double? = null
    for (i in 0 until points.lastIndex) {
        val a = points[i]
        val b = points[i + 1]
        val progressSpan = cumulative[i + 1] - cumulative[i]
        if (!progressSpan.isFinite() || progressSpan < 0.0) continue
        val meanLat = Math.toRadians((a.latitude() + b.latitude() + point.latitude()) / 3.0)
        val mx = 111320.0 * kotlin.math.cos(meanLat)
        val my = 110540.0
        val bx = (b.longitude() - a.longitude()) * mx
        val by = (b.latitude() - a.latitude()) * my
        val px = (point.longitude() - a.longitude()) * mx
        val py = (point.latitude() - a.latitude()) * my
        val len2 = bx * bx + by * by
        if (len2 < 0.01) continue
        val t = ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
        val dx = px - t * bx
        val dy = py - t * by
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        if (distance < bestDistance) {
            bestDistance = distance
            bestProgress = cumulative[i] + progressSpan * t
        }
    }
    return bestProgress?.takeIf { bestDistance <= 300.0 }
}

/**
 * 入口ICまでは一般道で接続し、入口IC以降は選択元ルートの形状を維持する。
 * 入口ICから目的地を再検索しないことで、反対方向の車線や別ICへの迂回を防ぐ。
 */
suspend fun fetchRouteViaEntranceIc(
    from: Point,
    entrance: Point,
    baseRoute: Route,
    entranceProgressMeters: Double,
    entranceName: String,
    token: String,
    remainingVias: List<Pair<Point, String>> = emptyList()
): Route? {
    // Reject malformed route or facility inputs before deriving ramp positions.
    if (!isValidGeographicCoordinate(from.latitude(), from.longitude()) ||
        !isValidGeographicCoordinate(entrance.latitude(), entrance.longitude()) ||
        token.isBlank() || entranceName.isBlank() ||
        baseRoute.pts.size < 2 ||
        baseRoute.pts.any { !isValidGeographicCoordinate(it.latitude(), it.longitude()) } ||
        !baseRoute.meters.isFinite() || baseRoute.meters <= 0.0 ||
        !baseRoute.sec.isFinite() || baseRoute.sec < 0.0 ||
        !entranceProgressMeters.isFinite() || entranceProgressMeters < 0.0 ||
        remainingVias.any { !isValidGeographicCoordinate(it.first.latitude(), it.first.longitude()) }
    ) return null
    val cumulative = if (isValidRouteCumulativeDistances(baseRoute.cum, baseRoute.pts.size)) {
        baseRoute.cum
    } else {
        buildList {
            add(0.0)
            for (i in 1 until baseRoute.pts.size) add(last() + dm(baseRoute.pts[i - 1], baseRoute.pts[i]))
        }
    }
    val routeEnd = cumulative.lastOrNull()?.takeIf { it.isFinite() } ?: return null
    if (entranceProgressMeters > routeEnd + 0.5) return null

    // IC施設の代表座標ではなく、選択方向の元ルート上にある「入口ランプ」開始点へ接続する。
    // 施設代表点を目的地にすると、反対側車線や次のICで折り返す経路になり得る。
    val facilityProgress = entranceProgressMeters
    val rampStep = baseRoute.steps
        .filter {
            it.type == "on ramp" && it.along.isFinite() &&
                it.along in 0.0..routeEnd && it.along <= facilityProgress + 100.0
        }
        .filter { facilityProgress - it.along <= 5000.0 }
        .minByOrNull { kotlin.math.abs(facilityProgress - it.along) }
        ?: run {
            android.util.Log.e("RouteDebug", "No matching on-ramp maneuver found near selected entrance IC")
            return null
        }
    val progress = rampStep.along
    val routeStart = routePointAtProgress(baseRoute, progress) ?: return null
    val entrancePoint = routeStart.first
    // ランプ開始点へ一般道だけで直接接続。選択ICの先のICを経由する経路は採用しない。
    val roadLeg = fetchRoute(from, entrancePoint, "入口IC", token, vias = emptyList(), exclude = "motorway")
        ?: return null
    if (roadLeg.pts.size < 2 || dm(roadLeg.pts.last(), entrancePoint) > 120.0) {
        android.util.Log.e("RouteDebug", "Approach route did not reach the selected entrance ramp")
        return null
    }

    val segment = routeStart.second
    val suffixPoints = listOf(entrancePoint) + baseRoute.pts.drop(segment + 1)
    if (suffixPoints.size < 2) return null
    val suffixCum = listOf(0.0) + cumulative.drop(segment + 1).map { (it - progress).coerceAtLeast(0.0) }
    val suffixMeters = suffixCum.lastOrNull() ?: 0.0
    if (suffixMeters <= 1.0) return null
    val suffixSec = if (baseRoute.meters > 0.0) baseRoute.sec * suffixMeters / baseRoute.meters else 0.0

    val mappedViaProgresses = remainingVias.map { (point, _) ->
        routeProgressForPoint(baseRoute, point)
            ?.takeIf { it > progress + 20.0 && it < cumulative.last() - 20.0 }
            ?: return null
    }
    val viaProgresses = mappedViaProgresses.sorted()
    val legBoundaries = listOf(progress) + viaProgresses + listOf(cumulative.last())
    val highwayLegMeters = legBoundaries.zipWithNext().map { (a, b) -> (b - a).coerceAtLeast(0.0) }
    val secondsPerMeter = if (baseRoute.meters > 0.0) baseRoute.sec / baseRoute.meters else 0.0
    val highwayLegSeconds = highwayLegMeters.map { it * secondsPerMeter }

    val connectorMeters = dm(roadLeg.pts.last(), entrancePoint)
    val connectorSeconds = if (baseRoute.meters > 0.0) baseRoute.sec * connectorMeters / baseRoute.meters else 0.0
    val routeOffsetMeters = roadLeg.meters + connectorMeters
    val indexOffset = roadLeg.pts.lastIndex + 1
    val suffixSteps = baseRoute.steps.filter { it.along >= progress - 1.0 }.map { step ->
        val shiftedIntersections = step.interAlongs.filter { it >= progress }.map { it - progress + routeOffsetMeters }
        val shiftedSignals = step.signalAlongs.filter { it >= progress }.map { it - progress + routeOffsetMeters }
        val shiftedCorners = step.cornerAlongs.filter { it >= progress }.map { it - progress + routeOffsetMeters }
        step.copy(
            along = (step.along - progress).coerceAtLeast(0.0) + routeOffsetMeters,
            leg = 1 + viaProgresses.count { it <= step.along },
            interAlongs = shiftedIntersections,
            signalAlongs = shiftedSignals,
            cornerAlongs = shiftedCorners
        )
    }
    val steps = roadLeg.steps + suffixSteps
    val tunnels = roadLeg.tunnels + baseRoute.tunnels.mapNotNull { range ->
        if (range.last < segment) null
        else (maxOf(0, range.first - segment) + indexOffset)..(range.last - segment + indexOffset)
    }
    // 入口施設座標から元ルート上の正しい進行方向へ接続する点も、経路形状に含める。
    val combinedPoints = roadLeg.pts + suffixPoints
    val combinedCum = roadLeg.cum + listOf(routeOffsetMeters) +
        suffixCum.drop(1).map { routeOffsetMeters + it }
    val vias = listOf(entrancePoint to entranceName) + remainingVias.filterIndexed { index, _ -> index < viaProgresses.size }

    return Route(
        pts = combinedPoints,
        sec = roadLeg.sec + connectorSeconds + suffixSec,
        meters = routeOffsetMeters + suffixMeters,
        steps = steps,
        dest = baseRoute.dest,
        tunnels = tunnels,
        cum = combinedCum,
        vias = vias,
        legMeters = roadLeg.legMeters + highwayLegMeters,
        legSec = roadLeg.legSec + highwayLegSeconds,
        kind = "推奨"
    )
}

/** 推奨ルートと、高速を使わない一般道ルートの両方を取る(目的地検索後の候補用) */
suspend fun fetchRouteOptions(
    from: Point, to: Point, name: String, token: String,
    vias: List<Pair<Point, String>> = emptyList()
): List<Route> {
    val rec = runSuspendCatching { fetchRoute(from, to, name, token, vias = vias) }.getOrNull()
    val gen = runSuspendCatching { fetchRoute(from, to, name, token, vias = vias, exclude = "motorway") }.getOrNull()
    val out = ArrayList<Route>()
    if (rec != null) out.add(rec.copy(kind = "推奨"))
    if (gen != null && (rec == null || gen.meters != rec.meters)) out.add(gen.copy(kind = "一般道"))
    return out
}

/**
 * Route-matched, source-verified highway entrance names.
 * Coordinates identify the entrance ramps, not the town/IC center.
 * Extend from licensed/official facility data; never infer from town names.
 */
/**
 * National highway junction dataset lookup.
 * The current source data is built from MLIT National Land Numerical Information
 * N06 (highway network junction points). A route match is accepted only when
 * the route passes close to the junction and approaches it before entering
 * motorway-classified steps. No city-name or instruction-text guessing.
 */
private data class KnownHighwayEntrance(val name: String, val point: Point, val type: String)
@Volatile
private var cachedHighwayEntrances: List<KnownHighwayEntrance>? = null

private fun loadVerifiedHighwayEntrances(context: android.content.Context): List<KnownHighwayEntrance> {
    cachedHighwayEntrances?.let { return it }
    return synchronized(KnownHighwayEntrance::class.java) {
        cachedHighwayEntrances?.let { return@synchronized it }
        val loaded = runCatching {
            val root = org.json.JSONObject(context.assets.open("highway_joints.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
            val array = root.getJSONArray("entries")
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    val name = item.getString("name").trim()
                    val type = item.optString("type", "IC")
                    val lon = item.getDouble("lon")
                    val lat = item.getDouble("lat")
                    if (type in setOf("IC", "SMART_IC") && name.isNotBlank() && lon.isFinite() && lat.isFinite() && lon in -180.0..180.0 && lat in -90.0..90.0) {
                        add(KnownHighwayEntrance(name, Point.fromLngLat(lon, lat), type))
                    }
                }
            }
        }.getOrDefault(emptyList())
        // アセット読み込み失敗や一時的な空データを空キャッシュとして固定しない。
        if (loaded.isNotEmpty()) cachedHighwayEntrances = loaded
        loaded
    }
}

/**
 * Read the nationwide, current-status MLIT N06 IC point asset generated by
 * tools/import_n06_highway_joints.py during the release build.
 * No regional seed/fallback is allowed: a missing asset means "unknown".
 */
fun findVerifiedEntranceIc(context: android.content.Context, route: Route): String? {
    if (route.pts.size < 2) return null
    val entrances = loadVerifiedHighwayEntrances(context)
    if (entrances.isEmpty()) return null
    val minLon = route.pts.minOf { it.longitude() } - 0.04
    val maxLon = route.pts.maxOf { it.longitude() } + 0.04
    val minLat = route.pts.minOf { it.latitude() } - 0.04
    val maxLat = route.pts.maxOf { it.latitude() } + 0.04
    val routeEntrances = entrances.filter { entrance ->
        entrance.point.longitude() in minLon..maxLon && entrance.point.latitude() in minLat..maxLat
    }
    if (routeEntrances.isEmpty()) return null

    val firstMotorwayStep = route.steps.firstOrNull {
        it.highway || it.type == "on ramp" || it.type == "off ramp"
    } ?: return null
    val motorwayStart = firstMotorwayStep.along
    val candidates = routeEntrances.mapNotNull { entrance ->
        var bestDistance = Double.POSITIVE_INFINITY
        var bestProgress = 0.0
        var travelled = 0.0
        for (i in 0 until route.pts.lastIndex) {
            val a = route.pts[i]
            val b = route.pts[i + 1]
            val segmentLength = dm(a, b)
            val dA = dm(a, entrance.point)
            val dB = dm(b, entrance.point)
            val t = if (dA + dB == 0.0) 0.0 else
                ((dA - dB + segmentLength) / (2.0 * segmentLength.coerceAtLeast(0.001))).coerceIn(0.0, 1.0)
            val projected = Point.fromLngLat(
                a.longitude() + (b.longitude() - a.longitude()) * t,
                a.latitude() + (b.latitude() - a.latitude()) * t
            )
            val distance = dm(projected, entrance.point)
            if (distance < bestDistance) {
                bestDistance = distance
                bestProgress = travelled + segmentLength * t
            }
            travelled += segmentLength
        }
        val gap = motorwayStart - bestProgress
        // N06の接合部座標はIC入口ランプの道路線形そのものとは限らないため、
        // 本線への接続位置のずれを考慮しつつ、進入直前の範囲に限定する。
        // N06の接合部点と実際の入口ランプは数百m以上ずれることがある。
        // ルート上の進入地点に近い候補を、距離と進行位置の両方で評価する。
        if (bestDistance <= 1500.0 && gap in -2000.0..12000.0) {
            Triple(entrance.name, bestDistance, gap)
        } else null
    }
    return candidates.minWithOrNull(
        compareBy<Triple<String, Double, Double>> { kotlin.math.abs(it.third) }
            .thenBy { it.second }
    )?.first
}

/** 曲がる地点の近くにある目印(ガソリンスタンド・コンビニなど)の名前と位置 */
suspend fun nearbyLandmark(p: Point, token: String): Pair<String, Point>? {
    if (!isValidGeographicCoordinate(p.latitude(), p.longitude()) || token.isBlank()) return null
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
            val lat = c.optDouble(1, Double.NaN)
        val lon = c.optDouble(0, Double.NaN)
        if (!isValidGeographicCoordinate(lat, lon)) continue
        val pt = Point.fromLngLat(lon, lat)
        val d = dm(pt, p)
        if (d < bd) { bd = d; best = f.optString("text"); bestPt = pt }
    }
    val name = best?.takeIf { it.isNotBlank() } ?: return null
    return name to (bestPt ?: p)
}

/** 現在地の道路名を取得する。道路名が得られない場合は null。 */
suspend fun reverseGeocodeRoadName(p: Point, token: String): String? {
    if (!isValidGeographicCoordinate(p.latitude(), p.longitude()) || token.isBlank()) return null
    val j = JSONObject(get("https://api.mapbox.com/geocoding/v5/mapbox.places/" +
        "${p.longitude()},${p.latitude()}.json?types=address&language=ja&limit=1&access_token=$token"))
    val f = j.optJSONArray("features")?.optJSONObject(0) ?: return null
    return f.optString("text").takeIf { it.isNotBlank() }
}

/** 現在地の緯度経度から、都道府県＋市区町村を優先して取得する。 */
suspend fun reverseGeocode(p: Point, token: String): String? {
    if (!isValidGeographicCoordinate(p.latitude(), p.longitude()) || token.isBlank()) return null
    val j = JSONObject(get("https://api.mapbox.com/geocoding/v5/mapbox.places/" +
        "${p.longitude()},${p.latitude()}.json?language=ja&limit=1&access_token=$token"))
    val f = j.optJSONArray("features")?.optJSONObject(0) ?: return null
    val context = f.optJSONArray("context")
    var region: String? = null
    var municipality: String? = null
    if (context != null) {
        for (i in 0 until context.length()) {
            val item = context.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val name = item.optString("text").takeIf { it.isNotBlank() } ?: continue
            when {
                id.startsWith("region.") -> region = name
                id.startsWith("place.") -> municipality = name
                id.startsWith("locality.") && municipality == null -> municipality = name
                id.startsWith("district.") && municipality == null -> municipality = name
            }
        }
    }
    if (!municipality.isNullOrBlank()) {
        return listOfNotNull(region, municipality).joinToString(" ").ifBlank { municipality }
    }
    return f.optString("place_name").takeIf { it.isNotBlank() }
}
