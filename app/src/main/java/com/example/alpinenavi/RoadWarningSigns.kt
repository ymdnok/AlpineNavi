package com.example.alpinenavi

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.*

internal fun isValidRoadWarningCoordinate(latitude: Double, longitude: Double): Boolean =
    isValidGeographicCoordinate(latitude, longitude)

enum class RoadWarningKind { MERGE, MERGE_LEFT, MERGE_RIGHT, LANE_REDUCTION, LEVEL_CROSSING, STOP }
data class RoadWarningDisplay(
    val id: String,
    val kind: RoadWarningKind,
    val distanceMeters: Double,
    /** Stable physical-event key for speech cooldown across node/way source changes. */
    val eventKey: String = id
)
data class RoadDirectionSign(
    val destinations: List<String>,
    val roadReferences: List<String>,
    val arrows: List<String>,
    val sourceWayId: String
) {
    init {
        require(destinations.isNotEmpty() || roadReferences.isNotEmpty())
        require(sourceWayId.isNotBlank())
    }
}

data class RoadWarningEvaluation(
    val visible: List<RoadWarningDisplay>,
    val currentRoadId: String?,
    val directionSign: RoadDirectionSign? = null
)
data class RoadWarningSnapshot(val marks: List<RoadWarningMark>, val roads: List<RoadWarningWay>) {
    companion object { val EMPTY = RoadWarningSnapshot(emptyList(), emptyList()) }
}

/**
 * Sort by distance and keep one warning per physical event. Merge side variants
 * and generic merge markers share one family, while separate nodes of the same
 * hazard type remain independently visible. Node/way duplicates collapse to one.
 */
fun prioritizeRoadWarningDisplays(
    warnings: List<RoadWarningDisplay>,
    maximumVisible: Int = 4
): List<RoadWarningDisplay> {
    if (maximumVisible <= 0) return emptyList()
    return warnings
        .filter { it.distanceMeters.isFinite() && it.distanceMeters >= 0.0 }
        .sortedBy { it.distanceMeters }
        .map { warning ->
            val family = when (warning.kind) {
                RoadWarningKind.MERGE,
                RoadWarningKind.MERGE_LEFT,
                RoadWarningKind.MERGE_RIGHT -> "MERGE"
                else -> warning.kind.name
            }
            warning.copy(eventKey = "$family:${roadWarningEventIdentity(warning.id)}")
        }
        .distinctBy { it.eventKey }
        .take(maximumVisible)
}

/**
 * Normalize node/way warning IDs to the physical OSM node that represents the
 * event. Merge side variants and a way-derived convergence marker should only
 * collapse when they point to that same node; distinct hazards of one kind must
 * remain independently visible.
 */
private fun roadWarningEventIdentity(id: String): String {
    val parts = id.split('/')
    return when {
        parts.size >= 2 && parts[0] == "node" ->
            "node/${parts[1]}"
        parts.size >= 4 && parts[0] == "way" &&
            parts[2] in setOf("merge", "lane-reduction") ->
            "node/${parts.last()}"
        else -> id
    }
}

