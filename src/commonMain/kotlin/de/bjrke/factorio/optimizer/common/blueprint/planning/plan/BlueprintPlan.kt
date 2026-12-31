package de.bjrke.factorio.optimizer.common.blueprint.planning.plan

import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.SpoilingChest
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Upper bound on the machines of one recipe row, so a huge rate cannot explode the blueprint. */
internal const val MAX_COPIES = 24

/**
 * The solid belt rows one row can place: two above and two below its machines. A mixed input belt
 * carries two materials, one per lane, so a row can feed up to six imported inputs plus its
 * product. The row planner pairs only as many inputs as are needed to get back to this limit; a row
 * that still needs more rows reports a failure instead of losing a lane. Must match the belt
 * locations `FixedBeltLocation` offers.
 */
internal const val MAX_ROW_BELTS = 4

/** Slack for a machine count that should be whole but carries floating-point noise. */
internal const val MACHINE_COUNT_EPSILON = 1e-6

/** The outcome of turning an optimization result into a buildable plan. */
sealed interface BlueprintPlanResult {
    data class Planned(val plan: BlueprintPlan) : BlueprintPlanResult

    /**
     * Nothing (sensible) can be built, with a human-readable explanation. The web blueprint panel
     * renders nothing for an unavailable plan and keeps the reason on the disabled copy button.
     */
    data class Unavailable(val reason: String) : BlueprintPlanResult
}

/**
 * Whole machines a plan builds for [production] at [scale]: the count the optimizer sized, rounded
 * up, and never more than [MAX_COPIES]. A machine count that should be whole but carries floating
 * point noise must not round up.
 */
internal fun plannedMachines(production: FactoryProduction, scale: Double = 1.0): Int =
    ceil(production.amount * scale - MACHINE_COUNT_EPSILON).toInt().coerceIn(1, MAX_COPIES)

/**
 * The share of [production]'s full per-machine rate that [copies] placed machines run at when the
 * plan is drawn at [scale]. Clamped to one: a plan that rounded its machine count up cannot run a
 * machine above its full rate.
 */
internal fun machineRate(production: FactoryProduction, copies: Int, scale: Double): Double =
    (production.amount * scale / copies).coerceIn(0.0, 1.0)

/**
 * The blueprint label: the target plus, when the plan had to shrink to fit its product belts or
 * machine cap, how much of the requested rate it covers and how many copies reach the full rate.
 */
internal fun planLabel(target: Material, share: Double): String =
    if (share >= 1.0) target.name
    else {
        val percent = (share * 100).roundToInt()
        val copies = ceil(1.0 / share).toInt()
        "${target.name} ($percent%, place ${copies}x for full rate)"
    }

/**
 * The reduced production plan a blueprint is laid out from: the [rows] to build, the external
 * [sources] they draw from, and the [scale] the whole plan is drawn at. Capacity shrinks and target
 * rows capped at [MAX_COPIES] are reported by [label] as the covered share and the copies that
 * reach the requested rate.
 *
 * A [FactoryProduction] belongs to exactly one row: a row is the occurrence, so the same recipe in
 * two rows is two independent values, not one identity that has to be tracked. Producer lookup
 * scans [rows] by value; the plan keeps no derived recipe list or row allocation index.
 */
data class BlueprintPlan(
    val target: Material,
    val rows: List<PlannedRow>,
    /**
     * The external inputs the [rows] consume but none of them produces, derived from [rows] by
     * `plannedSources`. The layout places a source for exactly these materials, so the list cannot
     * drift from what the blueprint imports.
     */
    val sources: List<PlannedSource>,
    val scale: Double = 1.0,
    val label: String,
    /** The chest used by every spoiling row in this plan. */
    val spoilingChest: SpoilingChest = SpoilingChest.STEEL,
) {

    /**
     * The materials that enter the blueprint from outside, for the layout's import classification.
     * The layout reads this one set instead of recomputing imports, so its sources and the reported
     * plan cannot disagree.
     */
    val sourceMaterials: Set<Material>
        get() = sources.map { it.material }.toSet()

    private val placedMachines by lazy {
        rows.flatMap { it.machines }.groupingBy { it }.eachCount()
    }

    /**
     * The share of [production]'s full per-machine rate its placed copies run at. The plan's
     * [scale] spreads the optimizer's machine need over every copy the rows place, so a band that
     * repeats a production does not size its belts for each copy at full rate. Clamped to one: a
     * plan that rounded its machine count up cannot run a machine above its full rate.
     */
    fun machineRate(production: FactoryProduction): Double {
        val copies = placedMachines[production] ?: return 1.0
        return machineRate(production, copies, scale)
    }

    /**
     * The first row that puts [material] on a belt, or null when the plan imports it or consumes it
     * in place. A band inserts its link material machine to machine, so that product is not a belt
     * source; another row making the same material still can be.
     */
    fun producerOf(material: Material) = rows.firstOrNull {
        material in it.beltMaterials
    }

    /** The materials the plan puts on a belt at all. */
    val beltMaterials by lazy {
        rows.flatMap { it.beltMaterials }.toSet()
    }

    /**
     * The solid materials the layout exports: the solid target plus every solid row belt material
     * no row consumes as an ingredient. A multi-solid recipe puts each solid result on its own
     * output belt; an unconsumed by-product would otherwise leave a dead-end belt, so it gets its
     * own belt-end connector like the target. The target stays a sink even when another row
     * consumes it, keeping its output connector at the layout's southern edge.
     */
    val solidSinks: List<Material> by lazy {
        val consumed =
            rows.flatMapTo(mutableSetOf()) { row ->
                row.machines.flatMapTo(mutableSetOf()) { it.recipe.ingredients.keys }
            }
        buildList {
            if (!target.isFluid) add(target)
            for (material in beltMaterials) {
                if (material.isFluid || material == target || material in consumed) continue
                add(material)
            }
        }
    }
}

