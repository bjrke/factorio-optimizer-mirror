package de.bjrke.factorio.optimizer.common.blueprint.planning

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironBacteriaSpoilingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.jellynut
import de.bjrke.factorio.optimizer.common.fixtures.optimizationResult
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.spoilage
import de.bjrke.factorio.optimizer.common.fixtures.testLogistics
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.SpoilingChest
import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

class SpoilingPlanTest : BaseGameCtxTest() {

    private val logistics =
        LogisticsCalculator(
            testLogistics.copy(
                itemStackSizes =
                    mapOf(
                        "jellynut" to 50,
                        "spoilage" to 200,
                        "iron-bacteria" to 50,
                        "iron-ore" to 50,
                    ),
            ),
        )

    private val longSpoiling =
        Recipe(
            name = "jellynut-spoiling",
            ingredients = mapOf(jellynut to 1.0),
            result = mapOf(spoilage to 1.0),
            time = 3600.0,
            categories = setOf(Category.SPOILING),
        )

    @Test
    fun chestCapacityAndInserterThroughputBoundTheSpeed() =
        assertAll(
            {
                assertEquals(
                    2400.0,
                    spoilingChestSpeed(longSpoiling, logistics, SpoilingChest.STEEL),
                    TOLERANCE,
                )
            },
            {
                assertEquals(
                    800.0,
                    spoilingChestSpeed(longSpoiling, logistics, SpoilingChest.WOODEN),
                    TOLERANCE,
                )
            },
            {
                assertEquals(
                    logistics.placingThroughput() * 60.0,
                    spoilingChestSpeed(
                        ironBacteriaSpoilingRecipe,
                        logistics,
                        SpoilingChest.STEEL,
                    ),
                    TOLERANCE,
                )
            },
        )

    @Test
    fun spoilingProductionIsResizedToTheChestRate() {
        val result = optimizationResult(production(longSpoiling, Factory.SPOILING, amount = 3600.0))

        val steel = result.withSpoilingChests(logistics, SpoilingChest.STEEL).targetProduction
        val wooden = result.withSpoilingChests(logistics, SpoilingChest.WOODEN).targetProduction

        assertAll(
            { assertEquals(2400.0, steel.speed, TOLERANCE) },
            { assertEquals(1.5, steel.amount, TOLERANCE) },
            { assertEquals(800.0, wooden.speed, TOLERANCE) },
            { assertEquals(4.5, wooden.amount, TOLERANCE) },
        )
    }
}
