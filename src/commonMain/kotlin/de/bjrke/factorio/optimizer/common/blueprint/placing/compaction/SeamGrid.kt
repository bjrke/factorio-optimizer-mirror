package de.bjrke.factorio.optimizer.common.blueprint.placing.compaction

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.east
import de.bjrke.factorio.optimizer.common.core.model.north
import de.bjrke.factorio.optimizer.common.core.model.south
import de.bjrke.factorio.optimizer.common.core.model.west

/** A run end is stored as an offset into [SeamGrid.secondaryRange], or this sentinel. */
private const val NO_RUN = -1

/** Sentinel for an absent tile offset. */
private const val NO_TILE = -1

internal fun tileAt(orientation: SeamOrientation, primary: Int, secondary: Int) =
    if (orientation == SeamOrientation.VERTICAL) Coordinate(secondary, primary)
    else Coordinate(primary, secondary)

internal fun primaryOf(orientation: SeamOrientation, x: Int, y: Int) =
    if (orientation == SeamOrientation.VERTICAL) y else x

internal fun secondaryOf(orientation: SeamOrientation, x: Int, y: Int) =
    if (orientation == SeamOrientation.VERTICAL) x else y

/** The tiles along the corridor's flow axis; a splice joins these two sides. */
private fun alongTiles(orientation: SeamOrientation, tile: Coordinate) =
    if (orientation == SeamOrientation.VERTICAL) listOf(tile.west(), tile.east())
    else listOf(tile.north(), tile.south())

/** The tiles across the corridor: branches or side-loads here would be broken by the shift. */
internal fun acrossTiles(orientation: SeamOrientation, tile: Coordinate) =
    if (orientation == SeamOrientation.VERTICAL) listOf(tile.north(), tile.south())
    else listOf(tile.east(), tile.west())

private fun isRemovable(
    index: LayoutIndex,
    tile: Coordinate,
    orientation: SeamOrientation,
    forbidden: Set<Coordinate>,
): Boolean {
    if (tile in forbidden) return false
    val entity = index.at(tile) ?: return true
    return when (entity) {
        is BeltEntity ->
            when (orientation) {
                SeamOrientation.VERTICAL ->
                    (entity.direction == Direction.EAST || entity.direction == Direction.WEST) &&
                        beltCuttable(index, tile, entity, orientation)
                SeamOrientation.HORIZONTAL ->
                    (entity.direction == Direction.NORTH || entity.direction == Direction.SOUTH) &&
                        beltCuttable(index, tile, entity, orientation)
            }
        is PipeEntity -> pipeCuttable(index, tile, entity, orientation)
        else -> false
    }
}

/**
 * A pipe is spliceable only on a straight run: a pipe branching north/south (for a vertical seam),
 * a pipe-to-ground end or a machine tap next to it would be disconnected or short-circuited by the
 * shift, so those stop the corridor.
 */
private fun pipeCuttable(
    index: LayoutIndex,
    tile: Coordinate,
    pipe: PipeEntity,
    orientation: SeamOrientation,
): Boolean =
    alongTiles(orientation, tile).all { side ->
        when (val other = index.at(side)) {
            null -> true
            is PipeEntity -> other.material == pipe.material
            // a ground end or a machine tap would lose its connection
            else -> false
        }
    } &&
        acrossTiles(orientation, tile).none { side ->
            // a branch, a ground end or a machine tap would be split
            val other = index.at(side)
            other is Plumbing || other is MachineEntity
        }

/**
 * The removable runs of the current orientation. Each removable tile remembers the run it belongs
 * to; the run width is how wide a corridor through it can become.
 *
 * The runs are flat arrays over the exact rectangle [primaryRange] x [secondaryRange], indexed by
 * `(primary - primaryRange.first) * secondaryCount + (secondary - secondaryRange.first)`:
 * compaction builds this grid for every candidate seam, so a `Coordinate`-keyed map would hash on
 * the hot path. [undergroundSpans] is passed in because it is the same for every grid of one
 * orientation. Run ends are stored as offsets relative to [secondaryRange], never raw secondary
 * coordinates, because a secondary coordinate may itself be `-1`.
 */
internal class SeamGrid(
    val orientation: SeamOrientation,
    val primaryRange: IntRange,
    val secondaryRange: IntRange,
    index: LayoutIndex,
    forbidden: Set<Coordinate>,
    undergroundSpans: Set<Coordinate>,
) {
    val secondaryCount = secondaryRange.last - secondaryRange.first + 1

    val tileCount = (primaryRange.last - primaryRange.first + 1) * secondaryCount

    private val runFrom = IntArray(tileCount) { NO_RUN }
    private val runTo = IntArray(tileCount) { NO_RUN }
    private val runCost = IntArray(tileCount)

    init {
        val blocked = forbidden + undergroundSpans
        for (primary in primaryRange) {
            var secondary = secondaryRange.first
            while (secondary <= secondaryRange.last) {
                val tile = tileAt(orientation, primary, secondary)
                if (!isRemovable(index, tile, orientation, blocked)) {
                    secondary++
                    continue
                }
                val start = secondary
                while (
                    secondary + 1 <= secondaryRange.last &&
                        isRemovable(
                            index,
                            tileAt(orientation, primary, secondary + 1),
                            orientation,
                            blocked,
                        )
                ) {
                    secondary++
                }
                for (member in start..secondary) {
                    val offset = offset(primary, member)
                    runFrom[offset] = start - secondaryRange.first
                    runTo[offset] = secondary - secondaryRange.first
                    runCost[offset] =
                        if (index.at(tileAt(orientation, primary, member)) == null) 0 else 1
                }
                secondary++
            }
        }
    }

    fun offset(primary: Int, secondary: Int) =
        (primary - primaryRange.first) * secondaryCount + (secondary - secondaryRange.first)

    /** The removable run through the tile at [offset], or null when it is not removable. */
    fun run(offset: Int): IntRange? {
        val from = runFrom[offset]
        return if (from == NO_RUN) null
        else (secondaryRange.first + from)..(secondaryRange.first + runTo[offset])
    }

    fun cost(offset: Int) = runCost[offset]

    fun primaryAt(offset: Int) = primaryRange.first + offset / secondaryCount

    fun secondaryAt(offset: Int) = secondaryRange.first + offset % secondaryCount
}

