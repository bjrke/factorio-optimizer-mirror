package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.FIRST_MACHINE_X
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.fluidNetworkProblems
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.coal
import de.bjrke.factorio.optimizer.common.fixtures.coalLiquefactionRecipe
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.lightOil
import de.bjrke.factorio.optimizer.common.fixtures.petroleum
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.steam
import de.bjrke.factorio.optimizer.common.fixtures.testLogistics
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A fluid that is both an input and an output needs a feed lane and a drain lane, joined. */
class BlueprintFluidLaneLinkTest : BaseGameCtxTest() {

    @Test
    fun aFluidThatIsBothInputAndOutputJoinsItsTwoLanes() {
        // coal liquefaction takes and gives heavy oil: the drain lane has to feed the input lane
        val plan =
            BlueprintPlan(
                target = heavyOil,
                rows =
                    listOf(
                        PlannedRow.copies(
                            production(coalLiquefactionRecipe, Factory.OIL_REFINERY, heavyOil),
                            1,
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
        val fluids =
            LogisticsCalculator(
                testLogistics,
            )
        val layout = Layout(plan, fluids)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(emptyList(), fluidNetworkProblems(layout.entities)) },
        )
    }

    /**
     * Coal liquefaction gives heavy oil, light oil and petroleum gas. Only heavy oil is also an
     * input of the row, so only its drain keeps the west source block the link at the east joins to
     * the feed lane; the two byproducts leave at their lane's east end like a product belt.
     */
    @Test
    fun aReusedDrainKeepsTheWestBlockAndTheByproductsLeaveEast() {
        val plan =
            BlueprintPlan(
                target = heavyOil,
                rows =
                    listOf(
                        PlannedRow.copies(
                            production(coalLiquefactionRecipe, Factory.OIL_REFINERY, heavyOil),
                            1,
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
        val layout = Layout(plan, beltEnd = BeltEnd.INFINITY_CHEST)
        val sinks =
            layout.entities.filterIsInstance<InfinityPipeEntity>().filter { it.settings == null }
        val reused = sinks.single { it.material == heavyOil }
        val byproducts = sinks.filter { it.material != heavyOil }
        fun lanePipes(material: Material, row: Int) =
            layout.entities.filterIsInstance<PipeEntity>().filter {
                it.material == material && it.area.y == row
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            {
                assertEquals(
                    setOf(heavyOil, lightOil, petroleum),
                    sinks.map { it.material }.toSet(),
                )
            },
            // the reused drain stays on the west column, where the link starts
            { assertTrue(reused.area.x < lanePipes(heavyOil, reused.area.y).minOf { it.area.x }) },
            // the two byproducts share the output column, east of their own lanes
            { assertEquals(1, byproducts.map { it.area.x }.distinct().size) },
            {
                assertEquals(
                    emptyList(),
                    byproducts.filter { sink ->
                        sink.area.x < lanePipes(sink.material, sink.area.y).maxOf { it.area.x }
                    },
                )
            },
        )
    }

    /**
     * The processing-unit row puts a mixed belt on its far north row, so the gas lane used to land
     * on that belt's U-turn and be dropped. The produced turn feeder now feeds the merge from its
     * open side, leaving the turn row to the gas lane. The source block must move west to the
     * shared marker column, and its connection run must still reach the lane head.
     */
    @Test
    fun aMixedBeltTurnRowKeepsItsFluidLaneConnected() {
        val layout = layoutFromUrl("http://localhost:8080/#/4.5/processing-unit/S/1/1/10")
        val gasMarker =
            layout.entities.filterIsInstance<MarkerEntity>().single {
                it.signal.fluid && it.signal.material == petroleum
            }
        val coalMarker =
            layout.entities.filterIsInstance<MarkerEntity>().single {
                !it.signal.fluid && it.signal.material == coal
            }
        val belts = layout.entities.filterIsInstance<BeltEntity>()
        // the mixed merge sits one row south of the gas lane and is fed from the side by its
        // produced feeder one column east
        val sideLoad = Coordinate(FIRST_MACHINE_X - 2, gasMarker.area.y + 1)
        val plastic =
            layout.entities.filterIsInstance<MachineEntity>().filter {
                it.recipe == "plastic-bar"
            }
        val ports = plastic.map { it.area.topLeft + Coordinate(0, -1) }
        val gasPipes =
            layout.entities.filterIsInstance<Plumbing>().filter { it.material == petroleum }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(emptyList(), fluidNetworkProblems(layout.entities)) },
            // the fluid marker ends on the same east-aligned import column as the solid marker
            { assertEquals(coalMarker.area.x, gasMarker.area.x) },
            {
                assertEquals(
                    emptyList(),
                    ports.filterNot { port -> gasPipes.any { it.area.topLeft == port } },
                    "a plastic-bar machine has no gas pipe on its port",
                )
            },
            // the produced feeder enters the merge from the side, leaving the turn row to the gas
            { assertEquals(WEST, belts.single { it.area.topLeft == sideLoad }.direction) },
            // no belt route may run west of the import marker column
            {
                assertEquals(
                    emptyList(),
                    belts.filter { it.area.x < gasMarker.area.x },
                    "a belt runs west of the import markers",
                )
            },
        )
    }

    /**
     * The rocket-fuel row's water lane and the mixed jelly/bioflux merge share the turn row. When
     * the water source block was placed beside the lane head before routing, its connection run
     * surfaced on the merge's turn tile and the bioflux trunk could not route at all; the failed
     * layout then skipped the trim, leaving the water marker off the solid markers' column. The
     * block belongs on the shared import column before routing.
     */
    @Test
    fun theReportedRocketFuelUrlSharesOneMarkerColumn() {
        val layout = layoutFromUrl("http://localhost:8080/#/2.0/rocket-fuel/CFLSbgmr/1/1/50/-")
        val markers = layout.entities.filterIsInstance<MarkerEntity>()
        val fluidMarker = markers.single { it.signal.fluid }
        val solidMarkers = markers.filter { !it.signal.fluid && it.area.x < FIRST_MACHINE_X }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(emptyList(), fluidNetworkProblems(layout.entities)) },
            {
                assertEquals(
                    solidMarkers.map { it.area.x }.distinct(),
                    listOf(fluidMarker.area.x),
                    "the fluid marker is not on the solid markers' column",
                )
            },
        )
    }
}
