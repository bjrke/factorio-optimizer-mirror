package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeInserter
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineBody
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.usesFluid
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.PortFlow
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.factorio.optimizer.common.util.snapToWhole

/** Places a row's machine inserters on the rows the row shape solved for them. */
internal class MachineInserterPlacer(
    private val placer: LayoutPlacer,
    private val failures: MutableList<LayoutIssue>,
) {

    fun place(row: Row) {
        for (machine in row.machines) placeMachine(row, machine)
    }

    private fun placeMachine(row: Row, machine: PlacedMachine) {
        val ports = portColumns(machine)
        placeBeltInserters(row, machine, LineSide.NORTH, ports)
        placeBeltInserters(row, machine, LineSide.SOUTH, ports)
    }

    /**
     * A fluid pipe sits on the machine edge just outside its port tile, so these columns stay free
     * of inserters. They are relative to the machine, so every copy of a row keeps the same ones.
     */
    private fun portColumns(machine: PlacedMachine): PortColumns {
        val production = machine.production
        if (!production.usesFluid()) return PortColumns(emptySet(), emptySet())
        val recipe = production.recipe
        return inserterPortColumns(
            production.factory,
            recipe.ingredients.keys.count { it.isFluid },
            recipe.result.keys.count { it.isFluid },
            machine.direction,
            machine.mirror,
        )
    }

    private fun placeBeltInserters(
        row: Row,
        machine: PlacedMachine,
        side: LineSide,
        ports: PortColumns,
    ) {
        // A mixed band's far belt may carry only another machine's materials, and this machine need
        // not reach it: the belt only gets the inserters of the machines that actually use it.
        val belts = row.belts.filter { it.side == side && machineUsesBelt(machine, it) }
        if (belts.isEmpty()) return
        val band = RowBand(row.factoryTop, row.factoryBottom)
        fun reachSlot(belt: RowBelt) =
            when (
                val reachSlot = reachSlot(machine.top, machine.size.height, band, side, belt.slot)
            ) {
                null -> {
                    failures +=
                        machine.area.issue(
                            "machine at ${machine.topLeft} is ${machine.size.height} rows tall and " +
                                "cannot reach its ${belt.slot} $side belt",
                        )
                    null
                }
                else -> belt to reachSlot
            }

        val reaches = belts.mapNotNull { reachSlot(it) }.groupBy { (_, slot) -> slot.y }
        for ((inserterRow, edgeBeltsAndReaches) in reaches) {
            val blocked =
                if (inserterRow == portRow(machine, side)) ports.getSide(side) else emptySet()
            // Inserters take precedence over poles: fill columns 1 until width first, keeping
            // column 0 as the spare so the edge gives one up only when truly full.
            val freeColumns = (1 until machine.size.width).plus(0).minus(blocked)
            placeEdgeInserters(machine, side, edgeBeltsAndReaches, freeColumns)
        }
    }

    private fun machineUsesBelt(machine: PlacedMachine, belt: RowBelt): Boolean {
        val recipe = machine.production.recipe
        val materials =
            when (belt.io) {
                Io.INPUT -> recipe.ingredients.keys
                Io.OUTPUT -> recipe.result.keys
            }
        return belt.materials.any { it in materials }
    }

    private fun portRow(machine: PlacedMachine, side: LineSide) =
        when (side) {
            LineSide.NORTH -> machine.top - 1
            LineSide.SOUTH -> machine.bottom + 1
        }

    private fun placeEdgeInserters(
        machine: PlacedMachine,
        side: LineSide,
        belts: List<Pair<RowBelt, SlotReach>>,
        freeColumns: List<Int>,
    ) {
        val production = machine.production
        val ingredients = production.recipe.ingredients
        val results = production.recipe.result
        val sideDirection =
            when (side) {
                LineSide.NORTH -> NORTH
                LineSide.SOUTH -> SOUTH
            }

        // A mixed belt may carry two inputs this machine uses; the inserter count is sized by their
        // combined flow, and every inserter on the belt carries all the belt materials this machine
        // moves there.
        fun usedBy(belt: RowBelt): List<Pair<Material, Double>> {
            val recipesMaterials =
                when (belt.io) {
                    Io.INPUT -> ingredients
                    Io.OUTPUT -> results
                }
            return belt.materials.mapNotNull { material ->
                recipesMaterials[material]?.let { material to it }
            }
        }
        val usedByBelt = belts.map { it to usedBy(it.first) }
        val amounts = usedByBelt.map { (beltAndSlotReach, used) ->
            val (belt) = beltAndSlotReach
            beltAndSlotReach to snapToWhole(insertersFor(production, belt.io, used))
        }

        val pattern = inserterPattern(amounts, freeColumns.size)

        freeColumns.asSequence().zip(pattern).forEach { (column, beltAndSlotReach) ->
            val (belt, reach) = beltAndSlotReach
            val ioDirection =
                when (belt.io) {
                    Io.OUTPUT -> sideDirection.opposite()
                    Io.INPUT -> sideDirection
                }

            val materials = usedBy(belt).map { it.first }.ifEmpty { listOf(belt.material) }.toSet()
            val filter = production.machineBody().beltInserterFilter(production, belt.io, materials)
            val coordinate = Coordinate(machine.left + column, reach.y)
            placer.placeInserter(
                coordinate,
                ioDirection,
                materials,
                reach.long,
                filters = filter.filters,
                spoilResult = filter.spoilResult,
            )
        }
    }

    fun insertersFor(
        production: FactoryProduction,
        io: Io,
        materialRates: List<Pair<Material, Double>>,
    ) =
        placer.logistics.beltInserterCount(
            when (io) {
                Io.INPUT ->
                    materialRates.sumOf { (_, amount) -> production.inputPerMachine(amount) }
                Io.OUTPUT ->
                    materialRates.sumOf { (material, _) -> production.outputPerMachine(material) }
            },
        )
}