private class SeamSearch(private val grid: SeamGrid) {
    private val secondaryCount = grid.secondaryCount
    private val bottleneck = IntArray(grid.tileCount) { NO_TILE }
    private val cost = IntArray(grid.tileCount)
    private val previous = IntArray(grid.tileCount) { NO_TILE }

    fun find(): CompactedSeam? {
        val first = grid.primaryRange.first
        val last = grid.primaryRange.last
        if (first > last) return null
        seed(first)
        for (primary in first + 1..last) extend(primary)
        val best = bestOn(last) ?: return null
        return CompactedSeam(grid.orientation, pathTo(best), bottleneck[best])
    }

    /** Seeds the first primary row: every removable run is a candidate seam start. */
    private fun seed(primary: Int) {
        for (secondary in grid.secondaryRange) {
            val offset = grid.offset(primary, secondary)
            val run = grid.run(offset) ?: continue
            bottleneck[offset] = run.last - run.first + 1
            cost[offset] = grid.cost(offset)
        }
    }

    /** Extends the seam into [primary] from the best of the three previous-row neighbors. */
    private fun extend(primary: Int) {
        for (secondary in grid.secondaryRange) {
            val offset = grid.offset(primary, secondary)
            val run = grid.run(offset) ?: continue
            val runWidth = run.last - run.first + 1
            val predecessor = bestPredecessor(primary, secondary, offset, runWidth) ?: continue
            bottleneck[offset] = minOf(bottleneck[predecessor], runWidth)
            cost[offset] = cost[predecessor] + grid.cost(offset)
            previous[offset] = predecessor
        }
    }

    private var best = NO_TILE
    private var bestWidth = 0
    private var bestCost = 0

    /**
     * The previous-row tile that leaves the widest bottleneck: wider wins, then cheaper, then the
     * northernmost/leftmost tile.
     */
    private fun bestPredecessor(
        primary: Int,
        secondary: Int,
        offset: Int,
        runWidth: Int,
    ): Int? {
        resetBest()
        val tileCost = grid.cost(offset)
        for (previousSecondary in secondary - 1..secondary + 1) {
            if (previousSecondary !in grid.secondaryRange) continue
            val previousOffset = grid.offset(primary - 1, previousSecondary)
            val previousWidth = bottleneck[previousOffset]
            if (previousWidth == NO_TILE) continue
            val width = minOf(previousWidth, runWidth)
            choose(width, cost[previousOffset] + tileCost, previousOffset)
        }
        return if (best == NO_TILE) null else best
    }

    /** The best seam end on [primary]: widest bottleneck, then cheapest, then leftmost. */
    private fun bestOn(primary: Int): Int? {
        resetBest()
        for (secondary in grid.secondaryRange) {
            val offset = grid.offset(primary, secondary)
            val width = bottleneck[offset]
            if (width == NO_TILE) continue
            choose(width, cost[offset], offset)
        }
        return if (best == NO_TILE) null else best
    }

    private fun pathTo(tile: Int): Map<Int, Int> {
        val path = HashMap<Int, Int>()
        var current = tile
        while (current != NO_TILE) {
            path[grid.primaryAt(current)] = grid.secondaryAt(current)
            current = previous[current]
        }
        return path
    }

    private fun resetBest() {
        best = NO_TILE
        bestWidth = 0
        bestCost = 0
    }

    private fun choose(width: Int, cost: Int, tile: Int) {
        val better =
            when {
                best == NO_TILE -> true
                width != bestWidth -> width > bestWidth
                cost != bestCost -> cost < bestCost
                else -> compareTiles(tile, best) < 0
            }
        if (better) {
            best = tile
            bestWidth = width
            bestCost = cost
        }
    }

    /** The final tie-break: the northernmost/leftmost tile wins. */
    private fun compareTiles(a: Int, b: Int): Int {
        val secondary = (a % secondaryCount).compareTo(b % secondaryCount)
        if (secondary != 0) return secondary
        return (a / secondaryCount).compareTo(b / secondaryCount)
    }
}

/**
 * The seam whose narrowest row still has the widest run: the layout's widest corridor. Ties go to
 * the seam that cuts fewer belts/pipes, then to the northernmost/leftmost one. A seam may step one
 * tile up or down per row.
 */
internal fun findSeam(grid: SeamGrid) = SeamSearch(grid).find()
