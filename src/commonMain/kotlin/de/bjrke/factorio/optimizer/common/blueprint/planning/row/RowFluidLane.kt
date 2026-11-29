package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts

/**
 * One fluid lane a row needs on one edge: the machine ports of that flow, left to right. [io]
 * describes if the fluid is an input or an output. A fluid that is both an input and an output of
 * the same machine yields both a feed lane and a drain lane; the two lanes are joined after
 * placement.
 */
internal class RowFluid(
    val material: Material,
    val ports: List<Coordinate>,
    val io: Io,
)

/**
 * The fluid lane of one row: the shape that feeds (or drains) every machine of the row through a
 * port on one of the row's horizontal edges. The line runs on a row **beyond** the belts, so no
 * belt moves and no inserter is touched: the row between the belts and the machines is left alone,
 * and each port is reached by a **vertical** shaft that dives past the belts and the inserter row
 * and lands on the port tile just outside the machine.
 *
 * A port is assigned to the recipe's fluids in recipe order: the first fluid input takes the first
 * input port, the second the next one, and the same for the outputs. A flow with one material but
 * several ports uses the west port for an ingredient and the east port for a result, so an
 * ingredient and a result never share an edge (a machine cannot feed on its own result box) and a
 * turned neighbour's result box meets the east port across the seam. The side a lane runs on is
 * read from that assignment, not from a fixed "north feeds, south drains", so a machine whose ports
 * sit on the south edge is still served. A **side** port has no lane row: when the west port is the
 * only input port, the ingredient is reported as missing instead of fed — an accepted restriction,
 * not a second guess. A machine that takes several fluids on the same edge gets one lane per fluid,
 * stacked outward so every lane can dive to its own port.
 */
internal class RowFluidLane {

    /**
     * The fluid lanes [row] needs on [side], the leftmost port first. One lane per fluid and flow:
     * a fluid that is both an input and an output yields a feed lane and a drain lane.
     */
    fun fluids(row: Row, side: LineSide) =
        row.machines
            .asSequence()
            .flatMap { machine ->
                flowsOf(machine).mapNotNull { (material, io) ->
                    portFor(row, machine, material, side, io)?.let { port ->
                        RowFluid(material, listOf(port), io)
                    }
                }
            }
            .groupBy { it.material to it.io }
            .map { (key, lanes) ->
                RowFluid(key.first, lanes.flatMap { it.ports }.sortedBy { it.x }, key.second)
            }
            // a both-way port is one pipe: keep the feed lane instead of stacking a drain on it
            .distinctBy { it.material to it.ports }
            .sortedBy { it.ports.first().x }

    /**
     * The port tile of [machine] the lane of [side] carries [material] to (or from), in recipe
     * order, one per fluid. Null when the machine has no port of that flow on [side].
     */
    fun portFor(
        row: Row,
        machine: PlacedMachine,
        material: Material,
        side: LineSide,
        io: Io,
    ): Coordinate? {
        val port = assignedPort(row, machine, material, io)
        return port?.takeIf { sideOf(row, machine, it) == side }
    }

    /**
     * The row the lane runs on: two rows beyond the outermost belt the row already uses, so the row
     * between holds the shafts' lane-side ends. It is never between a belt and the machines. A
     * [depth] of n puts the lane 2n rows further out than the first lane of that side.
     *
     * A mixed input belt's merge and turn tiles stand one and two rows outside its lane, at the
     * row's edge, so the first lane of that side lands on the outermost mixed belt's turn row. The
     * U-turn feeder enters the turn tile from the north/south (see `sinksOf`), so the lane row
     * stays walkable and the link that crosses it cannot cut the feeder off.
     */
    fun laneRow(row: Row, side: LineSide, depth: Int = 0): Int {
        val depthDist = 2 + 2 * depth
        val belts = sequence {
            for (belt in row.belts) yield(belt.y)
            yield(row.factoryTop - 2)
            yield(row.factoryBottom + 2)
        }

        return when (side) {
            LineSide.NORTH -> belts.min() - depthDist
            LineSide.SOUTH -> belts.max() + depthDist
        }
    }

    /** The port [machine] takes (or gives) [material] through, whichever row edge it is on. */
    internal fun assignedPort(
        row: Row,
        machine: PlacedMachine,
        material: Material,
        io: Io,
    ): Coordinate? {
        val index =
            if (io == Io.OUTPUT) outputMaterials(machine).indexOf(material)
            else inputMaterials(machine).indexOf(material)
        return if (index < 0) null else portAt(row, machine, index, io)
    }

    private fun portAt(
        row: Row,
        machine: PlacedMachine,
        index: Int,
        io: Io,
    ): Coordinate? {
        val factory = machine.production.factory
        val ports =
            prototypeFluidPorts(factory, machine.direction, machine.mirror).filter {
                io in it.flow.io
            }
        // a recipe with one fluid of this flow lists every port of that flow; take the west port
        // for an ingredient and the east port for a result, so the two side ports stay on opposite
        // edges and the east result is the seam with the turned neighbour
        val materials = if (io == Io.INPUT) inputMaterials(machine) else outputMaterials(machine)
        val preferred = if (io == Io.INPUT) Direction.WEST else Direction.EAST
        val port =
            if (materials.size == 1 && ports.size > 1) {
                ports.firstOrNull { blueprintMachineEdge(factory, it) == preferred }
                    ?: ports.getOrNull(index)
            } else {
                ports.getOrNull(index)
            }
        return port?.let { Coordinate(machine.left + it.tile.x, row.factoryTop + it.tile.y) }
    }

    /** The fluid flows of [machine], as (material, sink) pairs in recipe order. */
    private fun flowsOf(machine: PlacedMachine): List<Pair<Material, Io>> =
        inputMaterials(machine).map { it to Io.INPUT } +
            outputMaterials(machine).map { it to Io.OUTPUT }

    /** The fluid inputs of [machine]'s recipe, in recipe order. */
    internal fun inputMaterials(machine: PlacedMachine): List<Material> =
        machine.production.recipe.ingredients.keys.filter { it.isFluid }

    /** The fluid outputs of [machine]'s recipe, in recipe order. */
    internal fun outputMaterials(machine: PlacedMachine): List<Material> =
        machine.production.recipe.result.keys.filter { it.isFluid }

    /** The horizontal edge [tile] sits on for [machine], or null when it is a side edge. */
    private fun sideOf(row: Row, machine: PlacedMachine, tile: Coordinate): LineSide? {
        val factory = machine.production.factory
        val ports = prototypeFluidPorts(factory, machine.direction, machine.mirror)
        val relative = Coordinate(tile.x - machine.left, tile.y - row.factoryTop)
        val port = ports.firstOrNull { it.tile == relative } ?: return null
        return when (blueprintMachineEdge(factory, port)) {
            Direction.NORTH -> LineSide.NORTH
            Direction.SOUTH -> LineSide.SOUTH
            else -> null
        }
    }
}