data class RoadWarningMark(
    val id: String,
    val kind: RoadWarningKind,
    val lat: Double,
    val lon: Double,
    val node: Long? = null,
    /** Direction affected relative to the highway way. */
    val direction: String? = null,
    /** Absolute compass bearing faced by a separately mapped roadside sign. */
    val facingBearing: Double? = null
)
data class RoadWarningWay(val id: String, val highway: String, val nodes: List<Long>, val points: List<Pair<Double, Double>>, val tags: Map<String, String>) {
    val rank get() = when (highway) {
        "motorway", "motorway_link" -> 6
        "trunk", "trunk_link" -> 5
        "primary", "primary_link" -> 4
        "secondary", "secondary_link" -> 3
        "tertiary", "tertiary_link" -> 2
        else -> 1
    }
    val major get() = rank >= 3
    val fast get() = highway in setOf("motorway", "motorway_link", "trunk", "trunk_link")
    val general get() = !fast
    fun project(lat: Double, lon: Double): RoadProjection? {
        if (points.size < 2 || !isValidRoadWarningCoordinate(lat, lon) ||
            points.any { !isValidRoadWarningCoordinate(it.first, it.second) }
        ) return null
        val cosLat = cos(Math.toRadians(lat))
        fun xy(p: Pair<Double, Double>) = Math.toRadians(p.second - lon) * cosLat * 6371000.0 to Math.toRadians(p.first - lat) * 6371000.0
        val cumulative = cumulativeDistances
        var best = Double.MAX_VALUE; var bestAlong = 0.0; var bearing = 0.0
        for (i in 0 until points.lastIndex) {
            val a = xy(points[i]); val b = xy(points[i + 1]); val dx = b.first - a.first; val dy = b.second - a.second
            val len2 = dx * dx + dy * dy
            if (len2 < 0.000001) continue
            val len = sqrt(len2); val t = ((-a.first * dx - a.second * dy) / len2).coerceIn(0.0, 1.0)
            val d = hypot(a.first + dx * t, a.second + dy * t)
            if (d < best) {
                best = d
                bestAlong = cumulative[i] + len * t
                bearing = roadWarningNorm(Math.toDegrees(atan2(dx, dy)))
            }
        }
        return if (best == Double.MAX_VALUE) null else RoadProjection(best, bestAlong, bearing)
    }
    // Way geometry is reused for every GPS evaluation. Cache route distances and
    // node lookups instead of rebuilding O(n²) cumulative sums on every update.
    private val cumulativeDistances: List<Double> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (points.size < 2 ||
            points.any { !isValidRoadWarningCoordinate(it.first, it.second) }
        ) emptyList()
        else buildList {
            add(0.0)
            for (i in 1 until points.size) {
                add(last() + roadDistance(points[i - 1], points[i]))
            }
        }
    }
    internal val nodeSet: Set<Long> by lazy(LazyThreadSafetyMode.PUBLICATION) { nodes.toHashSet() }
    internal val nodeIndexById: Map<Long, Int> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        nodes.withIndex().associate { it.value to it.index }
    }
    fun cumulative(): List<Double> = cumulativeDistances
}
data class RoadProjection(val cross: Double, val along: Double, val bearing: Double)

object RoadWarningSigns {
    private const val RADIUS = 850
    private const val ROAD_MATCH = 38.0
    private const val SIGN_MATCH = 24.0
    private const val SIGN_DIRECTION_TOLERANCE = 70.0
    private const val ROAD_ENTRY_TURN_DEGREES = 35.0

