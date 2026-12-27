package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateSmeltingRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.ParsedRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The result always names a production for its target; planning reads it instead of a lookup. */
class OptimizerTargetTest : BaseGameCtxTest() {

    @Test
    fun theTargetProductionIsOneOfItsFactories() {
        val result =
            Optimizer(
                ParsedRecipe(
                    emptyList(),
                    listOf(ironPlateSmeltingRecipe, ironGearWheelRecipe),
                    gameCtx = gameCtx,
                ),
                setOf(Factory.STONE_FURNACE, Factory.ASSEMBLING_MACHINE_1, Factory.NO_FACTORY),
            )[gear]

        assertAll(
            { assertEquals(gear, result.targetProduction.material) },
            {
                assertSame(
                    result.targetProduction,
                    result.factories.getValue(result.targetProduction.index),
                )
            },
        )
    }

    @Test
    fun theTargetCacheIsABoundedLru() {
        // one target beyond the 64-entry cache: touching the oldest keeps it and evicts next
        val targets = List(65) { Material("bulk-$it") }
        val recipes = targets.map { target ->
            Recipe(
                name = target.name,
                ingredients = emptyMap(),
                result = mapOf(target to 1.0),
                time = 1.0,
                categories = setOf(Category.CRAFTING),
            )
        }
        val optimizer =
            Optimizer(
                ParsedRecipe(emptyList(), recipes, gameCtx = gameCtx),
                setOf(Factory.ASSEMBLING_MACHINE_3),
            )
        val first = optimizer[targets[0]]
        val second = optimizer[targets[1]]
        for (index in 2 until targets.lastIndex) optimizer[targets[index]]
        val firstAgain = optimizer[targets[0]]
        val extra = optimizer[targets.last()]
        val extraAgain = optimizer[targets.last()]
        val secondAgain = optimizer[targets[1]]

        assertAll(
            { assertSame(first, firstAgain) },
            { assertSame(extra, extraAgain) },
            { assertNotSame(second, secondAgain) },
        )
    }

    @Test
    fun aTargetBelowTheMachineEpsilonIsStillReported() {
        // one machine makes 2e7 items a second, so a rate of one item needs 5e-8 machines: below
        // the epsilon that hides a production, but the target must reach the result regardless
        val target = Material("bulk")
        val bulk =
            Recipe(
                name = "bulk",
                ingredients = emptyMap(),
                result = mapOf(target to 2e7),
                time = 1.0,
                categories = setOf(Category.CRAFTING),
            )
        val result =
            Optimizer(
                ParsedRecipe(emptyList(), listOf(bulk), gameCtx = gameCtx),
                setOf(Factory.ASSEMBLING_MACHINE_3),
            )[target]

        assertAll(
            { assertEquals(target, result.targetProduction.material) },
            { assertTrue(result.targetProduction.amount < 1e-7) },
            {
                assertSame(
                    result.targetProduction,
                    result.factories.getValue(result.targetProduction.index),
                )
            },
        )
    }

    @Test
    fun anInfeasiblePlanReportsTheSolverStatus() {
        // The target consumes more of itself than it produces and cannot be imported, so no
        // non-negative machine count can meet demand.
        val target = Material("target")
        val recipe =
            Recipe(
                name = "target",
                ingredients = mapOf(target to 2.0),
                result = mapOf(target to 1.0),
                time = 1.0,
                categories = setOf(Category.CRAFTING),
            )

        val failure =
            assertFailsWith<IllegalStateException> {
                Optimizer(
                    ParsedRecipe(emptyList(), listOf(recipe), gameCtx = gameCtx),
                    setOf(Factory.ASSEMBLING_MACHINE_3),
                )[target]
            }

        assertEquals("no feasible production plan for target: Infeasible", failure.message)
    }
}
