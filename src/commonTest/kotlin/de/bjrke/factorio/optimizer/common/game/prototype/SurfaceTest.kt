package de.bjrke.factorio.optimizer.common.game.prototype

import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ammoniacalSolutionPumpingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.coalMiningRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperOre
import de.bjrke.factorio.optimizer.common.fixtures.copperPlateSmeltingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.foundryRecipe
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.heavyOilPumpingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironBacteriaRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironBacteriaSpoilingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecyclingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironOreMiningRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateSmeltingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.jelly
import de.bjrke.factorio.optimizer.common.fixtures.jellynut
import de.bjrke.factorio.optimizer.common.fixtures.jellynutHarvestingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.lavaPumpingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.moltenIronFromLavaRecipe
import de.bjrke.factorio.optimizer.common.fixtures.nutrients
import de.bjrke.factorio.optimizer.common.fixtures.nutrientsFromBiterEggRecipe
import de.bjrke.factorio.optimizer.common.fixtures.quantumProcessorRecipe
import de.bjrke.factorio.optimizer.common.fixtures.spoilage
import de.bjrke.factorio.optimizer.common.fixtures.stoneMiningRecipe
import de.bjrke.factorio.optimizer.common.fixtures.tungstenOreMiningRecipe
import de.bjrke.factorio.optimizer.common.fixtures.waterPumpingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.woodHarvestingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.yumako
import de.bjrke.factorio.optimizer.common.fixtures.yumakoHarvestingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.yumakoMash
import de.bjrke.factorio.optimizer.common.game.selection.surfaceFromPlanet
import de.bjrke.factorio.optimizer.common.game.selection.surfaceFromUrl
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTable
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SurfaceTest : BaseGameCtxTest() {

    private fun pressure(min: Int, max: Int) = SurfaceCondition(SurfaceProperty.PRESSURE, min..max)

    @Test
    fun nowhereRestrictedRecipeIsAvailableEverywhere() =
        assertTable(Surface.entries) { assertTrue(it.accepts(emptyList()), "$it") }

    @Test
    fun pressureSelectsPlanet() {
        val vulcanusOnly = listOf(pressure(4000, 4000))
        assertTableOf(
            Surface.VULCANUS to true,
            Surface.NAUVIS to false,
            Surface.GLEBA to false,
        ) { (surface, expected) ->
            assertEquals(expected, surface.accepts(vulcanusOnly))
        }
    }

    @Test
    fun pressureRangeAcceptsAquilo() {
        val aquilo = listOf(pressure(100, 600))
        assertTableOf(Surface.AQUILO to true, Surface.NAUVIS to false) { (surface, expected) ->
            assertEquals(expected, surface.accepts(aquilo))
        }
    }

    @Test
    fun missingPropertyIsRejected() {
        val magnetic = listOf(SurfaceCondition(SurfaceProperty.MAGNETIC_FIELD, 99..Int.MAX_VALUE))
        assertTableOf(Surface.FULGORA to true, Surface.NAUVIS to false) { (surface, expected) ->
            assertEquals(expected, surface.accepts(magnetic))
        }
    }

    @Test
    fun spaceAcceptsZeroGravity() {
        val zeroGravity = listOf(SurfaceCondition(SurfaceProperty.GRAVITY, 0..0))
        assertTableOf(Surface.SPACE to true, Surface.NAUVIS to false) { (surface, expected) ->
            assertEquals(expected, surface.accepts(zeroGravity))
        }
    }

    @Test
    fun suppliedPropertyValuesOverrideTheSurface() {
        val stillOneThousand = listOf(pressure(1000, 1000))
        assertAll(
            {
                assertTrue(
                    Surface.FULGORA.accepts(
                        stillOneThousand,
                        mapOf(SurfaceProperty.PRESSURE to 1000),
                    ),
                )
            },
            {
                assertFalse(
                    Surface.FULGORA.accepts(
                        stillOneThousand,
                        mapOf(SurfaceProperty.PRESSURE to 800),
                    ),
                )
            },
        )
    }

    @Test
    fun forSurfaceUsesTheParsedProperties() {
        val nauvisOnly =
            copperPlateSmeltingRecipe.copy(
                name = "nauvis-only",
                surfaceConditions = listOf(pressure(1000, 1000)),
            )
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(nauvisOnly),
                surfaceProperties =
                    mapOf(Surface.FULGORA to mapOf(SurfaceProperty.PRESSURE to 800)),
                gameCtx = gameCtx,
            )

        assertAll(
            {
                assertEquals(
                    listOf("nauvis-only"),
                    parsed.forSurface(Surface.NAUVIS).recipes.map(Recipe::name),
                )
            },
            { assertEquals(emptyList(), parsed.forSurface(Surface.FULGORA).recipes) },
        )
    }

    @Test
    fun subgroupSelectsPlanet() =
        assertTableOf(
            Triple(Surface.VULCANUS, Subgroup("vulcanus-processes"), true),
            Triple(Surface.NAUVIS, Subgroup("vulcanus-processes"), false),
            Triple(Surface.GLEBA, Subgroup("agriculture-products"), true),
            Triple(Surface.SPACE, Subgroup("space-processing"), true),
        ) { (surface, subgroup, expected) ->
            assertEquals(expected, surface.accepts(subgroup))
        }

    @Test
    fun fluidRecipesAreAvailableOnEverySurface() =
        assertTable(Surface.entries) { surface ->
            assertTrue(surface.accepts(Subgroup("fluid-recipes")), "$surface")
        }

    @Test
    fun crushingOnlyInSpace() =
        assertTableOf(
            Surface.SPACE to true,
            Surface.NAUVIS to false,
            Surface.VULCANUS to false,
        ) { (surface, expected) ->
            assertEquals(expected, surface.accepts(Category.CRUSHING))
        }

    @Test
    fun boilingNeedsWaterAndABurner() =
        assertTableOf(
            Surface.NAUVIS to true,
            Surface.GLEBA to true,
            Surface.FULGORA to true,
            Surface.AQUILO to true,
            Surface.VULCANUS to false,
            Surface.SPACE to false,
        ) { (surface, expected) ->
            assertEquals(expected, surface.accepts(Category.BOILING), "$surface")
        }

    @Test
    fun heatExchangingNeedsWaterButNotCombustion() =
        assertTableOf(
            Surface.NAUVIS to true,
            Surface.GLEBA to true,
            Surface.FULGORA to true,
            Surface.AQUILO to true,
            Surface.VULCANUS to false,
            Surface.SPACE to true,
        ) { (surface, expected) ->
            assertEquals(expected, surface.accepts(Category.HEATING), "$surface")
        }

    @Test
    fun asteroidCollectionIsAvailableInSpace() =
        assertTrue(Surface.SPACE.accepts(Category.ASTEROID_COLLECTION))

    @Test
    fun asteroidCollectionIsNotAvailableOnPlanets() =
        assertTable(Surface.entries.filter { it != Surface.SPACE }) { surface ->
            assertFalse(surface.accepts(Category.ASTEROID_COLLECTION), "$surface")
        }

    @Test
    fun forSurfaceFiltersRecipes() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes =
                    listOf(
                        copperPlateSmeltingRecipe,
                        foundryRecipe,
                        moltenIronFromLavaRecipe,
                    ),
                gameCtx = gameCtx,
            )

        assertTableOf(
            Surface.NAUVIS to listOf("copper-plate"),
            Surface.VULCANUS to listOf("copper-plate", "foundry", "molten-iron-from-lava"),
        ) { (surface, expected) ->
            assertEquals(expected, parsed.forSurface(surface).recipes.map(Recipe::name))
        }
    }

    @Test
    fun explicitConditionsOverridePlanetSubgroup() {
        // quantum-processor is in the Aquilo subgroup but its pressure condition also allows space
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(quantumProcessorRecipe),
                gameCtx = gameCtx,
            )

        assertTableOf(
            Surface.AQUILO to listOf("quantum-processor"),
            Surface.SPACE to listOf("quantum-processor"),
            Surface.NAUVIS to emptyList(),
            Surface.VULCANUS to emptyList(),
        ) { (surface, expected) ->
            assertEquals(expected, parsed.forSurface(surface).recipes.map(Recipe::name))
        }
    }

    @Test
    fun miningResourceIsGatedBySurface() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes =
                    listOf(
                        ironOreMiningRecipe,
                        tungstenOreMiningRecipe,
                        coalMiningRecipe,
                        stoneMiningRecipe,
                    ),
                gameCtx = gameCtx,
            )

        assertTableOf(
            Surface.NAUVIS to setOf("iron-ore", "coal", "stone"),
            Surface.VULCANUS to setOf("tungsten-ore", "coal"),
            Surface.GLEBA to setOf("stone"),
            Surface.FULGORA to emptySet(),
        ) { (surface, expected) ->
            assertEquals(expected, parsed.forSurface(surface).recipes.map(Recipe::name).toSet())
        }
    }

    @Test
    fun offshorePumpFluidsAreGatedBySurface() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes =
                    listOf(
                        waterPumpingRecipe,
                        heavyOilPumpingRecipe,
                        lavaPumpingRecipe,
                        ammoniacalSolutionPumpingRecipe,
                    ),
                gameCtx = gameCtx,
            )

        assertTableOf(
            Surface.NAUVIS to setOf("water"),
            Surface.GLEBA to setOf("water"),
            Surface.FULGORA to setOf("heavy-oil"),
            Surface.VULCANUS to setOf("lava"),
            Surface.AQUILO to setOf("ammoniacal-solution"),
        ) { (surface, expected) ->
            assertEquals(expected, parsed.forSurface(surface).recipes.map(Recipe::name).toSet())
        }
    }

    @Test
    fun harvestedFruitIsGatedToGleba() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(yumakoHarvestingRecipe, jellynutHarvestingRecipe),
                gameCtx = gameCtx,
            )

        assertTableOf(
            Surface.GLEBA to setOf("yumako", "jellynut"),
            Surface.NAUVIS to emptySet(),
        ) { (surface, expected) ->
            assertEquals(expected, parsed.forSurface(surface).recipes.map(Recipe::name).toSet())
        }
    }

    @Test
    fun harvestedWoodIsGatedToNauvis() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(woodHarvestingRecipe),
                gameCtx = gameCtx,
            )

        assertTableOf(
            Surface.NAUVIS to setOf("wood"),
            Surface.GLEBA to emptySet(),
        ) { (surface, expected) ->
            assertEquals(expected, parsed.forSurface(surface).recipes.map(Recipe::name).toSet())
        }
    }

    @Test
    fun recyclingRecipesOnlySurviveOnFulgora() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(ironGearWheelRecyclingRecipe),
                gameCtx = gameCtx,
            )

        assertContains(
            parsed.forSurface(Surface.FULGORA).recipes.map(Recipe::name),
            "iron-gear-wheel-recycling",
        )
        assertContainsNot(
            parsed.forSurface(Surface.NAUVIS).recipes.map(Recipe::name),
            "iron-gear-wheel-recycling",
        )
    }

    @Test
    fun spoilingRecipesNeedTheirSourceToBeProduced() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(ironBacteriaRecipe, ironBacteriaSpoilingRecipe),
                gameCtx = gameCtx,
            )

        assertTableOf(
            Surface.GLEBA to setOf("iron-bacteria", "iron-bacteria-spoiling"),
            Surface.FULGORA to emptySet(),
            Surface.NAUVIS to emptySet(),
        ) { (surface, expected) ->
            assertEquals(expected, parsed.forSurface(surface).recipes.map(Recipe::name).toSet())
        }
    }

    @Test
    fun onlyTheTwoFastestSpoilingRecipesPerResultSurvive() {
        fun spoiling(source: Material, time: Double) =
            Recipe(
                name = "${source.name}-spoiling",
                ingredients = mapOf(source to 1.0),
                result = mapOf(spoilage to 1.0),
                time = time,
                categories = setOf(Category.SPOILING),
            )
        fun processing(name: String, source: Material, result: Material) =
            Recipe(
                name = name,
                ingredients = mapOf(source to 1.0),
                result = mapOf(result to 1.0),
                time = 1.0,
                categories = setOf(Category.CRAFTING),
            )

        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes =
                    listOf(
                        yumakoHarvestingRecipe,
                        jellynutHarvestingRecipe,
                        processing("yumako-mash", yumako, yumakoMash),
                        processing("jelly", jellynut, jelly),
                        spoiling(yumako, 3600.0),
                        spoiling(yumakoMash, 180.0),
                        spoiling(jelly, 240.0),
                        // fast, but its source is not produced on Gleba
                        spoiling(nutrients, 300.0),
                    ),
                gameCtx = gameCtx,
            )
        val names = parsed.forSurface(Surface.GLEBA).recipes.map(Recipe::name).toSet()

        assertAll(
            { assertContains(names, "yumako-mash-spoiling") },
            { assertContains(names, "jelly-spoiling") },
            { assertContainsNot(names, "yumako-spoiling") },
            { assertContainsNot(names, "nutrients-spoiling") },
        )
    }

    @Test
    fun anInterplanetaryImportArrivesThroughTheSurfacesOwnSource() =
        assertTableOf(
            Surface.NAUVIS to "cargo-landing-pad",
            Surface.VULCANUS to "cargo-landing-pad",
            Surface.GLEBA to "cargo-landing-pad",
            Surface.FULGORA to "cargo-landing-pad",
            Surface.AQUILO to "cargo-landing-pad",
            Surface.SPACE to "space-platform-hub",
        ) { (surface, expected) ->
            assertEquals(expected, surface.importSource)
        }

    @Test
    fun producesFollowsTheSurfaceRecipesAndExtraction() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(ironOreMiningRecipe, ironPlateSmeltingRecipe),
                gameCtx = gameCtx,
            )
        val nauvis = parsed.forSurface(Surface.NAUVIS)
        val vulcanus = parsed.forSurface(Surface.VULCANUS)

        assertAll(
            // extraction and crafting both count as the surface's own supply
            { assertTrue(nauvis.produces(ironOre)) },
            { assertTrue(nauvis.produces(ironPlate)) },
            // no recipe produces it on either surface in this set
            { assertFalse(nauvis.produces(copperOre)) },
            // iron ore is mined only where the resource spawns
            { assertFalse(vulcanus.produces(ironOre)) },
        )
    }

    private val heavyOilUnbarrel =
        Recipe(
            name = "empty-heavy-oil-barrel",
            ingredients = mapOf(Material("heavy-oil-barrel") to 1.0),
            result = mapOf(heavyOil to 50.0, Material("barrel") to 1.0),
            time = 0.2,
            categories = setOf(Category.CRAFTING_WITH_FLUID),
            subgroup = Subgroup("empty-barrel"),
        )

    /**
     * A fluid the surface cannot make is turned back out of an imported barrel; a fluid it can pump
     * itself keeps its own recipe, so the barrel must not compete with it.
     */
    @Test
    fun anUnbarrelRecipeIsOnlyKeptWhereNoRecipeMakesTheFluid() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(heavyOilPumpingRecipe, heavyOilUnbarrel),
                gameCtx = gameCtx,
            )

        assertTableOf(
            Surface.FULGORA to emptyList(),
            Surface.NAUVIS to listOf(heavyOilUnbarrel),
        ) { (surface, expected) ->
            assertEquals(
                expected,
                parsed.forSurface(surface).recipes.filter { it == heavyOilUnbarrel },
                "$surface",
            )
        }
    }

    @Test
    fun producesIgnoresAnUnbarrelRecipe() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(heavyOilUnbarrel),
                gameCtx = gameCtx,
            )

        assertFalse(parsed.produces(heavyOil))
    }

    /** The real dump keeps the unbarrel for a fluid the surface has no other recipe for. */
    @Test
    fun theSpaceSurfaceKeepsTheCrudeOilUnbarrel() {
        val parsed = forSurface(Surface.SPACE)

        assertAll(
            { assertContains(parsed.recipes.map(Recipe::name), "empty-crude-oil-barrel") },
            // neither the fluid nor its barrel is a local supply, so the barrel import is labelled
            // as delivered from another surface
            { assertFalse(parsed.produces(Material("crude-oil"))) },
            { assertFalse(parsed.produces(Material("crude-oil-barrel"))) },
        )
    }

    @Test
    fun producesMatchesAPseudoMaterialByItsRealPrototype() {
        val parsed =
            ParsedRecipe(
                materials = emptyList(),
                recipes = listOf(nutrientsFromBiterEggRecipe),
                gameCtx = gameCtx,
            )

        assertTrue(parsed.produces(parsed.biochamberFuel))
    }

    @Test
    fun urlRoundTrip() =
        assertTable(Surface.entries.filter { it.code != null }) { surface ->
            assertEquals(surface, surfaceFromUrl(surface.code.toString()), "$surface")
        }

    @Test
    fun surfaceCodeIsFoundInsideACombinedSelectionString() =
        assertTable(Surface.entries.filter { it.code != null }) { surface ->
            val selection = "3eE${surface.code}xyzSL"
            assertEquals(surface, surfaceFromUrl(selection), "$surface")
        }

    @Test
    fun urlParsingIsNotSensitiveToPlanetIdentifiers() =
        assertAll(
            { assertNull(surfaceFromUrl(null)) },
            { assertNull(surfaceFromUrl("")) },
            { assertNull(surfaceFromUrl("xyz")) },
            // only the code characters are scanned, so Fulgora's identifier resolves to its 'g'
            { assertEquals(Surface.GLEBA, surfaceFromUrl(Surface.FULGORA.identifier)) },
        )

    @Test
    fun planetRoundTrip() =
        assertTable(Surface.entries) { surface ->
            assertEquals(surface, surfaceFromPlanet(surface.identifier), "$surface")
        }

    @Test
    fun planetAcceptsACodeToo() =
        assertTable(Surface.entries.filter { it.code != null }) { surface ->
            assertEquals(surface, surfaceFromPlanet(surface.code.toString()), "$surface")
        }

    @Test
    fun theCliNamesNauvisExplicitly() =
        assertAll(
            { assertEquals(Surface.NAUVIS, surfaceFromPlanet(Surface.NAUVIS.identifier)) },
            // Nauvis carries no URL code, but the CLI accepts the single character for it
            { assertEquals(Surface.NAUVIS, surfaceFromPlanet("n")) },
            { assertNull(surfaceFromPlanet("mars")) },
            { assertNull(surfaceFromPlanet("vu")) },
        )
}
