package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperCableRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.fixtures.uranium235
import de.bjrke.factorio.optimizer.common.fixtures.uranium238
import de.bjrke.factorio.optimizer.common.fixtures.uraniumProcessingRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** One inserter-pattern case: how many near and far inserters, and the free edge columns. */
private data class InserterCase(
    val near: Int,
    val far: Int,
    val width: Int,
    val expected: List<Boolean>,
)

class MachineInserterPlacerTest : BaseGameCtxTest() {

    /**
     * A five-row band leaves its 3-tall copper-cable machine on the band top, two rows above the
     * band bottom: no inserter reaches the far south belt from there. That belt only carries the
     * electronic-circuit machine's iron plate and copper cable, so the cable machine must ignore it
     * instead of failing the placement, while the circuit machine keeps its far-belt inserters.
     */
    @Test
    fun aMachineIgnoresTheFarBeltOfAnotherMachinesMaterials() {
        val placer = testPlacer()
        val cable = production(copperCableRecipe, Factory.ASSEMBLING_MACHINE_3)
        val circuit = production(electronicCircuitRecipe, Factory.ASSEMBLING_MACHINE_3)
        val failures = mutableListOf<LayoutIssue>()
        MachineInserterPlacer(placer, failures).place(farBeltRow(cable, circuit))

        val inserters = placer.placed.filterIsInstance<InserterEntity>()
        val cableColumns = inserters.filter { it.area.x in 0..2 }
        val circuitFar = inserters.filter { it.area.x in 4..6 && it.area.y == 15 }

        assertAll(
            { assertEquals(emptyList(), failures) },
            {
                assertTrue(
                    cableColumns.isNotEmpty(),
                    "the cable machine lost its copper plate feed",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    inserters.filter { it.area.x in 0..2 && it.area.y == 15 },
                    "the cable machine reached for the circuit machine's far belt",
                )
            },
            {
                assertTrue(
                    circuitFar.isNotEmpty(),
                    "the circuit machine lost its far-belt inserters",
                )
            },
        )
    }

    /**
     * A mixed input belt carries both materials the circuit recipe needs: every circuit inserter
     * gets both materials, not only copper cable's larger share.
     */
    @Test
    fun aMixedInputBeltGivesItsInserterBothRecipeMaterials() {
        val placer = testPlacer()
        val cable = production(copperCableRecipe, Factory.ASSEMBLING_MACHINE_3)
        val circuit = production(electronicCircuitRecipe, Factory.ASSEMBLING_MACHINE_3)
        val failures = mutableListOf<LayoutIssue>()
        MachineInserterPlacer(placer, failures).place(farBeltRow(cable, circuit))

        val circuitFar =
            placer.placed.filterIsInstance<InserterEntity>().filter {
                it.area.x in 4..6 && it.area.y == 15
            }

        assertAll(
            { assertEquals(emptyList(), failures) },
            { assertNotNull(circuitFar.firstOrNull(), "no circuit inserter on the mixed belt") },
            {
                assertEquals(
                    emptyList(),
                    circuitFar.filterNot { it.materials == setOf(ironPlate, copperCable) },
                    circuitFar.toString(),
                )
            },
        )
    }

    /**
     * A multi-result recipe's output belt carrying both results feeds those results through the
     * same inserter, so its output inserter carries both result materials.
     */
    @Test
    fun aMultiResultOutputBeltGivesItsInserterBothResultMaterials() {
        val placer = testPlacer()
        val uranium = production(uraniumProcessingRecipe, Factory.CENTRIFUGE, material = uranium235)
        val failures = mutableListOf<LayoutIssue>()
        MachineInserterPlacer(placer, failures).place(multiResultOutputRow(uranium))

        val outputInserters = placer.placed.filterIsInstance<InserterEntity>()

        assertAll(
            { assertEquals(emptyList(), failures) },
            { assertNotNull(outputInserters.firstOrNull(), "no output inserter") },
            {
                assertEquals(
                    emptyList(),
                    outputInserters.filterNot { it.materials == setOf(uranium235, uranium238) },
                    outputInserters.toString(),
                )
            },
        )
    }

    @Test
    fun aMultiSolidOutputFiltersEachBeltInserterToItsBeltMaterial() {
        val placer = testPlacer()
        val uranium = production(uraniumProcessingRecipe, Factory.CENTRIFUGE, material = uranium235)
        val failures = mutableListOf<LayoutIssue>()
        MachineInserterPlacer(placer, failures).place(twoSolidOutputRow(uranium))

        val inserters = placer.placed.filterIsInstance<InserterEntity>()

        assertAll(
            { assertEquals(emptyList(), failures) },
            { assertNotNull(inserters.firstOrNull { it.filters == setOf(uranium235) }) },
            { assertNotNull(inserters.firstOrNull { it.filters == setOf(uranium238) }) },
            {
                assertEquals(
                    emptyList(),
                    inserters.filterNot {
                        it.filters == setOf(uranium235) || it.filters == setOf(uranium238)
                    },
                    inserters.toString(),
                )
            },
        )
    }

    @Test
    fun aSingleSolidOutputInserterKeepsAnEmptyFilter() {
        val placer = testPlacer()
        val plate = production(ironPlateRecipe, Factory.ASSEMBLING_MACHINE_3)
        val failures = mutableListOf<LayoutIssue>()
        MachineInserterPlacer(placer, failures).place(singleSolidOutputRow(plate))

        val inserters = placer.placed.filterIsInstance<InserterEntity>()

        assertAll(
            { assertEquals(emptyList(), failures) },
            { assertNotNull(inserters.firstOrNull(), "no output inserter") },
            {
                assertEquals(
                    emptyList(),
                    inserters.filter { it.filters.isNotEmpty() },
                    inserters.toString(),
                )
            },
        )
    }

