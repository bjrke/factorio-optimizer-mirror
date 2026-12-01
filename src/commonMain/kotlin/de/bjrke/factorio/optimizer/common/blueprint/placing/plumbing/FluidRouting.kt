package de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.canPlacePipes
import de.bjrke.factorio.optimizer.common.blueprint.layout.isReserved
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.RouteRequest
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Material

/**
 * Whether a routed pipe of [fluid] may use [coordinate]: the tile can take a pipe of that fluid and
 * no other route has reserved it.
 */
internal fun LayoutPlacer.pipeAllowed(coordinate: Coordinate, fluid: Material) =
    canPlacePipes(coordinate, fluid) && !isReserved(coordinate)

/** Routes a fluid pipe from [from] toward [target] with the router's pipe profile, or null. */
internal fun LayoutPlacer.fluidRoute(
    router: LayoutRouter,
    from: Coordinate,
    direction: Direction,
    target: Coordinate,
    fluid: Material,
): List<Coordinate>? =
    router.route(
        RouteRequest(
            from,
            direction,
            target,
            // a segment may not come back onto its own start: that would leave a dead end
            { tile, _ -> tile == target || (tile != from && pipeAllowed(tile, fluid)) },
            router.pipeProfile,
        ),
    )

/** The free sides of an existing drain [outlet] a link may leave from, direct side first. */
internal fun LayoutPlacer.outletStarts(outlet: Coordinate, material: Material) =
    listOf(EAST, NORTH, SOUTH).filter { pipeAllowed(outlet + it.step, material) }

/**
 * Routes a link from [outlet] to [target] on one of its [starts], or null when no route exists. The
 * outlet is prepended, so the first step may already dive, a tunnel entrance keeps its mouth on the
 * outlet's side, and the path placer places the outlet when it is free.
 */
internal fun LayoutPlacer.routeFrom(
    router: LayoutRouter,
    outlet: Coordinate,
    starts: List<Direction>,
    target: Coordinate,
    material: Material,
): List<Coordinate>? = starts.firstNotNullOfOrNull { startDirection ->
    val start = outlet + startDirection.step
    fluidRoute(router, start, startDirection, target, material)?.let {
        listOf(outlet, start) + it
    }
}
