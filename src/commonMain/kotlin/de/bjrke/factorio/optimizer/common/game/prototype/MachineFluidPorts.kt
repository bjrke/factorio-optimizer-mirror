package de.bjrke.factorio.optimizer.common.game.prototype

import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Dimension
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io

enum class PortFlow(val io: Set<Io>) {
    INPUT(setOf(Io.INPUT)),
    OUTPUT(setOf(Io.OUTPUT)),
    BOTH(setOf(Io.INPUT, Io.OUTPUT)),
}

/**
 * A fluid connection of a machine: the tile just outside it (relative to the machine's top-left
 * tile) where a pipe has to sit, and which way it flows.
 */
data class FluidPort(val tile: Coordinate, val flow: PortFlow) {
    /**
     * Shorthand for a port at tile (`x`, `y`), so the table below reads as a list of coordinates.
     */
    constructor(x: Int, y: Int, flow: PortFlow) : this(Coordinate(x, y), flow)
}

/**
 * The machine's pipe connections, turned to [direction] and mirrored when the blueprint mirrors it.
 * The entries are curated in the prototype's north-facing orientation; [Factory.size] is only the
 * pivot that turns and reflects their coordinates. [direction] defaults to the facing a row gives
 * the machine ([Factory.placedDirection]). A quarter turn moves a port by tile index around that
 * pivot, so it assumes a square footprint. A non-square port machine (the boiler and the heat
 * exchanger) is therefore only placed north or south, where the 180° turn is valid;
 * `BlueprintMachinePortTest` pins that.
 *
 * [mirror] flips east and west (a mirror across the machine's north-south axis). A blueprint stores
 * a mirrored entity at the facing its unmirrored twin was reflected into too — the electromagnetic
 * plant's alternate slot is `Direction.WEST`, the reflection of its base `Direction.EAST` — so the
 * ports are turned to that reflected facing and then reflected. This applies the mirror to every
 * machine instead of only reversing the placed table's x.
 *
 * The list order is load-bearing: the inputs come first, in the order the recipe's fluid
 * ingredients take them, then the outputs in the order of its fluid results. A turn keeps that
 * order.
 *
 * The `data.raw` dump in `resources/prototypes` drops `pipe_connections` and `fluid_boxes` (see
 * `sanitizePrototypeDump`), so the curated table is the source of truth; it is verified against the
 * Wube prototype definitions, not the dump. The optimizer reads only [fluidPortsFit], so the
 * machine choice follows an edit here without a second table.
 *
 * Never coordinate-sort the table and never infer an input from an edge: a wrong box shows up as
 * one fluid that never arrives while the other works. A port is never fed by a second fluid and
 * never costs an input inserter, and an ingredient whose assigned port is a side edge is reported
 * instead of rerouted. The turn and reflection move a port by tile index around the footprint
 * pivot, so every machine with a port table must stay square; non-square port machines are placed
 * north/south only (`BlueprintMachinePortTest` pins that).
 */
fun prototypeFluidPorts(
    factory: Factory,
    direction: Direction? = null,
    mirror: Boolean = false,
): List<FluidPort> {
    val size = factory.size
    val target = direction ?: factory.placedDirection
    // a mirrored entity is the reflection of a machine at the reflected facing
    val facing = if (mirror) target.reflectedEastWest() else target
    return prototypePortTable(factory).map {
        val tile = it.tile.turned(size, facing.ordinal)
        FluidPort(if (mirror) tile.reflectedEastWest(size) else tile, it.flow)
    }
}

