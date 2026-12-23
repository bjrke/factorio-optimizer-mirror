package de.bjrke.factorio.optimizer.common.blueprint.placing.compaction

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.markTunnel
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeInserter
import de.bjrke.factorio.optimizer.common.blueprint.layout.placePipe
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeTunnel
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class UndergroundStretcherTest : BaseGameCtxTest() {

    private fun placer() = testPlacer(undergroundRange = 6)

    /** A short run followed by the plain lane it may swallow. */
    private fun LayoutPlacer.tunnelWithLane() {
        placeTunnel(ironPlate, Coordinate(0, 0), Coordinate(2, 0), EAST)
        for (x in 3..5) placeBelt(Coordinate(x, 0), ironPlate, EAST)
        placeBelt(Coordinate(6, 0), ironPlate, EAST)
    }

    @Test
    fun aRunSwallowsAPlainLaneWhenNothingUsesIt() {
        val placer = placer()
        placer.tunnelWithLane()

        UndergroundStretcher(placer).stretchAll()

        val output = assertIs<UndergroundBeltEntity>(placer.entityAt(Coordinate(5, 0)))
        assertEquals(Io.OUTPUT, output.io)
    }

    @Test
    fun aRunDoesNotGrowOntoAnExistingTunnelSpan() {
        val placer = placer()
        placer.tunnelWithLane()
        // the candidate end at (3,0) is buried; the current end at (2,0) is not
        placer.markTunnel(Coordinate(2, 0), Coordinate(4, 0), pipe = false)

        UndergroundStretcher(placer).stretchAll(merge = false)

        val output = assertIs<UndergroundBeltEntity>(placer.entityAt(Coordinate(2, 0)))
        assertAll(
            { assertEquals(Io.OUTPUT, output.io) },
            { assertIs<BeltEntity>(placer.entityAt(Coordinate(3, 0))) },
        )
    }

    @Test
    fun aRunLeavesAHalfBeltLane() {
        val placer = placer()
        placer.placeTunnel(ironPlate, Coordinate(0, 0), Coordinate(2, 0), EAST)
        // a product lane fills one lane only; a tunnel would lose that lane, so it must stay
        for (x in 3..6) {
            placer.placeBelt(Coordinate(x, 0), LaneLoad.half(ironPlate, left = false), EAST)
        }

        UndergroundStretcher(placer).stretchAll()

        val output = assertIs<UndergroundBeltEntity>(placer.entityAt(Coordinate(2, 0)))
        assertAll(
            { assertEquals(Io.OUTPUT, output.io) },
            { assertIs<BeltEntity>(placer.entityAt(Coordinate(3, 0))) },
        )
    }

    @Test
    fun aRunLeavesTheBeltUnderAnInserter() {
        val placer = placer()
        placer.tunnelWithLane()
        // the inserter takes from (3, 0); the run must not swallow that belt
        placer.placeInserter(Coordinate(3, 1), Direction.NORTH, setOf(ironPlate))

        UndergroundStretcher(placer).stretchAll()

        val output = assertIs<UndergroundBeltEntity>(placer.entityAt(Coordinate(2, 0)))
        assertAll(
            { assertIs<BeltEntity>(placer.entityAt(Coordinate(3, 0))) },
            { assertEquals(Io.OUTPUT, output.io) },
        )
    }

    /**
     * A machine port is a plain pipe on the machine edge, and the run grows over the straight lane
     * continuation on either side of it. The port is recognized on the settled board, so a port
     * that a compaction shift moved is still protected.
     */
    @Test
    fun aRunLeavesTheMachinePortPastItsOutput() {
        val placer = placer()
        placer.place(
            MachineEntity(
                Factory.ASSEMBLING_MACHINE_3,
                Area(1, 5, 3, 3),
                "assembling-machine-3",
            ),
        )
        placer.placeTunnel(water, Coordinate(0, 1), Coordinate(0, 4), SOUTH)
        // the port pipe feeds the machine, and two more pipes continue the lane past it
        for (y in 5..7) placer.placePipe(Coordinate(0, y), water)

        UndergroundStretcher(placer).stretchAll()

        val output = assertIs<PipeToGroundEntity>(placer.entityAt(Coordinate(0, 4)))
        assertAll(
            { assertIs<PipeEntity>(placer.entityAt(Coordinate(0, 5))) },
            { assertEquals(Io.OUTPUT, output.io) },
        )
    }

    /**
     * The entrance a grown run moves back onto must still be fed straight. The corner belt it
     * swallows is followed by a foreign belt, not by the same material, so the run stops; the
     * reported rocket-silo layout moved a copper-cable entrance off its feeder this way.
     */
    @Test
    fun aRunDoesNotMoveItsEntranceOntoAForeignFeed() {
        val placer = placer()
        placer.placeTunnel(ironPlate, Coordinate(4, 0), Coordinate(2, 0), WEST)
        placer.placeBelt(Coordinate(5, 0), ironPlate, WEST)
        placer.placeBelt(Coordinate(6, 0), copperPlate, WEST)

        UndergroundStretcher(placer).stretchAll()

        assertAll(
            { assertIs<UndergroundBeltEntity>(placer.entityAt(Coordinate(4, 0))) },
            { assertIs<BeltEntity>(placer.entityAt(Coordinate(5, 0))) },
        )
    }

    /**
     * An exit may only grow onto a lane of its own material: a foreign belt would take the run's
     * material and merge it into another lane.
     */
    @Test
    fun aRunDoesNotGrowItsExitIntoAForeignLane() {
        val placer = placer()
        placer.placeTunnel(ironPlate, Coordinate(0, 0), Coordinate(2, 0), EAST)
        placer.placeBelt(Coordinate(3, 0), ironPlate, EAST)
        placer.placeBelt(Coordinate(4, 0), copperPlate, EAST)

        UndergroundStretcher(placer).stretchAll()

        assertAll(
            { assertIs<UndergroundBeltEntity>(placer.entityAt(Coordinate(2, 0))) },
            { assertIs<BeltEntity>(placer.entityAt(Coordinate(3, 0))) },
        )
    }

    /**
     * An exit may grow into a splitter: it takes items on its back and hands them along, so the
     * output pours straight into it. The reported logistic-science layout's iron-plate run left a
     * lone belt in front of a splitter, and that belt kept its row from compacting.
     */
    @Test
    fun aRunGrowsItsExitIntoASplitter() {
        val placer = placer()
        placer.placeTunnel(ironPlate, Coordinate(0, 0), Coordinate(2, 0), EAST)
        placer.placeBelt(Coordinate(3, 0), ironPlate, EAST)
        placer.place(
            SplitterEntity(
                Area(4, 0, 1, 2),
                "fast-splitter",
                ironPlate,
                EAST,
            ),
        )

        UndergroundStretcher(placer).stretchAll()

        val output = assertIs<UndergroundBeltEntity>(placer.entityAt(Coordinate(3, 0)))
        assertAll(
            { assertEquals(Io.OUTPUT, output.io) },
            { assertIs<SplitterEntity>(placer.entityAt(Coordinate(4, 0))) },
        )
    }

    /** A splitter of another material is not a lane continuation. */
    @Test
    fun aRunDoesNotGrowItsExitIntoAForeignSplitter() {
        val placer = placer()
        placer.placeTunnel(ironPlate, Coordinate(0, 0), Coordinate(2, 0), EAST)
        placer.placeBelt(Coordinate(3, 0), ironPlate, EAST)
        placer.place(
            SplitterEntity(
                Area(4, 0, 1, 2),
                "fast-splitter",
                copperPlate,
                EAST,
            ),
        )

        UndergroundStretcher(placer).stretchAll()

        val output = assertIs<UndergroundBeltEntity>(placer.entityAt(Coordinate(2, 0)))
        assertAll(
            { assertEquals(Io.OUTPUT, output.io) },
            { assertIs<BeltEntity>(placer.entityAt(Coordinate(3, 0))) },
        )
    }
}