/**
 * Interleaves the lanes' [inserterCounts] over [columnCount] columns, scaling them down fairly when
 * they do not fit. Callers pass counts already snapped by `snapToWhole`, so floating-point noise
 * does not add an inserter.
 */
internal fun <T> inserterPattern(inserterCounts: List<Pair<T, Double>>, columnCount: Int) =
    sequence {
        if (columnCount <= 0) return@sequence
        val sum = inserterCounts.sumOf { (_, count) -> if (count > 0) count else 0.0 }
        if (sum <= 0) return@sequence
        val ratio = (columnCount / sum).coerceAtMost(1.0)

        val queue =
            inserterCounts.mapNotNullTo(ArrayDeque()) { (key, count) ->
                if (count > 0) key to count * ratio else null
            }
        queue.sortByDescending { (_, v) -> v }

        while (true) {
            val (k, v) = queue.removeFirstOrNull() ?: return@sequence
            when {
                v > 1 -> {
                    yield(k)
                    queue += k to v - 1
                }
                v > 0 -> {
                    yield(k)
                }
            }
        }
    }
    .take(columnCount)

/**
 * The fluid-port columns of one machine: [PortColumns.top] keeps the ports on the north edge free,
 * [PortColumns.bottom] those on the south edge. Only the ports the recipe's fluid counts use are
 * reserved: the chemical plant's unused top corner stays available for a long inserter, so a port
 * never costs an input inserter. The inserter pattern spreads over the remaining free columns and
 * falls back to the machine's last column. The ports come from the same [prototypeFluidPorts] table
 * the fluid feed reads, so the two stages cannot drift apart; a side port is routed and does not
 * take an inserter column here.
 */
internal fun inserterPortColumns(
    factory: Factory,
    inputFluids: Int,
    outputFluids: Int,
    direction: Direction? = null,
    mirror: Boolean = false,
): PortColumns {
    val horizontal =
        prototypeFluidPorts(factory, direction, mirror).filter {
            blueprintMachineEdge(factory, it) in listOf(NORTH, SOUTH)
        }
    // the recipe assigns its fluids to the horizontal ports in table order, one port per fluid
    val used =
        horizontal.filter { it.flow != PortFlow.OUTPUT }.take(inputFluids) +
            horizontal.filter { it.flow != PortFlow.INPUT }.take(outputFluids)
    fun columns(edge: Direction) =
        used
            .filter { blueprintMachineEdge(factory, it) == edge }
            .mapTo(mutableSetOf()) {
                it.tile.x
            }
    return PortColumns(columns(NORTH), columns(SOUTH))
}

/** The inserter columns to keep free of a machine: the top feed and the bottom drain ports. */
internal data class PortColumns(val top: Set<Int>, val bottom: Set<Int>) {
    fun getSide(side: LineSide) =
        when (side) {
            LineSide.NORTH -> top
            LineSide.SOUTH -> bottom
        }
}
