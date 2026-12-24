package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.CENTER
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.LEFT
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.RIGHT
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import kotlin.test.Test
import kotlin.test.assertEquals

private const val BELT = "transport-belt"

class ConveyorFlowTest : BaseGameCtxTest() {

    private fun belt(
        x: Int,
        y: Int,
        direction: Direction = EAST,
        load: LaneLoad = LaneLoad.full(ironOre),
    ) = BeltEntity(areaTile(x, y), BELT, direction, load)

    @Test
    fun sideLoadUsesTheTargetsNearLaneWithoutFilteringForeignMaterial() {
        val targetLoad = LaneLoad.full(copperPlate)
        val flow =
            materialFlow(
                listOf(
                    belt(0, 0),
                    belt(1, 0, NORTH, targetLoad),
                    belt(1, 1, NORTH, targetLoad),
                ),
            )

        assertEquals(
            listOf(
                FlowEdge(0, 1, ironOre, LEFT, LEFT),
                FlowEdge(0, 1, ironOre, RIGHT, LEFT),
            ),
            flow.edges.filter { it.fromNode == 0 },
        )
    }

    @Test
    fun perpendicularFeedKeepsTheTurnCandidateAndAddsTheNearLane() {
        val targetLoad = LaneLoad.mixed(ironOre, gear)
        val flow =
            materialFlow(
                listOf(
                    belt(1, 0, WEST, LaneLoad.half(gear, left = true)),
                    belt(0, 0, NORTH, targetLoad),
                ),
            )

        assertEquals(
            listOf(
                FlowEdge(0, 1, gear, LEFT, LEFT),
                FlowEdge(0, 1, gear, LEFT, RIGHT),
            ),
            flow.edges,
        )
    }

    @Test
    fun headOnCandidateHasNoTargetLaneGeometry() {
        val flow = materialFlow(listOf(belt(0, 0), belt(1, 0, WEST)))

        assertEquals(
            listOf(
                FlowEdge(0, 1, ironOre, LEFT, CENTER),
                FlowEdge(0, 1, ironOre, RIGHT, CENTER),
            ),
            flow.edges.filter { it.fromNode == 0 },
        )
    }

    @Test
    fun splitterOutputsFromEveryCoveredTile() {
        val splitter = SplitterEntity(Area(0, 0, 1, 2), "splitter", ironOre, EAST)

        val flow = materialFlow(listOf(splitter, belt(1, 0), belt(1, 1)))

        assertEquals(
            listOf(
                FlowEdge(0, 2, ironOre, LEFT, LEFT),
                FlowEdge(0, 2, ironOre, RIGHT, RIGHT),
                FlowEdge(1, 3, ironOre, LEFT, LEFT),
                FlowEdge(1, 3, ironOre, RIGHT, RIGHT),
            ),
            flow.edges,
        )
    }

    @Test
    fun loaderOutputSourcesFromItsFrontTileToBothTargetLanes() {
        val loader = LoaderEntity(Area(0, 0, 2, 1), "loader", ironOre, Io.OUTPUT, EAST)

        val flow = materialFlow(listOf(loader, belt(2, 0)))

        assertEquals(
            listOf(
                FlowEdge(1, 2, ironOre, CENTER, LEFT),
                FlowEdge(1, 2, ironOre, CENTER, RIGHT),
            ),
            flow.edges,
        )
    }

    @Test
    fun loaderNodesAreTargetsWithCenterGeometry() {
        val loader = LoaderEntity(Area(0, 0, 2, 1), "loader", ironOre, Io.INPUT, EAST)

        val flow = materialFlow(listOf(belt(-1, 0), loader))

        assertEquals(
            listOf(
                FlowEdge(0, 1, ironOre, LEFT, CENTER),
                FlowEdge(0, 1, ironOre, RIGHT, CENTER),
            ),
            flow.edges,
        )
    }
}
