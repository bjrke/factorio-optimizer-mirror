package de.bjrke.factorio.optimizer.common.model

import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.game.prototype.productivityAdjustedResult

/**
 * One production in an optimization result. Equality is structural: a belted copy with another
 * [amount] stays a distinct production even though its [recipe] shares the recipe's result-local
 * slot.
 */
data class FactoryProduction(
    // the demanded material this recipe entry is labeled with; a recipe producing several needed
    // materials (e.g. scrap recycling) is labeled with the one it mostly supplies
    val material: Material,
    // the optimizer's recipe, carrying the result-local slot every post-optimizer lookup addresses
    val recipe: IndexedRecipe,
    val factory: Factory,
    val amount: Double = 0.0,
    val level: Int,
    // the stats the optimizer actually sized the machine with, derived from the prototype dump
    // when available; the curated [Factory] values are only the fallback
    val speed: Double = factory.speed,
    val productivity: Double = factory.productivity,
) {

    val index = recipe.index

    private val craftsPerSecond by lazy {
        val time = recipe.time
        if (time <= 0.0) 0.0 else speed / time
    }

    fun production(material: Material) = amount * outputPerMachine(material)

    fun consumption(material: Material) = amount * inputPerMachine(material)

    /**
     * Items of [material] one machine of this production makes per second. The productivity bonus
     * counts only for the part of the result not exempted by the recipe, so it belongs in the
     * ratio.
     */
    internal fun outputPerMachine(material: Material = this.material) =
        recipe.recipe.productivityAdjustedResult(material, productivity) * craftsPerSecond

    internal fun inputPerMachine(itemsPerCraft: Double) = itemsPerCraft * craftsPerSecond

    /** Items of [material] one machine of this production takes per second. */
    internal fun inputPerMachine(material: Material) =
        inputPerMachine(recipe.ingredients[material] ?: 0.0)

    override fun toString() = recipe.name
}

/**
 * Display order: by material, so a plan update (an excluded row that turns into an import, a
 * factory the optimizer re-picks) never moves a row. The recipe name breaks the tie when several
 * recipes produce the same material.
 */
val factoryProductionComparator =
    compareBy<FactoryProduction>({ it.material.name }, { it.recipe.name })

/**
 * The prototype identifier a result row shows beside the amount: the factory that runs the recipe,
 * or the surface's [Surface.importSource] for an import the surface cannot produce at all. An
 * import the intermediate limit, an exclusion or an unselected machine removed keeps the
 * infinity-chest placeholder, because the material can be made elsewhere on the same surface. A
 * base-game factory also keeps it: the landing pad and the platform hub are Space Age entities. The
 * blueprint marker is not affected; it stays the selected belt end.
 */
fun FactoryProduction.sourceIdentifier(
    surface: Surface,
    madeOnSurface: Boolean,
    spaceAge: Boolean,
): String =
    if (spaceAge && Category.IMPORT in recipe.categories && !madeOnSurface) surface.importSource
    else factory.identifier
