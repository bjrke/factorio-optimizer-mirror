package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Signal
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.east
import de.bjrke.factorio.optimizer.common.core.model.west

/** The surface tiles of the source block ending at [end], west to east. */
internal fun fluidSourceTiles(end: Coordinate, beltEnd: BeltEnd) =
    (end.x - beltEnd.fluidMarkerWidth + 1..end.x).map { Coordinate(it, end.y) }

/**
 * Places a fluid source block ending at [end]: a single infinity pipe for a cheat connector, or the
 * input/marker/output triple two tiles further west for a real one. An [io] of [Io.OUTPUT] drains
 * its fluid, so its cheat pipe is unfiltered; the marker triple always supplies.
 */
internal fun LayoutPlacer.placeFluidSource(
    beltEnd: BeltEnd,
    end: Coordinate,
    fluid: Material,
    io: Io = Io.INPUT,
) {
    when {
        beltEnd != BeltEnd.INFINITY_CHEST -> {
            placeMarker(end.west(), Signal(fluid, fluid = true))
            placeTunnel(fluid, end.west(2), end)
        }
        io == Io.OUTPUT -> placeInfinityPipeSink(end, fluid)
        else -> placeInfinityPipe(end, fluid)
    }
}

internal fun LayoutPlacer.removeFluidSource(beltEnd: BeltEnd, end: Coordinate) {
    fluidSourceTiles(end, beltEnd).forEach(::removeAt)
}

/**
 * Places a drain's straight underground run from [start] to the shared output column at
 * [feedColumn], and its marker block one tile east of the column, so the block starts on the column
 * the solid connector's strip starts on. Returns false without placing anything when a run end is
 * taken, when a run end's mouth would touch another fluid, or when a zero-length link's plain pipe
 * would touch another fluid; the caller then routes the drain around the obstacle.
 *
 * A side port's [start] is the port itself: the tunnel's first end sits on the machine's pipe
 * connection with its mouth toward the machine, like a lane shaft's bottom end, so the row beside
 * the plant may be a belt (the run buries under it). A drain lane's [start] is the tile east of its
 * junction, because the junction joins the lane's run and shaft on other sides and a pipe-to-ground
 * end only joins on its mouth.
 */
internal fun LayoutPlacer.placeFluidOutlet(
    start: Coordinate,
    feedColumn: Int,
    beltEnd: BeltEnd,
    fluid: Material,
): Boolean {
    val feed = Coordinate(feedColumn, start.y)
    val plan = tunnelPlan(fluid, start, feed)
    // a pipe-to-ground end only joins on its mouth, so a foreign pipe beside its closed side is
    // fine, but the mouth side must not touch another fluid
    if (
        !plan.runs.all { (from, to) ->
            canPlacePipeEnd(from, fluid, plan.direction.opposite()) &&
                canPlacePipeEnd(to, fluid, plan.direction)
        }
    ) {
        return false
    }
    // a zero-length link is a plain pipe, which joins on every side
    if (!plan.surface.all { canPlacePipes(it, fluid) }) return false
    placeTunnelPlan(plan)
    placeFluidSource(beltEnd, feed.east(beltEnd.fluidMarkerWidth), fluid, Io.OUTPUT)
    return true
}

/**
 * Connects the source block ending at [end] to the lane [head] with a pipe-to-ground run. The run
 * starts on the tile east of the source block and ends one tile west of the head, so it can pass
 * under a belt (the mixed merge's U-turn and the imported feeds on the lane row are the cases)
 * without moving that belt. A link longer than the pipe's reach splits on two free tiles, so it
 * never surfaces on a belt that stands on the lane row.
 */
internal fun LayoutPlacer.placeFluidSourceLink(
    material: Material,
    end: Coordinate,
    head: Coordinate,
) {
    val from = end.east()
    val to = head.west()
    if (from.x <= to.x) placeTunnelPlan(tunnelPlan(material, from, to, freeSplit = true))
}

/**
 * Removes the link [placeFluidSourceLink] placed. The split points depend on the board, so the link
 * is found by the pipes standing on its row rather than re-planned.
 */
internal fun LayoutPlacer.removeFluidSourceLink(
    material: Material,
    end: Coordinate,
    head: Coordinate,
) {
    val from = end.east()
    val to = head.west()
    if (from.x > to.x) return
    for (x in from.x..to.x) {
        val tile = Coordinate(x, end.y)
        val entity = entityAt(tile)
        if (entity is Plumbing && entity.material == material) removeAt(tile)
    }
}
