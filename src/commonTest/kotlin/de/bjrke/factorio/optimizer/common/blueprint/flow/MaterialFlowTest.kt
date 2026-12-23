package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.LEFT
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.RIGHT
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Signal
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

private const val BELT = "transport-belt"

class MaterialFlowTest : BaseGameCtxTest() {

    private fun belt(
        x: Int,
        y: Int,
        direction: Direction = EAST,
        load: LaneLoad = LaneLoad.full(ironOre),
    ) = BeltEntity(areaTile(x, y), BELT, direction, load)

    @Test
    fun isolatedNodesRetainEntityIndicesAndEveryCoveredTile() {
        val marker = MarkerEntity(areaTile(9, 9), "constant-combinator", Signal(ironOre))
        val belt = belt(4, 5)
        val splitter = SplitterEntity(Area(2, 3, 1, 2), "splitter", ironOre, EAST)

        val flow = materialFlow(listOf(marker, belt, splitter))

        assertAll(
            {
                assertEquals(
                    listOf(
                        FlowNode(1, Coordinate(4, 5), belt),
                        FlowNode(2, Coordinate(2, 3), splitter),
                        FlowNode(2, Coordinate(2, 4), splitter),
                    ),
                    flow.nodes,
                )
            },
            { assertEquals(emptyList(), flow.edges) },
            { assertEquals(emptyList(), flow.inserters) },
        )
    }

    @Test
    fun straightBeltsPreserveBothLanesWhenMaterialsMatch() {
        val flow = materialFlow(listOf(belt(0, 0), belt(1, 0)))

        assertEquals(
            listOf(
                FlowEdge(0, 1, ironOre, LEFT, LEFT),
                FlowEdge(0, 1, ironOre, RIGHT, RIGHT),
            ),
            flow.edges,
        )
    }

    @Test
    fun mixedBeltKeepsEachMaterialOnItsOwnLane() {
        val mixed = LaneLoad.mixed(ironOre, copperPlate)

        val flow = materialFlow(listOf(belt(0, 0, load = mixed), belt(1, 0, load = mixed)))

        assertEquals(
            listOf(
                FlowEdge(0, 1, ironOre, LEFT, LEFT),
                FlowEdge(0, 1, copperPlate, RIGHT, RIGHT),
            ),
            flow.edges,
        )
    }

    @Test
    fun turningBeltPreservesTheLaneFrame() {
        val mixed = LaneLoad.mixed(ironOre, copperPlate)

        val flow =
            materialFlow(
                listOf(belt(0, 0, load = mixed), belt(1, 0, NORTH, mixed)),
            )

        assertEquals(
            listOf(
                FlowEdge(0, 1, ironOre, LEFT, LEFT),
                FlowEdge(0, 1, copperPlate, RIGHT, RIGHT),
            ),
            flow.edges,
        )
    }

    @Test
    fun distantSurfaceBeltsNeedNoDenseLayoutIndex() {
        val flow = materialFlow(listOf(belt(0, 0), belt(10_000, 10_000)))

        assertAll(
            { assertEquals(2, flow.nodes.size) },
            { assertEquals(emptyList(), flow.edges) },
        )
    }

    @Test
    fun foreignStraightFeedRemainsACandidate() {
        val flow =
            materialFlow(
                listOf(
                    belt(0, 0),
                    belt(1, 0, load = LaneLoad.full(copperPlate)),
                ),
            )

        assertEquals(
            listOf(
                FlowEdge(0, 1, ironOre, LEFT, LEFT),
                FlowEdge(0, 1, ironOre, RIGHT, RIGHT),
            ),
            flow.edges,
        )
    }
}
