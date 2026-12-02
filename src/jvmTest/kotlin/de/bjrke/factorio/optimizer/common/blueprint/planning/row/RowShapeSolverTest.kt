package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BeltGroup
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.logistics
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.LineSide.NORTH
import de.bjrke.factorio.optimizer.common.core.model.LineSide.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.castingIronRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateSmeltingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.steelPlate
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.assertAll
import de.bjrke.test.assertTable
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The link flow one direct inserter carries, so the link needs exactly one. */
private val ONE_INSERTER = logistics.inserterThroughput()

/** A link flow that needs three inserters: more than the two rows a port row leaves behind it. */
private val THREE_INSERTERS = logistics.inserterThroughput() * 2.5

/** One belt group of [materials] beside the machines on [side]. */
private fun belt(side: LineSide, vararg materials: Material) =
    SolverBelt(BeltGroup(materials.toList(), null), side)

/**
 * A machine that needs two inputs and gives two results, so both lane pairs of the row are in use.
 * No vanilla recipe pairs that material shape with a 2x2 footprint, and the solver suites are about
 * geometry; the iron plate is the linked one and never reaches a belt.
 */
private fun GameCtxTestMixin.twoInTwoOutRecipe() =
    Recipe(
        name = "two-in-two-out",
        ingredients = mapOf(ironPlate to 1.0, copperPlate to 1.0, steelPlate to 1.0),
        result = mapOf(gear to 1.0, electronicCircuit to 1.0),
        time = 1.0,
        categories = setOf(Category.CRAFTING),
    )

class RowShapeSolverTest : BaseGameCtxTest() {

    @Test
    fun uniformCopiesKeepEveryMachineOnTheBandTop() {
        val row = PlannedRow.copies(production(ironGearWheelRecipe), 3)
        val belts = listOf(belt(NORTH, ironPlate), belt(SOUTH, gear))

        val shape = assertNotNull(solveRowShape(row, belts, logistics))

        assertAll(
            { assertEquals(listOf(0, 0, 0), shape.offsets) },
            { assertEquals(listOf(BeltSlot.NEAR, BeltSlot.NEAR), shape.slots) },
            { assertEquals(emptyList(), shape.linkRooms) },
        )
        assertEveryNeededSlotIsReachable(row, belts, shape)
    }

    @Test
    fun twoInputBeltsTakeTheNearRowFirst() {
        val row = PlannedRow.copies(production(electronicCircuitRecipe), 2)
        val product = belt(SOUTH, electronicCircuit)
        val orders = listOf(listOf(ironPlate, copperCable), listOf(copperCable, ironPlate))

        assertTableOf(*orders.toTypedArray()) { order ->
            val belts = order.map { belt(NORTH, it) } + product
            val shape = assertNotNull(solveRowShape(row, belts, logistics))

            assertEquals(listOf(BeltSlot.NEAR, BeltSlot.FAR, BeltSlot.NEAR), shape.slots)
            assertEveryNeededSlotIsReachable(row, belts, shape)
        }
    }

    @Test
    fun aFoundryFeedingAGearMachineKeepsTheLinkOpen() {
        val plate = production(castingIronRecipe, Factory.FOUNDRY)
        val gears = production(ironGearWheelRecipe)
        val row =
            PlannedRow(
                machines = listOf(plate, gears),
                links =
                    listOf(
                        PlannedLink(0, ironPlate, flow = ONE_INSERTER, producerIsLeft = true),
                    ),
            )
        val belts = listOf(belt(SOUTH, gear))

        val shape = assertNotNull(solveRowShape(row, belts, logistics))

        assertAll(
            { assertContains(0..2, shape.offsets[0], shape.offsets.toString()) },
            { assertContains(0..2, shape.offsets[1], shape.offsets.toString()) },
            {
                assertNotNull(
                    reachSlot(
                        shape.offsets[1],
                        gears.factory.size.height,
                        RowBand(0, bandHeight(row) - 1),
                        SOUTH,
                        shape.slots.single(),
                    ),
                    "the gear machine does not reach its product belt",
                )
            },
            { assertContains(1..3, shape.linkRooms.single(), shape.linkRooms.toString()) },
        )
    }

    @Test
    fun aTwoTallMachineCannotReachBothFarRows() {
        val plate = production(castingIronRecipe, Factory.FOUNDRY)
        val furnace = production(twoInTwoOutRecipe(), Factory.STONE_FURNACE, material = gear)
        val row =
            PlannedRow(
                machines = listOf(plate, furnace),
                links =
                    listOf(
                        PlannedLink(0, ironPlate, flow = ONE_INSERTER, producerIsLeft = true),
                    ),
            )
        // two belts on each side are both needed, so both lane pairs are in use on both sides
        val belts =
            listOf(
                belt(NORTH, copperPlate),
                belt(NORTH, steelPlate),
                belt(SOUTH, gear),
                belt(SOUTH, electronicCircuit),
            )

        assertNull(solveRowShape(row, belts, logistics))
    }

