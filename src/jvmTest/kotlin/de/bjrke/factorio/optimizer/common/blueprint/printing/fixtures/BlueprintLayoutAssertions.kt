package de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.test.assertAll
import kotlin.math.abs
import kotlin.test.ExperimentalKotlinTestApi
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A blueprint's entities all sit at or east of column zero and at or south of row zero: the import
 * corridor and the north margin hold the layout origin there, so the string Factorio receives never
 * carries a negative coordinate.
 */
fun assertNonNegativeOrigin(entities: List<LayoutEntity>) =
    assertAll(
        {
            assertContains(
                0..Int.MAX_VALUE,
                entities.minOf { it.area.x },
                "a tile sits west of column zero",
            )
        },
        {
            assertContains(
                0..Int.MAX_VALUE,
                entities.minOf { it.area.y },
                "a tile sits north of row zero",
            )
        },
    )

/** Invariants of the entity grid a plan produces: overlap, inserters, tunnels and belt merges. */
@OptIn(ExperimentalKotlinTestApi::class)
fun assertNoOverlap(entities: List<LayoutEntity>) {
    val seen = mutableMapOf<Coordinate, LayoutEntity>()
    for (entity in entities) {
        for (tile in entity.area) {
            val existing = seen.put(tile, entity)
            assertNull(existing) { "${entity.name} and  ${existing?.name} overlaps at $tile" }
        }
    }
}

fun assertNoDanglingInserter(entities: List<LayoutEntity>) {
    val occupied = entities.flatMapTo(mutableSetOf()) { it.area }

    // an inserter always takes from the tile it faces; the long inserter reaches two tiles
    val dangling =
        entities
            .filterIsInstance<InserterEntity>()
            .filter {
                val reach = if (it.name == "long-handed-inserter") 2 else 1
                val tile = it.area.topLeft + it.direction.step * reach
                tile !in occupied
            }
            .map { "${it.name}@${it.area.topLeft}" }
    assertEquals(emptyList(), dangling, "inserter facing nothing")
}

/**
 * A material must reach a belt from one production only. The layout has one belt source per
 * material, so a second belt-fed producer would be built with a product belt no delivery ever uses
 * — the "factory with an unconnected output belt" a band already covers.
 */
fun assertOneBeltSourcePerMaterial(plan: BlueprintPlan) {
    // a band inserts its link machine to machine, so that producer never puts material on a belt
    val doubled =
        plan.rows
            .flatMap { row ->
                row.productions.flatMap { planned ->
                    planned.recipe.result.keys
                        .filter { material -> row.exports(planned, material) }
                        .map { material -> material to planned }
                }
            }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }

    assertEquals(emptyMap(), doubled, "material put on a belt by more than one production")
}

/**
 * A splitter may feed an underground belt straight on: the input's back is the splitter, its
 * direction matches, and it carries the splitter's lanes. A turned input would be entered from the
 * side and a different load would merge or lose a material, so both are rejected.
 */
fun assertSplittersOnlyFeedSurface(entities: List<LayoutEntity>) {
    val inputs =
        entities
            .filterIsInstance<UndergroundBeltEntity>()
            .filter { it.io == Io.INPUT }
            .associateBy { it.area.topLeft }
    val problems =
        entities.filterIsInstance<SplitterEntity>().flatMap { splitter ->
            splitter.area.mapNotNull { tile ->
                val downstream = tile + splitter.direction.step
                val input = inputs[downstream] ?: return@mapNotNull null
                if (
                    input.direction == splitter.direction &&
                        input.load.takesStraightFrom(splitter.load)
                ) {
                    null
                } else {
                    "$tile -> $downstream (${input.direction}/${input.load} != " +
                        "${splitter.direction}/${splitter.load})"
                }
            }
        }
    assertEquals(
        emptyList(),
        problems,
        "splitter output feeds a turned or foreign underground belt",
    )
}

/**
 * A belt tile must not be fed by belts of several materials unless the tile's own lanes carry them
 * all: a mixed input belt merges one lane per material on purpose, while any other merge would pour
 * two materials into one lane or discard one.
 */
fun assertNoMergingBelts(entities: List<LayoutEntity>) {
    val belts = entities.filterIsInstance<BeltEntity>().associateBy { it.area.topLeft }

    val merges =
        belts
            .filter { (tile, _) ->
                val fed =
                    belts.values
                        .filter { from -> from.area.topLeft + from.direction.step == tile }
                        .map { it.material }
                        .toSet()
                fed.size > 1 && belts.getValue(tile).load.materials != fed
            }
            .keys
    assertEquals(emptySet(), merges, "belts fed by several materials")
}

/**
 * Every fluid port a machine's recipe uses must hold a pipe. A lane the layout could not place and
 * a drain it could not route are reported as failures, but a port no pass reaches would leave the
 * machine silently stalled (a fluid output whose tank fills stops the machine), so the tests check
 * the plumbing itself instead of trusting the failure list.
 *
 * The used ports are the recipe's fluids assigned in order, the way `RowFluidLane` assigns them:
 * the i-th fluid input takes the i-th table input port, the i-th fluid result the i-th output port.
 * A flow with one material but several ports uses the west input and east output port. A touching
 * neighbour's matching result port is a direct connection and needs no pipe. A machine without a
 * port table (the offshore pump, a pumpjack) has no usable port and is skipped.
 */
fun assertEveryFluidPortIsPlumbed(layout: Layout) {
    val plumbing = layout.plumbing.keys
    val machines = layout.machineEntities
    val recipes =
        layout.plan.rows.flatMap { it.machines }.associateBy { it.factory to it.recipe.name }
    val problems = machines.flatMap { machine ->
        val production = recipes[machine.factory to machine.recipe] ?: return@flatMap emptyList()
        val ports = prototypeFluidPorts(machine.factory, machine.direction, machine.mirror)
        val flows =
            production.recipe.ingredients.keys
                .filter { it.isFluid }
                .withIndex()
                .map { (index, material) -> Triple(material, Io.INPUT, index) } +
                production.recipe.result.keys
                    .filter { it.isFluid }
                    .withIndex()
                    .map { (index, material) -> Triple(material, Io.OUTPUT, index) }
        val fluidInputs = production.recipe.ingredients.keys.filter { it.isFluid }
        val fluidOutputs = production.recipe.result.keys.filter { it.isFluid }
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
            if (tile in plumbing) return@mapNotNull null
            if (io == Io.OUTPUT && connectsToNeighbour(machine, tile, material, machines, recipes))
                return@mapNotNull null
            "${material.name} at $tile has no pipe"
        }
    }

    assertEquals(emptyList(), problems, "machine fluid ports without a pipe")
}

/** A touching neighbour's matching result port makes the output plumbed without a pipe. */
private fun connectsToNeighbour(
    machine: MachineEntity,
    tile: Coordinate,
    material: Material,
    machines: List<MachineEntity>,
    recipes: Map<Pair<Factory, String>, FactoryProduction>,
): Boolean = machines.any { neighbour ->
    if (neighbour === machine || tile !in neighbour.area) return@any false
    val production = recipes[neighbour.factory to neighbour.recipe] ?: return@any false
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
