package de.bjrke.factorio.optimizer.common.blueprint.planning

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.PortColumns
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.inserterPortColumns
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.fluidRowPlan
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.PortFlow
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.test.assertAll
import de.bjrke.test.assertTable
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The inserter placer must read the fluid-port table the way the row feeds and drains: no inserter
 * on a top port the machine takes fluid through, and none on a bottom port it gives fluid through.
 * The placer derives its columns from [inserterPortColumns], so this suite pins that derivation
 * against the table itself and against the inserters the layout really places.
 */
class MachineInserterPortTest : BaseGameCtxTest() {

    /** Every machine with a port table; a machine without one has no fluid columns to keep. */
    private val machines = Factory.entries.filter { prototypeFluidPorts(it).isNotEmpty() }

    @Test
    fun thePlacerKeepsOnlyThePortsTheRecipeReallyUses() =
        assertTable(machines) { factory ->
            val columns = inserterPortColumns(factory, inputFluids = 1, outputFluids = 0)
            // the single water input takes the first horizontal input port, in x order
            val used =
                prototypeFluidPorts(factory)
                    .filter {
                        blueprintMachineEdge(factory, it) in
                            listOf(Direction.NORTH, Direction.SOUTH)
                    }
                    .filter { it.flow != PortFlow.OUTPUT }
                    .take(1)
            fun expected(edge: Direction) =
                used
                    .filter { blueprintMachineEdge(factory, it) == edge }
                    .mapTo(mutableSetOf()) {
                        it.tile.x
                    }
            assertEquals(
                PortColumns(expected(Direction.NORTH), expected(Direction.SOUTH)),
                columns,
                "$factory keeps the wrong inserter columns",
            )
        }

    @Test
    fun theAlternatePlantMovesItsInputToTheOtherEdge() =
        assertAll(
            {
                assertEquals(
                    PortColumns(top = setOf(1), bottom = emptySet()),
                    inserterPortColumns(
                        Factory.ELECTROMAGNETIC_PLANT,
                        inputFluids = 1,
                        outputFluids = 0,
                    ),
                )
            },
            {
                assertEquals(
                    PortColumns(top = setOf(2), bottom = emptySet()),
                    inserterPortColumns(
                        Factory.ELECTROMAGNETIC_PLANT,
                        inputFluids = 1,
                        outputFluids = 0,
                        direction = Direction.WEST,
                        mirror = true,
                    ),
                )
            },
        )

    @Test
    fun theLayoutKeepsEveryUsedFeedPortFreeOfInserters() =
        assertTable(machines) { factory ->
            val plan = fluidRowPlan(factory)
            val layout = Layout(plan)
            val machine = layout.machineEntities.single().area
            val columns = inserterPortColumns(factory, inputFluids = 1, outputFluids = 0)
            val blocked =
                (columns.top.map { Coordinate(machine.x + it, machine.y - 1) } +
                    columns.bottom.map { Coordinate(machine.x + it, machine.y + machine.height) })
            assertAll(
                { assertEquals(emptyList(), layout.failures) },
                {
                    assertEquals(
                        emptyList(),
                        blocked.filter { it in layout.inserters },
                        "$factory puts an inserter on a used fluid port",
                    )
                },
            )
        }
}
