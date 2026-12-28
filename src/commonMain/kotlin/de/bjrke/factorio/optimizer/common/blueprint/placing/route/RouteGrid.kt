package de.bjrke.factorio.optimizer.common.blueprint.placing.route

import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction

/**
 * The scores and predecessors of one route search, stored densely over its fixed box. Every node —
 * tile, heading and remaining straight run — has one index, so a lookup is array arithmetic instead
 * of hashing a node object. The box is fixed for the whole search and usually small; the tradeoff
 * is memory proportional to the box rather than to the nodes the search actually reaches.
 */
internal class RouteGrid(
    private val northBound: Int,
    private val westBound: Int,
    private val width: Int,
    height: Int,
    private val straightStates: Int,
) {
    private val scores =
        IntArray(width * height * Direction.entries.size * straightStates) { Int.MAX_VALUE }
    private val previous = IntArray(scores.size) { NO_PREVIOUS }

    fun score(node: RouteNode) = scores[index(node)]

    /** Stores [value] and [predecessor] when they improve [node]; returns whether they did. */
    fun setScore(node: RouteNode, value: Int, predecessor: RouteNode?): Boolean {
        val slot = index(node)
        if (value >= scores[slot]) return false
        scores[slot] = value
        previous[slot] = predecessor?.let(::index) ?: NO_PREVIOUS
        return true
    }

    fun predecessor(node: RouteNode): RouteNode? {
        val slot = previous[index(node)]
        if (slot == NO_PREVIOUS) return null

        val straightRemaining = slot % straightStates
        val headingAndTile = slot / straightStates
        val tile = headingAndTile / Direction.entries.size
        return RouteNode(
            Coordinate(tile % width + westBound, tile / width + northBound),
            heading = Direction.entries[headingAndTile % Direction.entries.size],
            straightRemaining = straightRemaining,
        )
    }

    /** The dense index of [node]: tile, then heading, then remaining straight run. */
    private fun index(node: RouteNode) =
        (((node.tile.y - northBound) * width + (node.tile.x - westBound)) * Direction.entries.size +
            node.heading.ordinal) * straightStates + node.straightRemaining

    private companion object {
        const val NO_PREVIOUS = -1
    }
}
