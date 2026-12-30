package com.example.alpinenavi

import android.content.Context
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Nationwide highway datasets are immutable within an installed APK. Cache the
 * parsed records once so map labels and each route lookup share the same objects
 * instead of reparsing the full national JSON assets on every destination change.
 */
private object HighwayFacilityAssetCache {
    @Volatile
    private var cached: List<HighwayFacility>? = null

    fun load(context: Context): List<HighwayFacility> {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: loadNationwideMapHighwayFacilitiesUncached(context).also { cached = it }
        }
    }
}

fun loadNationwideMapHighwayFacilities(context: Context): List<HighwayFacility> =
    HighwayFacilityAssetCache.load(context)
/** Nationwide map-label data; does not require a route or route matching. */
private fun loadNationwideMapHighwayFacilitiesUncached(context: Context): List<HighwayFacility> {
    val result = LinkedHashMap<String, HighwayFacility>()

    fun readAsset(fileName: String, sourceName: String, parse: (JSONObject) -> HighwayFacility?) {
        // Each nationwide dataset is optional and independent. A missing or malformed
        // supplement must not erase valid facilities already loaded from the other file.
        runCatching {
            val root = JSONObject(
                context.applicationContext.assets.open(fileName)
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
            )
            val entries = root.optJSONArray("entries") ?: return@runCatching
            for (index in 0 until entries.length()) {
                val item = entries.optJSONObject(index) ?: continue
                val facility = runCatching { parse(item) }.getOrNull() ?: continue
                if (facility.sourceName == sourceName) {
                    result[facility.sourceName + ":" + facility.facilityId] = facility
                }
            }
        }.onFailure { error ->
            android.util.Log.w("HighwayMapLabels", "Failed to load $fileName; keeping other facility datasets", error)
        }
    }

    readAsset("highway_joints.json", "MLIT N06") { item ->
        val name = item.optString("name").trim()
        val sourceType = item.optString("type").trim()
        val lon = item.optDouble("lon", Double.NaN)
        val lat = item.optDouble("lat", Double.NaN)
        val type = when (sourceType) {
            "IC" -> HighwayFacilityType.IC
            "SMART_IC" -> HighwayFacilityType.SMART_IC
            "JCT" -> HighwayFacilityType.JCT
            else -> null
        } ?: return@readAsset null
        if (name.isBlank() || !lon.isFinite() || !lat.isFinite() ||
            lon !in -180.0..180.0 || lat !in -90.0..90.0
        ) return@readAsset null
        HighwayFacility(
            facilityId = "N06:$sourceType:$name:$lon:$lat",
            sourceName = "MLIT N06",
            name = name,
            type = type,
            latitude = lat,
            longitude = lon,
            sourceUrl = "https://nlftp.mlit.go.jp/ksj/gml/datalist/KsjTmplt-N06-2025.html"
        )
    }

    readAsset("highway_sapa.json", "HighwayOrderedDS") { item ->
        val name = item.optString("name").trim()
        val roadName = item.optString("road_name").trim()
        val lon = item.optDouble("lon", Double.NaN)
        val lat = item.optDouble("lat", Double.NaN)
        // Resolve type from the original label, not a preclassified supplement
        // field: legacy importer versions could turn an ambiguous "SA/PA" into PA.
        val type = highwayRestAreaTypeFromName(name) ?: HighwayFacilityType.REST_AREA
        val direction = normalizeHighwayFacilityDirection(item.optString("direction"))
            ?: inferHighwayFacilityDirection(name)
        if (name.isBlank() || !lon.isFinite() || !lat.isFinite() ||
            lon !in -180.0..180.0 || lat !in -90.0..90.0
        ) return@readAsset null
        HighwayFacility(
            facilityId = "HODS:$name:${direction ?: "unknown"}:$lon:$lat",
            sourceName = "HighwayOrderedDS",
            name = name,
            roadName = roadName.takeIf { it.isNotBlank() },
            direction = direction,
            type = type,
            latitude = lat,
            longitude = lon,
            sourceUrl = "https://github.com/yH3PO4/HighwayOrderedDS"
        )
    }

    return result.values.toList()
}

/**
 * Combine nationwide labels with route-resolved records without drawing duplicate
 * labels. When both sources identify the same facility, preserve the static
 * dataset's display identity/coordinates but carry over the selected-route progress
 * so it remains visible ahead of unrelated nearby labels.
 */
