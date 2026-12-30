package com.example.alpinenavi

import com.mapbox.geojson.Point
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighwayFacilityRegistryTest {
    private val route = Route(
        pts = listOf(Point.fromLngLat(139.0, 35.0), Point.fromLngLat(139.1, 35.0)),
        sec = 300.0,
        meters = 9000.0,
        steps = emptyList(),
        dest = ""
    )

    private fun facility(
        id: String,
        source: String,
        name: String,
        type: HighwayFacilityType,
        progress: Double,
        longitude: Double = 139.05,
        direction: String? = null,
        amenities: List<HighwayAmenityInfo> = emptyList()
    ) = HighwayFacility(
        facilityId = id,
        sourceName = source,
        name = name,
        direction = direction,
        type = type,
        latitude = 35.0,
        longitude = longitude,
        routeProgressMeters = progress,
        amenities = amenities
    )

    private fun provider(result: HighwayFacilityLookup) = object : HighwayFacilityProvider {
        override suspend fun findAlongRoute(route: Route) = result
    }

    @Test
    fun successfulProviderResultsSurviveAnotherProviderFailure() = runBlocking {
        val valid = facility(
            id = "N06:kawagoe",
            source = "MLIT N06",
            name = "川越IC",
            type = HighwayFacilityType.IC,
            progress = 1200.0
        )
        val registry = HighwayFacilityRegistry(
            listOf(
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(valid))),
                provider(HighwayFacilityLookup(FacilityLookupStatus.FAILED, message = "temporary failure"))
            )
        )

        val result = registry.findAlongRoute(route)

        assertEquals(FacilityLookupStatus.AVAILABLE, result.status)
        assertEquals(listOf("N06:kawagoe"), result.facilities.map { it.facilityId })
        assertTrue(result.message.orEmpty().contains("一部取得失敗"))
    }

    @Test
    fun mapboxRestStopKeepsMapboxPositionAndOsmAmenitiesWithoutDuplicate() = runBlocking {
        val mapbox = facility(
            id = "DIRECTIONS:ebina",
            source = "Mapbox Directions",
            name = "海老名SA",
            type = HighwayFacilityType.SA,
            progress = 5000.0
        )
        val osm = facility(
            id = "node/ebina",
            source = "OpenStreetMap",
            name = "海老名SA",
            type = HighwayFacilityType.SA,
            progress = 5050.0,
            longitude = 139.0501,
            amenities = listOf(
                HighwayAmenityInfo(
                    amenity = HighwayAmenity.GAS_STATION,
                    presence = FacilityPresence.PRESENT,
                    sourceName = "OpenStreetMap",
                    sourceUrl = "https://www.openstreetmap.org/node/1"
                )
            )
        )
        val registry = HighwayFacilityRegistry(
            listOf(
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(mapbox))),
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(osm)))
            )
        )

        val result = registry.findAlongRoute(route)

        assertEquals(1, result.facilities.size)
        val merged = result.facilities.single()
        assertEquals("Mapbox Directions", merged.sourceName)
        assertEquals(5000.0, merged.routeProgressMeters!!, 0.0)
        assertEquals(listOf(HighwayAmenity.GAS_STATION), merged.visibleAmenities())
    }

    @Test
    fun highwayOrderedRecordIsDroppedWhenOsmConfirmsSameRestArea() = runBlocking {
        val osm = facility(
            id = "way/ebina",
            source = "OpenStreetMap",
            name = "海老名SA",
            type = HighwayFacilityType.SA,
            progress = 5000.0
        )
        val supplement = facility(
            id = "HODS:ebina",
            source = "HighwayOrderedDS",
            name = "海老名SA",
            type = HighwayFacilityType.SA,
            progress = 5040.0,
            longitude = 139.0501
        )
        val registry = HighwayFacilityRegistry(
            listOf(
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(osm))),
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(supplement)))
            )
        )

        val result = registry.findAlongRoute(route)

        assertEquals(listOf("OpenStreetMap"), result.facilities.map { it.sourceName })
        assertEquals(listOf("way/ebina"), result.facilities.map { it.facilityId })
    }

    @Test
    fun smartIcTypeDifferenceAcrossProvidersIsDeduplicatedInFavorOfMlit() = runBlocking {
        val mlit = facility(
            id = "N06:miyoshi",
            source = "MLIT N06",
            name = "三芳スマートIC",
            type = HighwayFacilityType.SMART_IC,
            progress = 12000.0
        )
        val osm = facility(
            id = "node/miyoshi",
            source = "OpenStreetMap",
            name = "三芳スマートIC",
            type = HighwayFacilityType.IC,
            progress = 12040.0,
            longitude = 139.0501
        )
        val registry = HighwayFacilityRegistry(
            listOf(
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(mlit))),
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(osm)))
            )
        )

        val result = registry.findAlongRoute(route)

        assertEquals(1, result.facilities.size)
        assertEquals("MLIT N06", result.facilities.single().sourceName)
        assertEquals(HighwayFacilityType.SMART_IC, result.facilities.single().type)
    }

    @Test
    fun sameNamedJunctionAtDifferentRouteProgressIsNotMerged() = runBlocking {
        val first = facility(
            id = "N06:kawagoe-a",
            source = "MLIT N06",
            name = "川越IC",
            type = HighwayFacilityType.IC,
            progress = 1200.0
        )
        val second = facility(
            id = "node/kawagoe-b",
            source = "OpenStreetMap",
            name = "川越インターチェンジ",
            type = HighwayFacilityType.IC,
            progress = 1550.0,
            longitude = 139.0501
        )
        val registry = HighwayFacilityRegistry(
            listOf(
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(first))),
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(second)))
            )
        )

        val result = registry.findAlongRoute(route)

        assertEquals(2, result.facilities.size)
        assertEquals(
            listOf(1200.0, 1550.0),
            result.facilities.map { it.routeProgressMeters }
        )
    }

    @Test
    fun oppositeDirectionSupplementalRestAreaIsNotDeduplicated() = runBlocking {
        val osm = facility(
            id = "way/ebina-up",
            source = "OpenStreetMap",
            name = "海老名SA",
            type = HighwayFacilityType.SA,
            progress = 5000.0,
            direction = "上り"
        )
        val supplement = facility(
            id = "HODS:ebina-down",
            source = "HighwayOrderedDS",
            name = "海老名SA",
            type = HighwayFacilityType.SA,
            progress = 5000.0,
            direction = "下り"
        )
        val registry = HighwayFacilityRegistry(
            listOf(
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(osm))),
                provider(HighwayFacilityLookup(FacilityLookupStatus.AVAILABLE, listOf(supplement)))
            )
        )

        val result = registry.findAlongRoute(route)

        assertEquals(2, result.facilities.size)
        assertEquals(
            setOf("OpenStreetMap", "HighwayOrderedDS"),
            result.facilities.map { it.sourceName }.toSet()
        )
    }


    @Test
    fun duplicateOsmRestAreaObjectsMergeAmenitiesWithoutMergingOtherDirections() = runBlocking {
        val sitePolygon = facility(
            id = "way/ebina",
            source = "OpenStreetMap",
            name = "海老名サービスエリア",
            type = HighwayFacilityType.SA,
            progress = 5000.0,
            longitude = 139.05,
            direction = null,
            amenities = listOf(
                HighwayAmenityInfo(
                    amenity = HighwayAmenity.GAS_STATION,
                    presence = FacilityPresence.PRESENT,
                    sourceName = "OpenStreetMap",
                    sourceUrl = "https://www.openstreetmap.org/way/ebina"
                )
            )
        )
        val serviceNode = facility(
            id = "node/ebina",
            source = "OpenStreetMap",
            name = "海老名サービスエリア",
            type = HighwayFacilityType.SA,
            progress = 5050.0,
            longitude = 139.0501,
            direction = "上り",
            amenities = listOf(
                HighwayAmenityInfo(
                    amenity = HighwayAmenity.RESTROOM,
                    presence = FacilityPresence.PRESENT,
                    sourceName = "OpenStreetMap",
                    sourceUrl = "https://www.openstreetmap.org/node/ebina"
                )
            )
        )
        val opposite = facility(
            id = "way/ebina-down",
            source = "OpenStreetMap",
            name = "海老名SA",
            type = HighwayFacilityType.SA,
            progress = 5020.0,
            longitude = 139.0501,
            direction = "下り"
        )
        val result = HighwayFacilityRegistry(
            listOf(
                provider(
                    HighwayFacilityLookup(
                        FacilityLookupStatus.AVAILABLE,
                        listOf(sitePolygon, serviceNode, opposite)
                    )
                )
            )
        ).findAlongRoute(route)

        assertEquals(2, result.facilities.size)
        val mergedUp = result.facilities.first { it.direction == "上り" }
        assertEquals("node/ebina", mergedUp.facilityId)
        assertEquals(
            setOf(HighwayAmenity.GAS_STATION, HighwayAmenity.RESTROOM),
            mergedUp.visibleAmenities().toSet()
        )
        assertTrue(result.facilities.any { it.facilityId == "way/ebina-down" })
    }

    @Test
    fun providerCancellationPropagatesToRouteLookupCaller() = runBlocking {
        val cancellingProvider = object : HighwayFacilityProvider {
            override suspend fun findAlongRoute(route: Route): HighwayFacilityLookup {
                throw kotlinx.coroutines.CancellationException("route changed")
            }
        }
        val registry = HighwayFacilityRegistry(listOf(cancellingProvider))
        var cancellationPropagated = false

        try {
            registry.findAlongRoute(route)
        } catch (_: kotlinx.coroutines.CancellationException) {
            cancellationPropagated = true
        }

        assertTrue(cancellationPropagated)
    }

    @Test
    fun noConfiguredProvidersReturnsNotConfigured() = runBlocking {
        val result = HighwayFacilityRegistry(emptyList()).findAlongRoute(route)

        assertEquals(FacilityLookupStatus.NOT_CONFIGURED, result.status)
        assertTrue(result.facilities.isEmpty())
    }

    @Test
    fun unnamedMapboxRestStopKeepsAReadableFallbackName() {
        assertEquals("名称未登録", normalizeMapboxRestStopName(null))
        assertEquals("名称未登録", normalizeMapboxRestStopName("   "))
        assertEquals("狭山SA", normalizeMapboxRestStopName("  狭山SA  "))
    }

    @Test
    fun mapboxRestStopsOutsideMotorwaySectionsAreExcluded() = runBlocking {
        val start = Point.fromLngLat(139.0, 35.0)
        val end = Point.fromLngLat(139.1, 35.0)
        val selectedRoute = Route(
            pts = listOf(start, end),
            sec = 300.0,
            meters = 9000.0,
            steps = listOf(
                Step(text = "一般道", loc = start, along = 0.0, highway = false),
                Step(text = "高速道路", loc = start, along = 1000.0, highway = true),
                Step(text = "一般道へ", loc = end, along = 8000.0, highway = false)
            ),
            dest = "",
            cum = listOf(0.0, 9000.0),
            restStops = listOf(
                RouteRestStop(
                    name = "高速道路SA",
                    sourceType = "service_area",
                    location = Point.fromLngLat(139.04, 35.0),
                    alongMeters = 4000.0
                ),
                RouteRestStop(
                    name = "一般道PA",
                    sourceType = "rest_area",
                    location = Point.fromLngLat(139.09, 35.0),
                    alongMeters = 8500.0
                ),
                RouteRestStop(
                    name = "",
                    sourceType = "rest_area",
                    location = Point.fromLngLat(139.06, 35.0),
                    alongMeters = 6000.0
                )
            )
        )

        val result = MapboxRouteRestStopProvider().findAlongRoute(selectedRoute)

        assertEquals(
            listOf("高速道路SA", "名称未登録"),
            result.facilities.map { it.name }
        )
        assertEquals(listOf(4000.0, 6000.0), result.facilities.map { it.routeProgressMeters })
    }

}
