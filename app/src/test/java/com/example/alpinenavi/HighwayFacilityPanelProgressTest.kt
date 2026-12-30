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

    private fun facility(
        id: String,
        source: String,
        name: String,
        type: HighwayFacilityType,
        progress: Double,
        longitude: Double = 139.0
    ) = HighwayFacility(
        facilityId = id,
        sourceName = source,
        name = name,
        type = type,
        latitude = 35.0,
        longitude = longitude,
        routeProgressMeters = progress
    )

    @Test
    fun entranceIcSelectionRejectsPassedFacilitiesButAllowsSmallGpsTolerance() {
        val upcoming = facility(
            "upcoming", "MLIT N06", "川越IC", HighwayFacilityType.IC, 1000.0
        )
        val nearPassed = facility(
            "near", "MLIT N06", "三芳SIC", HighwayFacilityType.SMART_IC, 498.0
        )
        val passed = facility(
            "passed", "MLIT N06", "所沢IC", HighwayFacilityType.IC, 490.0
        )
        val jct = facility(
            "jct", "MLIT N06", "鶴ヶ島JCT", HighwayFacilityType.JCT, 1000.0
        )

        assertEquals(true, upcoming.isUpcomingHighwayIc(500.0))
        assertEquals(true, nearPassed.isUpcomingHighwayIc(500.0))
        assertEquals(false, passed.isUpcomingHighwayIc(500.0))
        assertEquals(false, jct.isUpcomingHighwayIc(500.0))
        assertEquals(true, upcoming.isUpcomingHighwayIc(null))
        assertEquals(false, upcoming.isUpcomingHighwayIc(500.0, Double.NaN))
    }

    @Test
    fun refreshedSelectionIsPreservedAcrossProviderIdentityChange() {
        val previous = facility(
            "HODS:sayama", "HighwayOrderedDS", "狭山SA",
            HighwayFacilityType.SA, 12000.0
        )
        val refreshed = facility(
            "OSM:sayama", "OpenStreetMap", "狭山サービスエリア",
            HighwayFacilityType.SA, 12040.0
        )

        assertEquals(
            1,
            resolveHighwayFacilitySelectionIndex(
                facilities = listOf(
                    facility("N06:ic", "MLIT N06", "川越IC", HighwayFacilityType.IC, 9000.0),
                    refreshed
                ),
                previouslySelected = previous,
                currentProgressMeters = 11900.0
            )
        )
    }

    @Test
    fun refreshSelectsNearestUpcomingDisplayableFacilityOnly() {
        val facilities = listOf(
            facility("passed", "MLIT N06", "川越IC", HighwayFacilityType.IC, 50.0),
            facility("ambiguous", "OpenStreetMap", "海老名SA/PA", HighwayFacilityType.REST_AREA, 110.0),
            facility("next-sa", "HighwayOrderedDS", "狭山SA", HighwayFacilityType.SA, 160.0),
            facility("later-pa", "HighwayOrderedDS", "高坂PA", HighwayFacilityType.PA, 240.0)
        )

        assertEquals(
            2,
            resolveHighwayFacilitySelectionIndex(
                facilities = facilities,
                previouslySelected = null,
                currentProgressMeters = 100.0
            )
        )
    }

    @Test
    fun refreshReturnsMinusOneWhenEveryDisplayableFacilityWasPassed() {
        val facilities = listOf(
            facility("passed", "MLIT N06", "川越IC", HighwayFacilityType.IC, 50.0),
            facility("ambiguous", "OpenStreetMap", "海老名SA/PA", HighwayFacilityType.REST_AREA, 110.0)
        )

        assertEquals(
            -1,
            resolveHighwayFacilitySelectionIndex(
                facilities = facilities,
                previouslySelected = null,
                currentProgressMeters = 200.0
            )
        )
    }

    @Test
    fun refreshDoesNotPreserveTheSameFacilityAfterItHasBeenPassed() {
        val previouslySelected = facility(
            "HODS:sayama", "HighwayOrderedDS", "狭山SA", HighwayFacilityType.SA, 12000.0
        )
        val facilities = listOf(
            previouslySelected,
            facility("next", "HighwayOrderedDS", "高坂PA", HighwayFacilityType.PA, 14000.0)
        )

        assertEquals(
            1,
            resolveHighwayFacilitySelectionIndex(
                facilities = facilities,
                previouslySelected = previouslySelected,
                currentProgressMeters = 12500.0
            )
        )
    }

    @Test
    fun invalidCurrentProgressDoesNotSelectAnUnrelatedFirstFacility() {
        val facilities = listOf(
            facility("first", "HighwayOrderedDS", "狭山SA", HighwayFacilityType.SA, 12000.0)
        )

        assertEquals(
            -1,
            resolveHighwayFacilitySelectionIndex(
                facilities = facilities,
                previouslySelected = null,
                currentProgressMeters = Double.NaN
            )
        )
    }

    @Test
    fun routeOrderingDropsNanInfiniteAndNegativeFacilityProgress() {
        val valid = facility("valid", "HighwayOrderedDS", "狭山SA", HighwayFacilityType.SA, 120.0)
        val invalid = listOf(
            facility("nan", "OpenStreetMap", "休憩施設", HighwayFacilityType.REST_AREA, Double.NaN),
            facility("infinite", "OpenStreetMap", "休憩施設", HighwayFacilityType.REST_AREA, Double.POSITIVE_INFINITY),
            facility("negative", "OpenStreetMap", "休憩施設", HighwayFacilityType.REST_AREA, -1.0)
        )

        assertEquals(
            listOf("valid"),
            orderFacilitiesAlongRoute(invalid + valid).map { it.facilityId }
        )
    }

    @Test
    fun refreshDoesNotPreservePreviouslySelectedFacilityThatBecameAmbiguous() {
        val previous = facility(
            "OSM:sayama", "OpenStreetMap", "狭山SA",
            HighwayFacilityType.SA, 12000.0
        )
        val refreshedAmbiguous = facility(
            "OSM:sayama", "OpenStreetMap", "狭山SA/PA",
            HighwayFacilityType.REST_AREA, 12000.0
        )
        val next = facility(
            "HODS:takasaka", "HighwayOrderedDS", "高坂PA",
            HighwayFacilityType.PA, 14000.0
        )

        assertEquals(
            1,
            resolveHighwayFacilitySelectionIndex(
                facilities = listOf(refreshedAmbiguous, next),
                previouslySelected = previous,
                currentProgressMeters = 11000.0
            )
        )
    }
}
