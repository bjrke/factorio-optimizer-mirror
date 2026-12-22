package de.bjrke.factorio.optimizer.js

import de.bjrke.factorio.optimizer.common.core.model.BIOCHAMBER_FUEL_NAME
import de.bjrke.factorio.optimizer.common.game.production.RecipeLoader
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.optimize.Optimizer
import de.bjrke.factorio.optimizer.js.component.planFailurePanel
import de.bjrke.test.ComponentTest
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTableOf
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
        val parsedRecipes = RecipeLoader.forSurface(true, Surface.GLEBA)
        val registry = parsedRecipes.gameCtx.materialRegistry
        val initialSize = registry.size
        val failure =
            assertFailsWith<IllegalStateException> { parsedRecipes.urlTarget("not-a-material") }

        render(
            planFailurePanel.create {
                error = failure
                reset = {}
            },
        )

        assertAll(
            { assertEquals("Unknown material 'not-a-material'", failure.message) },
            { assertEquals(initialSize, registry.size) },
            { assertNotNull(screen.queryByText("Could not plan this factory.")) },
            { assertNotNull(screen.queryByText("Unknown material 'not-a-material'")) },
        )
    }

    @Test
    fun anInternedPseudoMaterialIsStillNotAUrlTarget() {
        val parsedRecipes = RecipeLoader.forSurface(true, Surface.GLEBA)
        // Simulate an earlier biochamber plan having interned its pseudo import.
        parsedRecipes.gameCtx.materialRegistry.Material(BIOCHAMBER_FUEL_NAME, "nutrients")

        val failure =
            assertFailsWith<IllegalStateException> {
                parsedRecipes.urlTarget(BIOCHAMBER_FUEL_NAME)
            }

        assertEquals("Unknown material '$BIOCHAMBER_FUEL_NAME'", failure.message)
    }

    @Test
    fun shippedFluidPlaceholdersAreNotUrlTargets() =
        assertTableOf("fluid-unknown", "parameter-0") { name ->
            val parsedRecipes = RecipeLoader.forSurface(false, Surface.NAUVIS)
            val material = assertNotNull(parsedRecipes.gameCtx.materialRegistry.existing(name))

            val failure = assertFailsWith<IllegalStateException> { parsedRecipes.urlTarget(name) }

            assertAll(
                { assertContainsNot(parsedRecipes.materials, material) },
                { assertEquals("Unknown material '$name'", failure.message) },
            )
        }

    @Test
    fun defaultUrlStillPlans() {
        val parsedRecipes = RecipeLoader.forSurface(false, Surface.NAUVIS)
        val target = parsedRecipes.urlTarget(null)
        val factories = FactoryConfig(spaceAge = false, surface = Surface.NAUVIS).fromUrl(null)
        val result = Optimizer(parsedRecipes, factories)[target]

        assertAll(
            { assertEquals("processing-unit", target.name) },
            { assertEquals(target, result.target) },
            { assertNotEquals(Factory.NO_FACTORY, result.targetProduction.factory) },
        )
    }
}
