package com.example.alpinenavi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighwayMapFacilityDataTest {
    private fun facility(
        id: String,
        source: String,
        progress: Double? = null,
        longitude: Double = 139.0,
        latitude: Double = 35.0
    ) = HighwayFacility(
        facilityId = id,
        sourceName = source,
        name = id,
        type = HighwayFacilityType.IC,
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
}
