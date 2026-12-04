package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironOreMiningRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateSmeltingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.sulfur
import de.bjrke.factorio.optimizer.common.fixtures.sulfurRecipe
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.fixtures.waterPumpingRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.ParsedRecipe
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * A material a map-extraction recipe supplies is taken from the map: an exclusion must not import
 * it, and it must not use an intermediate slot.
 */
class OptimizerExtractionTest : BaseGameCtxTest() {

    private val nauvisFactories =
        setOf(
            Factory.ELECTRIC_MINING_DRILL,
            Factory.ELECTRIC_FURNACE,
            Factory.ASSEMBLING_MACHINE_3,
            Factory.NO_FACTORY,
        )

    @Test
    fun anExcludedMinedMaterialIsStillExtracted() {
        val result =
            Optimizer(
                ParsedRecipe(
                    emptyList(),
                    listOf(ironOreMiningRecipe, ironPlateSmeltingRecipe, ironGearWheelRecipe),
                    gameCtx = gameCtx,
                ),
                nauvisFactories,
                excludedMaterials = setOf(ironOre),
            )[gear]

        assertAll(
            { assertEquals(Factory.ELECTRIC_MINING_DRILL, result.production(ironOre).factory) },
            {
                assertEquals(
                    emptyList(),
                    result.factories.values.filter { Category.IMPORT in it.recipe.categories },
                )
            },
        )
    }

    @Test
    fun anExcludedPumpedFluidIsStillPumped() {
        val result =
            Optimizer(
                ParsedRecipe(
                    emptyList(),
                    listOf(sulfurRecipe, waterPumpingRecipe),
                    gameCtx = gameCtx,
                ),
                setOf(Factory.CHEMICAL_PLANT, Factory.OFFSHORE_PUMP, Factory.NO_FACTORY),
                excludedMaterials = setOf(water),
            )[sulfur]

        assertAll(
            { assertEquals(Factory.OFFSHORE_PUMP, result.production(water).factory) },
            {
                assertEquals(
                    emptyList(),
                    result.factories.values
                        .filter { Category.IMPORT in it.recipe.categories }
                        .filter { it.material == water },
                )
            },
        )
    }

    @Test
    fun extractedMaterialsDoNotCountTowardTheIntermediateLimit() {
        val result =
            Optimizer(
                ParsedRecipe(
                    emptyList(),
                    listOf(ironOreMiningRecipe, ironPlateSmeltingRecipe, ironGearWheelRecipe),
                    gameCtx = gameCtx,
                ),
                nauvisFactories,
                maxIntermediates = 1,
            )[gear]

        assertAll(
            // the one slot keeps the plate smelter; the ore is extracted and never counted
            { assertEquals(Factory.ELECTRIC_MINING_DRILL, result.production(ironOre).factory) },
            {
                assertContains(
                    result.factories.values.map { it.recipe.name },
                    ironPlateSmeltingRecipe.name,
                )
            },
        )
    }
}
