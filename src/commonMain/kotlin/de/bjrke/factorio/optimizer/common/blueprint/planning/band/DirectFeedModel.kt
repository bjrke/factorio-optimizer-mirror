package de.bjrke.factorio.optimizer.common.blueprint.planning.band

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.MAX_MATERIALS_PER_BELT
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.MAX_ROW_BELTS
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.beltRowBudget
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineRate
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.oneLaneCapacity
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.pairsNeeded
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.rowInputs
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.rowOutputs
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.factorio.optimizer.common.model.IndexSet
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import de.bjrke.factorio.optimizer.common.model.ProductionMap
import de.bjrke.factorio.optimizer.common.model.RecipeIndex
import de.bjrke.factorio.optimizer.common.model.SparseProductionMap
import de.bjrke.factorio.optimizer.common.util.EPSILON
import kotlin.math.max

/** Upper bound on the machines of one direct-feed band, so a band cannot run away. */
const val GROUP_MAX_MACHINES = 10

/**
 * A band with more than one link stays one machine shorter, keeping wide rows powerable. A wide
 * band forces belt crossings (which can only tunnel), and a longer multi-link band can leave
 * inserters outside pole coverage.
 */
internal const val MULTI_LINK_MAX_MACHINES = 9

/** The longest window a group with [links] links may build. */
internal fun maxBandMachines(links: Int) =
    if (links > 1) MULTI_LINK_MAX_MACHINES else GROUP_MAX_MACHINES

/** The most recipes one band cycle may hold; the arrangement search is bounded by this. */
internal const val MAX_BAND_RECIPES = 8

/** The longest cycle ratio `p + q` one link may be simplified to for scoring. */
internal const val MAX_RATIO_MACHINES = 6

/** Slack for the floating point rate and supply comparisons. */
internal const val FEED_EPSILON = EPSILON

/** How much an underfed pattern costs against an exact ratio. */
internal const val UNDERFEED_PENALTY = 3.0

/** How much an overfed pattern costs against an exact ratio; overfeed is allowed. */
internal const val OVERFEED_PENALTY = 0.5

/** The producer-to-consumer machine ratio `producer:consumer` of one scoring cycle. */
internal data class CycleRatio(val producer: Int, val consumer: Int)

/** A preferred small cycle for a link ratio and the score [penalty] of using it. */
internal data class CycleFit(val machines: CycleRatio?, val penalty: Double)

/**
 * The preferred small cycle `p:q` (producer machines per consumer machine) for [ratio], and the
 * cost of using it. A ratio below the pattern is underfed and costs more than an overfed one, but
 * neither is a hard rejection: the window's plan-rate flow decides whether it can be built.
 */
internal fun cycleFit(ratio: Double): CycleFit {
    if (ratio <= 0.0) return CycleFit(null, Double.MAX_VALUE)
    var best: CycleRatio? = null
    var bestPenalty = Double.MAX_VALUE
    for (sum in 2..MAX_RATIO_MACHINES) {
        for (p in 1 until sum) {
            val q = sum - p
            val value = p.toDouble() / q
            val under = max(0.0, ratio - value) / ratio
            val over = max(0.0, value - ratio) / ratio
            val penalty = under * UNDERFEED_PENALTY + over * OVERFEED_PENALTY
            if (penalty < bestPenalty - FEED_EPSILON) {
                best = CycleRatio(p, q)
                bestPenalty = penalty
            }
        }
    }
    return CycleFit(best, bestPenalty)
}

/** The preferred small cycle for [ratio], or null when the ratio is not positive. */
internal fun cycleRatio(ratio: Double) = cycleFit(ratio).machines

/** The cost of the preferred small cycle for [ratio]. */
internal fun cyclePenalty(ratio: Double) = cycleFit(ratio).penalty

/** The belt rows [links] need, ignoring lane capacity: the quick pre-filter for growth. */
internal fun bandBeltRows(links: List<FeedLink>): Int {
    val internal = links.mapTo(mutableSetOf()) { it.material }
    val productions =
        links
            .flatMap { listOf(it.producer.production, it.consumer.production) }
            .distinctBy { it.index }
    val inputs =
        productions.flatMapTo(mutableSetOf()) { production ->
            production.recipe.ingredients.keys.filterNot { it.isFluid || it in internal }
        }

    val outputs =
        productions.flatMapTo(mutableSetOf()) { production ->
            production.recipe.result.keys.filterNot { it.isFluid || it in internal }
        }

    val materials = (inputs + outputs).size
    val pairable = (inputs - outputs).size
    return materials - minOf(pairsNeeded(materials), pairable / MAX_MATERIALS_PER_BELT)
}