fun mergeRouteMatchedMapHighwayFacilities(
    staticFacilities: List<HighwayFacility>,
    routeFacilities: List<HighwayFacility>
): List<HighwayFacility> {
    fun identityKey(facility: HighwayFacility): Pair<String, String>? {
        return when (facility.type) {
            HighwayFacilityType.IC,
            HighwayFacilityType.SMART_IC -> {
                val name = normalizedHighwayJunctionNameForIdentity(facility)
                name.takeIf { it.isNotBlank() }?.let { "IC" to it }
            }
            HighwayFacilityType.JCT -> {
                val name = normalizedHighwayJunctionNameForIdentity(facility)
                name.takeIf { it.isNotBlank() }?.let { "JCT" to it }
            }
            HighwayFacilityType.SA,
            HighwayFacilityType.PA,
            HighwayFacilityType.REST_AREA -> {
                val resolvedType = when (facility.type) {
                    HighwayFacilityType.SA, HighwayFacilityType.PA -> facility.type
                    else -> highwayRestAreaTypeFromName(facility.name)
                } ?: return null
                if (hasUnnamedHighwayRestAreaLabel(facility.name)) return null
                val name = normalizeHighwayRestAreaNameForMatch(facility.name)
                name.takeIf { it.isNotBlank() }?.let { resolvedType.name to it }
            }
        }
    }

    fun matches(staticFacility: HighwayFacility, routeFacility: HighwayFacility): Boolean =
        if (routeFacility.type in setOf(
                HighwayFacilityType.IC,
                HighwayFacilityType.SMART_IC,
                HighwayFacilityType.JCT
            )
        ) {
            areSameHighwayJunctionLocations(staticFacility, routeFacility)
        } else {
            areSameHighwayRestAreas(staticFacility, routeFacility) ||
                areSameHighwayRestAreasWhenNameMissing(staticFacility, routeFacility)
        }

    // Index the nationwide dataset by normalized type/name first. Unnamed static
    // stops are kept in a small fallback pool and are checked by exact type,
    // direction and tight location when a route provider supplies the missing name.
    val staticByIdentity = staticFacilities.mapNotNull { facility ->
        identityKey(facility)?.let { key -> key to facility }
    }.groupBy({ it.first }, { it.second })
    val staticRestAreas = staticFacilities.filter {
        it.type in setOf(
            HighwayFacilityType.SA,
            HighwayFacilityType.PA,
            HighwayFacilityType.REST_AREA
        )
    }
    val unnamedStaticRestAreas = staticRestAreas.filter {
        hasUnnamedHighwayRestAreaLabel(it.name)
    }

    // One route-resolved point may be close to two static records on opposite
    // carriageways. Assign it only to the nearest static record so its route
    // progress cannot promote multiple labels as if both were on the route.
    val progressByStaticId = HashMap<Pair<String, String>, Pair<Double, Double>>()
    for (routeFacility in routeFacilities) {
        val progress = routeFacility.routeProgressMeters
            ?.takeIf { it.isFinite() && it >= 0.0 } ?: continue
        val identity = identityKey(routeFacility)
        val candidates = if (identity == null) {
            staticRestAreas
        } else {
            staticByIdentity[identity].orEmpty() + unnamedStaticRestAreas
        }
        val nearestStatic = candidates.asSequence()
            .filter { matches(it, routeFacility) }
            .mapNotNull { staticFacility ->
                val staticLat = staticFacility.latitude ?: return@mapNotNull null
                val staticLon = staticFacility.longitude ?: return@mapNotNull null
                val routeLat = routeFacility.latitude ?: return@mapNotNull null
                val routeLon = routeFacility.longitude ?: return@mapNotNull null
                val latDelta = staticLat - routeLat
                val lonDelta = staticLon - routeLon
                val distanceSquared = latDelta * latDelta + lonDelta * lonDelta
                (staticFacility.sourceName to staticFacility.facilityId) to distanceSquared
            }
            .minByOrNull { it.second } ?: continue
        val current = progressByStaticId[nearestStatic.first]
        if (current == null || nearestStatic.second < current.first) {
            progressByStaticId[nearestStatic.first] = nearestStatic.second to progress
        }
    }

    val mergedStatic = staticFacilities.map { staticFacility ->
        val key = staticFacility.sourceName to staticFacility.facilityId
        val routeProgress = progressByStaticId[key]?.second
        if (routeProgress != null) staticFacility.copy(routeProgressMeters = routeProgress)
        else staticFacility
    }

    val additionalRouteFacilities = routeFacilities.filter { routeFacility ->
        val identity = identityKey(routeFacility)
        val candidates = if (identity == null) {
            unnamedStaticRestAreas
        } else {
            staticByIdentity[identity].orEmpty() + unnamedStaticRestAreas
        }
        candidates.none { matches(it, routeFacility) }
    }
    return (mergedStatic + additionalRouteFacilities).distinctBy {
        it.sourceName to it.facilityId
    }
}

