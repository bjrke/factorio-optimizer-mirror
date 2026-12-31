package de.bjrke.factorio.optimizer.common.game.prototype

/**
 * Drops every recipe the [surface] cannot run and every spoiling recipe whose input it lacks.
 *
 * Among spoiling recipes that produce the same result, only the [SPOILING_RECIPE_CHOICES] fastest
 * survive. This lets the optimizer choose between the fast, productive organic sources without
 * rotating a 60-minute fruit, and keeps the slower sources and the nutrients-to-spoilage cycle out
 * of the reachable graph so the intermediate limit does not turn spoilage into an import.
 *
 * A fluid a surface cannot make itself has to arrive in barrels, so the dump's unbarrel recipes are
 * only candidates where no kept recipe supplies the fluid natively. This keeps the plan from
 * barrelling a fluid the surface can make (and whose native recipe is cheaper) while still letting
 * an imported fluid be unbarrelled. See [Recipe.isUnbarrel].
 *
 * This is a rulebook operation, not a URL codec: the entry points cache the result through
 * `RecipeLoader.forSurface`, so the parsed recipe set and its usage index are built once per
 * surface.
 *
 * The dump-wide [ParsedRecipe.materials] list is kept on purpose: the picker may offer a material
 * this surface cannot make, and `blueprintPlan` reports such a target as unavailable instead.
 * Recomputing the list from the kept recipes would hide those targets from the picker, while a
 * pasted URL still has to be rejected by the planner.
 */
fun ParsedRecipe.forSurface(surface: Surface): ParsedRecipe {
    val properties = surfaceProperties[surface] ?: surface.properties
    val kept = recipes.filter { it.runsOn(surface, properties) }

    // a fluid with a native producer must not be barrelled: its own recipe is the surface's supply
    val nativeProduced = buildSet {
        for (recipe in kept) {
            if (!recipe.isUnbarrel) addAll(recipe.result.keys.map { it.prototypeName })
        }
    }
    val applicable = kept.filter { it.appliesOn(nativeProduced) }

    // A spoiling recipe only makes sense where the spoiling item is actually produced. This keeps
    // bacteria (a free chest import on Fulgora) from being "imported only to be spoiled" into ore.
    val produced = buildSet {
        applicable.forEach {
            if (Category.SPOILING !in it.categories) addAll(it.result.keys)
        }
    }

    val spoilingCandidates = applicable.filter { recipe ->
        Category.SPOILING in recipe.categories && produced.containsAll(recipe.ingredients.keys)
    }
    val keptSpoiling =
        spoilingCandidates
            .groupBy { it.result.keys }
            .values
            .flatMap { candidates ->
                candidates
                    .sortedWith(compareBy({ it.time }, { it.name }))
                    .take(SPOILING_RECIPE_CHOICES)
            }
            .mapTo(mutableSetOf()) { it.name }

    return copy(
        recipes =
            applicable.filter { recipe ->
                Category.SPOILING !in recipe.categories || recipe.name in keptSpoiling
            },
        surface = surface,
    )
}

/**
 * How many spoiling recipes per result the optimizer may choose between. The surface filter keeps
 * this many fastest recipes, ties broken by name so the kept set is deterministic; slower recipes
 * and the nutrients-to-spoilage cycle stay out of the reachable graph.
 */
private const val SPOILING_RECIPE_CHOICES = 2

/** Whether this recipe can run on [surface], whose physical properties are [properties]. */
private fun Recipe.runsOn(
    surface: Surface,
    properties: Map<SurfaceProperty, Int>,
) =
    surface.accepts(surfaceConditions, properties) &&
        // the planet-labeled subgroup is only a fallback for recipes without explicit surface
        // conditions: some of those fit several surfaces, e.g. the quantum-processor (low pressure)
        // is also assembled on space platforms
        (surfaceConditions.isNotEmpty() || surface.accepts(subgroup)) &&
        categories.any(surface::accepts) &&
        (categories.none(extractionCategories::contains) || surface.acceptsResource(name)) &&
        // the auto-generated recycling recipes only exist where scrap is collected
        (Category.RECYCLING !in categories || surface == Surface.FULGORA)

/**
 * Whether this recipe survives the surface filter: every recipe does, except an unbarrel recipe
 * whose fluid some other kept recipe already produces natively.
 */
private fun Recipe.appliesOn(nativeProduced: Set<String>) =
    !isUnbarrel || result.keys.none { it.isFluid && it.prototypeName in nativeProduced }
