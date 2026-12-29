package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.assemblingMachine1
import de.bjrke.factorio.optimizer.common.fixtures.biterEgg
import de.bjrke.factorio.optimizer.common.fixtures.carbon
import de.bjrke.factorio.optimizer.common.fixtures.coal
import de.bjrke.factorio.optimizer.common.fixtures.copperBacteria
import de.bjrke.factorio.optimizer.common.fixtures.copperOre
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.ironBacteria
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.jelly
import de.bjrke.factorio.optimizer.common.fixtures.jellynut
import de.bjrke.factorio.optimizer.common.fixtures.jellynutSeed
import de.bjrke.factorio.optimizer.common.fixtures.lowDensityStructure
import de.bjrke.factorio.optimizer.common.fixtures.lubricant
import de.bjrke.factorio.optimizer.common.fixtures.metallicAsteroidChunk
import de.bjrke.factorio.optimizer.common.fixtures.nutrients
import de.bjrke.factorio.optimizer.common.fixtures.plasticBar
import de.bjrke.factorio.optimizer.common.fixtures.processingUnit
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.rawFish
import de.bjrke.factorio.optimizer.common.fixtures.rocketFuel
import de.bjrke.factorio.optimizer.common.fixtures.rocketPart
import de.bjrke.factorio.optimizer.common.fixtures.scrap
import de.bjrke.factorio.optimizer.common.fixtures.solidFuel
import de.bjrke.factorio.optimizer.common.fixtures.spaceScience
import de.bjrke.factorio.optimizer.common.fixtures.spoilage
import de.bjrke.factorio.optimizer.common.fixtures.steam
import de.bjrke.factorio.optimizer.common.fixtures.sulfur
import de.bjrke.factorio.optimizer.common.fixtures.uranium235
import de.bjrke.factorio.optimizer.common.fixtures.wood
import de.bjrke.factorio.optimizer.common.fixtures.yumako
import de.bjrke.factorio.optimizer.common.fixtures.yumakoMash
import de.bjrke.factorio.optimizer.common.fixtures.yumakoSeed
import de.bjrke.factorio.optimizer.common.game.production.ALL_SCIENCE_PACKS
import de.bjrke.factorio.optimizer.common.game.production.STEAM_BOILING
import de.bjrke.factorio.optimizer.common.game.production.STEAM_HEATING
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.MAX_INTERMEDIATE_LIMIT
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTable
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OptimizerSurfaceTest : BaseGameCtxTest() {

    private val oreSpoilingBacteria = mapOf(ironOre to ironBacteria, copperOre to copperBacteria)

    private val harvestedFruits = listOf(yumako, jellynut)

    @Test
    fun glebaIronAndCopperOreSpoilFromBacteria() {
        // Gleba has no ore patches, but iron/copper bacteria spoil into their ore, so the ore must
        // resolve to the spoiling machine instead of a free source (box).
        val optimizer = Optimizer(forSurface(Surface.GLEBA))

        assertTable(oreSpoilingBacteria.keys) { ore ->
            assertEquals(Factory.SPOILING, optimizer[ore].production(ore).factory)
        }
    }

    @Test
    fun glebaIronAndCopperOreUseBacteriaSpoilingRecipe() {
        val optimizer = Optimizer(forSurface(Surface.GLEBA))

        assertTable(oreSpoilingBacteria.entries) { (ore, bacteria) ->
            assertEquals("${bacteria.name}-spoiling", optimizer[ore].production(ore).recipe.name)
        }
    }

    @Test
    fun nauvisOreStillComesFromMiningDrill() {
        // the spoiling recipe must not shadow mining where ore patches exist
        val optimizer = Optimizer(forSurface(Surface.NAUVIS))

        val production = optimizer[ironOre].production(ironOre)
        assertAll(
            { assertEquals(Factory.BIG_MINING_DRILL, production.factory) },
            { assertEquals("iron-ore", production.recipe.name) },
        )
    }

    @Test
    fun fulgoraIronOreComesFromRecyclingNotBacteria() {
        // Fulgora has no ore patches and no bacteria: iron ore is recovered by recycling concrete,
        // which is one of the scrap-recycling outputs
        val optimizer = Optimizer(forSurface(Surface.FULGORA))

        val result = optimizer[ironOre]
        val production = result.production(ironOre)
        assertAll(
            { assertEquals(Factory.RECYCLER, production.factory) },
            { assertEquals("concrete-recycling", production.recipe.name) },
            {
                assertEquals(
                    emptyList(),
                    result.factories.values.filter {
                        it.factory == Factory.SPOILING || it.factory == Factory.NO_FACTORY
                    },
                )
            },
        )
    }

    @Test
    fun fulgoraCopperOreIsImported() {
        // nothing on Fulgora recycles into copper ore, so it is imported instead of being spoiled
        // from imported bacteria
        val optimizer = Optimizer(forSurface(Surface.FULGORA))
        val production = optimizer[copperOre].production(copperOre)
        assertAll(
            { assertEquals(Factory.NO_FACTORY, production.factory) },
            { assertEquals("copper-ore", production.recipe.name) },
        )
    }

    @Test
    fun fulgoraScienceNeverSpoilsBacteria() {
        val optimizer = Optimizer(forSurface(Surface.FULGORA))

        val result = optimizer[Material(ALL_SCIENCE_PACKS)]
        assertAll(
            {
                assertEquals(
                    emptyList(),
                    result.factories.values.filter { it.factory == Factory.SPOILING },
                )
            },
            {
                assertEquals(
                    emptyList(),
                    result.factories.values.filter { it.recipe.name.endsWith("-spoiling") },
                )
            },
        )
    }

    @Test
    fun fulgoraScrapRecyclingConsumesWhatTheDrillProduces() {
        // Regression: the recycler's display used the curated Factory speed (1.0) instead of the
        // dump's crafting speed (0.5), so its scrap input showed twice the drill's scrap output.
        val optimizer =
            Optimizer(
                forSurface(Surface.FULGORA),
                maxIntermediates = MAX_INTERMEDIATE_LIMIT,
            )

        val result = optimizer[Material(ALL_SCIENCE_PACKS)]
        val drill = result.factories.values.single { it.recipe.name == "scrap" }
        val recycler = result.factories.values.single { it.recipe.name == "scrap-recycling" }
        assertAll(
            { assertEquals(0.5, recycler.speed) },
            { assertEquals(drill.production(scrap), recycler.consumption(scrap), TOLERANCE) },
        )
    }

    @Test
    fun fulgoraAssemblingMachineRecyclesScrapOutputsInParallel() {
        // scrap recycling yields gears, batteries and processing units; all of them are recycled:
        // gear wheels and batteries into iron plates, processing units into electronic circuits.
        // Crafting a material that recycling already supplies (iron-plate, electronic-circuit,
        // copper-cable, ...) is not allowed.
        val optimizer = Optimizer(forSurface(Surface.FULGORA))

        val result = optimizer[assemblingMachine1]
        val recipes = result.factories.values.map { it.recipe.name }.toSet()
        val scrap = result.factories.values.single { it.recipe.name == "scrap" }
        assertAll(
            { assertEquals(Factory.BIG_MINING_DRILL, scrap.factory) },
            { assertContains(recipes, "iron-gear-wheel-recycling") },
            { assertContains(recipes, "battery-recycling") },
            { assertContains(recipes, "processing-unit-recycling") },
            { assertContainsNot(recipes, "electronic-circuit") },
            { assertContainsNot(recipes, "iron-plate") },
            { assertContainsNot(recipes, "copper-cable") },
            // far less scrap than the old single-recipe chain that needed 180 drills
            { assertEquals(20.909, scrap.amount, 1e-3) },
        )
    }

    @Test
    fun glebaSpoilageUsesTheFastestProductiveSource() {
        // the LP picks jelly over yumako mash because one jellynut-processing biochamber makes
        // twice the spoilable rate, so it needs half the biochamber fuel; slower sources are gone.
        val optimizer = Optimizer(forSurface(Surface.GLEBA))

        val result = optimizer[spoilage]
        val production = result.production(spoilage)
        assertAll(
            { assertEquals("jelly-spoiling", production.recipe.name) },
            { assertEquals(Factory.SPOILING, production.factory) },
            {
                assertEquals(
                    emptyList(),
                    result.factories.values.filter {
                        it.recipe.name == "agricultural-science-pack-spoiling"
                    },
                )
            },
        )
    }

    @Test
    fun glebaCarbonSpoilsItsOwnSpoilageWithinTheIntermediateLimit() {
        val optimizer = Optimizer(forSurface(Surface.GLEBA))

        val result = optimizer[carbon]
        val recipes = result.factories.values.map { it.recipe.name }.toSet()
        assertAll(
            { assertEquals(Factory.SPOILING, result.production(spoilage).factory) },
            { assertEquals("jelly-spoiling", result.production(spoilage).recipe.name) },
            { assertContains(recipes, "burnt-spoilage") },
            { assertContains(recipes, "jellynut-processing") },
            { assertContains(recipes, "jellynut") },
        )
    }

    @Test
    fun glebaSpoilingChainDoesNotUseIntermediateSlots() {
        val optimizer = Optimizer(forSurface(Surface.GLEBA), maxIntermediates = 1)

        val result = optimizer[carbon]
        val recipes = result.factories.values.map { it.recipe.name }.toSet()
        assertAll(
            { assertEquals(Factory.SPOILING, result.production(spoilage).factory) },
            { assertEquals("jelly-spoiling", result.production(spoilage).recipe.name) },
            { assertContains(recipes, "jellynut-processing") },
        )
    }

    @Test
    fun glebaFruitIsHarvestedByAgriculturalTower() {
        // yumako/jellynut are harvested from trees by the agricultural tower, not free boxes
        val optimizer = Optimizer(forSurface(Surface.GLEBA))

        assertTable(harvestedFruits) { fruit ->
            assertEquals(
                Factory.AGRICULTURAL_TOWER,
                optimizer[fruit].production(fruit).factory,
            )
        }
    }

    @Test
    fun glebaFruitHarvestYieldsFifty() {
        val optimizer = Optimizer(forSurface(Surface.GLEBA))

        assertTable(harvestedFruits) { fruit ->
            val production = optimizer[fruit].production(fruit)
            assertEquals(50.0, production.recipe.result.getValue(fruit))
        }
    }

    @Test
    fun glebaFruitHarvestConsumesItsSeed() =
        assertTableOf(yumako to yumakoSeed, jellynut to jellynutSeed) { (fruit, seed) ->
            val optimizer = Optimizer(forSurface(Surface.GLEBA))
            val recipe = optimizer[fruit].production(fruit).recipe
            assertEquals(mapOf(seed to 1.0), recipe.ingredients, fruit.name)
        }

    @Test
    fun glebaFruitSeedLoopBalancesExactlyWithoutProductivity() {
        val config = FactoryConfig(surface = Surface.GLEBA)
        val available = config.remove(config.defaults, Factory.BIOCHAMBER)
        val optimizer = Optimizer(forSurface(Surface.GLEBA), available)

        assertTableOf(yumako to yumakoMash, jellynut to jelly) { (fruit, product) ->
            val result = optimizer[product]
            val tower = result.factories.values.single { it.recipe.name == fruit.name }
            val processor =
                result.factories.values.single { it.recipe.name == "${fruit.name}-processing" }
            val seed = Material("${fruit.name}-seed")
            assertAll(
                { assertEquals(Factory.ASSEMBLING_MACHINE_3, processor.factory, fruit.name) },
                { assertEquals(0.0, processor.productivity, fruit.name) },
                { assertEquals(1.0, tower.recipe.ingredients[seed], fruit.name) },
                { assertTrue(tower.consumption(seed) > 0.0, fruit.name) },
                {
                    // the LP's import slack leaves a sub-1e-5 noisy ratio on an exact balance
                    assertEquals(
                        1.0,
                        processor.production(seed) / tower.consumption(seed),
                        1e-4,
                        fruit.name,
                    )
                },
            )
        }
    }

    @Test
    fun glebaFruitSeedLoopSurplusComesFromBiochamberProductivity() =
        assertTableOf(yumako to yumakoMash, jellynut to jelly) { (fruit, product) ->
            val result = Optimizer(forSurface(Surface.GLEBA))[product]
            val tower = result.factories.values.single { it.recipe.name == fruit.name }
            val processor =
                result.factories.values.single { it.recipe.name == "${fruit.name}-processing" }
            val seed = Material("${fruit.name}-seed")
            assertAll(
                { assertEquals(Factory.BIOCHAMBER, processor.factory, fruit.name) },
                { assertEquals(0.5, processor.productivity, fruit.name) },
                {
                    assertEquals(
                        1.5,
                        processor.production(seed) / tower.consumption(seed),
                        1e-4,
                        fruit.name,
                    )
                },
            )
        }

    @Test
    fun nauvisWoodIsHarvestedByAgriculturalTower() {
        val optimizer = Optimizer(forSurface(Surface.NAUVIS))
        val actual = optimizer[wood].production(wood).factory
        assertEquals(Factory.AGRICULTURAL_TOWER, actual)
    }

    /** The base game's launch is the silo's whole cycle, so no part row feeds the silo. */
    @Test
    fun baseGameSpaceScienceComesFromRocketSilo() {
        val optimizer =
            Optimizer(
                forSurface(Surface.NAUVIS, spaceAge = false),
                FactoryConfig(spaceAge = false).defaults,
            )
        val result = optimizer[spaceScience]
        val production = result.production(spaceScience)

        assertAll(
            { assertEquals(Factory.ROCKET_SILO, production.factory) },
            { assertEquals(1000.0, production.recipe.result.getValue(spaceScience)) },
            {
                assertEquals(
                    emptyList(),
                    result.factories.values.filter { it.material == rocketPart },
                )
            },
        )
    }

    /**
     * A Space Age rocket-part plan is one launch's worth of parts: the silo runs the launch cycle
     * whose 50-part result is the target.
     */
    @Test
    fun spaceAgeRocketPartsComeFromTheRocketSilo() {
        val result =
            Optimizer(
                forSurface(Surface.NAUVIS),
                FactoryConfig(spaceAge = true).defaults,
            )[rocketPart]
        val production = result.production(rocketPart)
        val ingredients = setOf(processingUnit, lowDensityStructure, rocketFuel)

        assertAll(
            { assertEquals(Factory.ROCKET_SILO, production.factory) },
            { assertEquals("rocket-part", production.recipe.name) },
            { assertEquals(ingredients, production.recipe.ingredients.keys) },
            { assertEquals(50.0, production.recipe.result.getValue(rocketPart)) },
            {
                assertEquals(
                    ingredients,
                    result.factories.values
                        .map { it.material }
                        .filter { it in ingredients }
                        .toSet(),
                )
            },
            {
                assertEquals(
                    emptyList(),
                    result.factories.values.filter {
                        it.material == rocketPart && it.factory == Factory.NO_FACTORY
                    },
                )
            },
        )
    }

    @Test
    fun spaceAgeSpaceScienceIsImportedOnNauvis() {
        val optimizer =
            Optimizer(
                forSurface(Surface.NAUVIS),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertEquals(Factory.NO_FACTORY, optimizer[spaceScience].production(spaceScience).factory)
    }

    @Test
    fun spaceAgeElectronicCircuitUsesElectromagneticPlant() {
        // the data-updates add the electromagnetics category to electronic circuits, so the
        // electromagnetic plant (with its built-in productivity) is preferred over an assembler
        val optimizer =
            Optimizer(
                forSurface(Surface.NAUVIS),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertEquals(
            Factory.ELECTROMAGNETIC_PLANT,
            optimizer[electronicCircuit].production(electronicCircuit).factory,
        )
    }

    @Test
    fun spaceAgeIronGearWheelStaysInAssembler() {
        // plain crafting recipes have no electromagnetics category, so the electromagnetic plant
        // must not be used for them
        val optimizer =
            Optimizer(
                forSurface(Surface.NAUVIS),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertEquals(
            Factory.ASSEMBLING_MACHINE_3,
            optimizer[gear].production(gear).factory,
        )
    }

    @Test
    fun spaceAgePlasticUsesCryogenicPlant() {
        // plastic gains the cryogenics category, so the cryogenic plant can run it
        val optimizer =
            Optimizer(
                forSurface(Surface.NAUVIS),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertEquals(
            Factory.CRYOGENIC_PLANT,
            optimizer[plasticBar].production(plasticBar).factory,
        )
    }

    @Test
    fun spaceAgeLubricantStaysInChemicalPlant() {
        // lubricant is pure chemistry, so the cryogenic plant must not be used for it
        val optimizer =
            Optimizer(
                forSurface(Surface.NAUVIS),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertEquals(
            Factory.CHEMICAL_PLANT,
            optimizer[lubricant].production(lubricant).factory,
        )
    }

    /** Fulgora pumps its own heavy oil, so no unbarrel recipe may take over that supply. */
    @Test
    fun aFluidTheSurfaceHasIsNeverUnbarrelled() {
        val result =
            Optimizer(
                forSurface(Surface.FULGORA),
                FactoryConfig(spaceAge = true, surface = Surface.FULGORA).defaults,
            )[heavyOil]

        assertAll(
            { assertEquals("heavy-oil", result.production(heavyOil).recipe.name) },
            { assertEquals(Factory.OFFSHORE_PUMP, result.production(heavyOil).factory) },
        )
    }

    /**
     * The steam machine is picked by surface: boiler on the water planets, heat exchanger in space.
     */
    @Test
    fun steamComesFromTheSurfacesSteamMachine() =
        assertTableOf(
            Triple(Surface.NAUVIS, Factory.BOILER, STEAM_BOILING),
            Triple(Surface.GLEBA, Factory.BOILER, STEAM_BOILING),
            Triple(Surface.FULGORA, Factory.BOILER, STEAM_BOILING),
            Triple(Surface.AQUILO, Factory.BOILER, STEAM_BOILING),
            Triple(Surface.VULCANUS, Factory.CRYOGENIC_PLANT, "acid-neutralisation"),
            Triple(Surface.SPACE, Factory.HEAT_EXCHANGER, STEAM_HEATING),
        ) { (surface, factory, recipe) ->
            val config = FactoryConfig(spaceAge = true, surface = surface)
            val production =
                Optimizer(forSurface(surface), config.defaults)[steam].production(steam)
            assertEquals(
                factory to recipe,
                production.factory to production.recipe.name,
                "$surface",
            )
        }

    /** The steam machine group is user-selectable, so a planet can use the heat exchanger too. */
    @Test
    fun aPlanetCanSelectTheHeatExchanger() {
        val config = FactoryConfig(spaceAge = true, surface = Surface.NAUVIS)
        val factories = config.add(config.defaults, Factory.HEAT_EXCHANGER)
        val production = Optimizer(forSurface(Surface.NAUVIS), factories)[steam].production(steam)

        assertAll(
            { assertEquals(Factory.HEAT_EXCHANGER, production.factory) },
            { assertEquals(STEAM_HEATING, production.recipe.name) },
        )
    }

    @Test
    fun glebaSulfurUsesBiosulfur() {
        // crude oil does not exist on Gleba, so sulfur must come from the biosulfur recipe rather
        // than the petroleum-based chemical one
        val optimizer =
            Optimizer(
                forSurface(Surface.GLEBA),
                FactoryConfig(spaceAge = true).defaults,
            )

        val production = optimizer[sulfur].production(sulfur)
        assertAll(
            { assertEquals("biosulfur", production.recipe.name) },
            { assertEquals(Factory.BIOCHAMBER, production.factory) },
        )
    }

    @Test
    fun fulgoraSolidFuelComesFromScrapRecyclingWhenItCan() {
        // scrap recycling yields solid fuel as a byproduct; the LP prefers it over the heavy-oil
        // fallback, which stays available for plans that need more than the byproduct.
        val optimizer = Optimizer(forSurface(Surface.FULGORA))

        val result = optimizer[solidFuel]

        assertEquals("scrap-recycling", result.production(solidFuel).recipe.name)
    }

    @Test
    fun solidFuelUsesTheSurfaceRecipe() =
        assertTable(
            listOf(
                Surface.NAUVIS to "solid-fuel-from-light-oil",
                Surface.FULGORA to "solid-fuel-from-heavy-oil",
                Surface.AQUILO to "solid-fuel-from-ammonia",
            ),
        ) { (surface, expected) ->
            // Fulgora's local resource is heavy oil; the other oil recipes only exist to keep the
            // LP from splitting solid fuel between producers.
            val parsed = forSurface(surface)
            val solidFuelRecipes = parsed.recipes.filter { it.name.startsWith("solid-fuel-from-") }
            val result = Optimizer(parsed.copy(recipes = solidFuelRecipes))[solidFuel]

            assertEquals(expected, result.targetProduction.recipe.name, "surface $surface")
        }

    @Test
    fun biterEggsAreBredOnNauvis() {
        val optimizer = Optimizer(forSurface(Surface.NAUVIS))

        assertEquals(
            Factory.CAPTIVE_BITER_SPAWNER,
            optimizer[biterEgg].production(biterEgg).factory,
        )
    }

    @Test
    fun asteroidChunkIsImportedOnNauvis() {
        val optimizer =
            Optimizer(
                forSurface(Surface.NAUVIS),
                FactoryConfig(spaceAge = true).defaults,
            )

        assertEquals(
            Factory.NO_FACTORY,
            optimizer[metallicAsteroidChunk].production(metallicAsteroidChunk).factory,
        )
    }

    @Test
    fun bannedRecipesAreNeverPlanned() {
        assertTable(
            listOf(
                Triple(Surface.NAUVIS, coal, "coal-synthesis"),
                Triple(Surface.FULGORA, carbon, "carbon"),
                Triple(Surface.NAUVIS, rawFish, "fish-breeding"),
                Triple(Surface.NAUVIS, nutrients, "nutrients-from-fish"),
                Triple(Surface.NAUVIS, uranium235, "kovarex-enrichment-process"),
            ),
        ) { (surface, target, banned) ->
            val result = Optimizer(forSurface(surface))[target]
            // the import pseudo recipe is named after its material, so filter it out by category
            val planned =
                result.factories.values
                    .filter { Category.IMPORT !in it.recipe.categories }
                    .map { it.recipe.name }
            assertContainsNot(planned, banned)
        }
    }

    @Test
    fun plasticPlansStayCycleFreeOnEverySurface() =
        assertTable(Surface.entries) { surface ->
            // plastic is made from coal on the coal surfaces, so this exercises the coal/carbon
            // policy (Gleba uses bioplastic and Fulgora recycles it instead)
            val result = Optimizer(forSurface(surface))[plasticBar]
            val planned =
                result.factories.values
                    .filter { Category.IMPORT !in it.recipe.categories }
                    .map { it.recipe.name }
            assertAll(
                {
                    assertContains(
                        result.production(plasticBar).recipe.result,
                        plasticBar,
                        "$surface",
                    )
                },
                {
                    assertTrue(
                        "carbon" !in planned || "coal-synthesis" !in planned,
                        "$surface plans the coal/carbon cycle: $planned",
                    )
                },
            )
        }
}
