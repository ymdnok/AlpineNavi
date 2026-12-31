package com.example.alpinenavi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadWarningSignsTest {
    private fun way(
        id: String,
        highway: String,
        nodes: List<Long>,
        points: List<Pair<Double, Double>>
    ) = RoadWarningWay(id, highway, nodes, points, emptyMap())

    @Test
    fun roadWarningCoordinatesMustBeGeographicallyValid() {
        assertTrue(isValidRoadWarningCoordinate(35.0, 139.0))
        assertFalse(isValidRoadWarningCoordinate(Double.NaN, 139.0))
        assertFalse(isValidRoadWarningCoordinate(35.0, Double.NEGATIVE_INFINITY))
        assertFalse(isValidRoadWarningCoordinate(91.0, 139.0))
        assertFalse(isValidRoadWarningCoordinate(35.0, 181.0))
    }

    @Test
    fun invalidRoadGeometryCannotProduceProjectionOrCumulativeDistance() {
        val invalid = RoadWarningWay(
            "way/invalid",
            "residential",
            listOf(1L, 2L),
            listOf(35.0 to 139.0, Double.NaN to 139.001),
            emptyMap()
        )

        assertTrue(invalid.project(35.0, 139.0005) == null)
        assertTrue(invalid.cumulative().isEmpty())
        assertTrue(way(
            "way/valid",
            "residential",
            listOf(1L, 2L),
            listOf(35.0 to 139.0, 35.001 to 139.0)
        ).project(35.0005, 139.0) != null)
    }

    @Test
    fun roadProjectionUsesCachedCumulativeDistanceForSegmentProgress() {
        val road = way(
            "way/projection",
            "primary",
            listOf(1L, 2L, 3L, 4L),
            listOf(
                35.0 to 139.0,
                35.0 to 139.001,
                35.0 to 139.002,
                35.0 to 139.003
            )
        )
        val cumulative = road.cumulative()
        val projection = road.project(35.0, 139.0015)

        assertTrue(projection != null)
        assertEquals(
            cumulative[1] + (cumulative[2] - cumulative[1]) * 0.5,
            projection!!.along,
            1.0
        )
    }

    @Test
    fun laneReductionIsShownOnMajorRoadsWithinRoadSpecificRange() {
        val road = way(
            "way/primary",
            "primary",
            listOf(1L, 2L, 3L, 4L),
            listOf(35.0 to 139.0, 35.0 to 139.002, 35.0 to 139.004, 35.0 to 139.006)
        )
        val mark = RoadWarningMark(
            id = "node/2/lane",
            kind = RoadWarningKind.LANE_REDUCTION,
            lat = 35.0,
            lon = 139.002,
            node = 2L
        )

        val insideRange = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(mark), listOf(road)),
            lat = 35.0,
            lon = 139.001,
            heading = 90.0,
            previousRoadId = null
        )
        assertEquals(RoadWarningKind.LANE_REDUCTION, insideRange.visible.single().kind)

        val outsideGeneralRoadRange = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(mark), listOf(road)),
            lat = 35.0,
            lon = 139.0,
            heading = 90.0,
            previousRoadId = null
        )
        assertTrue(outsideGeneralRoadRange.visible.isEmpty())
    }

    @Test
    fun laneReductionUsesLongerRangeOnFastRoadsButNotMinorRoads() {
        val fastRoad = way(
            "way/motorway",
            "motorway",
            listOf(1L, 2L, 3L, 4L),
            listOf(35.0 to 139.0, 35.0 to 139.002, 35.0 to 139.004, 35.0 to 139.006)
        )
        val mark = RoadWarningMark(
            id = "node/3/lane",
            kind = RoadWarningKind.LANE_REDUCTION,
            lat = 35.0,
            lon = 139.004,
            node = 3L
        )
        val fastResult = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(mark), listOf(fastRoad)),
            lat = 35.0,
            lon = 139.001,
            heading = 90.0,
            previousRoadId = null
        )
        assertEquals(RoadWarningKind.LANE_REDUCTION, fastResult.visible.single().kind)

        val minorRoad = way(
            "way/tertiary",
            "tertiary",
            fastRoad.nodes,
            fastRoad.points
        )
        val minorResult = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(mark), listOf(minorRoad)),
            lat = 35.0,
            lon = 139.001,
            heading = 90.0,
            previousRoadId = null
        )
        assertTrue(minorResult.visible.isEmpty())
    }

    @Test
    fun levelCrossingUsesNormalApproachRangeAndOnlyExtendsAfterRealTurnIn() {
        val previousRoad = way(
            "way/approach",
            "residential",
            listOf(10L, 11L, 12L),
            listOf(35.0 to 138.998, 35.0 to 139.0, 35.0 to 139.002)
        )
        val currentRoad = way(
            "way/turn-in",
            "residential",
            listOf(20L, 21L, 22L, 23L),
            listOf(35.0 to 139.0, 35.002 to 139.0, 35.004 to 139.0, 35.006 to 139.0)
        )
        val crossing = RoadWarningMark(
            id = "node/21/crossing",
            kind = RoadWarningKind.LEVEL_CROSSING,
            lat = 35.002,
            lon = 139.0,
            node = 21L
        )
        val snapshot = RoadWarningSnapshot(listOf(crossing), listOf(previousRoad, currentRoad))

        val afterTurn = RoadWarningSigns.evaluate(
            snapshot,
            lat = 35.0,
            lon = 139.0,
            heading = 0.0,
            previousRoadId = previousRoad.id
        )
        assertEquals(RoadWarningKind.LEVEL_CROSSING, afterTurn.visible.single().kind)

        val withoutTurnContext = RoadWarningSigns.evaluate(
            snapshot,
            lat = 35.0,
            lon = 139.0,
            heading = 0.0,
            previousRoadId = null
        )
        assertTrue(withoutTurnContext.visible.isEmpty())
    }

    @Test
    fun stopWarningsDoNotAppearOnFastRoads() {
        val motorway = way(
            "way/motorway-stop",
            "motorway",
            listOf(1L, 2L, 3L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.002)
        )
        val stop = RoadWarningMark(
            id = "node/2/stop",
            kind = RoadWarningKind.STOP,
            lat = 35.0,
            lon = 139.001,
            node = 2L
        )
        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(stop), listOf(motorway)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )
        assertTrue(result.visible.isEmpty())
    }

    @Test
    fun wayAttachedDirectionDoesNotLeakToOppositeTraffic() {
        val road = way(
            "way/directional",
            "primary",
            listOf(1L, 2L, 3L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.002)
        )
        val backwardOnlySign = RoadWarningMark(
            id = "node/2/stop-backward",
            kind = RoadWarningKind.STOP,
            lat = 35.0,
            lon = 139.001,
            node = 2L,
            direction = "backward"
        )
        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(backwardOnlySign), listOf(road)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )
        assertFalse(result.visible.any { it.kind == RoadWarningKind.STOP })
    }
    @Test
    fun wayMappedLaneReductionUsesMappedConvergencePoint() {
        val main = RoadWarningWay(
            "way/main",
            "primary",
            listOf(1L, 2L, 3L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.003),
            mapOf("traffic_sign:forward" to "JP:211")
        )
        val mergingLane = way(
            "way/ending-lane",
            "residential",
            listOf(2L, 4L),
            listOf(35.0 to 139.001, 35.0005 to 139.001)
        )
        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(emptyList(), listOf(main, mergingLane)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )
        assertEquals(RoadWarningKind.LANE_REDUCTION, result.visible.single().kind)
    }

    @Test
    fun mergeSignRemainsVisibleWhenJoiningBranchIsNotMapped() {
        val road = way(
            "way/primary-merge",
            "primary",
            listOf(1L, 2L, 3L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.003)
        )
        val merge = RoadWarningMark(
            id = "node/2/merge",
            kind = RoadWarningKind.MERGE,
            lat = 35.0,
            lon = 139.001,
            node = 2L
        )
        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(merge), listOf(road)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )

        assertEquals(RoadWarningKind.MERGE, result.visible.single().kind)
    }

    @Test
    fun standaloneStopSignIsSupportedOnlyWhenFacingDirectionCanBeMatched() {
        // Standalone physical signs are converted into a facing-bearing mark by
        // the OSM parser. The evaluator then associates them with the road.
        val road = way(
            "way/residential",
            "residential",
            listOf(1L, 2L, 3L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.002)
        )
        val standaloneStop = RoadWarningMark(
            id = "node/stop-sign",
            kind = RoadWarningKind.STOP,
            lat = 35.0,
            lon = 139.001,
            node = null,
            facingBearing = 270.0
        )
        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(standaloneStop), listOf(road)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )

        assertEquals(RoadWarningKind.STOP, result.visible.single().kind)
    }

    @Test
    fun wayAttachedAbsoluteSignFacingDoesNotWarnOppositeTraffic() {
        val road = way(
            "way/primary",
            "primary",
            listOf(1L, 2L, 3L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.002)
        )
        val eastFacingStop = RoadWarningMark(
            id = "node/2/stop-facing-east",
            kind = RoadWarningKind.STOP,
            lat = 35.0,
            lon = 139.001,
            node = 2L,
            facingBearing = 90.0
        )
        val eastbound = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(eastFacingStop), listOf(road)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )
        assertTrue(eastbound.visible.none { it.kind == RoadWarningKind.STOP })
    }

    @Test
    fun nodeWithMergeAndLaneReductionSignsKeepsBothWarnings() {
        val road = way(
            "way/primary",
            "primary",
            listOf(1L, 2L, 3L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.002)
        )
        val merge = RoadWarningMark(
            id = "node/2/MERGE",
            kind = RoadWarningKind.MERGE,
            lat = 35.0,
            lon = 139.001,
            node = 2L
        )
        val lane = RoadWarningMark(
            id = "node/2/LANE_REDUCTION",
            kind = RoadWarningKind.LANE_REDUCTION,
            lat = 35.0,
            lon = 139.001,
            node = 2L
        )
        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(merge, lane), listOf(road)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )

        assertEquals(
            setOf(RoadWarningKind.MERGE, RoadWarningKind.LANE_REDUCTION),
            result.visible.map { it.kind }.toSet()
        )
    }

    @Test
    fun nearestWarningOfEachKindWinsRegardlessOfDataSourceOrder() {
        val road = way(
            "way/residential",
            "residential",
            listOf(1L, 2L, 3L, 4L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.002, 35.0 to 139.003)
        )
        val farther = RoadWarningMark(
            id = "node/far-stop",
            kind = RoadWarningKind.STOP,
            lat = 35.0,
            lon = 139.0014,
            node = 3L
        )
        val nearer = RoadWarningMark(
            id = "node/near-stop",
            kind = RoadWarningKind.STOP,
            lat = 35.0,
            lon = 139.0008,
            node = 2L
        )
        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(farther, nearer), listOf(road)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )

        assertEquals("node/near-stop", result.visible.single().id)
    }

    @Test
    fun recognizesJapaneseStopSignCodeAndMultipleSigns() {
        assertTrue(isJapaneseStopSignTag("JP:330"))
        assertTrue(isJapaneseStopSignTag("JP:330;JP:210"))
        assertTrue(isJapaneseStopSignTag("JP:330:1"))
        assertTrue(isJapaneseStopSignTag("stop"))
        assertFalse(isJapaneseStopSignTag("JP:3300"))
        assertFalse(isJapaneseStopSignTag("JP:210"))
    }


    @Test
    fun mergeAndLaneReductionCodesAcceptVariantsButRejectLongerUnrelatedCodes() {
        assertTrue(isJapaneseMergeSignTag("JP:210"))
        assertTrue(isJapaneseMergeSignTag("JP:210:1"))
        assertTrue(isJapaneseMergeSignTag("JP:330;JP:210:2"))
        assertFalse(isJapaneseMergeSignTag("JP:2100"))
        assertFalse(isJapaneseMergeSignTag("JP:211"))
        assertTrue(isJapaneseLaneReductionSignTag("JP:211"))
        assertTrue(isJapaneseLaneReductionSignTag("JP:211:1"))
        assertFalse(isJapaneseLaneReductionSignTag("JP:2110"))
        assertFalse(isJapaneseLaneReductionSignTag("JP:210"))
    }

    @Test
    fun levelCrossingIsSuppressedOnFastRoads() {
        val motorway = way(
            "way/motorway-crossing",
            "motorway",
            listOf(1L, 2L, 3L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.002)
        )
        val crossing = RoadWarningMark(
            id = "node/2/crossing",
            kind = RoadWarningKind.LEVEL_CROSSING,
            lat = 35.0,
            lon = 139.001,
            node = 2L
        )

        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(crossing), listOf(motorway)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )

        assertTrue(result.visible.none { it.kind == RoadWarningKind.LEVEL_CROSSING })
    }

    @Test
    fun stopSignUsesShortApproachRangeOnOrdinaryRoads() {
        val road = way(
            "way/residential-stop",
            "residential",
            listOf(1L, 2L, 3L, 4L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.002, 35.0 to 139.003)
        )
        val stop = RoadWarningMark(
            id = "node/2/stop",
            kind = RoadWarningKind.STOP,
            lat = 35.0,
            lon = 139.0015,
            node = 2L
        )

        val withinRange = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(stop), listOf(road)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )
        assertEquals(RoadWarningKind.STOP, withinRange.visible.single().kind)

        val beyondRange = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(stop), listOf(road)),
            lat = 35.0,
            lon = 139.0,
            heading = 90.0,
            previousRoadId = null
        )
        assertTrue(beyondRange.visible.none { it.kind == RoadWarningKind.STOP })
    }

    @Test
    fun mergeWarningUsesLongerFastRoadRangeAndExcludesMinorRoads() {
        val fastRoad = way(
            "way/motorway-merge",
            "motorway",
            listOf(1L, 2L, 3L, 4L),
            listOf(35.0 to 139.0, 35.0 to 139.001, 35.0 to 139.003, 35.0 to 139.004)
        )
        val merge = RoadWarningMark(
            id = "node/3/merge",
            kind = RoadWarningKind.MERGE,
            lat = 35.0,
            lon = 139.003,
            node = 3L
        )
        val fastResult = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(merge), listOf(fastRoad)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )
        assertEquals(RoadWarningKind.MERGE, fastResult.visible.single().kind)

        val minorRoad = way(
            "way/tertiary-merge",
            "tertiary",
            fastRoad.nodes,
            fastRoad.points
        )
        val minorResult = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(merge), listOf(minorRoad)),
            lat = 35.0,
            lon = 139.0005,
            heading = 90.0,
            previousRoadId = null
        )
        assertTrue(minorResult.visible.isEmpty())
    }


    @Test
    fun directionalStopSignsResolveTheirAffectedTrafficDirection() {
        assertEquals(
            "forward",
            resolveRoadSignRelativeDirection(null, "JP:330", null, null)
        )
        assertEquals(
            "backward",
            resolveRoadSignRelativeDirection(null, null, "stop", null)
        )
        assertEquals(
            null,
            resolveRoadSignRelativeDirection(null, "JP:330", "JP:330", null)
        )
        assertEquals(
            "backward",
            resolveRoadSignRelativeDirection("backward", "JP:330", null, "forward")
        )
    }


    @Test
    fun mixedSignKindsKeepTheirOwnForwardAndBackwardDirections() {
        assertEquals(
            "forward",
            resolveRoadSignRelativeDirection(
                trafficSignDirection = null,
                forwardSigns = "JP:330",
                backwardSigns = "JP:210",
                direction = null,
                kind = RoadWarningKind.STOP
            )
        )
        assertEquals(
            "backward",
            resolveRoadSignRelativeDirection(
                trafficSignDirection = null,
                forwardSigns = "JP:330",
                backwardSigns = "JP:210",
                direction = null,
                kind = RoadWarningKind.MERGE
            )
        )
        assertEquals(
            "forward",
            resolveRoadSignRelativeDirection(
                trafficSignDirection = null,
                forwardSigns = "JP:211",
                backwardSigns = "JP:330",
                direction = null,
                kind = RoadWarningKind.LANE_REDUCTION
            )
        )
    }

    @Test
    fun aSignRegisteredForBothDirectionsHasNoSingleRelativeDirection() {
        assertEquals(
            null,
            resolveRoadSignRelativeDirection(
                trafficSignDirection = null,
                forwardSigns = "JP:330",
                backwardSigns = "JP:330",
                direction = null,
                kind = RoadWarningKind.STOP
            )
        )
    }

    @Test
    fun mergeVariantsCollapseOnlyWhenTheyReferToSamePhysicalNode() {
        val warnings = listOf(
            RoadWarningDisplay("node/42/MERGE", RoadWarningKind.MERGE, 75.0),
            RoadWarningDisplay("way/100/merge/42", RoadWarningKind.MERGE_RIGHT, 45.0),
            RoadWarningDisplay("node/42/MERGE_LEFT", RoadWarningKind.MERGE_LEFT, 22.0),
            RoadWarningDisplay("node/43/MERGE", RoadWarningKind.MERGE, 50.0),
            RoadWarningDisplay("node/stop/STOP", RoadWarningKind.STOP, 18.0)
        )

        val result = prioritizeRoadWarningDisplays(warnings)

        assertEquals(
            listOf("node/stop/STOP", "node/42/MERGE_LEFT", "node/43/MERGE"),
            result.map { it.id }
        )
        assertEquals("STOP:node/stop", result[0].eventKey)
        assertEquals("MERGE:node/42", result[1].eventKey)
        assertEquals("MERGE:node/43", result[2].eventKey)
    }

    @Test
    fun wayAndNodeLaneReductionForSameNodeAreDeduplicated() {
        val warnings = listOf(
            RoadWarningDisplay("way/200/lane-reduction/55", RoadWarningKind.LANE_REDUCTION, 80.0),
            RoadWarningDisplay("node/55/LANE_REDUCTION", RoadWarningKind.LANE_REDUCTION, 65.0)
        )

        val result = prioritizeRoadWarningDisplays(warnings)

        assertEquals(listOf("node/55/LANE_REDUCTION"), result.map { it.id })
    }

    @Test
    fun standaloneSignBearingRejectsOutOfRangeNumbers() {
        assertEquals(0.0, parseRoadSignFacingBearing("360")!!, 0.0)
        assertEquals(0.0, parseRoadSignFacingBearing("north")!!, 0.0)
        assertEquals(90.0, parseRoadSignFacingBearing("east")!!, 0.0)
        assertEquals(null, parseRoadSignFacingBearing("450"))
        assertEquals(null, parseRoadSignFacingBearing("-90"))
        assertEquals(null, parseRoadSignFacingBearing("NaN"))
    }

    @Test
    fun headingAt360DegreesIsTreatedAsNorth() {
        val road = way(
            "way/northbound",
            "residential",
            listOf(1L, 2L, 3L),
            listOf(35.0 to 139.0, 35.001 to 139.0, 35.002 to 139.0)
        )
        val stop = RoadWarningMark(
            id = "node/2/stop",
            kind = RoadWarningKind.STOP,
            lat = 35.001,
            lon = 139.0,
            node = 2L
        )

        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(listOf(stop), listOf(road)),
            lat = 35.0005,
            lon = 139.0,
            heading = 360.0,
            previousRoadId = null
        )

        assertEquals(RoadWarningKind.STOP, result.visible.single().kind)
    }

    @Test
    fun invalidWarningDistancesAreNotDisplayed() {
        val result = prioritizeRoadWarningDisplays(
            listOf(
                RoadWarningDisplay("nan", RoadWarningKind.STOP, Double.NaN),
                RoadWarningDisplay("negative", RoadWarningKind.STOP, -1.0),
                RoadWarningDisplay("valid", RoadWarningKind.STOP, 10.0)
            )
        )
        assertEquals(listOf("valid"), result.map { it.id })
    }


    @Test
    fun directionSignUsesOnlyTheCurrentTravelDirectionTags() {
        val road = RoadWarningWay(
            id = "way/blue-sign",
            highway = "primary",
            nodes = listOf(1L, 2L, 3L),
            points = listOf(35.0 to 139.0, 35.0 to 139.002, 35.0 to 139.004),
            tags = mapOf(
                "destination:forward" to "大宮;熊谷",
                "destination:backward" to "川越",
                "destination:ref:forward" to "国道17号",
                "turn:lanes:forward" to "through|left"
            )
        )
        val forward = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(emptyList(), listOf(road)),
            lat = 35.0, lon = 139.001, heading = 90.0, previousRoadId = null
        ).directionSign
        assertEquals(listOf("大宮", "熊谷"), forward?.destinations)
        assertEquals(listOf("国道17号"), forward?.roadReferences)
        assertEquals(listOf("↑", "←"), forward?.arrows)

        val backward = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(emptyList(), listOf(road)),
            lat = 35.0, lon = 139.003, heading = 270.0, previousRoadId = null
        ).directionSign
        assertEquals(listOf("川越"), backward?.destinations)
    }

    @Test
    fun genericDestinationAndLaneTagsAreNotBorrowedForTheReverseDirection() {
        val road = RoadWarningWay(
            id = "way/generic-tags", highway = "primary",
            nodes = listOf(1L, 2L),
            points = listOf(35.0 to 139.0, 35.0 to 139.002),
            tags = mapOf(
                "destination" to "さいたま新都心",
                "destination:ref" to "国道17号",
                "turn:lanes" to "through|left"
            )
        )
        val forward = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(emptyList(), listOf(road)),
            lat = 35.0, lon = 139.001, heading = 90.0, previousRoadId = null
        ).directionSign
        assertEquals(listOf("さいたま新都心"), forward?.destinations)
        assertEquals(listOf("国道17号"), forward?.roadReferences)
        assertEquals(listOf("↑", "←"), forward?.arrows)

        val reverse = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(emptyList(), listOf(road)),
            lat = 35.0, lon = 139.001, heading = 270.0, previousRoadId = null
        ).directionSign
        assertTrue(reverse == null)
    }

    @Test
    fun directionSignDoesNotInventDestinationsWhenTheRoadHasNoSignTags() {
        val road = way(
            "way/no-sign", "primary", listOf(1L, 2L),
            listOf(35.0 to 139.0, 35.0 to 139.002)
        )
        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(emptyList(), listOf(road)),
            lat = 35.0, lon = 139.001, heading = 90.0, previousRoadId = null
        )
        assertTrue(result.directionSign == null)
    }

    @Test
    fun motorwayDoesNotShowOrdinaryBlueDirectionSigns() {
        val motorway = RoadWarningWay(
            id = "way/motorway-sign", highway = "motorway",
            nodes = listOf(1L, 2L),
            points = listOf(35.0 to 139.0, 35.0 to 139.002),
            tags = mapOf("destination:forward" to "東京")
        )
        val result = RoadWarningSigns.evaluate(
            RoadWarningSnapshot(emptyList(), listOf(motorway)),
            lat = 35.0, lon = 139.001, heading = 90.0, previousRoadId = null
        )
        assertTrue(result.directionSign == null)
    }

}
