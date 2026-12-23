package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane.CENTER
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.findUndergroundOutput

/** The explicit buried input-to-output connection, using the layout's existing pairing rule. */
internal fun undergroundFlowEdges(
    index: LayoutIndex,
    graph: FlowGraph,
    fromNode: Int,
    input: UndergroundEntity,
): List<FlowEdge> {
    val output = findUndergroundOutput(index, input) ?: return emptyList()
    val toNode = graph.nodeIndex(output.area.topLeft) ?: return emptyList()
    return when (input) {
        is UndergroundBeltEntity ->
            laneMaterials(input.load).map { (lane, material) ->
                FlowEdge(fromNode, toNode, material, lane, lane, underground = true)
            }
        is PipeToGroundEntity ->
            listOf(
                FlowEdge(fromNode, toNode, input.material, CENTER, CENTER, underground = true),
            )
    }
}
