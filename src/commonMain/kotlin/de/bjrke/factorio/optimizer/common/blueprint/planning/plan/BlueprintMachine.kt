package de.bjrke.factorio.optimizer.common.blueprint.planning.plan

import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FluidPort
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
