package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowEdge
import de.bjrke.factorio.optimizer.common.blueprint.flow.FlowLane
import de.bjrke.factorio.optimizer.common.blueprint.flow.MaterialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.TransportEntity
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.directionBetween

/** A point in tile units; the SVG renderer applies the blueprint's origin and tile size. */
internal data class FlowPoint(val x: Double, val y: Double)

/**
 * One uniformly styled curve. [control] is non-null only for an inserter's quadratic arc, and
 * [bold] doubles the stroke width for full same-material belts and pipe curves.
 */
internal data class FlowDrawPath(
    val id: String,
    val material: Material,
    val points: List<FlowPoint>,
    val underground: Boolean = false,
    val arrow: Boolean = true,
    val control: FlowPoint? = null,
    val bold: Boolean = false,
)

internal data class VisibleEdge(
    val id: Int,
    val from: Int,
    val to: Int,
    val material: Material,
    val fromLane: FlowLane,
    val toLane: FlowLane,
    val underground: Boolean,
    val pipe: Boolean,
    val dedupKey: String,
)

private data class FlowJoint(
    val node: Int,
    val lane: FlowLane,
    val material: Material,
    val underground: Boolean,
)

private const val LANE_OFFSET = 0.18

/** Converts the shared candidate graph into material-compatible, non-duplicated preview curves. */
internal fun flowDrawPaths(flow: MaterialFlow): List<FlowDrawPath> {
    val edges = visibleEdges(flow)
    return beltPaths(flow, edges) +
        pipePaths(flow, edges) +
        inserterPaths(flow) +
        isolatedPaths(flow, edges)
}

/** Keeps material-compatible candidates and coalesces the two identical lanes of a full belt. */
private fun visibleEdges(flow: MaterialFlow): List<VisibleEdge> =
    flow.edges
        .mapIndexedNotNull { index, edge -> visibleEdge(flow, index, edge) }
        .distinctBy { it.dedupKey }

private fun visibleEdge(flow: MaterialFlow, index: Int, edge: FlowEdge): VisibleEdge? {
    val fromEntity = flow.nodes[edge.fromNode].entity as? TransportEntity ?: return null
    val toEntity = flow.nodes[edge.toNode].entity as? TransportEntity ?: return null
    if (!supports(fromEntity, edge.material, edge.fromLane)) return null
    if (!supports(toEntity, edge.material, edge.toLane)) return null
    val fromLane = displayLane(fromEntity, edge.fromLane)
    val toLane = displayLane(toEntity, edge.toLane)
    val pipe = fromEntity is Plumbing && toEntity is Plumbing
    val ends =
        if (pipe && !edge.underground) {
            listOf(edge.fromNode, edge.toNode).sorted().joinToString("-")
        } else {
            "${edge.fromNode}-${edge.toNode}"
        }
    val key = "$ends/${edge.material.name}/$fromLane/$toLane/${edge.underground}/$pipe"
    return VisibleEdge(
        index,
        edge.fromNode,
        edge.toNode,
        edge.material,
        fromLane,
        toLane,
        edge.underground,
        pipe,
        key,
    )
}

private fun supports(entity: TransportEntity, material: Material, lane: FlowLane): Boolean =
    when (entity) {
        is ConveyorEntity ->
            when (lane) {
                FlowLane.LEFT -> entity.load.left == material
                FlowLane.RIGHT -> entity.load.right == material
                FlowLane.CENTER -> !entity.load.isMixed && entity.load.has(material)
            }
        else -> entity.hasMaterial(material)
    }

private fun displayLane(entity: TransportEntity, lane: FlowLane): FlowLane =
    if (entity is ConveyorEntity && entity.load.left == entity.load.right) {
        FlowLane.CENTER
    } else {
        lane
    }

/** The tile-center position of one lane, in the conveyor's own left/right frame. */
internal fun nodePoint(flow: MaterialFlow, node: Int, lane: FlowLane): FlowPoint {
    val entity = flow.nodes[node].entity
    val tile = flow.nodes[node].tile
    val center = FlowPoint(tile.x + 0.5, tile.y + 0.5)
    if (lane == FlowLane.CENTER || entity !is ConveyorEntity) return center
    val direction = entity.direction
    val side =
        if (lane == FlowLane.LEFT) {
            LaneLoad.leftSide(direction)
        } else {
            LaneLoad.rightSide(direction)
        }
    return FlowPoint(center.x + side.step.x * LANE_OFFSET, center.y + side.step.y * LANE_OFFSET)
}

