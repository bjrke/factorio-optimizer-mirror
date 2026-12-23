package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.core.model.Coordinate

/** An inserter's node and its pickup and drop tiles. */
internal data class InserterFlow(val node: Int, val source: Coordinate, val drop: Coordinate)

/** One pickup/drop geometry record per inserter node; long inserters reach two tiles both ways. */
internal fun inserterFlows(nodes: List<FlowNode>): List<InserterFlow> = buildList {
    nodes.forEachIndexed { node, flowNode ->
        val inserter = flowNode.entity as? InserterEntity ?: return@forEachIndexed
        val reach = if (inserter.long) 2 else 1
        val step = inserter.direction.step * reach
        add(InserterFlow(node, flowNode.tile + step, flowNode.tile - step))
    }
}
