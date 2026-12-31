package com.example.alpinenavi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HighwayMapFacilityDataTest {
    private fun facility(
        id: String,
        source: String,
        progress: Double? = null,
        longitude: Double = 139.0,
        latitude: Double = 35.0,
        name: String = id,
        direction: String? = null,
        type: HighwayFacilityType = HighwayFacilityType.IC
    ) = HighwayFacility(
        facilityId = id,
        sourceName = source,
        name = name,
        direction = direction,
        type = type,
        latitude = latitude,
        longitude = longitude,
        routeProgressMeters = progress
    )

    @Test
    fun routeMatchedFacilitiesWinOverCloserStaticLabels() {
        val nearbyStatic = facility("static-near", "MLIT N06")
        val upcomingRouteFacility = facility(
            id = "route-facility",
            source = "OpenStreetMap",
            progress = 1800.0,
            longitude = 139.0002,
            latitude = 35.0002
        )

        val visible = filterMapHighwayFacilitiesToViewport(
            facilities = listOf(nearbyStatic, upcomingRouteFacility),
            centerLongitude = 139.0,
            centerLatitude = 35.0,
            zoom = 15.0,
            widthPixels = 1000,
            heightPixels = 800,
            maxResults = 1
        )

        assertEquals(listOf("route-facility"), visible.map { it.facilityId })
    }

    @Test
    fun viewportRejectsOutOfRangeCenterCoordinates() {
        val facilities = listOf(facility("near", "MLIT N06"))

        val invalidLatitude = filterMapHighwayFacilitiesToViewport(
            facilities = facilities,
            centerLongitude = 139.0,
            centerLatitude = 91.0,
            zoom = 15.0,
            widthPixels = 1000,
            heightPixels = 800
        )
        val invalidLongitude = filterMapHighwayFacilitiesToViewport(
            facilities = facilities,
            centerLongitude = 181.0,
            centerLatitude = 35.0,
            zoom = 15.0,
            widthPixels = 1000,
            heightPixels = 800
        )

        assertTrue(invalidLatitude.isEmpty())
        assertTrue(invalidLongitude.isEmpty())
    }

    @Test
    fun viewportLimitRejectsNonPositiveValuesWithoutThrowing() {
        val visible = filterMapHighwayFacilitiesToViewport(
            facilities = listOf(facility("near", "MLIT N06")),
            centerLongitude = 139.0,
            centerLatitude = 35.0,
            zoom = 15.0,
            widthPixels = 1000,
            heightPixels = 800,
            maxResults = 0
        )

        assertTrue(visible.isEmpty())
    }

    @Test
    fun viewportBoundsExpandForMapBearing() {
        val centerLongitude = 139.0
        val centerLatitude = 35.0
        val worldSize = 512.0 * Math.pow(2.0, 15.0)
        val point = facility(
            id = "rotated-visible",
            source = "MLIT N06",
            longitude = centerLongitude + 600.0 * 360.0 / worldSize
        )

        val rotated = filterMapHighwayFacilitiesToViewport(
            facilities = listOf(point),
            centerLongitude = centerLongitude,
            centerLatitude = centerLatitude,
            zoom = 15.0,
            widthPixels = 500,
            heightPixels = 1200,
            bearingDegrees = 90.0
        )
        val unrotated = filterMapHighwayFacilitiesToViewport(
            facilities = listOf(point),
            centerLongitude = centerLongitude,
            centerLatitude = centerLatitude,
            zoom = 15.0,
            widthPixels = 500,
            heightPixels = 1200,
            bearingDegrees = 0.0
        )

        assertEquals(listOf("rotated-visible"), rotated.map { it.facilityId })
        assertTrue(unrotated.isEmpty())
    }

    @Test
    fun viewportBoundsExpandForTiltedMapGroundFootprint() {
        val centerLongitude = 139.0
        val centerLatitude = 35.0
        val worldSize = 512.0 * Math.pow(2.0, 15.0)
        val latitudeRad = Math.toRadians(centerLatitude)
        val centerY = (1.0 - Math.log(Math.tan(latitudeRad) + 1.0 / Math.cos(latitudeRad)) / Math.PI) *
            0.5 * worldSize
        val targetY = centerY - 1000.0
        val mercator = Math.PI * (1.0 - 2.0 * targetY / worldSize)
        val targetLatitude = Math.toDegrees(Math.atan(Math.sinh(mercator)))
        val point = facility(
            id = "tilted-visible",
            source = "MLIT N06",
            latitude = targetLatitude
        )

        val tilted = filterMapHighwayFacilitiesToViewport(
            facilities = listOf(point),
            centerLongitude = centerLongitude,
            centerLatitude = centerLatitude,
            zoom = 15.0,
            widthPixels = 1000,
            heightPixels = 1000,
            pitchDegrees = 55.0
        )
        val flat = filterMapHighwayFacilitiesToViewport(
            facilities = listOf(point),
            centerLongitude = centerLongitude,
            centerLatitude = centerLatitude,
            zoom = 15.0,
            widthPixels = 1000,
            heightPixels = 1000,
            pitchDegrees = 0.0
        )

        assertEquals(listOf("tilted-visible"), tilted.map { it.facilityId })
        assertTrue(flat.isEmpty())
    }

    @Test
    fun routeProgressIsMergedIntoExistingStaticLabelWithoutDuplicate() {
        val staticFacility = facility(
            id = "N06:kawagoe",
            source = "MLIT N06",
            longitude = 139.0,
            latitude = 35.0,
            name = "川越IC"
        )
        val routeFacility = facility(
            id = "OSM:kawagoe",
            source = "OpenStreetMap",
            progress = 4200.0,
            longitude = 139.0001,
            latitude = 35.0001,
            name = "川越IC"
        )

        val merged = mergeRouteMatchedMapHighwayFacilities(
            staticFacilities = listOf(staticFacility),
            routeFacilities = listOf(routeFacility)
        )

        assertEquals(1, merged.size)
        assertEquals("MLIT N06", merged.single().sourceName)
        assertEquals(4200.0, merged.single().routeProgressMeters!!, 0.0)
    }

    @Test
    fun routeDirectionalJunctionPromotesNearIdenticalStaticRecordWithoutDirection() {
        val staticFacility = facility(
            id = "N06:kawagoe",
            source = "MLIT N06",
            name = "川越IC",
            direction = null,
            longitude = 139.0
        )
        val routeFacility = facility(
            id = "OSM:kawagoe-up",
            source = "OpenStreetMap",
            name = "川越インターチェンジ（上り）",
            direction = "上り",
            progress = 4200.0,
            longitude = 139.0001
        )

        val merged = mergeRouteMatchedMapHighwayFacilities(
            staticFacilities = listOf(staticFacility),
            routeFacilities = listOf(routeFacility)
        )

        assertEquals(1, merged.size)
        assertEquals("N06:kawagoe", merged.single().facilityId)
        assertEquals(4200.0, merged.single().routeProgressMeters!!, 0.0)
    }

    @Test
    fun unmatchedRouteFacilityIsAddedAlongsideStaticLabels() {
        val staticFacility = facility("static", "MLIT N06")
        val routeFacility = facility(
            id = "route",
            source = "OpenStreetMap",
            progress = 1200.0,
            longitude = 139.01,
            latitude = 35.01
        )

        val merged = mergeRouteMatchedMapHighwayFacilities(
            staticFacilities = listOf(staticFacility),
            routeFacilities = listOf(routeFacility)
        )

        assertEquals(setOf("static", "route"), merged.map { it.facilityId }.toSet())
    }

    @Test
    fun oppositeDirectionSaPaRecordsRemainSeparateOnMap() {
        val staticUp = facility(
            id = "HODS:ebina-up",
            source = "HighwayOrderedDS",
            name = "海老名SA",
            progress = null,
            direction = "上り",
            type = HighwayFacilityType.SA
        )
        val routeDown = facility(
            id = "OSM:ebina-down",
            source = "OpenStreetMap",
            name = "海老名SA",
            progress = 4200.0,
            direction = "下り",
            type = HighwayFacilityType.SA
        )

        val merged = mergeRouteMatchedMapHighwayFacilities(
            staticFacilities = listOf(staticUp),
            routeFacilities = listOf(routeDown)
        )

        assertEquals(2, merged.size)
        assertEquals(setOf("上り", "下り"), merged.map { it.direction }.toSet())
    }

    @Test
    fun smartIcRouteMatchDoesNotPromoteOrdinaryIcStaticLabel() {
        val staticOrdinaryIc = facility(
            id = "N06:miyoshi-ordinary",
            source = "MLIT N06",
            name = "三芳IC",
            progress = null,
            direction = null,
            type = HighwayFacilityType.IC
        )
        val routeSmartIc = facility(
            id = "OSM:miyoshi-smart",
            source = "OpenStreetMap",
            name = "三芳スマートIC",
            progress = 4200.0,
            longitude = 139.0001,
            latitude = 35.0001,
            direction = null,
            type = HighwayFacilityType.SMART_IC
        )

        val merged = mergeRouteMatchedMapHighwayFacilities(
            staticFacilities = listOf(staticOrdinaryIc),
            routeFacilities = listOf(routeSmartIc)
        )

        assertEquals(2, merged.size)
        assertNull(merged.first { it.facilityId == "N06:miyoshi-ordinary" }.routeProgressMeters)
        assertEquals(
            4200.0,
            merged.first { it.facilityId == "OSM:miyoshi-smart" }.routeProgressMeters!!,
            0.0
        )
    }

    @Test
    fun oppositeDirectionIcRecordsRemainSeparateOnMap() {
        val staticUp = facility(
            id = "N06:kawagoe-up",
            source = "MLIT N06",
            name = "川越IC",
            direction = "上り",
            type = HighwayFacilityType.IC
        )
        val routeDown = facility(
            id = "OSM:kawagoe-down",
            source = "OpenStreetMap",
            name = "川越インターチェンジ",
            progress = 4200.0,
            direction = "下り",
            type = HighwayFacilityType.IC
        )

        val merged = mergeRouteMatchedMapHighwayFacilities(
            staticFacilities = listOf(staticUp),
            routeFacilities = listOf(routeDown)
        )

        assertEquals(2, merged.size)
        assertEquals(setOf("上り", "下り"), merged.map { it.direction }.toSet())
    }


    @Test
    fun oneRouteFacilityPromotesOnlyTheNearestStaticRecord() {
        val firstStatic = facility(
            id = "HODS:ebina-up",
            source = "HighwayOrderedDS",
            progress = null,
            longitude = 139.0500,
            name = "海老名SA",
            type = HighwayFacilityType.SA
        )
        val secondStatic = facility(
            id = "HODS:ebina-down",
            source = "HighwayOrderedDS",
            progress = null,
            longitude = 139.0505,
            name = "海老名SA",
            type = HighwayFacilityType.SA
        )
        val routeFacility = facility(
            id = "OSM:ebina",
            source = "OpenStreetMap",
            progress = 5000.0,
            longitude = 139.0501,
            name = "海老名SA",
            type = HighwayFacilityType.SA
        )

        val merged = mergeRouteMatchedMapHighwayFacilities(
            staticFacilities = listOf(firstStatic, secondStatic),
            routeFacilities = listOf(routeFacility)
        )

        assertEquals(2, merged.size)
        assertEquals(5000.0, merged[0].routeProgressMeters!!, 0.0)
        assertNull(merged[1].routeProgressMeters)
    }


    @Test
    fun ambiguousRestAreaDoesNotCrowdKnownSaOutOfViewportLimit() {
        val ambiguous = facility(
            id = "unknown",
            source = "OpenStreetMap",
            name = "海老名SA/PA",
            type = HighwayFacilityType.REST_AREA
        )
        val knownSa = facility(
            id = "known-sa",
            source = "HighwayOrderedDS",
            name = "海老名SA",
            type = HighwayFacilityType.SA,
            longitude = 139.0002
        )

        val visible = filterMapHighwayFacilitiesToViewport(
            facilities = listOf(ambiguous, knownSa),
            centerLongitude = 139.0,
            centerLatitude = 35.0,
            zoom = 15.0,
            widthPixels = 1000,
            heightPixels = 800,
            maxResults = 1
        )

        assertEquals(listOf("known-sa"), visible.map { it.facilityId })
    }

    @Test
    fun unnamedRouteRestStopCanBeSelectedThroughItsPromotedNamedMapLabel() {
        val namedMapLabel = facility(
            id = "HODS:ebina-up",
            source = "HighwayOrderedDS",
            progress = 5000.0,
            longitude = 139.0501,
            latitude = 35.4001,
            name = "海老名SA",
            direction = "上り",
            type = HighwayFacilityType.SA
        )
        val unnamedRouteStop = facility(
            id = "DIRECTIONS:ebina",
            source = "Mapbox Directions",
            progress = 5050.0,
            longitude = 139.0501,
            latitude = 35.4001,
            name = "名称未登録",
            direction = "上り",
            type = HighwayFacilityType.SA
        )

        assertTrue(areSameHighwayFacilitiesForMapSelection(unnamedRouteStop, namedMapLabel))
    }

    @Test
    fun unnamedRouteRestStopCannotSelectARecordFarAwayAlongTheRoute() {
        val namedMapLabel = facility(
            id = "HODS:ebina-up",
            source = "HighwayOrderedDS",
            progress = 5000.0,
            longitude = 139.0501,
            latitude = 35.4001,
            name = "海老名SA",
            direction = "上り",
            type = HighwayFacilityType.SA
        )
        val unnamedRouteStop = facility(
            id = "DIRECTIONS:ebina-next",
            source = "Mapbox Directions",
            progress = 5300.0,
            longitude = 139.0501,
            latitude = 35.4001,
            name = "名称未登録",
            direction = "上り",
            type = HighwayFacilityType.SA
        )

        assertTrue(!areSameHighwayFacilitiesForMapSelection(unnamedRouteStop, namedMapLabel))
    }

    @Test
    fun unnamedRouteRestStopDoesNotSelectTheOppositeCarriageway() {
        val namedMapLabel = facility(
            id = "HODS:ebina-up",
            source = "HighwayOrderedDS",
            progress = 5000.0,
            longitude = 139.0501,
            latitude = 35.4001,
            name = "海老名SA",
            direction = "上り",
            type = HighwayFacilityType.SA
        )
        val unnamedRouteStop = facility(
            id = "DIRECTIONS:ebina-down",
            source = "Mapbox Directions",
            progress = 5000.0,
            longitude = 139.0501,
            latitude = 35.4001,
            name = "名称未登録",
            direction = "下り",
            type = HighwayFacilityType.SA
        )

        assertTrue(!areSameHighwayFacilitiesForMapSelection(unnamedRouteStop, namedMapLabel))
    }


}