    suspend fun load(lat: Double, lon: Double): RoadWarningSnapshot = withContext(Dispatchers.IO) {
        if (!isValidRoadWarningCoordinate(lat, lon)) return@withContext RoadWarningSnapshot.EMPTY
        val query = """
            [out:json][timeout:25];
            (
              node(around:$RADIUS,$lat,$lon)["highway"="stop"];
              node(around:$RADIUS,$lat,$lon)["traffic_sign"~"stop|JP:330"];
              node(around:$RADIUS,$lat,$lon)["traffic_sign:forward"~"stop|JP:330"];
              node(around:$RADIUS,$lat,$lon)["traffic_sign:backward"~"stop|JP:330"];
              node(around:$RADIUS,$lat,$lon)["railway"="level_crossing"];
              node(around:$RADIUS,$lat,$lon)["traffic_sign"~"JP:(210|211)"];
              node(around:$RADIUS,$lat,$lon)["traffic_sign:forward"~"JP:(210|211)"];
              node(around:$RADIUS,$lat,$lon)["traffic_sign:backward"~"JP:(210|211)"];
              way(around:$RADIUS,$lat,$lon)["highway"~"^(motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|living_street|service)$"];
            );
            out body geom;
        """.trimIndent()
        val elements = post(query).optJSONArray("elements") ?: return@withContext RoadWarningSnapshot.EMPTY
        val roads = mutableListOf<RoadWarningWay>(); val marks = mutableListOf<RoadWarningMark>()
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            val id = e.optLong("id", -1L); if (id < 0L) continue
            val tagsObject = e.optJSONObject("tags") ?: JSONObject()
            val tags = buildMap { val it = tagsObject.keys(); while (it.hasNext()) { val k = it.next(); put(k, tagsObject.optString(k)) } }
            if (!isUsableOpenStreetMapFeature(
                    access = tags["access"],
                    disused = tags["disused"],
                    abandoned = tags["abandoned"],
                    vehicle = tags["vehicle"],
                    motorVehicle = tags["motor_vehicle"],
                    motorcar = tags["motorcar"]
                )
            ) continue
            when (e.optString("type")) {
                "way" -> {
                    val h = tags["highway"].orEmpty()
                    val geometry = e.optJSONArray("geometry") ?: continue
                    if (geometry.length() < 2) continue
                    val points = (0 until geometry.length()).mapNotNull { j ->
                        val p = geometry.optJSONObject(j) ?: return@mapNotNull null
                        val a = p.optDouble("lat", Double.NaN); val b = p.optDouble("lon", Double.NaN)
                        if (isValidRoadWarningCoordinate(a, b)) a to b else null
                    }
                    // Never shorten geometry independently of its node list: the
                    // two arrays share indices used to locate junction branches.
                    if (points.size != geometry.length()) continue
                    val nodeArray = e.optJSONArray("nodes")
                    val nodes = if (nodeArray == null) emptyList() else (0 until nodeArray.length()).mapNotNull { j ->
                        nodeArray.optLong(j, -1L).takeIf { it >= 0L }
                    }
                    if (nodeArray != null && nodes.size != points.size) continue
                    roads += RoadWarningWay("way/$id", h, nodes, points, tags)
                }
                "node" -> {
                    val a = e.optDouble("lat", Double.NaN); val b = e.optDouble("lon", Double.NaN)
                    if (!isValidRoadWarningCoordinate(a, b)) continue
                    val signValues = listOf(
                        tags["traffic_sign"],
                        tags["traffic_sign:forward"],
                        tags["traffic_sign:backward"]
                    )
                    val kinds = buildList {
                        if (tags["highway"] == "stop" ||
                            isJapaneseStopSignTag(tags["traffic_sign"]) ||
                            isJapaneseStopSignTag(tags["traffic_sign:forward"]) ||
                            isJapaneseStopSignTag(tags["traffic_sign:backward"])
                        ) {
                            add(RoadWarningKind.STOP)
                        }
                        if (tags["railway"] == "level_crossing") {
                            add(RoadWarningKind.LEVEL_CROSSING)
                        }
                        if (signValues.any(::isMerge)) add(RoadWarningKind.MERGE)
                        if (signValues.any(::isLaneReduction)) add(RoadWarningKind.LANE_REDUCTION)
                    }
                    if (kinds.isEmpty()) continue
                    // traffic_sign:direction and traffic_sign:forward/backward describe
                    // affected highway direction. direction=* on a standalone node
                    // instead describes the compass bearing faced by the sign.
                    kinds.forEach { kind ->
                        val relativeDirection = resolveRoadSignRelativeDirection(
                            trafficSignDirection = tags["traffic_sign:direction"],
                            forwardSigns = tags["traffic_sign:forward"],
                            backwardSigns = tags["traffic_sign:backward"],
                            direction = tags["direction"],
                            kind = kind
                        )
                        val facingBearing = if (relativeDirection == null) {
                            parseRoadSignFacingBearing(tags["direction"])
                        } else null
                        marks += RoadWarningMark(
                            id = "node/$id/${kind.name}",
                            kind = kind,
                            lat = a,
                            lon = b,
                            node = id,
                            direction = relativeDirection,
                            facingBearing = facingBearing
                        )
                    }

                }
            }
        }
        RoadWarningSnapshot(marks.distinctBy { it.id }, roads.distinctBy { it.id })
    }

    fun evaluate(s: RoadWarningSnapshot, lat: Double, lon: Double, heading: Double, previousRoadId: String?): RoadWarningEvaluation {
        if (!isValidRoadWarningCoordinate(lat, lon) ||
            !heading.isFinite() || heading !in 0.0..360.0
        ) return RoadWarningEvaluation(emptyList(), null)
        val candidates = s.roads.mapNotNull { road ->
            val p = road.project(lat, lon) ?: return@mapNotNull null
            if (p.cross > ROAD_MATCH) return@mapNotNull null
            val geometryForward = angle(heading, p.bearing) <= 90.0
            val bearing = if (geometryForward) p.bearing else norm(p.bearing + 180.0)
            val alignment = angle(heading, bearing)
            if (alignment > 48.0) return@mapNotNull null
            val oneway = road.tags["oneway"]?.lowercase()
            if ((oneway == "yes" && !geometryForward) || (oneway == "-1" && geometryForward)) return@mapNotNull null
            Triple(road, p, geometryForward to (p.cross + alignment * 0.18))
        }.sortedBy { it.third.second }
        val best = candidates.firstOrNull() ?: return RoadWarningEvaluation(emptyList(), null)
        val selected = candidates.firstOrNull { it.first.id == previousRoadId && it.third.second <= best.third.second + 8.0 } ?: best
        val road = selected.first; val here = selected.second; val forward = selected.third.first
        val currentTravelBearing = if (forward) here.bearing else norm(here.bearing + 180.0)
        // OSM splits a continuous road into different way IDs at some junctions.
        // Require a real direction change before treating a way change as a turn-in.
        val previousRoad = previousRoadId?.takeIf { it != road.id }
            ?.let { previousId -> s.roads.firstOrNull { it.id == previousId } }
        val previousProjection = previousRoad?.project(lat, lon)
        val previousForward = previousProjection?.let { angle(heading, it.bearing) <= 90.0 }
        val previousTravelBearing = previousProjection?.let { projection ->
            if (previousForward == true) projection.bearing else norm(projection.bearing + 180.0)
        }
        val entered = previousTravelBearing != null &&
            previousProjection?.cross?.let { it <= ROAD_MATCH } == true &&
            angle(previousTravelBearing, currentTravelBearing) >= ROAD_ENTRY_TURN_DEGREES
        val visible = mutableListOf<RoadWarningDisplay>()
        for (mark in s.marks) {
            if (!isValidRoadWarningCoordinate(mark.lat, mark.lon)) continue
            // The selected road is already known. Project the sign once and use
            // the way's cached node set rather than rescanning every road per mark.
            val target = road.project(mark.lat, mark.lon) ?: continue
            val attachedToRoad = mark.node != null && mark.node in road.nodeSet
            val separatelyDirected = mark.facingBearing != null && target.cross <= SIGN_MATCH
            if (!attachedToRoad && !separatelyDirected) continue
            if (attachedToRoad &&
                (mark.direction == "forward" && !forward || mark.direction == "backward" && forward)
            ) continue
            if (target.cross > SIGN_MATCH) continue
            val travelBearing = if (forward) target.bearing else norm(target.bearing + 180.0)
            // When an absolute facing bearing is available, apply it to both
            // roadside and way-attached sign nodes. forward/backward remain handled
            // separately above for signs whose direction is way-relative.
            val signFacing = mark.facingBearing
            if (signFacing != null &&
                angle(norm(signFacing + 180.0), travelBearing) > SIGN_DIRECTION_TOLERANCE
            ) continue
            val ahead = if (forward) target.along - here.along else here.along - target.along
            if (ahead < -12.0) continue
            when (mark.kind) {
                RoadWarningKind.LEVEL_CROSSING -> if (road.general && (ahead <= 150.0 || (entered && ahead <= 300.0))) {
                    visible += RoadWarningDisplay(mark.id, mark.kind, ahead.coerceAtLeast(0.0))
                }
                RoadWarningKind.STOP -> if (road.general && (ahead < 100.0 || (entered && ahead <= 150.0))) {
                    visible += RoadWarningDisplay(mark.id, mark.kind, ahead.coerceAtLeast(0.0))
                }
                RoadWarningKind.MERGE -> {
                    // The sign itself is authoritative even if the local road graph
                    // does not contain the joining branch. Show a generic warning rather
                    // than suppressing it or guessing left/right.
                    val side = inferMergeSide(road, target.along, forward, s.roads)
                        ?: RoadWarningKind.MERGE
                    val limit = if (road.fast) 300.0 else 150.0
                    if (road.major && ahead <= limit) {
                        visible += RoadWarningDisplay(mark.id, side, ahead.coerceAtLeast(0.0))
                    }
                }
                RoadWarningKind.LANE_REDUCTION -> {
                    val limit = if (road.fast) 300.0 else 150.0
                    if (road.major && ahead <= limit) {
                        visible += RoadWarningDisplay(mark.id, mark.kind, ahead.coerceAtLeast(0.0))
                    }
                }
                else -> Unit
            }
        }
        if (road.major) {
            val main = road
            val forwardLaneSign = isLaneReduction(main.tags["traffic_sign:forward"]) ||
                (hasMergeToLane(main.tags["turn:lanes:forward"]) &&
                    allowsLaneChange(main.tags["change:lanes:forward"]))
            val backwardLaneSign = isLaneReduction(main.tags["traffic_sign:backward"]) ||
                (hasMergeToLane(main.tags["turn:lanes:backward"]) &&
                    allowsLaneChange(main.tags["change:lanes:backward"]))
            val generalLaneSign = isLaneReduction(main.tags["traffic_sign"]) ||
                (hasMergeToLane(main.tags["turn:lanes"]) && allowsLaneChange(main.tags["change:lanes"]))
            val laneReductionTagged = forwardLaneSign || backwardLaneSign || generalLaneSign
            // OSM maps JP:211 using the generic hazard=merge tag too. Do not
            // announce the same marked lane decrease as a separate JP:210 merge.
            val hazardMerge = !laneReductionTagged &&
                main.tags["hazard"]?.split(';')?.any { it.trim() == "merge" } == true
            val forwardSign = isMerge(main.tags["traffic_sign:forward"])
            val backwardSign = isMerge(main.tags["traffic_sign:backward"])
            val generalSign = isMerge(main.tags["traffic_sign"])
            if (hazardMerge || forwardSign || backwardSign || generalSign) {
                if (!(forwardSign && !backwardSign && !forward) &&
                    !(backwardSign && !forwardSign && forward)
                ) {
                    val next = nextMergeAhead(main, here.along, forward, s.roads)
                    val limit = if (main.fast) 300.0 else 150.0
                    if (next != null && next.first <= limit) {
                        visible += RoadWarningDisplay("${main.id}/merge/${next.second}", next.third, next.first)
                    }
                }
            }

            // JP:211 may be attached to the affected road way rather than a physical
            // node. Use its next mapped lane-convergence point, if one exists.
            if (laneReductionTagged) {
                if (!(forwardLaneSign && !backwardLaneSign && !forward) &&
                    !(backwardLaneSign && !forwardLaneSign && forward)
                ) {
                    val laneEnd = nextMergeAhead(main, here.along, forward, s.roads)
                    val limit = if (main.fast) 300.0 else 150.0
                    if (laneEnd != null && laneEnd.first <= limit) {
                        visible += RoadWarningDisplay(
                            "${main.id}/lane-reduction/${laneEnd.second}",
                            RoadWarningKind.LANE_REDUCTION,
                            laneEnd.first
                        )
                    }
                }
            }
        }
        val nearestByKind = visible
            .filter { it.distanceMeters.isFinite() && it.distanceMeters >= 0.0 }
            .sortedBy { it.distanceMeters }
            .distinctBy { warning ->
                when (warning.kind) {
                    RoadWarningKind.MERGE,
                    RoadWarningKind.MERGE_LEFT,
                    RoadWarningKind.MERGE_RIGHT -> "MERGE"
                    else -> warning.kind.name
                }
            }
        return RoadWarningEvaluation(
            visible = prioritizeRoadWarningDisplays(nearestByKind),
            currentRoadId = road.id,
            directionSign = resolveDirectionSign(road, forward)
        )
    }

    /**
     * Resolve only explicit direction-board metadata from the currently matched way.
     * Opposite-carriageway tags are never used as a fallback.
     */
    private fun resolveDirectionSign(road: RoadWarningWay, forward: Boolean): RoadDirectionSign? {
        if (!road.general || road.rank < 2) return null
        fun firstValues(vararg keys: String): List<String> {
            val raw = keys.asSequence()
                .mapNotNull { key -> road.tags[key]?.trim()?.takeIf { it.isNotEmpty() } }
                .firstOrNull() ?: return emptyList()
            return raw.split(';', '|')
                .map { it.trim().replace(Regex("\\s+"), " ") }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(3)
        }

        val destinations = if (forward) {
            firstValues(
                "destination:forward", "destination",
                "destination:street:forward", "destination:street"
            )
        } else {
            firstValues("destination:backward", "destination:street:backward")
        }
        val references = if (forward) {
            firstValues("destination:ref:forward", "destination:ref")
        } else {
            firstValues("destination:ref:backward")
        }
        val laneValue = if (forward) {
            road.tags["turn:lanes:forward"]?.takeIf(String::isNotBlank)
                ?: road.tags["turn:lanes"]?.takeIf(String::isNotBlank)
        } else {
            road.tags["turn:lanes:backward"]?.takeIf(String::isNotBlank)
        }
        val arrows = laneValue.orEmpty()
            .split('|')
            .flatMap { it.split(';') }
            .mapNotNull { token ->
                when (token.trim().lowercase()) {
                    "through", "straight" -> "↑"
                    "left", "slight_left" -> "←"
                    "sharp_left" -> "↙"
                    "right", "slight_right" -> "→"
                    "sharp_right" -> "↘"
                    "reverse", "uturn" -> "↶"
                    "merge_to_left" -> "↖"
                    "merge_to_right" -> "↗"
                    else -> null
                }
            }
            .distinct()
            .take(4)

        if (destinations.isEmpty() && references.isEmpty()) return null
        return RoadDirectionSign(
            destinations = destinations,
            roadReferences = references,
            arrows = arrows,
            sourceWayId = road.id
        )
    }

    private fun inferMergeSide(main: RoadWarningWay, at: Double, forward: Boolean, roads: List<RoadWarningWay>): RoadWarningKind? {
        if (main.nodes.size < 2 || main.nodes.size != main.points.size) return null
        val distances = main.cumulative()
        var best = Double.MAX_VALUE; var side: RoadWarningKind? = null
        for (i in main.nodes.indices) {
            val ahead = if (forward) distances[i] - at else at - distances[i]
            if (abs(ahead) > 100.0 || abs(ahead) >= best) continue
            val candidate = inferAtNode(main, i, forward, roads) ?: continue
            best = abs(ahead); side = candidate
        }
        return side
    }

    private fun nextMergeAhead(main: RoadWarningWay, at: Double, forward: Boolean, roads: List<RoadWarningWay>): Triple<Double, Long, RoadWarningKind>? {
        if (main.nodes.size < 2 || main.nodes.size != main.points.size) return null
        val distances = main.cumulative()
        return main.nodes.indices.mapNotNull { i ->
            val ahead = if (forward) distances[i] - at else at - distances[i]
            if (ahead < -8.0 || ahead > 450.0) return@mapNotNull null
            val side = inferAtNode(main, i, forward, roads) ?: return@mapNotNull null
            Triple(ahead.coerceAtLeast(0.0), main.nodes[i], side)
        }.minByOrNull { it.first }
    }

    private fun inferAtNode(main: RoadWarningWay, index: Int, forward: Boolean, roads: List<RoadWarningWay>): RoadWarningKind? {
        val nextMain = if (forward) index + 1 else index - 1
        if (nextMain !in main.points.indices) return null
        val base = bearing(main.points[index], main.points[nextMain])
        val mainNodes = main.nodeSet
        val join = main.nodes[index]
        val choices = mutableListOf<Pair<Double, RoadWarningKind>>()
        for (branch in roads) {
            if (branch.id == main.id || branch.rank > main.rank || branch.nodes.size < 2 || branch.nodes.size != branch.points.size) continue
            val j = branch.nodeIndexById[join] ?: continue
            for (n in listOf(j - 1, j + 1)) {
                if (n !in branch.points.indices || branch.nodes[n] in mainNodes) continue
                val before = n < j
                val oneway = branch.tags["oneway"]?.lowercase()
                if (oneway == "yes" && !before || oneway == "-1" && before) continue
                val delta = signed(bearing(main.points[index], branch.points[n]) - base)
                if (abs(delta) !in 24.0..156.0) continue
                choices += abs(delta) to if (delta < 0) RoadWarningKind.MERGE_LEFT else RoadWarningKind.MERGE_RIGHT
            }
        }
        return choices.minByOrNull { it.first }?.second
    }

    private fun signCodes(value: String?): List<String> =
        value.orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }

    private fun isMerge(value: String?): Boolean =
        isJapaneseMergeSignTag(value)

    private fun isLaneReduction(value: String?): Boolean =
        isJapaneseLaneReductionSignTag(value)

    private fun hasMergeToLane(value: String?): Boolean =
        value.orEmpty().split('|').any { it.trim().startsWith("merge_to_", ignoreCase = true) }

    private fun allowsLaneChange(value: String?): Boolean =
        value.orEmpty().split('|').any { it.trim().equals("yes", ignoreCase = true) }
    private fun post(query: String): JSONObject {
        var last: Exception? = null
        for (endpoint in listOf("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter")) {
            var c: HttpURLConnection? = null
            try {
                c = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 10_000; readTimeout = 28_000; doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    setRequestProperty("User-Agent", "AlpineNavi-RoadWarnings/1.0")
                }
                c.outputStream.use { it.write(("data=" + URLEncoder.encode(query, "UTF-8")).toByteArray(Charsets.UTF_8)) }
                val code = c.responseCode
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw IllegalStateException("Overpass HTTP $code")
                return JSONObject(response)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // Do not retry a request after the owning route/screen scope is cancelled.
                throw cancelled
            } catch (e: Exception) {
                last = e
                Log.w("RoadWarningSigns", "Overpass query failed at $endpoint", e)
            } finally { c?.disconnect() }
        }
        throw IllegalStateException("標識データを取得できませんでした", last)
    }
    private fun bearing(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val p1 = Math.toRadians(a.first); val p2 = Math.toRadians(b.first); val dLon = Math.toRadians(b.second - a.second)
        return norm(Math.toDegrees(atan2(sin(dLon) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dLon))))
    }
    private fun norm(v: Double) = ((v % 360.0) + 360.0) % 360.0
    private fun angle(a: Double, b: Double): Double { val d = abs(norm(a) - norm(b)); return min(d, 360.0 - d) }
    private fun signed(v: Double): Double { var x = v % 360.0; if (x > 180) x -= 360.0; if (x < -180) x += 360.0; return x }
}

