package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutBoard
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutNames
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.joinsAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.FluidFeeder
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineOutputPort
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.FIRST_MACHINE_X
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.LayoutStage
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.NORTH_MARGIN
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.Row
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowFluidLane
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlacer
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlanner
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.machineArea
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.fluidRowPlan
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.logistics
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.east
import de.bjrke.factorio.optimizer.common.core.model.south
import de.bjrke.factorio.optimizer.common.core.model.west
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.coal
import de.bjrke.factorio.optimizer.common.fixtures.coalLiquefactionRecipe
import de.bjrke.factorio.optimizer.common.fixtures.electrolyte
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.petroleum
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.steam
import de.bjrke.factorio.optimizer.common.fixtures.sulfurRecipe
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Which port the fluid feed reserves on a machine. A machine has several pipes (the chemical plant
 * has two corners on its input edge), but a fluid only ever needs one of them: the feed takes the
 * port the row can reach — the input edge facing the lanes above — and leaves the other corner
 * alone, so no inserter has to make room for a pipe that would feed nothing new.
 */
class BlueprintFluidFeederTest : BaseGameCtxTest() {

    private val boilPlan = fluidRowPlan(Factory.CHEMICAL_PLANT)

    /**
     * A bare stage for a plan, built without [Layout] so a test can place an obstacle between row
     * placement and the fluid pass. [failures] is shared by the row placer, router and feeder.
     */
    private class FluidStage(plan: BlueprintPlan) {
        val board =
            LayoutBoard(
                LayoutNames(
                    logistics.belt.identifier,
                    logistics.inserter.identifier,
                    InserterTier.LONG_HANDED_INSERTER.identifier,
                ),
                logistics.undergroundRange,
                logistics::fluidTemperature,
            )
        val failures = mutableListOf<LayoutIssue>()
        val imports = ImportExtension()
        val rowPlacer: RowPlacer
        val feeder: FluidFeeder

        init {
            val planner = RowPlanner(plan, logistics)
            rowPlacer = RowPlacer(board, plan, logistics, planner, failures)
            rowPlacer.placeAll()
            val stage = LayoutStage(board, plan, planner, rowPlacer, LayoutRouter(board, failures))
            feeder = FluidFeeder(stage, BeltEnd.CONSTANT_COMBINATOR, imports, failures)
        }
    }

