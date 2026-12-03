package de.bjrke.factorio.optimizer.common.blueprint.placing.special

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.isFree
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.distanceSq
import de.bjrke.factorio.optimizer.common.util.MinHeap

/**
 * Finds the free tiles that join two pole clusters farther apart than one wire reach. A wire
 * reaches in a circle, so the squared Euclidean distance to the nearest pole of the target cluster
 * is both the best-first priority and the connection test; the search has no [placer] changes of
 * its own. It expands every free tile in reach of a queued tile, not only the closest one, so a
 * dead end backtracks to the next-best tile instead of stopping the bridge. A bridge pole may only
 * take a tile that is inside the placer's rectangle, east of [westBound], free and not an inserter
 * end.
 *
 * [path] returns the new poles in placement order, or null when no free path exists.
 */
internal class PoleBridge(
    private val placer: LayoutPlacer,
    private val westBound: Int,
    private val inserterEnds: Set<Coordinate>,
    wireReach: Double,
) {
    private val wireReachSq = wireReach * wireReach

    /** How far a bridge step may jump; every jump is still checked against [wireReachSq]. */
    private val reach = wireReach.toInt()

    /** The free tiles to pole so [start] reaches [target], or null when no free path exists. */
    fun path(start: Set<Coordinate>, target: Set<Coordinate>): List<Coordinate>? {
        val heap = MinHeap<BridgeEntry>()
        val parents = mutableMapOf<Coordinate, Coordinate?>()
        val visited = mutableSetOf<Coordinate>()
        var sequence = 0
        for (pole in start) {
            visited += pole
            heap.add(BridgeEntry(pole, pole.nearestDistanceSq(target), 0, sequence++))
        }
        while (!heap.isEmpty()) {
            val entry = heap.removeFirst()
            // a start pole is already on the board; only a tile reached from the start can bridge
            if (parents[entry.tile] != null && entry.distanceSq <= wireReachSq) {
                return pathTo(entry.tile, parents)
            }
            for (dx in -reach..reach) {
                for (dy in -reach..reach) {
                    val candidate = Coordinate(entry.tile.x + dx, entry.tile.y + dy)
                    if (candidate.distanceSq(entry.tile) > wireReachSq) continue
                    if (!canPole(candidate) || !visited.add(candidate)) continue
                    parents[candidate] = entry.tile
                    val priority = candidate.nearestDistanceSq(target)
                    heap.add(BridgeEntry(candidate, priority, entry.steps + 1, sequence++))
                }
            }
        }
        return null
    }

    /** The squared distance from this tile to the nearest pole of [target]. */
    private fun Coordinate.nearestDistanceSq(target: Set<Coordinate>): Long = target.minOf {
        distanceSq(it)
    }

    /** The new poles on the chain from [tile] back to its start pole, in placement order. */
    private fun pathTo(
        tile: Coordinate,
        parents: Map<Coordinate, Coordinate?>,
    ): List<Coordinate> {
        val path = mutableListOf<Coordinate>()
        var current: Coordinate? = tile
        while (current != null) {
            path += current
            current = parents[current]
        }
        // the last tile is the start pole, which is already on the board
        return path.dropLast(1).asReversed()
    }

    /** Whether a bridge pole may take [tile]. */
    private fun canPole(tile: Coordinate) =
        tile.x >= westBound &&
            tile !in inserterEnds &&
            placer.bounds.contains(tile) &&
            placer.isFree(tile)
}

/** One queued bridge tile, ordered by its squared distance to the target network. */
private class BridgeEntry(
    val tile: Coordinate,
    val distanceSq: Long,
    val steps: Int,
    val sequence: Int,
) : Comparable<BridgeEntry> {
    override fun compareTo(other: BridgeEntry): Int =
        compareValuesBy(this, other, { it.distanceSq }, { it.steps }, { it.sequence })
}
