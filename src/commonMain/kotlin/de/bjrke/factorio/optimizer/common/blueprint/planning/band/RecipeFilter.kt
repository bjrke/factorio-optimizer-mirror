package de.bjrke.factorio.optimizer.common.blueprint.planning.band

import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.extractionCategories
import de.bjrke.factorio.optimizer.common.model.IndexedRecipe

/**
 * Whether a recipe can stand in the blueprint on its own: place-dependent recipes
 * (mining/pumping/harvesting) and compound processes are skipped, as are imports. Smelting is
 * planned; the optimizer's intermediate limit decides which smelting products are built. A recipe
 * may have any number of fluid results, because fluids leave a row through their own lanes, and any
 * number of solid results, each getting its own row output belt; row packing enforces
 * `MAX_ROW_BELTS` and by-product outputs become output sinks. An import is a synthetic
 * `Category.IMPORT` recipe, so buildability is decided from the recipe rather than the machine. The
 * target is not exempt here; `DirectFeedContext.included` seeds whatever production the optimizer
 * chose.
 */
internal fun buildable(recipe: IndexedRecipe) =
    recipe.categories.none { it in externallyProcessedCategories }

/**
 * Complex processes that are usually done elsewhere and therefore left out of a blueprint; their
 * products become imports. Only kept when the target itself comes from one of them. Oil refining
 * pulls in a long fluid chain, so its products not produced by a simple recipe stay imports. Simple
 * chemical-plant recipes (plastic, sulfur, ...) are not excluded; only their fluid inputs are.
 * Centrifuging is planned too; the optimizer discards its cyclic recipes separately. Smelting is
 * planned as well, so a furnace row is built when the optimizer keeps its product. Spoiling is
 * planned as a chest row, with its rate adjusted by `SpoilingPlan` before this filter is applied.
 */
private val externallyProcessedCategories =
    extractionCategories +
        setOf(
            Category.OIL_PROCESSING,
            Category.RECYCLING,
            Category.CRUSHING,
        )
