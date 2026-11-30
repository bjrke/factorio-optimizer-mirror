package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutNames
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.logistics
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuit
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.batteryRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperCableRecipe
import de.bjrke.factorio.optimizer.common.fixtures.electricEngineUnitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.engineUnit
import de.bjrke.factorio.optimizer.common.fixtures.engineUnitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.fluoroketoneHot
import de.bjrke.factorio.optimizer.common.fixtures.flyingRobotFrame
import de.bjrke.factorio.optimizer.common.fixtures.flyingRobotFrameRecipe
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateRecipe
import de.bjrke.factorio.optimizer.common.fixtures.pipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.quantumProcessorRecipe
import de.bjrke.factorio.optimizer.common.fixtures.splitter
import de.bjrke.factorio.optimizer.common.fixtures.splitterRecipe
import de.bjrke.factorio.optimizer.common.fixtures.steelPlate
import de.bjrke.factorio.optimizer.common.fixtures.transportBelt
import de.bjrke.factorio.optimizer.common.fixtures.transportBeltRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RowPlacerTest : BaseGameCtxTest() {

    @Test
    fun aPlainRowKeepsItsMachinesTouching() {
        val plan =
            BlueprintPlan(
                target = gear,
                rows = listOf(PlannedRow.copies(production(ironGearWheelRecipe), 3)),
                sources = listOf(PlannedSource(ironPlate, fluid = false)),
                label = "iron-gear-wheel",
            )

        val row = place(plan).single()

        assertAll(
            { assertEquals(FIRST_MACHINE_X, row.left) },
            { assertEquals(3, row.width) },
            {
                assertEquals(
                    listOf(FIRST_MACHINE_X, FIRST_MACHINE_X + 3, FIRST_MACHINE_X + 6),
                    row.machines.map { it.left },
                )
            },
        )
    }

    @Test
    fun aLonePlantReservesBothSideColumns() {
        val quantum =
            production(
                quantumProcessorRecipe,
                Factory.ELECTROMAGNETIC_PLANT,
                material = fluoroketoneHot,
            )
        val gear = production(ironGearWheelRecipe)
        val cable = production(copperCableRecipe, Factory.ELECTROMAGNETIC_PLANT)

        assertAll(
            // first: only the east neighbour needs a gap
            { assertEquals(setOf(0), sidePortGaps(listOf(quantum, gear))) },
            // last: only the west neighbour needs a gap
            { assertEquals(setOf(0), sidePortGaps(listOf(gear, quantum))) },
            // middle: both neighbours need a gap (after index 0 and after index 1)
            { assertEquals(setOf(0, 1), sidePortGaps(listOf(gear, quantum, gear))) },
            // the plant's side boxes exist even when its recipe uses no fluid
            { assertEquals(setOf(0), sidePortGaps(listOf(cable, gear))) },
            // two plants are the band search's concern, not a lone-plant gap
            { assertEquals(emptySet(), sidePortGaps(listOf(quantum, quantum))) },
        )
    }

    @Test
    fun onlyALinkedGapGetsASeparatingColumn() {
        val gearMachine = production(ironGearWheelRecipe)
        val plateMachine = production(ironPlateRecipe)
        val plan =
            BlueprintPlan(
                target = gear,
                rows =
                    listOf(
                        PlannedRow(
                            machines = listOf(gearMachine, plateMachine, plateMachine),
                            links =
                                listOf(
                                    PlannedLink(0, ironPlate, flow = 0.1, producerIsLeft = false),
                                ),
                        ),
                    ),
                sources = listOf(PlannedSource(ironOre, fluid = false)),
                label = "iron-gear-wheel",
            )
        val row = place(plan).single()
        assertAll(
            { assertEquals(FIRST_MACHINE_X, row.left) },
            { assertEquals(3, row.width) },
            {
                assertEquals(
                    listOf(FIRST_MACHINE_X, FIRST_MACHINE_X + 4, FIRST_MACHINE_X + 7),
                    row.machines.map { it.left },
                )
            },
        )
    }

    @Test
    fun aLinkOnlyRemovesTheInputsItActuallyReaches() {
        val advanced = production(advancedCircuitRecipe)
        val circuit = production(electronicCircuitRecipe)
        val cable = production(copperCableRecipe)
        val plan =
            BlueprintPlan(
                target = advancedCircuit,
                rows =
                    listOf(
                        PlannedRow(
                            machines = listOf(advanced, circuit, cable),
                            links =
                                listOf(
                                    PlannedLink(
                                        0,
                                        electronicCircuit,
                                        flow = 0.1,
                                        producerIsLeft = false,
                                    ),
                                    PlannedLink(1, copperCable, flow = 0.1, producerIsLeft = false),
                                ),
                        ),
                    ),
                sources = emptyList(),
                label = "advanced-circuit",
            )

        val row = place(plan).single()
        val inputs = row.belts.filter { it.io == Io.INPUT }.map { it.material }

        // the electronic circuit is inserted into the advanced circuit, but the cable link only
        // reaches the circuit machine; the advanced circuit still needs a cable belt lane
        assertAll(
            { assertTrue(copperCable in inputs, inputs.toString()) },
            { assertFalse(row.belts.any { it.io == Io.OUTPUT && it.material == copperCable }) },
        )
    }

    @Test
    fun bothInputsShareOneFeedBelt() {
        val plan =
            BlueprintPlan(
                target = electronicCircuit,
                rows = listOf(PlannedRow.copies(production(electronicCircuitRecipe), 1)),
                sources =
                    listOf(
                        PlannedSource(copperCable, fluid = false),
                        PlannedSource(ironPlate, fluid = false),
                    ),
                label = "electronic-circuit",
            )

        val row = place(plan).single()
        val input = row.belts.single { it.io == Io.INPUT }

        assertAll(
            { assertEquals(setOf(copperCable, ironPlate), input.materials) },
            { assertEquals(LineSide.NORTH, input.side) },
            { assertEquals(row.factoryTop - 2, input.y) },
            { assertEquals(row.factoryBottom + 2, row.belts.single { it.io == Io.OUTPUT }.y) },
        )
    }

    @Test
    fun aProductBeltFillsTheLaneFartherFromItsInserters() {
        val plan =
            BlueprintPlan(
                target = electronicCircuit,
                rows = listOf(PlannedRow.copies(production(electronicCircuitRecipe), 1)),
                sources =
                    listOf(
                        PlannedSource(copperCable, fluid = false),
                        PlannedSource(ironPlate, fluid = false),
                    ),
                label = "electronic-circuit",
            )

        val product = place(plan).single().belts.single { it.io == Io.OUTPUT }

        // the product lane is south of its machines, so the inserters sit north of it and drop on
        // its south (right) lane
        assertAll(
            { assertEquals(LineSide.SOUTH, product.side) },
            { assertNull(product.load.left, "the near lane must stay free") },
            { assertEquals(electronicCircuit, product.load.right) },
        )
    }

    @Test
    fun theInputRankingIgnoresProductivity() {
        // productivity doubles the transport-belt output, but not its iron plate and gear inputs;
        // the gear lane therefore still ranks below the splitter's circuit lane
        val plan =
            BlueprintPlan(
                target = splitter,
                rows =
                    listOf(
                        PlannedRow(
                            machines =
                                listOf(
                                    production(transportBeltRecipe, productivity = 1.0),
                                    production(splitterRecipe),
                                ),
                            links =
                                listOf(
                                    PlannedLink(
                                        gap = 0,
                                        material = transportBelt,
                                        flow = 0.1,
                                        producerIsLeft = true,
                                    ),
                                ),
                        ),
                    ),
                sources =
                    listOf(
                        PlannedSource(ironPlate, fluid = false),
                        PlannedSource(gear, fluid = false),
                        PlannedSource(electronicCircuit, fluid = false),
                    ),
                label = "productivity-ranking",
            )

        val row = place(plan).single()
        val inputs = row.belts.filter { it.io == Io.INPUT }

        assertAll(
            // the busiest input keeps a full belt; the two slower ones share a lane pair
            { assertEquals(setOf(ironPlate), inputs.single { !it.isMixed }.materials) },
            {
                assertEquals(setOf(gear, electronicCircuit), inputs.single { it.isMixed }.materials)
            },
        )
    }

    @Test
    fun aBandRanksLanesByConsumptionRateNotRawAmount() {
        // both recipes take two source items per craft, but the gear machine's 1 s craft makes
        // its iron-plate lane 2.5/s while the engine machine's 10 s craft makes the pipe lane
        // only 0.25/s, so the iron plate lane is the busier one
        val plan =
            BlueprintPlan(
                target = engineUnit,
                rows =
                    listOf(
                        PlannedRow(
                            machines =
                                listOf(
                                    production(ironGearWheelRecipe),
                                    production(engineUnitRecipe),
                                ),
                            links =
                                listOf(
                                    PlannedLink(
                                        gap = 0,
                                        material = gear,
                                        flow = 0.1,
                                        producerIsLeft = true,
                                    ),
                                ),
                        ),
                    ),
                sources =
                    listOf(
                        PlannedSource(ironPlate, fluid = false),
                        PlannedSource(pipe, fluid = false),
                        PlannedSource(steelPlate, fluid = false),
                    ),
                label = "band",
            )

        val row = place(plan).single()
        val inputs = row.belts.filter { it.io == Io.INPUT }

        assertAll(
            { assertEquals(setOf(ironPlate), inputs.single { !it.isMixed }.materials) },
            { assertEquals(setOf(pipe, steelPlate), inputs.single { it.isMixed }.materials) },
        )
    }

    @Test
    fun aFullSidePairsTwoInputsIntoAMixedBelt() {
        val steelPlateRecipe =
            Recipe(
                name = "steel-plate",
                ingredients = mapOf(ironPlate to 5.0),
                result = mapOf(steelPlate to 1.0),
                time = 1.0,
                categories = setOf(Category.CRAFTING),
            )
        val target = PlannedRow.copies(production(flyingRobotFrameRecipe), 1)
        val circuit = PlannedRow.copies(production(electronicCircuitRecipe), 1)
        val battery = PlannedRow.copies(production(batteryRecipe), 1)
        val electricEngine = PlannedRow.copies(production(electricEngineUnitRecipe), 1)
        val steel = PlannedRow.copies(production(steelPlateRecipe), 1)
        val plan =
            BlueprintPlan(
                target = flyingRobotFrame,
                rows = listOf(target, circuit, battery, electricEngine, steel),
                sources = emptyList(),
                label = "flying-robot-frame",
            )

        val targetRow = place(plan).single { it.plannedRow == target }
        val inputs = targetRow.belts.filter { it.io == Io.INPUT }
        val mixed = inputs.filter { it.isMixed }

        assertAll(
            {
                assertEquals(
                    4,
                    inputs.flatMapTo(mutableSetOf()) { it.materials }.size,
                    "every target input keeps a lane",
                )
            },
            { assertNotNull(mixed.firstOrNull(), "no mixed belt") },
            {
                assertEquals(
                    emptyList(),
                    mixed.filter { it.materials.size != 2 },
                    "a mixed belt carries exactly two materials",
                )
            },
        )
    }

    /** The planned row stage: the machine geometry, before any board exists. */
    private fun planRows(plan: BlueprintPlan): List<Row> {
        val planner = RowPlanner(plan, logistics)
        return RowPlacer(plan, logistics, planner, names()).plan()
    }

    private fun place(plan: BlueprintPlan): List<Row> = planRows(plan)

    private fun names() =
        LayoutNames(
            logistics.belt.identifier,
            logistics.inserter.identifier,
            InserterTier.LONG_HANDED_INSERTER.identifier,
        )

    /**
     * The plan carries only machine geometry, so the board takes its size from the machine boxes;
     * the lanes and inserters placed afterwards must still fit inside the routing margin.
     */
    @Test
    fun theBoardCoversTheMachineRowsAndTheLaneRows() {
        val plan =
            BlueprintPlan(
                target = gear,
                rows = listOf(PlannedRow.copies(production(ironGearWheelRecipe), 3)),
                sources = listOf(PlannedSource(ironPlate, fluid = false)),
                label = "iron-gear-wheel",
            )
        val planner = RowPlanner(plan, logistics)
        val placer = RowPlacer(plan, logistics, planner, names())
        val rows = placer.plan()
        val row = rows.single()
        val board = placer.board(rows, 9, logistics::fluidTemperature)
        placer.place(rows, board)

        val laneRows =
            row.belts.map { it.y } +
                listOf(row.inserterRow(LineSide.NORTH), row.inserterRow(LineSide.SOUTH))
        assertAll(
            { assertEquals(0, board.bounds.x, "the board does not start at the origin") },
            { assertEquals(0, board.bounds.y, "the board does not start at the origin") },
            {
                assertTrue(
                    board.bounds.endX > row.right && board.bounds.endY > row.factoryBottom,
                    "the board does not reach past the machines",
                )
            },
            {
                assertTrue(
                    laneRows.all { it in board.bounds.y until board.bounds.endY },
                    "a lane or inserter row is outside ${board.bounds}: $laneRows",
                )
            },
            {
                assertTrue(
                    board.placed.size > row.machines.size,
                    "the board holds only machines",
                )
            },
        )
    }
}
