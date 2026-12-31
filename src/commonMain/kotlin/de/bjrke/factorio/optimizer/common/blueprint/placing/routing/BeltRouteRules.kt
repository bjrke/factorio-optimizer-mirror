package de.bjrke.factorio.optimizer.common.blueprint.placing.routing

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.isSingleMaterial
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.isFree
import de.bjrke.factorio.optimizer.common.blueprint.layout.isReserved
import de.bjrke.factorio.optimizer.common.blueprint.layout.reservedMaterialAt
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.directionBetween
import de.bjrke.factorio.optimizer.common.core.model.neighbors

/**
 * What a belt route may do: stay off foreign belts, leave another feed's approach tile clear, avoid
 * [blockedTiles] and not take a tile another belt already pours into. A route's belt faces the next
 * route tile, so a tile it may use never side-loads a foreign belt; judging that by the arrival
 * direction wrongly rejected corners
 * (`LayoutRouterTest.aCornerMayTurnOverAForeignBeltItDoesNotFeed`).
 *
 * A buried entrance dives instead of feeding the tile it faces, so only an output end is exempt;
 * `LayoutValidation*` uses the same rule. Where belts meet perpendicularly, compare the receiving
 * lane, not just the material set: a side-load into a belt fed from behind needs a single-material
 * source in the target's near lane, and a mixed source never side-loads.
 */
internal class BeltRouteRules(private val placer: LayoutPlacer) {

    fun allowed(
        material: Material,
        sink: Sink,
        blockedTiles: Set<Coordinate> = emptySet(),
    ): (Coordinate, Direction) -> Boolean = { coordinate, heading ->
        val goal = coordinate == sink.feed
        val facing = if (goal) sink.heading ?: heading else heading
        // the feed may side-load its target (a fourth input does), but no earlier tile may
        (routable(coordinate, material) || goal) &&
            coordinate !in blockedTiles &&
            !sideLoaded(coordinate) &&
            !facesReservedFeed(coordinate, facing, sink.feed, material)
    }

    /**
     * Whether a belt next to [coordinate] pours a foreign material into it; [ignoredTiles] are the
     * asking splitter's own tiles. The split router checks its exit before routing, since the
     * search never judges the start tile itself.
     */
    fun sideLoadedByForeign(
        coordinate: Coordinate,
        material: Material,
        ignoredTiles: Set<Coordinate> = emptySet(),
    ): Boolean = poursInto(coordinate, material, ignoredTiles)

    /** Whether a surface belt next to [coordinate] pours its load into that tile. */
    private fun sideLoaded(coordinate: Coordinate): Boolean =
        poursInto(coordinate, material = null, ignoredTiles = emptySet())

    /**
     * Whether a surface belt next to [coordinate] pours into it. A buried entrance does not feed
     * the tile above its run. With a [material], only a foreign belt counts; [ignoredTiles] are
     * skipped.
     */
    private fun poursInto(
        coordinate: Coordinate,
        material: Material?,
        ignoredTiles: Set<Coordinate>,
    ): Boolean =
        coordinate.neighbors.any { neighbor ->
            if (neighbor in ignoredTiles) return@any false
            val belt = placer.entityAt(neighbor) as? ConveyorEntity ?: return@any false
            if (belt is UndergroundBeltEntity && belt.io == Io.INPUT) return@any false
            belt.direction == directionBetween(neighbor, coordinate) &&
                // a mixed belt merges both lanes into the near one, so it is always foreign
                (material == null || !belt.isSingleMaterial(material))
        }

    /**
     * Whether a belt at [coordinate] leaving in [direction] would run straight at a reserved feed
     * or another feed's approach tile, blocking it or side-loading its lane. The reported
     * advanced-circuit layout relies on this check reading the arrival direction
     * (`advancedCircuitUrlOnlyTunnelsForItsBandedFeeds`). A row reservation is a wall for surface
     * routes, not a feed approach: this check reads tile feed reservations only (`rowWalls =
     * false`), so a foreign route may face a reserved product row to tunnel under it, while
     * `routable` still rejects the row's tiles for surface steps.
     */
    private fun facesReservedFeed(
        coordinate: Coordinate,
        direction: Direction,
        ownFeed: Coordinate,
        material: Material,
    ): Boolean {
        val ahead = coordinate + direction.step
        if (ahead == ownFeed) return false
        // a row reservation is a wall a route may tunnel under, not a feed; only tile
        // reservations (a feed or its approach) forbid facing them from a foreign material
        val reserved = placer.reservedMaterialAt(ahead.x, ahead.y, rowWalls = false) ?: return false
        // the same material may join its own feed; a foreign one would merge or block it
        return reserved != material
    }

    private fun routable(coordinate: Coordinate, material: Material) =
        placer.isFree(coordinate) &&
            !placer.isReserved(coordinate) &&
            // another material's feed needs this tile as its approach
            (placer.reservedMaterialAt(coordinate)?.let { it == material } ?: true)
}