    /** A 3-tall centrifuge with a separate south output belt for each of its two solid results. */
    private fun twoSolidOutputRow(machine: FactoryProduction) =
        Row(
            PlannedRow(machines = listOf(machine)),
            machines = listOf(PlacedMachine(machine, left = 0, top = 10)),
            bandHeight = 3,
            lanes =
                RowLanes(
                    factoryTop = 10,
                    belts =
                        listOf(
                            outputBelt(14, uranium235, BeltSlot.NEAR),
                            outputBelt(15, uranium238, BeltSlot.FAR),
                        ),
                ),
        )

    /** A 3-tall single-solid machine with its one south output belt. */
    private fun singleSolidOutputRow(machine: FactoryProduction) =
        Row(
            PlannedRow(machines = listOf(machine)),
            machines = listOf(PlacedMachine(machine, left = 0, top = 10)),
            bandHeight = 3,
            lanes =
                RowLanes(
                    factoryTop = 10,
                    belts = listOf(outputBelt(14, ironPlate, BeltSlot.NEAR)),
                ),
        )

    private fun outputBelt(y: Int, material: Material, slot: BeltSlot) =
        RowBelt(
            y = y,
            load = LaneLoad.full(material),
            direction = EAST,
            io = Io.OUTPUT,
            side = LineSide.SOUTH,
            slot = slot,
            sideLoadsTurn = false,
        )

    /** A 3-tall centrifuge with one south near output belt carrying both uranium results. */
    private fun multiResultOutputRow(machine: FactoryProduction) =
        Row(
            PlannedRow(machines = listOf(machine)),
            machines = listOf(PlacedMachine(machine, left = 0, top = 10)),
            bandHeight = 3,
            lanes =
                RowLanes(
                    factoryTop = 10,
                    belts =
                        listOf(
                            RowBelt(
                                y = 14,
                                load = LaneLoad.mixed(uranium235, uranium238),
                                direction = EAST,
                                io = Io.OUTPUT,
                                side = LineSide.SOUTH,
                                slot = BeltSlot.NEAR,
                                sideLoadsTurn = false,
                            ),
                        ),
                ),
        )

    /** The one-row band of the far-belt case: a 3-tall cable machine and a 5-tall circuit one. */
    private fun farBeltRow(cable: FactoryProduction, circuit: FactoryProduction) =
        Row(
            PlannedRow(
                machines = listOf(cable, circuit),
                links =
                    listOf(
                        PlannedLink(
                            gap = 0,
                            material = copperCable,
                            flow = 1.0,
                            producerIsLeft = false,
                        ),
                    ),
            ),
            machines =
                listOf(
                    PlacedMachine(cable, left = 0, top = 10),
                    PlacedMachine(circuit, left = 4, top = 12),
                ),
            bandHeight = 5,
            lanes =
                RowLanes(
                    factoryTop = 10,
                    belts =
                        listOf(
                            farInputBelt(16, LaneLoad.full(copperPlate), BeltSlot.NEAR),
                            farInputBelt(17, LaneLoad.mixed(ironPlate, copperCable), BeltSlot.FAR),
                        ),
                ),
        )

    private fun farInputBelt(y: Int, load: LaneLoad, slot: BeltSlot) =
        RowBelt(
            y = y,
            load = load,
            direction = EAST,
            io = Io.INPUT,
            side = LineSide.SOUTH,
            slot = slot,
            sideLoadsTurn = false,
        )

    @Test
    fun outputInsertersSumEachResultsProductivityAdjustedRate() {
        val recipe =
            uraniumProcessingRecipe.copy(
                result = mapOf(uranium235 to 10.0, uranium238 to 10.0),
                time = 1.0,
                ignoredByProductivity = mapOf(uranium235 to 10.0),
            )
        val machine =
            production(
                recipe,
                Factory.CENTRIFUGE,
                material = uranium235,
                speed = 1.0,
                productivity = 1.0,
            )
        val placer = testPlacer()
        val used = listOf(uranium235 to 10.0, uranium238 to 10.0)

        assertEquals(
            placer.logistics.beltInserterCount(30.0),
            MachineInserterPlacer(placer, mutableListOf()).insertersFor(machine, Io.OUTPUT, used),
            TOLERANCE,
        )
    }

    @Test
    fun theInserterPatternInterleavesTheLanesAndScalesThemToTheFreeColumns() =
        assertTableOf(
            InserterCase(2, 1, 4, listOf(false, true, false)),
            InserterCase(1, 2, 4, listOf(true, false, true)),
            InserterCase(2, 0, 3, listOf(false, false)),
            InserterCase(0, 2, 3, listOf(true, true)),
            InserterCase(0, 0, 3, emptyList()),
            InserterCase(3, 2, 3, listOf(false, true, false)),
            InserterCase(2, 2, 3, listOf(false, true, false)),
            InserterCase(1, 5, 3, listOf(true, false, true)),
            InserterCase(0, 5, 2, listOf(true, true)),
            InserterCase(5, 0, 2, listOf(false, false)),
            InserterCase(5, 5, 2, listOf(false, true)),
            InserterCase(5, 50, 2, listOf(true, false)),
            InserterCase(50, 5, 2, listOf(false, true)),
            InserterCase(2, 1, 1, listOf(false)),
            InserterCase(2, 1, 0, emptyList()),
        ) { case ->
            val amounts = listOf(false to case.near.toDouble(), true to case.far.toDouble())
            val pattern = inserterPattern(amounts, case.width)
            assertEquals(case.expected, pattern.toList())
        }
}
