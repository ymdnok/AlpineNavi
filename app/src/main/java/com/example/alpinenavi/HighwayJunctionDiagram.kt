package com.example.alpinenavi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal data class HighwayJunctionWay(
    val id: Long,
    val nodeIds: List<Long>,
    val points: List<Pair<Double, Double>>,
    val tags: Map<String, String>
)

internal data class HighwayJunctionArmGeometry(
    val points: List<Pair<Double, Double>>,
    val bearingDegrees: Double,
    val isApproach: Boolean,
    val isSelected: Boolean,
    val destination: String,
    val roadReference: String,
    val highwayClass: String
)

internal data class HighwayJunctionIllustration(
    val center: Pair<Double, Double>,
    val approachBearing: Double,
    val selectedBearing: Double,
    val arms: List<HighwayJunctionArmGeometry>
)

/**
 * Loads actual road/ramp geometry around the route junction. The Mapbox route
 * provides only the incoming/outgoing direction; the illustrated roads and
 * destination labels are built from OSM highway geometry and tags.
 */
internal object HighwayJunctionIllustrationProvider {
    private data class CacheEntry(
        val createdAtMs: Long,
        val illustration: HighwayJunctionIllustration?
    )

    private const val CACHE_TTL_MS = 8 * 60 * 1000L
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    suspend fun load(
        center: com.mapbox.geojson.Point,
        approachBearing: Double,
        selectedBearing: Double
    ): HighwayJunctionIllustration? = withContext(Dispatchers.IO) {
        val lat = center.latitude()
        val lon = center.longitude()
        if (!isValidGeographicCoordinate(lat, lon) ||
            !approachBearing.isFinite() || !selectedBearing.isFinite() ||
            approachBearing !in 0.0..360.0 || selectedBearing !in 0.0..360.0
        ) return@withContext null

        val key = listOf(
            (lat * 10000.0).toInt(),
            (lon * 10000.0).toInt(),
            (approachBearing / 10.0).toInt(),
            (selectedBearing / 10.0).toInt()
        ).joinToString(":")
        val now = System.currentTimeMillis()
        cache[key]?.takeIf { now - it.createdAtMs < CACHE_TTL_MS }?.let {
            return@withContext it.illustration
        }

        val query = "[out:json][timeout:18];" +
            "way(around:260," + lat + "," + lon + ")" +
            "[\"highway\"~\"^(motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link)$\"];" +
            "out body geom;"

        var found: HighwayJunctionIllustration? = null
        var lastError: Exception? = null
        for (endpoint in listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter"
        )) {
            currentCoroutineContext().ensureActive()
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 4_000
                    readTimeout = 14_000
                    doOutput = true
                    setRequestProperty("User-Agent", "AlpineNavi/0.1 highway-junction-illustration")
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                }
                val body = "data=" + URLEncoder.encode(query, "UTF-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw IllegalStateException("Overpass HTTP " + code)
                val ways = parseWays(JSONObject(response))
                found = buildHighwayJunctionIllustration(
                    centerLat = lat,
                    centerLon = lon,
                    approachBearing = approachBearing,
                    selectedBearing = selectedBearing,
                    ways = ways
                )
                break
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                lastError = error
            } finally {
                connection?.disconnect()
            }
        }

        if (found == null && lastError != null) {
            android.util.Log.w("HighwayJunction", "Could not load OSM junction geometry", lastError)
        }
        cache[key] = CacheEntry(now, found)
        if (cache.size > 300) {
            val cutoff = now - CACHE_TTL_MS
            cache.entries.removeIf { it.value.createdAtMs < cutoff }
        }
        found
    }

    private fun parseWays(response: JSONObject): List<HighwayJunctionWay> {
        val elements = response.optJSONArray("elements") ?: return emptyList()
        return buildList {
            for (index in 0 until elements.length()) {
                val element = elements.optJSONObject(index) ?: continue
                if (element.optString("type") != "way") continue
                val id = element.optLong("id", -1L)
                if (id < 0L) continue
                val tagObject = element.optJSONObject("tags") ?: continue
                val highway = tagObject.optString("highway")
                if (highway !in setOf(
                        "motorway", "motorway_link", "trunk", "trunk_link",
                        "primary", "primary_link", "secondary", "secondary_link"
                    )
                ) continue
                if (tagObject.optString("access") in setOf("no", "private") ||
                    tagObject.optString("motor_vehicle") in setOf("no", "private") ||
                    tagObject.optString("motorcar") in setOf("no", "private") ||
                    tagObject.optString("disused") == "yes" ||
                    tagObject.optString("abandoned") == "yes"
                ) continue

                val nodeArray = element.optJSONArray("nodes") ?: continue
                val geometry = element.optJSONArray("geometry") ?: continue
                if (nodeArray.length() < 2 || nodeArray.length() != geometry.length()) continue
                val nodes = List(nodeArray.length()) { nodeArray.optLong(it, -1L) }
                if (nodes.any { it < 0L }) continue

                val points = mutableListOf<Pair<Double, Double>>()
                var geometryValid = true
                for (pointIndex in 0 until geometry.length()) {
                    val point = geometry.optJSONObject(pointIndex)
                    val pointLat = point?.optDouble("lat", Double.NaN) ?: Double.NaN
                    val pointLon = point?.optDouble("lon", Double.NaN) ?: Double.NaN
                    if (!isValidGeographicCoordinate(pointLat, pointLon)) {
                        geometryValid = false
                        break
                    }
                    points += pointLat to pointLon
                }
                if (!geometryValid || points.size != nodes.size) continue

                val tags = buildMap {
                    val iterator = tagObject.keys()
                    while (iterator.hasNext()) {
                        val tag = iterator.next()
                        put(tag, tagObject.optString(tag))
                    }
                }
                add(HighwayJunctionWay(id, nodes, points, tags))
            }
        }
    }
}

