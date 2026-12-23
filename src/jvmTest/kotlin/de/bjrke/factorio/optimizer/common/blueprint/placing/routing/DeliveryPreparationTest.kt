package de.bjrke.factorio.optimizer.common.blueprint.placing.routing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.reservedMaterialAt
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.BeltEndConnector
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.Row
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlanner
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.placeRows
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.placerArea
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.producerRow
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.logistics
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperCableRecipe
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.processingUnit
import de.bjrke.factorio.optimizer.common.fixtures.processingUnitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.uranium235
import de.bjrke.factorio.optimizer.common.fixtures.uraniumFuelCell
import de.bjrke.factorio.optimizer.common.fixtures.uraniumFuelCellRecipe
import de.bjrke.factorio.optimizer.common.fixtures.uraniumProcessingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.uraniumRoundsMagazineRecipe
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DeliveryPreparationTest : BaseGameCtxTest() {

    @Test
    fun everyProductStartsOnItsOwnOutputBeltWithItsLoad() {
        val plan = twoProductPlan()
        val (placer, rows) = place(plan)
        val deliveries =
            DeliveryPreparation(
                    placer,
                    plan,
                    BeltEndConnector(placer, BeltEnd.CONSTANT_COMBINATOR),
                    ImportExtension(),
                )
                .prepareDeliveries(rows)
        val expected =
            deliveries.produced.associate { delivery ->
                val producer = assertNotNull(rows.producerRow(plan, delivery.material))
                val outlet =
                    producer.belts.single {
                        it.io == Io.OUTPUT && it.material == delivery.material
                    }
                delivery.material to (Coordinate(producer.right + 1, outlet.y) to outlet.load)
            }

        assertEquals(
            expected,
            deliveries.produced.associate { it.material to (it.start to it.load) },
        )
    }

    @Test
    fun aProducedSinkWithoutAProducerRowIsReported() {
        val band =
            PlannedRow(
                machines =
                    listOf(
                        production(copperCableRecipe),
                        production(electronicCircuitRecipe),
                        production(advancedCircuitRecipe),
                    ),
                links =
                    listOf(
                        PlannedLink(0, copperCable, 1.0, producerIsLeft = true),
                        PlannedLink(1, electronicCircuit, 1.0, producerIsLeft = true),
                    ),
            )
        val plan =
            BlueprintPlan(
                target = processingUnit,
                rows = listOf(band, PlannedRow.copies(production(processingUnitRecipe), 1)),
                sources = emptyList(),
                label = "missing circuit source",
            )
        val failures = preparedFailures(plan)

        assertTrue(
            failures.any {
                "electronic-circuit" in it.message && "no producer row" in it.message
            } && failures.all { !it.area.isEmpty() },
            failures.toString(),
        )
    }

    /** Runs [DeliveryPreparation] on [plan] and returns the failures it reported. */
    private fun preparedFailures(plan: BlueprintPlan): MutableList<LayoutIssue> {
        val (placer, rows) = place(plan)
        val failures = mutableListOf<LayoutIssue>()
        DeliveryPreparation(
                placer,
                plan,
                BeltEndConnector(placer, BeltEnd.CONSTANT_COMBINATOR),
                ImportExtension(),
                failures,
            )
            .prepareDeliveries(rows)
        return failures
    }

    @Test
    fun aForeignRouteMayNotTakeTheApproachTileOfAFeed() {
        val plan = twoProductPlan()
        val (placer, rows) = place(plan)
        val delivery =
            DeliveryPreparation(
                    placer,
                    plan,
                    BeltEndConnector(placer, BeltEnd.CONSTANT_COMBINATOR),
                    ImportExtension(),
                )
                .prepareDeliveries(rows)
                .produced
                .first()
        val heading = assertNotNull(delivery.sink.heading)
        val approach = delivery.sink.feed - heading.step
        val rules = BeltRouteRules(placer)

        assertAll(
            { assertEquals(delivery.material, placer.reservedMaterialAt(approach)) },
            { assertTrue(rules.allowed(delivery.material, delivery.sink)(approach, heading)) },
            { assertFalse(rules.allowed(Material("foreign"), delivery.sink)(approach, heading)) },
        )
    }

    private fun twoProductPlan(): BlueprintPlan {
        return BlueprintPlan(
            target = uraniumFuelCell,
            rows =
                listOf(
                    PlannedRow.copies(
                        production(uraniumProcessingRecipe, material = uranium235),
                        1,
                    ),
                    PlannedRow.copies(production(uraniumFuelCellRecipe), 1),
                    PlannedRow.copies(production(uraniumRoundsMagazineRecipe), 1),
                ),
            sources = emptyList(),
            label = "two products",
        )
    }

    /** The placer a plan's rows need, with the rows already placed into it. */
    private fun place(plan: BlueprintPlan): Pair<LayoutPlacer, List<Row>> {
        val rows = RowPlanner(plan, logistics).planRows(mutableListOf())
        val placer = LayoutPlacer(placerArea(rows), logistics)
        placeRows(placer, rows, mutableListOf())
        return placer to rows
    }
}
