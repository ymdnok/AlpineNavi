package com.example.alpinenavi

/**
 * Uses rest-stop locations already attached to the selected driving route by Mapbox Directions.
 * In Japan, Directions maps service_area to SA and rest_area to PA regardless of amenities.
 */
class MapboxRouteRestStopProvider : HighwayFacilityProvider {
    override suspend fun findAlongRoute(route: Route): HighwayFacilityLookup {
        // Directions may include a rest_stop intersection on a non-motorway leg.
        // The highway panel should only show stops whose route progress falls
        // inside an actual mainline motorway interval.
        val highwayRanges = route.highwayProgressRanges(includeRamps = false)
        val facilities = route.restStops.mapNotNull { stop ->
            if (!stop.alongMeters.isFinite() || stop.alongMeters < 0.0 ||
                highwayRanges.none { stop.alongMeters in it }
            ) return@mapNotNull null
            val sourceType = when (stop.sourceType) {
                "service_area" -> "service_area"
                "rest_area" -> "rest_area"
                else -> return@mapNotNull null
            }
            val inferredType = highwayRestAreaTypeFromName(stop.name)
            val type = when (inferredType) {
                HighwayFacilityType.SA -> HighwayFacilityType.SA
                HighwayFacilityType.PA -> HighwayFacilityType.PA
                else -> if (sourceType == "service_area") {
                    HighwayFacilityType.SA
                } else {
                    HighwayFacilityType.PA
                }
            }
            val name = stop.name.trim().ifBlank { "名称未登録" }
            val lat = stop.location.latitude()
            val lon = stop.location.longitude()
            if (!lat.isFinite() || !lon.isFinite() ||
                lat !in -90.0..90.0 || lon !in -180.0..180.0
            ) return@mapNotNull null

            HighwayFacility(
                facilityId = "DIRECTIONS:${sourceType}:${name}:${(lon * 1_000_000.0).toLong()}:${(lat * 1_000_000.0).toLong()}",
                sourceName = "Mapbox Directions",
                name = name,
                direction = inferHighwayFacilityDirection(name),
                type = type,
                latitude = lat,
                longitude = lon,
                routeProgressMeters = stop.alongMeters,
                sourceUrl = "https://docs.mapbox.com/api/navigation/directions/"
            )
        }.distinctBy { it.sourceName to it.facilityId }
            .sortedBy { it.routeProgressMeters }

        return HighwayFacilityLookup(
            status = FacilityLookupStatus.AVAILABLE,
            facilities = facilities,
            message = "Mapbox Directions ルート休憩施設データ"
        )
    }
}
