package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.CENTER
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.joinsAt
import de.bjrke.factorio.optimizer.common.core.model.neighbors

/**
 * Mutual surface joins in both directions as each node is visited. Each directed edge keeps its
 * source's fluid, including foreign-fluid candidates; pipe-to-ground mouths limit the joins.
 */
internal fun plumbingFlowEdges(
    graph: FlowGraph,
    fromNode: Int,
    sourceNode: FlowNode,
    plumbing: Plumbing,
): List<FlowEdge> = buildList {
    for (targetTile in sourceNode.tile.neighbors) {
        val toNode = graph.nodeIndex(targetTile) ?: continue
        val targetNode = graph.nodes[toNode]
        val target = targetNode.entity as? Plumbing ?: continue
        if (!plumbing.joinsAt(targetTile) || !target.joinsAt(sourceNode.tile)) continue
        add(FlowEdge(fromNode, toNode, plumbing.material, CENTER, CENTER))
    }
}
