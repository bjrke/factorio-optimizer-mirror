package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.TransportEntity
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Material

/** The flow nodes and their tile lookup; as in the layout index, a later overlapping node wins. */
internal class FlowGraph(val nodes: List<FlowNode>) {
    private val nodeIndices = buildMap {
        nodes.forEachIndexed { index, node -> put(node.tile, index) }
    }

    fun nodeIndex(tile: Coordinate): Int? = nodeIndices[tile]
}

/** One node per covered transport tile, in entity order and each area's tile order. */
internal fun flowNodes(entities: List<LayoutEntity>): List<FlowNode> = buildList {
    entities.forEachIndexed { entityIndex, entity ->
        if (entity is TransportEntity) {
            for (tile in entity.area) add(FlowNode(entityIndex, tile, entity))
        }
    }
}

/** Both occupied lanes, including two entries when they carry the same material. */
internal fun laneMaterials(load: LaneLoad): List<Pair<FlowLane, Material>> = buildList {
    load.left?.let { add(FlowLane.LEFT to it) }
    load.right?.let { add(FlowLane.RIGHT to it) }
}
