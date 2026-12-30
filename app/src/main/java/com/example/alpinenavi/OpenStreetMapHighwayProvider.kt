package com.example.alpinenavi

import com.mapbox.geojson.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Choose Overpass sample vertices only from motorway/ramp intervals. Sampling
 * the whole route wastes requests on urban approach roads and can consume the
 * lookup timeout before reaching the expressway section.
 */
internal fun sampleHighwayRoutePoints(
    route: Route,
    cumulative: List<Double>,
    sampleSpacingMeters: Double = 5000.0
): List<Point> {
    if (route.pts.size < 2 || cumulative.size != route.pts.size ||
        !sampleSpacingMeters.isFinite() || sampleSpacingMeters <= 0.0 ||
        cumulative.any { !it.isFinite() } ||
        cumulative.zipWithNext().any { it.second < it.first } ||
        cumulative.first() < 0.0 || kotlin.math.abs(cumulative.first()) > 0.000001 ||
        route.pts.any { point ->
            !point.latitude().isFinite() || !point.longitude().isFinite() ||
                point.latitude() !in -90.0..90.0 || point.longitude() !in -180.0..180.0
        }
    ) return emptyList()

    val ranges = route.highwayProgressRanges()
    if (ranges.isEmpty()) return emptyList()

    fun pointAt(progress: Double): Point {
        val exactIndex = cumulative.binarySearch(progress)
        if (exactIndex >= 0) return route.pts[exactIndex]
        val upperIndex = (-exactIndex - 1).coerceIn(1, route.pts.lastIndex)
        val lowerIndex = upperIndex - 1
        val start = cumulative[lowerIndex]
        val span = cumulative[upperIndex] - start
        val fraction = if (span > 0.0) {
            ((progress - start) / span).coerceIn(0.0, 1.0)
        } else 0.0
        val a = route.pts[lowerIndex]
        val b = route.pts[upperIndex]
        return Point.fromLngLat(
            a.longitude() + (b.longitude() - a.longitude()) * fraction,
            a.latitude() + (b.latitude() - a.latitude()) * fraction
        )
    }

    val sampleProgresses = sortedSetOf<Double>()
    for (range in ranges) {
        val startProgress = range.start.coerceIn(cumulative.first(), cumulative.last())
        val endProgress = range.endInclusive.coerceIn(cumulative.first(), cumulative.last())
        if (endProgress < startProgress) continue

        sampleProgresses += startProgress
        var nextProgress = startProgress + sampleSpacingMeters
        while (nextProgress < endProgress) {
            sampleProgresses += nextProgress
            nextProgress += sampleSpacingMeters
        }
        sampleProgresses += endProgress
    }
    return sampleProgresses.map(::pointAt)
}

/**
 * OpenStreetMap / Overpass provider for route-related motorway facilities.
 *
 * OSM is community-maintained. It does not consistently distinguish Japanese
 * SA from PA, so services/rest areas are intentionally labelled REST_AREA.
 * Direction and amenities remain unknown unless explicitly tagged on the feature.
 */
