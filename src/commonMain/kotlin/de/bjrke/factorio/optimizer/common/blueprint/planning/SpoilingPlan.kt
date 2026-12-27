package de.bjrke.factorio.optimizer.common.blueprint.planning

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.SpoilingChestMachine
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineBody
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.SpoilingChest
import de.bjrke.factorio.optimizer.common.game.prototype.itemStackSize
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.factorio.optimizer.common.model.FullProductionMap
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import de.bjrke.factorio.optimizer.common.model.RecipeIndex

/**
 * Re-sizes spoiling productions from the optimizer's pseudo machine to chests. One chest holds
 * [SpoilingChest.slots] stacks of the smaller of its input and output stack sizes; one input and
 * one output inserter also limit the rate. A side inserted directly into a neighbor uses the direct
 * inserter throughput, a belt side uses the slower belt-placing rate. The resulting speed is the
 * crafting-speed equivalent of those limits, so the ordinary machine-count and belt-rate
 * calculations size the chest row.
 */
internal fun OptimizationResult.withSpoilingChests(
    logistics: LogisticsCalculator,
    chest: SpoilingChest,
    directInputs: Set<RecipeIndex> = emptySet(),
    directOutputs: Set<RecipeIndex> = emptySet(),
): OptimizationResult {
    val productions =
        factories.values.map { production ->
            if (production.machineBody() != SpoilingChestMachine) production
            else {
                production.withSpoilingChestSpeed(
                    logistics,
                    chest,
                    inputDirect = production.index in directInputs,
                    outputDirect = production.index in directOutputs,
                )
            }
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
    inputDirect: Boolean,
    outputDirect: Boolean,
): FactoryProduction {
    val chestSpeed =
        spoilingChestSpeed(
            recipe.recipe,
            logistics,
            chest,
            inputDirect = inputDirect,
            outputDirect = outputDirect,
        )
    return copy(speed = chestSpeed, amount = amount * speed / chestSpeed)
}

/**
 * The crafting speed at which one chest and its inserters run [recipe]. A direct side transfers at
 * the inserter's storage rate; a belt side is bounded by dropping onto/from the belt.
 */
internal fun spoilingChestSpeed(
    recipe: Recipe,
    logistics: LogisticsCalculator,
    chest: SpoilingChest,
    inputDirect: Boolean = false,
    outputDirect: Boolean = false,
): Double {
    val source = recipe.ingredients.keys.single()
    val result = recipe.result.entries.single()
    val stackSize = minOf(logistics.itemStackSize(source), logistics.itemStackSize(result.key))
    val chestCapacity = chest.slots * stackSize
    val inputCapacity =
        (if (inputDirect) logistics.inserterThroughput() else logistics.placingThroughput()) *
            recipe.time
    val outputCapacity =
        (if (outputDirect) logistics.inserterThroughput() else logistics.placingThroughput()) *
            recipe.time
    return minOf(chestCapacity.toDouble(), inputCapacity, outputCapacity) / result.value
}
