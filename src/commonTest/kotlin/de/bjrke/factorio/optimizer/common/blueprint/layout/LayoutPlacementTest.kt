package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeSettings
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Signal
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.drainColumnWest
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayoutPlacementTest : BaseGameCtxTest() {

    @Test
    fun aCheatFluidSourceIsAFilteredInfinityPipe() {
        val placer = testPlacer()
        placer.placeFluidSource(BeltEnd.INFINITY_CHEST, Coordinate(4, 0), water)

        val pipe = placer.entityAt(Coordinate(4, 0)) as InfinityPipeEntity
        assertEquals(InfinityPipeSettings(water, temperature = 0), pipe.settings)
    }

    @Test
    fun aCheatFluidSinkIsAnUnfilteredInfinityPipe() {
        val placer = testPlacer()
        placer.placeFluidSource(BeltEnd.INFINITY_CHEST, Coordinate(4, 0), water, io = Io.OUTPUT)

        val pipe = placer.entityAt(Coordinate(4, 0)) as InfinityPipeEntity
        assertNull(pipe.settings)
    }

    /**
     * A drain's marker block starts on the column the solid output connector's strip starts on, so
     * a product belt and a drained fluid leave the factory on one column. Every belt end starts the
     * block on that same tile; only the marker inside it differs: the label sits on the middle
     * tile, the cheat sink is the single tile.
     */
    @Test
    fun aFluidOutletSitsOnTheColumnTheSolidConnectorUses() =
        assertTableOf(
            BeltEnd.CONSTANT_COMBINATOR to 2,
            BeltEnd.INFINITY_CHEST to 1,
            BeltEnd.BUFFER_CHEST to 2,
        ) { (beltEnd, offset) ->
            val placer = testPlacer()

            placer.placeFluidOutlet(Coordinate(4, 0), 8, beltEnd, water)

            val marker = assertNotNull(placer.entityAt(Coordinate(8 + offset, 0)))
            val material =
                when (marker) {
                    is InfinityPipeEntity -> marker.material
                    is MarkerEntity -> marker.signal.material
                    else -> null
                }
            assertAll(
                { assertEquals(water, material) },
                // only a cheat sink deletes the fluid; a label names it
                { assertEquals(beltEnd == BeltEnd.INFINITY_CHEST, marker is InfinityPipeEntity) },
                // the block starts on the first tile east of the feed column for every end
                { assertNotNull(placer.entityAt(Coordinate(9, 0))) },
                // and reaches exactly fluidMarkerWidth tiles past it
                { assertNull(placer.entityAt(Coordinate(9 + beltEnd.fluidMarkerWidth, 0))) },
                { assertEquals(emptyList(), validateLayout(placer.placed)) },
            )
        }

    /**
     * The connector's column comes from the drain block's own markers, not the board's east edge,
     * so an entity east of the block cannot pull the connector off the column.
     */
    @Test
    fun theDrainColumnComesFromItsMarkersNotTheEastEdge() =
        assertTableOf(
            BeltEnd.CONSTANT_COMBINATOR to 9,
            BeltEnd.INFINITY_CHEST to 9,
        ) { (beltEnd, west) ->
            val placer = testPlacer()
            placer.placeFluidOutlet(Coordinate(4, 0), 8, beltEnd, water)
            // a pole east of the block moves the board's edge, not the drain column
            placer.placePole(Coordinate(20, 0), PowerPole.MEDIUM_ELECTRIC_POLE)

            assertAll(
                { assertEquals(west, placer.drainColumnWest(setOf(water))) },
                { assertTrue(placer.endX - beltEnd.fluidMarkerWidth != west) },
            )
        }

    @Test
    fun aFluidOutletStretchesItsRunAcrossTheGap() {
        val placer = testPlacer()

        placer.placeFluidOutlet(Coordinate(4, 0), 20, BeltEnd.INFINITY_CHEST, water)

        // the run reaches the connector's column with the pipe tier's longest tunnels
        val sink = placer.entityAt(Coordinate(21, 0)) as InfinityPipeEntity
        assertAll(
            { assertEquals(water, sink.material) },
            { assertNull(sink.settings) },
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
        )
    }

    /**
     * A one-tile outlet is a plain pipe, so it joins every side and must not stand beside another
     * fluid. A longer run starts with a pipe-to-ground end whose closed side may touch anything.
     */
    @Test
    fun aOneTileOutletDoesNotMergeAForeignFluid() {
        val placer = testPlacer()
        placer.placePipe(Coordinate(4, 1), heavyOil)

        assertFalse(
            placer.placeFluidOutlet(Coordinate(4, 0), 4, BeltEnd.CONSTANT_COMBINATOR, water),
        )

        assertNull(placer.entityAt(Coordinate(4, 0)))
    }

    /**
     * An adjacent outlet link is a pair of pipe-to-ground ends; each end joins only on its mouth,
     * so a foreign fluid at either mouth would merge and must make placement fail without placing.
     */
    @Test
    fun anAdjacentOutletRunDoesNotMergeAForeignFluidAtEitherEnd() =
        assertTableOf(
            Triple(Coordinate(3, 0), Direction.EAST, "input"),
            Triple(Coordinate(6, 0), Direction.WEST, "output"),
        ) { (foreignTile, foreignDirection, end) ->
            val placer = testPlacer()
            placer.placeEnd(heavyOil, foreignTile, foreignDirection, Io.OUTPUT)

            val placed =
                placer.placeFluidOutlet(
                    Coordinate(4, 0),
                    5,
                    BeltEnd.CONSTANT_COMBINATOR,
                    water,
                )

            assertAll(
                { assertFalse(placed, "the $end mouth merged with the foreign fluid") },
                { assertNull(placer.entityAt(Coordinate(4, 0))) },
                { assertNull(placer.entityAt(Coordinate(5, 0))) },
                { assertNull(placer.entityAt(Coordinate(7, 0))) },
            )
        }

    /**
     * A pipe-to-ground end only joins on its mouth, so a foreign pipe beside its closed side is
     * fine even on an adjacent outlet link.
     */
    @Test
    fun anAdjacentOutletRunMayStandBesideAForeignClosedSide() {
        val placer = testPlacer()
        placer.placeInfinityPipeSink(Coordinate(3, 1), heavyOil)
        placer.placePipe(Coordinate(4, 1), heavyOil)
        placer.placePipe(Coordinate(5, 1), heavyOil)

        assertAll(
            {
                assertTrue(
                    placer.placeFluidOutlet(
                        Coordinate(4, 0),
                        5,
                        BeltEnd.CONSTANT_COMBINATOR,
                        water,
                    ),
                )
            },
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
        )
    }

    @Test
    fun aRealFluidSourceBuildsWestFromItsEnd() {
        val placer = testPlacer()
        placer.placeFluidSource(BeltEnd.CONSTANT_COMBINATOR, Coordinate(4, 0), water)

        val input = placer.entityAt(Coordinate(2, 0)) as PipeToGroundEntity
        val marker = placer.entityAt(Coordinate(3, 0)) as MarkerEntity
        val output = placer.entityAt(Coordinate(4, 0)) as PipeToGroundEntity
        assertAll(
            { assertEquals(Io.INPUT, input.io) },
            { assertEquals(Direction.EAST, input.direction) },
            { assertEquals(Signal(water, fluid = true), marker.signal) },
            { assertEquals(Io.OUTPUT, output.io) },
            { assertEquals(Direction.EAST, output.direction) },
            { assertEquals(output, placer.undergroundOutputOf(input)) },
        )
    }

    @Test
    fun removingAFluidSourceRemovesItsWholeBlock() {
        val placer = testPlacer()
        placer.placeFluidSource(BeltEnd.CONSTANT_COMBINATOR, Coordinate(4, 0), water)

        placer.removeFluidSource(BeltEnd.CONSTANT_COMBINATOR, Coordinate(4, 0))

        assertAll(
            { assertNull(placer.entityAt(Coordinate(2, 0))) },
            { assertNull(placer.entityAt(Coordinate(3, 0))) },
            { assertNull(placer.entityAt(Coordinate(4, 0))) },
        )
    }

    @Test
    fun aPipeOnlyMergesWithAForeignEndOnItsMouthSide() {
        val placer = testPlacer()
        // a water shaft end whose mouth faces south into a machine
        placer.placeEnd(water, Coordinate(4, 0), Direction.SOUTH, Io.OUTPUT)
        // a plain water pipe joins on every side
        placer.placePipe(Coordinate(8, 0), water)

        assertAll(
            // beside the closed side the heavy oil may stand
            { assertTrue(placer.canPlacePipes(Coordinate(3, 0), heavyOil)) },
            // on the mouth side it would join the water network
            { assertFalse(placer.canPlacePipes(Coordinate(4, 1), heavyOil)) },
            // a plain pipe has no closed side
            { assertFalse(placer.canPlacePipes(Coordinate(7, 0), heavyOil)) },
        )
    }

    @Test
    fun aLinkLongerThanThePipeReachSplitsIntoRuns() {
        val placer = testPlacer()

        val plan = placer.tunnelPlan(water, Coordinate(0, 0), Coordinate(13, 0))

        assertAll(
            // the pipe-to-ground reach is 10, so the link needs a second run beyond it
            {
                assertEquals(
                    listOf(
                        Coordinate(0, 0) to Coordinate(6, 0),
                        Coordinate(7, 0) to Coordinate(13, 0),
                    ),
                    plan.runs,
                )
            },
            // no surface tiles
            { assertEquals(emptyList(), plan.surface) },
            // the tiles a run passes under are not claimed; only its ends are
            {
                assertEquals(
                    setOf(
                        Coordinate(0, 0),
                        Coordinate(6, 0),
                        Coordinate(7, 0),
                        Coordinate(13, 0),
                    ),
                    plan.tiles.toSet(),
                )
            },
        )
    }

    @Test
    fun aLinkLongerThanThePipeReachSplitsIntoRuns2() {
        val placer = testPlacer()

        val plan = placer.tunnelPlan(water, Coordinate(0, 0), Coordinate(31, 0))

        assertAll(
            {
                assertEquals(
                    listOf(
                        Coordinate(0, 0) to Coordinate(7, 0),
                        Coordinate(8, 0) to Coordinate(15, 0),
                        Coordinate(16, 0) to Coordinate(23, 0),
                        Coordinate(24, 0) to Coordinate(31, 0),
                    ),
                    plan.runs,
                )
            },
            { assertEquals(emptyList(), plan.surface) },
        )
    }

    @Test
    fun aLinkLongerThanThePipeReachSplitsIntoRuns3() {
        val placer = testPlacer()

        assertTableOf(
            2 to 1,
            10 to 1,
            11 to 2,
            20 to 2,
            21 to 3,
            30 to 3,
            31 to 4,
            32 to 4,
            33 to 4,
            34 to 4,
            35 to 4,
            36 to 4,
            37 to 4,
            38 to 4,
            39 to 4,
            40 to 4,
        ) { (dist, segments) ->
            val plan = placer.tunnelPlan(water, Coordinate(0, 0), Coordinate(dist, 0))

            val segmentLengths = plan.runs.map { (f, t) -> (t.x - f.x) }.toSet()
            assertAll(
                { assertEquals(segments, plan.runs.size) },
                {
                    assertContains(
                        setOf(1, 2),
                        segmentLengths.size,
                    )
                },
                {
                    assertEquals(
                        setOf(
                            segmentLengths.min(),
                            segmentLengths.min() + segmentLengths.size - 1,
                        ),
                        segmentLengths,
                    )
                },
            )
        }
    }

    @Test
    fun aLinkLongerThanTheBeltReachSplitsIntoRunsOfThatTier() {
        val placer = testPlacer()

        val plan = placer.tunnelPlan(gear, Coordinate(0, 0), Coordinate(6, 0))

        assertAll(
            // the belt tier's reach is 4, not the pipe's 10
            {
                assertEquals(
                    listOf(
                        Coordinate(0, 0) to Coordinate(3, 0),
                        Coordinate(4, 0) to Coordinate(6, 0),
                    ),
                    plan.runs,
                )
            },
            { assertEquals(emptyList(), plan.surface) },
        )
    }

    @Test
    fun aSolidLinkIsLaidAsBeltsAndUndergroundBelts() {
        val placer = testPlacer()

        placer.placeTunnelPlan(placer.tunnelPlan(gear, Coordinate(0, 0), Coordinate(6, 0)))

        val input1 = placer.entityAt(Coordinate(0, 0)) as UndergroundBeltEntity
        val output1 = placer.entityAt(Coordinate(3, 0)) as UndergroundBeltEntity

        val input2 = placer.entityAt(Coordinate(4, 0)) as UndergroundBeltEntity
        val output2 = placer.entityAt(Coordinate(6, 0)) as UndergroundBeltEntity

        assertAll(
            { assertEquals(Io.INPUT, input1.io) },
            { assertEquals(Io.OUTPUT, output1.io) },
            { assertEquals(output1, placer.undergroundOutputOf(input1)) },
            { assertEquals(Direction.EAST, input1.direction) },
            { assertEquals(Direction.EAST, output1.direction) },
            { assertEquals(gear, input1.material) },
            { assertEquals(gear, output1.material) },
            { assertEquals(Io.INPUT, input2.io) },
            { assertEquals(Io.OUTPUT, output2.io) },
            { assertEquals(output2, placer.undergroundOutputOf(input2)) },
            { assertEquals(Direction.EAST, input2.direction) },
            { assertEquals(Direction.EAST, output2.direction) },
            { assertEquals(gear, input2.material) },
            { assertEquals(gear, output2.material) },
        )
    }

    @Test
    fun anUndergroundOutputFeedsTheNextRunDirectly() {
        val placer = testPlacer()
        // the first and last run still need a surface belt to feed and to empty onto
        placer.placeBelt(Coordinate(0, 0), gear, Direction.EAST)
        placer.placeTunnelPlan(placer.tunnelPlan(gear, Coordinate(1, 0), Coordinate(7, 0)))
        placer.placeBelt(Coordinate(8, 0), gear, Direction.EAST)

        assertEquals(emptyList(), validateLayout(placer.placed))
    }

    @Test
    fun adjacentPipeEndsPairInPlacementAndValidation() {
        val placer = testPlacer()
        placer.placeTunnel(water, Coordinate(1, 0), Coordinate(2, 0), Direction.EAST)
        val input = placer.entityAt(Coordinate(1, 0)) as PipeToGroundEntity
        val output = placer.entityAt(Coordinate(2, 0)) as PipeToGroundEntity

        assertAll(
            { assertEquals(output, placer.undergroundOutputOf(input)) },
            { assertEquals(output, findUndergroundOutput(LayoutIndex(placer.placed), input)) },
        )
    }

    @Test
    fun undergroundEndsWithDifferentLaneLoadsDoNotPair() {
        val placer = testPlacer()
        val half = LaneLoad.half(gear, left = true)
        placer.placeEnd(gear, Coordinate(1, 0), Direction.EAST, Io.INPUT, half)
        placer.placeEnd(gear, Coordinate(3, 0), Direction.EAST, Io.OUTPUT)
        placer.placeEnd(gear, Coordinate(4, 0), Direction.EAST, Io.OUTPUT, half)
        val input = placer.entityAt(Coordinate(1, 0)) as UndergroundBeltEntity
        val matching = placer.entityAt(Coordinate(4, 0)) as UndergroundBeltEntity

        assertAll(
            { assertEquals(matching, placer.undergroundOutputOf(input)) },
            { assertEquals(matching, findUndergroundOutput(LayoutIndex(placer.placed), input)) },
        )
    }

    @Test
    fun aTunnelUsesThePrototypesReachNotItsName() {
        val placer = testPlacer(undergroundRange = 6)
        placer.placeBelt(Coordinate(0, 0), gear, Direction.EAST)
        placer.placeTunnel(gear, Coordinate(1, 0), Coordinate(7, 0), Direction.EAST)
        placer.placeBelt(Coordinate(8, 0), gear, Direction.EAST)
        val input = placer.entityAt(Coordinate(1, 0)) as UndergroundBeltEntity
        val output = placer.entityAt(Coordinate(7, 0)) as UndergroundBeltEntity

        assertAll(
            { assertEquals(output, placer.undergroundOutputOf(input)) },
            { assertEquals(output, findUndergroundOutput(LayoutIndex(placer.placed), input)) },
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
        )
    }

    @Test
    fun aTunnelBeyondThePrototypesReachIsUnpaired() {
        val placer = testPlacer(undergroundRange = 4)
        placer.placeBelt(Coordinate(0, 0), gear, Direction.EAST)
        placer.placeTunnel(gear, Coordinate(1, 0), Coordinate(6, 0), Direction.EAST)
        placer.placeBelt(Coordinate(7, 0), gear, Direction.EAST)
        val input = placer.entityAt(Coordinate(1, 0)) as UndergroundBeltEntity
        val errors = validateLayout(placer.placed)

        assertAll(
            { assertNull(placer.undergroundOutputOf(input)) },
            { assertNull(findUndergroundOutput(LayoutIndex(placer.placed), input)) },
            { assertEquals(1, errors.size, errors.joinToString { it.message }) },
            { assertContains(errors.single().message, "unpaired") },
        )
    }

    @Test
    fun aLinkOffTheRowOrColumnIsRejected() {
        val placer = testPlacer()

        assertFailsWith<IllegalArgumentException> {
            placer.tunnelPlan(water, Coordinate(0, 0), Coordinate(3, 4))
        }
    }
}
