package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.MaterialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity

private data class WidthRun(val bold: Boolean, val points: List<FlowPoint>)

/**
 * Splits a traced route where full and laned conveyor styling changes. Corners are computed before
 * this split and the split happens at tile boundaries after the whole route is traced, so both
 * sides of a width change share the boundary between their tiles.
 */
internal fun beltWidthPaths(
    flow: MaterialFlow,
    route: List<VisibleEdge>,
    nodes: List<Int>,
    points: List<FlowPoint>,
): List<FlowDrawPath> {
    val styles = nodes.map { node ->
        (flow.nodes[node].entity as? ConveyorEntity)?.let { it.load.left == it.load.right }
    }
    val effectiveStyles = styles.mapIndexed { index, style ->
        style ?: styles.getOrNull(index - 1) ?: styles.getOrNull(index + 1) ?: false
    }
    val runs = buildList {
        var bold = effectiveStyles.first()
        var runPoints = listOf(points.first())
        for (index in route.indices) {
            val nextBold = effectiveStyles[index + 1]
            if (bold != nextBold) {
                val boundary = tileBoundary(flow, nodes[index], nodes[index + 1])
                add(WidthRun(bold, runPoints + boundary))
                bold = nextBold
                runPoints = listOf(boundary)
            }
            runPoints = runPoints + points[index + 1]
        }
        add(WidthRun(bold, runPoints))
    }
    return runs.mapIndexed { index, run ->
        val suffix = if (runs.size == 1) "" else "-$index"
        FlowDrawPath(
            id = "belt-${route.first().id}-${route.last().id}$suffix",
            material = route.first().material,
            points = run.points,
            underground = route.first().underground,
            bold = run.bold,
        )
    }
}

private fun tileBoundary(flow: MaterialFlow, from: Int, to: Int): FlowPoint {
    val fromTile = flow.nodes[from].tile
    val toTile = flow.nodes[to].tile
    return FlowPoint(
        (fromTile.x + toTile.x + 1) / 2.0,
        (fromTile.y + toTile.y + 1) / 2.0,
    )
}
