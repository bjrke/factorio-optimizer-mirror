package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.findUndergroundOutput
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.boundingBox

/**
 * The belt-flow checks: a splitter has to be fed from its back, and no belt may run in a circle
 * back into itself. A layout can keep every material apart, pair every tunnel and feed every
 * inserter while still leaving a circuit splitter dangling in front of a machine and looping a
 * produced lane into its own trunk; both starve the machines they were meant to feed.
 */
internal fun validateBeltFlow(
    index: LayoutIndex,
    entities: List<LayoutEntity>,
    errors: MutableList<LayoutIssue>,
) {
    val conveyors = entities.filterIsInstance<ConveyorEntity>()
    for (splitter in conveyors.filterIsInstance<SplitterEntity>()) {
        if (!splitter.isFed(index)) {
            errors += splitter.area.issue("splitter at ${splitter.area.topLeft} has no input")
        }
    }
    for (loop in beltLoops(conveyors, index)) {
        errors += LayoutIssue("${loop.material.name} belt loops back at ${loop.tile}", loop.area)
    }
}

/**
 * Whether a belt or loader behind [this] splitter empties onto it. A splitter takes items on the
 * two tiles behind its face only, so a belt that only runs alongside it cannot feed it.
 */
private fun SplitterEntity.isFed(index: LayoutIndex): Boolean = area.any { tile ->
    val behind = tile - direction.step
    feeds(index.at(behind), behind, area, index)
}

/** Whether [sender] lays its items onto a tile of [target]. */
private fun feeds(
    sender: LayoutEntity?,
    senderTile: Coordinate,
    target: Area,
    index: LayoutIndex,
): Boolean =
    when (sender) {
        is ConveyorEntity -> sender.outlets(index).any { it in target }
        is LoaderEntity -> sender.io == Io.OUTPUT && senderTile + sender.direction.step in target
        else -> false
    }

/** The tiles this conveyor hands its items to; a buried entrance hands them to its run's exit. */
private fun ConveyorEntity.outlets(index: LayoutIndex): List<Coordinate> {
    val step = direction.step
    return when (this) {
        is UndergroundBeltEntity ->
            if (io == Io.INPUT) {
                val output = findUndergroundOutput(index, this) ?: return emptyList()
                listOf(output.area.topLeft + step)
            } else {
                listOf(area.topLeft + step)
            }
        else -> area.map { it + step }
    }
}

/**
 * One closing belt circle: the material it carries, the first tile it covers, and its whole box.
 */
private class BeltLoop(val material: Material, val tile: Coordinate, val area: Area)

/**
 * Every belt circle, reported once by its north-west tile. A circle only exists where a route hands
 * items back to a belt it already fed: a produced lane whose dead end points into its own trunk.
 *
 * Each cyclic strongly connected component is one circle; a one-way belt path between two circles
 * belongs to neither component and does not merge them.
 */
private fun beltLoops(conveyors: List<ConveyorEntity>, index: LayoutIndex): List<BeltLoop> {
    if (conveyors.isEmpty()) return emptyList()
    val nodeAt = HashMap<Coordinate, Int>()
    conveyors.forEachIndexed { node, conveyor -> conveyor.area.forEach { nodeAt[it] = node } }
    val edges = conveyors.map { conveyor ->
        conveyor
            .outlets(index)
            .mapNotNull { outlet ->
                val node = nodeAt[outlet] ?: return@mapNotNull null
                val target = conveyors[node]
                // a splitter only takes items on its back face, so a belt that runs into its
                // side is not part of a flow circle
                if (target is SplitterEntity && target.direction != conveyor.direction) {
                    return@mapNotNull null
                }
                node
            }
            .distinct()
    }
    return cyclicComponents(edges)
        .map { group ->
            val tiles = group.flatMap { conveyors[it].area }
            val tile = tiles.minWith(compareBy({ it.x }, { it.y }))
            BeltLoop(
                conveyors[group.first { tile in conveyors[it].area }].material,
                tile,
                tiles.map { it.area() }.boundingBox() ?: tile.area(),
            )
        }
        .sortedWith(compareBy({ it.tile.y }, { it.tile.x }))
}

/** The strongly connected components with at least one edge, found by Kosaraju's two sweeps. */
private fun cyclicComponents(edges: List<List<Int>>): List<List<Int>> {
    val order = finishingOrder(edges)
    val incoming = reversed(edges)
    val seen = BooleanArray(edges.size)
    val components = mutableListOf<List<Int>>()
    for (start in order.asReversed()) {
        if (seen[start]) continue
        val component = mutableListOf<Int>()
        val stack = ArrayDeque<Int>()
        stack.addLast(start)
        seen[start] = true
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            component += node
            for (previous in incoming[node]) {
                if (!seen[previous]) {
                    seen[previous] = true
                    stack.addLast(previous)
                }
            }
        }
        if (component.size > 1 || component.any { it in edges[it] }) components += component
    }
    return components
}

/** Nodes in post-order of a depth-first sweep, without recursion for deep belt lines. */
private fun finishingOrder(edges: List<List<Int>>): List<Int> {
    val visited = BooleanArray(edges.size)
    val order = mutableListOf<Int>()
    val nodes = ArrayDeque<Int>()
    val nextEdges = ArrayDeque<Int>()
    for (start in edges.indices) {
        if (visited[start]) continue
        visited[start] = true
        nodes.addLast(start)
        nextEdges.addLast(0)
        while (nodes.isNotEmpty()) {
            val node = nodes.last()
            val nextEdge = nextEdges.last()
            if (nextEdge == edges[node].size) {
                nodes.removeLast()
                nextEdges.removeLast()
                order += node
            } else {
                nextEdges.removeLast()
                nextEdges.addLast(nextEdge + 1)
                val next = edges[node][nextEdge]
                if (!visited[next]) {
                    visited[next] = true
                    nodes.addLast(next)
                    nextEdges.addLast(0)
                }
            }
        }
    }
    return order
}

private fun reversed(edges: List<List<Int>>): List<List<Int>> {
    val reversed = List(edges.size) { mutableListOf<Int>() }
    edges.forEachIndexed { from, successors -> successors.forEach { reversed[it] += from } }
    return reversed
}