/**
 * Traces maximal linear belt runs; merges and splits deliberately start a new curve. Splitter
 * endpoints share the entity center, so the separate curves meet as a Y instead of starting in
 * empty space.
 */
private fun beltPaths(flow: MaterialFlow, edges: List<VisibleEdge>): List<FlowDrawPath> {
    val belts = edges.filterNot { it.pipe }
    val outgoing = belts.groupBy { FlowJoint(it.from, it.fromLane, it.material, it.underground) }
    val incoming = belts.groupBy { FlowJoint(it.to, it.toLane, it.material, it.underground) }
    val visited = mutableSetOf<Int>()
    return buildList {
        for (first in belts) {
            if (first.id in visited) continue
            val route = ArrayDeque<VisibleEdge>()
            route.addLast(first)
            visited += first.id
            while (true) {
                val current = route.first()
                val previous = continuations(flow, outgoing, incoming, current, forward = false)
                if (previous.size != 1 || previous[0].id in visited) break
                route.addFirst(previous[0])
                visited += previous[0].id
            }
            while (true) {
                val current = route.last()
                val next = continuations(flow, outgoing, incoming, current, forward = true)
                if (next.size != 1 || next[0].id in visited) break
                route.addLast(next[0])
                visited += next[0].id
            }
            val nodes = listOf(route.first().from) + route.map { it.to }
            val points = nodes.mapIndexed { index, node ->
                val lane = if (index == 0) route.first().fromLane else route[index - 1].toLane
                beltEndpoint(
                    flow,
                    node,
                    lane,
                    nodes.getOrNull(index - 1),
                    nodes.getOrNull(index + 1),
                )
            }
            val conveyors =
                route
                    .flatMap { listOf(it.from, it.to) }
                    .distinct()
                    .mapNotNull {
                        flow.nodes[it].entity as? ConveyorEntity
                    }
            add(
                FlowDrawPath(
                    id = "belt-${route.first().id}-${route.last().id}",
                    material = first.material,
                    points = points,
                    underground = first.underground,
                    bold =
                        conveyors.isNotEmpty() && conveyors.all { it.load.left == it.load.right },
                ),
            )
        }
    }
}

/** A lane corner is the intersection of its incoming and outgoing straight center lines. */
private fun beltEndpoint(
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

/** One continuation only at a linear joint; a second incoming or outgoing edge stops the trace. */
private fun continuations(
    flow: MaterialFlow,
    outgoing: Map<FlowJoint, List<VisibleEdge>>,
    incoming: Map<FlowJoint, List<VisibleEdge>>,
    current: VisibleEdge,
    forward: Boolean,
): List<VisibleEdge> {
    val node = if (forward) current.to else current.from
    if (flow.nodes[node].entity is SplitterEntity) return emptyList()
    val joint =
        FlowJoint(
            node,
            if (forward) current.toLane else current.fromLane,
            current.material,
            current.underground,
        )
    val matching =
        (if (forward) outgoing[joint] else incoming[joint]).orEmpty().filter { it.id != current.id }
    val opposite = (if (forward) incoming[joint] else outgoing[joint]).orEmpty().size
    return if (opposite == 1) matching else emptyList()
}

/** A separate bowed arc for every material, using the inserter's actual pickup and drop tiles. */
private fun inserterPaths(flow: MaterialFlow): List<FlowDrawPath> =
    flow.inserters.flatMap { inserter ->
        val entity = flow.nodes[inserter.node].entity as InserterEntity
        val materials = entity.materials.sortedBy { it.name }
        val side = LaneLoad.leftSide(entity.direction)
        materials.mapIndexed { index, material ->
            val offset = (index - (materials.size - 1) / 2.0) * LANE_OFFSET
            val tile = entity.area.topLeft
            val middle = FlowPoint(tile.x + 0.5, tile.y + 0.5)
            FlowDrawPath(
                id = "inserter-${inserter.node}-${material.name}",
                material = material,
                points =
                    listOf(
                        FlowPoint(inserter.source.x + 0.5, inserter.source.y + 0.5)
                            .offset(side, offset),
                        FlowPoint(inserter.drop.x + 0.5, inserter.drop.y + 0.5)
                            .offset(side, offset),
                    ),
                control = middle.offset(side, 0.55 + offset),
            )
        }
    }

private fun FlowPoint.offset(direction: Direction, amount: Double) =
    FlowPoint(x + direction.step.x * amount, y + direction.step.y * amount)
