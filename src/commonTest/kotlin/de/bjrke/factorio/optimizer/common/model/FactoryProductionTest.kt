package de.bjrke.factorio.optimizer.common.model

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The source a result row shows: the factory, or the entity an interplanetary import arrives by.
 */
class FactoryProductionTest : BaseGameCtxTest() {

    private val importRecipe =
        Recipe(
            name = ironPlate.name,
            ingredients = emptyMap(),
            result = mapOf(ironPlate to 1.0),
            time = 1.0,
            categories = setOf(Category.IMPORT),
        )

    @Test
    fun anImportTheSurfaceCannotMakeShowsItsDeliverySource() =
        assertTableOf(
            Triple(Surface.NAUVIS, false, true) to "cargo-landing-pad",
            Triple(Surface.SPACE, false, true) to "space-platform-hub",
            // the landing pad and hub are Space Age entities
            Triple(Surface.NAUVIS, false, false) to Factory.NO_FACTORY.identifier,
        ) { (case, expected) ->
            val (surface, madeOnSurface, spaceAge) = case
            val production = production(importRecipe, Factory.NO_FACTORY)

            assertEquals(expected, production.sourceIdentifier(surface, madeOnSurface, spaceAge))
        }

    @Test
    fun anImportTheSurfaceCanMakeKeepsTheInfinityChest() {
        val production = production(importRecipe, Factory.NO_FACTORY)

        assertEquals(
            Factory.NO_FACTORY.identifier,
            production.sourceIdentifier(Surface.NAUVIS, madeOnSurface = true, spaceAge = true),
        )
    }

    @Test
    fun aBuiltRowShowsItsFactory() {
        val production = production(ironPlateRecipe, Factory.ELECTRIC_FURNACE)

        assertEquals(
            Factory.ELECTRIC_FURNACE.identifier,
            production.sourceIdentifier(Surface.NAUVIS, madeOnSurface = true, spaceAge = true),
        )
    }
}