/**
 * Joins actual OSM road ways at a shared junction node and matches the approach
 * and chosen branch by route bearings. It deliberately refuses to invent branches
 * when the road network topology cannot be matched unambiguously.
 */
internal fun buildHighwayJunctionIllustration(
    centerLat: Double,
    centerLon: Double,
    approachBearing: Double,
    selectedBearing: Double,
    ways: List<HighwayJunctionWay>
): HighwayJunctionIllustration? {
    if (!isValidGeographicCoordinate(centerLat, centerLon) ||
        !approachBearing.isFinite() || !selectedBearing.isFinite()
    ) return null

    data class NodeUse(val way: HighwayJunctionWay, val index: Int)
    val usesByNode = LinkedHashMap<Long, MutableList<NodeUse>>()
    ways.forEach { way ->
        if (way.nodeIds.size != way.points.size) return@forEach
        way.nodeIds.forEachIndexed { index, nodeId ->
            usesByNode.getOrPut(nodeId) { mutableListOf() }.add(NodeUse(way, index))
        }
    }

    val nearestJunction = usesByNode.entries
        .asSequence()
        .filter { (_, uses) -> uses.map { it.way.id }.distinct().size >= 3 }
        .mapNotNull { (nodeId, uses) ->
            val point = uses.firstOrNull()?.let { it.way.points.getOrNull(it.index) } ?: return@mapNotNull null
            val distance = highwayJunctionDistanceMeters(centerLat, centerLon, point.first, point.second)
            if (distance <= 120.0) Triple(nodeId, point, distance) else null
        }
        .minByOrNull { it.third }
        ?: return null

    val nodeUses = usesByNode[nearestJunction.first].orEmpty()
    val arms = mutableListOf<HighwayJunctionArmGeometry>()

    fun addArm(use: NodeUse, direction: Int) {
        val way = use.way
        val pointIndices = if (direction < 0) {
            (use.index - 1 downTo 0).asSequence()
        } else {
            (use.index + 1 until way.points.size).asSequence()
        }
        val path = mutableListOf(nearestJunction.second)
        var length = 0.0
        for (pointIndex in pointIndices) {
            val next = way.points[pointIndex]
            val previous = path.last()
            length += highwayJunctionDistanceMeters(previous.first, previous.second, next.first, next.second)
            path.add(next)
            if (length >= 240.0) break
        }
        if (length < 28.0 || path.size < 2) return

        val bearing = highwayJunctionBearing(
            nearestJunction.second.first,
            nearestJunction.second.second,
            path[1].first,
            path[1].second
        )
        val directionKey = if (direction < 0) "backward" else "forward"
        val destination = way.tags["destination:" + directionKey]
            ?: way.tags["destination"]
            ?: way.tags["name"]
            ?: ""
        val roadReference = way.tags["destination:ref:" + directionKey]
            ?: way.tags["destination:ref"]
            ?: way.tags["ref"]
            ?: ""
        arms.add(
            HighwayJunctionArmGeometry(
                points = path,
                bearingDegrees = bearing,
                isApproach = highwayJunctionAngleDifference(bearing, approachBearing) <= 45.0,
                isSelected = highwayJunctionAngleDifference(bearing, selectedBearing) <= 45.0,
                destination = destination.split(';').firstOrNull()?.trim().orEmpty(),
                roadReference = roadReference.split(';').firstOrNull()?.trim().orEmpty(),
                highwayClass = way.tags["highway"].orEmpty()
            )
        )
    }

    nodeUses.distinctBy { it.way.id }.forEach { use ->
        if (use.index > 0) addArm(use, -1)
        if (use.index < use.way.points.lastIndex) addArm(use, 1)
    }

    val uniqueArms = arms
        .sortedByDescending { it.points.size }
        .fold(mutableListOf<HighwayJunctionArmGeometry>()) { result, arm ->
            if (result.none { highwayJunctionAngleDifference(it.bearingDegrees, arm.bearingDegrees) < 12.0 }) {
                result.add(arm)
            }
            result
        }
        .take(8)

    if (uniqueArms.size < 3 ||
        uniqueArms.count { it.isApproach } != 1 ||
        uniqueArms.count { it.isSelected } != 1
    ) return null

    return HighwayJunctionIllustration(
        center = nearestJunction.second,
        approachBearing = approachBearing,
        selectedBearing = selectedBearing,
        arms = uniqueArms
    )
}

