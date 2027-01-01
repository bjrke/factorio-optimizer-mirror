package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import kotlin.math.abs

/** The machine facts direct fluid-port matching reads: footprint, facing and recipe fluids. */
internal data class FluidPortMachine(
    val area: Area,
    val factory: Factory,
    val direction: Direction,
    val mirror: Boolean,
    val fluidInputs: List<Material>,
    val fluidOutputs: List<Material>,
)

/**
 * Whether [port] on [machine] touches a port of [neighbor] that carries [material] in the same [io]
 * flow. A matching port connects directly across the shared edge, so neither a pipe nor a chained
 * side feed is needed; a chained input requires both machines to be chained and the neighbor to
 * pass exactly this fluid through its sole fluid ingredient.
 */
internal fun connectsToNeighborPort(
    machine: FluidPortMachine,
    port: Coordinate,
    material: Material,
    io: Io,
    neighbor: FluidPortMachine,
): Boolean {
    val isChainedInput = io == Io.INPUT
    val neighborChainsFluid =
        neighbor.factory.chainedFluid && neighbor.fluidInputs == listOf(material)
    if (isChainedInput && (!machine.factory.chainedFluid || !neighborChainsFluid)) return false
    val neighborMaterials = if (io == Io.INPUT) neighbor.fluidInputs else neighbor.fluidOutputs
    val ports =
        prototypeFluidPorts(neighbor.factory, neighbor.direction, neighbor.mirror).filter {
            io in it.flow.io
        }
    val candidates =
        if (neighborMaterials == listOf(material)) ports
        else {
            val index = neighborMaterials.indexOf(material)
            if (index < 0) emptyList() else listOfNotNull(ports.getOrNull(index))
        }
    return candidates.any { candidate ->
        val other = neighbor.area.topLeft + candidate.tile
        other in machine.area && other.y == port.y && abs(other.x - port.x) == 1
    }
}
