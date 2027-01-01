package com.example.alpinenavi

import com.mapbox.geojson.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HighwayRouteProgressTest {
    private fun step(along: Double, highway: Boolean, link: Boolean = false) = Step(
        text = "",
        loc = Point.fromLngLat(139.0, 35.0),
        highway = highway,
        along = along,
        motorwayLink = link
    )

    private fun route(steps: List<Step>, meters: Double = 900.0, cum: List<Double> = emptyList()) =
        Route(
            pts = emptyList(),
            sec = 0.0,
            meters = meters,
            steps = steps,
            dest = "",
            cum = cum
        )

    @Test
    fun highwayModeUsesGreatestProgressEvenWhenStepsAreUnsorted() {
        val route = route(
            listOf(
                step(500.0, highway = true),
                step(100.0, highway = true),
                step(300.0, highway = false)
            )
        )

        assertTrue(route.isHighwayAtProgress(150.0))
        assertFalse(route.isHighwayAtProgress(450.0))
        assertTrue(route.isHighwayAtProgress(550.0))
        assertFalse(route.isHighwayAtProgress(Double.NaN))
        assertFalse(route.isHighwayAtProgress(-1.0))
    }

    @Test
    fun highwayRangesKeepSeparateSectionsAndUseMaximumRouteEnd() {
        val route = route(
            listOf(
                step(500.0, highway = true),
                step(100.0, highway = true),
                step(300.0, highway = false)
            ),
            meters = 0.0,
            cum = listOf(0.0, 400.0, 900.0)
        ).copy(
            pts = listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(139.004, 35.0),
                Point.fromLngLat(139.009, 35.0)
            )
        )

        assertEquals(listOf(100.0..300.0, 500.0..900.0), route.highwayProgressRanges())
    }

    @Test
    fun malformedCumulativeDistancesCannotExtendHighwayRangeEnd() {
        val malformedRoute = route(
            listOf(
                step(100.0, highway = true),
                step(300.0, highway = false)
            ),
            meters = 0.0,
            cum = listOf(5000.0, 8000.0)
        ).copy(
            pts = listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(139.01, 35.0)
            )
        )

        assertEquals(listOf(100.0..300.0), malformedRoute.highwayProgressRanges())
    }

    @Test
    fun stepBeyondKnownRouteLengthCannotExtendHighwayRange() {
        val route = route(
            listOf(
                step(100.0, highway = true),
                step(100_000.0, highway = false)
            ),
            meters = 500.0,
            cum = listOf(0.0, 500.0)
        ).copy(
            pts = listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(139.005, 35.0)
            )
        )

        assertEquals(listOf(100.0..500.0), route.highwayProgressRanges())
    }

    @Test
    fun demoRouteStepAdvancesOnlyAfterPassingManeuverAlong() {
        assertTrue(isDemoRouteStepReached(103.0, 100.0))
        assertTrue(isDemoRouteStepReached(101.0, 100.0, passedMeters = 1.0))
        assertFalse(isDemoRouteStepReached(102.9, 100.0))
        assertFalse(isDemoRouteStepReached(100.0, 100.0))
        assertFalse(isDemoRouteStepReached(Double.NaN, 100.0))
        assertFalse(isDemoRouteStepReached(120.0, Double.NaN))
    }

    @Test
    fun rampConnectedServiceAreaCanMatchItsSelectedHighwayRoute() {
        val rampRoute = Route(
            pts = listOf(
                Point.fromLngLat(139.000, 35.000),
                Point.fromLngLat(139.010, 35.000),
                Point.fromLngLat(139.020, 35.000),
                Point.fromLngLat(139.030, 35.000)
            ),
            sec = 240.0,
            meters = 2730.0,
            steps = listOf(
                step(0.0, highway = true),
                step(910.0, highway = true, link = true),
                step(1820.0, highway = false)
            ),
            dest = "三芳PA",
            cum = listOf(0.0, 910.0, 1820.0, 2730.0)
        )
        val pa = HighwayFacility(
            facilityId = "HODS:三芳PA/SIC",
            sourceName = "HighwayOrderedDS",
            name = "三芳PA/SIC",
            type = HighwayFacilityType.PA,
            latitude = 35.000,
            longitude = 139.015
        )
        val matchedWithRamp = matchFacilitiesToRoute(
            facilities = listOf(pa),
            route = rampRoute,
            maxDistanceMeters = 200.0,
            allowedProgressRanges = rampRoute.highwayProgressRanges(includeRamps = true)
        )
        val matchedWithoutRamp = matchFacilitiesToRoute(
            facilities = listOf(pa),
            route = rampRoute,
            maxDistanceMeters = 200.0,
            allowedProgressRanges = rampRoute.highwayProgressRanges(includeRamps = false)
        )
        assertEquals(listOf(pa.facilityId), matchedWithRamp.map { it.facilityId })
        assertTrue(matchedWithoutRamp.isEmpty())
    }

    @Test
    fun turnProgressFallbackIsLimitedToLowSpeedAndSufficientProgress() {
        assertTrue(isLowSpeedTurnProgressFallback(0.5f, 1014.0, 1000.0, 8.0))
        assertTrue(!isLowSpeedTurnProgressFallback(1.2f, 1014.0, 1000.0, 8.0))
        assertTrue(!isLowSpeedTurnProgressFallback(20.0f, 1014.0, 1000.0, 8.0))
        assertTrue(!isLowSpeedTurnProgressFallback(0.5f, 1013.0, 1000.0, 8.0))
        assertTrue(!isLowSpeedTurnProgressFallback(0.5f, 1014.0, 1000.0, 5.9))
        assertTrue(!isLowSpeedTurnProgressFallback(Float.NaN, 1014.0, 1000.0, 8.0))
    }

    @Test
    fun directionsRouteMetricsRejectNonFiniteAndNegativeValues() {
        assertTrue(isValidDirectionsRouteMetrics(100.0, 20.0))
        assertTrue(isValidDirectionsRouteMetrics(0.1, 0.0))
        assertTrue(!isValidDirectionsRouteMetrics(0.0, 20.0))
        assertTrue(!isValidDirectionsRouteMetrics(-1.0, 20.0))
        assertTrue(!isValidDirectionsRouteMetrics(Double.NaN, 20.0))
        assertTrue(!isValidDirectionsRouteMetrics(100.0, Double.POSITIVE_INFINITY))
        assertTrue(!isValidDirectionsRouteMetrics(100.0, -1.0))
    }

    @Test
    fun routePointAtProgressRejectsInvalidDistanceAndCoordinates() {
        val validRoute = Route(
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

        assertTrue(routePointAtProgress(validRoute, 450.0) != null)
        assertTrue(routePointAtProgress(validRoute, Double.NaN) == null)
        assertTrue(routePointAtProgress(validRoute, Double.POSITIVE_INFINITY) == null)
        assertTrue(routePointAtProgress(validRoute, -1.0) == null)

        val invalidRoute = validRoute.copy(
            pts = listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(181.0, 35.0)
            )
        )
        assertTrue(routePointAtProgress(invalidRoute, 450.0) == null)
    }

    @Test
    fun routePointAtProgressRejectsValuesBeyondRouteEndInsteadOfClamping() {
        val route = Route(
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

        assertTrue(routePointAtProgress(route, 900.0) != null)
        assertTrue(routePointAtProgress(route, 900.5) != null)
        assertTrue(routePointAtProgress(route, 901.0) == null)
        assertTrue(routePointAtProgress(route, 5000.0) == null)
    }

    @Test
    fun duplicateStepProgressUsesLastProviderEntryConsistently() {
        val route = route(
            listOf(
                step(100.0, highway = false),
                step(100.0, highway = true),
                step(300.0, highway = false)
            )
        )

        assertTrue(route.isHighwayAtProgress(100.0))
        assertEquals(listOf(100.0..300.0), route.highwayProgressRanges())
    }

    @Test
    fun highwayModeDoesNotStayActiveBeyondRouteEndFromStrayStep() {
        val sampleRoute = route(
            listOf(
                step(100.0, highway = true),
                step(100_000.0, highway = false)
            ),
            meters = 500.0,
            cum = listOf(0.0, 500.0)
        ).copy(
            pts = listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(139.005, 35.0)
            )
        )

        assertTrue(sampleRoute.isHighwayAtProgress(200.0))
        assertFalse(sampleRoute.isHighwayAtProgress(502.0))
    }

    @Test
    fun excludingRampsLeavesOnlyMainlineIntervals() {
        val route = route(
            listOf(
                step(100.0, highway = true),
                step(250.0, highway = true, link = true),
                step(400.0, highway = false)
            )
        )

        assertEquals(listOf(100.0..250.0), route.highwayProgressRanges(includeRamps = false))
        assertEquals(listOf(100.0..400.0), route.highwayProgressRanges(includeRamps = true))
    }

    @Test
    fun osmSamplingIncludesBothEndsOfEverySeparateHighwaySection() {
        val sampleRoute = Route(
            pts = listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(139.02, 35.0),
                Point.fromLngLat(139.03, 35.0),
                Point.fromLngLat(139.06, 35.0)
            ),
            sec = 600.0,
            meters = 6000.0,
            steps = listOf(
                step(0.0, highway = true),
                step(2000.0, highway = false),
                step(3000.0, highway = true)
            ),
            dest = "",
            cum = listOf(0.0, 2000.0, 3000.0, 6000.0)
        )

        val samples = sampleHighwayRoutePoints(sampleRoute, sampleRoute.cum)

        assertEquals(4, samples.size)
        assertEquals(139.0, samples.first().longitude(), 0.000001)
        assertEquals(139.02, samples[1].longitude(), 0.000001)
        assertEquals(139.03, samples[2].longitude(), 0.000001)
        assertEquals(139.06, samples.last().longitude(), 0.000001)
    }

    @Test
    fun osmSamplingRejectsMalformedCumulativeProgress() {
        val sampleRoute = Route(
            pts = listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(139.01, 35.0)
            ),
            sec = 60.0,
            meters = 900.0,
            steps = listOf(step(0.0, highway = true)),
            dest = "",
            cum = listOf(0.0, 900.0)
        )

        assertTrue(sampleHighwayRoutePoints(sampleRoute, listOf(0.0, Double.NaN)).isEmpty())
        assertTrue(sampleHighwayRoutePoints(sampleRoute, listOf(900.0, 0.0)).isEmpty())
    }
}