    @Test
    fun aTwoTallMachineFedFromTheNearRowsAcceptsAnOffset() {
        val plate = production(castingIronRecipe, Factory.FOUNDRY)
        val gears = production(ironGearWheelRecipe, Factory.STONE_FURNACE)
        val row =
            PlannedRow(
                machines = listOf(plate, gears),
                links =
                    listOf(
                        PlannedLink(0, ironPlate, flow = ONE_INSERTER, producerIsLeft = true),
                    ),
            )
        val belts = listOf(belt(SOUTH, gear))

        val shape = assertNotNull(solveRowShape(row, belts, logistics))

        assertAll(
            { assertEquals(listOf(BeltSlot.NEAR), shape.slots) },
            { assertContains(1..2, shape.offsets[1], shape.offsets.toString()) },
        )
        assertEveryNeededSlotIsReachable(row, belts, shape)
    }

    @Test
    fun disjointLinkBodiesLeaveNoRowForAFastLink() {
        assertNull(solveLinkRoomRow(THREE_INSERTERS))
    }

    @Test
    fun overlappingLinkBodiesHoldASingleInserter() {
        val shape = assertNotNull(solveLinkRoomRow(ONE_INSERTER * 0.5))

        assertAll(
            { assertEquals(listOf(0, 1, 0), shape.offsets) },
            { assertEquals(listOf(1), shape.linkRooms) },
        )
    }

    @Test
    fun aFluidPortOnTheFacingEdgeCanLeaveTheLinkTooShort() {
        val short = portBlockedRow(THREE_INSERTERS)
        val fits = portBlockedRow(ONE_INSERTER)
        val placed = PlacedMachine(short.row.machines.first(), left = 0, top = 0)

        assertAll(
            // the plant's east port row is the one row the interface inserters cannot use
            { assertEquals(setOf(1), facingPortRows(placed, 0, east = true)) },
            { assertEquals(setOf(2), facingPortRows(placed, 0, east = false)) },
            { assertNull(solveRowShape(short.row, short.belts, logistics)) },
            { assertNotNull(solveRowShape(fits.row, fits.belts, logistics)) },
        )
    }

    /**
     * A 4x4 plant that only takes a fluid, linked into a 3x3 machine: the plant's port claims one
     * of the three rows the two bodies share, so a link needing three inserters runs out of rows.
     */
    private fun portBlockedRow(flow: Double): PortRow {
        val smelter = production(castingIronRecipe, Factory.ELECTROMAGNETIC_PLANT)
        val gears = production(ironGearWheelRecipe)
        val row =
            PlannedRow(
                machines = listOf(smelter, gears),
                links = listOf(PlannedLink(0, ironPlate, flow = flow, producerIsLeft = true)),
            )
        return PortRow(row, listOf(belt(SOUTH, gear)))
    }

    /** The row one port-blocked link needs and the belts beside it. */
    private class PortRow(val row: PlannedRow, val belts: List<SolverBelt>)

    /**
     * A row of two 2x2 machines linked at gap 0, in the five-row band a foundry beside them sets:
     * the left one takes only a north belt, the right one only its south product, so a high flow
     * needs rows the two bodies only share when the left machine stays on the band top.
     */
    private fun solveLinkRoomRow(flow: Double): RowShape? {
        val furnace = production(ironPlateSmeltingRecipe, Factory.STONE_FURNACE)
        val gears = production(ironGearWheelRecipe, Factory.STONE_FURNACE)
        val foundry = production(castingIronRecipe, Factory.FOUNDRY)
        val row =
            PlannedRow(
                machines = listOf(furnace, gears, foundry),
                links = listOf(PlannedLink(0, ironPlate, flow = flow, producerIsLeft = true)),
            )
        val belts = listOf(belt(NORTH, ironOre), belt(SOUTH, gear), belt(SOUTH, ironPlate))
        return solveRowShape(row, belts, logistics)
    }

    /** The band height a row's tallest machine sets. */
    private fun bandHeight(row: PlannedRow) = row.machines.maxOf { it.factory.size.height }

    /**
     * Every belt a machine needs must be reachable from the offset and lane pair the shape gave it;
     * a shape that fails this would place an inserter that reaches neither end.
     */
    private fun assertEveryNeededSlotIsReachable(
        row: PlannedRow,
        belts: List<SolverBelt>,
        shape: RowShape,
    ) {
        val bandHeight = bandHeight(row)
        val internalInputs = row.internalInputs
        assertTable(row.machines.indices) { index ->
            val machine = row.machines[index]
            val needs =
                machine.recipe.ingredients.keys.filter {
                    !it.isFluid && (index to it) !in internalInputs
                } + machine.recipe.result.keys.filter { !it.isFluid && row.exports(machine, it) }
            for ((beltIndex, belt) in belts.withIndex()) {
                if (belt.group.materials.none { it in needs }) continue
                assertNotNull(
                    reachSlot(
                        shape.offsets[index],
                        machine.factory.size.height,
                        RowBand(0, bandHeight - 1),
                        belt.side,
                        shape.slots[beltIndex],
                    ),
                    "machine $index cannot reach ${belt.side} ${shape.slots[beltIndex]}",
                )
            }
        }
    }
}
