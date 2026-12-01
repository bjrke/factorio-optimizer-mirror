package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Io.INPUT
import de.bjrke.factorio.optimizer.common.core.model.Io.OUTPUT
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.directionBetween
import de.bjrke.factorio.optimizer.common.core.model.manhattanDist

// The run vocabulary: a surface tile, a single tunnel, and the plan that joins two tiles with the
// longest tunnels the material's tier allows. A link either rides in pipes (a fluid) or on belts
// (a solid), so every helper here asks the material instead of assuming a fluid.

/** Places a belt or a pipe, whichever [material] rides: a fluid goes through a pipe. */
internal fun LayoutPlacer.placeSurface(
    material: Material,
    coordinate: Coordinate,
    direction: Direction,
) {
    if (material.isFluid) placePipe(coordinate, material)
    else placeBelt(coordinate, material, direction)
}

/** Places an underground belt or pipe-to-ground end (always one tile) for [material]. */
internal fun LayoutPlacer.placeEnd(
    material: Material,
    coordinate: Coordinate,
    direction: Direction,
    io: Io,
    /** The lanes a solid run carries; ignored for a fluid. */
    load: LaneLoad? = null,
) {
    place(
        if (material.isFluid)
            PipeToGroundEntity(coordinate.area(), PIPE_TO_GROUND, material, direction, io)
        else
            UndergroundBeltEntity(
                coordinate.area(),
                logistics.belt.undergroundBelt,
                material,
                direction,
                io,
                load ?: LaneLoad.full(material),
            ),
    )
}

/** Places one tunnel for [material]: an input end at [from] and an output end at [to]. */
internal fun LayoutPlacer.placeTunnel(
    material: Material,
    from: Coordinate,
    to: Coordinate,
    direction: Direction = directionBetween(from, to),
    load: LaneLoad? = null,
) {
    placeEnd(material, from, direction, INPUT, load)
    placeEnd(material, to, direction, OUTPUT, load)
    markTunnel(from, to, material.isFluid)
}

/**
 * A link between two tiles, as it will be placed: the plain surface tiles and the tunnels joining
 * them. [direction] is the link's travel direction, so every tile faces along it.
 */
internal class TunnelPlan(
    val material: Material,
    val direction: Direction,
    /** The plain surface tiles of the link, in travel order. */
    val surface: List<Coordinate>,
    /** The tunnels of the link, input end first, in travel order. */
    val runs: List<Pair<Coordinate, Coordinate>>,
) {

    /**
     * Every tile the link claims on the surface: its plain tiles and both ends of its runs. The
     * tiles a run passes under are not included, since anything may stand above them.
     */
    val tiles
        get() = surface + runs.flatMap { (from, to) -> listOf(from, to) }
}

/**
 * Plans a link between [from] and [to] with the longest runs [material]'s tier allows. Neighbouring
 * runs meet end to end: a pipe-to-ground may surface into the next entrance, and so may an
 * underground belt as long as the output faces the input. A one-tile link is a single surface tile.
 *
 * Both tiles must share a row or a column, and [to] must lie in the travel direction from [from]; a
 * further tile is unresolvable because the runs only step along one axis.
 *
 * With [freeSplit] the split of a run longer than the reach lands on two free tiles instead of
 * dividing the distance evenly. A pipe link that crosses a belt row would otherwise put one of its
 * surfaced ends on a belt and the link could not be built; moving the split keeps the two ends next
 * to the obstacle buried. It needs the board, so a link planned for removal must be found by its
 * placed tiles instead of re-planned.
 */
internal fun LayoutPlacer.tunnelPlan(
    material: Material,
    from: Coordinate,
    to: Coordinate,
    freeSplit: Boolean = false,
): TunnelPlan {
    require(from.x == to.x || from.y == to.y) {
        "a tunnel link runs along one row or column: $from to $to"
    }
    val direction = directionBetween(from, to)
    val step = direction.step
    val reach = rangeOf(material)
    val surface = mutableListOf<Coordinate>()
    val runs = mutableListOf<Pair<Coordinate, Coordinate>>()
    when (val dist = to.manhattanDist(from)) {
        0 -> surface += from
        in 1..reach -> runs += from to to
        else -> {
            val segments = (dist + reach - 1) / reach
            val split =
                if (freeSplit) SplitRun(material, from, step, dist, reach, segments) else null
            var current = 0
            for (i in 1..segments) {
                // distribute the remainder evenly, unless a split has to avoid a placed tile
                val ideal = dist * i / segments
                val tunnelEnd =
                    if (split != null && i < segments) {
                        freeSplitEnd(split, current, ideal, segments - i)
                    } else {
                        ideal
                    }
                runs += from + step * current to from + step * tunnelEnd
                current = tunnelEnd + 1
            }
        }
    }

    return TunnelPlan(material, direction, surface, runs)
}

/** One link to split: its material, start and spacing, and how far every run may reach. */
private class SplitRun(
    val material: Material,
    val from: Coordinate,
    val step: Coordinate,
    val dist: Int,
    val reach: Int,
    val segments: Int,
)

/**
 * The split nearest [ideal] whose two surfaced ends are free for the link's material, still leaving
 * [remainingRuns] runs within the reach. Falls back to [ideal] when no split is free; the
 * surrounding tile check then rejects the link where it stands.
 */
private fun LayoutPlacer.freeSplitEnd(
    split: SplitRun,
    current: Int,
    ideal: Int,
    remainingRuns: Int,
): Int {
    for (delta in 0..split.reach) {
        for (candidate in listOf(ideal - delta, ideal + delta)) {
            if (candidate <= current || candidate - current > split.reach) continue
            val remaining = split.dist - candidate - 1
            if (remaining < 1 || remaining > remainingRuns * split.reach) continue
            val end = split.from + split.step * candidate
            val next = split.from + split.step * (candidate + 1)
            if (canPlacePipes(end, split.material) && canPlacePipes(next, split.material)) {
                return candidate
            }
        }
    }
    return ideal
}

/** Places [plan]: its plain tiles first, then every tunnel of it. */
internal fun LayoutPlacer.placeTunnelPlan(plan: TunnelPlan) {
    for (tile in plan.surface) placeSurface(plan.material, tile, plan.direction)
    for ((from, to) in plan.runs) placeTunnel(plan.material, from, to, plan.direction)
}

/** Plans and places the link from [from] to [to]; see [tunnelPlan]. */
internal fun LayoutPlacer.placeTunnels(material: Material, from: Coordinate, to: Coordinate) {
    placeTunnelPlan(tunnelPlan(material, from, to))
}

/** Removes every surface entity of [plan]; the buried tiles hold no entity. */
internal fun LayoutPlacer.removeTunnelPlan(plan: TunnelPlan) {
    (plan.surface + plan.runs.flatMap { (from, to) -> listOf(from, to) }).forEach(::removeAt)
}
