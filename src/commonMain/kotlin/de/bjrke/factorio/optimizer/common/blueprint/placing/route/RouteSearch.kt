package de.bjrke.factorio.optimizer.common.blueprint.placing.route

import de.bjrke.factorio.optimizer.common.blueprint.layout.IMPORT_FEED
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.hasReservedNeighbor
import de.bjrke.factorio.optimizer.common.blueprint.layout.hasTunnel
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.manhattanDist
import de.bjrke.factorio.optimizer.common.util.MinHeap

/**
 * The west edge no route may cross: the import feed column, the first tile that is not part of an
 * import marker. Every marker ends one tile before that column and reaches west by its own size, so
 * no belt or pipe enters a marker whatever marker design is selected.
 */
internal const val ROUTE_WEST_BOUND = IMPORT_FEED

/**
 * How far past everything placed a route may still search on the north, south and east side: one
 * ring lane to travel along the outside, one to turn back in, and one spare. The west side keeps
 * [ROUTE_WEST_BOUND] instead, because the import connectors stand there.
 */
internal const val ROUTE_MARGIN = 3

/**
 * The fallback box: a route that only exists past [ROUTE_MARGIN] is still found, so a blueprint
 * stays usable, but [LayoutRouter] reports it — a silent widen would hide a layout that needs the
 * room. Every layout test asserts the failures are empty, so this turns the widen into a red suite.
 */
internal const val WIDE_ROUTE_MARGIN = 24

/** Safety cap on A* expansions; a route that needs more is reported as unreachable. */
private const val MAX_ROUTE_EXPANSIONS = 1_000_000

/**
 * A search node: a tile, the direction the route entered it from, and how many more tiles it must
 * run straight before it may dive again. A landing keeps that straight run so a belt exit is not
 * immediately followed by the next entrance.
 */
internal data class RouteNode(
    val tile: Coordinate,
    val heading: Direction,
    val straightRemaining: Int,
)

/** One queued A* entry; ties break on `g` then insertion order, so routes are reproducible. */
private class RouteEntry(
    val f: Int,
    val g: Int,
    val seq: Int,
    val node: RouteNode,
) : Comparable<RouteEntry> {
    override fun compareTo(other: RouteEntry): Int {
        if (f != other.f) return f.compareTo(other.f)
        if (g != other.g) return g.compareTo(other.g)
        return seq.compareTo(other.seq)
    }
}

/**
 * One weighted A* search. It only asks the [placer] what a tile holds and where the layout
 * currently ends, so route costs stay independent of placement code. The search keeps its own
 * frontier and scores; [LayoutRouter] owns the belt/pipe profiles and exposes the public entry
 * points.
 *
 * Every node in the search box has one dense index, `(tile, heading, straight run)`, so the scores
 * and predecessors are plain arrays instead of hashed nodes.
 */
