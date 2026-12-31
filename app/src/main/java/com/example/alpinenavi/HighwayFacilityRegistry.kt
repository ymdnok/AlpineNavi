package com.example.alpinenavi

/**
 * Collapse duplicate OSM objects for one physical SA/PA (for example a service
 * site polygon plus a separately mapped node). Keep opposite carriageways and
 * route-separated facilities independent; merge only confirmed amenity records.
 */
internal fun deduplicateSameSourceHighwayRestAreas(
    facilities: List<HighwayFacility>,
    maxRouteProgressDeltaMeters: Double = 120.0
): List<HighwayFacility> {
    if (!maxRouteProgressDeltaMeters.isFinite() || maxRouteProgressDeltaMeters < 0.0) {
        return facilities
    }
    val orderedFacilities = facilities.withIndex()
        .sortedWith(
            compareBy<IndexedValue<HighwayFacility>>(
                { entry ->
                    val facility = entry.value
                    val hasDirection =
                        normalizeHighwayFacilityDirection(facility.direction) != null ||
                            inferHighwayFacilityDirection(facility.name) != null
                    if (hasDirection) 0 else 1
                },
                { it.value.routeProgressMeters ?: Double.MAX_VALUE },
                { it.index }
            )
        )
        .map { it.value }
    val result = ArrayList<HighwayFacility>(facilities.size)
    for (facility in orderedFacilities) {
        if (facility.sourceName != "OpenStreetMap" ||
            facility.type !in setOf(
                HighwayFacilityType.SA,
                HighwayFacilityType.PA,
                HighwayFacilityType.REST_AREA
            )
        ) {
            result += facility
            continue
        }
        val progress = facility.routeProgressMeters
        if (progress == null) {
            result += facility
            continue
        }
        val duplicateIndexes = result.indices.filter { index ->
            val existing = result[index]
            existing.sourceName == "OpenStreetMap" &&
                existing.type in setOf(
                    HighwayFacilityType.SA,
                    HighwayFacilityType.PA,
                    HighwayFacilityType.REST_AREA
                ) &&
                existing.routeProgressMeters?.let {
                    kotlin.math.abs(it - progress) <= maxRouteProgressDeltaMeters
                } == true &&
                areSameHighwayRestAreas(existing, facility, maxCoordinateDelta = 0.001)
        }
        val nodeDuplicateIndexes = duplicateIndexes.filter {
            result[it].facilityId.startsWith("node/")
        }
        val candidateIndexes = if (nodeDuplicateIndexes.isNotEmpty()) {
            nodeDuplicateIndexes
        } else {
            duplicateIndexes
        }
        val candidateDirections = candidateIndexes.map { index ->
            val candidate = result[index]
            normalizeHighwayFacilityDirection(candidate.direction)
                ?: inferHighwayFacilityDirection(candidate.name)
        }.distinct()
        // If multiple side-specific anchors disagree, preserve the directionless
        // record instead of attaching its amenities to the wrong carriageway.
        val duplicateIndex = if (candidateDirections.size > 1) {
            -1
        } else {
            candidateIndexes.minByOrNull { index ->
                kotlin.math.abs((result[index].routeProgressMeters ?: progress) - progress)
            } ?: -1
        }
        if (duplicateIndex < 0) {
            result += facility
            continue
        }

        val existing = result[duplicateIndex]
        val existingHasDirection =
            normalizeHighwayFacilityDirection(existing.direction) != null ||
                inferHighwayFacilityDirection(existing.name) != null
        val facilityHasDirection =
            normalizeHighwayFacilityDirection(facility.direction) != null ||
                inferHighwayFacilityDirection(facility.name) != null
        val preferred = when {
            facilityHasDirection && !existingHasDirection -> facility
            existingHasDirection && !facilityHasDirection -> existing
            facility.amenities.size > existing.amenities.size -> facility
            facility.name.length > existing.name.length &&
                facility.amenities.size >= existing.amenities.size -> facility
            else -> existing
        }
        val amenities = (existing.amenities + facility.amenities)
            .groupBy { it.amenity }
            .map { (_, records) ->
                records.firstOrNull { it.presence == FacilityPresence.PRESENT }
                    ?: records.firstOrNull { it.presence == FacilityPresence.ABSENT }
                    ?: records.first()
            }
        result[duplicateIndex] = preferred.copy(
            amenities = amenities,
            roadName = preferred.roadName?.takeIf { it.isNotBlank() }
                ?: existing.roadName?.takeIf { it.isNotBlank() }
                ?: facility.roadName?.takeIf { it.isNotBlank() }
        )
    }
    return result.sortedBy { it.routeProgressMeters ?: Double.MAX_VALUE }
}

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
            val result = try {
                provider.findAlongRoute(route)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                HighwayFacilityLookup(
                    status = FacilityLookupStatus.FAILED,
                    message = error.message ?: error.javaClass.simpleName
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

        // Prefer route-native Mapbox rest-stop positions, merge matching OSM amenities,
        // and remove only independently verified duplicate supplemental records.
        val osmRestAreas = collected.filter {
            it.sourceName == "OpenStreetMap" &&
                it.type in setOf(HighwayFacilityType.SA, HighwayFacilityType.PA, HighwayFacilityType.REST_AREA) &&
                it.latitude != null && it.longitude != null
        }
        val routeNativeRestStops = collected.filter {
            it.sourceName == "Mapbox Directions" &&
                it.type in setOf(HighwayFacilityType.SA, HighwayFacilityType.PA) &&
                normalizeHighwayRestAreaNameForMatch(it.name).isNotBlank() &&
                it.latitude != null && it.longitude != null &&
                it.routeProgressMeters?.isFinite() == true
        }

        fun matchesRouteNativeStop(candidate: HighwayFacility, routeStop: HighwayFacility): Boolean {
            if (!areSameHighwayRestAreas(candidate, routeStop, maxCoordinateDelta = 0.001) &&
                !areSameHighwayRestAreasWhenNameMissing(
                    candidate,
                    routeStop,
                    maxCoordinateDelta = 0.001
                )
            ) return false
            val candidateProgress = candidate.routeProgressMeters ?: return false
            val routeStopProgress = routeStop.routeProgressMeters ?: return false
            return kotlin.math.abs(candidateProgress - routeStopProgress) <= 120.0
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
                val facilityProgress = facility.routeProgressMeters ?: return@filter true
                osmRestAreas.none { osm ->
                    val osmProgress = osm.routeProgressMeters ?: return@none false
                    // Drop the supplemental point only when OSM confirms the same
                    // named, typed, directed facility at the same route position.
                    // Keep unrelated OSM facilities and records with unknown progress.
                    areSameHighwayRestAreas(facility, osm, maxCoordinateDelta = 0.001) &&
                        kotlin.math.abs(facilityProgress - osmProgress) <= 120.0
                }
            }
            .sortedBy { it.routeProgressMeters }

        val deduplicatedRestAreas = deduplicateSameSourceHighwayRestAreas(unique)

        // OSM motorway_junction points and MLIT N06 junction points often describe
        // the same IC/JCT. Keep one route item when the independent sources agree
        // on name, direction, coordinates and route progress; prefer MLIT's type
        // (so SMART_IC remains distinguishable) while retaining OSM road-name data.
        val deduplicated = ArrayList<HighwayFacility>(deduplicatedRestAreas.size)
        for (facility in deduplicatedRestAreas) {
            val isJunction = facility.type in setOf(
                HighwayFacilityType.IC,
                HighwayFacilityType.SMART_IC,
                HighwayFacilityType.JCT
            )
            if (!isJunction) {
                deduplicated += facility
                continue
            }
            val duplicateIndex = deduplicated.indexOfFirst { existing ->
                areSameHighwayJunctions(existing, facility)
            }
            if (duplicateIndex < 0) {
                deduplicated += facility
            } else {
                val existing = deduplicated[duplicateIndex]
                val preferred = when {
                    facility.sourceName == "MLIT N06" -> facility
                    existing.sourceName == "MLIT N06" -> existing
                    else -> existing
                }
                val other = if (preferred === facility) existing else facility
                deduplicated[duplicateIndex] = preferred.copy(
                    roadName = preferred.roadName?.takeIf { it.isNotBlank() }
                        ?: other.roadName?.takeIf { it.isNotBlank() }
                )
            }
        }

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
            facilities = deduplicated,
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
private class PreloadedHighwayFacilityProvider(
    private val lookup: HighwayFacilityLookup
) : HighwayFacilityProvider {
    override suspend fun findAlongRoute(route: Route): HighwayFacilityLookup = lookup
}

fun createHighwayFacilityProvider(
    context: android.content.Context,
    preloadedLocalLookup: HighwayFacilityLookup? = null
): HighwayFacilityProvider {
    val providers: List<HighwayFacilityProvider> = if (preloadedLocalLookup == null) {
        listOf(
            MapboxRouteRestStopProvider(),
            MlItHighwayJointProvider(context),
            HighwayOrderedSapaProvider(context),
            OpenStreetMapHighwayProvider()
        )
    } else {
        // MainActivity already ran the fast on-device providers and displayed their
        // results. Reuse that exact lookup and spend the remaining network budget
        // only on OSM enrichment instead of matching national data a second time.
        listOf(
            PreloadedHighwayFacilityProvider(preloadedLocalLookup),
            OpenStreetMapHighwayProvider()
        )
    }
    return HighwayFacilityRegistry(providers)
}
