package de.bjrke.factorio.optimizer.common.game.prototype

import de.bjrke.factorio.optimizer.common.core.model.Material

private const val TICKS_PER_SECOND = 60.0

/**
 * The item rates of one inserter tier at a selected hand size and belt stacking. Separated from
 * [LogisticsCalculator] because the belt, pump and inserter counts only need these three rates.
 */
class InserterRate(
    private val stats: InserterStats,
    private val handSize: Int,
    private val beltStack: Int,
    /** The selected belt's speed in tiles per tick. */
    private val beltSpeed: Double,
) {
    /** Whether the selected inserter can stack items on a belt (only the stack inserter can). */
    val stacksOnBelt: Boolean
        get() = stats.stacksOnBelt

    /** Items per second a single inserter moves between storages, one turn being one cycle. */
    fun inserterThroughput() = stats.rotationSpeed * TICKS_PER_SECOND * handSize

    /**
     * Items per second a single inserter drops onto a belt. Every placement needs the belt to make
     * room for it, so the rate depends on the belt speed: a stack inserter fills one belt slot with
     * up to [beltStack] items, any other inserter places a single item per slot and therefore has
     * to wait for a free slot for each item.
     */
    fun placingThroughput(): Double {
        val slots = if (stacksOnBelt) (handSize + beltStack - 1) / beltStack else handSize
        val cycleTicks = 1.0 / stats.rotationSpeed + slots * beltSlotTicks()
        return handSize * TICKS_PER_SECOND / cycleTicks
    }

    /** Ticks the belt needs to move past the space a single item occupies on a lane. */
    private fun beltSlotTicks() = 1.0 / (beltSpeed * BeltTier.ITEMS_PER_LANE)
}

class LogisticsCalculatorSelection(
    val belt: BeltTier = BeltTier.FAST_TRANSPORT_BELT,
    val inserter: InserterTier = InserterTier.FAST_INSERTER,
    val lanes: Int = 2,
    val beltStack: Int = 1,
    val inserterStack: Int = 1,
)

/**
 * Turns a material rate (items or fluid per second) into the number of belts/inserters/pumps needed
 * to move it. The stats come from the dump ([Logistics]); a prototype missing there is not usable,
 * so there is no fallback.
 *
 * The counts are continuous so they line up with the fractional machine counts the optimizer
 * produces; callers round for display.
 */
class LogisticsCalculator(
    private val logistics: Logistics,
    val selection: LogisticsCalculatorSelection = LogisticsCalculatorSelection(),
) {
    val inserterStack = selection.inserterStack

    /** The requested belt stacking level (items per slot) from the URL or CLI. */
    val beltStack = selection.beltStack
    val lanes = selection.lanes
    val inserter = selection.inserter
    val belt = selection.belt

    private val inserterStats
        get() = logistics.inserters.getValue(inserter.identifier)

    /** The items per hand the selected inserter actually carries; never below its hand size. */
    val handSize
        get() = inserterStats.stackSize(inserterStack)

    /**
     * The selected inserter's rates at this hand size and belt stacking. Built on first use, so a
     * calculator over a partial prototype dump stays usable as long as it never needs these rates.
     */
    val rates by lazy {
        InserterRate(
            inserterStats,
            handSize,
            beltStack,
            logistics.belts.getValue(belt.identifier).speed,
        )
    }

    /** The items per belt slot a belt loaded by the selected inserter carries. */
    val inserterBeltStack: Int
        get() = beltStackFor(rates.stacksOnBelt)

    /** How far the selected belt tier may run underground, from its underground prototype. */
    val undergroundRange
        get() = logistics.belts.getValue(belt.identifier).undergroundRange

    /** The supply area and wire reach of every electric pole prototype, keyed by its name. */
    val poles
        get() = logistics.poles

    /** The item stack sizes by prototype name, used to size spoiling chests. */
    internal val itemStackSizes
        get() = logistics.itemStackSizes

    /** The default temperature of a fluid, for an infinity pipe source; 0 when unknown. */
    fun fluidTemperature(material: Material) = logistics.fluidTemperatures[material] ?: 0

    /** Items per second a single belt carries over [lanes] lanes with [stack] items per slot. */
    fun beltThroughput(stack: Int) =
        logistics.belts.getValue(belt.identifier).speed *
            TICKS_PER_SECOND *
            BeltTier.ITEMS_PER_LANE *
            lanes *
            stack

    /** Items per second a single inserter moves between storages, one turn being one cycle. */
    fun inserterThroughput() = rates.inserterThroughput()

    /** Items per second a single inserter drops onto a belt. */
    fun placingThroughput() = rates.placingThroughput()

    /** Fluid per second a single pump moves; the pipe network itself is not the limit. */
    fun pumpThroughput() = logistics.pumpRate

    fun beltCount(rate: Double, stack: Int) = rate / beltThroughput(stack)

    /** Inserters needed for [rate]; [ontoBelt] uses the slower belt-limited placing rate. */
    fun inserterCount(rate: Double, ontoBelt: Boolean = false) =
        if (ontoBelt) beltInserterCount(rate) else directInserterCount(rate)

    /** Inserters needed for [rate]; uses the slower belt-limited placing rate. */
    fun beltInserterCount(rate: Double) = rate / placingThroughput()

    /** Inserters needed for [rate]; uses the faster direct inserting rate. */
    fun directInserterCount(rate: Double) = rate / inserterThroughput()

    fun pumpCount(rate: Double) = rate / pumpThroughput()

    /**
     * The transport that moves [rate] units per second of [material] for [factory] on the
     * [isOutput] side of the machine: a fluid needs pumps (the pipe is fixed), a solid needs belts
     * and, unless the machine drops its product straight onto the belt, inserters. The side also
     * picks the stacking and the inserter rate, so the CLI listing and the preview read one rule.
     */
    fun transport(
        factory: Factory,
        material: Material,
        rate: Double,
        isOutput: Boolean,
    ): TransportCounts {
        if (material.isFluid) return TransportCounts(pumps = pumpCount(rate))
        val directOutput = isOutput && factory.outputsDirectly
        val outputStacks = if (directOutput) factory.stacksOnBelt else rates.stacksOnBelt
        val stack = if (isOutput) beltStackFor(outputStacks) else inserterBeltStack
        return TransportCounts(
            belts = beltCount(rate, stack),
            inserters = if (directOutput) 0.0 else inserterCount(rate, ontoBelt = isOutput),
            directOutput = directOutput,
        )
    }
}

/** The prototype stack size of [material], or one when the dump did not provide it. */
internal fun LogisticsCalculator.itemStackSize(material: Material) =
    itemStackSizes[material.prototypeName] ?: 1

/**
 * How [LogisticsCalculator.transport] moves one material: a fluid needs [pumps] and a pipe, a solid
 * needs [belts] plus [inserters] unless the machine fills the belt itself ([directOutput]).
 */
data class TransportCounts(
    val pumps: Double = 0.0,
    val belts: Double = 0.0,
    val inserters: Double = 0.0,
    val directOutput: Boolean = false,
)

/**
 * The items per belt slot a belt carries when its source [stacks]: the requested
 * [LogisticsCalculator.beltStack] for a stack inserter or a direct-output machine with
 * `stacksOnBelt`, otherwise a single item per slot. A fast or bulk inserter places single items, so
 * a belt it loads cannot carry the requested stack even when the belt capacity research allows it.
 */
internal fun LogisticsCalculator.beltStackFor(stacks: Boolean) = if (stacks) beltStack else 1