/** Whether [links] can still fit the row's belt budget before the expensive arrangement. */
internal fun bandBeltMayFit(links: List<FeedLink>) = bandBeltRows(links) <= MAX_ROW_BELTS

/**
 * Whether the arranged [plan] fits the row's four belt rows. This is the precise check: every
 * capacity-safe input pair shares a belt, so the machine rates decide which inputs pair without
 * losing throughput. Only a one-recipe plan may also pair an over-capacity input as a last resort;
 * a band with several recipes must fit without one, so a group that does not is rejected here and
 * its recipes are built as their own rows.
 */
internal fun DirectFeedContext.bandBeltFits(plan: BandPlan): Boolean {
    val internal = plan.feeds.mapTo(mutableSetOf()) { it.link.material }
    // A band repeats a production to balance its links. Spread the plan's machine need over those
    // copies, exactly as the finished plan's `machineRate` does, so the band is not sized for every
    // copy at full rate. Other rows may add copies later, which only lowers the final rate.

    fun bandRate(production: FactoryProduction) =
        machineRate(production, plan.copies[production.index] ?: 1, scale)

    val inputs = rowInputs(plan.machines, ::bandRate) - internal
    val outputs = rowOutputs(plan.machines, ::bandRate) - internal
    val allowOverCapacityPairs = plan.copies.size == 1
    return beltRowBudget(inputs, outputs, logistics.oneLaneCapacity(), allowOverCapacityPairs).fits
}

/** One machine-to-machine insertion an arrangement realizes. */
internal class BandFeed(
    val gap: Int,
    val link: FeedLink,
    val flow: Double,
    val producerIsLeft: Boolean,
)

/**
 * One arrangement of a group: the machine sequence, the insertions between the machines, and the
 * ratio penalty of the sequence, computed once so the comparator does not recount the machines.
 */
internal class BandPlan(
    val machines: List<FactoryProduction>,
    val feeds: List<BandFeed>,
    val ratioPenalty: Double,
) {
    val copies by lazy { machines.groupingBy { it.index }.eachCount() }
}

/**
 * One production in the direct-feed graph. A production may feed several consumers, so it is a
 * node, not a link: [ingredients] are the links to the producers of its inputs, and [consumers] are
 * the links that take its product.
 *
 * Keep one node per production and one [FeedLink] per producer/consumer/material triple, however
 * many paths reach them: a path-local copy or a parent edge would expand and size a shared producer
 * once per path. Fluids are never links, and a multi-producer material stays out by explicit policy
 * rather than by picking one of its links.
 */
internal class FeedNode(
    val ctx: DirectFeedContext,
    val production: FactoryProduction,
) {

    val material = production.material

    val recipe = production.recipe

    val index = production.index

    /**
     * The links that feed this production: one per in-plan producer of a solid ingredient. Fluids
     * are never links; a spoiling chest is an ordinary solid node, its own interface filters keep
     * unspoiled items out of its output. Multi-producer materials are not filtered here; the
     * explicit stone and solid-fuel policies keep them out of the direct-feed graph.
     */
    val ingredients by lazy {
        if (production.factory.chainedFluid) emptyList()
        else
            recipe.ingredients.keys
                .filterNot { it.isFluid }
                .flatMap { material ->
                    ctx.producers[material].orEmpty().map { ctx.feedLink(it, production, material) }
                }
    }

    /** Every plan consumer that takes any solid result. */
    val consumers: List<FeedLink> by lazy {
        if (production.factory.chainedFluid) emptyList()
        else
            recipe.result.keys
                .filterNot { it.isFluid }
                .flatMap { material ->
                    ctx.consumers[material].orEmpty().map { ctx.feedLink(production, it, material) }
                }
    }

    /**
     * Every ingredient link reachable from this node, once each. A production shared by several
     * consumers is expanded only the first time, so the walk terminates. Cyclic edges are not
     * filtered here; the optimizer's `unplannedRecipes` keeps real solid cycles out of the plan, so
     * the visited set is only a safety net. A future planned cycle needs an explicit policy (see
     * `knowledge/planning.md`).
     */
    fun traverse() = sequence {
        val visited = IndexSet(ctx.arraySize)

        context(seq: SequenceScope<FeedLink>)
        suspend fun FeedNode.walk() {
            if (!visited.add(index)) return
            for (link in ingredients) {
                seq.yield(link)
                link.producer.walk()
            }
        }

        walk()
    }

    override fun toString() = material.name
}

