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

}
