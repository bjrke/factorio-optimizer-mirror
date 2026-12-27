package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.game.prototype.SpoilingChest
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals

class BeltEndTest {

    @Test
    fun fluidMarkersAreOneTileForACheatAndThreeOtherwise() =
        assertTableOf(
            BeltEnd.CONSTANT_COMBINATOR to 3,
            BeltEnd.INFINITY_CHEST to 1,
            BeltEnd.BUFFER_CHEST to 3,
            BeltEnd.STORAGE_CHEST to 3,
            BeltEnd.WOODEN_CHEST to 3,
            BeltEnd.STEEL_CHEST to 3,
        ) { (beltEnd, width) ->
            assertEquals(width, beltEnd.fluidMarkerWidth)
        }

    @Test
    fun onlyWoodenSelectionUsesWoodenSpoilingChests() =
        assertTableOf(
            BeltEnd.CONSTANT_COMBINATOR to SpoilingChest.STEEL,
            BeltEnd.INFINITY_CHEST to SpoilingChest.STEEL,
            BeltEnd.BUFFER_CHEST to SpoilingChest.STEEL,
            BeltEnd.STORAGE_CHEST to SpoilingChest.STEEL,
            BeltEnd.WOODEN_CHEST to SpoilingChest.WOODEN,
            BeltEnd.STEEL_CHEST to SpoilingChest.STEEL,
        ) { (beltEnd, chest) ->
            assertEquals(chest, beltEnd.spoilingChest)
        }
}
