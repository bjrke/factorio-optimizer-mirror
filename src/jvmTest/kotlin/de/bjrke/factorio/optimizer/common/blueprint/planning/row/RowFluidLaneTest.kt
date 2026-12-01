package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.batteryRecipe
import de.bjrke.factorio.optimizer.common.fixtures.coal
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.electrolyte
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.sulfuricAcid
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RowFluidLaneTest : BaseGameCtxTest() {

    /**
     * The lane row is read from the belts alone, so it may sit on a mixed belt's turn row. The
     * east-fed merge starts west of the machine column ([EAST_MERGE_OFFSET]), so the lane head and
     * the merge's turn tile do not meet. In the reported utility-science plan the acid lane's
     * marker block collided with the gear belt's merge and the lane was dropped, leaving the
     * batteries dry.
     */
    @Test
    fun aMixedBeltTurnRowKeepsTheLaneHeadClear() {
        val production = production(batteryRecipe, Factory.CHEMICAL_PLANT)
        val merge =
            BeltMerge(
                column = FIRST_MACHINE_X - EAST_MERGE_OFFSET,
                above = true,
                westMaterial = coal,
                eastMaterial = copperPlate,
                direction = EAST,
            )
        val row =
            Row(
                plannedRow = PlannedRow.copies(production, 1),
                machines = listOf(PlacedMachine(production, FIRST_MACHINE_X)),
                box = Area(FIRST_MACHINE_X, 20, 3, 3),
                lanes =
                    RowLanes(
                        factoryTop = 20,
                        belts =
                            listOf(
                                RowBelt(
                                    y = 17,
                                    load = LaneLoad.mixed(coal, copperPlate),
                                    direction = EAST,
                                    io = Io.INPUT,
                                    side = LineSide.NORTH,
                                    merge = merge,
                                    sideLoadsTurn = false,
                                ),
                            ),
                    ),
            )
        val lane = RowFluidLane()
        val laneRow = lane.laneRow(row, LineSide.NORTH)
        val acid = lane.fluids(row, LineSide.NORTH).single { it.material == sulfuricAcid }
        val head = FluidLane.of(laneRow, acid.ports, LineSide.NORTH).head

        assertAll(
            // two rows beyond the belt, i.e. the turn row, not two rows beyond the turn
            { assertEquals(15, laneRow) },
            { assertEquals(merge.turnRow(17), laneRow) },
            { assertTrue(head.x > merge.turnColumn, "the lane head $head sits on the turn tile") },
        )
    }

    /**
     * A single result uses the east port, so a base plant's east port sits in the next turned plant
     * while that plant's west result port sits in the base plant. The boxes face across the seam
     * and need no pipe between them.
     */
    @Test
    fun aResultUsesTheEastPortAndTurnedNeighboursMeetAtTheSeam() {
        val production = electrolyteProduction()
        val base = PlacedMachine(production, FIRST_MACHINE_X)
        val alternate =
            PlacedMachine(
                production,
                FIRST_MACHINE_X + 4,
                direction = WEST,
                mirror = true,
            )
        val row =
            Row(
                plannedRow = PlannedRow.copies(production, 2),
                machines = listOf(base, alternate),
                box = Area(FIRST_MACHINE_X, 20, 4, 4),
                lanes = RowLanes(factoryTop = 20, belts = emptyList()),
            )
        val model = RowFluidLane()
        val basePort = assertNotNull(model.assignedPort(row, base, electrolyte, Io.OUTPUT))
        val alternatePort =
            assertNotNull(model.assignedPort(row, alternate, electrolyte, Io.OUTPUT))
        val alternateWest =
            prototypeFluidPorts(Factory.ELECTROMAGNETIC_PLANT, WEST, mirror = true)
                .filter { Io.OUTPUT in it.flow.io }
                .first { blueprintMachineEdge(Factory.ELECTROMAGNETIC_PLANT, it) == WEST }
                .let { alternate.machineArea(row).topLeft + it.tile }

        assertAll(
            { assertEquals(Coordinate(FIRST_MACHINE_X + 4, 21), basePort) },
            { assertEquals(Coordinate(FIRST_MACHINE_X + 8, 22), alternatePort) },
            { assertTrue(basePort in alternate.machineArea(row)) },
            { assertTrue(alternateWest in base.machineArea(row)) },
            { assertEquals(basePort.y, alternateWest.y) },
            { assertEquals(1, basePort.x - alternateWest.x) },
        )
    }

    /**
     * A single ingredient with a west port takes the west one, even though a side port has no lane
     * row: the row reports the ingredient instead of feeding it, which is the accepted restriction.
     * The prototype facing is used because no placed machine puts an input on a side edge.
     */
    @Test
    fun aSingleIngredientUsesTheWestPortAndASideInputHasNoLane() {
        val production = electrolyteProduction()
        val machine = PlacedMachine(production, FIRST_MACHINE_X, direction = NORTH)
        val row =
            Row(
                plannedRow = PlannedRow.copies(production, 1),
                machines = listOf(machine),
                box = Area(FIRST_MACHINE_X, 20, 4, 4),
                lanes = RowLanes(factoryTop = 20, belts = emptyList()),
            )
        val model = RowFluidLane()

        assertAll(
            {
                assertEquals(
                    Coordinate(FIRST_MACHINE_X - 1, 22),
                    model.assignedPort(row, machine, heavyOil, Io.INPUT),
                )
            },
            { assertNull(model.portFor(row, machine, heavyOil, LineSide.NORTH, Io.INPUT)) },
            { assertNull(model.portFor(row, machine, heavyOil, LineSide.SOUTH, Io.INPUT)) },
        )
    }

    /**
     * A machine at an alternating slot is turned and mirrored in one step, never one of the two.
     */
    @Test
    fun theAlternateSlotTurnsAndMirrorsTogether() {
        val production = electrolyteProduction()
        val base = PlacedMachine(production, FIRST_MACHINE_X)
        val alternate = PlacedMachine(production, FIRST_MACHINE_X, alternate = true)

        assertAll(
            { assertEquals(EAST, base.direction) },
            { assertFalse(base.mirror) },
            { assertEquals(WEST, alternate.direction) },
            { assertTrue(alternate.mirror) },
        )
    }

    /** The one-fluid-in, one-fluid-out EM plant row: the recipe the side results chain east. */
    private fun electrolyteProduction() =
        production(
            Recipe(
                name = "electrolyte-row",
                ingredients = mapOf(heavyOil to 1.0),
                result = mapOf(electrolyte to 1.0),
                time = 1.0,
                categories = setOf(Category.ELECTROMAGNETICS),
            ),
            Factory.ELECTROMAGNETIC_PLANT,
        )
}