class OpenStreetMapHighwayProvider(
    private val endpoint: String = "https://overpass-api.de/api/interpreter"
) : HighwayFacilityProvider {

    override suspend fun findAlongRoute(route: Route): HighwayFacilityLookup =
        withContext(Dispatchers.IO) {
            if (route.pts.size < 2) {
                return@withContext HighwayFacilityLookup(
                    FacilityLookupStatus.AVAILABLE,
                    message = "ルート形状がありません"
                )
            }
            if (route.pts.any { point ->
                    !point.latitude().isFinite() || !point.longitude().isFinite() ||
                        point.latitude() !in -90.0..90.0 || point.longitude() !in -180.0..180.0
                }
            ) {
                return@withContext HighwayFacilityLookup(
                    status = FacilityLookupStatus.FAILED,
                    message = "ルート形状に無効な座標があります"
                )
            }
            try {
                val cumulative = if (
                    isValidRouteCumulativeDistances(route.cum, route.pts.size)
                ) route.cum else buildList {
                    add(0.0)
                    for (i in 1 until route.pts.size) add(last() + dm(route.pts[i - 1], route.pts[i]))
                }
                val samplePoints = sampleHighwayRoutePoints(
                    route = route,
                    cumulative = cumulative,
                    sampleSpacingMeters = SAMPLE_SPACING_METERS
                )
                if (samplePoints.isEmpty()) {
                    return@withContext HighwayFacilityLookup(
                        status = FacilityLookupStatus.AVAILABLE,
                        message = "選択ルートに高速道路区間がありません"
                    )
                }

                val elements = LinkedHashMap<String, JSONObject>()
                val batches = samplePoints.chunked(MAX_SAMPLES_PER_REQUEST)
                val batchFailures = mutableListOf<String>()
                var successfulBatchCount = 0
                for (batch in batches) {
                    currentCoroutineContext().ensureActive()
                    val query = buildString {
                        append("[out:json][timeout:25];(")
                        for (point in batch) {
                            val lat = point.latitude()
                            val lon = point.longitude()
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[highway=motorway_junction];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[highway=services];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[highway=rest_area];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[amenity=rest_area];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[amenity=parking][parking=services];")
                            // Some Japanese SA/PA objects are mapped as named POIs
                            // without highway=services / amenity=rest_area tags.
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[name~\"サービスエリア|パーキングエリア|ＳＡ|ＰＡ|\\bSA\\b|\\bPA\\b\",i];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[name:ja~\"サービスエリア|パーキングエリア|ＳＡ|ＰＡ|\\bSA\\b|\\bPA\\b\",i];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[official_name~\"サービスエリア|パーキングエリア|ＳＡ|ＰＡ|\\bSA\\b|\\bPA\\b\",i];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[short_name~\"サービスエリア|パーキングエリア|ＳＡ|ＰＡ|\\bSA\\b|\\bPA\\b\",i];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[alt_name~\"サービスエリア|パーキングエリア|ＳＡ|ＰＡ|\\bSA\\b|\\bPA\\b\",i];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[alt_name:ja~\"サービスエリア|パーキングエリア|ＳＡ|ＰＡ|\\bSA\\b|\\bPA\\b\",i];")
                        }
                        append(");out center tags;")
                    }
                    val response = try {
                        postQuery(query).also {
                            currentCoroutineContext().ensureActive()
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        // A failed route section must not discard facilities already
                        // fetched for other sections of this route.
                        batchFailures += error.message ?: error.javaClass.simpleName
                        continue
                    }
                    val array = response.optJSONArray("elements")
                    if (array == null) {
                        batchFailures += "Overpass response has no elements array"
                        continue
                    }
                    successfulBatchCount++
                    for (i in 0 until array.length()) {
                        val element = array.optJSONObject(i) ?: continue
                        val type = element.optString("type")
                        val id = element.optLong("id", -1L)
                        if (id > 0 && type.isNotBlank()) elements["$type/$id"] = element
                    }
                }

                if (successfulBatchCount == 0) {
                    return@withContext HighwayFacilityLookup(
                        status = FacilityLookupStatus.FAILED,
                        message = batchFailures.firstOrNull()
                            ?: "OSMの施設検索に成功しませんでした"
                    )
                }

                val candidateElementCount = elements.size
                val facilities = elements.mapNotNull { (osmId, element) ->
                    val tags = element.optJSONObject("tags") ?: return@mapNotNull null
                    if (!isUsableOpenStreetMapFeature(
                            access = tags.optString("access"),
                            disused = tags.optString("disused"),
                            abandoned = tags.optString("abandoned"),
                            vehicle = tags.optString("vehicle"),
                            motorVehicle = tags.optString("motor_vehicle"),
                            motorcar = tags.optString("motorcar")
                        )
                    ) return@mapNotNull null
                    val highwayTag = tags.optString("highway")
                    val amenityTag = tags.optString("amenity")
                    val parkingTag = tags.optString("parking")
                    // ref=* is a road number, not a service-area name. Keep it
                    // separate so an unnamed rest-area polygon with ref=E1 is not
                    // misclassified as a named SA/PA label.
                    val nameCandidates = sequenceOf(
                        "name:ja",
                        "alt_name:ja",
                        "name",
                        "official_name",
                        "short_name",
                        "alt_name"
                    )
                        .map { tags.optString(it).trim() }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .toList()
                    val resolvedRestAreaType =
                        resolveHighwayRestAreaTypeFromNames(nameCandidates)
                    val facilityType = when {
                        highwayTag == "motorway_junction" -> when {
                            nameCandidates.any {
                                Regex("(JCT|ジャンクション)", RegexOption.IGNORE_CASE).containsMatchIn(it)
                            } -> HighwayFacilityType.JCT
                            nameCandidates.any(::isSmartHighwayIcName) -> HighwayFacilityType.SMART_IC
                            else -> HighwayFacilityType.IC
                        }
                        highwayTag == "services" || highwayTag == "rest_area" ||
                            amenityTag == "rest_area" ||
                            (amenityTag == "parking" && parkingTag == "services") ||
                            nameCandidates.any(::isJapaneseRestAreaName) ->
                            resolvedRestAreaType
                        else -> return@mapNotNull null
                    }
                    // OSMの休憩施設ポリゴンには名称が付いていない場合がある。
                    // 名前がないことだけを理由に施設レコードを捨てない。
                    val name = resolveOpenStreetMapHighwayFacilityName(
                        type = facilityType,
                        nameCandidates = nameCandidates,
                        roadReference = tags.optString("ref")
                    ) ?: return@mapNotNull null
                    val center = element.optJSONObject("center")
                    val lat = if (element.has("lat")) element.optDouble("lat", Double.NaN)
                        else center?.optDouble("lat", Double.NaN) ?: Double.NaN
                    val lon = if (element.has("lon")) element.optDouble("lon", Double.NaN)
                        else center?.optDouble("lon", Double.NaN) ?: Double.NaN
                    if (!isValidGeographicCoordinate(lat, lon)) return@mapNotNull null

                    val amenities = buildList {
                        val sourceUrl = "https://www.openstreetmap.org/$osmId"
                        fun record(amenity: HighwayAmenity, presence: FacilityPresence) {
                            add(
                                HighwayAmenityInfo(
                                    amenity = amenity,
                                    presence = presence,
                                    sourceName = "OpenStreetMap",
                                    sourceUrl = sourceUrl
                                )
                            )
                        }
                        fun yesNoTag(amenity: HighwayAmenity, key: String) {
                            when (tags.optString(key).lowercase()) {
                                "yes" -> record(amenity, FacilityPresence.PRESENT)
                                "no" -> record(amenity, FacilityPresence.ABSENT)
                            }
                        }

                        val amenityTag = tags.optString("amenity")
                        val shopTag = tags.optString("shop")
                        val directAmenity = openStreetMapAmenityFromTag(amenityTag)
                        directAmenity?.let { record(it, FacilityPresence.PRESENT) }

                        if (directAmenity != HighwayAmenity.GAS_STATION) {
                            yesNoTag(HighwayAmenity.GAS_STATION, "fuel")
                        }
                        if (directAmenity != HighwayAmenity.RESTAURANT) {
                            yesNoTag(HighwayAmenity.RESTAURANT, "restaurant")
                        }
                        when {
                            shopTag == "convenience" ->
                                record(HighwayAmenity.CONVENIENCE_STORE, FacilityPresence.PRESENT)
                            shopTag.isNotBlank() && shopTag != "no" ->
                                record(HighwayAmenity.SHOP, FacilityPresence.PRESENT)
                            shopTag == "no" ->
                                record(HighwayAmenity.SHOP, FacilityPresence.ABSENT)
                        }
                        yesNoTag(HighwayAmenity.PARK_AND_REST, "picnic_table")
                        if (directAmenity != HighwayAmenity.RESTROOM) {
                            yesNoTag(HighwayAmenity.RESTROOM, "toilets")
                        }
                        if (directAmenity != HighwayAmenity.SHOWER) {
                            yesNoTag(HighwayAmenity.SHOWER, "shower")
                        }
                        if (directAmenity != HighwayAmenity.DRINKING_WATER) {
                            yesNoTag(HighwayAmenity.DRINKING_WATER, "drinking_water")
                        }
                        if (directAmenity != HighwayAmenity.ATM) {
                            yesNoTag(HighwayAmenity.ATM, "atm")
                        }
                        if (directAmenity != HighwayAmenity.VENDING_MACHINE) {
                            yesNoTag(HighwayAmenity.VENDING_MACHINE, "vending_machine")
                        }

                        // Explicit yes/no tags are authoritative; untagged items stay UNKNOWN.
                        HighwayAmenity.entries
                            .filter { amenity -> none { it.amenity == amenity } }
                            .forEach { amenity -> record(amenity, FacilityPresence.UNKNOWN) }
                    }

                    HighwayFacility(
                        facilityId = osmId,
                        sourceName = "OpenStreetMap",
                        name = name,
                        roadName = tags.optString("ref").takeIf { it.isNotBlank() },
                        direction = normalizeHighwayFacilityDirection(tags.optString("direction:ja"))
                            ?: normalizeHighwayFacilityDirection(tags.optString("direction"))
                            ?: inferHighwayFacilityDirection(name),
                        type = facilityType,
                        latitude = lat,
                        longitude = lon,
                        amenities = amenities,
                        sourceUrl = "https://www.openstreetmap.org/$osmId"
                    )
                }.distinctBy { it.facilityId }

                // Match facilities to the selected route before enriching amenities.
                // Otherwise a nearby service area on a parallel, unselected highway can
                // claim a POI and then be filtered out, leaving the on-route facility empty.
                //
                // OSM service/rest areas are often mapped as building/site polygons.
                // "out center" returns their centroid, which can sit farther from the
                // carriageway than an IC/JCT point. Give only these facilities a wider
                // tolerance while still restricting them to motorway route intervals.
                val highwayRanges = route.highwayProgressRanges(includeRamps = false)
                val interchangeRanges = route.highwayProgressRanges(
                    expandMeters = INTERCHANGE_RAMP_EXTENSION_METERS
                )
                val routeJoints = matchFacilitiesToRoute(
                    facilities.filter { it.type.isHighwayJunctionType() },
                    route,
                    MAX_JOINT_DISTANCE_METERS,
                    interchangeRanges
                )
                val routeRestAreas = matchFacilitiesToRoute(
                    facilities.filter {
                        it.type == HighwayFacilityType.SA ||
                            it.type == HighwayFacilityType.PA ||
                            it.type == HighwayFacilityType.REST_AREA
                    },
                    route,
                    MAX_REST_AREA_DISTANCE_METERS,
                    highwayRanges
                )
                val matchedFacilities = (routeJoints + routeRestAreas)
                    .distinctBy { it.sourceName to it.facilityId }
                    .sortedBy { it.routeProgressMeters }

                // Facility discovery is authoritative for the list. Amenity enrichment
                // is supplemental and must never turn valid results into a total failure.
                // Query only confirmed on-route facilities so off-route sites cannot
                // absorb POIs belonging to a service area on the selected route.
                val matched = try {
                    // Amenity enrichment is optional. Give it a smaller independent
                    // budget so a slow POI query cannot discard valid route facilities
                    // when MainActivity's overall OSM lookup timeout expires.
                    kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                        attachNearbyAmenities(matchedFacilities)
                    } ?: matchedFacilities
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    matchedFacilities
                }

                HighwayFacilityLookup(
                    status = FacilityLookupStatus.AVAILABLE,
                    facilities = matched,
                    message = buildString {
                        append("OSM候補 ${candidateElementCount}件 / 施設判定 ${facilities.size}件 / ルート照合 ${matched.size}件")
                        if (batchFailures.isNotEmpty()) {
                            append(" / 一部区間の検索失敗 ${batchFailures.size}/${batches.size}件")
                        }
                        append(" / © OpenStreetMap contributors")
                    }
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                HighwayFacilityLookup(
                    status = FacilityLookupStatus.FAILED,
                    message = error.message ?: "OpenStreetMapデータを取得できませんでした"
                )
            }
        }


    /**
     * Japanese OSM often maps toilets, shops and vending machines as separate
     * POIs inside a service-area site instead of putting their tags on the
     * highway=services polygon. Query a small radius around each known facility
     * and attach a POI only when one facility is clearly its nearest candidate.
     * This adds confirmed PRESENT data only; it never infers ABSENT.
     */
    private suspend fun attachNearbyAmenities(
        facilities: List<HighwayFacility>
    ): List<HighwayFacility> {
        if (facilities.isEmpty()) return facilities
        // Nearby amenities belong to SA/PA/rest areas, never to an IC or JCT.
        val serviceAreaIndices = facilities.indices.filter { index ->
            facilities[index].type in setOf(
                HighwayFacilityType.SA,
                HighwayFacilityType.PA,
                HighwayFacilityType.REST_AREA
            )
        }
        if (serviceAreaIndices.isEmpty()) return facilities

        data class PoiAmenity(
            val id: String,
            val latitude: Double,
            val longitude: Double,
            val amenity: HighwayAmenity
        )

        val pois = LinkedHashMap<String, PoiAmenity>()
        for (batch in serviceAreaIndices.chunked(12)) {
            currentCoroutineContext().ensureActive()
            val query = buildString {
                append("[out:json][timeout:25];(")
                for (index in batch) {
                    val facility = facilities[index]
                    val lat = facility.latitude ?: continue
                    val lon = facility.longitude ?: continue
                    append("nwr(around:300,$lat,$lon)[amenity~\"^(fuel|restaurant|fast_food|cafe|food_court|toilets|atm|vending_machine|drinking_water|shower)$\"];")
                    append("nwr(around:300,$lat,$lon)[shop];")
                    append("nwr(around:300,$lat,$lon)[fuel=yes];")
                    append("nwr(around:300,$lat,$lon)[restaurant=yes];")
                    append("nwr(around:300,$lat,$lon)[toilets=yes];")
                    append("nwr(around:300,$lat,$lon)[atm=yes];")
                    append("nwr(around:300,$lat,$lon)[vending_machine=yes];")
                    append("nwr(around:300,$lat,$lon)[drinking_water=yes];")
                    append("nwr(around:300,$lat,$lon)[shower=yes];")
                    append("nwr(around:300,$lat,$lon)[picnic_table=yes];")
                }
                append(");out center tags;")
            }
            val response = try {
                postQuery(
                    query = query,
                    useMirrors = false,
                    connectTimeoutMs = 2_500,
                    readTimeoutMs = 6_500
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Nearby amenity enrichment is optional. Preserve POIs found in
                // earlier batches if one later Overpass request is rate-limited.
                android.util.Log.w("HighwayOSM", "Nearby amenity batch failed; keeping other batches", error)
                continue
            }
            val array = response.optJSONArray("elements") ?: continue
            currentCoroutineContext().ensureActive()
            for (i in 0 until array.length()) {
                val element = array.optJSONObject(i) ?: continue
                val id = "${element.optString("type")}/${element.optLong("id", -1L)}"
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
                val amenityTag = tags.optString("amenity")
                val shopTag = tags.optString("shop")
                val amenity = when {
                    amenityTag == "fuel" || tags.optString("fuel") == "yes" ->
                        HighwayAmenity.GAS_STATION
                    isOpenStreetMapFoodAmenity(amenityTag, tags.optString("restaurant")) ->
                        HighwayAmenity.RESTAURANT
                    amenityTag == "toilets" || tags.optString("toilets") == "yes" ->
                        HighwayAmenity.RESTROOM
                    amenityTag == "atm" || tags.optString("atm") == "yes" ->
                        HighwayAmenity.ATM
                    amenityTag == "vending_machine" ->
                        HighwayAmenity.VENDING_MACHINE
                    amenityTag == "drinking_water" || tags.optString("drinking_water") == "yes" ->
                        HighwayAmenity.DRINKING_WATER
                    amenityTag == "shower" || tags.optString("shower") == "yes" ->
                        HighwayAmenity.SHOWER
                    tags.optString("picnic_table") == "yes" ->
                        HighwayAmenity.PARK_AND_REST
                    shopTag == "convenience" ->
                        HighwayAmenity.CONVENIENCE_STORE
                    shopTag.isNotBlank() && shopTag != "no" ->
                        HighwayAmenity.SHOP
                    else -> null
                } ?: continue
                val center = element.optJSONObject("center")
                val lat = if (element.has("lat")) element.optDouble("lat", Double.NaN)
                    else center?.optDouble("lat", Double.NaN) ?: Double.NaN
                val lon = if (element.has("lon")) element.optDouble("lon", Double.NaN)
                    else center?.optDouble("lon", Double.NaN) ?: Double.NaN
                if (id.endsWith("/-1") || !isValidGeographicCoordinate(lat, lon)) continue
                pois[id] = PoiAmenity(id, lat, lon, amenity)
            }
        }

        val additions = Array(facilities.size) { mutableListOf<HighwayAmenityInfo>() }
        for (poi in pois.values) {
            val ranked = serviceAreaIndices.mapNotNull { index ->
                val facility = facilities[index]
                val lat = facility.latitude ?: return@mapNotNull null
                val lon = facility.longitude ?: return@mapNotNull null
                index to distanceMeters(lat, lon, poi.latitude, poi.longitude)
            }.sortedBy { it.second }
            val nearest = ranked.firstOrNull() ?: continue
            if (nearest.second > 300.0) continue
            // If another SA/PA is almost equally close, do not guess which site owns it.
            if (ranked.getOrNull(1)?.let { it.second - nearest.second < 60.0 } == true) continue
            additions[nearest.first] += HighwayAmenityInfo(
                amenity = poi.amenity,
                presence = FacilityPresence.PRESENT,
                sourceName = "OpenStreetMap",
                sourceUrl = "https://www.openstreetmap.org/${poi.id}"
            )
        }

        return facilities.mapIndexed { index, facility ->
            if (additions[index].isEmpty()) facility
            else {
                val merged = (facility.amenities + additions[index])
                    .groupBy { it.amenity }
                    .map { (_, entries) ->
                        entries.firstOrNull { it.presence == FacilityPresence.PRESENT }
                            ?: entries.first()
                    }
                facility.copy(amenities = merged)
            }
        }
    }

    private fun distanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val earthRadius = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2.0) * kotlin.math.sin(dLat / 2.0) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2.0) * kotlin.math.sin(dLon / 2.0)
        return earthRadius * 2.0 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1.0 - a))
    }

    private fun postQuery(
        query: String,
        useMirrors: Boolean = true,
        connectTimeoutMs: Int = 7000,
        readTimeoutMs: Int = 15000
    ): JSONObject {
        var lastError: Exception? = null
        // Public Overpass instances are rate-limited independently. Route facility
        // batches retry mirrors; optional nearby-amenity queries use one short attempt
        // so they cannot stall the authoritative matched-facility list.
        val endpoints = if (useMirrors) {
            listOf(endpoint, "https://overpass.kumi.systems/api/interpreter").distinct()
        } else {
            listOf(endpoint)
        }
        for (target in endpoints) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(target).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    setRequestProperty("User-Agent", "AlpineNavi/0.1 (Android highway facility lookup)")
                }
                val payload = "data=" + URLEncoder.encode(query, "UTF-8")
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw IllegalStateException("Overpass HTTP $code: ${body.take(300)}")
                }
                return JSONObject(body)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                lastError = error
            } finally {
                connection?.disconnect()
            }
        }
        throw IllegalStateException(
            "すべてのOverpass接続先で施設情報を取得できませんでした",
            lastError
        )
    }

    private companion object {
        const val SAMPLE_SPACING_METERS = 5000.0
        const val SEARCH_RADIUS_METERS = 3500
        const val MAX_SAMPLES_PER_REQUEST = 16
        const val MAX_JOINT_DISTANCE_METERS = 250.0
        // A 5 km snap could attach a rest area on a different expressway or road.
        // Polygon centres are allowed a wider offset than IC/JCT points, but only
        // within a 2 km corridor around the selected route's motorway segments.
        const val MAX_REST_AREA_DISTANCE_METERS = 2000.0
        const val INTERCHANGE_RAMP_EXTENSION_METERS = 500.0
    }
}

