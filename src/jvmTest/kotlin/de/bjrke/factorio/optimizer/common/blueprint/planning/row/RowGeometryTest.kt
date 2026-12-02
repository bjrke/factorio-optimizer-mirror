package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.logistics
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuit
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.batteryRecipe
import de.bjrke.factorio.optimizer.common.fixtures.castingIronRecipe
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
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RowGeometryTest : BaseGameCtxTest() {

    @Test
    fun aPlainRowKeepsItsMachinesTouching() {
        val plan =
            BlueprintPlan(
                target = gear,
                rows = listOf(PlannedRow.copies(production(ironGearWheelRecipe), 3)),
                sources = listOf(PlannedSource(ironPlate, fluid = false)),
                label = "iron-gear-wheel",
            )

        val row = plannedRows(plan).single()

        assertAll(
            { assertEquals(FIRST_MACHINE_X, row.left) },
            // the box spans the whole row: three touching three-wide machines
            { assertEquals(9, row.box.width) },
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
        val row = plannedRows(plan).single()
        assertAll(
            { assertEquals(FIRST_MACHINE_X, row.left) },
            // three wide machines plus the separating column before the last one
            { assertEquals(10, row.box.width) },
            {
                assertEquals(
                    listOf(FIRST_MACHINE_X, FIRST_MACHINE_X + 4, FIRST_MACHINE_X + 7),
                    row.machines.map { it.left },
                )
            },
            // the row ends at the last machine, not at the separating column before it
            { assertEquals(FIRST_MACHINE_X + 9, row.right) },
        )
    }

    /**
     * Each machine carries its own top, footprint and box, so the row band's height is its tallest
     * machine's and never one machine's reference footprint.
     */
    @Test
    fun everyMachineCarriesItsOwnBox() {
        val plan =
            BlueprintPlan(
                target = gear,
                rows = listOf(PlannedRow.copies(production(ironGearWheelRecipe), 3)),
                sources = listOf(PlannedSource(ironPlate, fluid = false)),
                label = "iron-gear-wheel",
            )

        val row = plannedRows(plan).single()

        assertAll(
            { assertEquals(row.machines.maxOf { it.size.height }, row.bandHeight) },
            {
                assertEquals(
                    emptyList(),
                    row.machines.filterNot { it.top == row.factoryTop },
                    "a machine does not start on the row band's top",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    row.machines.filterNot { it.size == it.production.factory.size },
                    "a machine does not carry its own factory footprint",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    row.machines.filterNot { machine ->
                        machine.area ==
                            Area(
                                machine.left,
                                machine.top,
                                machine.size.width,
                                machine.size.height,
                            )
                    },
                    "a machine's area is not its own box",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    row.machines.filterNot { it.right == it.left + it.size.width - 1 },
                    "a machine's right edge is not its last column",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    row.machines.filterNot { it.bottom == it.top + it.size.height - 1 },
                    "a machine's bottom edge is not its last row",
                )
            },
            { assertEquals(row.machines.maxOf { it.right }, row.right, "the row ends early") },
        )
    }

    /**
     * A row of differently sized machines, planned from a hand-built plan so the geometry is pinned
     * independently of the band search: the tall machine fills the band, the short one stays inside
     * it, and the linked gap keeps its column. Only the geometry is checked; the inserters are
     * P3b2.
     */
    @Test
    fun aMixedSizeRowKeepsEveryMachineInItsBand() {
        val foundry = production(castingIronRecipe, Factory.FOUNDRY)
        val gears = production(ironGearWheelRecipe)
        val plan =
            BlueprintPlan(
                target = gear,
                rows =
                    listOf(
                        PlannedRow(
                            machines = listOf(foundry, gears),
                            links =
                                listOf(
                                    PlannedLink(0, ironPlate, flow = 0.1, producerIsLeft = true),
                                ),
                        ),
                    ),
                sources = emptyList(),
                label = "mixed-footprint",
            )

        val row = plannedRows(plan).single()
        val product = row.belts.single()

        assertAll(
            { assertEquals(5, row.bandHeight) },
            { assertEquals(listOf(5, 3), row.machines.map { it.size.height }) },
            {
                assertEquals(
                    row.factoryTop,
                    row.machines[0].top,
                    "the tall machine does not fill the band",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    row.machines.filterNot {
                        it.top >= row.factoryTop && it.bottom <= row.factoryBottom
                    },
                    "a machine is outside its band",
                )
            },
            { assertEquals(row.factoryTop + 4, row.factoryBottom) },
            { assertEquals(LineSide.SOUTH, product.side) },
            { assertEquals(BeltSlot.NEAR, product.slot) },
            { assertEquals(row.factoryBottom + 2, product.y) },
            // the linked gap keeps a column between the two machine boxes
            { assertEquals(row.machines[0].left + 6, row.machines[1].left) },
            { assertEquals(row.machines[1].right, row.right) },
        )
    }

    /**
     * A band handed in already fitted: every machine sits on its own offset, and the row's height,
     * extent and lane read from the band, not from the first machine's footprint. The shape solver
     * picks those offsets, so this pins the geometry the inserter stage will read.
     */
    @Test
    fun aHandFittedBandSizesItselfFromTheTallestMachine() {
        val foundry = production(castingIronRecipe, Factory.FOUNDRY)
        val gears = production(ironGearWheelRecipe)
        val factoryTop = 30
        val machines =
            listOf(
                PlacedMachine(foundry, FIRST_MACHINE_X, factoryTop),
                PlacedMachine(gears, FIRST_MACHINE_X + 6, factoryTop + 2),
            )
        val row =
            Row(
                plannedRow =
                    PlannedRow(
                        machines = listOf(foundry, gears),
                        links =
                            listOf(PlannedLink(0, ironPlate, flow = 0.1, producerIsLeft = true)),
                    ),
                machines = machines,
                bandHeight = 5,
                lanes =
                    RowLanes(
                        factoryTop = factoryTop,
                        belts =
                            listOf(
                                RowBelt(
                                    y = factoryTop + 6,
                                    load = LaneLoad.full(gear),
                                    direction = EAST,
                                    io = Io.OUTPUT,
                                    side = LineSide.SOUTH,
                                    slot = BeltSlot.NEAR,
                                    sideLoadsTurn = false,
                                ),
                            ),
                    ),
            )

        assertAll(
            { assertEquals(factoryTop, row.machines[0].top) },
            { assertEquals(factoryTop + 2, row.machines[1].top) },
            { assertEquals(5, row.height) },
            { assertEquals(factoryTop + 4, row.factoryBottom) },
            { assertEquals(factoryTop + 5, row.inserterRow(LineSide.SOUTH)) },
            { assertEquals(row.factoryBottom + 2, row.belts.single().y) },
            { assertEquals(BeltSlot.NEAR, row.belts.single().slot) },
            { assertEquals(FIRST_MACHINE_X + 6, row.machines[1].left) },
            { assertEquals(row.machines[1].right, row.right) },
            {
                assertTrue(
                    row.box.contains(row.machines[0].area),
                    "the tall machine is outside ${row.box}",
                )
            },
            {
                assertTrue(
                    row.box.contains(row.machines[1].area),
                    "the short machine is outside ${row.box}",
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

        val row = plannedRows(plan).single()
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

        val row = plannedRows(plan).single()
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

        val product = plannedRows(plan).single().belts.single { it.io == Io.OUTPUT }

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

        val row = plannedRows(plan).single()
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

        val row = plannedRows(plan).single()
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

        val targetRow = plannedRows(plan).single { it.plannedRow == target }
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
    private fun plannedRows(plan: BlueprintPlan): List<Row> {
        return RowPlanner(plan, logistics).planRows(mutableListOf())
    }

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
        val rows = RowPlanner(plan, logistics).planRows(mutableListOf())
        val placer = LayoutPlacer(placerArea(rows), logistics)
        placeRows(placer, rows, mutableListOf())

        val row = rows.single()

        val laneRows =
            row.belts.map { it.y } +
                listOf(row.inserterRow(LineSide.NORTH), row.inserterRow(LineSide.SOUTH))
        assertAll(
            { assertEquals(0, placer.bounds.x, "the board does not start at the origin") },
            { assertEquals(0, placer.bounds.y, "the board does not start at the origin") },
            {
                assertTrue(
                    placer.bounds.endX > row.right && placer.bounds.endY > row.factoryBottom,
                    "the board does not reach past the machines",
                )
            },
            {
                assertTrue(
                    laneRows.all { it in placer.bounds.y until placer.bounds.endY },
                    "a lane or inserter row is outside ${placer.bounds}: $laneRows",
                )
            },
            {
                assertTrue(
                    placer.placed.size > row.machines.size,
                    "the board holds only machines",
                )
            },
        )
    }
}