/** The curated table, in the prototype's north-facing orientation. */
private fun prototypePortTable(factory: Factory): List<FluidPort> =
    when (factory) {
        // the boiler and heat exchanger take water through their west/east boxes and pass it on to
        // a touching neighbour; the first machine of a row is fed from the west. Their steam leaves
        // on the north edge in the prototype and on the south edge in the placed row.
        Factory.BOILER,
        Factory.HEAT_EXCHANGER ->
            listOf(
                FluidPort(-1, 1, PortFlow.INPUT),
                FluidPort(3, 1, PortFlow.INPUT),
                FluidPort(1, -1, PortFlow.OUTPUT),
            )
        Factory.ASSEMBLING_MACHINE_2,
        Factory.ASSEMBLING_MACHINE_3 ->
            listOf(FluidPort(1, -1, PortFlow.INPUT), FluidPort(1, 3, PortFlow.OUTPUT))
        // the chemical plant and the biochamber have both fluids on the top corners and both
        // outputs on the bottom corners
        Factory.CHEMICAL_PLANT,
        Factory.BIOCHAMBER ->
            listOf(
                FluidPort(0, -1, PortFlow.INPUT),
                FluidPort(2, -1, PortFlow.INPUT),
                FluidPort(0, 3, PortFlow.OUTPUT),
                FluidPort(2, 3, PortFlow.OUTPUT),
            )
        // the oil refinery takes on the south edge and gives on the north edge in its prototype;
        // the row turns it 180°, so it takes on the north edge and gives on the south edge
        Factory.OIL_REFINERY ->
            listOf(
                FluidPort(1, 5, PortFlow.INPUT),
                FluidPort(3, 5, PortFlow.INPUT),
                FluidPort(0, -1, PortFlow.OUTPUT),
                FluidPort(2, -1, PortFlow.OUTPUT),
                FluidPort(4, -1, PortFlow.OUTPUT),
            )
        // the foundry takes on the south edge and gives on the north edge in its prototype; the row
        // turns it 180°, so it takes on the north edge and gives on the south edge
        Factory.FOUNDRY ->
            listOf(
                FluidPort(1, 5, PortFlow.INPUT),
                FluidPort(3, 5, PortFlow.INPUT),
                FluidPort(3, -1, PortFlow.OUTPUT),
                FluidPort(1, -1, PortFlow.OUTPUT),
            )
        // the cryogenic plant takes on the south edge and gives on the north edge in its prototype;
        // the row turns it 180°, so it takes on the north edge and gives on the south edge
        Factory.CRYOGENIC_PLANT ->
            listOf(
                FluidPort(2, 5, PortFlow.INPUT),
                FluidPort(4, 5, PortFlow.INPUT),
                FluidPort(0, 5, PortFlow.INPUT),
                FluidPort(4, -1, PortFlow.OUTPUT),
                FluidPort(2, -1, PortFlow.OUTPUT),
                FluidPort(0, -1, PortFlow.OUTPUT),
            )
        // the electromagnetic plant's input boxes sit west/east and its output boxes north/south;
        // the row turns it 90° clockwise, which moves one input north and the other south and
        // leaves both outputs on the side edges
        Factory.ELECTROMAGNETIC_PLANT ->
            listOf(
                FluidPort(-1, 2, PortFlow.INPUT),
                FluidPort(4, 1, PortFlow.INPUT),
                FluidPort(2, 4, PortFlow.OUTPUT),
                FluidPort(1, -1, PortFlow.OUTPUT),
            )
        else -> emptyList()
    }

/** The facing whose horizontal mirror is this one: east and west swap, north and south stay. */
private fun Direction.reflectedEastWest() =
    when (this) {
        Direction.EAST -> Direction.WEST
        Direction.WEST -> Direction.EAST
        Direction.NORTH,
        Direction.SOUTH -> this
    }

/**
 * The tile after turning it clockwise by [quarterTurns] quarter turns. A port sits just outside the
 * footprint, so the same turn moves it around the machine (a north port becomes an east one).
 */
private fun Coordinate.turned(size: Dimension, quarterTurns: Int) =
    when (quarterTurns) {
        0 -> this
        1 -> Coordinate(size.height - 1 - y, x)
        2 -> Coordinate(size.width - 1 - x, size.height - 1 - y)
        else -> Coordinate(y, size.width - 1 - x)
    }

private fun Coordinate.reflectedEastWest(size: Dimension) = Coordinate(size.width - 1 - x, y)

/**
 * Whether [factory]'s lane table can reach [inputs] fluid ingredients and [outputs] fluid results,
 * both read from the recipe. A machine without a table has no lane to place: a source row (the
 * offshore pump, a pumpjack, a mining drill) pipes its own product out, and a machine the table
 * omits is reported by the layout instead. The counts come from [prototypeFluidPorts], so an edit
 * of the table changes the answer. A port that carries both flows counts in both.
 */
internal fun fluidPortsFit(factory: Factory, inputs: Int, outputs: Int): Boolean {
    val ports = prototypeFluidPorts(factory)
    if (ports.isEmpty()) return true
    return ports.count { Io.INPUT in it.flow.io } >= inputs &&
        ports.count { Io.OUTPUT in it.flow.io } >= outputs
}
