package de.bjrke.factorio.optimizer.common.blueprint.placing.route

import de.bjrke.factorio.optimizer.common.blueprint.layout.IMPORT_FEED
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class RouteGridTest {

    private val grid =
        RouteGrid(
            northBound = 0,
            westBound = IMPORT_FEED,
            width = 4,
            height = 2,
            straightStates = 3,
        )

    private fun node(
        x: Int = IMPORT_FEED,
        y: Int = 0,
        heading: Direction = NORTH,
        straightRemaining: Int = 0,
    ) = RouteNode(Coordinate(x, y), heading, straightRemaining)

    @Test
    fun nodesDifferingOnlyInStraightKeepSeparateScores() {
        val first = node(straightRemaining = 0)
        val second = node(straightRemaining = 1)
        grid.setScore(first, 4, predecessor = null)
        grid.setScore(second, 5, predecessor = null)

        assertAll(
            { assertNotEquals(first, second) },
            { assertEquals(4, grid.score(first)) },
            { assertEquals(5, grid.score(second)) },
        )
    }

    @Test
    fun nodesDifferingOnlyInHeadingKeepSeparateScores() {
        val north = node(heading = NORTH)
        val east = node(heading = EAST)
        grid.setScore(north, 4, predecessor = null)
        grid.setScore(east, 5, predecessor = null)

        assertAll(
            { assertNotEquals(north, east) },
            { assertEquals(4, grid.score(north)) },
            { assertEquals(5, grid.score(east)) },
        )
    }

    @Test
    fun nodesFromDifferentRowsAndColumnsDoNotCollide() {
        val first = node(y = 1)
        val second = node(x = IMPORT_FEED + 1)
        grid.setScore(first, 4, predecessor = null)
        grid.setScore(second, 5, predecessor = null)

        assertAll(
            { assertEquals(4, grid.score(first)) },
            { assertEquals(5, grid.score(second)) },
        )
    }

    @Test
    fun predecessorRoundTripsEveryNodeField() {
        val previous = node(x = IMPORT_FEED + 1, y = 1, heading = EAST, straightRemaining = 2)
        val next = node(x = IMPORT_FEED + 3, y = 0, heading = EAST, straightRemaining = 1)
        grid.setScore(previous, 4, predecessor = null)
        grid.setScore(next, 5, previous)

        assertEquals(previous, grid.predecessor(next))
    }
}