/**
 * One row a plan builds: one entry per machine, left to right, plus the direct insertions between
 * them. A plain recipe row repeats the same production; a direct-feed band holds its recipe
 * sequence. The row owns its productions, so a production needs no plan-wide identity.
 *
 * There is no row allocation index: structurally equal rows are separate occurrences, compare equal
 * and stay interchangeable. A recipe index is not a row index and must not collapse two rows.
 */
data class PlannedRow(
    /** The production of every machine, in machine order; the same recipe may repeat. */
    val machines: List<FactoryProduction>,
    /** The direct insertions of a band, by the gap they sit in; empty for a plain row. */
    val links: List<PlannedLink> = emptyList(),
) {
    init {
        require(machines.isNotEmpty()) { "a row needs at least one machine" }
        require(links.isNotEmpty() || productions.size == 1) {
            "a row without links builds one recipe"
        }
    }

    /** The productions this row builds, once each, in machine order. */
    val productions
        get() = machines.toSet()

    /**
     * The (machine index, material) pairs a link inserts directly into a machine. A link only
     * internalizes the consumer it reaches: another machine of the row may still take the same
     * material from a belt.
     */
    val internalInputs: Set<Pair<Int, Material>>
        get() =
            links.mapTo(mutableSetOf()) { link ->
                (if (link.producerIsLeft) link.gap + 1 else link.gap) to link.material
            }

    /** The link materials every consuming machine of this row takes through a link. */
    val fullyInternalInputs: Set<Material>
        get() {
            val incoming = internalInputs
            return links
                .mapTo(mutableSetOf()) { it.material }
                .filterTo(mutableSetOf()) { material ->
                    machines.withIndex().all { (index, machine) ->
                        material !in machine.recipe.ingredients || (index to material) in incoming
                    }
                }
        }

    /** The products a machine of this row puts on a belt rather than into a neighbor. */
    val beltMaterials
        get() =
            productions
                .flatMap { production ->
                    production.recipe.result.keys.filter { material ->
                        exports(production, material)
                    }
                }
                .toSet()

    /**
     * Whether [production]'s [material] leaves this row over a belt rather than into a neighbor.
     */
    fun exports(production: FactoryProduction, material: Material) =
        material in production.recipe.result.keys &&
            links.none { link -> link.material == material && producerOf(link) == production }

    /** The first production of this row that puts [material] on a belt. */
    fun producerOf(material: Material) = productions.firstOrNull {
        exports(it, material)
    }

    /** The production of the machine left (or right) of [link]'s gap. */
    fun producerOf(link: PlannedLink) =
        machines[if (link.producerIsLeft) link.gap else link.gap + 1]

    companion object {
        /** A plain row: [machines] copies of the same production. */
        fun copies(production: FactoryProduction, machines: Int) =
            PlannedRow(List(machines) { production })
    }
}

/**
 * One material inserted straight from one machine of a band into the next one, sitting in the gap
 * after machine [gap].
 */
data class PlannedLink(
    val gap: Int,
    val material: Material,
    /** Items per second crossing the gap, for the inserter count. */
    val flow: Double,
    /** Whether the producer is the left machine, i.e. the inserter picks up on the west side. */
    val producerIsLeft: Boolean,
)

/** An external input: one belt/pipe lane of [material] the plan consumes but does not produce. */
data class PlannedSource(val material: Material, val fluid: Boolean)
