package de.bjrke.factorio.optimizer.common.blueprint.planning.plan

import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FluidPort
import de.bjrke.factorio.optimizer.common.game.prototype.PortFlow
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.factorio.optimizer.common.model.FactoryProduction

/**
 * The direction the blueprint places [factory] in: [Factory.placedDirection], except that every
 * second electromagnetic plant is turned 180° so its side result boxes meet its neighbour's. The
 * row feeds machines from the north (or south) lanes and drains them onto the belt below, so a
 * machine is turned until its fluid inputs face a lane side and its results the other — the
 * cryogenic plant, foundry and oil refinery take fluid on the south edge and give it on the north
 * edge, the electromagnetic plant takes it north/south and gives it on the side edges, and the
 * other machines already fit.
 */
fun blueprintMachineDirection(factory: Factory, alternate: Boolean = false) =
    if (alternate && factory == Factory.ELECTROMAGNETIC_PLANT) factory.placedDirection.opposite()
    else factory.placedDirection

/** Whether a row places [factory] mirrored at an alternate slot. */
fun blueprintMachineMirror(factory: Factory, alternate: Boolean) =
    alternate && factory == Factory.ELECTROMAGNETIC_PLANT

/** Whether [this] production's recipe takes or gives a fluid. */
internal fun FactoryProduction.usesFluid() =
    recipe.ingredients.keys.any(Material::isFluid) || recipe.result.keys.any(Material::isFluid)

/**
 * The side of a machine that [port] sits on, as a [Direction], read from [Factory.size] rather than
 * hand-listed: a port is a tile just outside the machine, so its coordinate names the edge it is
 * next to (`x == -1` west, `x == width` east, `y == -1` north, `y == height` south).
 */
fun blueprintMachineEdge(factory: Factory, port: FluidPort): Direction {
    val (width, height) = factory.size
    val (x, y) = port.tile
    return when (x) {
        -1 -> Direction.WEST
        width -> Direction.EAST
        else ->
            when (y) {
                -1 -> Direction.NORTH
                height -> Direction.SOUTH
                else -> error("${factory.identifier} has no port at ${port.tile}")
            }
    }
}

/**
 * The flow [port] carries on [edge], read from the prototype table. [edge] must be the side the
 * port's tile sits on; an edge the port does not touch keeps [PortFlow.BOTH], which is only the
 * total fallback for a caller that passes a wrong side.
 */
fun blueprintMachineEdgeFlow(factory: Factory, port: FluidPort, edge: Direction): PortFlow {
    val (x, y) = port.tile
    val (width, height) = factory.size
    val onEdge =
        when (edge) {
            Direction.NORTH -> y == -1
            Direction.SOUTH -> y == height
            Direction.WEST -> x == -1
            Direction.EAST -> x == width
        }
    return if (onEdge) port.flow else PortFlow.BOTH
}

/**
 * The port a fluid enters [factory] through, if any: the first input port in [prototypeFluidPorts].
 * A machine may list more than one such pipe (the chemical plant's two top corners, the foundry's
 * two top pipes), but a row feeds it through one — the table order is the recipe's fluid order. A
 * further fluid moves on to the next port.
 */
fun blueprintMachineInputPort(
    factory: Factory,
    direction: Direction = blueprintMachineDirection(factory),
    mirror: Boolean = false,
) = prototypeFluidPorts(factory, direction, mirror).firstOrNull { isInputPort(factory, it) }

/**
 * The port a fluid leaves [factory] through, if any: the first output port in
 * [prototypeFluidPorts], which is the recipe's first fluid result.
 */
fun blueprintMachineOutputPort(
    factory: Factory,
    direction: Direction = blueprintMachineDirection(factory),
    mirror: Boolean = false,
) = prototypeFluidPorts(factory, direction, mirror).firstOrNull { isOutputPort(factory, it) }

/** Whether [port] is an input in [prototypeFluidPorts], by [blueprintMachineEdgeFlow]. */
internal fun isInputPort(factory: Factory, port: FluidPort) =
    blueprintMachineEdgeFlow(factory, port, blueprintMachineEdge(factory, port)) != PortFlow.OUTPUT

/** Whether [port] is an output in [prototypeFluidPorts], by [blueprintMachineEdgeFlow]. */
internal fun isOutputPort(factory: Factory, port: FluidPort) =
    blueprintMachineEdgeFlow(factory, port, blueprintMachineEdge(factory, port)) != PortFlow.INPUT
