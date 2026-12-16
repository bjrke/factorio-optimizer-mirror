package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.logistics
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.castingIronRecipe
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateSmeltingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

/** A link flow one direct inserter carries. */
private val ONE_INSERTER = logistics.inserterThroughput()

/** A link flow that needs two direct inserters. */
private val TWO_INSERTERS = logistics.inserterThroughput() * 1.5

/** A link flow that needs three direct inserters. */
private val THREE_INSERTERS = logistics.inserterThroughput() * 2.5

/**
 * Where the inserters of a row end up: the machine inserter placer reads each belt's row from the
 * solved shape, and the band interface placer reads the band rows the two machine bodies share.
 */
class RowPlacementTest : BaseGameCtxTest() {

    /**
     * A 5x5 machine and a 3x3 one in one band: the short machine is inset from the band bottom, so
     * its near product belt is two rows below the band and only a long inserter on the band's own
     * last row reaches both ends.
     */
    @Test
    fun anInsetMachineTakesItsProductFromTheBandRow() {
        val failures = mutableListOf<LayoutIssue>()
        val plan =
            BlueprintPlan(
                target = gear,
                rows = listOf(castingGearRow(ONE_INSERTER)),
                sources = emptyList(),
                label = "mixed-footprint",
            )
        val row = rowOf(plan, failures)
        val placer = place(row, failures)

        val gears = row.machines[1]
        val product = row.belts.single()
        val productInserters =
            placer.placed.filterIsInstance<InserterEntity>().filter {
                it.area.x in gears.left..gears.right
            }
        val band = RowBand(row.factoryTop, row.factoryBottom)

        assertAll(
            { assertEquals(emptyList(), failures) },
            { assertEquals(5, row.bandHeight) },
            { assertEquals(row.factoryTop, gears.top, "the 3x3 machine is not inset in the band") },
            { assertEquals(BeltSlot.NEAR, product.slot) },
            { assertEquals(row.factoryBottom + 2, product.y) },
            {
                assertEquals(
                    SlotReach(row.factoryBottom, long = true),
                    reachSlot(gears.top, gears.size.height, band, LineSide.SOUTH, product.slot),
                )
            },
            {
                assertEquals(
                    emptyList(),
                    productInserters.filterNot { it.long && it.area.y == row.factoryBottom },
                    productInserters.toString(),
                )
            },
            { assertNotNull(productInserters.firstOrNull(), "no product inserter") },
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
        )
    }

    /**
     * A far belt of a machine inset from the band bottom: only a long inserter on the row edge
     * reaches the far lane and the machine's last row.
     */
    @Test
    fun anInsetMachineTakesAFarBeltFromTheRowEdge() {
        val foundry = production(castingIronRecipe, Factory.FOUNDRY)
        val gears = production(ironGearWheelRecipe)
        val top = 30
        val band = RowBand(top, top + 4)
        val row =
            Row(
                plannedRow = castingGearRow(ONE_INSERTER),
                machines =
                    listOf(
                        PlacedMachine(foundry, FIRST_MACHINE_X, top),
                        PlacedMachine(gears, FIRST_MACHINE_X + 6, top + 1),
                    ),
                bandHeight = band.height,
                lanes =
                    RowLanes(
                        factoryTop = top,
                        belts =
                            listOf(
                                RowBelt(
                                    y = band.bottom + 3,
                                    load = LaneLoad.full(gear),
                                    direction = EAST,
                                    io = Io.OUTPUT,
                                    side = LineSide.SOUTH,
                                    slot = BeltSlot.FAR,
                                    sideLoadsTurn = false,
                                ),
                            ),
                    ),
            )
        val placer = place(row, mutableListOf())

        val placed = row.machines[1]
        val productInserters =
            placer.placed.filterIsInstance<InserterEntity>().filter {
                it.area.x in placed.left..placed.right
            }

        assertAll(
            {
                assertEquals(
                    SlotReach(band.bottom + 1, long = true),
                    reachSlot(placed.top, placed.size.height, band, LineSide.SOUTH, BeltSlot.FAR),
                )
            },
            {
                assertEquals(
                    emptyList(),
                    productInserters.filterNot { it.long && it.area.y == band.bottom + 1 },
                    productInserters.toString(),
                )
            },
            { assertNotNull(productInserters.firstOrNull(), "no product inserter") },
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
        )
    }

    /**
     * A machine that fills its band reaches both lane pairs from the row edge, as it always did.
     */
    @Test
    fun aFullHeightMachineTakesItsNearBeltFromTheRowEdge() {
        val failures = mutableListOf<LayoutIssue>()
        val plan =
            BlueprintPlan(
                target = gear,
                rows = listOf(PlannedRow.copies(production(ironGearWheelRecipe), 3)),
                sources = listOf(PlannedSource(ironPlate, fluid = false)),
                label = "iron-gear-wheel",
            )
        val row = rowOf(plan, failures)
        val placer = place(row, failures)
        val inserters = placer.placed.filterIsInstance<InserterEntity>()

        assertAll(
            { assertEquals(emptyList(), failures) },
            { assertEquals(3, row.bandHeight) },
            {
                assertEquals(
                    setOf(row.factoryTop - 1, row.factoryBottom + 1),
                    inserters.map { it.area.y }.toSet(),
                )
            },
            { assertEquals(emptyList(), inserters.filter { it.long }, inserters.toString()) },
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
        )
    }

