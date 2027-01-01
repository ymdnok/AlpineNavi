package com.example.alpinenavi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class HighwayFacilityLabelTest {
    @Test
    fun interchangeAndJunctionSuffixesAreNotDuplicated() {
        assertEquals(
            "川越（上り）",
            displayHighwayFacilityLabelName("川越ＩＣ（上り）", HighwayFacilityType.IC)
        )
        assertEquals(
            "鶴ヶ島",
            displayHighwayFacilityLabelName("鶴ヶ島ジャンクション", HighwayFacilityType.JCT)
        )
        assertEquals(
            "三芳（下り）",
            displayHighwayFacilityLabelName("三芳スマートIC（下り）", HighwayFacilityType.SMART_IC)
        )
    }

    @Test
    fun serviceAndParkingAreasKeepDirectionButNotTypeSuffix() {
        assertEquals(
            "狭山（上り）",
            displayHighwayFacilityLabelName("狭山SA（上り）", HighwayFacilityType.SA)
        )
        assertEquals(
            "高坂（下り）",
            displayHighwayFacilityLabelName("高坂ＰＡ 下り", HighwayFacilityType.PA)
        )
        assertNull(highwayRestAreaTypeFromName("高坂SA/PA"))
    }

    @Test
    fun smartIcLabelIsSeparateFromTheName() {
        val name = displayHighwayFacilityLabelName(
            "三芳スマートIC",
            HighwayFacilityType.SMART_IC
        )
        assertEquals("三芳", name)
        assertEquals(
            "三芳",
            displayHighwayFacilityLabelName("三芳SIC", HighwayFacilityType.SMART_IC)
        )
        assertEquals(
            "三芳",
            displayHighwayFacilityLabelName("三芳スマートSIC", HighwayFacilityType.SMART_IC)
        )
        assertEquals(
            "三芳",
            displayHighwayFacilityLabelName("三芳スマートＳＩＣ", HighwayFacilityType.SMART_IC)
        )
    }

    @Test
    fun restAreaSuffixMustBeASeparateAsciiToken() {
        assertNull(highwayRestAreaTypeFromName("MUSA"))
        assertNull(highwayRestAreaTypeFromName("KAMPA"))
        assertEquals(HighwayFacilityType.SA, highwayRestAreaTypeFromName("三芳SA"))
        assertEquals(HighwayFacilityType.PA, highwayRestAreaTypeFromName("高坂 PA"))
        assertEquals(HighwayFacilityType.SA, highwayRestAreaTypeFromName("NEXCO SA"))
        assertEquals("MUSA", displayHighwayFacilityLabelName("MUSA", HighwayFacilityType.SA))
        assertEquals("NEXCO", displayHighwayFacilityLabelName("NEXCO PA", HighwayFacilityType.PA))
    }

    @Test
    fun linkedInterchangeAndBusStopSuffixesKeepTheirSaPaTypeAndCleanLabel() {
        assertEquals(HighwayFacilityType.PA, highwayRestAreaTypeFromName("佐久平PA/SIC"))
        assertEquals(HighwayFacilityType.PA, highwayRestAreaTypeFromName("三芳PA/SIC"))
        assertEquals("三芳", displayHighwayFacilityLabelName("三芳PA/SIC", HighwayFacilityType.PA))
        assertEquals(HighwayFacilityType.SA, highwayRestAreaTypeFromName("多賀SA/BS/SIC"))
        assertEquals(HighwayFacilityType.PA, highwayRestAreaTypeFromName("釈迦内PA[8]"))
        assertEquals("佐久平", displayHighwayFacilityLabelName("佐久平PA/SIC", HighwayFacilityType.PA))
        assertEquals("多賀", displayHighwayFacilityLabelName("多賀SA/BS/SIC", HighwayFacilityType.SA))
        assertEquals("釈迦内", displayHighwayFacilityLabelName("釈迦内PA[8]", HighwayFacilityType.PA))
        assertEquals(
            normalizeHighwayRestAreaNameForMatch("佐久平パーキングエリア"),
            normalizeHighwayRestAreaNameForMatch("佐久平PA/SIC")
        )
        assertNull(highwayRestAreaTypeFromName("海老名SA/PA/SIC"))
    }

    @Test
    fun genericRestAreaIsMapLabelEligibleOnlyWithUnambiguousSaOrPaName() {
        val knownSa = HighwayFacility(
            facilityId = "OSM:known-sa",
            sourceName = "OpenStreetMap",
            name = "海老名SA",
            type = HighwayFacilityType.REST_AREA
        )
        val ambiguous = HighwayFacility(
            facilityId = "OSM:ambiguous",
            sourceName = "OpenStreetMap",
            name = "海老名SA/PA",
            type = HighwayFacilityType.REST_AREA
        )
        assertEquals(true, knownSa.isHighwayMapLabelFacility())
        assertEquals(false, ambiguous.isHighwayMapLabelFacility())
    }

    @Test
    fun directionSuffixWithJapaneseHoukouIsNormalizedAndDisplayedOnce() {
        assertEquals("上り", normalizeHighwayFacilityDirection(" 上り方向 "))
        assertEquals("上り", normalizeHighwayFacilityDirection("上り　方向"))
        assertEquals("下り", normalizeHighwayFacilityDirection("下り　線"))
        assertEquals("下り", inferHighwayFacilityDirection("狭山SA（下り方向）"))
        assertEquals(
            "狭山（上り）",
            displayHighwayFacilityLabelName("狭山SA（上り方向）", HighwayFacilityType.SA)
        )
        assertEquals(
            HighwayFacilityType.SA,
            highwayRestAreaTypeFromName("狭山SA（上り方向）")
        )
    }

    @Test
    fun compoundSaPaSuffixIsRemovedWhenSourceTypeIsAuthoritative() {
        assertEquals(
            "海老名",
            displayHighwayFacilityLabelName("海老名SA/PA", HighwayFacilityType.SA)
        )
        assertEquals(
            "海老名",
            displayHighwayFacilityLabelName("海老名ＰＡ／ＳＡ", HighwayFacilityType.PA)
        )
    }

    @Test
    fun conflictingOsmNameVariantsDoNotChooseSaOrPaArbitrarily() {
        assertTrue(
            hasConflictingHighwayRestAreaNames(listOf("狭山SA", "狭山サービスエリア", "狭山PA"))
        )
        assertFalse(
            hasConflictingHighwayRestAreaNames(listOf("狭山SA", "狭山サービスエリア"))
        )
        assertFalse(
            hasConflictingHighwayRestAreaNames(listOf("高坂SA/PA", "高坂休憩施設"))
        )
        assertTrue(
            hasConflictingHighwayRestAreaNames(listOf("狭山SA/PA", "狭山PA"))
        )
    }

    @Test
    fun osmAliasesResolveOnlyWhenAllUsableNamesAgree() {
        assertEquals(
            HighwayFacilityType.SA,
            resolveHighwayRestAreaTypeFromNames(listOf("狭山SA", "狭山サービスエリア"))
        )
        assertEquals(
            HighwayFacilityType.REST_AREA,
            resolveHighwayRestAreaTypeFromNames(listOf("狭山SA/PA", "狭山PA"))
        )
        assertEquals(
            HighwayFacilityType.REST_AREA,
            resolveHighwayRestAreaTypeFromNames(listOf("狭山SA", "狭山PA"))
        )
        assertEquals(
            HighwayFacilityType.REST_AREA,
            resolveHighwayRestAreaTypeFromNames(listOf("休憩施設"))
        )
    }

    @Test
    fun osmRoadReferenceIsNotUsedAsAnUnnamedRestAreaName() {
        assertEquals(
            "休憩施設（名称未登録）",
            resolveOpenStreetMapHighwayFacilityName(
                type = HighwayFacilityType.REST_AREA,
                nameCandidates = emptyList(),
                roadReference = "E1"
            )
        )
        assertEquals(
            "E1",
            resolveOpenStreetMapHighwayFacilityName(
                type = HighwayFacilityType.IC,
                nameCandidates = emptyList(),
                roadReference = "E1"
            )
        )
        assertEquals(
            "海老名SA",
            resolveOpenStreetMapHighwayFacilityName(
                type = HighwayFacilityType.SA,
                nameCandidates = listOf("海老名SA"),
                roadReference = "E1"
            )
        )
    }

    @Test
    fun privateOrInactiveOsmFeaturesAreNotUsedForHighwayAmenities() {
        assertTrue(isUsableOpenStreetMapFeature(null, null, null))
        assertTrue(isUsableOpenStreetMapFeature("customers", null, null))
        assertFalse(isUsableOpenStreetMapFeature("private", null, null))
        assertFalse(isUsableOpenStreetMapFeature("no", null, null))
        assertFalse(isUsableOpenStreetMapFeature("agricultural", null, null))
        assertFalse(isUsableOpenStreetMapFeature("forestry", null, null))
        assertFalse(isUsableOpenStreetMapFeature("military", null, null))
        assertFalse(isUsableOpenStreetMapFeature("emergency", null, null))
        assertFalse(isUsableOpenStreetMapFeature(null, "yes", null))
        assertFalse(isUsableOpenStreetMapFeature(null, null, "yes"))
        assertTrue(isUsableOpenStreetMapFeature("yes", "no", "no"))
        assertTrue(
            isUsableOpenStreetMapFeature(
                access = "private",
                disused = null,
                abandoned = null,
                motorcar = "yes"
            )
        )
        assertFalse(
            isUsableOpenStreetMapFeature(
                access = "yes",
                disused = null,
                abandoned = null,
                motorVehicle = "no"
            )
        )
        assertFalse(
            isUsableOpenStreetMapFeature(
                access = "yes",
                disused = null,
                abandoned = null,
                motorcar = "private"
            )
        )
    }

    @Test
    fun mapsRestaurantCafeAndFoodCourtTagsToFoodAmenity() {
        assertTrue(isOpenStreetMapFoodAmenity("restaurant"))
        assertTrue(isOpenStreetMapFoodAmenity("fast_food"))
        assertTrue(isOpenStreetMapFoodAmenity("cafe"))
        assertTrue(isOpenStreetMapFoodAmenity("food_court"))
        assertTrue(isOpenStreetMapFoodAmenity(null, "yes"))
        assertTrue(isOpenStreetMapFoodAmenity("cafe", "no"))
        assertFalse(isOpenStreetMapFoodAmenity("fuel"))
        assertFalse(isOpenStreetMapFoodAmenity(null))
        assertFalse(isOpenStreetMapFoodAmenity(null, "no"))
    }

    @Test
    fun directOsmAmenityTagsMapToConfirmedHighwayPanelAmenities() {
        assertEquals(HighwayAmenity.GAS_STATION, openStreetMapAmenityFromTag("fuel"))
        assertEquals(HighwayAmenity.RESTAURANT, openStreetMapAmenityFromTag("restaurant"))
        assertEquals(HighwayAmenity.RESTAURANT, openStreetMapAmenityFromTag("cafe"))
        assertEquals(HighwayAmenity.RESTAURANT, openStreetMapAmenityFromTag("food_court"))
        assertEquals(HighwayAmenity.RESTROOM, openStreetMapAmenityFromTag("toilets"))
        assertEquals(HighwayAmenity.SHOWER, openStreetMapAmenityFromTag("shower"))
        assertEquals(HighwayAmenity.DRINKING_WATER, openStreetMapAmenityFromTag("drinking_water"))
        assertEquals(HighwayAmenity.ATM, openStreetMapAmenityFromTag("atm"))
        assertEquals(HighwayAmenity.VENDING_MACHINE, openStreetMapAmenityFromTag("vending_machine"))
        assertNull(openStreetMapAmenityFromTag("parking"))
        assertNull(openStreetMapAmenityFromTag(null))
    }

}
