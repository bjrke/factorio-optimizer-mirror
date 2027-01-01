package de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.FluidFeeder
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.FluidOutputColumn
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.Row
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlanner
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.placeRows
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.placerArea
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.petroleum
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe

/**
 * A bare stage for a plan, built without [Layout] so a test can place an obstacle between row
 * placement and the fluid pass. [givenRows] hands in rows it built itself — a mixed-size band the
 * planner would not produce — instead of planning the plan's rows. [failures] is shared by the row
 * placer, router and feeder.
 */
internal class FluidStage(plan: BlueprintPlan, givenRows: List<Row>? = null) {
    val failures = mutableListOf<LayoutIssue>()
    val imports = ImportExtension()
    val rows = givenRows ?: RowPlanner(plan, logistics).planRows(failures)
    val placer =
        LayoutPlacer(placerArea(rows), logistics).also {
            placeRows(it, rows, failures, plan.spoilingChest)
        }
    private val router = LayoutRouter(placer, failures)
    val feeder =
        FluidFeeder(
            placer,
            plan,
            router,
            BeltEnd.CONSTANT_COMBINATOR,
            imports,
            failures,
        )
    val fluidOutputColumn =
        FluidOutputColumn(placer, router, BeltEnd.CONSTANT_COMBINATOR, imports, failures)
}

/**
 * A synthetic recipe with two fluid results on one machine: [target] and the other fluid. The
 * chemical plant's two south ports give each its own drain lane, so one port can be blocked without
 * touching the other; the electromagnetic plant's two side ports give neither a lane.
 */
internal fun GameCtxTestMixin.twoFluidOutputPlan(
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
