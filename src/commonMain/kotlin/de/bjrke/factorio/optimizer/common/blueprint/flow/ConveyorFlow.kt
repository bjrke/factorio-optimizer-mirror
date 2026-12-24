package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.CENTER
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.LEFT
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.RIGHT
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.directionBetween

/** Surface outlets of a belt, splitter or underground output; a buried input dives instead. */
internal fun conveyorFlowEdges(
    graph: FlowGraph,
    fromNode: Int,
    sourceNode: FlowNode,
    conveyor: ConveyorEntity,
): List<FlowEdge> =
    if (conveyor is UndergroundBeltEntity && conveyor.io == Io.INPUT) {
        emptyList()
    } else {
        itemFlowEdges(graph, fromNode, sourceNode, conveyor.direction, laneMaterials(conveyor.load))
    }

/**
 * A loader output sources its single material from [CENTER]. Its front tile alone outlets when the
 * loader covers two tiles along its direction, so the graph has no artificial internal loader edge.
 */
internal fun loaderFlowEdges(
    graph: FlowGraph,
    fromNode: Int,
    sourceNode: FlowNode,
    loader: LoaderEntity,
): List<FlowEdge> {
    if (loader.io != Io.OUTPUT || sourceNode.tile + loader.direction.step in loader.area) {
        return emptyList()
    }
    return itemFlowEdges(
        graph,
        fromNode,
        sourceNode,
        loader.direction,
        listOf(CENTER to loader.material),
    )
}

/** Candidate outlets into whatever conveyor or loader covers the tile directly ahead. */
private fun itemFlowEdges(
    graph: FlowGraph,
    fromNode: Int,
    sourceNode: FlowNode,
    direction: Direction,
    sourceLanes: List<Pair<FlowLane, Material>>,
): List<FlowEdge> {
    val targetTile = sourceNode.tile + direction.step
    val toNode = graph.nodeIndex(targetTile) ?: return emptyList()
    val targetNode = graph.nodes[toNode]
    return buildList {
        for ((fromLane, material) in sourceLanes) {
            val lanes = targetLanes(graph, sourceNode, direction, fromLane, targetNode)
            for (toLane in lanes) {
                add(FlowEdge(fromNode, toNode, material, fromLane, toLane))
            }
        }
    }
}

/** Target geometry only: no material, splitter-input or other validity check filters candidates. */
private fun targetLanes(
    graph: FlowGraph,
    sourceNode: FlowNode,
    sourceDirection: Direction,
    sourceLane: FlowLane,
    targetNode: FlowNode,
): List<FlowLane> =
    when (targetNode.entity) {
        is LoaderEntity -> listOf(CENTER)
        is ConveyorEntity ->
            conveyorTargetLanes(graph, sourceNode, sourceDirection, sourceLane, targetNode)
        else -> emptyList()
    }

/**
 * Straight and turning connections keep their frame; a fed target's side feed takes its near lane.
 * A single-material perpendicular feed also emits that near lane when the target is a turn head.
 */
private fun conveyorTargetLanes(
    graph: FlowGraph,
    sourceNode: FlowNode,
    sourceDirection: Direction,
    sourceLane: FlowLane,
    targetNode: FlowNode,
): List<FlowLane> {
    val source = sourceNode.entity as? ConveyorEntity
    val target = targetNode.entity as? ConveyorEntity ?: return emptyList()
    return when {
        target.direction == sourceDirection -> preservedTargetLanes(sourceLane)
        target.direction == sourceDirection.opposite() -> listOf(CENTER)
        hasStraightFeed(graph, targetNode, target) ->
            listOf(sideLane(sourceNode, targetNode, target.direction))
        else ->
            preservedTargetLanes(sourceLane).let { preserved ->
                if (source != null && !source.load.isMixed) {
                    (preserved + sideLane(sourceNode, targetNode, target.direction)).distinct()
                } else {
                    preserved
                }
            }
    }
}

/** A center source fans out to both geometric target lanes; a laned source keeps its own lane. */
private fun preservedTargetLanes(sourceLane: FlowLane): List<FlowLane> =
    if (sourceLane == CENTER) listOf(LEFT, RIGHT) else listOf(sourceLane)

/** Whether geometry already feeds [target] straight from behind, making this outlet a side load. */
private fun hasStraightFeed(
    graph: FlowGraph,
    targetNode: FlowNode,
    target: ConveyorEntity,
): Boolean {
    val behindIndex = graph.nodeIndex(targetNode.tile - target.direction.step) ?: return false
    val behind = graph.nodes[behindIndex]
    if (behind.entityIndex == targetNode.entityIndex) return false
    return when (val entity = behind.entity) {
        is UndergroundBeltEntity -> entity.io == Io.OUTPUT && entity.direction == target.direction
        is ConveyorEntity -> entity.direction == target.direction
        is LoaderEntity -> entity.io == Io.OUTPUT && entity.direction == target.direction
        else -> false
    }
}

/** The target lane on the side from which [sourceNode] pours, or [CENTER] if there is no side. */
private fun sideLane(
    sourceNode: FlowNode,
    targetNode: FlowNode,
    targetDirection: Direction,
): FlowLane {
    val sourceSide = directionBetween(targetNode.tile, sourceNode.tile)
    return when (sourceSide) {
        LaneLoad.leftSide(targetDirection) -> LEFT
        LaneLoad.rightSide(targetDirection) -> RIGHT
        else -> CENTER
    }
}
