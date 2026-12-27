package de.bjrke.factorio.optimizer.common.blueprint.placing.route

import de.bjrke.factorio.optimizer.common.blueprint.layout.IMPORT_FEED
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeEnd
import de.bjrke.factorio.optimizer.common.blueprint.placing.routing.BeltRouteRules
import de.bjrke.factorio.optimizer.common.blueprint.placing.routing.Sink
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayoutRouterTest : BaseGameCtxTest() {

    /**
     * A tile east of the router's west bound: it never steps west of [IMPORT_FEED], so the generic
     * coordinates of these tests start on that column instead of at zero.
     */
    private fun tile(x: Int, y: Int) = Coordinate(IMPORT_FEED + x, y)

    /**
     * The belt beside the goal faces the goal, not the direction it arrived from. A foreign belt
     * under the corner would catch a straight-on belt, but the corner turns west into the feed
     * before it leaves that side.
     */
    @Test
    fun theTileBesideTheGoalFacesTheGoalNotTheArrival() {
        val placer = testPlacer()
        placer.placeBelt(tile(3, 3), copperPlate, EAST)
        val sink = Sink(tile(1, 2), tile(2, 2), WEST)

        val route =
            LayoutRouter(placer)
                .findRoute(
                    tile(3, 0),
                    SOUTH,
                    sink.feed,
                    BeltRouteRules(placer).allowed(ironPlate, sink),
                )

        assertEquals(
            listOf(tile(3, 1), tile(3, 2), tile(2, 2)),
            route,
        )
    }

    /**
     * A corner belt also faces the tile it turns into, not the one the route arrived from. A
     * foreign belt below the corner must not read as a side-load, or the route jogs two extra tiles
     * around a turn it can take; the reported logistic-science layout had that jog before its
     * circuit feed.
     */
    @Test
    fun aCornerMayTurnOverAForeignBeltItDoesNotFeed() {
        val placer = testPlacer()
        placer.placeBelt(tile(5, 3), copperPlate, EAST)
        val sink = Sink(tile(2, 2), tile(3, 2), WEST)

        val route =
            LayoutRouter(placer)
                .findRoute(
                    tile(5, 0),
                    SOUTH,
                    sink.feed,
                    BeltRouteRules(placer).allowed(ironPlate, sink),
                )

        assertEquals(
            listOf(tile(5, 1), tile(5, 2), tile(4, 2), tile(3, 2)),
            route,
        )
    }

    /**
     * A buried entrance dives instead of feeding the tile it faces, so it must not keep a route off
     * that tile. In the reported utility-science layout the product belt crosses the low-density
     * lane's entrance column; treating the entrance as a side-load left the product row
     * unconnected. An underground *output* does surface and pour onto the next tile, so it stays a
     * side-load.
     */
    @Test
    fun aBuriedEntranceDoesNotBlockARouteOverItsRun() {
        val placer = testPlacer()
        placer.placeEnd(copperPlate, tile(3, 3), NORTH, Io.INPUT)
        val sink = Sink(tile(4, 2), tile(3, 2), EAST)

        val route =
            LayoutRouter(placer)
                .findRoute(
                    tile(1, 2),
                    EAST,
                    sink.feed,
                    BeltRouteRules(placer).allowed(ironPlate, sink),
                )

        assertEquals(listOf(tile(2, 2), tile(3, 2)), route)
    }

    /**
     * A reserved product row is a wall for surface routes, but a foreign route may still face it to
     * tunnel underneath; only the surface tile itself stays unavailable.
     */
    @Test
    fun aForeignRouteMayFaceAReservedProductRowToTunnelUnderIt() {
        val placer = testPlacer()
        placer.reserveRow(y = 3, fromX = tile(4, 3).x, material = copperPlate)
        val sink = Sink(target = tile(5, 1), feed = tile(5, 2), heading = NORTH)
        val rules = BeltRouteRules(placer)

        assertAll(
            {
                assertTrue(
                    rules.allowed(ironPlate, sink)(tile(5, 4), NORTH),
                    "the tile before the row may face it to tunnel under",
                )
            },
            {
                assertFalse(
                    rules.allowed(ironPlate, sink)(tile(5, 3), NORTH),
                    "the reserved row tile itself stays unavailable",
                )
            },
        )
    }

    /**
     * A bend is its own belt piece, so it costs more than a straight tile: a route pays one extra
     * tile rather than one extra bend. Together with the tunnel entry this keeps the reported
     * logistic-science gear belt out of the tunnels it would otherwise need.
     */
    @Test
    fun aBeltTurnCostsMoreThanAStraightTile() {
        val costs = LayoutRouter(testPlacer()).beltProfile.costs

        assertTrue(costs.turnCost > costs.surfaceCost)
    }

    /**
     * The compact search box reaches [ROUTE_MARGIN] tiles past everything placed. A route that only
     * exists beyond it is still found with the wide box, but it is reported: every layout test
     * asserts the failures are empty, so a layout that needs the room cannot pass quietly.
     */
    @Test
    fun aRoutePastTheCompactBoxIsFoundButReported() =
        assertTableOf(
            ROUTE_MARGIN to emptyList<LayoutIssue>(),
            ROUTE_MARGIN + 1 to
                listOf(
                    LayoutIssue(
                        "route ${tile(3, 0)} -> ${tile(3, ROUTE_MARGIN + 1)} needed the " +
                            "wide search box",
                        Area(tile(3, 0).x, 0, 1, ROUTE_MARGIN + 2),
                    ),
                ),
        ) { (reach, expected) ->
            val placer = testPlacer()
            // one belt sets the extent: the compact box ends ROUTE_MARGIN rows below it
            placer.placeBelt(tile(5, 0), ironPlate, EAST)
            val failures = mutableListOf<LayoutIssue>()
            val goal = tile(3, reach)

            val route =
                LayoutRouter(placer, failures)
                    .findRoute(
                        tile(3, 0),
                        SOUTH,
                        goal,
                        allowed = { _, _ -> true },
                    )

            assertNotNull(route, "the route lies inside the wide box, so it is still found")
            assertEquals(expected, failures)
        }

    /**
     * A start outside the search region is rejected instead of widening the grid around it. Such a
     * start means the caller handed over a tile the layout never placed, so returning a route would
     * hide the missing placement.
     */
    @Test
    fun aStartOutsideTheSearchRegionIsRejected() {
        val placer = testPlacer()
        placer.placeBelt(tile(5, 0), ironPlate, EAST)

        val route =
            LayoutRouter(placer)
                .findRoute(
                    tile(5, -1),
                    SOUTH,
                    tile(3, 2),
                    allowed = { _, _ -> true },
                )

        assertNull(route, "a start above row zero is outside the search region")
    }

    /**
     * Every caller owns a free start. A route from an occupied tile cannot place the tunnel
     * entrance the search picks there, so the router reports the start and refuses the route
     * instead of leaving an unpaired far end.
     */
    @Test
    fun anOccupiedStartIsRejectedAndReported() {
        val placer = testPlacer()
        placer.placeBelt(tile(5, 0), ironPlate, EAST)
        val failures = mutableListOf<LayoutIssue>()

        val route =
            LayoutRouter(placer, failures)
                .findRoute(
                    tile(5, 0),
                    EAST,
                    tile(8, 0),
                    allowed = { _, _ -> true },
                )

        assertNull(route, "a route may not start on an occupied tile")
        assertEquals(
            listOf("route from ${tile(5, 0)} (start not free)"),
            failures.map { it.message },
        )
    }

    /**
     * The search region's north bound floors at row zero: a route that only exists above the top
     * row is not found, so no blueprint tile ever carries a negative y. Without the floor the
     * compact box would reach [ROUTE_MARGIN] rows past the extent, which starts at zero here.
     */
    @Test
    fun aRouteNeverRunsNorthOfRowZero() {
        val placer = testPlacer()
        // the extent belt sits east of the start, which the router now rejects when occupied
        placer.placeBelt(tile(6, 0), ironPlate, EAST)
        val goal = tile(2, 0)

        // the only tiles this route may use are the goal and the rows above the top
        val route =
            LayoutRouter(placer)
                .findRoute(
                    tile(5, 0),
                    NORTH,
                    goal,
                    allowed = { candidate, _ -> candidate == goal || candidate.y < 0 },
                )

        assertNull(route, "a route above row zero is outside the search region")
    }

    /**
     * A free belt start may dive when the tile straight ahead is blocked; a belt only tunnels over
     * an obstacle, so a free tile ahead still surfaces. A splitter branch relies on this: its exit
     * is free, but the tile in front can be a wall.
     */
    @Test
    fun aBeltMayStartWithATunnelWhenTheTileAheadIsBlocked() {
        val placer = testPlacer()
        placer.placeBelt(tile(10, 3), ironPlate, EAST)
        placer.placeBelt(tile(20, 20), ironPlate, EAST)
        // the wall at 11 forces the eastward step to go underground
        val allowed: (Coordinate, Direction) -> Boolean = { candidate, _ ->
            candidate.y == 0 &&
                candidate.x in tile(10, 0).x..tile(13, 0).x &&
                candidate != tile(11, 0)
        }

        val route =
            LayoutRouter(placer)
                .findRoute(
                    tile(10, 0),
                    EAST,
                    tile(13, 0),
                    allowed,
                )

        assertEquals(listOf(tile(12, 0), tile(13, 0)), route)
    }

    /**
     * A route may not reverse back onto the tile it just surfaced on. In the reported
     * utility-science layout that backtrack made a tunnel exit and the next entrance share a tile,
     * so the first run lost its exit and the layout became unpaired.
     */
    @Test
    fun aPipeRouteDoesNotDoubleBackOntoItsLanding() {
        val placer = testPlacer()
        val router = LayoutRouter(placer)
        // an empty board has no extent, so the route region would be empty; these tiles only set it
        placer.placeBelt(tile(10, 3), ironPlate, EAST)
        placer.placeBelt(tile(20, 20), ironPlate, EAST)
        val allowed: (Coordinate, Direction) -> Boolean = { candidate, _ ->
            (candidate.y == 0 && candidate.x in tile(2, 0).x..tile(7, 0).x) ||
                candidate == tile(10, 0) ||
                candidate == tile(7, 1)
        }

        val route =
            router.route(
                RouteRequest(
                    from = tile(10, 0),
                    heading = WEST,
                    to = tile(7, 1),
                    allowed = allowed,
                    profile = router.pipeProfile,
                ),
            )

        assertNull(route)
    }

    /**
     * A pipe has no facing, so its start may step against the heading the caller passes: the start
     * tile is already an entity the caller owns, and no tile lies behind it to be left as a dead
     * end.
     */
    @Test
    fun aPipeMayLeaveItsStartAgainstItsHeading() {
        val placer = testPlacer()
        // an empty board has no extent, so the route region would be empty; these tiles only set it
        placer.placeBelt(tile(10, 3), ironPlate, EAST)
        placer.placeBelt(tile(20, 20), ironPlate, EAST)
        val router = LayoutRouter(placer)
        val allowed: (Coordinate, Direction) -> Boolean = { candidate, _ ->
            candidate.y == 0 && candidate.x in tile(7, 0).x..tile(10, 0).x
        }

        val route =
            router.route(
                RouteRequest(
                    from = tile(10, 0),
                    heading = EAST,
                    to = tile(7, 0),
                    allowed = allowed,
                    profile = router.pipeProfile,
                ),
            )

        assertEquals(listOf(tile(9, 0), tile(8, 0), tile(7, 0)), route)
    }

    /**
     * A pipe route does not step back into the tile it came from after its first step. The turn
     * tile would be left as a dead end, and a dive placed on the step back would point its mouth at
     * that dead end and cut the run behind it off.
     */
    @Test
    fun aPipeDoesNotTurnBackAfterItsFirstStep() {
        val placer = testPlacer()
        placer.placeBelt(tile(10, 3), ironPlate, EAST)
        placer.placeBelt(tile(20, 20), ironPlate, EAST)
        val router = LayoutRouter(placer)
        // row 0 runs east to 12 and resumes at the goal; the wall at 9 leaves no surface crossing
        val allowed: (Coordinate, Direction) -> Boolean = { candidate, _ ->
            (candidate.y == 0 && candidate.x in tile(10, 0).x..tile(12, 0).x) ||
                candidate == tile(8, 0) ||
                candidate == tile(7, 0)
        }

        val route =
            router.route(
                RouteRequest(
                    from = tile(10, 0),
                    heading = EAST,
                    to = tile(7, 0),
                    allowed = allowed,
                    profile = router.pipeProfile,
                ),
            )

        assertNull(route, "turning back at 12 would leave it a dead end")
    }
}
