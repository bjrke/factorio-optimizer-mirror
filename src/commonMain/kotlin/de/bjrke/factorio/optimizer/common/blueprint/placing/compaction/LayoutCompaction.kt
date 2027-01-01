package de.bjrke.factorio.optimizer.common.blueprint.placing.compaction

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.layoutExtent
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.east
import de.bjrke.factorio.optimizer.common.core.model.south

/**
 * The two ways a layout is compacted: a vertical seam runs north to south and shrinks the width, a
 * horizontal seam runs west to east and shrinks the height.
 */
internal enum class SeamOrientation {
    VERTICAL,
    HORIZONTAL,
}

/**
 * A winding seam through the layout. [path] maps the coordinate the seam travels along (the row of
 * a vertical seam, the column of a horizontal one) to the tile it cuts in that row/column. [width]
 * is how many tiles the seam can be widened into a corridor before it hits something it cannot
 * remove.
 */
internal data class CompactedSeam(
    val orientation: SeamOrientation,
    val path: Map<Int, Int>,
    val width: Int,
)

/**
 * A layout after one seam corridor was removed, together with the corridor's [width]. [pinnedShift]
 * is how far the pinned import group moved on that axis, so the caller can keep its pin set
 * current.
 */
internal data class CompactionResult(
    val entities: List<LayoutEntity>,
    val width: Int,
    val orientation: SeamOrientation,
    val pinnedShift: Int,
    /** The seam path tiles, so a rejected candidate can be avoided next time. */
    val seamTiles: Set<Coordinate>,
)

/** How many different seams one call tries before it gives up. */
private const val MAX_SEAM_ATTEMPTS = 8

/**
 * Finds the widest removable corridor in [index] along [orientation] and removes it in one shift.
 * The corridor is bounded by the seam: every tile inside it must be empty or a spliceable
 * belt/pipe, and the two sides stay on their own side. Everything beyond the corridor moves one
 * corridor width towards the seam, so the layout shrinks by exactly that width. The caller owns
 * [index], so a pass can hand the same grid to both orientations.
 *
 * Returns `null` when no corridor shrinks the layout, or when every candidate fails
 * [validateLayout]. [forbidden] keeps a caller from finding a seam it already rejected. [pinned]
 * tiles (the import markers) may not be moved, so the import bus keeps its straight column.
 */
internal fun nextCompaction(
    index: LayoutIndex,
    orientation: SeamOrientation,
    forbidden: Set<Coordinate> = emptySet(),
    pinned: Set<Coordinate> = emptySet(),
    westBound: Int = Int.MIN_VALUE,
): CompactionResult? {
    if (index.isEmpty) return null
    val blocked = forbidden.toMutableSet()
    // the same underground runs block every seam attempt of this orientation
    val undergroundSpans = parallelUndergroundSpans(index, orientation)
    repeat(MAX_SEAM_ATTEMPTS) {
        val grid =
            SeamGrid(
                orientation,
                primaryRange(index, orientation),
                secondaryRange(index, orientation),
                index,
                blocked,
                undergroundSpans,
            )
        val seam = findSeam(grid) ?: return null
        var width = seam.width
        while (width >= 1) {
            val corridor = corridorOf(grid, seam, width) ?: break
            // never pull an imported row's factory edge west of its input lane
            if (
                orientation == SeamOrientation.VERTICAL &&
                    corridor.values.any { range -> range.first < westBound }
            ) {
                width--
                continue
            }
            val (candidate, pinnedShift) =
                CorridorShift(index, corridor, orientation, pinned, width).shift() ?: break
            if (shrinks(index, candidate, orientation) && validateLayout(candidate).isEmpty()) {
                return CompactionResult(
                    candidate,
                    width,
                    orientation,
                    pinnedShift,
                    seam.path.mapTo(mutableSetOf()) { (primary, secondary) ->
                        tileAt(orientation, primary, secondary)
                    },
                )
            }
            width--
        }
        // the same path would be found again; rule it out and look for another corridor
        for ((primary, secondary) in seam.path) {
            blocked += tileAt(orientation, primary, secondary)
        }
    }
    return null
}

/** The rows of a vertical corridor or the columns of a horizontal one. */
private fun primaryRange(index: LayoutIndex, orientation: SeamOrientation) =
    if (orientation == SeamOrientation.VERTICAL) index.minY..index.maxY else index.minX..index.maxX

private fun secondaryRange(index: LayoutIndex, orientation: SeamOrientation) =
    if (orientation == SeamOrientation.VERTICAL) index.minX..index.maxX else index.minY..index.maxY

