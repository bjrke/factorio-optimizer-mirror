package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

class RecipeGraphTest : BaseGameCtxTest() {
    @Test
    fun reverseOrderedChainReachabilityIncludesEveryInput() {
        val materials = List(5) { Material("material-$it") }
        val recipes =
            materials.zipWithNext().map { (ingredient, result) ->
                recipe("make-${result.name}", listOf(ingredient), listOf(result))
            }

        val reachable = RecipeGraph(recipes).reachableFrom(materials.last())

        assertEquals(materials.asReversed(), reachable.toList())
    }

    @Test
    fun reachabilityKeepsRecipeScanInsertionOrder() {
        // Synthetic branching pins the insertion order consumed by the LP's row order.
        val materials = List(4) { Material("material-$it") }
        val recipes =
            listOf(
                recipe("zero", listOf(materials[1]), listOf(materials[0], materials[2])),
                recipe("one", listOf(materials[2]), listOf(materials[1], materials[2])),
                recipe("two", listOf(materials[3]), listOf(materials[0], materials[3])),
                recipe("three", listOf(materials[2]), listOf(materials[1], materials[0])),
            )

        val reachable = RecipeGraph(recipes).reachableFrom(materials[0])

        assertEquals(materials, reachable.toList())
    }

    @Test
    fun importableMaterialsIncludeOnlyUnproducedAndCycleMembers() {
        val a = Material("a")
        val b = Material("b")
        val c = Material("c")
        val d = Material("d")
        val self = Material("self")
        val unproduced = Material("unproduced")
        val target = Material("target")
        val graph =
            RecipeGraph(
                listOf(
                    recipe("make-a", listOf(b), listOf(a)),
                    recipe("make-b", listOf(a), listOf(b)),
                    recipe("make-c", listOf(b), listOf(c)),
                    recipe("make-d", listOf(c), listOf(d)),
                    recipe("make-self", listOf(self), listOf(self)),
                    recipe("make-target", listOf(d), listOf(target)),
                ),
            )
        val materials = listOf(a, b, c, d, self, unproduced, target)

        assertAll(
            {
                assertEquals(
                    listOf(a, b, self, unproduced),
                    graph.importableMaterials(target, materials),
                )
            },
            {
                assertEquals(
                    listOf(b, self, unproduced),
                    graph.importableMaterials(a, materials),
                )
            },
        )
    }

    private fun recipe(
        name: String,
        ingredients: List<Material>,
        results: List<Material>,
    ) =
        Recipe(
            name = name,
            ingredients = ingredients.associateWith { 1.0 },
            result = results.associateWith { 1.0 },
            time = 1.0,
            categories = setOf(Category.CRAFTING),
        )
}