/**
 * OSM values for the Japanese stop sign include JP:330. Some mappers use the
 * literal "stop"; accept both without matching unrelated codes such as JP:3300.
 */
private fun isJapaneseTrafficSignCodeOrVariant(code: String, baseCode: String): Boolean =
    code.equals(baseCode, ignoreCase = true) ||
        code.startsWith("$baseCode:", ignoreCase = true)

/** Japanese OSM traffic-sign codes may carry a colon-delimited variant suffix. */
fun isJapaneseMergeSignTag(value: String?): Boolean =
    value.orEmpty().split(';').any { isJapaneseTrafficSignCodeOrVariant(it.trim(), "JP:210") }

fun isJapaneseLaneReductionSignTag(value: String?): Boolean =
    value.orEmpty().split(';').any { isJapaneseTrafficSignCodeOrVariant(it.trim(), "JP:211") }

/**
 * OSM values for the Japanese stop sign include JP:330. Some mappers use the
 * literal "stop"; accept code variants without matching unrelated JP:3300.
 */
fun isJapaneseStopSignTag(value: String?): Boolean =
    value.orEmpty().split(';').any { raw ->
        val code = raw.trim()
        code.equals("stop", ignoreCase = true) ||
            isJapaneseTrafficSignCodeOrVariant(code, "JP:330")
    }


