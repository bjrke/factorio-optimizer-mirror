package de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing

import de.bjrke.factorio.optimizer.common.blueprint.layout.IMPORT_FEED
import de.bjrke.factorio.optimizer.common.blueprint.layout.canPlacePipes
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placePipe
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FluidRoutingTest : BaseGameCtxTest() {

    private fun tile(x: Int, y: Int) = Coordinate(IMPORT_FEED + x, y)

    @Test
    fun aReservationBlocksRoutingEvenWhenAPipeWouldFit() {
        val placer = testPlacer()
        val coordinate = tile(1, 1)
        placer.reserve(coordinate, water)

        assertAll(
            { assertTrue(placer.canPlacePipes(coordinate, water)) },
            { assertFalse(placer.pipeAllowed(coordinate, water)) },
        )
    }

    @Test
    fun outletStartDirectionsKeepOnlyTheFreeDirectSides() {
        val placer = testPlacer()
        val outlet = tile(5, 5)
        placer.placePipe(outlet + EAST.step, water)
        placer.placePipe(outlet + NORTH.step, water)

        assertAll(
            {
                assertEquals(
                    listOf(EAST, NORTH, SOUTH),
                    testPlacer().outletStartDirections(outlet, water),
                )
            },
            { assertEquals(listOf(SOUTH), placer.outletStartDirections(outlet, water)) },
        )
    }

    @Test
    fun routeFromTriesTheNextStartAndPrependsTheOutlet() {
        val placer = testPlacer()
        placer.placeBelt(tile(20, 0), ironPlate, EAST)
        placer.placeBelt(tile(20, 20), ironPlate, EAST)
        val outlet = tile(5, 5)
        val target = tile(5, 8)
        placer.placePipe(outlet + EAST.step, water)

        val path =
            placer.routeFrom(
                LayoutRouter(placer),
                outlet,
                listOf(EAST, SOUTH),
                target,
                water,
            )

        assertNotNull(path)
        assertAll(
            { assertEquals(outlet, path.first()) },
            { assertEquals(outlet + SOUTH.step, path[1]) },
            { assertEquals(target, path.last()) },
        )
    }
}
