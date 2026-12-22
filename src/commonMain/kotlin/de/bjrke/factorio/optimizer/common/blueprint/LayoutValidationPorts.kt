package de.bjrke.factorio.optimizer.common.blueprint

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import kotlin.math.abs

/**
 * Every fluid port a machine's recipe uses must hold a pipe carrying that fluid. A lane the layout
 * could not place and a drain it could not route are reported as failures, but a port no pass
 * reaches would leave the machine silently stalled (a fluid output whose tank fills stops the
 * machine), so the finished layout is checked as well.
 *
 * The used ports are the recipe's fluids assigned in order, the way `RowFluidLane` assigns them:
 * the i-th fluid input takes the i-th table input port, the i-th fluid result the i-th output port.
 * A flow with one material but several ports uses the west input and east output port. A touching
 * neighbour's matching result port is a direct connection and needs no pipe. A machine without a
 * port table (the offshore pump, a pumpjack) has no usable port and is skipped.
 */
internal fun validateFluidPorts(
    plan: BlueprintPlan,
    entities: List<LayoutEntity>,
): List<LayoutIssue> {
    val plumbing = entities.filterIsInstance<Plumbing>().associateBy { it.area.topLeft }
    val machines = entities.filterIsInstance<MachineEntity>()
    val productions = plan.rows.flatMap { it.machines }.associateBy { it.factory to it.recipe.name }

    return machines.flatMap { machine ->
        val production =
            productions[machine.factory to machine.recipe] ?: return@flatMap emptyList()
        val ports = prototypeFluidPorts(machine.factory, machine.direction, machine.mirror)
        val fluidInputs = production.recipe.ingredients.keys.filter { it.isFluid }
        val fluidOutputs = production.recipe.result.keys.filter { it.isFluid }
        val flows =
            fluidInputs.withIndex().map { (index, material) ->
                Triple(material, Io.INPUT, index)
            } +
                fluidOutputs.withIndex().map { (index, material) ->
                    Triple(material, Io.OUTPUT, index)
                }
        flows.mapNotNull { (material, io, index) ->
            val candidates = ports.filter { io in it.flow.io }
            val singleFluid = if (io == Io.INPUT) fluidInputs.size == 1 else fluidOutputs.size == 1
            val preferred = if (io == Io.INPUT) Direction.WEST else Direction.EAST
            val port =
                if (singleFluid && candidates.size > 1) {
                    candidates.firstOrNull {
                        blueprintMachineEdge(machine.factory, it) == preferred
                    } ?: candidates.getOrNull(index)
                } else {
                    candidates.getOrNull(index)
                }
            val tile = port?.let { machine.area.topLeft + it.tile } ?: return@mapNotNull null
            val pipe = plumbing[tile]
            if (pipe?.material == material) return@mapNotNull null
            if (
                pipe == null &&
                    machine.hasDirectConnection(tile, material, io, machines, productions)
            ) {
                return@mapNotNull null
            }
            tile.issue("${material.name} at $tile has no pipe")
        }
    }
}

/** A touching matching port needs no pipe, for either an output or a chained input. */
private fun MachineEntity.hasDirectConnection(
    tile: Coordinate,
    material: Material,
    io: Io,
    machines: List<MachineEntity>,
    productions: Map<Pair<Factory, String>, FactoryProduction>,
): Boolean =
    when (io) {
        Io.OUTPUT -> connectsToNeighbour(this, tile, material, machines, productions)
        Io.INPUT -> connectsToChainedNeighbour(this, tile, material, machines, productions)
    }

/**
 * A [Factory.chainedFluid] machine's side input is fed by a touching neighbour of the same kind
 * that passes the same fluid through its matching side port. The two fluid boxes connect directly,
 * so the port needs no pipe of its own.
 */
private fun connectsToChainedNeighbour(
    machine: MachineEntity,
    tile: Coordinate,
    material: Material,
    machines: List<MachineEntity>,
    productions: Map<Pair<Factory, String>, FactoryProduction>,
): Boolean {
    if (!machine.factory.chainedFluid) return false
    val neighbour = machines.firstOrNull { it !== machine && tile in it.area } ?: return false
    if (!neighbour.factory.chainedFluid) return false
    val production = productions[neighbour.factory to neighbour.recipe] ?: return false
    if (production.recipe.ingredients.keys.count { it.isFluid } != 1) return false
    if (material !in production.recipe.ingredients) return false
    return prototypeFluidPorts(neighbour.factory, neighbour.direction, neighbour.mirror).any {
        val other = neighbour.area.topLeft + it.tile
        Io.INPUT in it.flow.io &&
            other in machine.area &&
            other.y == tile.y &&
            abs(other.x - tile.x) == 1
    }
}

/** A touching neighbour's matching result port makes the output plumbed without a pipe. */
private fun connectsToNeighbour(
    machine: MachineEntity,
    tile: Coordinate,
    material: Material,
    machines: List<MachineEntity>,
    productions: Map<Pair<Factory, String>, FactoryProduction>,
): Boolean = machines.any { neighbour ->
    if (neighbour === machine || tile !in neighbour.area) return@any false
    val production = productions[neighbour.factory to neighbour.recipe] ?: return@any false
    val ports =
        prototypeFluidPorts(neighbour.factory, neighbour.direction, neighbour.mirror).filter {
            Io.OUTPUT in it.flow.io
        }
    val outputs = production.recipe.result.keys.filter { it.isFluid }
    val candidates =
        if (outputs == listOf(material)) ports
        else {
            val index = outputs.indexOf(material)
            if (index < 0) emptyList() else listOfNotNull(ports.getOrNull(index))
        }
    candidates.any { port ->
        val other = neighbour.area.topLeft + port.tile
        other in machine.area && other.y == tile.y && abs(other.x - tile.x) == 1
    }
}
