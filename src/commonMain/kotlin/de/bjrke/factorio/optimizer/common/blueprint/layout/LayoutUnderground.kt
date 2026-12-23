package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundEntity
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.adjacent
import de.bjrke.factorio.optimizer.common.core.model.chebyshevLen
import de.bjrke.factorio.optimizer.common.core.model.direction

/** The output end of the underground run [input] feeds, within the material's reach, if any. */
internal fun LayoutPlacer.undergroundOutputOf(input: UndergroundEntity): UndergroundEntity? =
    pairedUndergroundOutput(input, rangeOf(input.material)) { entityAt(it) }

/**
 * The output [input] pairs with, using one rule for the placer and validation. Pipe ends may be
 * adjacent; belt ends keep one tile between them, and a belt run keeps its exact lane load.
 */
internal fun pairedUndergroundOutput(
    input: UndergroundEntity,
    reach: Int,
    entityAt: (Coordinate) -> LayoutEntity?,
): UndergroundEntity? {
    val step = input.direction.step
    val nearest = if (input is PipeToGroundEntity) 1 else 2
    for (distance in nearest..reach) {
        val candidate = entityAt(input.area.topLeft + step * distance) as? UndergroundEntity
        if (candidate != null && input.pairsWith(candidate)) return candidate
    }
    return null
}

/** Whether [candidate] is the partner of [input]: an output of its own run. */
private fun UndergroundEntity.pairsWith(candidate: UndergroundEntity): Boolean {
    if (candidate.io != Io.OUTPUT) return false
    if (candidate.direction != direction) return false
    if ((this is PipeToGroundEntity) != (candidate is PipeToGroundEntity)) return false
    return if (this is UndergroundBeltEntity && candidate is UndergroundBeltEntity) {
        material == candidate.material && load == candidate.load
    } else {
        material == candidate.material
    }
}

/** How far [material] may travel underground: a pipe's own reach or the belt tier's. */
internal fun LayoutPlacer.rangeOf(material: Material) =
    if (material.isFluid) PIPE_UNDERGROUND_RANGE else logistics.undergroundRange

/** The output [input] pairs with, looking along its direction within its run's reach. */
internal fun findUndergroundOutput(
    index: LayoutIndex,
    input: UndergroundEntity,
): UndergroundEntity? = pairedUndergroundOutput(input, undergroundReach(input)) { index.at(it) }

/**
 * How far an underground run reaches: pipes-to-ground span ten tiles, and among underground belts
 * the tier decides it (the faster the belt, the longer the run).
 */
internal fun undergroundReach(input: UndergroundEntity): Int =
    when {
        input is PipeToGroundEntity -> PIPE_UNDERGROUND_RANGE
        input.name.contains("turbo") -> 11
        input.name.contains("express") -> 9
        input.name.contains("fast") -> 7
        else -> 5
    }

/** Re-marks every underground run after the grid was rebuilt. */
internal fun LayoutPlacer.rebuildTunnels() {
    tunnels.clear()
    for (input in placed.filterIsInstance<UndergroundEntity>().filter { it.io == Io.INPUT }) {
        val output = undergroundOutputOf(input) ?: continue
        markTunnel(input.area.topLeft, output.area.topLeft, input.material.isFluid)
    }
}

/** Whether a run along [step] already passes under [coordinate]. */
internal fun LayoutPlacer.hasTunnel(coordinate: Coordinate, step: Coordinate, pipe: Boolean) =
    tunnels.has(coordinate.x, coordinate.y, horizontal = step.x != 0, pipe = pipe)

/** Records the underground run from [from] to [to] on every tile it passes under. */
internal fun LayoutPlacer.markTunnel(from: Coordinate, to: Coordinate, pipe: Boolean) {
    val delta = to - from
    val step = delta.direction
    val horizontal = step.x != 0
    for (k in 1 until delta.chebyshevLen) {
        val tile = from + step * k
        tunnels.mark(tile.x, tile.y, horizontal, pipe)
    }
}

/** Records every underground run of [nodes], so a later route sees the tiles under it. */
internal fun LayoutPlacer.markTunnels(nodes: List<Coordinate>, pipe: Boolean) {
    nodes.zipWithNext().forEach { (from, to) ->
        if (!from.adjacent(to)) markTunnel(from, to, pipe)
    }
}
