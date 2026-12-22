package de.bjrke.factorio.optimizer.common.game.production

import de.bjrke.factorio.optimizer.common.game.context.MaterialRegistry
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.Subgroup
import de.bjrke.factorio.optimizer.common.game.prototype.SurfaceCondition
import de.bjrke.factorio.optimizer.common.game.prototype.category
import de.bjrke.factorio.optimizer.common.game.prototype.surfaceProperty
import kotlinx.serialization.json.JsonObject

private const val DEFAULT_AMOUNT = 1.0
private const val DEFAULT_PROBABILITY = 1.0
private const val DEFAULT_CATEGORY = "crafting"

/**
 * One entry of `data.raw.recipe`, or `null` when it is not a recipe the optimizer can model. The
 * caller owns the dump-level filtering (scrap reach); this function owns the recipe's own fields.
 */
internal fun MaterialRegistry.recipePrototype(
    name: String,
    element: JsonObject,
    subgroup: (String?) -> Subgroup,
): Recipe? {
    if (element.boolean("parameter") == true) return null

    // Filling a barrel is never planned, because nothing in a plan wants a filled barrel: the
    // fluid chain uses the fluid itself. Emptying one is kept: a fluid a surface cannot make has to
    // come in barrels, so the unbarrel recipe is the only way to produce it there. See
    // `Recipe.isUnbarrel` and `ParsedRecipe.forSurface`, which keep the ones a surface needs.
    val subgroupName = element.string("subgroup")
    if (subgroupName == "fill-barrel") return null

    val result = recipeResults(name, element)
    val ignoredByProductivity = recipeIgnoredByProductivity(element)
    if (result.isEmpty()) return null

    val categories = recipeCategories(element)
    if (categories.isEmpty()) return null

    val recycling = Category.RECYCLING in categories
    // hidden recipes are internal/cheat prototypes (loaders, infinity chests, ...);
    // the auto-generated lossy `*-recycling` recipes are hidden too, but they are
    // the recycler's real production recipes and must be kept.
    if (element.boolean("hidden") == true && !recycling) return null

    val ingredients = recipeIngredients(name, element)
    // a self-recycling recipe (an ingredient is also a result) is a lossy raw->raw
    // conversion that would let any resource "produce itself"; drop it.
    if (recycling && ingredients.keys.any { it in result.keys }) return null

    val time = element.number("energy_required") ?: 0.5
    require(time > 0.0) { "Recipe '$name' has non-positive energy_required: $time" }

    return Recipe(
        name = name,
        ingredients = ingredients,
        result = result,
        time = time,
        subgroup = subgroup(subgroupName),
        categories = categories,
        surfaceConditions = element.surfaceConditions(name),
        ignoredByProductivity = ignoredByProductivity,
    )
}

private fun MaterialRegistry.recipeResults(name: String, element: JsonObject) = buildMap {
    element.string("result")?.also {
        val amount = element.number("result_count") ?: DEFAULT_AMOUNT
        require(amount > 0.0) { "Recipe '$name' result '$it' has non-positive amount: $amount" }
        put(Material(it), amount)
    }
    for (entry in element.objects("results")) {
        val resultName = entry.string("name") ?: continue

        // recycling recipes express fractional yields via `extra_count_fraction`
        val extraCountFraction = entry.number("extra_count_fraction") ?: 0.0

        // on top of `amount` (usually 0), so they must be added, not replaced
        val amount = entry.number("amount") ?: DEFAULT_AMOUNT

        val total = (amount + extraCountFraction) * resultProbability(entry)
        require(total > 0.0) {
            "Recipe '$name' result '$resultName' has non-positive amount: $total"
        }
        put(Material(resultName), total)
    }
}

/** The per-result amounts excluded from productivity, normalized like the result amounts. */
private fun MaterialRegistry.recipeIgnoredByProductivity(element: JsonObject) = buildMap {
    for (entry in element.objects("results")) {
        val resultName = entry.string("name") ?: continue
        val ignored = entry.number("ignored_by_productivity") ?: continue
        if (ignored > 0.0) put(Material(resultName), ignored * resultProbability(entry))
    }
}

/**
 * The probability that a result is produced, from `probability`, `shared_probability` or
 * `independent_probability`.
 */
private fun resultProbability(result: JsonObject): Double =
    result.number("probability")
        ?: result.table("shared_probability").let {
            if (it.isEmpty()) null else (it.number("max") ?: 1.0) - (it.number("min") ?: 0.0)
        }
        ?: result.number("independent_probability")
        ?: DEFAULT_PROBABILITY

private fun MaterialRegistry.recipeIngredients(name: String, element: JsonObject) = buildMap {
    for (entry in element.objects("ingredients")) {
        entry.string("name")?.also {
            val amount = entry.number("amount") ?: DEFAULT_AMOUNT
            require(amount > 0.0) {
                "Recipe '$name' ingredient '$it' has non-positive amount: $amount"
            }
            put(Material(it), amount)
        }
    }
}

private fun recipeCategories(element: JsonObject) =
    element
        .strings("categories")
        .ifEmpty { listOf(DEFAULT_CATEGORY) }
        .mapNotNull(::category)
        .toSet()

/** The `surface_conditions` a prototype declares; also read for a synthetic launch recipe. */
internal fun JsonObject.surfaceConditions(recipeName: String? = null) =
    objects("surface_conditions").map { table ->
        val propertyName = table.string("property")
        val property =
            propertyName?.let(::surfaceProperty)
                ?: throw IllegalArgumentException(
                    "Unknown surface property '$propertyName'${recipeName?.let { " in recipe '$it'" }.orEmpty()}",
                )
        val min = table.number("min")?.toInt() ?: Int.MIN_VALUE
        val max = table.number("max")?.toInt() ?: Int.MAX_VALUE
        SurfaceCondition(property = property, range = min..max)
    }