    @Test
    fun aWaterChemicalPlantIsFedThroughExactlyOneTopCorner() {
        val layout = Layout(boilPlan)
        val machine = layout.machineEntities.single().area

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertEquals(
                    listOf(Coordinate(machine.x, machine.y - 1)),
                    layout.portPipes.keys.toList(),
                    "the chemical plant should be fed through one pipe, on its top-left corner",
                )
            },
            {
                assertEquals(
                    mapOf(Coordinate(machine.x, machine.y - 1) to petroleum),
                    layout.inputPipes,
                )
            },
            {
                assertEquals(
                    emptyMap(),
                    layout.outputPipes,
                    "nothing is drained from the input side",
                )
            },
        )
    }

    @Test
    fun aSecondFluidTakesTheOtherTopCornerAndStillOnePortEach() {
        val row =
            Layout(
                fluidRowPlan(Factory.CHEMICAL_PLANT, sulfurRecipe),
            )
        val machine = row.machineEntities.single().area
        val feed = row.portPipes

        assertAll(
            { assertEquals(emptyList(), row.failures) },
            // one port per fluid, both on the input edge the row reaches: the two top corners
            { assertEquals(2, feed.size, "each fluid needs exactly one port") },
            { assertEquals(setOf(water, petroleum), feed.values.toSet()) },
            { assertEquals(feed.keys.toSet(), row.inputPipes.keys) },
            {
                assertEquals(
                    setOf(
                        Coordinate(machine.x, machine.y - 1),
                        Coordinate(machine.x + 2, machine.y - 1),
                    ),
                    feed.keys,
                    "the two fluids should use the two top corners",
                )
            },
        )
    }

    @Test
    fun everyFluidMachineIsFedThroughOnePort() =
        assertTableOf(
            Factory.ASSEMBLING_MACHINE_2,
            Factory.ASSEMBLING_MACHINE_3,
            Factory.CHEMICAL_PLANT,
            Factory.BIOCHAMBER,
            Factory.FOUNDRY,
            Factory.CRYOGENIC_PLANT,
            Factory.OIL_REFINERY,
            Factory.ELECTROMAGNETIC_PLANT,
        ) { factory ->
            val layout = Layout(fluidRowPlan(factory))
            assertAll(
                {
                    assertEquals(
                        emptyList(),
                        layout.failures,
                        "$factory left a fluid unrouted",
                    )
                },
                {
                    assertEquals(
                        1,
                        layout.portPipes.size,
                        "$factory is fed through more than one port",
                    )
                },
                // the one port is on the machine's input side, where the row feeds from above
                {
                    assertEquals(
                        layout.portPipes.keys,
                        layout.inputPipes.keys,
                        "$factory is fed through an output port",
                    )
                },
            )
        }

    /**
     * A machine the port table does not name takes no fluid: the assembling machine 1 has no pipe
     * connection, and no generated plan pairs it with a fluid, so the feed reports the fluid
     * instead of guessing a side edge that a pipe there would not reach.
     */
    @Test
    fun aMachineWithoutAPortTableReportsItsFluid() {
        assertEquals(emptyList(), prototypeFluidPorts(Factory.ASSEMBLING_MACHINE_1))
        val layout = Layout(fluidRowPlan(Factory.ASSEMBLING_MACHINE_1))
        val machine = layout.machineEntities.single().area

        assertEquals(
            listOf(LayoutIssue("petroleum-gas to assembling-machine-1 (no fluid port)", machine)),
            layout.failures,
        )
    }

    /**
     * A synthetic fluid-output recipe for the electromagnetic plant, whose real electrolyte output
     * is a side port with no lane: the feed has to route it.
     */
    private fun electrolytePlan(): BlueprintPlan {
        val recipe =
            Recipe(
                name = "electrolyte",
                ingredients = mapOf(heavyOil to 1.0),
                result = mapOf(electrolyte to 1.0),
                time = 1.0,
                categories = setOf(Category.ELECTROMAGNETICS),
            )
        return BlueprintPlan(
            target = electrolyte,
            rows =
                listOf(
                    PlannedRow(
                        listOf(production(recipe, Factory.ELECTROMAGNETIC_PLANT)),
                    ),
                ),
            sources = listOf(PlannedSource(heavyOil, fluid = true)),
            label = "electrolyte",
        )
    }

    /**
     * Coal liquefaction takes and gives heavy oil, so its single row gets a drain and a feed lane.
     */
    private fun coalLiquefactionPlan(): BlueprintPlan =
        BlueprintPlan(
            target = heavyOil,
            rows =
                listOf(
                    PlannedRow(
                        listOf(production(coalLiquefactionRecipe, Factory.OIL_REFINERY, heavyOil)),
                    ),
                ),
            sources =
                listOf(
                    PlannedSource(coal, fluid = false),
                    PlannedSource(heavyOil, fluid = true),
                    PlannedSource(steam, fluid = true),
                ),
            label = "coal-liquefaction",
        )

    /**
     * A synthetic recipe with two fluid results on one machine: [target] and the other fluid. The
     * chemical plant's two south ports give each its own drain lane, so one port can be blocked
     * without touching the other; the electromagnetic plant's two side ports give neither a lane.
     */
    private fun twoFluidOutputPlan(
        factory: Factory = Factory.CHEMICAL_PLANT,
        category: Category = Category.CHEMISTRY,
        target: Material = heavyOil,
    ): BlueprintPlan {
        val recipe =
            Recipe(
                name = "heavy-oil-with-byproduct",
                ingredients = mapOf(water to 1.0),
                result = mapOf(heavyOil to 1.0, petroleum to 1.0),
                time = 1.0,
                categories = setOf(category),
            )
        return BlueprintPlan(
            target = target,
            rows =
                listOf(
                    PlannedRow(
                        listOf(production(recipe, factory, target)),
                    ),
                ),
            sources = listOf(PlannedSource(water, fluid = true)),
            label = target.name,
        )
    }

    /**
     * A non-target fluid output on a side port has no lane, but the machine still has to get rid of
     * it: the drain pass routes it from its own port to a marker that deletes it, so the output
     * tank never fills.
     */
    @Test
    fun aSideOutputOfANonTargetFluidIsDrained() {
        val stage =
            FluidStage(
                twoFluidOutputPlan(Factory.ELECTROMAGNETIC_PLANT, Category.ELECTROMAGNETICS),
            )
        stage.feeder.placeImports()
        val row = stage.rowPlacer.placedRows.single()
        val machine = row.machines.single()
        val port =
            assertNotNull(
                RowFluidLane().assignedPort(row, machine, petroleum, Io.OUTPUT),
                "the table assigns the byproduct no port",
            )
        stage.feeder.placeDrains()
        val pipes =
            stage.board.placed.filterIsInstance<Plumbing>().filter { it.material == petroleum }

        assertAll(
            { assertEquals(emptyList(), stage.failures) },
            {
                assertNotNull(
                    pipes.firstOrNull { it.area.topLeft == port },
                    "the byproduct's port has no drain pipe",
                )
            },
        )
    }

    /**
     * A side output port the layout already covers cannot be drained: the drain pass reports it so
     * the machine is not left silently stalled by a full output tank.
     */
    @Test
    fun aBlockedSideOutputOfANonTargetFluidIsReported() {
        val stage =
            FluidStage(
                twoFluidOutputPlan(Factory.ELECTROMAGNETIC_PLANT, Category.ELECTROMAGNETICS),
            )
        val row = stage.rowPlacer.placedRows.single()
        val machine = row.machines.single()
        val port =
            assertNotNull(
                RowFluidLane().assignedPort(row, machine, petroleum, Io.OUTPUT),
                "the table assigns the byproduct no port",
            )
        assertTrue(stage.board.isFree(port), "$port is already taken")
        stage.board.placeBelt(port, ironPlate, EAST)
        stage.feeder.placeImports()
        stage.feeder.placeDrains()

        assertEquals(
            listOf(
                LayoutIssue(
                    "petroleum-gas from electromagnetic-plant (output port blocked)",
                    machine.machineArea(row),
                ),
            ),
            stage.failures,
        )
    }

    /**
     * A machine with fewer fluid ports than the recipe takes can only reach the ports it has. The
     * catalog no longer pairs such a machine with a recipe, but a plan built without it must not
     * lose the second fluid silently: it is reported like a lane that found no room.
     */
    @Test
    fun aFluidInputWithNoAssignedPortIsReported() {
        val recipe =
            Recipe(
                name = "two-fluid-inputs",
                ingredients = mapOf(heavyOil to 1.0, water to 1.0),
                result = mapOf(electrolyte to 1.0),
                time = 1.0,
                categories = setOf(Category.CHEMISTRY),
            )
        val stage =
            FluidStage(
                BlueprintPlan(
                    target = electrolyte,
                    rows =
                        listOf(
                            PlannedRow(
                                listOf(
                                    production(recipe, Factory.ASSEMBLING_MACHINE_2, electrolyte),
                                ),
                            ),
                        ),
                    sources =
                        listOf(
                            PlannedSource(heavyOil, fluid = true),
                            PlannedSource(water, fluid = true),
                        ),
                    label = "two-fluid-inputs",
                ),
            )
        stage.feeder.placeImports()
        val row = stage.rowPlacer.placedRows.single()
        val machine = row.machines.single()

        assertEquals(
            listOf(
                LayoutIssue(
                    "water to assembling-machine-2 (no fluid lane)",
                    machine.machineArea(row),
                ),
            ),
            stage.failures,
        )
    }

    /**
     * The target is the machine's second fluid result, so the table gives it the second output
     * port. A side port has no lane, and the marker has to leave through the target's own port: the
     * first output port carries the byproduct, so a pipe there would drain the wrong fluid.
     */
    @Test
    fun aTargetThatIsTheSecondFluidOutputIsDrainedThroughItsOwnPort() {
        val stage =
            FluidStage(
                twoFluidOutputPlan(
                    Factory.ELECTROMAGNETIC_PLANT,
                    Category.ELECTROMAGNETICS,
                    target = petroleum,
                ),
            )
        assertEquals(emptyList(), stage.failures)
        val row = stage.rowPlacer.placedRows.single()
        val machine = row.machines.single()
        val own =
            assertNotNull(
                RowFluidLane().assignedPort(row, machine, petroleum, Io.OUTPUT),
                "the table assigns the target no port",
            )
        val first =
            assertNotNull(blueprintMachineOutputPort(Factory.ELECTROMAGNETIC_PLANT)).let {
                Coordinate(machine.left + it.tile.x, row.factoryTop + it.tile.y)
            }
        stage.feeder.placeImports()
        stage.feeder.placeDrains()
        val pipes =
            stage.board.placed.filterIsInstance<Plumbing>().filter { it.material == petroleum }

        assertAll(
            { assertEquals(emptyList(), stage.failures) },
            {
                assertNotNull(
                    pipes.firstOrNull { it.area.topLeft == own },
                    "no pipe on the target's own output port",
                )
            },
            {
                assertNull(
                    pipes.firstOrNull { it.area.topLeft == first },
                    "the target drained through the byproduct's port",
                )
            },
        )
    }

    /**
     * A lane that cannot place leaves its machine input unfed. The feed reports it instead of
     * silently routing around the lane.
     */
    @Test
    fun aBlockedLaneReportsItsFluidInsteadOfRoutingIt() {
        val stage = FluidStage(fluidRowPlan(Factory.CHEMICAL_PLANT))
        assertEquals(emptyList(), stage.failures)
        // the north lane row of the single chemical plant, where its only port lane would run
        stage.board.placeBelt(Coordinate(FIRST_MACHINE_X, NORTH_MARGIN - 3), ironPlate, EAST)
        stage.feeder.placeImports()
        val row = stage.rowPlacer.placedRows.single()

        assertEquals(
            listOf(
                LayoutIssue(
                    "petroleum-gas to chemical-plant (no fluid lane)",
                    row.machines.single().machineArea(row),
                ),
            ),
            stage.failures,
        )
    }

    /**
     * A drain shaft the lane cannot place leaves the machine's fluid output undrained. The feed
     * reports the port instead of leaving a silent stub, like an unfed input.
     */
    @Test
    fun aSkippedDrainLaneReportsItsFluid() {
        val stage = FluidStage(twoFluidOutputPlan())
        val row = stage.rowPlacer.placedRows.single()
        val machine = row.machines.single()
        // petroleum gas is the second fluid result, so it drains through the second south port
        val port = Coordinate(machine.left + 2, row.factoryTop + 3)
        assertTrue(stage.board.isFree(port), "$port is already taken")
        stage.board.placeBelt(port, ironPlate, EAST)
        stage.feeder.placeImports()

        assertEquals(
            listOf(
                LayoutIssue(
                    "petroleum-gas from chemical-plant (no fluid lane)",
                    machine.machineArea(row),
                ),
            ),
            stage.failures,
        )
    }

    /**
     * A drain lane that finds no room leaves the machine's fluid output undrained. The feed reports
     * the port, like a skipped shaft: this is the whole-lane failure the old drain-lane error
     * named.
     */
    @Test
    fun aDrainLaneThatFindsNoRoomReportsItsFluid() {
        val stage = FluidStage(twoFluidOutputPlan())
        val row = stage.rowPlacer.placedRows.single()
        val machine = row.machines.single()
        // the petroleum lane is the second south lane, one junction at its port's column
        val junction =
            Coordinate(machine.left + 2, RowFluidLane().laneRow(row, LineSide.SOUTH, depth = 1))
        assertTrue(stage.board.isFree(junction), "$junction is already taken")
        stage.board.placeBelt(junction, ironPlate, EAST)
        stage.feeder.placeImports()

        assertEquals(
            listOf(
                LayoutIssue(
                    "petroleum-gas from chemical-plant (no fluid lane)",
                    machine.machineArea(row),
                ),
            ),
            stage.failures,
        )
    }

    /**
     * A drain lane joins its feed lane east of the row. When a route already owns that east tile,
     * the link has to leave the far side of the tail; with every surface exit of that start closed
     * it dives on its first step, and the tunnel mouth still has to face the tail.
     */
    @Test
    fun aDrainLinkLeavesFromTheFarSideWhenTheEastTileIsTaken() {
        val stage = FluidStage(coalLiquefactionPlan())
        stage.feeder.placeImports()
        assertEquals(emptyList(), stage.failures)
        val row = stage.rowPlacer.placedRows.single()
        // the heavy oil drains through the south lane, the row's only output lane for it
        val tail = heavyOilDrainTail(stage, row)
        val start = tail.south()
        // a belt closes the direct east exit, so the link must start below the tail; its other
        // surface exits go too, so the first step down has to dive under them
        for (exit in listOf(tail.east(), start.west(), start.east(), start.south())) {
            assertTrue(stage.board.isFree(exit), "$exit is already taken")
            stage.board.placeBelt(exit, ironPlate, EAST)
        }
        stage.feeder.connectLanes()
        val link =
            assertIs<PipeToGroundEntity>(
                stage.board.entityAt(start),
                "the link did not dive from the far-side start",
            )

        assertAll(
            { assertEquals(emptyList(), stage.failures) },
            { assertTrue(link.joinsAt(tail), "the link does not join the drain tail: $link") },
        )
    }

    /**
     * A drain tail with no free side to start on leaves its fluid with no link. The feed reports it
     * instead of dropping the connection silently. The tail's north side is its own shaft, so the
     * east and south sides are the only starts left.
     */
    @Test
    fun aDrainTailWithEveryStartTakenReportsItsFluid() {
        val stage = FluidStage(coalLiquefactionPlan())
        stage.feeder.placeImports()
        assertEquals(emptyList(), stage.failures)
        val row = stage.rowPlacer.placedRows.single()
        val tail = heavyOilDrainTail(stage, row)
        for (exit in listOf(tail.east(), tail.south())) {
            assertTrue(stage.board.isFree(exit), "$exit is already taken")
            stage.board.placeBelt(exit, ironPlate, EAST)
        }
        stage.feeder.connectLanes()

        assertEquals(
            listOf(
                LayoutIssue(
                    "${heavyOil.name} from its drain lane (output is blocked)",
                    tail.area().grow(1),
                ),
            ),
            stage.failures,
        )
    }

    /** The eastmost pipe of [heavyOil] south of [row]: the end of its drain lane. */
    private fun heavyOilDrainTail(stage: FluidStage, row: Row): Coordinate =
        assertNotNull(
                stage.board.placed
                    .filterIsInstance<PipeEntity>()
                    .filter { it.material == heavyOil && it.area.y > row.factoryBottom }
                    .maxByOrNull { it.area.x },
                "no heavy-oil drain pipe south of the row",
            )
            .area
            .topLeft

    /**
     * The marker starts next to the output port when that row is free, which makes the route the
     * trivial two-tile case every other target-output test sees. With the port row claimed, the
     * marker moves off it and the pipe has to route back.
     */
    @Test
    fun aTargetOutputLeavesThePortRowWhenTheMarkerCannotSitBesideIt() {
        val stage = FluidStage(electrolytePlan())
        assertEquals(emptyList(), stage.failures)
        val row = stage.rowPlacer.placedRows.single()
        val machine = row.machines.single()
        val portTile =
            assertNotNull(
                RowFluidLane().assignedPort(row, machine, electrolyte, Io.OUTPUT),
                "the table assigns the target no port",
            )
        stage.imports.markerRows += portTile.y
        stage.feeder.placeImports()
        stage.feeder.placeDrains()
        val pipes =
            stage.board.placed.filterIsInstance<Plumbing>().filter { it.material == electrolyte }

        assertAll(
            { assertEquals(emptyList(), stage.failures) },
            {
                assertNotNull(
                    pipes.firstOrNull { it.area.topLeft == portTile },
                    "no pipe on the output port",
                )
            },
            {
                assertNotNull(
                    pipes.firstOrNull { it.area.x == portTile.x - 1 && it.area.y != portTile.y },
                    "the marker source stayed on the port row",
                )
            },
        )
    }
}
