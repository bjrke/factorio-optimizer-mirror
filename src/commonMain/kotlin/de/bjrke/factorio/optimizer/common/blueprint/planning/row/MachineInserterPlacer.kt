package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeInserter
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.usesFluid
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.PortFlow
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.factorio.optimizer.common.util.snapToWhole
import kotlin.math.abs

/**
 * Builds the input, product and third-lane inserters of every machine in a row. The fluid-port
 * columns and the two inserter ends are separate steps, so a machine edge can be read without
 * following the whole placement in one method. Every inserter stays on the machine edge, outside
 * the lane rows, so the row plan only needs the machine boxes to size the board.
 */
internal class MachineInserterPlacer(private val placer: LayoutPlacer) {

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
     * A short inserter reaches the near lane one tile up, a long one the far lane two tiles up; a
     * lane whose rate needs more than one inserter gets several, spread over the edge.
     */
    private fun placeBeltInserters(
        row: Row,
        machine: PlacedMachine,
        side: LineSide,
        ports: PortColumns,
    ) {
        val production = machine.production
        val ingredients = production.recipe.ingredients
        val results = production.recipe.result
        val sideDirection =
            when (side) {
                LineSide.NORTH -> NORTH
                LineSide.SOUTH -> SOUTH
            }

        // Inserters take precedence over poles: fill columns 1 until width first and keep column 0
        // as the spare, so the edge only gives up an inserter when it is truly full. A fluid port
        // may claim one of the preferred columns; the pattern is sized to the columns that remain.
        val freeColumns = (1 until row.width).plus(0).minus(ports.getSide(side))

        val inserterRow = row.inserterRow(side)

        // A mixed belt may carry two inputs this machine uses; the inserter count is sized by
        // their combined flow, and the inserter is labelled with the material it mostly moves.
        val usedByBelt =
            row.belts
                .filter { it.side == side }
                .associateWith { belt ->
                    val recipesMaterials =
                        when (belt.io) {
                            Io.INPUT -> ingredients
                            Io.OUTPUT -> results
                        }
                    belt.materials.mapNotNull { material ->
                        recipesMaterials[material]?.let { material to it }
                    }
                }
        val amounts = usedByBelt.mapValues { (belt, used) ->
            snapToWhole(insertersFor(production, belt.io, used.sumOf { it.second }))
        }
        val materialByBelt = usedByBelt.mapValues { (belt, used) ->
            used.maxByOrNull { it.second }?.first ?: belt.material
        }

        val pattern = inserterPattern(amounts, freeColumns.size)

        freeColumns.asSequence().zip(pattern).forEach { (column, belt) ->
            val long = abs(inserterRow - belt.y) > 1
            val coordinate = Coordinate(machine.left + column, inserterRow)
            val ioDirection =
                when (belt.io) {
                    Io.OUTPUT -> sideDirection.opposite()
                    Io.INPUT -> sideDirection
                }

            placer.placeInserter(
                coordinate,
                ioDirection,
                materialByBelt.getValue(belt),
                long,
            )
        }
    }

    /** How many inserters one machine needs to pull [items] out of its lane. */
    fun insertersFor(production: FactoryProduction, io: Io, items: Double) =
        placer.logistics.beltInserterCount(
            when (io) {
                Io.INPUT -> production.inputPerMachine(items)
                Io.OUTPUT -> production.outputPerMachine(items)
            },
        )
}

/**
 * A list of inserters per machine edge: one entry per inserter, `true` for a long one (the far
 * lane). [width] is how many columns the edge leaves free for inserters. The two lanes are
 * interleaved; when they do not fit, the counts are scaled down fairly.
 */
internal fun <T> inserterPattern(amounts: Map<T, Number>, width: Int) = sequence {
    if (width <= 0) return@sequence
    val sum =
        amounts.values.sumOf {
            val v = it.toDouble()
            if (v > 0) v else 0.0
        }
    if (sum <= 0) return@sequence
    val ratio = (width / sum).coerceAtMost(1.0)

    val queue =
        amounts.entries.mapNotNullTo(ArrayDeque()) { (k, v) ->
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
