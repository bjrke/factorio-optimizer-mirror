package de.bjrke.factorio.optimizer.js

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * The optimizer memo key covers every configuration input but the target, so configurations that
 * differ never share a cached optimizer, whose materials are reference-equal per game registry.
 */
class OptimizerCacheKeyTest : GameCtxTestMixin by BaseGameCtxTest() {
    private val factories = setOf(Factory.ASSEMBLING_MACHINE_3, Factory.ELECTRIC_FURNACE)

    private val baseKey = optimizerCacheKey(true, Surface.NAUVIS, factories, 10, emptySet())

    @Test
    fun equalConfigurationsShareTheKey() {
        assertAll(
            {
                assertEquals(
                    baseKey,
                    optimizerCacheKey(true, Surface.NAUVIS, factories, 10, emptySet()),
                )
            },
            {
                assertEquals(
                    baseKey,
                    optimizerCacheKey(
                        true,
                        Surface.NAUVIS,
                        setOf(Factory.ELECTRIC_FURNACE, Factory.ASSEMBLING_MACHINE_3),
                        10,
                        emptySet(),
                    ),
                )
            },
            {
                assertEquals(
                    optimizerCacheKey(
                        true,
                        Surface.NAUVIS,
                        factories,
                        10,
                        setOf(ironOre, copperPlate),
                    ),
                    optimizerCacheKey(
                        true,
                        Surface.NAUVIS,
                        factories,
                        10,
                        setOf(copperPlate, ironOre),
                    ),
                )
            },
        )
    }

    @Test
    fun configurationsThatDifferInOneInputNeverShareTheKey() {
        // the game version leads the list: an absent selection (Space Age on) and an empty one
        // (base game) used to collapse into one raw-string key
        assertTableOf(
            optimizerCacheKey(false, Surface.NAUVIS, factories, 10, emptySet()),
            optimizerCacheKey(true, Surface.VULCANUS, factories, 10, emptySet()),
            optimizerCacheKey(true, Surface.NAUVIS, factories + Factory.BOILER, 10, emptySet()),
            optimizerCacheKey(true, Surface.NAUVIS, factories, 11, emptySet()),
            optimizerCacheKey(true, Surface.NAUVIS, factories, 10, setOf(ironOre)),
        ) { key ->
            assertNotEquals(baseKey, key)
        }
    }
}
