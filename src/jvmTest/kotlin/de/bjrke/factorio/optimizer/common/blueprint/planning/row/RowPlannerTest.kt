package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.basePlan
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.logistics
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuit
import de.bjrke.factorio.optimizer.common.fixtures.copperCableRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.plasticBar
import de.bjrke.factorio.optimizer.common.fixtures.plasticBarRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.splitter
import de.bjrke.factorio.optimizer.common.fixtures.splitterRecipe
import de.bjrke.factorio.optimizer.common.fixtures.steamCondensationRecipe
import de.bjrke.factorio.optimizer.common.fixtures.sulfuricAcidRecipe
import de.bjrke.factorio.optimizer.common.fixtures.transportBeltRecipe
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

private fun testRecipe(
    name: String,
    ingredients: Map<Material, Double>,
    result: Material,
) =
    Recipe(
        name = name,
        ingredients = ingredients,
        result = mapOf(result to 1.0),
        time = 1.0,
        categories = setOf(Category.CRAFTING),
    )

private fun testRow(recipe: Recipe) = PlannedRow.copies(production(recipe), 1)

class RowPlannerTest : BaseGameCtxTest() {

    @Test
    fun theTargetSitsBelowEveryProducerBranch() {
        val circuit = PlannedRow.copies(production(electronicCircuitRecipe), 1)
        val cable = PlannedRow.copies(production(copperCableRecipe), 1)
        val target = PlannedRow.copies(production(splitterRecipe), 1)
        val belt = PlannedRow.copies(production(transportBeltRecipe), 1)
        val gearRow = PlannedRow.copies(production(ironGearWheelRecipe), 1)
        val plan =
            BlueprintPlan(
                target = splitter,
                rows = listOf(circuit, cable, target, belt, gearRow),
                sources =
                    listOf(
                        PlannedSource(ironPlate, fluid = false),
                        PlannedSource(copperPlate, fluid = false),
                    ),
                label = "splitter",
            )

        val planner = plannerFor(plan)
        val units = planner.units
        val targetUnit = units.single { it.row == target }

        assertAll(
            {
                assertEquals(
                    listOf(gearRow, belt, cable, circuit, target),
                    units.map { it.row },
                    "both branches stay above the target",
                )
            },
            {
                assertEquals(
                    listOf(
                        LineSide.NORTH,
                        LineSide.NORTH,
                        LineSide.NORTH,
                        LineSide.NORTH,
                        null,
                    ),
                    units.map { it.side },
                )
            },
            {
                assertEquals(
                    LineSide.SOUTH,
                    planner.preferredOutputSide(targetUnit, splitter),
                    "the target product exits on the south side",
                )
            },
        )
    }

    @Test
    fun theLargestProducerBranchSitsNearestTheTarget() {
        // a contrived two-input target: the circuit branch has a cable child, the plastic branch
        // does not, so the branch sizes differ and the larger one must be nearest the target
        val targetRecipe =
            Recipe(
                name = "two-input-target",
                ingredients = mapOf(electronicCircuit to 1.0, plasticBar to 1.0),
                result = mapOf(advancedCircuit to 1.0),
                time = 1.0,
                categories = setOf(Category.CRAFTING),
            )
        val target =
            PlannedRow.copies(
                production(targetRecipe),
                1,
            )
        val circuit = PlannedRow.copies(production(electronicCircuitRecipe), 1)
        val cable = PlannedRow.copies(production(copperCableRecipe), 1)
        val plastic = PlannedRow.copies(production(plasticBarRecipe), 1)
        val plan =
            BlueprintPlan(
                target = advancedCircuit,
                rows = listOf(target, circuit, cable, plastic),
                sources = emptyList(),
                label = "two-input-target",
            )

        val units = plannerFor(plan).units

        assertAll(
            {
                assertEquals(
                    listOf(plastic, cable, circuit, target),
                    units.map { it.row },
                    "the larger circuit branch is nearest the target",
                )
            },
            {
                assertEquals(
                    listOf(LineSide.NORTH, LineSide.NORTH, LineSide.NORTH, null),
                    units.map { it.side },
                )
            },
        )
    }