/**
 * The corridor around the seam: a [width]-tile slice of each row's removable run, kept as centered
 * on the seam as the run allows. Every row removes the same number of tiles, so the far side shifts
 * by exactly [width].
 */
private fun corridorOf(
    grid: SeamGrid,
    seam: CompactedSeam,
    width: Int,
): Map<Int, IntRange>? {
    if (width < 1) return null
    val corridor = HashMap<Int, IntRange>()
    for (primary in grid.primaryRange) {
        val secondary = seam.path[primary] ?: return null
        val run = grid.run(grid.offset(primary, secondary)) ?: return null
        val minStart = maxOf(run.first, secondary - width + 1)
        val maxStart = minOf(secondary, run.last - width + 1)
        if (minStart > maxStart) return null
        val start = minStart + (maxStart - minStart) / 2
        corridor[primary] = start until start + width
    }
    return corridor
}

private enum class CorridorSide {
    BEFORE,
    AFTER,
    INSIDE,
}

/**
 * One corridor shift: cut the belts/pipes inside it, move everything beyond it [width] tiles
 * towards the seam and leave the near side in place. An entity is never cut in half; a multi-tile
 * entity that would end up on both sides rejects the corridor.
 */
private class CorridorShift(
    private val index: LayoutIndex,
    private val corridor: Map<Int, IntRange>,
    private val orientation: SeamOrientation,
    private val pinned: Set<Coordinate>,
    private val width: Int,
) {
    private val result = ArrayList<LayoutEntity>(index.entities.size)
    private var pinnedSide: CorridorSide? = null

    fun shift(): Pair<List<LayoutEntity>, Int>? {
        for (entity in index.entities) {
            val side = sideOf(entity) ?: return null
            if (side == CorridorSide.INSIDE) continue
            if (!accept(entity, side)) return null
        }
        return result to if (pinnedSide == CorridorSide.AFTER) -width else 0
    }

    /** Keeps [entity] on its side, tracking which side the pinned import group is on. */
    private fun accept(entity: LayoutEntity, side: CorridorSide): Boolean {
        // every import marker/feed tile has to stay on the same side, so the markers keep one
        // column
        if (pinned.any { it in entity.area }) {
            val existing = pinnedSide
            if (existing == null) pinnedSide = side else if (existing != side) return false
        }
        result += if (side == CorridorSide.AFTER) entity.shifted(orientation, -width) else entity
        return true
    }

    /**
     * The side [entity] lies on, [CorridorSide.INSIDE] when it is a spliceable belt/pipe to cut, or
     * null when it straddles the corridor or would be cut though it is not spliceable.
     */
    private fun sideOf(entity: LayoutEntity): CorridorSide? {
        var side: CorridorSide? = null
        entity.area.forEachTile { x, y ->
            val range = corridor[primaryOf(orientation, x, y)] ?: return null
            val secondary = secondaryOf(orientation, x, y)
            val tileSide =
                when {
                    secondary < range.first -> CorridorSide.BEFORE
                    secondary > range.last -> CorridorSide.AFTER
                    else -> CorridorSide.INSIDE
                }
            if (tileSide == CorridorSide.INSIDE) {
                // only a plain belt/pipe is cut; every other entity is a wall
                if (entity !is BeltEntity && entity !is PipeEntity) return null
                // the import marker and its feed are the connection; never delete them
                if (pinned.any { it in entity.area }) return null
                return CorridorSide.INSIDE
            }
            if (side == null) side = tileSide else if (side != tileSide) return null
        }
        return side
    }
}

/**
 * Whether the shift actually shrank the layout: a corridor of only empty tiles leaves nothing on
 * one side, and an empty layout must never count as the smaller one. Only the extent matters here,
 * so this reads the candidate's bounds instead of building a second tile grid.
 */
private fun shrinks(
    before: LayoutIndex,
    after: List<LayoutEntity>,
    orientation: SeamOrientation,
): Boolean {
    // shortcut: one entity scan per candidate; if this ever shows, CorridorShift can carry the
    // bounds it already walks
    val extent = layoutExtent(after) ?: return false
    return if (orientation == SeamOrientation.VERTICAL) {
        extent.width < before.maxX - before.minX + 1
    } else {
        extent.height < before.maxY - before.minY + 1
    }
}

private fun LayoutEntity.shifted(orientation: SeamOrientation, amount: Int): LayoutEntity {
    val moved =
        if (orientation == SeamOrientation.VERTICAL) area.copy(topLeft = area.topLeft.east(amount))
        else area.copy(topLeft = area.topLeft.south(amount))
    return withArea(moved)
}
