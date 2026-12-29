package com.example.alpinenavi

/**
 * Runs independently maintained highway-facility providers without mixing their
 * identities or claiming that one provider's missing data means another provider
 * has confirmed absence.
 *
 * Add a provider here only after its data source and reuse terms are verified.
 * The current OSM provider is licensed under ODbL and must retain attribution.
 * NEXCO / expressway-company feeds are intentionally not enabled until a public
 * API or explicit bulk-use / redistribution permission is confirmed.
 */
class HighwayFacilityRegistry(
    private val providers: List<HighwayFacilityProvider>
) : HighwayFacilityProvider {

    override suspend fun findAlongRoute(route: Route): HighwayFacilityLookup {
        if (providers.isEmpty()) {
            return HighwayFacilityLookup(
                status = FacilityLookupStatus.NOT_CONFIGURED,
                message = "利用可能な高速道路施設データ提供元がありません"
            )
        }

        val collected = ArrayList<HighwayFacility>()
        val successes = ArrayList<String>()
        val failures = ArrayList<String>()
        val providerMessages = ArrayList<String>()

        // Keep providers isolated: a failure in one source must not discard
        // valid results already returned by another source.
        for (provider in providers) {
            val result = runCatching { provider.findAlongRoute(route) }.getOrElse {
                HighwayFacilityLookup(
                    status = FacilityLookupStatus.FAILED,
                    message = it.message ?: it.javaClass.simpleName
                )
            }
            when (result.status) {
                FacilityLookupStatus.AVAILABLE -> {
                    successes += provider.javaClass.simpleName
                    collected += result.facilities
                    result.message?.takeIf { it.isNotBlank() }?.let { providerMessages += it }
                }
                FacilityLookupStatus.FAILED ->
                    failures += "${provider.javaClass.simpleName}: ${result.message ?: "取得失敗"}"
                FacilityLookupStatus.NOT_CONFIGURED -> Unit
            }
        }

        if (successes.isEmpty()) {
            return HighwayFacilityLookup(
                status = if (failures.isEmpty()) FacilityLookupStatus.NOT_CONFIGURED
                    else FacilityLookupStatus.FAILED,
                message = failures.joinToString(" / ").ifBlank { "有効なデータ提供元がありません" }
            )
        }

        // Prefer OSM's directly mapped SA/PA geometry when the supplemental
        // nationwide list contains the same named facility nearby. This avoids
        // showing duplicate labels while retaining the supplement for OSM gaps.
        fun normalizedRestName(value: String): String {
            val withoutDirection = stripHighwayFacilityDirection(value)
            val normalized = java.text.Normalizer.normalize(
                withoutDirection,
                java.text.Normalizer.Form.NFKC
            )
            return normalized
                .replace("サービスエリア", "")
                .replace("パーキングエリア", "")
                .replace(Regex("(?i)(SA|PA)$"), "")
                .replace(Regex("[\\s　・（）()【】\\[\\]]+"), "")
                .lowercase(java.util.Locale.ROOT)
        }

        val osmRestAreas = collected.filter {
            it.sourceName == "OpenStreetMap" &&
                it.type in setOf(HighwayFacilityType.SA, HighwayFacilityType.PA, HighwayFacilityType.REST_AREA) &&
                it.latitude != null && it.longitude != null
        }
        val routeNativeRestStops = collected.filter {
            it.sourceName == "Mapbox Directions" &&
                it.type in setOf(HighwayFacilityType.SA, HighwayFacilityType.PA) &&
                normalizedRestName(it.name).isNotBlank() &&
                it.latitude != null && it.longitude != null &&
                it.routeProgressMeters?.isFinite() == true
        }

        fun matchesRouteNativeStop(candidate: HighwayFacility, routeStop: HighwayFacility): Boolean {
            val candidateName = normalizedRestName(candidate.name)
            val routeStopName = normalizedRestName(routeStop.name)
            val candidateLat = candidate.latitude ?: return false
            val candidateLon = candidate.longitude ?: return false
            val routeStopLat = routeStop.latitude ?: return false
            val routeStopLon = routeStop.longitude ?: return false
            val candidateDirection = normalizeHighwayFacilityDirection(candidate.direction)
                ?: inferHighwayFacilityDirection(candidate.name)
            val routeStopDirection = normalizeHighwayFacilityDirection(routeStop.direction)
                ?: inferHighwayFacilityDirection(routeStop.name)
            val sameDirectionOrBothUnknown = candidateDirection == routeStopDirection
            val sameKnownRestType =
                candidate.type in setOf(HighwayFacilityType.SA, HighwayFacilityType.PA) &&
                    candidate.type == routeStop.type
            val routeProgressClose = kotlin.math.abs(
                (candidate.routeProgressMeters ?: return false) -
                    (routeStop.routeProgressMeters ?: return false)
            ) <= 120.0
            return candidateName.isNotBlank() &&
                candidateName == routeStopName &&
                sameDirectionOrBothUnknown &&
                sameKnownRestType &&
                routeProgressClose &&
                kotlin.math.abs(candidateLat - routeStopLat) <= 0.001 &&
                kotlin.math.abs(candidateLon - routeStopLon) <= 0.001
        }

        // Keep Mapbox's exact route location/name, but retain the OSM-verified amenities
        // when both sources describe the same SA/PA.
        val enrichedRouteRestStops = routeNativeRestStops.map { routeStop ->
            val matchingOsmAreas = osmRestAreas.filter { matchesRouteNativeStop(it, routeStop) }
            val mergedAmenities = (routeStop.amenities + matchingOsmAreas.flatMap { it.amenities })
                .groupBy { it.amenity }
                .map { (_, records) ->
                    records.firstOrNull { it.presence == FacilityPresence.PRESENT }
                        ?: records.firstOrNull { it.presence == FacilityPresence.ABSENT }
                        ?: records.first()
                }
            routeStop.copy(amenities = mergedAmenities)
        }
        val enrichedRouteStopsById = enrichedRouteRestStops.associateBy {
            it.sourceName to it.facilityId
        }
        val unique = collected
            .distinctBy { it.sourceName to it.facilityId }
            .map { facility ->
                if (facility.sourceName == "Mapbox Directions") {
                    enrichedRouteStopsById[facility.sourceName to facility.facilityId] ?: facility
                } else {
                    facility
                }
            }
            .filter { it.routeProgressMeters?.isFinite() == true }
            .filter { facility ->
                if (facility.sourceName == "Mapbox Directions") return@filter true
                val duplicateOfRouteStop = enrichedRouteRestStops.any {
                    matchesRouteNativeStop(facility, it)
                }
                if (duplicateOfRouteStop) return@filter false
                if (facility.sourceName != "HighwayOrderedDS") return@filter true
                val name = normalizedRestName(facility.name)
                val lat = facility.latitude ?: return@filter true
                val lon = facility.longitude ?: return@filter true
                osmRestAreas.none { osm ->
                    val osmName = normalizedRestName(osm.name)
                    val osmLat = osm.latitude ?: return@none false
                    val osmLon = osm.longitude ?: return@none false
                    val sourceDirection = normalizeHighwayFacilityDirection(facility.direction)
                        ?: inferHighwayFacilityDirection(facility.name)
                    val osmDirection = normalizeHighwayFacilityDirection(osm.direction)
                        ?: inferHighwayFacilityDirection(osm.name)
                    // If only one source knows the direction, identity is ambiguous:
                    // keep both records rather than accidentally hiding one carriageway.
                    val sameDirectionOrBothUnknown = sourceDirection == osmDirection
                    // Merge only when both sources independently agree on SA vs PA.
                    val bothRestTypesKnown =
                        facility.type in setOf(HighwayFacilityType.SA, HighwayFacilityType.PA) &&
                            osm.type in setOf(HighwayFacilityType.SA, HighwayFacilityType.PA)
                    val sameKnownRestType = bothRestTypesKnown && facility.type == osm.type
                    name.isNotBlank() && name == osmName &&
                        sameDirectionOrBothUnknown &&
                        sameKnownRestType &&
                        kotlin.math.abs(lat - osmLat) <= 0.006 &&
                        kotlin.math.abs(lon - osmLon) <= 0.006
                }
            }
            .sortedBy { it.routeProgressMeters }

        val message = buildList {
            add("取得元: ${successes.joinToString(", ")}")
            if (failures.isNotEmpty()) add("一部取得失敗: ${failures.joinToString(" / ")}")
            if (successes.any { it == "MapboxRouteRestStopProvider" }) add("Mapbox Directions")
            if (successes.any { it == "OpenStreetMapHighwayProvider" }) add("© OpenStreetMap contributors")
            if (successes.any { it == "MlItHighwayJointProvider" }) add("国土交通省 国土数値情報 N06")
            if (successes.any { it == "HighwayOrderedSapaProvider" }) add("© HighwayOrderedDS (CC BY-SA 3.0・一部位置推定)")
            providerMessages.forEach { add(it) }
        }.joinToString(" / ")

        return HighwayFacilityLookup(
            status = FacilityLookupStatus.AVAILABLE,
            facilities = unique,
            message = message
        )
    }
}

/**
 * Provider composition for AlpineNavi.
 *
 * Uses route-native Mapbox rest stops, MLIT N06 interchange points, the
 * HighwayOrderedDS nationwide supplement, and OSM facilities/amenities.
 * Expressway-company feeds remain disabled until public API availability and
 * reuse permissions are verified.
 */
fun createHighwayFacilityProvider(context: android.content.Context): HighwayFacilityProvider =
    HighwayFacilityRegistry(
        providers = listOf(
            MapboxRouteRestStopProvider(),
            MlItHighwayJointProvider(context),
            HighwayOrderedSapaProvider(context),
            OpenStreetMapHighwayProvider()
        )
    )
