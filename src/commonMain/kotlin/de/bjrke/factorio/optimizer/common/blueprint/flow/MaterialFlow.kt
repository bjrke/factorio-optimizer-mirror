package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundEntity
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material

/**
 * The candidate material topology of a layout. Node references index [nodes]. A splitter's internal
 * distribution is not inferred between its covered tiles; consumers apply that policy. Invalid or
 * foreign candidates stay in the graph so future validations can see them; the web preview filters
 * and traces the graph for its flow curves.
 */
internal data class MaterialFlow(
    val nodes: List<FlowNode>,
    val edges: List<FlowEdge>,
    val inserters: List<InserterFlow>,
)

/** One covered transport tile, retaining its entity's position in the original layout list. */
internal data class FlowNode(val entityIndex: Int, val tile: Coordinate, val entity: LayoutEntity)

/** One directed candidate connection; validity and material compatibility are checked later. */
internal data class FlowEdge(
    val fromNode: Int,
    val toNode: Int,
    val material: Material,
    val fromLane: FlowLane,
    val toLane: FlowLane,
    val underground: Boolean = false,
)

/** A belt lane, or [CENTER] when an endpoint has no individual lane geometry. */
internal enum class FlowLane {
    LEFT,
    RIGHT,
    CENTER,
}

/**
 * Builds the candidate material-flow graph for [entities]. The dense layout index is needed only
 * for underground pairing; ordinary belts and pipes use the sparse node lookup alone.
 */
internal fun materialFlow(entities: List<LayoutEntity>): MaterialFlow =
    if (entities.any { it is UndergroundEntity }) {
        materialFlow(LayoutIndex(entities))
    } else {
        buildMaterialFlow(entities, null)
    }

internal fun materialFlow(index: LayoutIndex): MaterialFlow =
    buildMaterialFlow(index.entities, index)

private fun buildMaterialFlow(entities: List<LayoutEntity>, index: LayoutIndex?): MaterialFlow {
    val graph = FlowGraph(flowNodes(entities))
    val edges = buildList {
        graph.nodes.forEachIndexed { fromNode, node ->
            val entity = node.entity
            when (entity) {
                is ConveyorEntity -> addAll(conveyorFlowEdges(graph, fromNode, node, entity))
                is LoaderEntity -> addAll(loaderFlowEdges(graph, fromNode, node, entity))
                is Plumbing -> addAll(plumbingFlowEdges(graph, fromNode, node, entity))
                else -> Unit
            }
            if (entity is UndergroundEntity && entity.io == Io.INPUT) {
                val undergroundIndex = checkNotNull(index) { "underground flow needs its index" }
                addAll(undergroundFlowEdges(undergroundIndex, graph, fromNode, entity))
            }
        }
    }
    return MaterialFlow(graph.nodes, edges, inserterFlows(graph.nodes))
}
