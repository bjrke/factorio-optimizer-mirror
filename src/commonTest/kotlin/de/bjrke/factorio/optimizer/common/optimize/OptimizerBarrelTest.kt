package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.producers
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.ParsedRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.Subgroup
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** How a fluid a surface cannot make is planned: the barrel item is the import, not the fluid. */
class OptimizerBarrelTest : BaseGameCtxTest() {

    private val barrel = Material("heavy-oil-barrel")
    private val emptyBarrel = Material("barrel")

    private fun recipe(
        name: String,
        ingredients: Map<Material, Double>,
        result: Map<Material, Double>,
        categories: Set<Category> = setOf(Category.CRAFTING),
    ) = Recipe(name, ingredients, result, time = 1.0, categories = categories)

    private val unbarrel =
        Recipe(
            name = "empty-heavy-oil-barrel",
            ingredients = mapOf(barrel to 1.0),
            result = mapOf(heavyOil to 50.0, emptyBarrel to 1.0),
            time = 0.2,
            categories = setOf(Category.CHEMISTRY),
            subgroup = Subgroup("empty-barrel"),
        )

    /**
     * An unbarrel recipe is the only producer of a fluid the surface cannot make, so the
     * intermediate limit must not drop it: its fluid would otherwise become an import the player
     * cannot deliver to the surface.
     */
    @Test
    fun theLimitKeepsAnUnbarrelRecipe() {
        val ore = Material("ore")
        val plate = Material("plate")
        val wire = Material("wire")
        val target = Material("target")

        val parsed =
            ParsedRecipe(
                emptyList(),
                listOf(
                    unbarrel,
                    recipe("smelt-plate", mapOf(ore to 1.0), mapOf(plate to 1.0)),
                    recipe("smelt-wire", mapOf(ore to 1.0), mapOf(wire to 1.0)),
                    recipe(
                        "target",
                        mapOf(plate to 1.0, wire to 1.0, heavyOil to 1.0),
                        mapOf(target to 1.0),
                    ),
                    // raise the fluid's usage above the plates', so the limit would drop its recipe
                    recipe("dummy-a", mapOf(heavyOil to 1.0), mapOf(Material("a") to 1.0)),
                    recipe("dummy-b", mapOf(heavyOil to 1.0), mapOf(Material("b") to 1.0)),
                    recipe("dummy-c", mapOf(heavyOil to 1.0), mapOf(Material("c") to 1.0)),
                ),
                gameCtx = gameCtx,
            )
        val result =
            Optimizer(
                parsed,
                setOf(Factory.CHEMICAL_PLANT, Factory.ASSEMBLING_MACHINE_3, Factory.NO_FACTORY),
                maxIntermediates = 1,
            )[target]

        assertAll(
            {
                assertContains(
                    result.factories.values.map { it.recipe.name },
                    "empty-heavy-oil-barrel",
                )
            },
            { assertEquals("empty-heavy-oil-barrel", result.production(heavyOil).recipe.name) },
            {
                assertEquals(
                    emptyList(),
                    result.producers(heavyOil).filter { it.factory == Factory.NO_FACTORY },
                    "the fluid itself must not be imported",
                )
            },
            {
                assertEquals(
                    Factory.NO_FACTORY,
                    result.production(barrel).factory,
                    "the barrel item is the import that replaces the fluid",
                )
            },
        )
    }

    /** The barrel is the fluid's only supply, so an exclusion naming it cannot be honoured. */
    @Test
    fun aBarrelledFluidCannotBeExcluded() {
        val target = Material("target")
        val parsed =
            ParsedRecipe(
                emptyList(),
                listOf(
                    unbarrel,
                    recipe("target", mapOf(heavyOil to 1.0), mapOf(target to 1.0)),
                ),
                gameCtx = gameCtx,
            )

        val result =
            Optimizer(
                parsed,
                setOf(Factory.CHEMICAL_PLANT, Factory.ASSEMBLING_MACHINE_3, Factory.NO_FACTORY),
                excludedMaterials = setOf(heavyOil),
            )[target]

        assertEquals("empty-heavy-oil-barrel", result.production(heavyOil).recipe.name)
    }

    /** A fluid the surface can produce keeps its own producer instead of a barrel chain. */
    @Test
    fun aProducibleFluidIsNotUnbarrelled() {
        val target = Material("target")
        val parsed =
            ParsedRecipe(
                emptyList(),
                listOf(
                    unbarrel,
                    recipe(
                        "make-heavy-oil",
                        emptyMap(),
                        mapOf(heavyOil to 1.0),
                        setOf(Category.CHEMISTRY),
                    ),
                    recipe("target", mapOf(heavyOil to 1.0), mapOf(target to 1.0)),
                ),
                gameCtx = gameCtx,
            )

        val result =
            Optimizer(
                parsed,
                setOf(Factory.CHEMICAL_PLANT, Factory.ASSEMBLING_MACHINE_3, Factory.NO_FACTORY),
            )[target]

        assertAll(
            { assertEquals("make-heavy-oil", result.production(heavyOil).recipe.name) },
            {
                assertEquals(
                    emptyList(),
                    result.factories.values
                        .map { it.recipe.name }
                        .filter { it == "empty-heavy-oil-barrel" },
                )
            },
        )
    }
}
