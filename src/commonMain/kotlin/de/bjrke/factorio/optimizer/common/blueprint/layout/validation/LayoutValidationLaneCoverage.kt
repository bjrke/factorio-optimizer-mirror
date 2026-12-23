package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowEdge
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.CENTER
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.LEFT
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.RIGHT
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowNode
import de.bjrke.factorio.optimizer.common.blueprint.flow.InserterFlow
import de.bjrke.factorio.optimizer.common.blueprint.flow.MaterialFlow
import de.bjrke.factorio.optimizer.common.blueprint.flow.laneMaterials
import de.bjrke.factorio.optimizer.common.blueprint.flow.materialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.TransportEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.directionBetween

/** One material claimed on one covered tile's geometric lane. */
private data class FedLane(val node: Int, val lane: FlowLane, val material: Material)

/**
 * At a connection boundary, every lane a conveyor claims needs a feeder. A half belt feeding a full
 * one therefore reports the newly claimed lane instead of silently moving its flow to the center.
 * Isolated entities and connector starts have no boundary to check; splitters distribute internally
 * and keep their existing input/output checks.
 */
internal fun validateLaneCoverage(index: LayoutIndex, errors: MutableList<LayoutIssue>) {
    val flow = materialFlow(index)
    val fed = conveyorFeeders(flow) + inserterFeeders(flow)
    val connected = buildSet { for (feed in fed) add(feed.node) }
    for (node in connected) {
        val entity = flow.nodes[node].entity as? ConveyorEntity ?: continue
        if (entity is SplitterEntity) continue
        for ((lane, material) in laneMaterials(entity.load)) {
            if (FedLane(node, lane, material) in fed) continue
            val tile = flow.nodes[node].tile
            errors +=
                tile.issue("${material.name} ${lane.name.lowercase()} lane at $tile has no feeder")
        }
    }
}

/** Direct conveyor, underground, loader and perpendicular feeds on material-compatible lanes. */
private fun conveyorFeeders(flow: MaterialFlow): Set<FedLane> =
    flow.edges.asSequence().flatMap { edge -> conveyorFeeds(flow, edge) }.toSet()

private fun conveyorFeeds(flow: MaterialFlow, edge: FlowEdge): List<FedLane> {
    if (edge.toLane == CENTER) return emptyList()
    val sourceNode = flow.nodes[edge.fromNode]
    val source = sourceNode.entity as? TransportEntity ?: return emptyList()
    val target = flow.nodes[edge.toNode].entity as? TransportEntity ?: return emptyList()
    if (!supports(source, edge.material, edge.fromLane)) return emptyList()
    val direct =
        FedLane(edge.toNode, edge.toLane, edge.material).takeIf {
            supports(target, edge.material, edge.toLane)
        }
    return listOfNotNull(direct, nearFeed(flow, edge, sourceNode, source, target))
}

/** A single-material perpendicular feeder may supply the target's near lane. */
private fun nearFeed(
    flow: MaterialFlow,
    edge: FlowEdge,
    sourceNode: FlowNode,
    source: TransportEntity,
    target: TransportEntity,
): FedLane? {
    if (source !is ConveyorEntity || target !is ConveyorEntity || source.load.isMixed) return null
    val targetNode = flow.nodes[edge.toNode]
    val side = directionBetween(targetNode.tile, sourceNode.tile)
    val nearLane =
        when (side) {
            LaneLoad.leftSide(target.direction) -> LEFT
            LaneLoad.rightSide(target.direction) -> RIGHT
            else -> null
        }
    if (nearLane == null || target.load.laneAt(target.direction, side) != edge.material) return null
    return FedLane(edge.toNode, nearLane, edge.material)
}

/** Inserter drops, mapped from the inserter's side to the target belt's geometric lane. */
private fun inserterFeeders(flow: MaterialFlow): Set<FedLane> {
    val nodesByTile = buildMap {
        flow.nodes.forEachIndexed { index, node -> put(node.tile, index) }
    }
    return flow.inserters
        .asSequence()
        .flatMap { inserter ->
            inserterFeeds(flow, nodesByTile, inserter)
        }
        .toSet()
}

private fun inserterFeeds(
    flow: MaterialFlow,
    nodesByTile: Map<Coordinate, Int>,
    inserter: InserterFlow,
): List<FedLane> {
    val targetIndex = nodesByTile[inserter.drop] ?: return emptyList()
    val targetNode = flow.nodes[targetIndex]
    val target = targetNode.entity as? ConveyorEntity ?: return emptyList()
    val entity = flow.nodes[inserter.node].entity as InserterEntity
    val side = directionBetween(targetNode.tile, flow.nodes[inserter.node].tile)
    val lanes =
        when (side) {
            LaneLoad.leftSide(target.direction) -> listOf(LEFT)
            LaneLoad.rightSide(target.direction) -> listOf(RIGHT)
            else -> listOf(LEFT, RIGHT)
        }
    return lanes.flatMap { lane ->
        entity.materials
            .filter { material -> supports(target, material, lane) }
            .map { material -> FedLane(targetIndex, lane, material) }
    }
}

/** Whether an entity actually carries [material] on [lane], rather than merely touching it. */
private fun supports(entity: TransportEntity, material: Material, lane: FlowLane): Boolean =
    when (entity) {
        is ConveyorEntity ->
            when (lane) {
                LEFT -> entity.load.left == material
                RIGHT -> entity.load.right == material
                CENTER -> !entity.load.isMixed && entity.load.has(material)
            }
        else -> entity.hasMaterial(material)
    }
