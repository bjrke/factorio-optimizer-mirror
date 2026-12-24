package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane
import de.bjrke.factorio.optimizer.common.blueprint.flow.MaterialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.directionBetween

/** A three-belt split keeps its through line straight by joining at the input tile's center. */
internal fun splitterJunctions(
    flow: MaterialFlow,
    edges: List<VisibleEdge>,
): Map<Pair<Int, Material>, FlowPoint> {
    val outgoing = edges.groupBy { flow.nodes[it.from].entityIndex to it.material }
    return edges
        .groupBy { flow.nodes[it.to].entityIndex to it.material }
        .mapNotNull { (key, inputs) ->
            val input = inputs.singleOrNull() ?: return@mapNotNull null
            if (flow.nodes[input.to].entity !is SplitterEntity) return@mapNotNull null
            if (outgoing[key].orEmpty().size != 2) return@mapNotNull null
            key to nodePoint(flow, input.to, input.toLane)
        }
        .toMap()
}

/** A lane corner is the intersection of its incoming and outgoing straight center lines. */
internal fun beltEndpoint(
    flow: MaterialFlow,
    node: Int,
    lane: FlowLane,
    previous: Int?,
    next: Int?,
): FlowPoint {
    val entity = flow.nodes[node].entity
    if (entity is SplitterEntity) {
        return FlowPoint(
            entity.area.x + entity.area.width / 2.0,
            entity.area.y + entity.area.height / 2.0,
        )
    }
    val point = nodePoint(flow, node, lane)
    if (lane == FlowLane.CENTER || entity !is ConveyorEntity) return point
    val previousNode = previous ?: return point
    val nextNode = next ?: return point
    val tile = flow.nodes[node].tile
    val incoming = directionBetween(flow.nodes[previousNode].tile, tile)
    val outgoing = directionBetween(tile, flow.nodes[nextNode].tile)
    if (incoming == outgoing || incoming == outgoing.opposite()) return point
    val center = FlowPoint(tile.x + 0.5, tile.y + 0.5)
    val incomingSide =
        if (lane == FlowLane.LEFT) LaneLoad.leftSide(incoming) else LaneLoad.rightSide(incoming)
    val outgoingSide =
        if (lane == FlowLane.LEFT) LaneLoad.leftSide(outgoing) else LaneLoad.rightSide(outgoing)
    val incomingOffset =
        FlowPoint(
            center.x + incomingSide.step.x * LANE_OFFSET,
            center.y + incomingSide.step.y * LANE_OFFSET,
        )
    val outgoingOffset =
        FlowPoint(
            center.x + outgoingSide.step.x * LANE_OFFSET,
            center.y + outgoingSide.step.y * LANE_OFFSET,
        )
    return if (incoming.step.x != 0) {
        FlowPoint(outgoingOffset.x, incomingOffset.y)
    } else {
        FlowPoint(incomingOffset.x, outgoingOffset.y)
    }
}
