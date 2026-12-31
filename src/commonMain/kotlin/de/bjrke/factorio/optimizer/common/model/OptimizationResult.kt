package de.bjrke.factorio.optimizer.common.model

/**
 * One optimized plan for a target. [factories] is dense: one [FactoryProduction] per recipe slot
 * minted in production order (the running recipes, then the displayed imports), so a [RecipeIndex]
 * is the array slot its production becomes.
 */
data class OptimizationResult(
    val targetProduction: FactoryProduction,
    val factories: FullProductionMap<FactoryProduction>,
) {
    val target = targetProduction.material
}
