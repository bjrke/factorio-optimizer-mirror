package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.CENTER
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.LEFT
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.RIGHT
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.crudeOil
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.water
import kotlin.test.Test
import kotlin.test.assertEquals

class UndergroundFlowTest : BaseGameCtxTest() {

    private fun belt(
        x: Int,
        direction: Direction = EAST,
        load: LaneLoad = LaneLoad.full(ironOre),
    ) = BeltEntity(areaTile(x, 0), "transport-belt", direction, load)

    private fun tunnel(x: Int, io: Io, load: LaneLoad = LaneLoad.full(ironOre)) =
        UndergroundBeltEntity(
            areaTile(x, 0),
            "underground-belt",
            load.material,
            EAST,
            io,
            load,
        )

    private fun pipe(x: Int, material: Material = water) =
        PipeEntity(areaTile(x, 0), "pipe", material)

    private fun ground(x: Int, io: Io, material: Material = water) =
        PipeToGroundEntity(areaTile(x, 0), "pipe-to-ground", material, EAST, io)

    @Test
    fun buriedInputPairsToOutputAndDoesNotFeedTheSpanAbove() {
        val mixed = LaneLoad.mixed(ironOre, copperPlate)
        val flow =
            materialFlow(
                listOf(
                    belt(0, load = mixed),
                    tunnel(1, Io.INPUT, mixed),
                    belt(2, NORTH, LaneLoad.full(ironPlate)),
                    tunnel(3, Io.OUTPUT, mixed),
                    belt(4, load = mixed),
                ),
            )

        assertEquals(
            listOf(
                FlowEdge(1, 3, ironOre, LEFT, LEFT, underground = true),
                FlowEdge(1, 3, copperPlate, RIGHT, RIGHT, underground = true),
            ),
            flow.edges.filter { it.fromNode == 1 },
        )
    }

    @Test
    fun mutualSurfacePipeJoinsAreBidirectionalAndKeepForeignSources() {
        val flow = materialFlow(listOf(pipe(0, water), pipe(1, crudeOil)))

        assertEquals(
            listOf(
                FlowEdge(0, 1, water, CENTER, CENTER),
                FlowEdge(1, 0, crudeOil, CENTER, CENTER),
            ),
            flow.edges,
        )
    }

    @Test
    fun pipeToGroundJoinsOnlyThroughItsMouth() {
        val flow =
            materialFlow(
                listOf(
                    ground(0, Io.OUTPUT),
                    pipe(1, crudeOil),
                    PipeEntity(areaTile(0, 1), "pipe", water),
                ),
            )

        assertEquals(
            listOf(
                FlowEdge(0, 1, water, CENTER, CENTER),
                FlowEdge(1, 0, crudeOil, CENTER, CENTER),
            ),
            flow.edges,
        )
    }

    @Test
    fun pipeInputAddsItsUndergroundPair() {
        val flow = materialFlow(listOf(ground(0, Io.INPUT), ground(3, Io.OUTPUT)))

        assertEquals(
            listOf(FlowEdge(0, 1, water, CENTER, CENTER, underground = true)),
            flow.edges,
        )
    }
}
