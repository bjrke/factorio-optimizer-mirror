package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.neighbors

/**
 * Whether this plumbing joins a surface pipe at [tile]. A plain pipe joins on every side; a
 * pipe-to-ground end only on its mouth, so a lane can stand beside another fluid's end without
 * merging the two networks.
 */
internal fun Plumbing.joinsAt(tile: Coordinate): Boolean =
    this !is PipeToGroundEntity || area.topLeft + mouth.step == tile

/**
 * Whether a pipe of another fluid already connects to [tile] from a side. Only pipes that are
 * placed count: a tile merely reserved is not a pipe yet, so the caller rejects those itself
 * (`LayoutPlacer.pipeAllowed` in `blueprint/placing/plumbing/FluidRouting.kt` checks `isReserved`).
 */
internal fun LayoutPlacer.touchesForeign(tile: Coordinate, material: Material): Boolean =
    tile.neighbors.any { neighbor -> touchesForeignAt(tile, neighbor, material) }

/** Whether a foreign plumbing at [side] joins [tile]. */
internal fun LayoutPlacer.touchesForeignAt(
    tile: Coordinate,
    side: Coordinate,
    material: Material,
): Boolean {
    val plumbing = entityAt(side) as? Plumbing ?: return false
    return plumbing.material != material && plumbing.joinsAt(tile)
}

/**
 * Whether a pipe of [fluid] may sit at [coordinate]: the tile is free and no pipe beside it carries
 * a different fluid. Factorio joins touching pipes, so a pipe next to a foreign fluid would merge
 * two networks into one that can carry neither fluid; the lane placer and the fluid feed therefore
 * share this one rule instead of each testing `isFree` and the neighborhood itself.
 */
internal fun LayoutPlacer.canPlacePipes(coordinate: Coordinate, fluid: Material) =
    isFree(coordinate) && !touchesForeign(coordinate, fluid)

/** Whether a pipe-to-ground end with [mouth] may sit at [coordinate] carrying [fluid]. */
internal fun LayoutPlacer.canPlacePipeEnd(
    coordinate: Coordinate,
    fluid: Material,
    mouth: Direction,
) = isFree(coordinate) && !touchesForeignAt(coordinate, coordinate + mouth.step, fluid)