    @Test
    fun everyProducerBranchOfTheTargetSitsNorth() {
        val input1 = Material("input-1")
        val input2 = Material("input-2")
        val input3 = Material("input-3")
        val sub1 = Material("sub-1")
        val sub2 = Material("sub-2")
        val sub3 = Material("sub-3")
        val targetMaterial = Material("target")
        val target =
            testRow(
                testRecipe(
                    "target",
                    mapOf(input1 to 1.0, input2 to 1.0, input3 to 1.0),
                    targetMaterial,
                ),
            )
        val producer1 = testRow(testRecipe("producer-1", mapOf(sub1 to 1.0, sub2 to 1.0), input1))
        val producer2 = testRow(testRecipe("producer-2", mapOf(sub3 to 1.0), input2))
        val producer3 = testRow(testRecipe("producer-3", emptyMap(), input3))
        val sub1Row = testRow(testRecipe("sub-1", emptyMap(), sub1))
        val sub2Row = testRow(testRecipe("sub-2", emptyMap(), sub2))
        val sub3Row = testRow(testRecipe("sub-3", emptyMap(), sub3))
        val plan =
            BlueprintPlan(
                target = targetMaterial,
                rows = listOf(target, producer1, producer2, producer3, sub1Row, sub2Row, sub3Row),
                sources = emptyList(),
                label = "target",
            )

        val planner = plannerFor(plan)
        val targetUnit = planner.units.single { it.row == target }

        assertAll(
            {
                assertEquals(
                    listOf(
                        LineSide.NORTH,
                        LineSide.NORTH,
                        LineSide.NORTH,
                    ),
                    listOf(
                        planner.preferredInputSide(targetUnit, input1),
                        planner.preferredInputSide(targetUnit, input2),
                        planner.preferredInputSide(targetUnit, input3),
                    ),
                    "every producer branch is above the target",
                )
            },
            { assertEquals(target, planner.units.last().row) },
            {
                assertEquals(
                    LineSide.SOUTH,
                    planner.preferredOutputSide(targetUnit, targetMaterial),
                )
            },
        )
    }

    @Test
    fun aConsumedTargetStillExportsSouth() {
        val target = PlannedRow.copies(production(ironGearWheelRecipe), 1)
        val consumer = PlannedRow.copies(production(transportBeltRecipe), 1)
        val plan =
            BlueprintPlan(
                target = gear,
                rows = listOf(target, consumer),
                sources = listOf(PlannedSource(ironPlate, fluid = false)),
                label = "iron-gear-wheel",
            )

        val planner = plannerFor(plan)
        val targetUnit = planner.units.single { it.row == target }
        val consumerUnit = planner.units.single { it.row == consumer }

        assertAll(
            { assertEquals(target, planner.units.last().row) },
            {
                assertEquals(
                    LineSide.SOUTH,
                    planner.preferredOutputSide(targetUnit, gear),
                    "the final product stays on the south edge",
                )
            },
            {
                assertEquals(
                    LineSide.SOUTH,
                    planner.preferredInputSide(consumerUnit, gear),
                    "the consumer takes the target from below",
                )
            },
        )
    }

    @Test
    fun aFluidTargetWhoseRecipeIsNamedDifferentlyStaysSouthmost() {
        // the water link internalizes the fluid so the target row's beltMaterials no longer name
        // it; the lookup must still match the recipe result, not the recipe or material name
        val target =
            PlannedRow(
                machines =
                    listOf(
                        production(steamCondensationRecipe, Factory.CHEMICAL_PLANT),
                        production(sulfuricAcidRecipe, Factory.CHEMICAL_PLANT),
                    ),
                links = listOf(PlannedLink(0, water, flow = 1.0, producerIsLeft = true)),
            )
        val solid = PlannedRow.copies(production(plasticBarRecipe), 1)
        val plan =
            BlueprintPlan(
                target = water,
                rows = listOf(target, solid),
                sources = emptyList(),
                label = "water",
            )

        val planner = plannerFor(plan)
        val targetUnit = planner.units.single { it.row == target }

        assertAll(
            {
                assertEquals(
                    target,
                    planner.units.last().row,
                    "the fluid target stays southmost even though its recipe is steam-condensation",
                )
            },
            {
                assertEquals(
                    LineSide.SOUTH,
                    planner.preferredOutputSide(targetUnit, water),
                    "the target fluid exits south",
                )
            },
        )
    }

    @Test
    fun structurallyEqualRowsStayDistinctOccurrences() {
        val duplicate = PlannedRow.copies(production(ironGearWheelRecipe), 1)
        val target = PlannedRow.copies(production(splitterRecipe), 1)
        val plan =
            BlueprintPlan(
                target = splitter,
                rows = listOf(duplicate, duplicate, target),
                sources = emptyList(),
                label = "splitter",
            )

        val units = plannerFor(plan).units

        assertAll(
            { assertEquals(3, units.size) },
            { assertEquals(2, units.count { it.row == duplicate }) },
            { assertEquals(setOf(0, 1, 2), units.map { it.index }.toSet()) },
        )
    }

    private fun plannerFor(plan: BlueprintPlan = basePlan) = RowPlanner(plan, logistics)
}
