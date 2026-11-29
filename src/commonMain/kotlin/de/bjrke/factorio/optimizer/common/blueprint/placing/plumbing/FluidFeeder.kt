package de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.FLUID_SOURCE_WIDTH
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.canPlacePipes
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeFluidSource
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.RouteRequest
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.placePath
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineInputPort
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.LayoutStage
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.PlacedMachine
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.Row
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.machineArea
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.neighbors

/**
 * Supplies every fluid in the plan. A row whose machines take (or give) a fluid through a port the
 * table puts on the row's north (or south) edge gets one pipe **lane** on a row of its own beyond
 * the belts, sourced inline at its west end and reaching every port through an underground shaft;
 * that lane is never routed. A machine input or output a lane was meant to serve and did not reach
 * is reported instead: the lane is its only feed. The lanes and their markers go in before the
 * solid imports, so a solid import keeps the direct path and a lane can read the belts it passes
 * under. A target fluid whose output port is on a side edge is routed to a marker by
 * [connectTargetOutput].
 */
internal class FluidFeeder(
    stage: LayoutStage,
    private val beltEnd: BeltEnd,
    private val imports: ImportExtension,
    private val failures: MutableList<LayoutIssue>,
) {
    private val board = stage.board
    private val plan = stage.plan
    private val rowPlacer = stage.rowPlacer
    private val router = stage.router
    private val lanes = FluidLaneFeed(board, imports, beltEnd)

    /**
     * Places every fluid lane and source marker. A machine input or output a lane did not reach is
     * reported: the lane is the only feed for a port on a row edge, so there is nothing left to
     * route. The plan target's output is skipped here, because [placeTargetOutput] drains it
     * through its lane or through its own marker.
     */
    fun placeImports() {
        // the row lanes go in first: they are placed before any solid import, so a route cannot
        // take a tile of one, and every port a lane reaches is left to the lane
        lanes.place(rowPlacer.placedRows)
        for (row in rowPlacer.placedRows) {
            for (machine in row.machines) {
                reportMissingInputs(row, machine)
                reportMissingOutputs(row, machine)
            }
        }
    }

    /**
     * Reports every fluid input of [machine] a lane was meant to serve and did not reach. A machine
     * without an input port table is reported as missing its port; a flow the table puts on a side
     * edge, or gives no port, has no lane to miss.
     */
    private fun reportMissingInputs(row: Row, machine: PlacedMachine) {
        val factory = machine.production.factory
        for (material in lanes.liquidsOf(machine)) {
            if (lanes.portFor(row, machine, material, Io.INPUT) != null) continue
            val reason =
                when {
                    lanes.hasLanePort(row, machine, material, Io.INPUT) -> "(no fluid lane)"
                    blueprintMachineInputPort(factory) == null -> "(no fluid port)"
                    else -> continue
                }
            failures +=
                machine.machineArea(row).issue("${material.name} to ${factory.identifier} $reason")
        }
    }

    /**
     * Reports every fluid output of [machine] a lane was meant to serve and did not reach. The plan
     * target's output gets its marker from [placeTargetOutput], and a side port has no lane.
     */
    private fun reportMissingOutputs(row: Row, machine: PlacedMachine) {
        val factory = machine.production.factory
        for (material in lanes.liquidsOut(machine)) {
            if (material == plan.target) continue
            if (lanes.portFor(row, machine, material, Io.OUTPUT) != null) continue
            if (!lanes.hasLanePort(row, machine, material, Io.OUTPUT)) continue
            failures +=
                machine
                    .machineArea(row)
                    .issue("${material.name} from ${factory.identifier} (no fluid lane)")
        }
    }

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
            val starts =
                listOf(EAST, NORTH, SOUTH).filter {
                    pipeAllowed(tail + it.step, connection.material)
                }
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

            val path = starts.firstNotNullOfOrNull { startDirection ->
                val start = tail + startDirection.step
                fluidRoute(start, startDirection, connection.feedTail, connection.material)?.let {
                    listOf(tail, start) + it
                }
            }
            if (path == null) {
                failures +=
                    Area(tail, connection.feedTail)
                        .issue(
                            "${connection.material.name} from its drain lane " +
                                "(no pipe route to its feed lane)",
                        )
                continue
            }

            placePath(board, connection.material, path)
        }
    }

    /** Connects a fluid output pipe to each target machine, so its product has somewhere to go. */
    fun placeTargetOutput() {
        if (!plan.target.isFluid) return
        val row = rowPlacer.producerRow(plan.target) ?: return
        val producer = row.plannedRow.producerOf(plan.target) ?: return
        for (machine in row.machines) {
            if (machine.production.recipe == producer.recipe) {
                connectTargetOutput(row, machine)
            }
        }
    }

    /** Routes the target fluid from one producer's output port to a marker beside it. */
    private fun connectTargetOutput(row: Row, machine: PlacedMachine) {
        // a lane on the machine's output edge already drains the product
        if (lanes.portFor(row, machine, plan.target, Io.OUTPUT) != null) return
        val factory = machine.production.factory
        // The port the table assigns this flow, not the first output port: a machine with two fluid
        // results gives the target through its own pipe. A source such as the offshore pump has no
        // port table and needs no drain.
        val port = lanes.assignedPort(row, machine, plan.target, Io.OUTPUT) ?: return
        val coordinate = port.takeIf { board.isFree(it) && !board.isReserved(it) }
        if (coordinate == null) {
            failures +=
                machine
                    .machineArea(row)
                    .issue("${plan.target.name} from ${factory.identifier} (output port blocked)")
            return
        }
        board.reserve(coordinate, plan.target)
        board.setEdgeFluid(coordinate, plan.target)
        val source =
            fluidMarker(
                plan.target,
                coordinate,
                io = Io.OUTPUT,
                edge = portEdge(row, machine, coordinate),
            )
        board.reserve(source, plan.target)
        val segment = fluidRoute(source, EAST, coordinate, plan.target)
        if (segment == null) {
            failures +=
                coordinate.issue(
                    "${plan.target.name} from ${machine.production.factory.identifier} " +
                        "(no pipe route)",
                )
            return
        }
        placePath(board, plan.target, listOf(source) + segment)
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
        val firstColumn =
            if (beltEnd == BeltEnd.INFINITY_CHEST) source.x - 1 else source.x - FLUID_SOURCE_WIDTH
        // keep the connector's buried run clear of any other fluid near the machine, and off a
        // marker row a previous import already claimed; search outward from the port, so a north
        // port keeps its marker north and a south port keeps it south
        val step = if (edge == NORTH) -1 else 1
        var row = target.y
        while (
            row in imports.markerRows ||
                !(firstColumn..source.x).all { board.canPlacePipes(Coordinate(it, row), material) }
        ) row += step
        imports.markerRows += row
        // the cheat variant replaces the label with a single infinity pipe: a filter supplies the
        // fluid, while an unfiltered pipe deletes it, which is what a sink needs
        val end = Coordinate(source.x - 1, row)
        board.placeFluidSource(beltEnd, end, material, io)
        imports.compactionWestBound = maxOf(imports.compactionWestBound, target.x)
        return Coordinate(source.x, row)
    }

    private fun fluidRoute(
        from: Coordinate,
        direction: Direction,
        target: Coordinate,
        fluid: Material,
    ) =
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

    /**
     * Whether a routed pipe of [fluid] may use [coordinate]: the tile can take a pipe of that
     * fluid, no other route has reserved it, and no reserved edge beside it belongs to a different
     * fluid.
     */
    private fun pipeAllowed(coordinate: Coordinate, fluid: Material) =
        board.canPlacePipes(coordinate, fluid) &&
            !board.isReserved(coordinate) &&
            coordinate.neighbors.none {
                val reservedFor = board.edgeFluidAt(it)
                reservedFor != null && reservedFor != fluid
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