/**
 * Resolve way-relative direction for any direction-specific warning sign,
 * including the Japanese JP:330 stop code and literal "stop" values.
 */
internal fun resolveRoadSignRelativeDirection(
    trafficSignDirection: String?,
    forwardSigns: String?,
    backwardSigns: String?,
    direction: String?,
    kind: RoadWarningKind? = null
): String? {
    fun containsRelevantSign(value: String?): Boolean =
        value.orEmpty().split(';').any { raw ->
            val code = raw.trim()
            when (kind) {
                RoadWarningKind.STOP ->
                    isJapaneseStopSignTag(code)
                RoadWarningKind.MERGE,
                RoadWarningKind.MERGE_LEFT,
                RoadWarningKind.MERGE_RIGHT ->
                    isJapaneseMergeSignTag(code)
                RoadWarningKind.LANE_REDUCTION ->
                    isJapaneseLaneReductionSignTag(code)
                RoadWarningKind.LEVEL_CROSSING ->
                    false
                null ->
                    isJapaneseMergeSignTag(code) ||
                        isJapaneseLaneReductionSignTag(code) ||
                        isJapaneseStopSignTag(code)
            }
        }

    val forwardSign = containsRelevantSign(forwardSigns)
    val backwardSign = containsRelevantSign(backwardSigns)
    return normalizeRelativeRoadSignDirection(trafficSignDirection)
        ?: when {
            forwardSign && !backwardSign -> "forward"
            backwardSign && !forwardSign -> "backward"
            else -> normalizeRelativeRoadSignDirection(direction)
        }
}