/**
 * Japanese OSM SA/PA mapping may use one shared services polygon for both
 * directions. Classify SA vs PA only when the feature name says so; otherwise
 * keep the generic type instead of assuming every services polygon is an SA.
 */
internal fun isSmartHighwayIcName(name: String): Boolean {
    val normalized = java.text.Normalizer.normalize(
        stripHighwayFacilityDirection(name),
        java.text.Normalizer.Form.NFKC
    ).replace(Regex("[\\s　]+"), "")
    return normalized.contains("スマートIC") ||
        normalized.contains("スマートインターチェンジ") ||
        Regex("(?<![A-Z])(?:S\\s*I\\s*C|SMART\\s*I\\s*C)(?![A-Z])", RegexOption.IGNORE_CASE)
            .containsMatchIn(normalized)
}

private fun isJapaneseRestAreaName(name: String): Boolean {
    val normalized = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKC)
    return Regex("サービスエリア|パーキングエリア|(?:^|[^A-Za-z])SA(?:$|[^A-Za-z])|(?:^|[^A-Za-z])PA(?:$|[^A-Za-z])",
        RegexOption.IGNORE_CASE).containsMatchIn(normalized)
}

private fun classifyRestAreaType(name: String): HighwayFacilityType =
    highwayRestAreaTypeFromName(name) ?: HighwayFacilityType.REST_AREA
