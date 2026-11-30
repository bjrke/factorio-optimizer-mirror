package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundEntity
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.adjacent
import de.bjrke.factorio.optimizer.common.core.model.chebyshevLen
import de.bjrke.factorio.optimizer.common.core.model.direction

/** The output end of the underground run [input] feeds, within the material's reach, if any. */
internal fun LayoutBoard.undergroundOutputOf(input: UndergroundEntity): UndergroundEntity? {
    val step = input.direction.step
    for (reach in 2..range(input.material)) {
        val entity = entityAt(input.area.topLeft + step * reach)
        if (entity is UndergroundEntity && entity.isOutputOf(input)) return entity
    }
    return null
}

private fun UndergroundEntity.isOutputOf(input: UndergroundEntity) =
    io == Io.OUTPUT && direction == input.direction && material == input.material

/** How far [material] may travel underground: a pipe's own reach or the belt tier's. */
internal fun LayoutBoard.range(material: Material) =
    if (material.isFluid) PIPE_UNDERGROUND_RANGE else undergroundRange

/** The name of an underground end of [material]: a pipe-to-ground or the belt tier's. */
internal fun LayoutBoard.endName(material: Material) =
    if (material.isFluid) names.pipeToGround else names.undergroundBelt

/** Whether a run of [type] along [step] already passes under [coordinate]. */
internal fun LayoutBoard.hasTunnel(coordinate: Coordinate, step: Coordinate, type: String) =
    tunnels.has(coordinate.x, coordinate.y, horizontal = step.x != 0, pipe = isPipeTunnel(type))

/** Records the underground run from [from] to [to] on every tile it passes under. */
internal fun LayoutBoard.markTunnel(from: Coordinate, to: Coordinate, type: String) {
    val delta = to - from
    val step = delta.direction
    val horizontal = step.x != 0
    val pipe = isPipeTunnel(type)
    for (k in 1 until delta.chebyshevLen) {
        val tile = from + step * k
        tunnels.mark(tile.x, tile.y, horizontal, pipe)
    }
}

internal fun LayoutBoard.clearTunnels() = tunnels.clear()

/** The two kinds a board can bury; the profile and the placed ends only ever name these. */
private fun LayoutBoard.isPipeTunnel(type: String) =
    when (type) {
        names.pipeToGround -> true
        names.undergroundBelt -> false
        else -> error("unknown underground type $type")
    }

/** Records every underground run of [nodes], so a later route sees the tiles under it. */
internal fun LayoutBoard.markTunnels(nodes: List<Coordinate>, type: String) {
    nodes.zipWithNext().forEach { (from, to) ->
        if (!from.adjacent(to)) markTunnel(from, to, type)
    }
}

/** Re-marks every underground run after the grid was rebuilt. */
internal fun LayoutBoard.rebuildTunnels() {
    clearTunnels()
    for (input in placed.filterIsInstance<UndergroundEntity>().filter { it.io == Io.INPUT }) {
        val output = undergroundOutputOf(input) ?: continue
        markTunnel(input.area.topLeft, output.area.topLeft, endName(input.material))
    }
}
