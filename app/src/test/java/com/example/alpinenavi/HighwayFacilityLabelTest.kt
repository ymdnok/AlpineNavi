package com.example.alpinenavi

import org.junit.Assert.assertEquals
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
}
