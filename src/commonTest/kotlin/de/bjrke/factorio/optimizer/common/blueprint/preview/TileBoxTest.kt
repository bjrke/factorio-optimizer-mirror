package de.bjrke.factorio.optimizer.common.blueprint.preview

import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals

class TileBoxTest {

    private fun placement(
        x: Double,
        y: Double,
        w: Double,
        h: Double,
        rotation: Int = 0,
        shadow: SpriteRef? = null,
    ) =
        SpritePlacement(
            SpriteEntry(SpriteRef("picture.png", x, y, w, h), shadow),
            rotation,
        )

    private val unitArea = Area(0, 0, 1, 1)

    @Test
    fun aBoxReachesPastTheFootprintWhereTheArtDoes() {
        val bounds = placement(x = -1.5, y = -2.0, w = 4.0, h = 5.0).bounds(Area(2, 3, 3, 3))

        assertEquals(TileBox(2.0, 2.5, 6.0, 7.5), bounds)
        assertEquals(TileBox(2.0, 2.0, 6.0, 8.0), bounds.wholeTiles())
    }

    @Test
    fun aTurnedPictureTurnsItsBox() =
        assertTableOf(
            0 to TileBox(0.0, 0.0, 2.0, 1.0),
            90 to TileBox(0.0, 0.0, 1.0, 2.0),
            180 to TileBox(-1.0, 0.0, 1.0, 1.0),
            270 to TileBox(0.0, -1.0, 1.0, 1.0),
        ) { (rotation, expected) ->
            assertEquals(expected, placement(-0.5, -0.5, 2.0, 1.0, rotation).bounds(unitArea))
        }

    @Test
    fun aShadowWidensTheBoxWithoutBeingTurned() {
        val bounds =
            placement(
                    x = -0.5,
                    y = -0.5,
                    w = 1.0,
                    h = 1.0,
                    shadow = SpriteRef("shadow.png", 0.0, 0.5, 2.0, 1.0),
                )
                .bounds(unitArea)

        assertEquals(TileBox(0.0, 0.0, 2.5, 2.0), bounds)
    }

    @Test
    fun wholeTilesRoundOutwardEvenWhenTheEdgesAreInsideATile() {
        assertEquals(TileBox(-1.0, 1.0, 3.0, 3.0), TileBox(-0.25, 1.5, 2.75, 3.0).wholeTiles())
    }
}
