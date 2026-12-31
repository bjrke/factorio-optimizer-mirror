package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.util.MinHeap

/**
 * Producer and dependency adjacency for one recipe list.
 *
 * Reachability keeps the recipe-scan insertion order because the optimizer turns the returned set
 * into LP rows. Cycle members are found with Kosaraju's algorithm, so importability does not run a
 * DFS from every material.
 */
internal class RecipeGraph(private val recipes: List<Recipe>) {
    private val producers: Map<Material, List<Int>> =
        buildMap<Material, MutableList<Int>> {
            recipes.forEachIndexed { index, recipe ->
                for (result in recipe.result.keys) {
                    getOrPut(result) { mutableListOf() }.add(index)
                }
            }
        }

    private val dependencies: Map<Material, Set<Material>> by lazy {
        buildMap<Material, MutableSet<Material>> {
            for (recipe in recipes) {
                for (ingredient in recipe.ingredients.keys) {
                    if (ingredient !in this) this[ingredient] = mutableSetOf()
                }
                for (result in recipe.result.keys) {
                    getOrPut(result) { mutableSetOf() }.addAll(recipe.ingredients.keys)
                }
            }
        }
    }

    private val dependents: Map<Material, Set<Material>> by lazy {
        buildMap<Material, MutableSet<Material>> {
            for ((result, ingredients) in dependencies) {
                if (result !in this) this[result] = mutableSetOf()
                for (ingredient in ingredients) {
                    getOrPut(ingredient) { mutableSetOf() }.add(result)
                }
            }
        }
    }

    private val cycleMembers: Set<Material> by lazy { findCycleMembers() }

    /**
     * Every material reachable from [target] through recipe inputs, in the original fixpoint's
     * insertion order. A recipe activated after its scan position waits for the next pass; one
     * activated later in the list joins the current pass. Each recipe is therefore visited once
     * without rescanning inactive recipes.
     */
    fun reachableFrom(target: Material): Set<Material> {
        val reachable = mutableSetOf(target)
        val scheduled = mutableSetOf<Int>()
        var current = MinHeap<Int>()
        var next = MinHeap<Int>()

        fun schedule(material: Material, previousIndex: Int) {
            for (producer in producers[material].orEmpty()) {
                if (!scheduled.add(producer)) continue
                if (producer > previousIndex) current.add(producer) else next.add(producer)
            }
        }

        schedule(target, -1)
        while (!current.isEmpty() || !next.isEmpty()) {
            if (current.isEmpty()) {
                current = next
                next = MinHeap()
            }
            val index = current.removeFirst()
            for (ingredient in recipes[index].ingredients.keys) {
                if (reachable.add(ingredient)) schedule(ingredient, index)
            }
        }
        return reachable
    }

    /** Recipes with at least one result in [materials], in their original order. */
    fun recipesProducing(materials: Set<Material>): List<Recipe> = recipes.filter { recipe ->
        recipe.result.keys.any(materials::contains)
    }

    /**
     * Materials with no producer or with a production cycle. The target is the exception: when a
     * recipe produces it, it must be built rather than imported, or the LP would import the whole
     * plan.
     */
    fun importableMaterials(target: Material, materials: List<Material>): List<Material> =
        materials.filter { material ->
            material !in producers || material != target && material in cycleMembers
        }

    private fun findCycleMembers(): Set<Material> {
        val assigned = mutableSetOf<Material>()
        val cyclic = mutableSetOf<Material>()
        for (start in finishOrder().asReversed()) {
            if (!assigned.add(start)) continue
            val component = mutableListOf(start)
            val stack = ArrayDeque(listOf(start))
            while (stack.isNotEmpty()) {
                val current = stack.removeLast()
                for (next in dependents.getValue(current)) {
                    if (!assigned.add(next)) continue
                    component += next
                    stack.addLast(next)
                }
            }
            if (component.size > 1) cyclic += component
            else if (start in dependencies.getValue(start)) cyclic += start
        }
        return cyclic
    }

    /** Iterative depth-first finish order, avoiding recursion on long modded recipe chains. */
    private fun finishOrder(): List<Material> {
        val seen = mutableSetOf<Material>()
        val order = mutableListOf<Material>()
        for (start in dependencies.keys) {
            if (start in seen) continue
            val stack = ArrayDeque<Pair<Material, Boolean>>()
            stack.addLast(start to false)
            while (stack.isNotEmpty()) {
                val (material, finishing) = stack.removeLast()
                if (finishing) {
                    order += material
                    continue
                }
                if (!seen.add(material)) continue
                stack.addLast(material to true)
                for (next in dependencies.getValue(material)) {
                    if (next !in seen) stack.addLast(next to false)
                }
            }
        }
        return order
    }
}
