package com.example.alpinenavi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
