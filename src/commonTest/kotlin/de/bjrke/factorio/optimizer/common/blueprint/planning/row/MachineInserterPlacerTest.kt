package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperCableRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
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
