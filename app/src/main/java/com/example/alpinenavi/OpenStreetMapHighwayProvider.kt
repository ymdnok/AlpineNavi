package com.example.alpinenavi

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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
            try {
                val cumulative = if (route.cum.size == route.pts.size &&
                    route.cum.firstOrNull()?.let { it.isFinite() && it >= 0.0 } == true &&
                    route.cum.zipWithNext().all { it.second.isFinite() && it.second >= it.first }
                ) route.cum else buildList {
                    add(0.0)
                    for (i in 1 until route.pts.size) add(last() + dm(route.pts[i - 1], route.pts[i]))
                }
                val sampleIndices = buildList {
                    add(0)
                    var lastAdded = 0
                    for (i in 1 until route.pts.lastIndex) {
                        if (cumulative[i] - cumulative[lastAdded] >= SAMPLE_SPACING_METERS) {
                            add(i)
                            lastAdded = i
                        }
                    }
                    if (last() != route.pts.lastIndex) add(route.pts.lastIndex)
                }.distinct()

                val elements = LinkedHashMap<String, JSONObject>()
                for (batch in sampleIndices.chunked(MAX_SAMPLES_PER_REQUEST)) {
                    val query = buildString {
                        append("[out:json][timeout:25];(")
                        for (index in batch) {
                            val point = route.pts[index]
                            val lat = point.latitude()
                            val lon = point.longitude()
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[highway=motorway_junction];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[highway=services];")
                            append("nwr(around:$SEARCH_RADIUS_METERS,$lat,$lon)[highway=rest_area];")
                        }
                        append(");out center tags;")
                    }
                    val response = postQuery(query)
                    val array = response.optJSONArray("elements") ?: continue
                    for (i in 0 until array.length()) {
                        val element = array.optJSONObject(i) ?: continue
                        val type = element.optString("type")
                        val id = element.optLong("id", -1L)
                        if (id > 0 && type.isNotBlank()) elements["$type/$id"] = element
                    }
                }

                val facilities = elements.mapNotNull { (osmId, element) ->
                    val tags = element.optJSONObject("tags") ?: return@mapNotNull null
                    val name = tags.optString("name").takeIf { it.isNotBlank() }
                        ?: tags.optString("ref").takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    val highwayTag = tags.optString("highway")
                    val facilityType = when (highwayTag) {
                        "motorway_junction" -> if (
                            Regex("(JCT|ジャンクション)", RegexOption.IGNORE_CASE).containsMatchIn(name)
                        ) HighwayFacilityType.JCT else HighwayFacilityType.IC
                        "services", "rest_area" -> classifyRestAreaType(name)
                        else -> return@mapNotNull null
                    }
                    val center = element.optJSONObject("center")
                    val lat = if (element.has("lat")) element.optDouble("lat", Double.NaN)
                        else center?.optDouble("lat", Double.NaN) ?: Double.NaN
                    val lon = if (element.has("lon")) element.optDouble("lon", Double.NaN)
                        else center?.optDouble("lon", Double.NaN) ?: Double.NaN
                    if (!lat.isFinite() || !lon.isFinite()) return@mapNotNull null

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
                        if (amenityTag == "fuel") {
                            record(HighwayAmenity.GAS_STATION, FacilityPresence.PRESENT)
                        } else yesNoTag(HighwayAmenity.GAS_STATION, "fuel")

                        if (amenityTag == "restaurant" || amenityTag == "fast_food") {
                            record(HighwayAmenity.RESTAURANT, FacilityPresence.PRESENT)
                        } else yesNoTag(HighwayAmenity.RESTAURANT, "restaurant")

                        when {
                            shopTag == "convenience" ->
                                record(HighwayAmenity.CONVENIENCE_STORE, FacilityPresence.PRESENT)
                            shopTag.isNotBlank() && shopTag != "no" ->
                                record(HighwayAmenity.SHOP, FacilityPresence.PRESENT)
                            shopTag == "no" ->
                                record(HighwayAmenity.SHOP, FacilityPresence.ABSENT)
                        }
                        yesNoTag(HighwayAmenity.PARK_AND_REST, "picnic_table")
                        yesNoTag(HighwayAmenity.RESTROOM, "toilets")
                        yesNoTag(HighwayAmenity.SHOWER, "shower")
                        yesNoTag(HighwayAmenity.DRINKING_WATER, "drinking_water")
                        if (amenityTag == "atm") {
                            record(HighwayAmenity.ATM, FacilityPresence.PRESENT)
                        } else yesNoTag(HighwayAmenity.ATM, "atm")
                        if (amenityTag == "vending_machine") {
                            record(HighwayAmenity.VENDING_MACHINE, FacilityPresence.PRESENT)
                        } else yesNoTag(HighwayAmenity.VENDING_MACHINE, "vending_machine")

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
                        direction = tags.optString("direction:ja").takeIf { it.isNotBlank() }
                            ?: tags.optString("direction").takeIf { it.isNotBlank() }
                            ?: directionFromName(name),
                        type = facilityType,
                        latitude = lat,
                        longitude = lon,
                        amenities = amenities,
                        sourceUrl = "https://www.openstreetmap.org/$osmId"
                    )
                }.distinctBy { it.facilityId }

                // OSM service/rest areas are often mapped as building/site
                // polygons. "out center" returns their centroid, which can sit
                // farther from the carriageway than an IC/JCT point. Give only
                // these facilities a modestly wider tolerance; the shared matcher
                // still rejects clearly opposite-side facilities on Japanese roads.
                val routeJoints = matchFacilitiesToRoute(
                    facilities.filter {
                        it.type == HighwayFacilityType.IC || it.type == HighwayFacilityType.JCT
                    },
                    route,
                    MAX_JOINT_DISTANCE_METERS
                )
                val routeRestAreas = matchFacilitiesToRoute(
                    facilities.filter {
                        it.type == HighwayFacilityType.SA ||
                            it.type == HighwayFacilityType.PA ||
                            it.type == HighwayFacilityType.REST_AREA
                    },
                    route,
                    MAX_REST_AREA_DISTANCE_METERS
                )
                val matched = (routeJoints + routeRestAreas)
                    .distinctBy { it.sourceName to it.facilityId }
                    .sortedBy { it.routeProgressMeters }

                HighwayFacilityLookup(
                    status = FacilityLookupStatus.AVAILABLE,
                    facilities = matched,
                    message = "© OpenStreetMap contributors"
                )
            } catch (error: Exception) {
                HighwayFacilityLookup(
                    status = FacilityLookupStatus.FAILED,
                    message = error.message ?: "OpenStreetMapデータを取得できませんでした"
                )
            }
        }

    private fun postQuery(query: String): JSONObject {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 35000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", "AlpineNavi/0.1 (Android highway facility lookup)")
        }
        try {
            val payload = "data=" + URLEncoder.encode(query, "UTF-8")
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Overpass HTTP $code: ${body.take(300)}")
            }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val SAMPLE_SPACING_METERS = 10000.0
        const val SEARCH_RADIUS_METERS = 5500
        const val MAX_SAMPLES_PER_REQUEST = 16
        const val MAX_JOINT_DISTANCE_METERS = 250.0
        const val MAX_REST_AREA_DISTANCE_METERS = 400.0
    }
}

/**
 * Japanese OSM SA/PA mapping may use one shared services polygon for both
 * directions. Classify SA vs PA only when the feature name says so; otherwise
 * keep the generic type instead of assuming every services polygon is an SA.
 */
private fun classifyRestAreaType(name: String): HighwayFacilityType {
    val normalized = name.replace(" ", "").replace("　", "")
    return when {
        Regex("(PA|パーキングエリア)(?:[（(]|$)", RegexOption.IGNORE_CASE).containsMatchIn(normalized) ->
            HighwayFacilityType.PA
        Regex("(SA|サービスエリア)(?:[（(]|$)", RegexOption.IGNORE_CASE).containsMatchIn(normalized) ->
            HighwayFacilityType.SA
        else -> HighwayFacilityType.REST_AREA
    }
}

/** Use only an explicit up/down marker present in the OSM feature name. */
private fun directionFromName(name: String): String? = when {
    Regex("[（(]下り(?:線)?[）)]|下り線?$").containsMatchIn(name) -> "下り"
    Regex("[（(]上り(?:線)?[）)]|上り線?$").containsMatchIn(name) -> "上り"
    else -> null
}
