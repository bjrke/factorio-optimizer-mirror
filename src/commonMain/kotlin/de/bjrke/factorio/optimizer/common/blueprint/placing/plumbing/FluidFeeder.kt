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
 * Supplies every fluid in the plan. A port the port table puts on a row's north or south edge is
 * served by a pipe lane beyond the belts, never a route; an input or output a lane misses is
 * reported because the lane is its only feed. Lanes go in before solid imports so an import keeps
 * the direct path and a lane can read the belts it passes under.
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
    private val portAssignment = RowFluidLane()

    private val sideFeed =
        ChainedFluidFeed(placer, router, portAssignment, lanes, failures, ::fluidMarker)

    fun placeImports(rows: List<Row>) {
        lanes.place(rows)
        sideFeed.feed(rows)
        for (row in rows) {
            for (machine in row.machines) {
                reportUnreachedInputs(machine)
                reportUnreachedLaneOutputs(machine)
            }
        }
    }

    private fun reportUnreachedInputs(machine: PlacedMachine) {
        val factory = machine.production.factory
        val reason =
            if (prototypeFluidPorts(factory).isEmpty()) "(no fluid port)" else "(no fluid lane)"
        for (material in portAssignment.inputMaterials(machine)) {
            if (lanes.portFor(machine, material, Io.INPUT) != null) continue
            val port = portAssignment.assignedPort(machine, material, Io.INPUT)
            if (port != null && sideFeed.fed(port)) continue
            failures += machine.area.issue("${material.name} to ${factory.identifier} $reason")
        }
    }

    private fun reportUnreachedLaneOutputs(machine: PlacedMachine) {
        val factory = machine.production.factory
        for (material in portAssignment.outputMaterials(machine)) {
            if (material == plan.target) continue
            if (lanes.portFor(machine, material, Io.OUTPUT) != null) continue
            if (!hasRowEdgePort(machine, material, Io.OUTPUT)) continue
            failures +=
                machine.area.issue("${material.name} from ${factory.identifier} (no fluid lane)")
        }
    }

    private fun hasRowEdgePort(machine: PlacedMachine, material: Material, io: Io) =
        LineSide.entries.any { portAssignment.portFor(machine, material, it, io) != null }

    /**
     * Joins each drain lane to the feed lane of the same fluid on the same row, so a machine's
     * product supplies its own input instead of leaving the blueprint. Runs after the other routes
     * so the link can go around what they placed; report the link only when no side tile is free or
     * no route exists.
     */
    fun connectLanes() {
        for (connection in lanes.connections()) {
            if (connection.drainEastEnd == connection.feedEastEnd) continue
            val tail = connection.drainEastEnd
            // The tail is an existing pipe and cannot become a tunnel end. Start on a free tile
            // beside it and prepend both, so the first step may already dive; the start heads away
            // from the tail, so a tunnel entrance keeps its mouth on the tail's side. East is the
            // direct side; when it is taken the link leaves from the north or south side.
            val starts = placer.outletStartDirections(tail, connection.material)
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
                placer.routeFrom(router, tail, starts, connection.feedEastEnd, connection.material)
            if (path == null) {
                failures +=
                    Area(tail, connection.feedEastEnd)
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
     * Drains every machine fluid output no lane reached through its assigned port, deleting the
     * fluid in a marker so the output tank never fills. East side ports go to [FluidOutputColumn];
     * covered ports are reported; machines without a port table need no drain.
     */
    fun placeDrains(rows: List<Row>) {
        for (row in rows) {
            for (machine in row.machines) {
                for (material in portAssignment.outputMaterials(machine)) {
                    if (lanes.portFor(machine, material, Io.OUTPUT) != null) continue
                    // a lane port the lane missed is reported by placeImports; the target falls
                    // back to a marker on any edge, a byproduct only where no lane can reach it
                    if (material != plan.target && hasRowEdgePort(machine, material, Io.OUTPUT)) {
                        continue
                    }
                    drainOutput(row, machine, material)
                }
            }
        }
    }

    private fun drainOutput(row: Row, machine: PlacedMachine, material: Material) {
        val factory = machine.production.factory
        // The port the table assigns this flow, not the first output port: a machine with two fluid
        // results gives each through its own pipe.
        val port = portAssignment.assignedPort(machine, material, Io.OUTPUT) ?: return
        // A turned neighbour puts its matching result box on the shared edge, so a touching pair
        // connects directly and needs no pipe between them.
        if (connectsToNeighbour(row, machine, material, port)) return
        val existing = placer.entityAt(port)
        if (existing is Plumbing && existing.material == material) return
        val coordinate = port.takeIf { placer.isFree(it) && !placer.isReserved(it) }
        if (coordinate == null) {
            failures +=
                machine.area.issue(
                    "${material.name} from ${factory.identifier} (output port blocked)",
                )
            return
        }
        val edge = portEdge(machine, coordinate)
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
        if (source == null) {
            failures +=
                machine.area.issue("${material.name} from ${factory.identifier} (no fluid marker)")
            return
        }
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

    private fun connectsToNeighbour(
        row: Row,
        machine: PlacedMachine,
        material: Material,
        port: Coordinate,
    ): Boolean {
        val neighbour =
            row.machines.firstOrNull { it !== machine && port in it.area } ?: return false
        val ownArea = machine.area
        val factory = neighbour.production.factory
        val ports =
            prototypeFluidPorts(factory, neighbour.direction, neighbour.mirror).filter {
                Io.OUTPUT in it.flow.io
            }
        val outputs = portAssignment.outputMaterials(neighbour)
        val matching =
            if (outputs == listOf(material)) ports
            else {
                val index = outputs.indexOf(material)
                if (index < 0) emptyList() else listOfNotNull(ports.getOrNull(index))
            }
        return matching.any { candidate ->
            val tile = neighbour.topLeft + candidate.tile
            tile in ownArea && tile.y == port.y && abs(tile.x - port.x) == 1
        }
    }

    /**
     * Places a fluid marker for [target] and returns the free tile its pipe lane starts on, or null
     * when no marker row fits. A sink marker deletes the fluid instead of supplying it.
     */
    private fun fluidMarker(
        material: Material,
        target: Coordinate,
        io: Io,
        edge: Direction = SOUTH,
    ): Coordinate? {
        // The connector sits just west of the sink, so the fluid only runs a short lane. A solid
        // import keeps a label at the far west and is trimmed after routing; a fluid route is not
        // straight, so its marker is placed near the machine from the start instead.
        val source = Coordinate(target.x - 1, target.y)
        // the connector tiles west of the source: a single infinity pipe or the input/label/output
        // triple that hides the fluid under the combinator (a chest cannot carry a fluid)
        val firstColumn = source.x - beltEnd.fluidMarkerWidth
        val columns = firstColumn..source.x
        // keep the connector's buried run clear of any other fluid near the machine, and off a
        // marker row a previous import already claimed; search outward from the port, so a north
        // port keeps its marker north and a south port keeps it south
        val rows =
            if (edge == NORTH) target.y downTo placer.bounds.y else target.y..placer.bounds.endY - 1
        val row =
            if (firstColumn < placer.bounds.x || source.x >= placer.bounds.endX) {
                null
            } else {
                rows.firstOrNull { row ->
                    row !in imports.markerRows &&
                        columns.all { placer.canPlacePipes(Coordinate(it, row), material) }
                }
            } ?: return null
        imports.markerRows += row
        // the cheat variant replaces the label with a single infinity pipe: a filter supplies the
        // fluid, while an unfiltered pipe deletes it, which is what a sink needs
        val end = Coordinate(source.x - 1, row)
        placer.placeFluidSource(beltEnd, end, material, io)
        imports.compactionWestBound = maxOf(imports.compactionWestBound, target.x)
        return Coordinate(source.x, row)
    }
}

private fun portEdge(machine: PlacedMachine, port: Coordinate) =
    when {
        port.y < machine.top -> NORTH
        port.y > machine.bottom -> SOUTH
        port.x < machine.left -> WEST
        else -> EAST
    }

/**
 * The side feed of a [Factory.chainedFluid] machine: its first row machine gets a source marker on
 * its west port and each following machine is fed through its neighbour's touching boxes. The band
 * search keeps such rows out of direct-feed bands, so the first machine starts at the west edge.
 */
private class ChainedFluidFeed(
    private val placer: LayoutPlacer,
    private val router: LayoutRouter,
    private val portAssignment: RowFluidLane,
    private val lanes: FluidLaneFeed,
    private val failures: MutableList<LayoutIssue>,
    private val marker: (Material, Coordinate, Io, Direction) -> Coordinate?,
) {
    private val fed = mutableSetOf<Coordinate>()

    fun fed(port: Coordinate) = port in fed

    fun feed(rows: List<Row>) {
        for (row in rows) {
            for (machine in row.machines) {
                if (!machine.production.factory.chainedFluid) continue
                for (material in portAssignment.inputMaterials(machine)) {
                    feedInput(row, machine, material)
                }
            }
        }
    }

    private fun feedInput(row: Row, machine: PlacedMachine, material: Material) {
        if (lanes.portFor(machine, material, Io.INPUT) != null) return
        val port = portAssignment.assignedPort(machine, material, Io.INPUT) ?: return
        if (chainedInput(row, machine, material, port)) {
            fed += port
            return
        }
        if (portEdge(machine, port) != WEST) return
        fed += port
        place(machine, material, port)
    }

    private fun place(machine: PlacedMachine, material: Material, port: Coordinate) {
        val source = marker(material, port, Io.INPUT, WEST)
        if (source == null) {
            failures +=
                machine.area.issue(
                    "${material.name} to ${machine.production.factory.identifier} " +
                        "(no fluid marker)",
                )
            return
        }
        placer.reserve(source, material)
        val segment = placer.fluidRoute(router, source, EAST, port, material)
        if (segment == null) {
            failures +=
                port.issue(
                    "${material.name} to ${machine.production.factory.identifier} (no pipe route)",
                )
            return
        }
        placer.placePath(material, listOf(source) + segment)
    }

    private fun chainedInput(
        row: Row,
        machine: PlacedMachine,
        material: Material,
        port: Coordinate,
    ): Boolean {
        val neighbour =
            row.machines.firstOrNull { it !== machine && port in it.area } ?: return false
        val production = neighbour.production
        if (!production.factory.chainedFluid) return false
        if (production.recipe.ingredients.keys.count { it.isFluid } != 1) return false
        if (material !in production.recipe.ingredients) return false
        val ports = prototypeFluidPorts(production.factory, neighbour.direction, neighbour.mirror)
        return ports.any { candidate ->
            val other = neighbour.topLeft + candidate.tile
            Io.INPUT in candidate.flow.io &&
                other in machine.area &&
                other.y == port.y &&
                abs(other.x - port.x) == 1
        }
    }
}