/** Relative affected direction on a highway way. */
private fun normalizeRelativeRoadSignDirection(value: String?): String? =
    value?.trim()?.lowercase(java.util.Locale.ROOT)
        ?.takeIf { it == "forward" || it == "backward" }

/** Absolute compass direction faced by a separately mapped roadside sign. */
internal fun parseRoadSignFacingBearing(value: String?): Double? {
    val normalized = value?.trim()?.lowercase(java.util.Locale.ROOT) ?: return null
    val compass = when (normalized) {
        "n", "north" -> 0.0
        "ne", "north_east", "northeast" -> 45.0
        "e", "east" -> 90.0
        "se", "south_east", "southeast" -> 135.0
        "s", "south" -> 180.0
        "sw", "south_west", "southwest" -> 225.0
        "w", "west" -> 270.0
        "nw", "north_west", "northwest" -> 315.0
        else -> null
    }
    val numeric = normalized.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..360.0 }
    val bearing = compass ?: numeric ?: return null
    return roadWarningNorm(bearing)
}

private fun roadDistance(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
    val p = Math.toRadians(b.first - a.first)
    val q = Math.toRadians(b.second - a.second)
    val h = sin(p / 2).pow(2) + cos(Math.toRadians(a.first)) * cos(Math.toRadians(b.first)) * sin(q / 2).pow(2)
    return 2.0 * 6_371_000.0 * atan2(sqrt(h), sqrt(1.0 - h))
}

private fun roadWarningNorm(value: Double): Double = ((value % 360.0) + 360.0) % 360.0
