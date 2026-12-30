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

        assertEquals(
            listOf(1, 3, 5),
            sampleHighwayRouteIndices(route, route.cum, sampleSpacingMeters = 2000.0)
        )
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

        assertEquals(
            listOf(1, 3, 5, 8),
            sampleHighwayRouteIndices(route, route.cum, sampleSpacingMeters = 3000.0)
        )
    }

    @Test
    fun defaultSamplingSpacingCoversFiveKilometerHighwayIntervals() {
        val route = route(
            progressValues = (0..10).map { it * 1000.0 },
            highwaySteps = listOf(0.0 to true)
        )

        assertEquals(listOf(0, 5, 10), sampleHighwayRouteIndices(route, route.cum))
    }

    @Test
    fun returnsNoSamplesWhenRouteHasNoHighwayIntervals() {
        val route = route(
            progressValues = (0..4).map { it * 1000.0 },
            highwaySteps = listOf(0.0 to false, 4000.0 to false)
        )

        assertTrue(sampleHighwayRouteIndices(route, route.cum).isEmpty())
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
    fun rejectsMalformedCumulativeDistances() {
        val route = route(
            progressValues = listOf(0.0, 1000.0, 2000.0),
            highwaySteps = listOf(0.0 to true)
        )

        assertTrue(
            sampleHighwayRouteIndices(route, listOf(0.0, Double.NaN, 2000.0)).isEmpty()
        )
        assertTrue(
            sampleHighwayRouteIndices(route, listOf(0.0, 2000.0, 1000.0)).isEmpty()
        )
    }
}
