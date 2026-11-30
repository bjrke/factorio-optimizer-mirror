package de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutBoard
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutNames
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.FluidFeeder
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.FluidOutputColumn
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.LayoutStage
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlacer
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlanner
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.petroleum
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe

/**
 * A bare stage for a plan, built without [Layout] so a test can place an obstacle between row
 * placement and the fluid pass. [failures] is shared by the row placer, router and feeder.
 */
internal class FluidStage(plan: BlueprintPlan) {
    private val names =
        LayoutNames(
            logistics.belt.identifier,
            logistics.inserter.identifier,
            InserterTier.LONG_HANDED_INSERTER.identifier,
        )
    val failures = mutableListOf<LayoutIssue>()
    val imports = ImportExtension()
    val rowPlacer: RowPlacer
    val board: LayoutBoard
    val feeder: FluidFeeder
    val outputColumn: FluidOutputColumn

    init {
        val planner = RowPlanner(plan, logistics)
        rowPlacer = RowPlacer(plan, logistics, planner, names, failures)
        val rows = rowPlacer.plan()
        board = rowPlacer.board(rows, logistics.undergroundRange, logistics::fluidTemperature)
        rowPlacer.place(rows, board)
        val router = LayoutRouter(board, failures)
        val stage = LayoutStage(board, plan, planner, rowPlacer, router)
        feeder = FluidFeeder(stage, BeltEnd.CONSTANT_COMBINATOR, imports, failures)
        outputColumn =
            FluidOutputColumn(board, router, BeltEnd.CONSTANT_COMBINATOR, imports, failures)
    }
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
