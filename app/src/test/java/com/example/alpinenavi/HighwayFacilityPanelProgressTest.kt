package com.example.alpinenavi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HighwayFacilityPanelProgressTest {
    @Test
    fun invalidProgressValuesAreTreatedAsUnavailable() {
        assertNull(normalizeHighwayPanelProgress(Double.NaN))
        assertNull(normalizeHighwayPanelProgress(Double.POSITIVE_INFINITY))
        assertNull(normalizeHighwayPanelProgress(Double.NEGATIVE_INFINITY))
        assertNull(normalizeHighwayPanelProgress(-1.0))
        assertNull(normalizeHighwayPanelProgress(null))
    }

    @Test
    fun validProgressValuesArePreservedExactly() {
        assertEquals(12345.75, normalizeHighwayPanelProgress(12345.75)!!, 0.0)
        assertEquals(0.0, normalizeHighwayPanelProgress(0.0)!!, 0.0)
    }
}
