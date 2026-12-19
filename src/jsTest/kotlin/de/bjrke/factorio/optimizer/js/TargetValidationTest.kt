package de.bjrke.factorio.optimizer.js

import de.bjrke.factorio.optimizer.common.game.production.RecipeLoader
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.optimize.Optimizer
import de.bjrke.factorio.optimizer.js.component.planFailurePanel
import de.bjrke.test.ComponentTest
import de.bjrke.test.assertAll
import de.bjrke.test.render
import de.bjrke.test.screen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import react.create

/** URL targets are looked up without interning unknown names into the session's registry. */
class TargetValidationTest : ComponentTest() {
    @Test
    fun unknownTargetReportsFailureWithoutGrowingRegistry() {
        val registry = RecipeLoader.forSurface(true, Surface.GLEBA).gameCtx.materialRegistry
        val initialSize = registry.size
        val failure =
            assertFailsWith<IllegalStateException> { registry.urlTarget("nutrients-fuel") }

        render(
            planFailurePanel.create {
                error = failure
                reset = {}
            },
        )

        assertAll(
            { assertEquals("Unknown material 'nutrients-fuel'", failure.message) },
            { assertEquals(initialSize, registry.size) },
            { assertNotNull(screen.queryByText("Could not plan this factory.")) },
            { assertNotNull(screen.queryByText("Unknown material 'nutrients-fuel'")) },
        )
    }

    @Test
    fun defaultUrlStillPlans() {
        val parsedRecipes = RecipeLoader.forSurface(false, Surface.NAUVIS)
        val target = parsedRecipes.gameCtx.materialRegistry.urlTarget(null)
        val factories = FactoryConfig(spaceAge = false, surface = Surface.NAUVIS).fromUrl(null)
        val result = Optimizer(parsedRecipes, factories)[target]

        assertAll(
            { assertEquals("processing-unit", target.name) },
            { assertEquals(target, result.target) },
            { assertNotEquals(Factory.NO_FACTORY, result.targetProduction.factory) },
        )
    }
}
