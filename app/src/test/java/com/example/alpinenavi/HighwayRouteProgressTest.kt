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
            cum = listOf(200.0, 900.0, 400.0)
        )

        assertEquals(listOf(100.0..300.0, 500.0..900.0), route.highwayProgressRanges())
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
}
