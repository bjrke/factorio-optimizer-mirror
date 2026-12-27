package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeInserter
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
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

/**
 * Builds the input, product and third-lane inserters of every machine in a row. The fluid-port
 * columns and the two inserter ends are separate steps, so a machine edge can be read without
 * following the whole placement in one method. Every inserter stands on the row the row shape
 * solved for it, which is the machine edge for a machine on the band top and the band's outer
 * machine row for a machine the band slides down.
 */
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
     * A fluid pipe sits on the machine edge just outside its port tile; keep those tiles free of
     * inserters so the fluid can actually connect. A recipe that uses no fluid keeps the original
     * inserter spread, ports and all. The columns are relative to the machine, so the row is not
     * needed: every copy of a row keeps the same ones.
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

    /**
     * Places the inserters of every belt on [side]. The row shape decides their row and whether
     * they are long: a machine on the band top reaches both lane pairs from the row edge, a machine
     * the band slid down reaches the near lane from the band's outer machine row instead. Belts
     * whose inserters stand on the same row share that row's columns and interleave there.
     */
    private fun placeBeltInserters(
        row: Row,
        machine: PlacedMachine,
        side: LineSide,
        ports: PortColumns,
    ) {
        // A mixed band's far belt may carry only another machine's materials, and this machine need
        // not reach it: the belt only gets the inserters of the machines that actually use it.
        val belts = row.belts.filter { it.side == side && uses(machine, it) }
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
            // Inserters take precedence over poles: fill columns 1 until width first and keep
            // column
            // 0 as the spare, so the edge only gives up an inserter when it is truly full. The edge
            // is the machine's own width, so each machine of a mixed-size band gets its share.
            val freeColumns = (1 until machine.size.width).plus(0).minus(blocked)
            placeEdgeInserters(machine, side, edgeBeltsAndReaches, freeColumns)
        }
    }

    /**
     * Whether [machine] uses one of [belt]'s materials: it takes one of them on an input belt or
     * makes one of them on an output belt. A belt with no such material is none of its business, so
     * it neither needs a reach nor an inserter column.
     */
    private fun uses(machine: PlacedMachine, belt: RowBelt): Boolean {
        val recipe = machine.production.recipe
        val materials =
            when (belt.io) {
                Io.INPUT -> recipe.ingredients.keys
                Io.OUTPUT -> recipe.result.keys
            }
        return belt.materials.any { it in materials }
    }

    /** The row a fluid pipe of [machine] sits on, on [side]. */
    private fun portRow(machine: PlacedMachine, side: LineSide) =
        when (side) {
            LineSide.NORTH -> machine.top - 1
            LineSide.SOUTH -> machine.bottom + 1
        }

    /**
     * Spreads the inserters of the [edge] belts standing on one row over [freeColumns]: a lane
     * whose rate needs more than one inserter gets several, and the two lanes interleave.
     */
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
            val (filters, spoilResult) = filterSettings(production, belt, materials)
            val coordinate = Coordinate(machine.left + column, reach.y)
            placer.placeInserter(
                coordinate,
                ioDirection,
                materials,
                reach.long,
                filters = filters,
                spoilResult = spoilResult,
            )
        }
    }

    /** The wire filters and the extra already-spoiled input material for one inserter. */
    private fun filterSettings(
        production: FactoryProduction,
        belt: RowBelt,
        materials: Set<Material>,
    ): Pair<Set<Material>, Material?> {
        if (production.factory == Factory.SPOILING) {
            val result = production.recipe.result.keys.single()
            val filters =
                if (belt.io == Io.INPUT) {
                    setOf(production.recipe.ingredients.keys.single(), result)
                } else {
                    setOf(result)
                }
            return filters to result.takeIf { belt.io == Io.INPUT }
        }
        val filters =
            if (belt.io == Io.OUTPUT && production.recipe.result.keys.count { !it.isFluid } > 1) {
                materials
            } else {
                emptySet()
            }
        return filters to null
    }

    /** How many inserters one machine needs for the [used] materials on its lane. */
    fun insertersFor(
        production: FactoryProduction,
        io: Io,
        used: List<Pair<Material, Double>>,
    ) =
        placer.logistics.beltInserterCount(
            when (io) {
                Io.INPUT -> used.sumOf { (_, amount) -> production.inputPerMachine(amount) }
                Io.OUTPUT -> used.sumOf { (material, _) -> production.outputPerMachine(material) }
            },
        )
}

/**
 * A list of inserters per machine edge: one entry per inserter, `true` for a long one (the far
 * lane). [width] is how many columns the edge leaves free for inserters. The two lanes are
 * interleaved; when they do not fit, the counts are scaled down fairly.
 */
internal fun <T> inserterPattern(amounts: List<Pair<T, Number>>, width: Int) = sequence {
    if (width <= 0) return@sequence
    val sum = amounts.sumOf { (_, amount) ->
        val v = amount.toDouble()
        if (v > 0) v else 0.0
    }
    if (sum <= 0) return@sequence
    val ratio = (width / sum).coerceAtMost(1.0)

    val queue =
        amounts.mapNotNullTo(ArrayDeque()) { (k, v) ->
            val v = v.toDouble()
            if (v > 0) k to v * ratio else null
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
    .take(width)

/**
 * The fluid-port columns of one machine: [PortColumns.top] keeps the ports on the north edge free,
 * [PortColumns.bottom] those on the south edge. Only the ports the recipe's fluid counts use are
 * reserved: the chemical plant's unused top corner stays available for a long inserter. The ports
 * come from the same [prototypeFluidPorts] table the fluid feed reads, so the two stages cannot
 * drift apart; a side port is routed and does not take an inserter column here.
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
