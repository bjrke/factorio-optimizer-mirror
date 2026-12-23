package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.pipe
import de.bjrke.factorio.optimizer.common.fixtures.transportBelt
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The side a row takes its feeds from, and the routes that brings. The reported logistic-science
 * issue: the foundry's transport belts and the circuit row's electronic circuits left their
 * producers eastwards while the consumer took the mixed feed from the west end, so both trunks
 * reversed to reach the merge. The circuit row is now a direct-feed band: it inserts its circuits
 * into the inserter machines and exports the inserter eastwards, while the west-fed foundry exports
 * its transport belts west, so the science row takes the two products from opposite sides.
 */
class BlueprintLayoutFeedSideTest : BaseGameCtxTest() {

    @Test
    fun theReportedLogisticScienceOutputsFollowTheirFeedSide() {
        val layout = layoutFromUrl(REPORTED_URL)
        val entities = layout.entities
        val machines = entities.filterIsInstance<MachineEntity>()
        val belts = entities.filterIsInstance<BeltEntity>()
        val scienceTop =
            machines.filter { it.recipe == "logistic-science-pack" }.minOf { it.area.y }
        val foundry = machines.single { it.recipe == "transport-belt" }
        val circuits = machines.filter { it.recipe == "electronic-circuit" }
        val circuitBand =
            layout.plan.rows.single { row ->
                row.machines.any { it.recipe.name == "electronic-circuit" }
            }
        val bandProduct = circuitBand.beltMaterials.single()

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertNotNull(circuits.firstOrNull(), "no electronic-circuit machines") },
            { assertEquals(emptyList(), validateLayout(entities)) },
            { assertContains(circuitBand.fullyInternalInputs, electronicCircuit) },
            {
                circuits
                    .map { it.area.endY + 1 }
                    .distinct()
                    .forEach { y -> assertProductRow(belts, circuits, bandProduct, y, EAST) }
            },
            {
                assertProductRow(
                    belts,
                    listOf(foundry),
                    transportBelt,
                    foundry.area.endY + 1,
                    WEST,
                )
            },
            { assertFeedLane(belts, transportBelt, scienceTop - 3, EAST) },
            { assertFeedLane(belts, bandProduct, scienceTop - 2, WEST) },
        )
    }

    /**
     * Vulcanus builds its pipe in the same band as the rocket silo: the casting-pipe plant inserts
     * the pipe straight into both silos, so the silo's pipe feed needs no splitter and no shared
     * belt.
     */
    @Test
    fun theVulcanusRocketSiloBandsItsPipe() {
        val layout = Layout("rocket-silo", surface = Surface.VULCANUS)
        val siloBand =
            layout.plan.rows.single { row -> row.machines.any { it.recipe.name == "rocket-silo" } }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertContains(siloBand.machines.map { it.recipe.name }, "casting-pipe") },
            { assertContains(siloBand.fullyInternalInputs, pipe) },
        )
    }

    /** A full one-material feed lane on row [y], approaching from [direction]. */
    private fun assertFeedLane(
        belts: List<BeltEntity>,
        material: Material,
        y: Int,
        direction: Direction,
    ) {
        val lane = belts.filter { it.area.y == y && it.material == material }
        assertAll(
            { assertNotNull(lane.firstOrNull(), "no $material feed lane on row $y: $lane") },
            {
                assertEquals(
                    setOf(direction),
                    lane.map { it.direction }.toSet(),
                    "the $material feed lane on row $y must face $direction",
                )
            },
        )
    }

    /** The one-lane product belt of [material] on the [machines'] row [y], exiting [direction]. */
    private fun assertProductRow(
        belts: List<BeltEntity>,
        machines: List<MachineEntity>,
        material: Material,
        y: Int,
        direction: Direction,
    ) {
        val rowLeft = machines.minOf { it.area.x }
        val rowRight = machines.maxOf { it.area.endX }
        val product = belts.filter {
            it.material == material &&
                !it.load.isFull &&
                it.area.y == y &&
                it.area.x in rowLeft until rowRight
        }
        assertAll(
            {
                assertNotNull(
                    product.firstOrNull(),
                    "no $material product belt on row $y: $product",
                )
            },
            {
                assertEquals(
                    setOf(direction),
                    product.map { it.direction }.toSet(),
                    "$material must exit $direction on row $y",
                )
            },
        )
    }

    private companion object {
        const val REPORTED_URL = "http://localhost:8080/#/1/logistic-science-pack/CFSbmr/1/1/10/-"
    }
}
