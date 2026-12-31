package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedSource
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.basePlan
import de.bjrke.factorio.optimizer.common.blueprint.printing.json.toJson
import de.bjrke.factorio.optimizer.common.blueprint.printing.model.Blueprint
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateRecipe
import de.bjrke.factorio.optimizer.common.fixtures.petroleum
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.solidFuel
import de.bjrke.factorio.optimizer.common.fixtures.solidFuelFromPetroleumGasRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Characterization tests for the layout pipeline: they pin the exact entity order and every entity
 * field, so a refactor that changes geometry, wiring or placement order fails loudly.
 *
 * To prove a stage split is output-neutral, run this suite at the pre-change commit in a clean
 * worktree (`git worktree add /tmp/opencode/<name> HEAD`), copy the test in and compare the
 * signatures; identical hashes mean unchanged geometry and entity order. Remove the worktree when
 * done. The canonical form hashes the serialized artifact itself, not entity `toString()`.
 */
class BlueprintLayoutSnapshotTest : BaseGameCtxTest() {

    @Test
    fun baseLayoutIsStable() {
        val layout = Layout(basePlan)
        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { layout.assertSignature("621d8495f18bd807") },
        )
    }

    @Test
    fun chestBeltEndIsStable() {
        val layout = Layout(basePlan, beltEnd = BeltEnd.BUFFER_CHEST)
        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { layout.assertSignature("a288ec35825fcbf1") },
        )
    }

    @Test
    fun fluidLayoutIsStable() {
        val plan =
            BlueprintPlan(
                target = solidFuel,
                rows =
                    listOf(
                        PlannedRow.copies(
                            production(solidFuelFromPetroleumGasRecipe, Factory.CHEMICAL_PLANT),
                            1,
                        ),
                    ),
                sources = listOf(PlannedSource(petroleum, fluid = true)),
                label = "solid-fuel-from-petroleum-gas",
            )
        val layout = Layout(plan)
        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { layout.assertSignature("96158ab5616fda9f") },
        )
    }

    @Test
    fun wideLayoutIsStable() {
        val layout = Layout(sixInputPlan())
        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { layout.assertSignature("c5722777165ac728") },
        )
    }

    @Test
    fun bandLayoutIsStable() {
        val gearRow = production(ironGearWheelRecipe)
        val plateRow = production(ironPlateRecipe)
        val plan =
            BlueprintPlan(
                target = gear,
                rows =
                    listOf(
                        PlannedRow(
                            machines = listOf(gearRow, plateRow),
                            links =
                                listOf(
                                    PlannedLink(0, ironPlate, flow = 0.1, producerIsLeft = false),
                                ),
                        ),
                    ),
                sources = listOf(PlannedSource(ironOre, fluid = false)),
                label = "iron-gear-wheel",
            )
        val layout = Layout(plan)
        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { layout.assertSignature("08e3862f340c6f27") },
        )
    }

    private fun Layout.assertSignature(expected: String) {
        assertEquals(
            expected,
            signature(blueprint),
            "layout changed; the canonical form is:\n${canonical(blueprint)}",
        )
    }

    private fun signature(blueprint: Blueprint): String {
        var hash = -0x340d631b7bdddcdbL
        for (char in canonical(blueprint)) {
            hash = hash xor char.code.toLong()
            hash *= 0x100000001b3L
        }
        return hash.toULong().toString(16).padStart(16, '0')
    }

    /**
     * The serialized artifact itself, not an entity `toString()`: the hash then pins byte-for-byte
     * what a blueprint string carries, independent of how the entities are modeled. The rules
     * version is fixed because it is dump data, not layout; `BlueprintSerializationIntegrationTest`
     * pins the real version.
     */
    private fun canonical(blueprint: Blueprint) = blueprint.toJson(version = 0L)

    /** A six-input row: three mixed belts plus the product. */
    private fun sixInputPlan(): BlueprintPlan {
        val inputs = (1..6).map { Material("input-$it") }
        val output = Material("output")
        val recipe =
            Recipe(
                name = "six-inputs",
                ingredients = inputs.associateWith { 1.0 },
                result = mapOf(output to 1.0),
                time = 10.0,
                categories = setOf(Category.CRAFTING),
            )
        return BlueprintPlan(
            target = output,
            rows = listOf(PlannedRow.copies(production(recipe), 1)),
            sources = inputs.map { PlannedSource(it, fluid = false) },
            label = "six-inputs",
        )
    }
}
