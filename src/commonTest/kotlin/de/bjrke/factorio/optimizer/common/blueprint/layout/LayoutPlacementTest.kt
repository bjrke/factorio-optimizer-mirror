package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeSettings
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Signal
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.drainColumnWest
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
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

    private fun newBoard() =
        LayoutBoard(
            names =
                LayoutNames(
                    belt = "transport-belt",
                    inserter = "inserter",
                    longInserter = "long-handed-inserter",
                ),
            undergroundRange = 4,
            temperatureOf = { 0 },
            bounds = Area(0, 0, 256, 256),
        )

    @Test
    fun aCheatFluidSourceIsAFilteredInfinityPipe() {
        val board = newBoard()
        board.placeFluidSource(BeltEnd.INFINITY_CHEST, Coordinate(4, 0), water)

        val pipe = board.entityAt(Coordinate(4, 0)) as InfinityPipeEntity
        assertEquals(InfinityPipeSettings(water, temperature = 0), pipe.settings)
    }

    @Test
    fun aCheatFluidSinkIsAnUnfilteredInfinityPipe() {
        val board = newBoard()
        board.placeFluidSource(BeltEnd.INFINITY_CHEST, Coordinate(4, 0), water, io = Io.OUTPUT)

        val pipe = board.entityAt(Coordinate(4, 0)) as InfinityPipeEntity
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
            val board = newBoard()

            board.placeFluidOutlet(Coordinate(4, 0), 8, beltEnd, water)

            val marker = assertNotNull(board.entityAt(Coordinate(8 + offset, 0)))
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
                { assertNotNull(board.entityAt(Coordinate(9, 0))) },
                // and reaches exactly fluidMarkerWidth tiles past it
                { assertNull(board.entityAt(Coordinate(9 + beltEnd.fluidMarkerWidth, 0))) },
                { assertEquals(emptyList(), validateLayout(board.placed)) },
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
            val board = newBoard()
            board.placeFluidOutlet(Coordinate(4, 0), 8, beltEnd, water)
            // a pole east of the block moves the board's edge, not the drain column
            board.placePole(Coordinate(20, 0))

            assertAll(
                { assertEquals(west, board.drainColumnWest(setOf(water))) },
                { assertTrue(board.endX - beltEnd.fluidMarkerWidth != west) },
            )
        }

    @Test
    fun aFluidOutletStretchesItsRunAcrossTheGap() {
        val board = newBoard()

        board.placeFluidOutlet(Coordinate(4, 0), 20, BeltEnd.INFINITY_CHEST, water)

        // the run reaches the connector's column with the pipe tier's longest tunnels
        val sink = board.entityAt(Coordinate(21, 0)) as InfinityPipeEntity
        assertAll(
            { assertEquals(water, sink.material) },
            { assertNull(sink.settings) },
            { assertEquals(emptyList(), validateLayout(board.placed)) },
        )
    }

    /**
     * A one-tile outlet is a plain pipe, so it joins every side and must not stand beside another
     * fluid. A longer run starts with a pipe-to-ground end whose closed side may touch anything.
     */
    @Test
    fun aOneTileOutletDoesNotMergeAForeignFluid() {
        val board = newBoard()
        board.placePipe(Coordinate(4, 1), heavyOil)

        assertFalse(board.placeFluidOutlet(Coordinate(4, 0), 4, BeltEnd.CONSTANT_COMBINATOR, water))

        assertNull(board.entityAt(Coordinate(4, 0)))
    }

    @Test
    fun aRealFluidSourceBuildsWestFromItsEnd() {
        val board = newBoard()
        board.placeFluidSource(BeltEnd.CONSTANT_COMBINATOR, Coordinate(4, 0), water)

        val input = board.entityAt(Coordinate(2, 0)) as PipeToGroundEntity
        val marker = board.entityAt(Coordinate(3, 0)) as MarkerEntity
        val output = board.entityAt(Coordinate(4, 0)) as PipeToGroundEntity
        assertAll(
            { assertEquals(Io.INPUT, input.io) },
            { assertEquals(Direction.EAST, input.direction) },
            { assertEquals(Signal(water, fluid = true), marker.signal) },
            { assertEquals(Io.OUTPUT, output.io) },
            { assertEquals(Direction.EAST, output.direction) },
            { assertEquals(output, board.undergroundOutputOf(input)) },
        )
    }

    @Test
    fun removingAFluidSourceRemovesItsWholeBlock() {
        val board = newBoard()
        board.placeFluidSource(BeltEnd.CONSTANT_COMBINATOR, Coordinate(4, 0), water)

        board.removeFluidSource(BeltEnd.CONSTANT_COMBINATOR, Coordinate(4, 0))

        assertAll(
            { assertNull(board.entityAt(Coordinate(2, 0))) },
            { assertNull(board.entityAt(Coordinate(3, 0))) },
            { assertNull(board.entityAt(Coordinate(4, 0))) },
        )
    }

    @Test
    fun aPipeOnlyMergesWithAForeignEndOnItsMouthSide() {
        val board = newBoard()
        // a water shaft end whose mouth faces south into a machine
        board.placeEnd(water, Coordinate(4, 0), Direction.SOUTH, Io.OUTPUT)
        // a plain water pipe joins on every side
        board.placePipe(Coordinate(8, 0), water)

        assertAll(
            // beside the closed side the heavy oil may stand
            { assertTrue(board.canPlacePipes(Coordinate(3, 0), heavyOil)) },
            // on the mouth side it would join the water network
            { assertFalse(board.canPlacePipes(Coordinate(4, 1), heavyOil)) },
            // a plain pipe has no closed side
            { assertFalse(board.canPlacePipes(Coordinate(7, 0), heavyOil)) },
        )
    }

    @Test
    fun aLinkLongerThanThePipeReachSplitsIntoRuns() {
        val board = newBoard()

        val plan = board.tunnelPlan(water, Coordinate(0, 0), Coordinate(13, 0))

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
        val board = newBoard()

        val plan = board.tunnelPlan(water, Coordinate(0, 0), Coordinate(31, 0))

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
        val board = newBoard()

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
            val plan = board.tunnelPlan(water, Coordinate(0, 0), Coordinate(dist, 0))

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
        val board = newBoard()

        val plan = board.tunnelPlan(gear, Coordinate(0, 0), Coordinate(6, 0))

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
        val board = newBoard()

        board.placeTunnels(gear, Coordinate(0, 0), Coordinate(6, 0))

        val input1 = board.entityAt(Coordinate(0, 0)) as UndergroundBeltEntity
        val output1 = board.entityAt(Coordinate(3, 0)) as UndergroundBeltEntity

        val input2 = board.entityAt(Coordinate(4, 0)) as UndergroundBeltEntity
        val output2 = board.entityAt(Coordinate(6, 0)) as UndergroundBeltEntity

        assertAll(
            { assertEquals(Io.INPUT, input1.io) },
            { assertEquals(Io.OUTPUT, output1.io) },
            { assertEquals(output1, board.undergroundOutputOf(input1)) },
            { assertEquals(Direction.EAST, input1.direction) },
            { assertEquals(Direction.EAST, output1.direction) },
            { assertEquals(gear, input1.material) },
            { assertEquals(gear, output1.material) },
            { assertEquals(Io.INPUT, input2.io) },
            { assertEquals(Io.OUTPUT, output2.io) },
            { assertEquals(output2, board.undergroundOutputOf(input2)) },
            { assertEquals(Direction.EAST, input2.direction) },
            { assertEquals(Direction.EAST, output2.direction) },
            { assertEquals(gear, input2.material) },
            { assertEquals(gear, output2.material) },
        )
    }

    @Test
    fun anUndergroundOutputFeedsTheNextRunDirectly() {
        val board = newBoard()
        // the first and last run still need a surface belt to feed and to empty onto
        board.placeBelt(Coordinate(0, 0), gear, Direction.EAST)
        board.placeTunnels(gear, Coordinate(1, 0), Coordinate(7, 0))
        board.placeBelt(Coordinate(8, 0), gear, Direction.EAST)

        assertEquals(emptyList(), validateLayout(board.placed))
    }

    @Test
    fun aLinkOffTheRowOrColumnIsRejected() {
        val board = newBoard()

        assertFailsWith<IllegalArgumentException> {
            board.tunnelPlan(water, Coordinate(0, 0), Coordinate(3, 4))
        }
    }
}
