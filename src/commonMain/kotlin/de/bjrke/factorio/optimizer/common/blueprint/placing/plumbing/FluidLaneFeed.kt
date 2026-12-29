package de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.IMPORT_FEED
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.FluidLane
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.FluidLanePlacer
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.LaneOutlet
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.PlacedMachine
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.PlannedLane
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.Row
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowFluidLane
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material

/**
 * The east edge of the fluid source block before routing: the shared import column, one tile west
 * of [IMPORT_FEED]. Keeping it off the lane head leaves the connection as one buried span from the
 * west corridor instead of a surface end on a mixed belt's turn tile. [ImportTrimmer] moves the
 * block east with the solid markers afterwards, because routing happens before the trim.
 */
private const val FLUID_MARKER_END = IMPORT_FEED - 1

/** A placed drain lane joined to the feed lane of the same fluid on the same row. */
internal class LaneConnection(
    val material: Material,
    val drainEastEnd: Coordinate,
    val feedEastEnd: Coordinate,
)

/**
 * Places the lane side of fluid feeding: one lane per row carries one fluid over its whole width
 * and feeds (or drains) every port it lands on. A side port has no lane, the plan target's output
 * is handled by its marker, and a fluid that is both input and output gets a feed and a drain lane
 * that [connections] pairs for the layout to join east of the row.
 *
 * A lane's source block joins the shared import column of the solid belt markers, so its connection
 * run leaves the west corridor as one buried span rather than surfacing beside the lane head, where
 * a pipe-to-ground end would wall off a mixed belt's turn. A drain nobody reuses leaves on the
 * shared output column at the lane's east end instead; only its marker alignment differs.
 */
internal class FluidLaneFeed(
    placer: LayoutPlacer,
    private val imports: ImportExtension,
    beltEnd: BeltEnd,
) {
    private val lanePlacer = FluidLanePlacer(placer, imports, beltEnd)
    private val portAssignment = RowFluidLane()

    private val portMaterials = mutableMapOf<Coordinate, Material>()
    private val placedLanes = mutableListOf<PlacedLaneRecord>()

    private class PlacedLaneRecord(
        val row: Row,
        val material: Material,
        val io: Io,
        val eastEnd: Coordinate,
    )

    private data class LaneSpec(
        val row: Row,
        val io: Io,
        val side: LineSide,
        val planned: PlannedLane,
    )

    /**
     * Places a lane for every fluid of every row that gets one; a further fluid on the same edge
     * gets the next lane out. A drain nobody reuses leaves at the shared output column east of the
     * factory, with every other output marker; every other lane keeps the west column the solid
     * markers use.
     */
    fun place(rows: List<Row>) {
        val planned = buildList {
            for (side in LineSide.entries) {
                for (row in rows) {
                    for ((depth, fluid) in portAssignment.fluids(row, side).withIndex()) {
                        val laneRow = portAssignment.laneRow(row, side, depth)
                        val lane = FluidLane.of(laneRow, fluid.ports, side)
                        add(LaneSpec(row, fluid.io, side, lanePlacer.plan(lane, fluid.material)))
                    }
                }
            }
        }
        if (planned.isEmpty()) return
        val fedRowMaterials =
            planned
                .filter { it.io == Io.INPUT }
                .mapTo(mutableSetOf()) { it.row to it.planned.material }

        // a row can feed and drain the same fluid (coal liquefaction), so a drain whose
        // row and fluid fed already claimed is reused and keeps the west block; the key
        // would otherwise also send the feed lane east
        val leavesOnOutputColumn: (LaneSpec) -> Boolean = {
            it.io == Io.OUTPUT && it.row to it.planned.material !in fedRowMaterials
        }

        if (planned.any { !leavesOnOutputColumn(it) }) imports.fluidMarkerEast = FLUID_MARKER_END
        for (spec in planned) {
            val laneRow = spec.planned.lane.laneRow
            val outlet =
                if (leavesOnOutputColumn(spec)) LaneOutlet.Output
                else LaneOutlet.Import(Coordinate(FLUID_MARKER_END, laneRow))
            // a shared column keeps every import marker east aligned; a port of a lane that cannot
            // place is reported by the feeder, like a shaft the lane had to leave out
            val placed = lanePlacer.place(spec.planned, spec.side, spec.io, outlet) ?: continue
            for (port in placed) portMaterials[port] = spec.planned.material
            placedLanes +=
                PlacedLaneRecord(
                    spec.row,
                    spec.planned.material,
                    spec.io,
                    spec.planned.lane.surface.last(),
                )
        }
    }

    fun connections() =
        placedLanes
            .groupBy { it.row to it.material }
            .flatMap { (_, lanes) ->
                val feeds = lanes.filter { it.io == Io.INPUT }
                val drains = lanes.filter { it.io == Io.OUTPUT }
                drains.flatMap { drain ->
                    feeds.map { feed ->
                        LaneConnection(
                            drain.material,
                            drainEastEnd = drain.eastEnd,
                            feedEastEnd = feed.eastEnd,
                        )
                    }
                }
            }
            .distinctBy { it.material to it.drainEastEnd to it.feedEastEnd }

    fun portFor(
        machine: PlacedMachine,
        material: Material,
        io: Io,
    ) = portAssignment.assignedPort(machine, material, io)?.takeIf { portMaterials[it] == material }
}