internal class RouteSearch(
    private val placer: LayoutPlacer,
    request: RouteRequest,
    margin: Int = ROUTE_MARGIN,
    private val maxExpansions: Int = MAX_ROUTE_EXPANSIONS,
) {

    private val from = request.from
    private val to = request.to
    private val allowed = request.allowed
    private val profile = request.profile
    private val cheapestTileCost = profile.costs.cheapestTileCost
    private val start = RouteNode(from, request.heading, straightRemaining = 0)

    // the layout does not change while one search runs, so the region is fixed up front; the live
    // extent is half-open, so its last tile is end - 1 and the margin is added to that tile. The
    // placer's fixed rectangle is the hard wall: a route may never leave it, so the box is clipped
    // there instead of assuming the extent can always grow by another margin.
    private val eastBound = minOf(placer.endX - 1 + margin, placer.bounds.endX - 1)
    // the north rows stay non-negative; the floor stops the wide fallback from placing a route
    // above row zero, so no blueprint tile ever carries a negative y
    private val northBound = maxOf(0, placer.minY - margin)
    private val southBound = minOf(placer.endY - 1 + margin, placer.bounds.endY - 1)

    private val grid =
        RouteGrid(
            northBound = northBound,
            westBound = ROUTE_WEST_BOUND,
            width = eastBound - ROUTE_WEST_BOUND + 1,
            height = southBound - northBound + 1,
            straightStates = profile.tunnels.minLandingStraightTiles + 1,
        )

    private val heap = MinHeap<RouteEntry>()
    private var seq = 0

    /** Within the start-to-goal corridor, where a surface tile costs no extra detour penalty. */
    private val corridorX = minOf(from.x, to.x)..maxOf(from.x, to.x)
    private val corridorY = minOf(from.y, to.y)..maxOf(from.y, to.y)

    /**
     * Runs the search and returns the tiles after [RouteRequest.from] up to the goal, or `null`
     * when the start or goal is out of the region or no route stays within [MAX_ROUTE_EXPANSIONS].
     */
    fun find(): List<Coordinate>? {
        if (!inRegion(from) || !inRegion(to)) return null
        grid.setScore(start, 0, predecessor = null)
        heap.add(RouteEntry(cheapestTileCost * from.manhattanDist(to), 0, seq++, start))

        var popped = 0
        while (!heap.isEmpty() && popped++ < maxExpansions) {
            val entry = heap.removeFirst()
            val current = entry.node
            if (entry.g > grid.score(current)) continue
            if (current.tile == to) return reconstructRoute(current)

            // after surfacing, a run must stay on the surface for a while before it may dive again
            if (current.straightRemaining > 0) {
                expandSurface(current, current.heading, entry.g)
                expandTunnel(current, current.heading, entry.g)
            } else
                for (direction in Direction.entries) {
                    expandSurface(current, direction, entry.g)
                    expandTunnel(current, direction, entry.g)
                }
        }
        return null
    }

    /**
     * A route never steps back into the tile it came from: a belt cannot make that U-turn, and a
     * pipe would leave the tile as a dead end — and a dive placed on the step back would point its
     * mouth at it. The start has no tile behind it, so its first step is no U-turn.
     */
    fun isReversed(current: RouteNode, direction: Direction) =
        direction == current.heading.opposite() && grid.predecessor(current) != null

    /** Offers the surface step from [current] in [direction], if the profile allows it. */
    private fun expandSurface(current: RouteNode, direction: Direction, g: Int) {
        if (isReversed(current, direction)) return
        val surface = current.tile + direction.step
        // the belt next to the goal has to face the goal, so judge that tile by the direction it
        // will leave in, not by the one it arrived from

        if (!inRegion(surface)) return

        val towardGoal = towardGoal(surface)
        if (!allowed(surface, towardGoal ?: direction)) return

        val (surfaceX, surfaceY) = surface
        val costs = profile.costs
        var cost = costs.surfaceCost

        if (current.heading != direction) cost += costs.turnCost
        if (surfaceX !in corridorX || surfaceY !in corridorY) cost += costs.detourCost
        if (placer.hasReservedNeighbor(surfaceX, surfaceY)) cost += costs.keepClearCost

        val next = RouteNode(surface, direction, maxOf(0, current.straightRemaining - 1))
        relax(current, next, cost, g)
    }

    /** Offers every underground run from [current] in [direction], if the profile allows one. */
    private fun expandTunnel(current: RouteNode, direction: Direction, g: Int) {
        if (!canTunnel(current, direction)) return
        val step = direction.step
        // a belt tunnels only to cross an obstacle: if the tile ahead is free, step there
        var target = current.tile + step
        if (profile.tunnels.tunnelOnlyWhenBlocked && allowed(target, direction)) return
        var runLength = 1
        while (true) {
            // a longer run crosses every tile a shorter one does, so one blocked tile ends it all
            if (placer.hasTunnel(target, step, profile.tunnels.usesPipes)) break

            if (++runLength > profile.tunnels.maxRunTiles) break
            target += step

            if (tunnelTargetAllowed(target, direction)) {
                val next = RouteNode(target, direction, profile.tunnels.minLandingStraightTiles)
                val cost =
                    profile.costs.tunnelEntryCost + runLength * profile.costs.undergroundCostPerTile
                relax(current, next, cost, g)
            }
        }
    }

    /** A tunnel is only entered straight, never right after surfacing. */
    private fun canTunnel(current: RouteNode, direction: Direction) =
        current.straightRemaining == 0 && current.heading == direction

    /**
     * A tunnel may surface on a free, allowed tile that is not the goal. A landing beside the goal
     * must point into it: its straight run would otherwise carry the route away and force it to
     * come back over the landing tile, which a belt route cannot do.
     */
    private fun tunnelTargetAllowed(target: Coordinate, direction: Direction) =
        target != to &&
            inRegion(target) &&
            allowed(target, direction) &&
            (profile.tunnels.minLandingStraightTiles == 0 ||
                (towardGoal(target)?.let { it == direction } ?: true))

    /** Records [next] when it improves the best known cost to it. */
    private fun relax(current: RouteNode, next: RouteNode, cost: Int, g: Int) {
        val tentative = g + cost
        if (grid.setScore(next, tentative, current)) {
            val f = tentative + cheapestTileCost * next.tile.manhattanDist(to)
            heap.add(RouteEntry(f, tentative, seq++, next))
        }
    }

    private fun reconstructRoute(goal: RouteNode) = buildList {
        var current: RouteNode? = goal
        while (current != null && current != start) {
            add(current.tile)
            current = grid.predecessor(current)
        }
    }
        .asReversed()

    /**
     * The direction from [surface] into [to], or null when the tile does not touch the goal.
     * Reading the two coordinate deltas keeps the per-expansion check allocation free.
     */
    private fun towardGoal(surface: Coordinate) =
        when {
            to.y == surface.y ->
                when (to.x - surface.x) {
                    1 -> Direction.EAST
                    -1 -> Direction.WEST
                    else -> null
                }
            to.x == surface.x ->
                when (to.y - surface.y) {
                    1 -> Direction.SOUTH
                    -1 -> Direction.NORTH
                    else -> null
                }
            else -> null
        }

    /**
     * Whether a route may use [coordinate]: at or east of [ROUTE_WEST_BOUND], and within
     * [ROUTE_MARGIN] past everything placed on the other three sides, so the search stays near the
     * blueprint.
     */
    private fun inRegion(coordinate: Coordinate) =
        coordinate.x >= ROUTE_WEST_BOUND &&
            coordinate.y >= northBound &&
            coordinate.x <= eastBound &&
            coordinate.y <= southBound
}
