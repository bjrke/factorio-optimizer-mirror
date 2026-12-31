package de.bjrke.factorio.optimizer.common.blueprint.planning.band

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.MACHINE_COUNT_EPSILON
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.MAX_COPIES
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.plannedMachines
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import de.bjrke.factorio.optimizer.common.model.RecipeIndex
import de.bjrke.factorio.optimizer.common.model.SparseProductionMap
import kotlin.math.ceil
import kotlin.math.max

/**
 * The plan-time band search policy: materials that seed the search first because their belt lane is
 * too small, and recipe sets the finished plan could not pack and must not band.
 */
internal data class BandPolicy(
    val forcedMaterials: Set<Material> = emptySet(),
    val rejectedGroups: Set<Set<RecipeIndex>> = emptySet(),
)

/**
 * The rows a plan builds; a plain row repeats one recipe, a band interleaves several.
 *
 * [beltRates] is the rate each solid output has to carry over a belt at the drawn scale: the
 * consumers outside the direct links plus, for the target, its external delivery. It is the rate
 * the plan must deliver, not what the whole machines could make, because an overproducing machine
 * is throttled by its product belt.
 *
 * [bandOverflow] is set for a forced material whose band did not fit [maxBandMachines]: the ratio
 * by which the plan is too large for that band. The plan shrinks by it before it fits a product
 * lane, so the material is inserted machine to machine instead of falling back onto a belt whose
 * lane would then shrink the plan to a different baseline.
 *
 * Each material has one belted source: a band's linked product never counts as belt output and a
 * fully linked recipe gets no belted row, so its surplus cannot leave the row, while the belted row
 * still covers every outside consumer.
 */
internal data class DirectFeed(
    val rows: List<PlannedRow>,
    val beltRates: Map<Material, Double>,
    val bandOverflow: Map<Material, Double> = emptyMap(),
    val overCapacityOutputs: Map<Material, Double>,
)

/** Splits the plan into band rows, the target row and the remaining belted rows. */
internal fun DirectFeedContext.build(): DirectFeed {
    val candidates = candidateLinks()
    val bandPlans = maximalGroups(candidates)
    val bands = buildBands(bandPlans)
    val built = bands.flatMap { it.machines }.groupingBy { it }.eachCount()
    val onBelt = onBeltOf(bandPlans)
    val demand = beltDemand(bandPlans)
    val belted =
        included.values
            .sortedBy { it.recipe.name }
            .mapNotNull { belted(it, demand.perRecipe[it.index], onBelt, built) }
    val rows = bands + targetRow(built) + beltedBands(belted)
    val bandOverflow =
        bandOverflow(
            candidates,
            rows.flatMapTo(mutableSetOf()) { row -> row.links.map { it.material } },
        )
    val beltRates = demand.perMaterial
    val overCapacityOutputs = overCapacityOutputs(rows, beltRates)

    return DirectFeed(rows, beltRates, bandOverflow, overCapacityOutputs)
}

/**
 * The shrink ratio of every forced material that a band did not take, when the band's whole-machine
 * need is what kept it out. A forced link is the seed of its own group and growth never adds a link
 * that does not fit, so an unbanded forced pair is over the budget itself. A material the group
 * dropped for another reason (a belt-row limit) is absent: shrinking would not help.
 */
private fun DirectFeedContext.bandOverflow(
    candidates: List<FeedLink>,
    bandedMaterials: Set<Material>,
) = buildMap {
    val budget = maxBandMachines(links = 1)
    for (material in policy.forcedMaterials) {
        if (material in bandedMaterials) continue
        val link = candidates.firstOrNull { it.material == material } ?: continue
        val needs = groupNeeds(listOf(link)) ?: continue
        val machines =
            needs.values.sumOf { need ->
                ceil(max(1.0, need) - FEED_EPSILON).toInt()
            }
        if (machines > budget) put(material, machines.toDouble() / budget)
    }
}

/**
 * Runs the same band search over the belted rows. A recipe that still has belt consumers can be
 * direct-fed from its producer even when the main band already inserts it: the belted rows are
 * copied with their whole-machine amount and planned at scale 1. The copy shares the recipe
 * identity but differs in its amount, so it stays a distinct production value and can sit in a row
 * of its own.
 */
