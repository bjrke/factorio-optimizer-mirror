package de.bjrke.factorio.optimizer.common.game.prototype

import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io

/** Which way a machine's fluid port flows: it only takes fluid, only gives it, or does both. */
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
 * The machine's pipe connections, already in the orientation `blueprintMachineDirection` places it
 * in, so callers use the tiles as they are (the blueprint still turns the machine entity itself).
 *
 * The list order is load-bearing: the inputs come first, in the order the recipe's fluid
 * ingredients take them, then the outputs in the order of its fluid results. Machines whose
 * prototype facing differs from the blueprint facing therefore list a hand-checked order instead of
 * a rotated, coordinate-sorted one.
 *
 * The `data.raw` dump in `resources/prototypes` drops `pipe_connections` and `fluid_boxes` (see
 * `sanitizePrototypeDump`), so the curated table is the source of truth; it is verified against the
 * Wube prototype definitions, not the dump. The optimizer reads only [fluidPortsFit], so the
 * machine choice follows an edit here without a second table.
 */
fun prototypeFluidPorts(factory: Factory): List<FluidPort> =
    when (factory) {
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
        // the oil refinery's prototype takes on the bottom edge and gives on the top edge; after
        // the 180° turn it takes on the north edge and gives on the south edge
        Factory.OIL_REFINERY ->
            listOf(
                FluidPort(3, -1, PortFlow.INPUT),
                FluidPort(1, -1, PortFlow.INPUT),
                FluidPort(4, 5, PortFlow.OUTPUT),
                FluidPort(2, 5, PortFlow.OUTPUT),
                FluidPort(0, 5, PortFlow.OUTPUT),
            )
        // the foundry's prototype takes on the bottom edge and gives on the top edge; after the
        // 180° turn it takes on the north edge and gives on the south edge
        Factory.FOUNDRY ->
            listOf(
                FluidPort(3, -1, PortFlow.INPUT),
                FluidPort(1, -1, PortFlow.INPUT),
                FluidPort(1, 5, PortFlow.OUTPUT),
                FluidPort(3, 5, PortFlow.OUTPUT),
            )
        // the cryogenic plant's prototype takes on the bottom edge and gives on the top edge;
        // after the 180° turn it takes on the north edge and gives on the south edge
        Factory.CRYOGENIC_PLANT ->
            listOf(
                FluidPort(2, -1, PortFlow.INPUT),
                FluidPort(0, -1, PortFlow.INPUT),
                FluidPort(4, -1, PortFlow.INPUT),
                FluidPort(0, 5, PortFlow.OUTPUT),
                FluidPort(2, 5, PortFlow.OUTPUT),
                FluidPort(4, 5, PortFlow.OUTPUT),
            )
        // the electromagnetic plant's input boxes sit west/east and its output boxes north/south;
        // after the 90° clockwise turn one input faces north and the other south, and both
        // outputs sit on the side edges
        Factory.ELECTROMAGNETIC_PLANT ->
            listOf(
                FluidPort(1, -1, PortFlow.INPUT),
                FluidPort(2, 4, PortFlow.INPUT),
                FluidPort(-1, 2, PortFlow.OUTPUT),
                FluidPort(4, 1, PortFlow.OUTPUT),
            )

        else -> emptyList()
    }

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
