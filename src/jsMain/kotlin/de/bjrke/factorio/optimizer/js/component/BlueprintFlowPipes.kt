package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane
import de.bjrke.factorio.optimizer.common.blueprint.flow.MaterialFlow

private data class PipeStep(val edge: VisibleEdge, val from: Int, val to: Int)

/**
 * Traces undirected surface pipes through linear, same-material joints. Junctions and underground
 * transitions stay endpoints; buried runs remain separate dashed paths with their direction arrow.
 */
internal fun pipePaths(flow: MaterialFlow, edges: List<VisibleEdge>): List<FlowDrawPath> {
    val pipes = edges.filter { it.pipe }
    val incident =
        pipes
            .flatMap { edge -> listOf(edge.from to edge, edge.to to edge) }
            .groupBy({ it.first }, { it.second })
    val visited = mutableSetOf<Int>()
    val surfacePaths =
        buildList<FlowDrawPath> {
            for (first in pipes.filterNot { it.underground }) {
                if (first.id in visited) continue
                val route = ArrayDeque<PipeStep>()
                route.addLast(PipeStep(first, first.from, first.to))
                visited += first.id
                while (true) {
                    val current = route.first()
                    val previous = pipeContinuation(incident, current.from, current.edge) ?: break
                    if (previous.id in visited) break
                    route.addFirst(
                        PipeStep(previous, previous.otherEndpoint(current.from), current.from),
                    )
                    visited += previous.id
                }
                while (true) {
                    val current = route.last()
                    val next = pipeContinuation(incident, current.to, current.edge) ?: break
                    if (next.id in visited) break
                    route.addLast(PipeStep(next, current.to, next.otherEndpoint(current.to)))
                    visited += next.id
                }
                val points =
                    listOf(nodePoint(flow, route.first().from, FlowLane.CENTER)) +
                        route.map { nodePoint(flow, it.to, FlowLane.CENTER) }
                add(
                    FlowDrawPath(
                        id = "pipe-${route.first().edge.id}-${route.last().edge.id}",
                        material = first.material,
                        points = points,
                        arrow = false,
                        bold = true,
                    ),
                )
            }
        }
    return surfacePaths + pipes.filter { it.underground }.map { undergroundPipePath(flow, it) }
}

/** The other surface edge at a two-edge joint, or null at a junction or buried transition. */
private fun pipeContinuation(
    incident: Map<Int, List<VisibleEdge>>,
    node: Int,
    current: VisibleEdge,
): VisibleEdge? {
    val connected = incident[node].orEmpty()
    if (connected.size != 2) return null
    val next = connected.firstOrNull { it.id != current.id } ?: return null
    return next.takeIf { !it.underground && it.material == current.material }
}

private fun VisibleEdge.otherEndpoint(node: Int) = if (from == node) to else from

private fun undergroundPipePath(flow: MaterialFlow, edge: VisibleEdge) =
    FlowDrawPath(
        id = "pipe-${edge.id}",
        material = edge.material,
        points =
            listOf(
                nodePoint(flow, edge.from, edge.fromLane),
                nodePoint(flow, edge.to, edge.toLane),
            ),
        underground = true,
        arrow = true,
        bold = true,
    )
