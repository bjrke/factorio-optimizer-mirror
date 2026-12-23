package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane
import de.bjrke.factorio.optimizer.common.blueprint.flow.MaterialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material

private data class ConnectedLane(val node: Int, val lane: FlowLane, val material: Material)

/** Dead ends still get a small directional mark instead of disappearing from the overlay. */
internal fun isolatedPaths(flow: MaterialFlow, edges: List<VisibleEdge>): List<FlowDrawPath> {
    val connectedNodes =
        edges.flatMapTo(mutableSetOf()) { listOf(it.from, it.to) } +
            flow.inserters.mapTo(mutableSetOf()) { it.node }
    val connectedLanes =
        edges.flatMapTo(mutableSetOf()) {
            listOf(
                ConnectedLane(it.from, it.fromLane, it.material),
                ConnectedLane(it.to, it.toLane, it.material),
            )
        }
    return flow.nodes.indices.flatMap { node ->
        when (val entity = flow.nodes[node].entity) {
            is ConveyorEntity -> isolatedConveyorPaths(flow, node, entity, connectedLanes)
            is LoaderEntity ->
                if (node in connectedNodes) emptyList()
                else listOf(isolatedLoaderPath(flow, node, entity))
            is Plumbing ->
                if (node in connectedNodes) emptyList()
                else listOf(isolatedPipePath(flow, node, entity))
            is InserterEntity -> emptyList()
            else -> emptyList()
        }
    }
}

private fun isolatedConveyorPaths(
    flow: MaterialFlow,
    node: Int,
    entity: ConveyorEntity,
    connected: Set<ConnectedLane>,
): List<FlowDrawPath> {
    val lanes =
        if (entity.load.left == entity.load.right) {
            listOf(FlowLane.CENTER to entity.load.material)
        } else {
            listOfNotNull(
                entity.load.left?.let { FlowLane.LEFT to it },
                entity.load.right?.let { FlowLane.RIGHT to it },
            )
        }
    return lanes
        .filterNot { (lane, material) ->
            ConnectedLane(node, lane, material) in connected
        }
        .map { (lane, material) ->
            val middle = nodePoint(flow, node, lane)
            val step = entity.direction.step
            FlowDrawPath(
                id = "isolated-$node-${material.name}-$lane",
                material = material,
                points =
                    listOf(
                        FlowPoint(middle.x - step.x * 0.22, middle.y - step.y * 0.22),
                        FlowPoint(middle.x + step.x * 0.22, middle.y + step.y * 0.22),
                    ),
                bold = entity.load.left == entity.load.right,
            )
        }
}

private fun isolatedLoaderPath(
    flow: MaterialFlow,
    node: Int,
    entity: LoaderEntity,
): FlowDrawPath {
    val tile = flow.nodes[node].tile
    val middle = FlowPoint(tile.x + 0.5, tile.y + 0.5)
    val step = entity.direction.step
    return FlowDrawPath(
        id = "isolated-$node-${entity.material.name}",
        material = entity.material,
        points =
            listOf(
                FlowPoint(middle.x - step.x * 0.22, middle.y - step.y * 0.22),
                FlowPoint(middle.x + step.x * 0.22, middle.y + step.y * 0.22),
            ),
        arrow = entity.io == Io.OUTPUT,
    )
}

private fun isolatedPipePath(
    flow: MaterialFlow,
    node: Int,
    entity: Plumbing,
): FlowDrawPath {
    val tile = flow.nodes[node].tile
    val middle = FlowPoint(tile.x + 0.5, tile.y + 0.5)
    return FlowDrawPath(
        id = "isolated-$node-${entity.material.name}",
        material = entity.material,
        points =
            listOf(
                FlowPoint(middle.x - 0.01, middle.y),
                FlowPoint(middle.x + 0.01, middle.y),
            ),
        arrow = false,
        bold = true,
    )
}
