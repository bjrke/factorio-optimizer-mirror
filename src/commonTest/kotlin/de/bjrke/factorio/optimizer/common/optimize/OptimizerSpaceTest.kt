package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.biterEgg
import de.bjrke.factorio.optimizer.common.fixtures.carbonicAsteroidChunk
import de.bjrke.factorio.optimizer.common.fixtures.crudeOil
import de.bjrke.factorio.optimizer.common.fixtures.fluoroketoneHot
import de.bjrke.factorio.optimizer.common.fixtures.metallicAsteroidChunk
import de.bjrke.factorio.optimizer.common.fixtures.oxideAsteroidChunk
import de.bjrke.factorio.optimizer.common.fixtures.producers
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.promethiumAsteroidChunk
import de.bjrke.factorio.optimizer.common.fixtures.quantumProcessor
import de.bjrke.factorio.optimizer.common.fixtures.rocketPart
import de.bjrke.factorio.optimizer.common.fixtures.solarPanel
import de.bjrke.factorio.optimizer.common.fixtures.spaceScience
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import de.bjrke.test.assertTable
import kotlin.test.Test
import kotlin.test.assertEquals

class OptimizerSpaceTest : BaseGameCtxTest() {

    private val asteroidChunks =
        listOf(
            metallicAsteroidChunk,
            carbonicAsteroidChunk,
            oxideAsteroidChunk,
            promethiumAsteroidChunk,
        )

    @Test
    fun spaceAgeSpaceScienceIsAssembledInSpace() {
        val optimizer =
            Optimizer(
                forSurface(Surface.SPACE),
                FactoryConfig(spaceAge = true).defaults,
            )

        // space science is a plain crafting recipe, so it uses the assembling machine
        assertEquals(
            Factory.ASSEMBLING_MACHINE_3,
            optimizer[spaceScience].production(spaceScience).factory,
        )
    }

    @Test
    fun rocketPartsAreImportedOnSpacePlatforms() {
        // the silo needs pressure, so a platform cannot run the launch cycle it would host
        val optimizer =
            Optimizer(
                forSurface(Surface.SPACE),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertEquals(Factory.NO_FACTORY, optimizer[rocketPart].production(rocketPart).factory)
    }

    @Test
    fun spaceAgeQuantumProcessorIsAssembledInSpace() {
        // quantum-processor lives in the Aquilo subgroup, but its low-pressure condition also holds
        // on space platforms; the fluoroketone it needs is imported (barrels) there
        val optimizer =
            Optimizer(
                forSurface(Surface.SPACE),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertEquals(
            Factory.ELECTROMAGNETIC_PLANT,
            optimizer[quantumProcessor].production(quantumProcessor).factory,
        )
    }

    @Test
    fun quantumProcessorHotFluoroketoneDoesNotReceiveProductivity() {
        val result =
            Optimizer(forSurface(Surface.AQUILO), FactoryConfig(spaceAge = true).defaults)[
                quantumProcessor,
            ]
        val production = result.targetProduction

        assertAll(
            { assertEquals(Factory.ELECTROMAGNETIC_PLANT, production.factory) },
            { assertEquals(0.1, production.outputPerMachine(quantumProcessor), TOLERANCE) },
            { assertEquals(1.0 / 3.0, production.outputPerMachine(fluoroketoneHot), TOLERANCE) },
        )
    }

    /** A fluid no recipe makes on the surface comes back out of an imported barrel. */
    @Test
    fun crudeOilArrivesInBarrelsOnSpacePlatforms() {
        val result =
            Optimizer(
                forSurface(Surface.SPACE),
                FactoryConfig(spaceAge = true).defaults,
            )[crudeOil]
        val barrel = Material("crude-oil-barrel")

        assertAll(
            { assertEquals("empty-crude-oil-barrel", result.production(crudeOil).recipe.name) },
            { assertEquals(Category.IMPORT, result.production(barrel).recipe.categories.single()) },
            {
                assertEquals(
                    emptyList(),
                    result.producers(crudeOil).filter { it.factory == Factory.NO_FACTORY },
                    "the fluid itself must not be imported",
                )
            },
        )
    }

    @Test
    fun biterEggsAreImportedInSpace() {
        // the captive biter spawner can only be built on Nauvis, so the biter eggs needed for
        // promethium science must be imported on space platforms
        val optimizer = Optimizer(forSurface(Surface.SPACE))

        assertEquals(Factory.NO_FACTORY, optimizer[biterEgg].production(biterEgg).factory)
    }

    @Test
    fun spaceAsteroidChunksComeFromCollectors() {
        val optimizer =
            Optimizer(
                forSurface(Surface.SPACE),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertTable(asteroidChunks) { chunk ->
            assertEquals(
                Factory.ASTEROID_COLLECTOR,
                optimizer[chunk].production(chunk).factory,
            )
        }
    }

    @Test
    fun spaceAsteroidChunksUseCollectionRecipe() {
        val optimizer =
            Optimizer(
                forSurface(Surface.SPACE),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertTable(asteroidChunks) { chunk ->
            assertEquals(
                "asteroid-collection",
                optimizer[chunk].production(chunk).recipe.name,
            )
        }
    }

    @Test
    fun spaceScienceNeedsOnlyOneAsteroidCollector() {
        // iron, carbon and ice all come from different chunks of the same collector, so the
        // collector must appear once instead of once per chunk
        val optimizer =
            Optimizer(
                forSurface(Surface.SPACE),
                FactoryConfig(spaceAge = true).defaults,
            )

        val result = optimizer[spaceScience]

        assertEquals(1, result.factories.values.count { it.recipe.name == "asteroid-collection" })
    }

    @Test
    fun byproductCrusherRunsOnceForIronAndCopper() {
        // advanced metallic crushing yields both iron and copper ore; it must run once, sized for
        // whichever output is needed most, not once per ore
        val optimizer =
            Optimizer(
                forSurface(Surface.SPACE),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertEquals(
            1,
            optimizer[solarPanel].factories.values.count {
                it.recipe.name == "advanced-metallic-asteroid-crushing"
            },
        )
    }
}
