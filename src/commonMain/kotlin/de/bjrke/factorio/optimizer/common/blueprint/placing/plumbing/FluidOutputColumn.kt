package de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.canPlacePipes
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.isFree
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeFluidOutlet
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeFluidSource
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.placePath
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.east

/**
 * Places every fluid drain on the shared output column east of the factory, the mirror of the
 * import column. The feed column is the first column at or after the layout's last tile that is
 * free on every drain row. Markers go in before compaction so a seam moves the column together; a
 * blocked straight run is routed around, and a failed drain is reported.
 */
internal class FluidOutputColumn(
    private val placer: LayoutPlacer,
    private val router: LayoutRouter,
    private val beltEnd: BeltEnd,
    private val imports: ImportExtension,
    private val failures: MutableList<LayoutIssue>,
) {

    fun place() {
        // the drain rows were only routing walls; their runs go in now
        placer.clearRowReservations()
        if (imports.drainOutlets.isEmpty()) return
        val rows = imports.drainOutlets.map { it.runStart.y }.distinct()
        val firstEast = maxOf(placer.endX, placer.bounds.x + 1) - 1
        val lastEast = placer.bounds.endX - beltEnd.fluidMarkerWidth - 1
        val east =
            (firstEast..lastEast).firstOrNull { candidate ->
                rows.all { row ->
                    row in placer.bounds.y until placer.bounds.endY &&
                        placer.isFree(Coordinate(candidate, row))
                }
            }
        if (east == null) {
            reportNoColumn()
            return
        }
        // claim the column on every drain row, so a routed drain never crosses another drain's
        // feed or the marker block that follows it
        for (outlet in imports.drainOutlets) {
            for (x in east..east + beltEnd.fluidMarkerWidth) {
                placer.reserve(Coordinate(x, outlet.runStart.y), outlet.material)
            }
        }
        // the straight runs first, so a routed fallback sees each of them as an obstacle
        val fallbacks =
            imports.drainOutlets.filterNot {
                placer.placeFluidOutlet(it.runStart, east, beltEnd, it.material)
            }
        // claim every fallback outlet before any route runs: one drain's route must not take
        // another drain's not-yet-placed port, and the route must not step back into its own
        // outlet. placePath places the outlet as the first path tile when it is free.
        for (outlet in fallbacks) placer.reserve(outlet.outlet, outlet.material)
        for (outlet in fallbacks) {
            val feed = Coordinate(east, outlet.runStart.y)
            // a side port's outlet is a free tile that becomes a plain pipe; a lane's outlet is
            // already its tail pipe, which the route only passes through
            val blocked =
                outlet.outlet == outlet.runStart &&
                    !placer.canPlacePipes(outlet.outlet, outlet.material)
            if (blocked) {
                failures +=
                    outlet.outlet
                        .area()
                        .grow(1)
                        .issue("${outlet.material.name} from its drain (output is blocked)")
            } else {
                connect(outlet.outlet, feed, outlet.material)
            }
            placer.placeFluidSource(
                beltEnd,
                feed.east(beltEnd.fluidMarkerWidth),
                outlet.material,
                Io.OUTPUT,
            )
        }
    }

    private fun reportNoColumn() {
        for (outlet in imports.drainOutlets) {
            failures +=
                outlet.outlet
                    .area()
                    .grow(1)
                    .issue("${outlet.material.name} from its drain (no output column)")
        }
    }

    private fun connect(
        outlet: Coordinate,
        target: Coordinate,
        material: Material,
    ) {
        val starts = placer.outletStartDirections(outlet, material)
        if (starts.isEmpty()) {
            failures +=
                outlet.area().grow(1).issue("${material.name} from its drain (output is blocked)")
            return
        }
        val path = placer.routeFrom(router, outlet, starts, target, material)
        if (path == null) {
            failures +=
                outlet.area().grow(1).issue("${material.name} from its drain (no pipe route)")
            return
        }
        placer.placePath(material, path)
    }
}

/**
 * The west edge of the shared drain marker block, or null when the plan placed no drain marker. The
 * block is found by its own fluid markers, not by the layout's east edge, so an entity east of the
 * column cannot move the product connector; compaction may shift the block, so read this after
 * compaction rather than recording a column when the markers went in.
 */
internal fun LayoutPlacer.drainColumnWest(drainMaterials: Set<Material>): Int? {
    if (drainMaterials.isEmpty()) return null
    return placed.mapNotNull { it.drainMarkerWest(drainMaterials) }.maxOrNull()
}

/** [this] entity's west edge when it is a drain marker for [drainMaterials], else null. */
private fun LayoutEntity.drainMarkerWest(drainMaterials: Set<Material>): Int? =
    when (this) {
        is MarkerEntity ->
            if (signal.fluid && signal.material in drainMaterials) area.x - 1 else null
        is InfinityPipeEntity ->
            if (settings == null && material in drainMaterials) area.x else null
        else -> null
    }