/**
 * The plan the direct-feed search walks: the [target] production, every [included] production, the
 * [scale] the plan is drawn at, the [logistics] that size the inserters, and the per-material
 * producer index. [optimizationResult] is the whole result the context was built from; the array
 * the result will become is why it is kept.
 *
 * [targetProduction] and [factories] default to that result's, but a subset context passes its own:
 * the belted pass runs on part of the plan, so [optimizationResult] then describes more than
 * [factories] holds.
 *
 * The search addresses needs, machine counts and window matches by [RecipeIndex], and a band builds
 * the context's production for a slot even when a link holds an equal copy. The belted pass builds
 * its copies in a context of its own, so they never meet the main plan's productions.
 */
internal data class DirectFeedContext(
    val optimizationResult: OptimizationResult,
    val targetProduction: FactoryProduction = optimizationResult.targetProduction,
    val factories: ProductionMap<FactoryProduction> = optimizationResult.factories,
    val logistics: LogisticsCalculator,
    val scale: Double = 1.0,
    /**
     * The productions that may consume a material in the whole plan. The belted pass runs on a
     * subset of the plan, so it passes the main context's productions here; the default is this
     * context's own [included] set. Keeping the whole plan in scope stops the belted pass from
     * internalizing a shared product just because its other consumer lies outside the subset.
     */
    val consumerScope: Iterable<FactoryProduction>? = null,
    /** The band search policy the finished plan applies on top of the arrangement. */
    val policy: BandPolicy = BandPolicy(),
) {
    val arraySize = factories.arraySize

    private val nodeCache = SparseProductionMap<FeedNode>(arraySize)

    val target = nodeOf(targetProduction)

    val producers =
        factories.values
            .flatMap { factory -> factory.recipe.result.keys.map { it to factory } }
            // stone is a byproduct of Vulcanus' lava recipes, so it is always imported instead of
            // being fed from one of several producers. A chained steam machine must start its own
            // row at the west edge, where its side water port can be fed.
            .filter { (m, p) ->
                m.name != "stone" && buildable(p.recipe) && !p.factory.chainedFluid
            }
            .groupBy({ (m, _) -> m }, { (_, p) -> p })
            .filterKeys { !it.isFluid }

    val consumers =
        factories.values
            .flatMap { factory -> factory.recipe.ingredients.keys.map { it to factory } }
            .filter { (_, p) -> buildable(p.recipe) && !p.factory.chainedFluid }
            .groupBy({ (m, _) -> m }, { (_, p) -> p })
            .filterKeys { !it.isFluid }

    /**
     * The target plus every production that alone supplies a solid material. The target is seeded
     * even when the optimizer runs several recipes for its material: it is always built, and its
     * inputs must still be reported as sources.
     *
     * Fluid producers other than the target do not appear in [producers], so they are never
     * included: rows do not pipe fluids, so a non-target fluid keeps its source marker. An unbarrel
     * recipe is therefore laid out only when its fluid is the selected target.
     */
    val included =
        SparseProductionMap<FactoryProduction>(arraySize) {
            for (production in producers.values.mapNotNull { it.singleOrNull() }) {
                this[production.index] = production
            }
            this[targetProduction.index] = targetProduction
        }

    /** The plan's consumers, including the ones outside a belted sub-plan. */
    val consumersInPlan = consumerScope ?: included.values

    /** The one node for [production], created on first use. */
    internal fun nodeOf(production: FactoryProduction) =
        nodeCache[production.index]
            ?: FeedNode(this, production).also { nodeCache[production.index] = it }

    /**
     * The feed links already built, keyed by the producer and consumer slots and the linked
     * material: one producer/consumer pair can share a solid and a fluid, and only the material
     * decides which edge a caller asks for. The key guarantees one [FeedLink] per triple; never
     * create a path-local edge. A plan holds few actual links, so a sparse map keeps only those
     * instead of a dense per-context table.
     */
    private val feedLinks = mutableMapOf<Triple<Int, Int, Material>, FeedLink>()

    fun feedLink(p: FactoryProduction, c: FactoryProduction, material: Material): FeedLink {
        val key = Triple(p.index.value, c.index.value, material)
        return feedLinks.getOrPut(key) { FeedLink(nodeOf(p), nodeOf(c), material) }
    }
}
