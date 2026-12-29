package de.bjrke.factorio.optimizer.common.game.production

import de.bjrke.factorio.optimizer.common.game.context.MaterialRegistry
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import kotlinx.serialization.json.JsonObject

/**
 * Extraction recipes representing raw resources taken from the map. The solid/fluid resources and
 * the offshore pump fluids are derived from the `data.raw` dump (`resource.minable` and the tiles
 * that carry a `fluid`); the special extraction mechanics that have no prototype recipe are
 * hardcoded below (harvesting fruit and trees, collecting asteroid chunks). Those only exist in
 * Space Age and are gated on [isSpaceAgeDump] so the base game does not offer materials it cannot
 * produce.
 */
fun MaterialRegistry.resourceRecipes(root: JsonObject) = buildList {
    addAll(minedResourceRecipes(root))
    addAll(offshorePumpFluids(root))
    if (root.isSpaceAgeDump()) {
        addAll(harvestedFruit())
        addAll(harvestedWood())
        addAll(asteroidCollectionRecipes())
    }
}

/**
 * Only the Space Age dump ships the agricultural tower, the fruit trees and the asteroid collector;
 * the `tree-seed` recipe marks that dump. The base game has no way to grow wood or fruit or to
 * collect asteroid chunks, so their extraction recipes must not be offered there.
 */
internal fun JsonObject.isSpaceAgeDump() = table("recipe").containsKey("tree-seed")

/** `data.raw.resource`: the resource the drill/pumpjack extracts and how long a unit takes. */
private fun MaterialRegistry.minedResourceRecipes(root: JsonObject) = buildList {
    for ((name, element) in root.table("resource").filterValueIsInstance<JsonObject>()) {
        add(minedResourceRecipe(name, element) ?: continue)
    }
}

private fun MaterialRegistry.minedResourceRecipe(name: String, element: JsonObject): Recipe? {
    val category = resourceCategory(element.string("category")) ?: return null
    val minable = element.table("minable")
    val result = minableResults(minable, this)
    if (result.isEmpty()) return null

    val ingredients =
        minable
            .string("required_fluid")
            ?.let { mapOf(Material(it) to (minable.number("fluid_amount") ?: 1.0)) }
            .orEmpty()

    return Recipe(
        name = name,
        ingredients = ingredients,
        result = result,
        time = minable.number("mining_time") ?: 1.0,
        categories = setOf(category),
    )
}

private fun resourceCategory(identifier: String?) =
    when (identifier) {
        null -> Category.MINING_BASIC_SOLID
        else -> miningCategory(identifier)
    }

private fun minableResults(minable: JsonObject, materials: MaterialRegistry) = buildMap {
    minable.string("result")?.also {
        put(materials.Material(it), minable.number("count") ?: 1.0)
    }
    for (entry in minable.objects("results")) {
        val resultName = entry.string("name") ?: continue
        put(materials.Material(resultName), entry.number("amount") ?: 1.0)
    }
}

/**
 * The offshore pump extracts whatever fluid the tile it is placed on carries. The dump's tiles
 * reference water, heavy oil, lava and ammoniacal solution.
 */
private fun MaterialRegistry.offshorePumpFluids(root: JsonObject) = buildList {
    val fluids =
        root.table("tile").values.mapNotNull { (it as? JsonObject)?.string("fluid") }.distinct()
    for (fluid in fluids) {
        add(
            Recipe(
                name = fluid,
                ingredients = emptyMap(),
                result = mapOf(Material(fluid) to 1.0),
                time = 1.0,
                categories = setOf(Category.OFFSHORE_PUMPING),
            ),
        )
    }
}

/**
 * On Gleba the agricultural tower plants one seed per tree, which grows for 5 minutes and yields 50
 * fruit. Processing fruit returns its seed at a 2% chance, so 50 fruit return one seed: the
 * planting loop balances without productivity and yields a surplus with it.
 */
private fun MaterialRegistry.harvestedFruit() = buildList {
    for (fruit in listOf("yumako", "jellynut")) {
        add(
            Recipe(
                name = fruit,
                ingredients = mapOf(Material("$fruit-seed") to 1.0),
                result = mapOf(Material(fruit) to 50.0),
                time = 300.0,
                categories = setOf(Category.HARVESTING),
            ),
        )
    }
}

/**
 * On Nauvis the agricultural tower plants tree seeds and harvests the grown trees for wood. A tree
 * takes 10 minutes to reach full maturity and yields the 4 wood a hand-mined tree gives.
 */
private fun MaterialRegistry.harvestedWood() = buildList {
    add(
        Recipe(
            name = "wood",
            ingredients = emptyMap(),
            result = mapOf(Material("wood") to 4.0),
            time = 600.0,
            categories = setOf(Category.HARVESTING),
        ),
    )
}

/**
 * Asteroid chunks are collected by the asteroid collector in space. The collector prototype has a
 * 0.2s mining time; the in-game chunk mix depends on where the platform is, so all chunk types are
 * assumed to drop at the same rate. Modelled as one recipe so a single collector serves every
 * chunk.
 */
private fun MaterialRegistry.asteroidCollectionRecipes() = buildList {
    add(
        Recipe(
            name = "asteroid-collection",
            ingredients = emptyMap(),
            result =
                listOf(
                        "metallic-asteroid-chunk",
                        "carbonic-asteroid-chunk",
                        "oxide-asteroid-chunk",
                        "promethium-asteroid-chunk",
                    )
                    .associate { Material(it) to 1.0 },
            time = 0.2,
            categories = setOf(Category.ASTEROID_COLLECTION),
        ),
    )
}
