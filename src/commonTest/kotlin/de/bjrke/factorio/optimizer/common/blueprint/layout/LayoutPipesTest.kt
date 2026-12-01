package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.neighbors
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.crudeOil
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.test.assertTable
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LayoutPipesTest : BaseGameCtxTest() {

    @Test
    fun aPipeOfAnotherFluidOnAnySideBlocksTheTile() =
        assertTable(Coordinate(5, 5).neighbors) { neighbor ->
            val placer = testPlacer()
            placer.placePipe(neighbor, crudeOil)
            assertFalse(placer.canPlacePipes(Coordinate(5, 5), water))
        }

    @Test
    fun aPipeOfTheSameFluidBesideTheTileStillFits() =
        assertTable(Coordinate(5, 5).neighbors) { neighbor ->
            val placer = testPlacer()
            placer.placePipe(neighbor, water)
            assertTrue(placer.canPlacePipes(Coordinate(5, 5), water))
        }

    @Test
    fun aForeignFluidOnlyDiagonallyDoesNotTouch() {
        val placer = testPlacer()
        placer.placePipe(Coordinate(6, 6), crudeOil)
        assertFalse(placer.touchesForeign(Coordinate(5, 5), water))
        assertTrue(placer.canPlacePipes(Coordinate(5, 5), water))
    }

    @Test
    fun aTakenTileNeverTakesAPipe() {
        val placer = testPlacer()
        placer.placePipe(Coordinate(5, 5), water)
        assertFalse(placer.canPlacePipes(Coordinate(5, 5), water))
    }

    @Test
    fun aReservationForAnotherFluidIsNotATouchingPipe() {
        val placer = testPlacer()
        placer.reserve(Coordinate(4, 5), crudeOil)
        assertFalse(placer.touchesForeign(Coordinate(5, 5), water))
        assertTrue(placer.canPlacePipes(Coordinate(5, 5), water))
    }
}
