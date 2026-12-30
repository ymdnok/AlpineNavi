package com.example.alpinenavi

import com.mapbox.geojson.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighwayFacilityRouteMatchingTest {
    private val route = Route(
        pts = listOf(
            Point.fromLngLat(139.0, 35.0),
            Point.fromLngLat(139.01, 35.0)
        ),
        sec = 60.0,
        meters = 900.0,
        steps = emptyList(),
        dest = "",
        cum = listOf(0.0, 900.0)
    )

    private fun facility(
        id: String,
        longitude: Double,
        latitude: Double = 35.0
    ) = HighwayFacility(
        facilityId = id,
        sourceName = "test",
        name = id,
        type = HighwayFacilityType.SA,
        latitude = latitude,
        longitude = longitude
    )

    @Test
    fun routeMatchingAssignsAlongProgressOnlyInsideAllowedHighwayRanges() {
        val inside = facility("inside", longitude = 139.008)
        val outsideSection = facility("outside-section", longitude = 139.002)

        val matched = matchFacilitiesToRoute(
            facilities = listOf(inside, outsideSection),
            route = route,
            maxDistanceMeters = 250.0,
            allowedProgressRanges = listOf(600.0..900.0)
        )

        assertEquals(listOf("inside"), matched.map { it.facilityId })
        assertTrue(matched.single().routeProgressMeters!! in 600.0..900.0)
    }

    @Test
    fun routeMatchingRejectsFacilityOnNearbyParallelRoad() {
        val parallelRoadFacility = facility(
            id = "parallel-road",
            longitude = 139.005,
            latitude = 35.005
        )

        val matched = matchFacilitiesToRoute(
            facilities = listOf(parallelRoadFacility),
            route = route,
            maxDistanceMeters = 250.0
        )

        assertTrue(matched.isEmpty())
    }

    @Test
    fun routeOrderingDropsUnknownProgressAndSortsByDistance() {
        val first = facility("first", longitude = 139.002).copy(routeProgressMeters = 180.0)
        val second = facility("second", longitude = 139.008).copy(routeProgressMeters = 720.0)
        val unknown = facility("unknown", longitude = 139.005)

        assertEquals(
            listOf("first", "second"),
            orderFacilitiesAlongRoute(listOf(second, unknown, first)).map { it.facilityId }
        )
    }

    @Test
    fun smartIcIsAnInterchangeFacilityForRouteMatching() {
        assertTrue(HighwayFacilityType.IC.isHighwayJunctionType())
        assertTrue(HighwayFacilityType.SMART_IC.isHighwayJunctionType())
        assertTrue(HighwayFacilityType.JCT.isHighwayJunctionType())
        assertTrue(!HighwayFacilityType.SA.isHighwayJunctionType())
        assertTrue(!HighwayFacilityType.PA.isHighwayJunctionType())
    }

    @Test
    fun highwayFacilityModelRejectsInvalidCoordinates() {
        val invalidCoordinatesRejected = listOf(
            runCatching { facility("nan-lat", 139.005, Double.NaN) }.isFailure,
            runCatching { facility("infinite-lon", Double.POSITIVE_INFINITY) }.isFailure,
            runCatching { facility("out-of-range-lat", 139.005, 91.0) }.isFailure,
            runCatching { facility("out-of-range-lon", 181.0) }.isFailure
        )

        assertTrue(invalidCoordinatesRejected.all { it })
    }

    @Test
    fun routeMatchingRejectsRouteWithInvalidCoordinates() {
        val invalidRoute = route.copy(
            pts = listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(Double.NaN, 35.0)
            )
        )

        assertTrue(
            matchFacilitiesToRoute(
                listOf(facility("near", 139.005)),
                invalidRoute
            ).isEmpty()
        )
    }

}
