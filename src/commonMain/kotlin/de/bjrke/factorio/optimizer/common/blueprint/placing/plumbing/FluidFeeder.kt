package de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.canPlacePipes
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.isFree
import de.bjrke.factorio.optimizer.common.blueprint.layout.isReserved
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeFluidSource
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.placePath
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.DrainOutlet
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.PlacedMachine
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.Row
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowFluidLane
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.machineArea
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import kotlin.math.abs

/**
 * Supplies every fluid in the plan. A row whose machines take (or give) a fluid through a port the
 * table puts on the row's north (or south) edge gets one pipe **lane** on a row of its own beyond
 * the belts, sourced or labelled inline at its west end, or drained at its east end, and reaching
 * every port through an underground shaft; that lane is never routed. A machine input or output a
 * lane was meant to serve and did not reach is reported instead: the lane is its only feed. The
 * lanes and their markers go in before the solid imports, so a solid import keeps the direct path
 * and a lane can read the belts it passes under. A fluid output no lane reaches — the plan
 * target's, and a byproduct whose port is on a side edge, where no lane row can run — is drained by
 * [placeDrains] and leaves on the shared output column [FluidOutputColumn] builds.
 */
internal class FluidFeeder(
    private val placer: LayoutPlacer,
    private val plan: BlueprintPlan,
    private val router: LayoutRouter,
    private val beltEnd: BeltEnd,
    private val imports: ImportExtension,
    private val failures: MutableList<LayoutIssue>,
) {

    private val lanes = FluidLaneFeed(placer, imports, beltEnd)
    /** The recipe-to-port assignment, shared with [FluidLaneFeed] and read here for the reports. */
    private val model = RowFluidLane()

    /**
     * Places every fluid lane and source marker. A machine input or output a lane did not reach is
     * reported: the lane is the only feed for a port on a row edge, so there is nothing left to
     * route. A machine's output on a side edge is skipped here, because [placeDrains] drains it
     * like the plan target's output.
     */
    fun placeImports(rows: List<Row>) {
        // the row lanes go in first: they are placed before any solid import, so a route cannot
        // take a tile of one, and every port a lane reaches is left to the lane
        lanes.place(rows)
        for (row in rows) {
            for (machine in row.machines) {
                reportMissingInputs(row, machine)
                reportMissingOutputs(row, machine)
            }
        }
    }

    /**
     * Reports every fluid input of [machine] a lane did not reach. A machine without a port table
     * has no pipe to reach at all; every other missing flow belongs to a lane that found no room.
     */
    private fun reportMissingInputs(row: Row, machine: PlacedMachine) {
        val factory = machine.production.factory
        val reason =
            if (prototypeFluidPorts(factory).isEmpty()) "(no fluid port)" else "(no fluid lane)"
        for (material in model.inputMaterials(machine)) {
            if (lanes.portFor(row, machine, material, Io.INPUT) != null) continue
            failures +=
                machine.machineArea(row).issue("${material.name} to ${factory.identifier} $reason")
        }
    }

    /**
     * Reports every fluid output of [machine] a lane was meant to serve and did not reach. The plan
     * target's output is skipped here, because [placeDrains] drains it through its lane or through
     * its own marker, and a side port has no lane at all.
     */
    private fun reportMissingOutputs(row: Row, machine: PlacedMachine) {
        val factory = machine.production.factory
        for (material in model.outputMaterials(machine)) {
            if (material == plan.target) continue
            if (lanes.portFor(row, machine, material, Io.OUTPUT) != null) continue
            if (!hasLanePort(row, machine, material, Io.OUTPUT)) continue
            failures +=
                machine
                    .machineArea(row)
                    .issue("${material.name} from ${factory.identifier} (no fluid lane)")
        }
    }

    /**
     * Whether the table assigns [material]'s [io] flow to a port on [machine]'s horizontal edge.
     */
    private fun hasLanePort(row: Row, machine: PlacedMachine, material: Material, io: Io) =
        LineSide.entries.any { model.portFor(row, machine, material, it, io) != null }

    /**
     * Joins every drain lane to the feed lane of the same fluid on the same row, preferring the
     * row's east side, so a machine's product supplies its own input instead of leaving the
     * blueprint. Runs after the other routes so the link can go around what they placed.
     */
    fun connectLanes() {
        for (connection in lanes.connections()) {
            if (connection.drainTail == connection.feedTail) continue
            val tail = connection.drainTail
            // The tail is an existing pipe and cannot become a tunnel end. Start on a free tile
            // beside it and prepend both, so the first step may already dive; the start heads away
            // from the tail, so a tunnel entrance keeps its mouth on the tail's side. East is the
            // direct side; when it is taken the link leaves from the north or south side.
            val starts = placer.outletStarts(tail, connection.material)
            if (starts.isEmpty()) {
                failures +=
                    tail
                        .area()
                        .grow(1)
                        .issue(
                            "${connection.material.name} from its drain lane " +
                                "(output is blocked)",
                        )
                continue
            }

            val path =
                placer.routeFrom(router, tail, starts, connection.feedTail, connection.material)
            if (path == null) {
                failures +=
                    Area(tail, connection.feedTail)
                        .issue(
                            "${connection.material.name} from its drain lane " +
                                "(no pipe route to its feed lane)",
                        )
                continue
            }

            placer.placePath(connection.material, path)
        }
    }

    /**
     * Drains every machine fluid output no lane reached, through the port the table assigns that
     * flow: the plan target's output, which a lane may have missed, and a byproduct on a side edge,
     * where no lane row can run. The pipe ends in a marker that deletes the fluid, so the machine's
     * output tank never fills. An east side port is handed to [FluidOutputColumn] instead, because
     * its run needs the shared output column; a port an entity already covers is reported instead
     * of left as a stub, and a machine without a port table (the offshore pump, a pumpjack) has no
     * port and needs no drain.
     */
    fun placeDrains(rows: List<Row>) {
        for (row in rows) {
            for (machine in row.machines) {
                for (material in model.outputMaterials(machine)) {
                    if (lanes.portFor(row, machine, material, Io.OUTPUT) != null) continue
                    // a lane port the lane missed is reported by placeImports; the target falls
                    // back to a marker on any edge, a byproduct only where no lane can reach it
                    if (material != plan.target && hasLanePort(row, machine, material, Io.OUTPUT)) {
                        continue
                    }
                    drainOutput(row, machine, material)
                }
            }
        }
    }

    /**
     * Drains one fluid output from its assigned port: an east side port hands it to the shared
     * output column, every other port keeps a marker routed beside the machine. A port an entity
     * already covers is reported.
     */
    private fun drainOutput(row: Row, machine: PlacedMachine, material: Material) {
        val factory = machine.production.factory
        // The port the table assigns this flow, not the first output port: a machine with two fluid
        // results gives each through its own pipe.
        val port = model.assignedPort(row, machine, material, Io.OUTPUT) ?: return
        // A turned neighbour puts its matching result box on the shared edge, so a touching pair
        // connects directly and needs no pipe between them.
        if (connectsToNeighbour(row, machine, material, port)) return
        val existing = placer.entityAt(port)
        if (existing is Plumbing && existing.material == material) return
        val coordinate = port.takeIf { placer.isFree(it) && !placer.isReserved(it) }
        if (coordinate == null) {
            failures +=
                machine
                    .machineArea(row)
                    .issue("${material.name} from ${factory.identifier} (output port blocked)")
            return
        }
        val edge = portEdge(row, machine, coordinate)
        // an east side port has no lane row: the drain run starts on the port itself, so its first
        // segment can bury under a belt beside the machine and the marker lines up with the product
        // belt's connector. A west port keeps the routed marker beside the machine instead: its row
        // ends at the machine, so an eastward run would start on the machine's own tile.
        if (edge == EAST) {
            imports.drainOutlets += DrainOutlet(coordinate, coordinate, material)
            return
        }
        placer.reserve(coordinate, material)
        val source =
            fluidMarker(
                material,
                coordinate,
                io = Io.OUTPUT,
                edge = edge,
            )
        placer.reserve(source, material)
        val segment = placer.fluidRoute(router, source, EAST, coordinate, material)
        if (segment == null) {
            failures +=
                coordinate.issue(
                    "${material.name} from ${machine.production.factory.identifier} " +
                        "(no pipe route)",
                )
            return
        }
        placer.placePath(material, listOf(source) + segment)
    }

    /**
     * Whether [port] sits in a touching neighbour and the neighbour gives [material] through a
     * result port on the shared edge. The two fluid boxes connect directly, so no pipe is needed
     * between them.
     */
    private fun connectsToNeighbour(
        row: Row,
        machine: PlacedMachine,
        material: Material,
        port: Coordinate,
    ): Boolean {
        val neighbour =
            row.machines.firstOrNull { it !== machine && port in it.machineArea(row) }
                ?: return false
        val ownArea = machine.machineArea(row)
        val factory = neighbour.production.factory
        val ports =
            prototypeFluidPorts(factory, neighbour.direction, neighbour.mirror).filter {
                Io.OUTPUT in it.flow.io
            }
        val outputs = model.outputMaterials(neighbour)
        val matching =
            if (outputs == listOf(material)) ports
            else {
                val index = outputs.indexOf(material)
                if (index < 0) emptyList() else listOfNotNull(ports.getOrNull(index))
            }
        return matching.any { candidate ->
            val tile =
                Coordinate(neighbour.left + candidate.tile.x, row.factoryTop + candidate.tile.y)
            tile in ownArea && tile.y == port.y && abs(tile.x - port.x) == 1
        }
    }

    /**
     * Places a fluid marker and returns the free tile its pipe lane starts on. A sink marker takes
     * the fluid away instead of supplying it: its cheat pipe is unfiltered and deletes what enters.
     */
    private fun fluidMarker(
        material: Material,
        target: Coordinate,
        io: Io,
        /**
         * The side of the machine the target port is on; the marker row is searched away from it.
         */
        edge: Direction = SOUTH,
    ): Coordinate {
        // The connector sits just west of the sink, so the fluid only runs a short lane. A solid
        // import keeps a label at the far west and is trimmed after routing; a fluid route is not
        // straight, so its marker is placed near the machine from the start instead.
        val source = Coordinate(target.x - 1, target.y)
        // the connector tiles west of the source: a single infinity pipe or the input/label/output
        // triple that hides the fluid under the combinator (a chest cannot carry a fluid)
        val firstColumn = source.x - beltEnd.fluidMarkerWidth
        // keep the connector's buried run clear of any other fluid near the machine, and off a
        // marker row a previous import already claimed; search outward from the port, so a north
        // port keeps its marker north and a south port keeps it south
        val step = if (edge == NORTH) -1 else 1
        var row = target.y
        while (
            row in imports.markerRows ||
                !(firstColumn..source.x).all { placer.canPlacePipes(Coordinate(it, row), material) }
        ) row += step
        imports.markerRows += row
        // the cheat variant replaces the label with a single infinity pipe: a filter supplies the
        // fluid, while an unfiltered pipe deletes it, which is what a sink needs
        val end = Coordinate(source.x - 1, row)
        placer.placeFluidSource(beltEnd, end, material, io)
        imports.compactionWestBound = maxOf(imports.compactionWestBound, target.x)
        return Coordinate(source.x, row)
    }
}

/**
 * The side of [machine] the port tile [port] sits on: a north port is above the row, a south port
 * below it, and a west/east port beside it. The marker of a routed fluid goes outward on that side,
 * so a north-edge import is fed from the north instead of around the row.
 */
private fun portEdge(row: Row, machine: PlacedMachine, port: Coordinate) =
    when {
        port.y < row.factoryTop -> NORTH
        port.y >= row.factoryTop + row.height -> SOUTH
        port.x < machine.left -> WEST
        else -> EAST
    }
