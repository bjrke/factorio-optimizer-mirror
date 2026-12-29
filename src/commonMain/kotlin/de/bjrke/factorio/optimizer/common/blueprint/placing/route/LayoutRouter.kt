package de.bjrke.factorio.optimizer.common.blueprint.placing.route

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PIPE_UNDERGROUND_RANGE
import de.bjrke.factorio.optimizer.common.blueprint.layout.isFree
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction

/**
 * The weighted A* router shared by belts and pipes. It only asks the [placer] what a tile holds and
 * where the layout currently ends, so route costs stay independent of placement code.
 */
internal class LayoutRouter(
    private val placer: LayoutPlacer,
    /** The layout's failure list; a route that only fits the wide box is recorded here. */
    private val failures: MutableList<LayoutIssue> = mutableListOf(),
) {

    /**
     * Belts tunnel only over an obstacle. The fixed entry cost makes a short surface detour cheaper
     * than an unnecessary tunnel, while the per-tile discount keeps a long crossing underground and
     * the stretcher decides how long the run becomes.
     */
    val beltProfile =
        RouteProfile(
            costs =
                RouteCosts(
                    // a bend is its own belt piece, so a route pays more for a turn than for a
                    // straight tile and runs straight where it can
                    turnCost = 6,
                    undergroundCostPerTile = 3,
                    // a tunnel must save more than seven surface tiles; going around the end of a
                    // belt row is cheaper than diving under plates it only has to cross, so the
                    // reported logistic-science gear belt rounds them and a long crossing still
                    // tunnels (its circuit trunk does)
                    tunnelEntryCost = 28,
                    detourCost = 0,
                ),
            tunnels =
                TunnelRules(
                    maxRunTiles = placer.logistics.undergroundRange,
                    usesPipes = false,
                    tunnelOnlyWhenBlocked = true,
                    // keep a surface stretch between runs so a route can turn and surface cleanly
                    minLandingStraightTiles = 2,
                ),
        )

    /** Pipes may tunnel anywhere and prefer to: the player walks over a buried pipe, not a pipe. */
    val pipeProfile =
        RouteProfile(
            costs = RouteCosts(undergroundCostPerTile = 2, tunnelEntryCost = 2),
            tunnels =
                TunnelRules(
                    maxRunTiles = PIPE_UNDERGROUND_RANGE,
                    usesPipes = true,
                    tunnelOnlyWhenBlocked = false,
                ),
        )

    /**
     * A weighted A* route for belts: a straight surface run is cheapest, a turn costs a little, and
     * a straight underground run under an obstacle is preferred over routing around it. The route
     * never steps west of [ROUTE_WEST_BOUND], and surface tiles outside the start-to-goal corridor
     * pay [RouteCosts.detourCost].
     */
    fun findRoute(
        from: Coordinate,
        fromDirection: Direction,
        to: Coordinate,
        allowed: (Coordinate, Direction) -> Boolean,
    ) =
        route(
            RouteRequest(
                from,
                fromDirection,
                to,
                allowed,
                beltProfile,
            ),
        )

    /**
     * A weighted A* route. A tile costs [RouteCosts.surfaceCost], a turn adds
     * [RouteCosts.turnCost], and a straight underground run costs [RouteCosts.tunnelEntryCost] plus
     * [RouteCosts.undergroundCostPerTile] per tile, so a started tunnel runs long. A tunnel is
     * entered only straight, and (for belts) only over an obstacle so surface stays the first
     * choice. The goal is always reached on the surface; the caller decides which way the goal
     * entity faces. Manhattan times the cheapest tile is the (admissible) heuristic.
     *
     * The search starts in the compact [ROUTE_MARGIN] box. A route that only exists past it is
     * still found with [WIDE_ROUTE_MARGIN], but it is reported: the compact box has to grow instead
     * of a layout quietly depending on the wide one. Every caller owns a free start tile; an
     * occupied one is reported and rejected, because `placePath` places only free tiles and would
     * otherwise drop the tunnel entrance the search picks there.
     */
    fun route(request: RouteRequest): List<Coordinate>? {
        if (request.from == request.to) return emptyList()
        if (!placer.isFree(request.from)) {
            failures += request.from.issue("route from ${request.from} (start not free)")
            return null
        }
        return RouteSearch(placer, request).find() ?: routeWide(request)
    }

    /**
     * The fallback search: it finds a route the compact box missed and still reports it, because a
     * layout must not depend on the extra room without anyone noticing.
     */
    private fun routeWide(request: RouteRequest): List<Coordinate>? {
        val wide = RouteSearch(placer, request, WIDE_ROUTE_MARGIN).find() ?: return null
        val area = Area(request.from, request.to)
        failures += area.issue("route ${request.from} -> ${request.to} needed the wide search box")
        return wide
    }
}
