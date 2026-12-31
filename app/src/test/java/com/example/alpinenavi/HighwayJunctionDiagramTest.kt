package com.example.alpinenavi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HighwayJunctionDiagramTest {
    @Test
    fun preservesIncomingAndSelectedOutgoingBearingIndexes() {
        val arms = buildRouteJunctionArms(
            bearings = listOf(180, 90, 0, 270),
            entries = listOf(true, true, true, false),
            inIndex = 0,
            outIndex = 2
        )

        assertEquals(4, arms.size)
        assertTrue(arms[0].isApproach)
        assertFalse(arms[0].isRoute)
        assertTrue(arms[2].isRoute)
        assertFalse(arms[2].isApproach)
        assertEquals(false, arms[3].entryAllowed)
    }

    @Test
    fun buildsPerspectiveIllustrationFromActualSharedOsmRoadGeometry() {
        val centerLat = 35.0
        val centerLon = 139.0
        val ways = listOf(
            HighwayJunctionWay(
                id = 1L,
                nodeIds = listOf(1L, 100L),
                points = listOf(34.998 to 139.0, 35.0 to 139.0),
                tags = mapOf("highway" to "motorway", "destination:backward" to "東京", "ref" to "E1")
            ),
            HighwayJunctionWay(
                id = 2L,
                nodeIds = listOf(100L, 2L),
                points = listOf(35.0 to 139.0, 35.002 to 139.0),
                tags = mapOf("highway" to "motorway_link", "destination:forward" to "名古屋", "ref" to "E1")
            ),
            HighwayJunctionWay(
                id = 3L,
                nodeIds = listOf(100L, 3L),
                points = listOf(35.0 to 139.0, 35.0 to 139.002),
                tags = mapOf("highway" to "motorway_link", "destination:forward" to "横浜")
            ),
            HighwayJunctionWay(
                id = 4L,
                nodeIds = listOf(4L, 100L),
                points = listOf(35.0 to 138.998, 35.0 to 139.0),
                tags = mapOf("highway" to "trunk_link", "destination:backward" to "大宮")
            )
        )

        val illustration = buildHighwayJunctionIllustration(
            centerLat = centerLat,
            centerLon = centerLon,
            approachBearing = 180.0,
            selectedBearing = 0.0,
            ways = ways
        )

        assertNotNull(illustration)
        assertEquals(4, illustration!!.arms.size)
        assertEquals(1, illustration.arms.count { it.isApproach })
        assertEquals(1, illustration.arms.count { it.isSelected })
        assertEquals("名古屋", illustration.arms.single { it.isSelected }.destination)
        assertEquals("東京", illustration.arms.single { it.isApproach }.destination)
    }

    @Test
    fun doesNotInventIllustrationWithoutThreeWaySharedJunctionOrDirectionMatch() {
        val centerLat = 35.0
        val centerLon = 139.0
        val onlyTwoWays = listOf(
            HighwayJunctionWay(
                id = 1L,
                nodeIds = listOf(1L, 100L),
                points = listOf(34.998 to 139.0, 35.0 to 139.0),
                tags = mapOf("highway" to "motorway")
            ),
            HighwayJunctionWay(
                id = 2L,
                nodeIds = listOf(100L, 2L),
                points = listOf(35.0 to 139.0, 35.002 to 139.0),
                tags = mapOf("highway" to "motorway")
            )
        )
        assertNull(
            buildHighwayJunctionIllustration(
                centerLat, centerLon, 180.0, 0.0, onlyTwoWays
            )
        )

        val threeWays = onlyTwoWays + HighwayJunctionWay(
            id = 3L,
            nodeIds = listOf(100L, 3L),
            points = listOf(35.0 to 139.0, 35.0 to 139.002),
            tags = mapOf("highway" to "motorway_link")
        )
        assertNull(
            buildHighwayJunctionIllustration(
                centerLat, centerLon, 310.0, 210.0, threeWays
            )
        )
    }

    @Test
    fun invalidOrAmbiguousIntersectionTopologyDoesNotProduceDiagram() {
        assertTrue(buildRouteJunctionArms(
            bearings = listOf(180, 0),
            entries = listOf(true, true),
            inIndex = 0,
            outIndex = 1
        ).isEmpty())
        assertTrue(buildRouteJunctionArms(
            bearings = listOf(180, 90, 0),
            entries = listOf(true, true),
            inIndex = 0,
            outIndex = 2
        ).isEmpty())
        assertTrue(buildRouteJunctionArms(
            bearings = listOf(180, 90, 400),
            entries = listOf(true, true, true),
            inIndex = 0,
            outIndex = 2
        ).isEmpty())
        assertTrue(buildRouteJunctionArms(
            bearings = listOf(180, 90, 0),
            entries = listOf(true, true, true),
            inIndex = 0,
            outIndex = 5
        ).isEmpty())
    }
}
