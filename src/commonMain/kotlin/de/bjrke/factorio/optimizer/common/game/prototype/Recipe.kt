package de.bjrke.factorio.optimizer.common.game.prototype

import de.bjrke.factorio.optimizer.common.core.model.BIOCHAMBER_FUEL_NAME
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.context.GameContext

/** The parsed prototype data: every known material and recipe plus the machine and belt stats. */
data class ParsedRecipe(
    val materials: List<Material>,
    val recipes: List<Recipe>,
    /**
     * Crafting categories, speed and built-in productivity of the machines, derived from the
     * `data.raw` dump and keyed by the machine prototype name. [Factory] carries curated fallbacks
     * for synthetic tests that build a [ParsedRecipe] without a dump.
     */
    val machineStats: Map<String, MachineStats> = emptyMap(),
    /** Belt/inserter/pole/pump throughput and the fluid temperatures, derived from the dump. */
    val logistics: Logistics = Logistics(),
    /** The energy a burnable item releases, keyed by its material, derived from the dump. */
    val fuelValues: Map<Material, Double> = emptyMap(),
    /**
     * The physical properties of each surface, derived from the `surface-property` defaults and the
     * per-planet (or space-platform) overrides in the dump. [Surface] carries curated fallbacks for
     * synthetic tests that build a [ParsedRecipe] without a dump.
     */
    val surfaceProperties: Map<Surface, Map<SurfaceProperty, Int>> = emptyMap(),
    /** The surface these recipes were filtered for; selects surface-specific recipes. */
    val surface: Surface = Surface.NAUVIS,
    /**
     * The run's registries; [GameContext.materialRegistry] owns every [Material] in [recipes] and
     * policy materials share it.
     */
    val gameCtx: GameContext,
) {

    /**
     * The pseudo nutrient fuel owned by this parsed run. Creating it here keeps optimizer
     * construction from mutating the registry; it stays out of [materials], so it is not a target.
     *
     * Nothing produces this material, so the optimizer counts every biochamber's nutrient need as
     * an import. That import cost is what makes the Gleba spoiling choice pick jelly over yumako
     * mash (one processing biochamber makes twice the spoilable rate). Without this pseudo import
     * the LP's machine-count stage would prefer the faster 180 s mash over jelly's higher yield.
     */
    internal val biochamberFuel: Material =
        gameCtx.materialRegistry.Material(BIOCHAMBER_FUEL_NAME, prototypeName = "nutrients")

    /** The cached transitive usage counts and ordering of [recipes]. */
    val usage: RecipeUsage by lazy { RecipeUsage(recipes) }

    /**
     * Every material a map-extraction recipe in [recipes] supplies. Such a material is never
     * imported: it can always be extracted, so an exclusion naming it is ignored and it does not
     * count toward the intermediate limit.
     */
    val extractedMaterials: Set<Material> by lazy {
        buildSet {
            for (recipe in recipes) {
                if (recipe.extractsFromMap) addAll(recipe.result.keys)
            }
        }
    }

    /**
     * Every fluid an unbarrel recipe in [recipes] turns an imported barrel into. The fluid cannot
     * be shipped, so the unbarrel recipe is its only supply; an exclusion naming the fluid is
     * ignored.
     */
    val barrelledFluids: Set<Material> by lazy {
        buildSet {
            for (recipe in recipes) {
                if (recipe.isUnbarrel) addAll(recipe.result.keys.filter { it.isFluid })
            }
        }
    }

    /**
     * Materials an exclusion cannot replace: a map extraction or a fluid only a barrel supplies.
     */
    val nonExcludableMaterials: Set<Material> by lazy {
        extractedMaterials + barrelledFluids
    }

    /**
     * Every material a recipe in [recipes] produces, mines, pumps, harvests or collects, keyed by
     * the real prototype it stands for. This is the surface's own supply before a machine
     * selection, the intermediate limit or an exclusion removes a producer; matching by
     * [Material.prototypeName] keeps a pseudo plan material (the biochamber's nutrient fuel) with
     * its real item. An [Recipe.isUnbarrel] recipe is left out: it only turns an imported barrel
     * back into its fluid, so the fluid is not native to the surface.
     */
    private val producedPrototypeNames: Set<String> by lazy {
        recipes
            .filterNot { it.isUnbarrel }
            .flatMapTo(mutableSetOf()) { recipe ->
                recipe.result.keys.map { it.prototypeName }
            }
    }

    /**
     * Whether some recipe on this surface produces, mines, pumps, harvests or collects [material].
     * The optimizer's machine selection, intermediate limit and exclusions are not applied: a
     * material this returns true for is local to the surface, so its import stands for a producer
     * left out of the plan rather than a delivery from another planet. A fluid only an unbarrel
     * recipe supplies is not local: it stands for a barrel delivered by the cargo landing pad.
     */
    fun produces(material: Material): Boolean = material.prototypeName in producedPrototypeNames
}

/** The crafting-relevant stats of a machine prototype. */
data class MachineStats(
    val categories: Set<Category>,
    val speed: Double,
    val productivity: Double,
    /** The machine's energy use in watts at crafting speed 1; a fuelled machine consumes for it. */
    val energyUsage: Double = 0.0,
)

/** A recipe: its inputs, outputs, crafting time and the machine categories that can run it. */
data class Recipe(
    val name: String,
    val ingredients: Map<Material, Double>,
    val result: Map<Material, Double>,
    val time: Double,
    val categories: Set<Category>,
    val subgroup: Subgroup = Subgroup(),
    val surfaceConditions: List<SurfaceCondition> = emptyList(),
    /**
     * The amount of each result excluded from productivity bonuses, in the same expected-per-craft
     * units as [result]. An absent entry means the whole result is eligible for the bonus.
     */
    val ignoredByProductivity: Map<Material, Double> = emptyMap(),
)

/**
 * The amount of [material] one craft yields after applying [productivity]. A result can exempt part
 * of its yield from the bonus; the exempt portion is still produced.
 */
fun Recipe.productivityAdjustedResult(material: Material, productivity: Double): Double {
    val amount = result[material] ?: return 0.0
    val ignored = ignoredByProductivity[material] ?: 0.0
    return amount + (amount - ignored).coerceAtLeast(0.0) * productivity
}

/**
 * Whether this recipe empties a barrel: its `empty-barrel` subgroup turns one filled barrel back
 * into 50 of its fluid plus the empty barrel. The dump generates one per barrelled fluid; the
 * optimizer keeps only those whose fluid the surface cannot make itself (see
 * [ParsedRecipe.forSurface]).
 */
val Recipe.isUnbarrel: Boolean
    get() = subgroup.name == "empty-barrel"

/** The recipe-book subgroup a recipe belongs to, interned per name. */
@ConsistentCopyVisibility
data class Subgroup private constructor(val name: String) {

    companion object {
        private val cache = mutableMapOf<String, Subgroup>()

        operator fun invoke(name: String = "no subgroup") = cache.getOrPut(name) { Subgroup(name) }
    }
}