private fun DirectFeedContext.beltedBands(rows: List<PlannedRow>): List<PlannedRow> {
    if (rows.size < 2) return rows
    val productions = rows.map { it.machines.first().copy(amount = it.machines.size.toDouble()) }
    val rowProductions =
        SparseProductionMap<FactoryProduction>(arraySize) {
            for (element in productions) {
                this[element.index] = element
            }
        }
    // the belted pass must still see the main plan's consumers, so a shared product is not
    // internalized just because its other consumer is in the main band
    val scope = included.values.map { production -> rowProductions[production.index] ?: production }
    val context =
        DirectFeedContext(
            optimizationResult = optimizationResult,
            targetProduction = productions.first(),
            factories = rowProductions,
            logistics,
            scale = 1.0,
            consumerScope = scope,
            policy = BandPolicy(rejectedGroups = policy.rejectedGroups),
        )
    val plans = context.maximalGroups(context.linksBetween(productions))
    if (plans.isEmpty()) return rows
    val banded = plans.flatMapTo(mutableSetOf()) { plan -> plan.copies.keys }
    return buildBands(plans) + rows.filterNot { it.machines.first().index in banded }
}

/** Every solid producer link between the [productions], for the belted band search. */
private fun DirectFeedContext.linksBetween(productions: Collection<FactoryProduction>) =
    productions
        .flatMap { consumer ->
            consumer.recipe.ingredients.keys
                .filterNot { it.isFluid }
                .flatMap { material ->
                    producers[material]
                        .orEmpty()
                        .filter { it != consumer }
                        .map { feedLink(it, consumer, material) }
                }
        }
        .distinct()

/** Builds one row per arranged band, with its machine sequence and the links between them. */
private fun buildBands(bandPlans: List<BandPlan>) = bandPlans.map { plan ->
    PlannedRow(
        machines = plan.machines,
        links =
            plan.feeds.map {
                PlannedLink(it.gap, it.link.material, it.flow, it.producerIsLeft)
            },
    )
}

/**
 * Machines a band builds whose products still leave it over a belt, i.e. the band's output as
 * opposed to a link that is inserted machine to machine; those already supply the belted consumers.
 * Each solid result has its own belt unless the band links that material, so a multi-solid producer
 * can internalize one product while another leaves on a belt. A material a band links cannot be
 * exported by its row; the belted row must still cover the outside consumers.
 */
private fun onBeltOf(bandPlans: List<BandPlan>) =
    buildMap<Pair<RecipeIndex, Material>, Int> {
        for (plan in bandPlans) {
            val linked = plan.feeds.mapTo(mutableSetOf()) { it.link.material }
            for ((recipeIndex, machines) in plan.copies) {
                val recipe = plan.machines.first { it.index == recipeIndex }.recipe
                for (material in recipe.result.keys) {
                    if (material.isFluid || material in linked) continue
                    val key = recipeIndex to material
                    this[key] = (this[key] ?: 0) + machines
                }
            }
        }
    }

/**
 * The rate every belted production still has to cover: each consumer outside the direct links, at
 * the rate the plan was sized for, grouped by the recipe that alone produces the material and by
 * material. The per-material map is the rate the product belt has to deliver; the target's external
 * delivery is added to it because the target is a sink rather than a consumer. A band's internal
 * material never gets a belt.
 */
private fun DirectFeedContext.beltDemand(bandPlans: List<BandPlan>): BeltDemand {
    val groupedTriples =
        bandPlans
            .flatMap { it.feeds }
            .map { Triple(it.link.material, it.link.producer.index, it.link.consumer.index) }
            .toSet()
    val perRecipe = mutableMapOf<RecipeIndex, MutableMap<Material, Double>>()
    val perMaterial = mutableMapOf<Material, Double>()
    for (consumer in included.values) {
        for (material in consumer.recipe.ingredients.keys) {
            if (material.isFluid) continue
            val producer = producers[material]?.singleOrNull() ?: continue
            if (Triple(material, producer.index, consumer.index) in groupedTriples) continue
            val rate = consumer.consumption(material) * scale
            val rates = perRecipe.getOrPut(producer.index) { mutableMapOf() }
            rates[material] = (rates[material] ?: 0.0) + rate
            perMaterial[material] = (perMaterial[material] ?: 0.0) + rate
        }
    }
    val targetMaterial = target.production.material
    if (!targetMaterial.isFluid) {
        perMaterial[targetMaterial] = (perMaterial[targetMaterial] ?: 0.0) + scale
    }
    return BeltDemand(
        perRecipe.mapValues { (_, rates) -> rates.toMap() },
        perMaterial.toMap(),
    )
}

