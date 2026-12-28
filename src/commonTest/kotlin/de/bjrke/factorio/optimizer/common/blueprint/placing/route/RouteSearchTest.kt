package de.bjrke.factorio.optimizer.common.blueprint.placing.route

import de.bjrke.factorio.optimizer.common.blueprint.layout.IMPORT_FEED
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RouteSearchTest : BaseGameCtxTest() {

    private fun tile(x: Int, y: Int) = Coordinate(IMPORT_FEED + x, y)

    private fun extentPlacer() =
        testPlacer().also {
            it.placeBelt(tile(20, 0), ironPlate, EAST)
            it.placeBelt(tile(20, 20), ironPlate, EAST)
        }

    private fun request(
        from: Coordinate,
        to: Coordinate,
        profile: RouteProfile,
        allowed: (Coordinate, Direction) -> Boolean = { _, _ -> true },
    ) = RouteRequest(from, EAST, to, allowed, profile)

    @Test
    fun theExpansionCapCountsBothTheStartAndGoalPops() {
        val profile =
            RouteProfile(
                RouteCosts(
                    surfaceCost = 1,
                    turnCost = 0,
                    undergroundCostPerTile = 1,
                    tunnelEntryCost = 1,
                ),
                TunnelRules(maxRunTiles = 0, usesPipes = false, tunnelOnlyWhenBlocked = true),
            )
        fun search(maxExpansions: Int) =
            RouteSearch(
                    extentPlacer(),
                    request(tile(0, 5), tile(1, 5), profile),
                    maxExpansions = maxExpansions,
                )
                .find()

        assertAll(
            { assertNull(search(1), "only the start can be popped") },
            { assertEquals(listOf(tile(1, 5)), search(2)) },
        )
    }

    @Test
    fun aGoalOutsideTheSearchRegionIsRejected() {
        val profile =
            RouteProfile(
                RouteCosts(
                    surfaceCost = 1,
                    turnCost = 0,
                    undergroundCostPerTile = 1,
                    tunnelEntryCost = 1,
                ),
                TunnelRules(maxRunTiles = 0, usesPipes = false, tunnelOnlyWhenBlocked = true),
            )

        val route =
            RouteSearch(
                    extentPlacer(),
                    request(tile(0, 5), tile(0, -1), profile),
                )
                .find()

        assertNull(route)
    }

    @Test
    fun reservedNeighborsCanMakeADetourCheaper() {
        val reserved = tile(1, 6)
        assertTableOf(
            0 to listOf(tile(1, 5), tile(2, 5)),
            100 to listOf(tile(0, 4), tile(1, 4), tile(2, 4), tile(2, 5)),
        ) { (keepClearCost, expected) ->
            val placer = extentPlacer()
            placer.reserve(reserved, ironPlate)
            val profile =
                RouteProfile(
                    RouteCosts(
                        surfaceCost = 1,
                        turnCost = 0,
                        undergroundCostPerTile = 1,
                        tunnelEntryCost = 1,
                        detourCost = 0,
                        keepClearCost = keepClearCost,
                    ),
                    TunnelRules(maxRunTiles = 0, usesPipes = false, tunnelOnlyWhenBlocked = true),
                )

            val route =
                RouteSearch(
                        placer,
                        request(
                            tile(0, 5),
                            tile(2, 5),
                            profile,
                            allowed = { candidate, _ -> candidate != reserved },
                        ),
                    )
                    .find()

            assertEquals(expected, route)
        }
    }

    @Test
    fun aTunnelLandingMustFinishItsStraightRunBeforeTurning() {
        val goal = tile(3, 6)
        assertTableOf(
            0 to listOf(tile(3, 5), goal),
            2 to listOf(tile(1, 5), tile(2, 5), tile(3, 5), goal),
        ) { (landingTiles, expected) ->
            val profile =
                RouteProfile(
                    RouteCosts(
                        surfaceCost = 10,
                        turnCost = 0,
                        undergroundCostPerTile = 1,
                        tunnelEntryCost = 1,
                        detourCost = 0,
                    ),
                    TunnelRules(
                        maxRunTiles = 3,
                        usesPipes = true,
                        tunnelOnlyWhenBlocked = false,
                        minLandingStraightTiles = landingTiles,
                    ),
                )

            val route =
                RouteSearch(
                        extentPlacer(),
                        request(
                            tile(0, 5),
                            goal,
                            profile,
                            allowed = { candidate, _ -> candidate.y == 5 || candidate == goal },
                        ),
                    )
                    .find()

            assertEquals(expected, route)
        }
    }
}
