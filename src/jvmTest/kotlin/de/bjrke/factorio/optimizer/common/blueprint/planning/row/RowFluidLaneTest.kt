package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.PIPE_UNDERGROUND_RANGE
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.FluidStage
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.fluidNetworkProblems
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.logistics
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.batteryRecipe
import de.bjrke.factorio.optimizer.common.fixtures.coal
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.electrolyte
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.sulfuricAcid
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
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
                machines = listOf(PlacedMachine(production, FIRST_MACHINE_X, 20)),
                bandHeight = production.factory.size.height,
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
                                    slot = BeltSlot.NEAR,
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
        val base = PlacedMachine(production, FIRST_MACHINE_X, 20)
        val alternate =
            PlacedMachine(
                production,
                FIRST_MACHINE_X + 4,
                20,
                direction = WEST,
                mirror = true,
            )
        val model = RowFluidLane()
        val basePort = assertNotNull(model.assignedPort(base, electrolyte, Io.OUTPUT))
        val alternatePort = assertNotNull(model.assignedPort(alternate, electrolyte, Io.OUTPUT))
        val alternateWest =
            prototypeFluidPorts(Factory.ELECTROMAGNETIC_PLANT, WEST, mirror = true)
                .filter { Io.OUTPUT in it.flow.io }
                .first { blueprintMachineEdge(Factory.ELECTROMAGNETIC_PLANT, it) == WEST }
                .let { alternate.area.topLeft + it.tile }

        assertAll(
            { assertEquals(Coordinate(FIRST_MACHINE_X + 4, 21), basePort) },
            { assertEquals(Coordinate(FIRST_MACHINE_X + 8, 22), alternatePort) },
            { assertTrue(basePort in alternate.area) },
            { assertTrue(alternateWest in base.area) },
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
        val machine = PlacedMachine(production, FIRST_MACHINE_X, 20, direction = NORTH)
        val model = RowFluidLane()

        assertAll(
            {
                assertEquals(
                    Coordinate(FIRST_MACHINE_X - 1, 22),
                    model.assignedPort(machine, heavyOil, Io.INPUT),
                )
            },
            { assertNull(model.portFor(machine, heavyOil, LineSide.NORTH, Io.INPUT)) },
            { assertNull(model.portFor(machine, heavyOil, LineSide.SOUTH, Io.INPUT)) },
        )
    }

    /**
     * A machine at an alternating slot is turned and mirrored in one step, never one of the two.
     */
    @Test
    fun theAlternateSlotTurnsAndMirrorsTogether() {
        val production = electrolyteProduction()
        val base = PlacedMachine(production, FIRST_MACHINE_X, 20)
        val alternate = PlacedMachine(production, FIRST_MACHINE_X, 20, alternate = true)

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

    /**
     * A mixed band whose machines do not stand on one row: the 5x5 machine fills the band, so the
     * 4x4 plant is inset one row and its north port sits on the plant's own top row, inside the
     * band. A row that read `factoryTop` instead would put the port on the empty band row above the
     * plant, where the shaft would land beside the machine instead of on it.
     */
    @Test
    fun anInsetMachineTakesItsPortFromItsOwnTopRow() {
        val row = mixedBandRow()
        val machine = row.machines[1]
        val model = RowFluidLane()
        val relative =
            prototypeFluidPorts(machine.production.factory, machine.direction, machine.mirror)
                .first { Io.INPUT in it.flow.io }
                .tile
        val port = assertNotNull(model.portFor(machine, heavyOil, LineSide.NORTH, Io.INPUT))
        val fluid = model.fluids(row, LineSide.NORTH).single()
        val laneRow = model.laneRow(row, LineSide.NORTH)
        val lane = FluidLane.of(laneRow, fluid.ports, LineSide.NORTH)

        assertAll(
            { assertEquals(row.factoryTop + 1, machine.top, "the plant is not inset") },
            { assertEquals(machine.topLeft + relative, port) },
            { assertEquals(row.factoryTop, port.y) },
            // the row-level read is one row north, on the band row above the plant
            {
                assertNotEquals(
                    Coordinate(machine.left + relative.x, row.factoryTop + relative.y),
                    port,
                )
            },
            { assertEquals(heavyOil, fluid.material) },
            { assertEquals(row.factoryTop - 2, row.belts.single().y) },
            {
                assertTrue(
                    laneRow < row.belts.single().y,
                    "the lane $laneRow is not outside the belts",
                )
            },
            { assertEquals(row.belts.single().y - 2, laneRow) },
            { assertEquals(listOf(Coordinate(port.x, laneRow + 1) to port), lane.shafts) },
            { assertEquals(3, port.y - (laneRow + 1), "the shaft misses the port") },
        )
    }

    /**
     * The same mixed band on the board: the lane's junction stands above the inset plant's port,
     * the shaft dives past the input belt to the plant's own top row, and the plant's electrolyte
     * leaves on the shared output column. Nothing is reported and the row validates.
     */
    @Test
    fun aMixedBandLaneReachesTheInsetPlantsPort() {
        val row = mixedBandRow()
        val plant = row.machines[1]
        val port = Coordinate(plant.left + 1, plant.top - 1)
        val stage = FluidStage(mixedBandPlan(row), listOf(row))
        stage.feeder.placeImports(stage.rows)
        stage.feeder.placeDrains(stage.rows)
        stage.outputColumn.place()
        val laneRow = RowFluidLane().laneRow(row, LineSide.NORTH)
        val shaftEnd =
            stage.placer.placed.filterIsInstance<PipeToGroundEntity>().singleOrNull {
                it.area.topLeft == port
            }
        val junction = stage.placer.entityAt(Coordinate(port.x, laneRow))

        assertAll(
            { assertEquals(emptyList(), stage.failures) },
            { assertEquals(row.factoryTop, port.y, "the port is not on the plant's own top row") },
            { assertNotNull(shaftEnd, "the lane does not land on the plant's port") },
            { assertEquals(Io.OUTPUT, shaftEnd?.io) },
            { assertEquals(SOUTH, shaftEnd?.direction) },
            { assertEquals(heavyOil, (shaftEnd as? Plumbing)?.material) },
            { assertIs<PipeEntity>(junction) },
            { assertEquals(heavyOil, (junction as? Plumbing)?.material) },
            // the plant's electrolyte is the target and leaves on its east side port
            {
                assertEquals(
                    listOf(electrolyte to Coordinate(plant.right + 1, plant.top + 1)),
                    stage.imports.drainOutlets.map { it.material to it.outlet },
                )
            },
            { assertEquals(emptyList(), validateLayout(stage.placer.placed)) },
            { assertEquals(emptyList(), fluidNetworkProblems(stage.placer.placed)) },
        )
    }

    /**
     * A shaft longer than the pipe's underground reach cannot be built as one run, and a lane has
     * no surface pipe in the row to split it into two: the port is left out so [FluidFeeder]
     * reports it, instead of two ends that never connect. The reach itself is exactly buildable.
     */
    @Test
    fun aShaftBeyondThePipeReachLeavesItsPortOut() =
        assertTableOf(PIPE_UNDERGROUND_RANGE to true, PIPE_UNDERGROUND_RANGE + 1 to false) {
            (length, fits) ->
            val port = Coordinate(30, 40)
            val lane = FluidLane.of(port.y - length - 1, listOf(port), LineSide.NORTH)
            val placer = LayoutPlacer(Area(0, 0, 60, 60), logistics)
            val lanes = FluidLanePlacer(placer, ImportExtension(), BeltEnd.CONSTANT_COMBINATOR)
            val reached =
                lanes.place(lanes.plan(lane, water), LineSide.NORTH, Io.INPUT, LaneOutlet.Output)
            val shaftEnd =
                placer.placed.filterIsInstance<PipeToGroundEntity>().singleOrNull {
                    it.area.topLeft == port
                }
            val junction = placer.entityAt(Coordinate(port.x, lane.laneRow))

            assertAll(
                { assertEquals(length, port.y - lane.shafts.single().first.y) },
                { assertEquals(if (fits) listOf(port) else emptyList(), reached) },
                { assertEquals(fits, shaftEnd != null) },
                // the lane itself is still built; only the port is missing its shaft
                { assertIs<PipeEntity>(junction) },
            )
        }

    /**
     * The mixed band: a 5-row band with the 5x5 machine on its top row and the 4x4 plant inset one
     * row, whose direct link hands the plate over and whose heavy oil arrives on the north belt.
     */
    private fun mixedBandRow(factoryTop: Int = 30): Row {
        val plate = production(ironPlateRecipe, Factory.FOUNDRY)
        val plant = mixedPlant()
        return Row(
            plannedRow =
                PlannedRow(
                    machines = listOf(plate, plant),
                    links = listOf(PlannedLink(0, ironPlate, flow = 0.1, producerIsLeft = true)),
                ),
            machines =
                listOf(
                    PlacedMachine(plate, FIRST_MACHINE_X, factoryTop),
                    PlacedMachine(plant, FIRST_MACHINE_X + 6, factoryTop + 1),
                ),
            bandHeight = 5,
            lanes =
                RowLanes(
                    factoryTop = factoryTop,
                    belts =
                        listOf(
                            RowBelt(
                                y = factoryTop - 2,
                                load = LaneLoad.full(ironOre),
                                direction = EAST,
                                io = Io.INPUT,
                                side = LineSide.NORTH,
                                slot = BeltSlot.NEAR,
                                sideLoadsTurn = false,
                            ),
                        ),
                ),
        )
    }

    /** The EMP of the mixed band: iron plate by link, heavy oil by lane, electrolyte out. */
    private fun mixedPlant() =
        production(
            Recipe(
                name = "mixed-band-electrolyte",
                ingredients = mapOf(ironPlate to 1.0, heavyOil to 1.0),
                result = mapOf(electrolyte to 1.0),
                time = 1.0,
                categories = setOf(Category.ELECTROMAGNETICS),
            ),
            Factory.ELECTROMAGNETIC_PLANT,
        )

    private fun mixedBandPlan(row: Row) =
        BlueprintPlan(
            target = electrolyte,
            rows = listOf(row.plannedRow),
            sources =
                listOf(
                    PlannedSource(ironOre, fluid = false),
                    PlannedSource(heavyOil, fluid = true),
                ),
            label = "mixed-band-fluid",
        )
}
