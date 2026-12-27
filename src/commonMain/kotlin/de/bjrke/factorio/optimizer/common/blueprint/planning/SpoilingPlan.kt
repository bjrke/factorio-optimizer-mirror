package de.bjrke.factorio.optimizer.common.blueprint.planning

import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.SpoilingChest
import de.bjrke.factorio.optimizer.common.game.prototype.itemStackSize
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.factorio.optimizer.common.model.FullProductionMap
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import kotlin.math.min

/**
 * Re-sizes spoiling productions from the optimizer's pseudo machine to chests. One chest holds
 * [SpoilingChest.slots] stacks of the smaller of its input and output stack sizes; one output
 * inserter also limits the rate. The resulting speed is the crafting-speed equivalent of those
 * limits, so the ordinary machine-count and belt-rate calculations size the chest row.
 */
internal fun OptimizationResult.withSpoilingChests(
    logistics: LogisticsCalculator,
    chest: SpoilingChest,
): OptimizationResult {
    val productions =
        factories.values.map { production ->
            if (production.factory != Factory.SPOILING) production
            else production.withSpoilingChestSpeed(logistics, chest)
        }
    if (productions == factories.values.toList()) return this
    val array = productions.toTypedArray()
    return OptimizationResult(
        targetProduction = array[targetProduction.index.value],
        factories = FullProductionMap(array),
    )
}

private fun FactoryProduction.withSpoilingChestSpeed(
    logistics: LogisticsCalculator,
    chest: SpoilingChest,
): FactoryProduction {
    val chestSpeed = spoilingChestSpeed(recipe.recipe, logistics, chest)
    return copy(speed = chestSpeed, amount = amount * speed / chestSpeed)
}

/** The crafting speed at which one chest and its one output inserter run [recipe]. */
internal fun spoilingChestSpeed(
    recipe: Recipe,
    logistics: LogisticsCalculator,
    chest: SpoilingChest,
): Double {
    val source = recipe.ingredients.keys.single()
    val result = recipe.result.entries.single()
    val stackSize = minOf(logistics.itemStackSize(source), logistics.itemStackSize(result.key))
    val chestCapacity = chest.slots * stackSize
    val inserterCapacity = logistics.placingThroughput() * recipe.time
    return min(chestCapacity.toDouble(), inserterCapacity) / result.value
}