private fun highwayJunctionAngleDifference(first: Double, second: Double): Double {
    val difference = ((first - second + 540.0) % 360.0) - 180.0
    return kotlin.math.abs(difference)
}

private fun highwayJunctionDistanceMeters(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double
): Double {
    val meanLatitude = Math.toRadians((lat1 + lat2) * 0.5)
    val east = (lon2 - lon1) * 111320.0 * cos(meanLatitude)
    val north = (lat2 - lat1) * 110540.0
    return hypot(east, north)
}

private fun highwayJunctionBearing(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double
): Double {
    val meanLatitude = Math.toRadians((lat1 + lat2) * 0.5)
    val east = (lon2 - lon1) * cos(meanLatitude)
    val north = lat2 - lat1
    return (Math.toDegrees(atan2(east, north)) + 360.0) % 360.0
}

@Composable
fun HighwayJunctionDiagram(
    step: Step,
    distanceMeters: Int?,
    modifier: Modifier = Modifier
) {
    val approach = step.junctionArms.firstOrNull { it.isApproach }
    val selected = step.junctionArms.firstOrNull { it.isRoute }
    var illustration by remember(step.loc, approach?.bearingDegrees, selected?.bearingDegrees) {
        mutableStateOf<HighwayJunctionIllustration?>(null)
    }
    var loading by remember(step.loc, approach?.bearingDegrees, selected?.bearingDegrees) {
        mutableStateOf(false)
    }

    LaunchedEffect(step.loc, approach?.bearingDegrees, selected?.bearingDegrees) {
        illustration = null
        if (approach != null && selected != null && step.junctionArms.size >= 3) {
            loading = true
            illustration = HighwayJunctionIllustrationProvider.load(
                step.loc,
                approach.bearingDegrees.toDouble(),
                selected.bearingDegrees.toDouble()
            )
            loading = false
        } else {
            loading = false
        }
    }

    val heading = when (step.type) {
        "off ramp" -> "高速出口"
        "on ramp" -> "高速入口・合流"
        "fork" -> "JCT 分岐"
        else -> "高速道路 分岐"
    }
    val junctionName = step.label.ifBlank { step.exits }.ifBlank { step.text }
    val distanceText = distanceMeters?.let {
        if (it >= 1000) "%.1fkm".format(it / 1000.0) else it.toString() + "m"
    }.orEmpty()

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF24343A))
            .border(1.dp, Color(0xFF5B7780), RoundedCornerShape(6.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF13763A))
                .padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                heading,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
            Text(
                junctionName,
                modifier = Modifier.weight(1f),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                distanceText,
                color = Color(0xFFFFEAB0),
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
        }

        if (illustration == null) {
            Box(
                modifier = Modifier.fillMaxSize().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (loading) "分岐イラストを取得中…" else "この分岐の道路形状データはありません",
                    color = Color(0xFFE2ECEF),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        } else {
            val exitArms = illustration!!.arms
                .filterNot { it.isApproach }
                .sortedBy { it.bearingDegrees }
                .take(3)
            if (exitArms.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    exitArms.forEach { arm ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .background(
                                    if (arm.isSelected) Color(0xFF087D39) else Color(0xFF235A39),
                                    RoundedCornerShape(2.dp)
                                )
                                .border(
                                    if (arm.isSelected) 1.dp else 0.dp,
                                    if (arm.isSelected) Color(0xFFFFD36D) else Color.Transparent,
                                    RoundedCornerShape(2.dp)
                                )
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            if (arm.roadReference.isNotBlank()) {
                                Text(
                                    arm.roadReference,
                                    color = Color(0xFFFFF0C0),
                                    fontSize = 7.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                arm.destination.ifBlank { highwayJunctionRoadLabel(arm.highwayClass) },
                                color = Color.White,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Box(Modifier.fillMaxWidth().weight(1f)) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF88CBE6), Color(0xFFB4DCE7), Color(0xFF6E9B66))
                        )
                    )

                    val junctionX = size.width * 0.5f
                    val junctionY = size.height * 0.55f
                    val maxRoadLength = 240.0
                    val current = illustration!!

                    fun project(point: Pair<Double, Double>): Offset {
                        val distance = highwayJunctionDistanceMeters(
                            current.center.first,
                            current.center.second,
                            point.first,
                            point.second
                        )
                        val bearing = highwayJunctionBearing(
                            current.center.first,
                            current.center.second,
                            point.first,
                            point.second
                        )
                        val relative = Math.toRadians(
                            ((bearing - current.approachBearing + 540.0) % 360.0) - 180.0
                        )
                        val progress = (distance / maxRoadLength).coerceIn(0.0, 1.0).toFloat()
                        val horizonScale = 0.32f + progress * 0.68f
                        return Offset(
                            x = junctionX + sin(relative).toFloat() * size.width * 0.36f * progress,
                            y = junctionY + cos(relative).toFloat() * size.height * horizonScale * 0.47f
                        )
                    }

                    // Draw actual road traces with perspective width, dark shoulders,
                    // asphalt surface, lane markings and a highlighted chosen branch.
                    current.arms.forEach { arm ->
                        val screenPoints = arm.points.map(::project)
                        if (screenPoints.size < 2) return@forEach
                        val roadPath = Path().apply {
                            moveTo(screenPoints.first().x, screenPoints.first().y)
                            screenPoints.drop(1).forEach { lineTo(it.x, it.y) }
                        }
                        val endY = screenPoints.last().y.coerceIn(0f, size.height)
                        val perspective = 0.55f + (endY / size.height.coerceAtLeast(1f)) * 0.75f
                        val width = 9.dp.toPx() * perspective
                        drawPath(
                            path = roadPath,
                            color = Color(0xFF202A2D),
                            style = Stroke(width = width + 4.dp.toPx(), cap = StrokeCap.Butt)
                        )
                        drawPath(
                            path = roadPath,
                            color = Color(0xFF555D60),
                            style = Stroke(width = width, cap = StrokeCap.Butt)
                        )
                        if (arm.isSelected) {
                            drawPath(
                                path = roadPath,
                                color = Color(0xFFFF963E),
                                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                            )
                        } else if (arm.isApproach) {
                            drawPath(
                                path = roadPath,
                                color = Color(0xFFE7E9E2),
                                style = Stroke(
                                    width = 1.4.dp.toPx(),
                                    cap = StrokeCap.Butt,
                                    pathEffect = PathEffect.dashPathEffect(
                                        floatArrayOf(4.dp.toPx(), 3.dp.toPx())
                                    )
                                )
                            )
                        } else {
                            drawPath(
                                path = roadPath,
                                color = Color(0x66FFFFFF),
                                style = Stroke(
                                    width = 1.dp.toPx(),
                                    cap = StrokeCap.Butt,
                                    pathEffect = PathEffect.dashPathEffect(
                                        floatArrayOf(3.dp.toPx(), 3.dp.toPx())
                                    )
                                )
                            )
                        }
                    }

                    // Foreground approach roadway widens toward the driver like a
                    // real junction illustration rather than a top-down radial sketch.
                    val nearWidth = size.width * 0.19f
                    val farWidth = size.width * 0.045f
                    val approachRoad = Path().apply {
                        moveTo(junctionX - farWidth, junctionY)
                        lineTo(junctionX + farWidth, junctionY)
                        lineTo(junctionX + nearWidth, size.height)
                        lineTo(junctionX - nearWidth, size.height)
                        close()
                    }
                    drawPath(approachRoad, Color(0xFF202A2D))
                    val asphalt = Path().apply {
                        moveTo(junctionX - farWidth + 2.dp.toPx(), junctionY)
                        lineTo(junctionX + farWidth - 2.dp.toPx(), junctionY)
                        lineTo(junctionX + nearWidth - 4.dp.toPx(), size.height)
                        lineTo(junctionX - nearWidth + 4.dp.toPx(), size.height)
                        close()
                    }
                    drawPath(asphalt, Color(0xFF555D60))
                    drawLine(
                        color = Color(0xFFE7E9E2),
                        start = Offset(junctionX, junctionY),
                        end = Offset(junctionX, size.height),
                        strokeWidth = 1.3.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(5.dp.toPx(), 4.dp.toPx())
                        )
                    )
                    drawCircle(
                        color = Color(0xFFFFB24E),
                        radius = 3.dp.toPx(),
                        center = Offset(junctionX, junctionY)
                    )
                }
                Text(
                    "© OpenStreetMap contributors",
                    modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp),
                    color = Color(0xFFDDE7E9),
                    fontSize = 6.sp,
                    maxLines = 1
                )
            }
        }
    }
}

private fun highwayJunctionRoadLabel(highway: String): String = when (highway) {
    "motorway" -> "高速本線"
    "motorway_link" -> "高速ランプ"
    "trunk", "trunk_link" -> "幹線道路"
    "primary", "primary_link" -> "主要道路"
    "secondary", "secondary_link" -> "接続道路"
    else -> "道路"
}
