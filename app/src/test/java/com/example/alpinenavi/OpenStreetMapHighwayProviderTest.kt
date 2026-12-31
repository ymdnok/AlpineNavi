package com.example.alpinenavi

import com.mapbox.geojson.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenStreetMapHighwayProviderTest {
    private fun route(
        progressValues: List<Double>,
        highwaySteps: List<Pair<Double, Boolean>>,
        meters: Double = progressValues.last()
    ): Route {
        val points = progressValues.map { progress ->
            Point.fromLngLat(139.0 + progress / 100_000.0, 35.0)
        }
        val steps = highwaySteps.map { (along, highway) ->
            Step(
                text = "",
                loc = points.first(),
                along = along,
                highway = highway
            )
        }
        return Route(
            pts = points,
            sec = 0.0,
            meters = meters,
            steps = steps,
            dest = "",
            cum = progressValues
        )
    }

    @Test
    fun samplesOnlyHighwaySectionsAndSkipsOrdinaryApproachRoads() {
        val route = route(
            progressValues = (0..6).map { it * 1000.0 },
            highwaySteps = listOf(
                0.0 to false,
                1000.0 to true,
                5000.0 to false
            )
        )

        val samples = sampleHighwayRoutePoints(route, route.cum, sampleSpacingMeters = 2000.0)
        assertEquals(3, samples.size)
        assertEquals(139.01, samples[0].longitude(), 0.0000001)
        assertEquals(139.03, samples[1].longitude(), 0.0000001)
        assertEquals(139.05, samples[2].longitude(), 0.0000001)
    }

    @Test
    fun samplesEachDisjointHighwaySectionWithoutSamplingTheGap() {
        val route = route(
            progressValues = (0..10).map { it * 1000.0 },
            highwaySteps = listOf(
                0.0 to false,
                1000.0 to true,
                3000.0 to false,
                5000.0 to true,
                8000.0 to false
            )
        )

        val samples = sampleHighwayRoutePoints(route, route.cum, sampleSpacingMeters = 3000.0)
        assertEquals(4, samples.size)
        assertEquals(139.01, samples[0].longitude(), 0.0000001)
        assertEquals(139.03, samples[1].longitude(), 0.0000001)
        assertEquals(139.05, samples[2].longitude(), 0.0000001)
        assertEquals(139.08, samples[3].longitude(), 0.0000001)
    }

    @Test
    fun defaultSamplingSpacingCoversFiveKilometerHighwayIntervals() {
        val route = route(
            progressValues = (0..10).map { it * 1000.0 },
            highwaySteps = listOf(0.0 to true)
        )

        val samples = sampleHighwayRoutePoints(route, route.cum)
        assertEquals(3, samples.size)
        assertEquals(139.0, samples[0].longitude(), 0.0000001)
        assertEquals(139.05, samples[1].longitude(), 0.0000001)
        assertEquals(139.1, samples[2].longitude(), 0.0000001)
    }

    @Test
    fun shortHighwayIntervalBetweenRouteVerticesUsesInterpolatedBoundaryPoints() {
        val route = route(
            progressValues = listOf(0.0, 10_000.0, 20_000.0),
            highwaySteps = listOf(
                0.0 to false,
                1_000.0 to true,
                2_000.0 to false
            )
        )

        val samples = sampleHighwayRoutePoints(route, route.cum)

        assertEquals(2, samples.size)
        assertEquals(139.01, samples[0].longitude(), 0.0000001)
        assertEquals(139.02, samples[1].longitude(), 0.0000001)
    }

    @Test
    fun returnsNoSamplesWhenRouteHasNoHighwayIntervals() {
        val route = route(
            progressValues = (0..4).map { it * 1000.0 },
            highwaySteps = listOf(0.0 to false, 4000.0 to false)
        )

        assertTrue(sampleHighwayRoutePoints(route, route.cum).isEmpty())
    }

    @Test
    fun rejectsCumulativeProgressThatDoesNotStartAtRouteOrigin() {
        val sampleRoute = route(
            progressValues = listOf(0.0, 1000.0, 2000.0),
            highwaySteps = listOf(0.0 to true)
        )

        assertTrue(
            sampleHighwayRoutePoints(sampleRoute, listOf(500.0, 1500.0, 2500.0)).isEmpty()
        )
        assertTrue(
            sampleHighwayRoutePoints(sampleRoute, listOf(-1.0, 999.0, 1999.0)).isEmpty()
        )
    }

    @Test
    fun rejectsInvalidRouteCoordinatesBeforeBuildingOverpassSamples() {
        val sampleRoute = route(
            progressValues = listOf(0.0, 1000.0, 2000.0),
            highwaySteps = listOf(0.0 to true)
        )
        val invalidCoordinateRoute = sampleRoute.copy(
            pts = sampleRoute.pts.toMutableList().apply {
                this[1] = Point.fromLngLat(Double.NaN, 35.0)
            }
        )
        val outOfRangeRoute = sampleRoute.copy(
            pts = sampleRoute.pts.toMutableList().apply {
                this[1] = Point.fromLngLat(139.01, 95.0)
            }
        )

        assertTrue(sampleHighwayRoutePoints(invalidCoordinateRoute, invalidCoordinateRoute.cum).isEmpty())
        assertTrue(sampleHighwayRoutePoints(outOfRangeRoute, outOfRangeRoute.cum).isEmpty())
    }

    @Test
    fun nearbyPoiRetainsMultipleExplicitAmenityTags() {
        assertEquals(
            listOf(HighwayAmenity.GAS_STATION, HighwayAmenity.CONVENIENCE_STORE, HighwayAmenity.RESTROOM),
            openStreetMapAmenitiesFromPoiTags(
                amenityTag = "fuel",
                shopTag = "convenience",
                fuelTag = "yes",
                toiletsTag = "yes"
            )
        )
        assertEquals(
            listOf(HighwayAmenity.RESTAURANT, HighwayAmenity.ATM, HighwayAmenity.VENDING_MACHINE),
            openStreetMapAmenitiesFromPoiTags(
                amenityTag = "cafe",
                shopTag = "no",
                atmTag = "yes",
                vendingMachineTag = "yes"
            )
        )
        assertTrue(
            openStreetMapAmenitiesFromPoiTags(
                amenityTag = null,
                shopTag = "no",
                fuelTag = "no",
                toiletsTag = "no"
            ).isEmpty()
        )
    }

    @Test
    fun smartIcClassifierAcceptsExplicitAliasesButNotOrdinaryWords() {
        assertTrue(isSmartHighwayIcName("三芳スマートIC"))
        assertTrue(isSmartHighwayIcName("三芳SIC"))
        assertTrue(isSmartHighwayIcName("三芳ＳＩＣ"))
        assertTrue(isSmartHighwayIcName("三芳 SMART IC"))
        assertTrue(!isSmartHighwayIcName("MUSIC"))
        assertTrue(!isSmartHighwayIcName("BASIC"))
        assertTrue(!isSmartHighwayIcName("SICILY"))
    }

    @Test
    fun smartIcClassifierAcceptsAsciiAliasesWithDirectionSuffix() {
        assertTrue(isSmartHighwayIcName("三芳SIC（上り）"))
        assertTrue(isSmartHighwayIcName("三芳 SMART IC 下り方向"))
        assertTrue(isSmartHighwayIcName("三芳スマートIC（下り）"))
        assertTrue(!isSmartHighwayIcName("MUSIC（上り）"))
        assertTrue(!isSmartHighwayIcName("BASIC（下り）"))
    }

    @Test
    fun rejectsMalformedCumulativeDistances() {
        val route = route(
            progressValues = listOf(0.0, 1000.0, 2000.0),
            highwaySteps = listOf(0.0 to true)
        )

        assertTrue(
            sampleHighwayRoutePoints(route, listOf(0.0, Double.NaN, 2000.0)).isEmpty()
        )
        assertTrue(
            sampleHighwayRoutePoints(route, listOf(0.0, 2000.0, 1000.0)).isEmpty()
        )
    }
}
