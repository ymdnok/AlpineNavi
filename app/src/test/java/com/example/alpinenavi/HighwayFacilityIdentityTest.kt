package com.example.alpinenavi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HighwayFacilityIdentityTest {
    private fun facility(
        id: String,
        source: String,
        name: String,
        direction: String,
        progress: Double,
        longitude: Double = 139.0,
        type: HighwayFacilityType = HighwayFacilityType.SA
    ) = HighwayFacility(
        facilityId = id,
        sourceName = source,
        name = name,
        direction = direction,
        type = type,
        latitude = 35.0,
        longitude = longitude,
        routeProgressMeters = progress
    )

    @Test
    fun preservesSameServiceAreaAcrossDifferentDataSources() {
        val local = facility(
            id = "HODS:sayama",
            source = "HighwayOrderedDS",
            name = "狭山SA（上り）",
            direction = "上り",
            progress = 12000.0
        )
        val routeNative = facility(
            id = "DIRECTIONS:sayama",
            source = "Mapbox Directions",
            name = "狭山サービスエリア（上り）",
            direction = "上り",
            progress = 12080.0
        )

        assertTrue(areSameHighwayFacilityForSelection(local, routeNative))
    }

    @Test
    fun doesNotMergeOppositeDirectionsOfSameServiceArea() {
        val up = facility(
            id = "HODS:sayama-up",
            source = "HighwayOrderedDS",
            name = "狭山SA",
            direction = "上り",
            progress = 12000.0
        )
        val down = facility(
            id = "OSM:sayama-down",
            source = "OpenStreetMap",
            name = "狭山サービスエリア",
            direction = "下り",
            progress = 12020.0
        )

        assertFalse(areSameHighwayFacilityForSelection(up, down))
    }

    @Test
    fun doesNotMergeSameNameFacilitiesWithDistantRouteProgress() {
        val local = facility(
            id = "N06:kawagoe",
            source = "MLIT N06",
            name = "川越IC",
            direction = "上り",
            progress = 4000.0,
            type = HighwayFacilityType.IC
        )
        val other = facility(
            id = "OSM:kawagoe",
            source = "OpenStreetMap",
            name = "川越インターチェンジ",
            direction = "上り",
            progress = 4151.0,
            type = HighwayFacilityType.IC
        )

        assertFalse(areSameHighwayFacilityForSelection(local, other))
    }

    @Test
    fun deduplicatesSameIcAcrossMlitAndOsmSources() {
        val mlit = facility(
            id = "N06:sayama",
            source = "MLIT N06",
            name = "狭山IC",
            direction = "",
            progress = 12000.0,
            type = HighwayFacilityType.IC
        )
        val osm = facility(
            id = "OSM:sayama",
            source = "OpenStreetMap",
            name = "狭山インターチェンジ",
            direction = "",
            progress = 12080.0,
            type = HighwayFacilityType.IC
        )

        assertTrue(areSameHighwayJunctions(mlit, osm))
    }

    @Test
    fun deduplicatesSmartIcWhenOsmOmitsSmartIcType() {
        val mlit = facility(
            id = "N06:miyoshi-smart",
            source = "MLIT N06",
            name = "三芳スマートIC",
            direction = "",
            progress = 12000.0,
            type = HighwayFacilityType.SMART_IC
        )
        val osm = facility(
            id = "OSM:miyoshi",
            source = "OpenStreetMap",
            name = "三芳スマートIC",
            direction = "",
            progress = 12050.0,
            type = HighwayFacilityType.IC
        )

        assertTrue(areSameHighwayJunctions(mlit, osm))
    }

    @Test
    fun keepsDifferentJunctionsOnTheSameRoadSeparate() {
        val first = facility(
            id = "N06:first",
            source = "MLIT N06",
            name = "川越IC",
            direction = "",
            progress = 4000.0,
            type = HighwayFacilityType.IC
        )
        val second = facility(
            id = "OSM:second",
            source = "OpenStreetMap",
            name = "川越IC",
            direction = "",
            progress = 4300.0,
            type = HighwayFacilityType.IC
        )

        assertFalse(areSameHighwayJunctions(first, second))
    }


    @Test
    fun sameIcNameOnOppositeDirectionsIsNotMerged() {
        val up = facility(
            id = "N06:ic-up",
            source = "MLIT N06",
            name = "川越IC",
            direction = "上り",
            progress = 4000.0,
            type = HighwayFacilityType.IC
        )
        val down = facility(
            id = "OSM:ic-down",
            source = "OpenStreetMap",
            name = "川越インターチェンジ",
            direction = "下り",
            progress = 4020.0,
            type = HighwayFacilityType.IC
        )

        assertFalse(areSameHighwayJunctions(up, down))
    }

    @Test
    fun ordinaryNameEndingInSicIsNotMisclassifiedAsSmartIcIdentity() {
        val ordinary = facility(
            id = "OSM:music",
            source = "OpenStreetMap",
            name = "MUSIC",
            direction = "",
            progress = 1000.0,
            type = HighwayFacilityType.IC
        )

        assertEquals("music", normalizedHighwayJunctionNameForIdentity(ordinary))
    }

    @Test
    fun smartIcDoesNotMergeWithOrdinaryIcSharingBaseNameAndLocation() {
        val smart = facility(
            id = "N06:miyoshi-smart",
            source = "MLIT N06",
            name = "三芳スマートIC",
            direction = "",
            progress = 12000.0,
            type = HighwayFacilityType.SMART_IC
        )
        val ordinary = facility(
            id = "OSM:miyoshi-ordinary",
            source = "OpenStreetMap",
            name = "三芳IC",
            direction = "",
            progress = 12020.0,
            type = HighwayFacilityType.IC
        )

        assertFalse(areSameHighwayJunctions(smart, ordinary))
    }

    @Test
    fun sameJctAcrossSourcesIsMergedOnlyAtSameRoutePosition() {
        val mlit = facility(
            id = "N06:jct",
            source = "MLIT N06",
            name = "鶴ヶ島JCT",
            direction = "",
            progress = 18000.0,
            type = HighwayFacilityType.JCT
        )
        val osmSame = facility(
            id = "OSM:jct",
            source = "OpenStreetMap",
            name = "鶴ヶ島ジャンクション",
            direction = "",
            progress = 18070.0,
            type = HighwayFacilityType.JCT
        )
        val osmOther = facility(
            id = "OSM:jct-other",
            source = "OpenStreetMap",
            name = "鶴ヶ島ジャンクション",
            direction = "",
            progress = 18200.0,
            type = HighwayFacilityType.JCT
        )

        assertTrue(areSameHighwayJunctions(mlit, osmSame))
        assertFalse(areSameHighwayJunctions(mlit, osmOther))
    }

    @Test
    fun deduplicatesDirectionSuffixedJunctionNames() {
        val mlit = facility(
            id = "N06:jct-up",
            source = "MLIT N06",
            name = "鶴ヶ島JCT（上り）",
            direction = "上り",
            progress = 18000.0,
            type = HighwayFacilityType.JCT
        )
        val osm = facility(
            id = "OSM:jct-up",
            source = "OpenStreetMap",
            name = "鶴ヶ島ジャンクション",
            direction = "上り",
            progress = 18050.0,
            type = HighwayFacilityType.JCT
        )

        assertTrue(areSameHighwayJunctions(mlit, osm))
    }

    @Test
    fun staticJunctionLabelMatchesRouteRecordWithoutProgressOnStaticRecord() {
        val staticMlit = facility(
            id = "N06:kawagoe-static",
            source = "MLIT N06",
            name = "川越IC",
            direction = "",
            progress = 0.0,
            type = HighwayFacilityType.IC
        ).copy(routeProgressMeters = null)
        val routeOsm = facility(
            id = "OSM:kawagoe-route",
            source = "OpenStreetMap",
            name = "川越インターチェンジ",
            direction = "",
            progress = 4500.0,
            type = HighwayFacilityType.IC
        )

        assertTrue(areSameHighwayJunctionLocations(staticMlit, routeOsm))
        assertFalse(areSameHighwayJunctions(staticMlit, routeOsm))
    }

    @Test
    fun staticJunctionWithUnknownDirectionMatchesOnlyNearIdenticalDirectionalRecord() {
        val staticMlit = facility(
            id = "N06:kawagoe-static-unknown",
            source = "MLIT N06",
            name = "川越IC",
            direction = "",
            progress = 0.0,
            type = HighwayFacilityType.IC
        ).copy(routeProgressMeters = null)
        val closeUp = facility(
            id = "OSM:kawagoe-up",
            source = "OpenStreetMap",
            name = "川越インターチェンジ（上り）",
            direction = "上り",
            progress = 4200.0,
            longitude = 139.0001,
            type = HighwayFacilityType.IC
        )
        val offsetUp = closeUp.copy(
            facilityId = "OSM:kawagoe-up-offset",
            longitude = 139.0005
        )

        assertTrue(areSameHighwayJunctionLocations(staticMlit, closeUp))
        assertFalse(areSameHighwayJunctionLocations(staticMlit, offsetUp))
    }

    @Test
    fun smartIcAbbreviationMatchesAcrossSources() {
        val mlit = facility(
            id = "N06:smart-sic",
            source = "MLIT N06",
            name = "三芳ＳＩＣ",
            direction = "",
            progress = 12000.0,
            type = HighwayFacilityType.SMART_IC
        )
        val osm = facility(
            id = "OSM:smart-ic",
            source = "OpenStreetMap",
            name = "三芳SIC",
            direction = "",
            progress = 12040.0,
            type = HighwayFacilityType.IC
        )

        assertTrue(areSameHighwayJunctions(mlit, osm))
    }

    @Test
    fun selectionIsPreservedWhenSmartIcClassificationChangesBetweenProviders() {
        val selected = facility(
            id = "N06:miyoshi-smart",
            source = "MLIT N06",
            name = "三芳スマートIC",
            direction = "",
            progress = 12000.0,
            type = HighwayFacilityType.SMART_IC
        )
        val refreshed = facility(
            id = "OSM:miyoshi",
            source = "OpenStreetMap",
            name = "三芳スマートIC",
            direction = "",
            progress = 12040.0,
            type = HighwayFacilityType.IC
        )

        assertTrue(areSameHighwayFacilityForSelection(selected, refreshed))
    }


    @Test
    fun selectionSurvivesRestAreaClassificationChangingToGenericType() {
        val selectedOsm = facility(
            id = "OSM:ebina",
            source = "OpenStreetMap",
            name = "海老名SA",
            direction = "",
            progress = 5000.0,
            type = HighwayFacilityType.REST_AREA
        )
        val refreshedMapbox = facility(
            id = "DIRECTIONS:ebina",
            source = "Mapbox Directions",
            name = "海老名SA",
            direction = "",
            progress = 5050.0,
            type = HighwayFacilityType.SA
        )

        assertTrue(areSameHighwayRestAreas(selectedOsm, refreshedMapbox))
        assertTrue(areSameHighwayFacilityForSelection(selectedOsm, refreshedMapbox))
    }

    @Test
    fun ambiguousGenericRestAreaDoesNotMergeWithSaOrPa() {
        val ambiguous = facility(
            id = "OSM:ambiguous",
            source = "OpenStreetMap",
            name = "海老名SA/PA",
            direction = "",
            progress = 5000.0,
            type = HighwayFacilityType.REST_AREA
        )
        val serviceArea = facility(
            id = "DIRECTIONS:sa",
            source = "Mapbox Directions",
            name = "海老名SA",
            direction = "",
            progress = 5050.0,
            type = HighwayFacilityType.SA
        )

        assertFalse(areSameHighwayRestAreas(ambiguous, serviceArea))
        assertFalse(areSameHighwayFacilityForSelection(ambiguous, serviceArea))
    }


    @Test
    fun doesNotMergeNearbyOppositeCarriagewayWhenDirectionIsUnknown() {
        val first = facility(
            id = "HODS:sayama-up",
            source = "HighwayOrderedDS",
            name = "狭山SA",
            direction = "",
            progress = 12000.0
        )
        val opposite = facility(
            id = "OSM:sayama-other",
            source = "OpenStreetMap",
            name = "狭山サービスエリア",
            direction = "",
            progress = 12020.0,
            longitude = 139.0005
        )

        assertFalse(areSameHighwayRestAreas(first, opposite))
    }

    @Test
    fun stillMergesUnknownDirectionRecordsAtNearlyIdenticalCoordinates() {
        val first = facility(
            id = "HODS:sayama",
            source = "HighwayOrderedDS",
            name = "狭山SA",
            direction = "",
            progress = 12000.0
        )
        val sameFacility = facility(
            id = "OSM:sayama",
            source = "OpenStreetMap",
            name = "狭山サービスエリア",
            direction = "",
            progress = 12020.0,
            longitude = 139.0001
        )

        assertTrue(areSameHighwayRestAreas(first, sameFacility))
    }

    @Test
    fun explicitAndUnknownDirectionCanMatchOnlyAtNearlyIdenticalCoordinates() {
        val knownDirection = facility(
            id = "HODS:sayama-up",
            source = "HighwayOrderedDS",
            name = "狭山SA（上り）",
            direction = "上り",
            progress = 12000.0
        )
        val unknownDirectionNear = facility(
            id = "OSM:sayama",
            source = "OpenStreetMap",
            name = "狭山サービスエリア",
            direction = "",
            progress = 12020.0,
            longitude = 139.0001
        )
        val unknownDirectionFar = unknownDirectionNear.copy(
            facilityId = "OSM:sayama-centroid",
            longitude = 139.0005
        )

        assertTrue(areSameHighwayRestAreas(knownDirection, unknownDirectionNear))
        assertFalse(areSameHighwayRestAreas(knownDirection, unknownDirectionFar))
    }

    @Test
    fun explicitSameDirectionKeepsWiderCrossSourceCoordinateTolerance() {
        val first = facility(
            id = "HODS:sayama-up",
            source = "HighwayOrderedDS",
            name = "狭山SA（上り）",
            direction = "上り",
            progress = 12000.0
        )
        val sameFacility = facility(
            id = "OSM:sayama-up",
            source = "OpenStreetMap",
            name = "狭山サービスエリア",
            direction = "上り",
            progress = 12020.0,
            longitude = 139.0005
        )

        assertTrue(areSameHighwayRestAreas(first, sameFacility))
    }

}