    /**
     * A mixed band's interface: the two bodies only share three rows and the left plant keeps its
     * east port row free, so two inserters take the two rows that remain, in the gap column between
     * the boxes.
     */
    @Test
    fun aMixedGapKeepsItsInsertersBetweenTheBodies() {
        val failures = mutableListOf<LayoutIssue>()
        val row = rowOf(plantGearPlan(TWO_INSERTERS), failures)
        val placer = place(row, failures)

        val left = row.machines[0]
        val gapX = left.left + left.size.width
        val interfaces =
            placer.placed.filterIsInstance<InserterEntity>().filter { it.area.x == gapX }
        val overlap =
            maxOf(left.top, row.machines[1].top)..minOf(left.bottom, row.machines[1].bottom)

        assertAll(
            { assertEquals(emptyList(), failures) },
            { assertEquals(4, left.size.height) },
            {
                assertEquals(
                    listOf(row.factoryTop, row.factoryTop + 2),
                    interfaces.map { it.area.y },
                )
            },
            {
                assertEquals(
                    emptyList(),
                    interfaces.filterNot { it.area.y in overlap },
                    overlap.toString(),
                )
            },
            {
                assertEquals(
                    emptyList(),
                    interfaces.filterNot { it.direction == WEST },
                    interfaces.toString(),
                )
            },
            {
                assertEquals(
                    emptyList(),
                    interfaces.filterNot { it.materials == setOf(ironPlate) },
                    interfaces.toString(),
                )
            },
            // the plant's east port keeps its own row free of interface inserters
            {
                assertEquals(
                    emptyList(),
                    interfaces.filter { it.area.y == left.top + 1 },
                    interfaces.toString(),
                )
            },
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
        )
    }

    /**
     * The same gap with a flow that needs three inserters: the bodies share three rows and the port
     * leaves two, so the row shape is rejected and the interface placer refuses to stack them.
     */
    @Test
    fun aGapNeedingMoreRowsThanTheBodiesShareIsRejected() {
        val failures = mutableListOf<LayoutIssue>()
        val rows = RowPlanner(plantGearPlan(THREE_INSERTERS), logistics).planRows(failures)

        assertAll(
            { assertEquals(1, failures.size, failures.toString()) },
            { assertEquals(emptyList(), failures.filterNot { "differently sized" in it.message }) },
            { assertNotNull(failures.firstOrNull(), failures.toString()) },
            { assertFailsWith<IllegalStateException> { place(rows.single(), mutableListOf()) } },
        )
    }

    /**
     * A mixed-size band through the whole layout: the two machines, the gap inserters between them
     * and the lane belts have to pass every validation check the finished blueprint runs.
     */
    @Test
    fun aMixedPlanLaysOutEndToEnd() {
        val plan =
            BlueprintPlan(
                target = gear,
                rows =
                    listOf(
                        PlannedRow(
                            machines =
                                listOf(
                                    production(ironPlateSmeltingRecipe, Factory.STONE_FURNACE),
                                    production(ironGearWheelRecipe),
                                ),
                            links =
                                listOf(
                                    PlannedLink(
                                        0,
                                        ironPlate,
                                        flow = ONE_INSERTER,
                                        producerIsLeft = true,
                                    ),
                                ),
                        ),
                    ),
                sources = listOf(PlannedSource(ironOre, fluid = false)),
                label = "mixed-footprint",
            )
        val layout = Layout(plan)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(2, layout.machineEntities.size) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
        )
    }

    /** The one row of [plan], planned without placing it. */
    private fun rowOf(plan: BlueprintPlan, failures: MutableList<LayoutIssue>) =
        RowPlanner(plan, logistics).planRows(failures).single()

    /** Places [row] into a fresh placer and returns it. */
    private fun place(row: Row, failures: MutableList<LayoutIssue>): LayoutPlacer {
        val placer = LayoutPlacer(placerArea(listOf(row)), logistics)
        placeRows(placer, listOf(row), failures)
        return placer
    }

    /** A 5x5 foundry and a 3x3 gear machine, linked at gap 0, with no imported solid. */
    private fun castingGearRow(flow: Double) =
        PlannedRow(
            machines =
                listOf(
                    production(castingIronRecipe, Factory.FOUNDRY),
                    production(ironGearWheelRecipe),
                ),
            links = listOf(PlannedLink(0, ironPlate, flow = flow, producerIsLeft = true)),
        )

    /** A 4x4 plant that only takes a fluid, linked into a 3x3 gear machine. */
    private fun plantGearPlan(flow: Double) =
        BlueprintPlan(
            target = gear,
            rows =
                listOf(
                    PlannedRow(
                        machines =
                            listOf(
                                production(castingIronRecipe, Factory.ELECTROMAGNETIC_PLANT),
                                production(ironGearWheelRecipe),
                            ),
                        links =
                            listOf(PlannedLink(0, ironPlate, flow = flow, producerIsLeft = true)),
                    ),
                ),
            sources = emptyList(),
            label = "mixed-gap",
        )
}