/** Geographic pre-filter; final clipping uses pixelForCoordinate in the marker. */
fun filterMapHighwayFacilitiesToViewport(
    facilities: List<HighwayFacility>,
    centerLongitude: Double,
    centerLatitude: Double,
    zoom: Double,
    widthPixels: Int,
    heightPixels: Int,
    maxResults: Int = 200,
    bearingDegrees: Double = 0.0,
    pitchDegrees: Double = 0.0
): List<HighwayFacility> {
    if (widthPixels <= 0 || heightPixels <= 0 || maxResults <= 0 || zoom < 10.5 ||
        !isValidGeographicCoordinate(centerLatitude, centerLongitude) || !zoom.isFinite() ||
        !bearingDegrees.isFinite() || !pitchDegrees.isFinite()
    ) return emptyList()

    val worldSize = 512.0 * 2.0.pow(zoom)
    val centerX = (centerLongitude + 180.0) / 360.0 * worldSize
    val latitudeRad = Math.toRadians(centerLatitude.coerceIn(-85.0, 85.0))
    val centerY = (1.0 - ln(tan(latitudeRad) + 1.0 / cos(latitudeRad)) / PI) *
        0.5 * worldSize

    // Convert the rotated screen rectangle back to a conservative axis-aligned
    // geographic box. Pitch expands the visible ground footprint further; final
    // marker placement still clips against the actual MapView pixel coordinates.
    val bearing = Math.toRadians(bearingDegrees)
    val cosBearing = kotlin.math.abs(kotlin.math.cos(bearing))
    val sinBearing = kotlin.math.abs(kotlin.math.sin(bearing))
    val screenHalfWidth = widthPixels * 0.5
    val screenHalfHeight = heightPixels * 0.5
    val halfWidth = screenHalfWidth * cosBearing + screenHalfHeight * sinBearing +
        maxOf(140.0, widthPixels * 0.25)
    val unpitchedHalfHeight = screenHalfWidth * sinBearing + screenHalfHeight * cosBearing
    val pitch = Math.toRadians(pitchDegrees.coerceIn(0.0, 60.0))
    val pitchExpansion = 1.0 + 1.5 * kotlin.math.sin(pitch)
    val halfHeight = unpitchedHalfHeight * pitchExpansion + maxOf(100.0, heightPixels * 0.2)
    val minLongitude = ((centerX - halfWidth) / worldSize * 360.0 - 180.0).coerceAtLeast(-180.0)
    val maxLongitude = ((centerX + halfWidth) / worldSize * 360.0 - 180.0).coerceAtMost(180.0)

    fun latitudeAt(pixelY: Double): Double {
        val mercator = PI * (1.0 - 2.0 * pixelY / worldSize)
        return Math.toDegrees(atan(sinh(mercator)))
    }
    val minLatitude = latitudeAt(centerY + halfHeight).coerceAtLeast(-85.0)
    val maxLatitude = latitudeAt(centerY - halfHeight).coerceAtMost(85.0)

    return facilities.asSequence()
        .filter { it.isHighwayMapLabelFacility() }
        .filter { facility ->
            val lat = facility.latitude ?: return@filter false
            val lon = facility.longitude ?: return@filter false
            lat in minLatitude..maxLatitude && lon in minLongitude..maxLongitude
        }
        // Route-matched records are the most relevant during active navigation.
        // Keep them ahead of nearby nationwide labels so a dense viewport cannot
        // crowd an upcoming route facility out of the marker limit.
        .sortedWith(
            compareByDescending<HighwayFacility> {
                it.routeProgressMeters?.isFinite() == true
            }.thenBy { facility ->
                val lat = facility.latitude ?: 0.0
                val lon = facility.longitude ?: 0.0
                val dx = (lon - centerLongitude) * cos(Math.toRadians(centerLatitude))
                val dy = lat - centerLatitude
                dx * dx + dy * dy
            }
        )
        .take(maxResults)
        .toList()
}