/** The belted production rates by recipe and material and the delivered rates by material. */
private data class BeltDemand(
    val perRecipe: Map<RecipeIndex, Map<Material, Double>>,
    val perMaterial: Map<Material, Double>,
)

/**
 * One belted production per recipe: what the consumers that are not direct-fed still need, at the
 * rate the plan was sized for, less what a band's own surplus already puts on a belt. A recipe with
 * several solid results needs the maximum machine count over its per-material requirements, because
 * one machine makes every result at once. A recipe with no consumer outside the direct links gets
 * no belted row. The target row is [targetRow]'s job, so a target that another included recipe
 * consumes cannot get a second row here.
 */
private fun DirectFeedContext.belted(
    production: FactoryProduction,
    demand: Map<Material, Double>?,
    onBelt: Map<Pair<RecipeIndex, Material>, Int>,
    built: Map<FactoryProduction, Int>,
): PlannedRow? {
    if (production == target.production) return null
    val rates = demand.orEmpty()
    val needed = requiredMachines(production, rates, onBelt)
    val leftover = (plannedMachines(production, scale) - (built[production] ?: 0)).coerceAtLeast(0)
    val machines = maxOf(needed, leftover).coerceIn(0, MAX_COPIES)
    val hasDemand = rates.values.sum() > 0.0
    return if (!hasDemand || machines <= 0) null
    else {
        PlannedRow.copies(production, machines)
    }
}

/** The most machines any solid result of [production] needs to cover [rates] beyond [onBelt]. */
private fun requiredMachines(
    production: FactoryProduction,
    rates: Map<Material, Double>,
    onBelt: Map<Pair<RecipeIndex, Material>, Int>,
): Int {
    var needed = 0
    for (material in production.recipe.result.keys) {
        if (material.isFluid) continue
        val rate = rates[material] ?: 0.0
        if (rate <= 0.0) continue
        val perMachine = production.outputPerMachine(material)
        if (perMachine <= 0.0) continue
        val required =
            (ceil(rate / perMachine - MACHINE_COUNT_EPSILON).toInt() -
                    (onBelt[production.index to material] ?: 0))
                .coerceAtLeast(0)
        needed = maxOf(needed, required)
    }
    return needed
}

/** The target always needs a row of its own when no band built it. */
private fun DirectFeedContext.targetRow(built: Map<FactoryProduction, Int>): List<PlannedRow> {
    val targetProduction = target.production
    return if ((built[targetProduction] ?: 0) > 0) emptyList()
    else listOf(PlannedRow.copies(targetProduction, plannedMachines(targetProduction, scale)))
}

/**
 * Splits a plan's recipes into belted productions and direct-feed bands.
 *
 * A solid input whose producer and consumer can be arranged in a small whole-machine pattern is
 * inserted machine-to-machine instead of coming over a belt, so the band holds both recipes
 * interleaved. The window is sized by the plan's actual rates: overfeed is allowed and a partly
 * used machine is fine, but no consumer may be underfed. A material the consumers outside the bands
 * still need — after what a band's own producers put on a belt — gets one belted production, sized
 * at the rate the plan was drawn for. Anything that does not fit a band keeps its plan machine
 * count and stays belted.
 *
 * [forcedMaterials] are the materials whose delivered belt rate exceeds one lane; their links seed
 * the band search first, so the plan direct-feeds them instead of thinning every row.
 * [rejectedGroups] are the recipe sets the finished plan could not place; they stay belted.
 */
internal fun directFeed(
    optimizationResult: OptimizationResult,
    logistics: LogisticsCalculator,
    scale: Double = 1.0,
    policy: BandPolicy = BandPolicy(),
) =
    DirectFeedContext(
            optimizationResult,
            logistics = logistics,
            scale = scale,
            consumerScope = null,
            policy = policy,
        )
        .build()
