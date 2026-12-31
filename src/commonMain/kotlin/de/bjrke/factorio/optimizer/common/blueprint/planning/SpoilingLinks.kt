package de.bjrke.factorio.optimizer.common.blueprint.planning

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.SpoilingChestMachine
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineBody
import de.bjrke.factorio.optimizer.common.model.RecipeIndex

/** Which spoiling chests hand their input/output directly to a neighbor instead of over a belt. */
internal data class SpoilingLinks(
    val inputs: Set<RecipeIndex> = emptySet(),
    val outputs: Set<RecipeIndex> = emptySet(),
)

/**
 * The spoiling productions whose every placed chest has its input or result inserted directly. A
 * chest that still uses a belt on that side must stay sized for belt placement, and using a
 * conservative belt rate for a split row keeps every copy valid. `BlueprintPlan` re-reads this
 * after each band settle and re-sizes the chests, so a side that became direct gets direct inserter
 * throughput while a belt side never exceeds its placing rate.
 */
internal fun spoilingLinks(rows: List<PlannedRow>): SpoilingLinks {
    val inputs = mutableMapOf<RecipeIndex, Boolean>()
    val outputs = mutableMapOf<RecipeIndex, Boolean>()
    for (row in rows) {
        for ((index, machine) in row.machines.withIndex()) {
            if (machine.machineBody() != SpoilingChestMachine) continue
            val source = machine.recipe.ingredients.keys.single()
            val result = machine.recipe.result.keys.single()
            val inputDirect =
                row.links.any { link ->
                    link.material == source && consumerIndex(link) == index
                }
            val outputDirect =
                row.links.any { link ->
                    link.material == result && producerIndex(link) == index
                }
            inputs[machine.index] = (inputs[machine.index] ?: true) && inputDirect
            outputs[machine.index] = (outputs[machine.index] ?: true) && outputDirect
        }
    }
    return SpoilingLinks(
        inputs = inputs.filterValues { it }.keys,
        outputs = outputs.filterValues { it }.keys,
    )
}

private fun producerIndex(link: PlannedLink) = if (link.producerIsLeft) link.gap else link.gap + 1

private fun consumerIndex(link: PlannedLink) = if (link.producerIsLeft) link.gap + 1 else link.gap
