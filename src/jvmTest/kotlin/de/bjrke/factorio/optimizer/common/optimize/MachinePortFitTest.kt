package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.game.production.RecipeLoader
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The shipped dumps have to fit their machines' fluid ports. `MachineCatalog.findFactory` rejects a
 * machine whose ports cannot reach every fluid a recipe takes or gives, so a recipe the dumps pair
 * with a machine that has too few ports would lose its producer and be imported instead. This is
 * the check that no such recipe exists, and the alarm when a dump or the port table changes.
 */
class MachinePortFitTest {

    @Test
    fun noShippedRecipeLosesItsProducerToThePortFit() {
        val checked = mutableMapOf<String, Int>()
        val dropped = buildList {
            for (spaceAge in listOf(false, true)) {
                val factories = FactoryConfig(spaceAge).defaults
                for (surface in Surface.entries) {
                    val parsed = RecipeLoader.forSurface(spaceAge, surface)
                    val catalog = MachineCatalog(parsed, factories)
                    val surfaceId = "$spaceAge/${surface.identifier}"
                    var surfaceChecks = 0
                    for (recipe in parsed.recipes) {
                        val candidates = factories.filter { factory ->
                            catalog.categoriesOf(factory).any {
                                it in recipe.categories
                            }
                        }
                        if (candidates.isNotEmpty()) {
                            surfaceChecks++
                            val id = "$surfaceId/${recipe.name}"
                            if (catalog.findFactory(recipe) == null) add(id)
                        }
                    }
                    checked[surfaceId] = surfaceChecks
                }
            }
        }

        assertAll(
            {
                assertEquals(
                    emptyList(),
                    checked.entries.filter { (_, count) -> count == 0 },
                    "surface has no machine port-fit cases",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    dropped,
                    "a machine exists but its fluid ports do not fit",
                )
            },
        )
    }
}
