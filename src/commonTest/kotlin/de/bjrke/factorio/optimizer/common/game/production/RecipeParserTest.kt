package de.bjrke.factorio.optimizer.common.game.production

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperBacteria
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.copperPlateSmeltingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.spoilage
import de.bjrke.factorio.optimizer.common.fixtures.uraniumProcessingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.fixtures.yumakoMash
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.Subgroup
import de.bjrke.factorio.optimizer.common.game.prototype.SurfaceCondition
import de.bjrke.factorio.optimizer.common.game.prototype.SurfaceProperty
import de.bjrke.factorio.optimizer.common.game.prototype.extractionCategories
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RecipeParserTest : BaseGameCtxTest() {

    private fun parse(s: String) =
        parsePrototypes(s, gameCtx)
            .recipes
            // resource, harvesting, asteroid and spoilage recipes are derived separately
            .filter {
                it.categories.none(extractionCategories::contains) &&
                    Category.SPOILING !in it.categories
            }

    @Test fun emptyDumpShouldReturnEmptyRecipeList() = assertEquals(emptyList(), parse("{}"))

    @Test
    fun aNonObjectDumpIsRejected() =
        assertFailsWith<IllegalStateException> { parsePrototypes("[]") }

    @Test
    fun parseDumpRecipes() =
        assertEquals(
            setOf("copper-plate", "tungsten-plate"),
            parse(
                    """
                    {"recipe":{
                      "copper-plate":{
                        "type":"recipe","name":"copper-plate","categories":["smelting"],
                        "energy_required":3.2,
                        "ingredients":[{"type":"item","name":"copper-ore","amount":1}],
                        "results":[{"type":"item","name":"copper-plate","amount":1}]},
                      "tungsten-plate":{
                        "type":"recipe","name":"tungsten-plate","categories":["smelting"],
                        "energy_required":2,
                        "ingredients":[{"type":"item","name":"tungsten-ore","amount":1}],
                        "results":[{"type":"item","name":"tungsten-plate","amount":1}]}
                    }}
                    """,
                )
                .map { it.name }
                .toSet(),
        )

    @Test
    fun parseCopperPlate() =
        assertEquals(
            listOf(copperPlateSmeltingRecipe),
            parse(
                """
                {"recipe":{"copper-plate":{
                  "type":"recipe",
                  "name":"copper-plate",
                  "categories":["smelting"],
                  "energy_required":3.2,
                  "ingredients":[{"type":"item","name":"copper-ore","amount":1}],
                  "results":[{"type":"item","name":"copper-plate","amount":1}]
                }}}
                """,
            ),
        )

    @Test
    fun parseProductivityExemptionsPerResult() {
        val recipe =
            parse(
                    """
                    {"recipe":{"exemptions":{
                      "type":"recipe","name":"exemptions","categories":["crafting"],
                      "results":[
                        {"type":"item","name":"iron-plate","amount":2,"ignored_by_productivity":1},
                        {"type":"item","name":"copper-plate","amount":4,"probability":0.5,"ignored_by_productivity":4}
                      ]
                    }}}
                    """,
                )
                .single()

        assertAll(
            { assertEquals(mapOf(ironPlate to 2.0, copperPlate to 2.0), recipe.result) },
            {
                assertEquals(
                    mapOf(ironPlate to 1.0, copperPlate to 2.0),
                    recipe.ignoredByProductivity,
                )
            },
        )
    }

    @Test
    fun parseUraniumProcessing() {
        assertEquals(
            listOf(uraniumProcessingRecipe),
            parse(
                """
                    {"recipe":{"uranium-processing":{
                      "type":"recipe",
                      "name":"uranium-processing",
                      "energy_required":12,
                      "categories":["centrifuging"],
                      "ingredients":[{"type":"item","name":"uranium-ore","amount":10}],
                      "subgroup":"uranium-processing",
                      "results":[
                        {"type":"item","name":"uranium-235","shared_probability":{"min":0,"max":0.007},"amount":1},
                        {"type":"item","name":"uranium-238","shared_probability":{"min":0.007,"max":1},"amount":1}
                      ]
                    }}}
                    """,
            ),
        )
    }

    @Test
    fun parseParameterRecipeIsSkipped() =
        assertEquals(
            emptyList(),
            parse(
                """
                {"recipe":{"parameter-0":{
                  "type":"recipe","name":"parameter-0","parameter":true,"categories":["parameters"]
                }}}
                """,
            ),
        )

    @Test
    fun parseRecipeWithoutCategoriesDefaultsToCrafting() =
        assertEquals(
            setOf(Category.CRAFTING),
            parse(
                    """
                    {"recipe":{"iron-gear-wheel":{
                      "type":"recipe","name":"iron-gear-wheel",
                      "ingredients":[{"type":"item","name":"iron-plate","amount":2}],
                      "results":[{"type":"item","name":"iron-gear-wheel","amount":1}]
                    }}}
                    """,
                )
                .single()
                .categories,
        )

    @Test
    fun parseHiddenRecyclingRecipe() {
        val recipes =
            parse(
                    """
                    {"recipe":{
                      "scrap-recycling":{
                        "type":"recipe","name":"scrap-recycling","categories":["recycling"],
                        "ingredients":[{"type":"item","name":"scrap","amount":1}],
                        "results":[{"type":"item","name":"iron-gear-wheel","amount":1}]
                      },
                      "iron-gear-wheel-recycling":{
                        "type":"recipe","name":"iron-gear-wheel-recycling","hidden":true,
                        "categories":["recycling"],
                        "ingredients":[{"type":"item","name":"iron-gear-wheel","amount":1}],
                        "results":[
                          {"type":"item","name":"iron-plate","amount":0,"extra_count_fraction":0.5}
                        ]
                      }
                    }}
                    """,
                )
                .associateBy(Recipe::name)

        assertAll(
            { assertContains(recipes, "iron-gear-wheel-recycling") },
            // amount (0) + extra_count_fraction (0.5) is the expected yield
            {
                assertEquals(
                    mapOf(ironPlate to 0.5),
                    recipes.getValue("iron-gear-wheel-recycling").result,
                )
            },
        )
    }

    @Test
    fun parseSkipsSelfRecyclingRecipe() {
        val recipes =
            parse(
                """
                {"recipe":{
                  "scrap-recycling":{
                    "type":"recipe","name":"scrap-recycling","categories":["recycling"],
                    "ingredients":[{"type":"item","name":"scrap","amount":1}],
                    "results":[{"type":"item","name":"iron-gear-wheel","amount":1}]
                  },
                  "iron-ore-recycling":{
                    "type":"recipe","name":"iron-ore-recycling","hidden":true,
                    "categories":["recycling"],
                    "ingredients":[{"type":"item","name":"iron-ore","amount":1}],
                    "results":[
                      {"type":"item","name":"iron-ore","amount":1,"independent_probability":0.25}
                    ]
                  }
                }}
                """,
            )

        assertAll(
            { assertContains(recipes.map(Recipe::name), "scrap-recycling") },
            { assertContainsNot(recipes.map(Recipe::name), "iron-ore-recycling") },
        )
    }

    @Test
    fun parseSkipsRecyclingNotReachableFromScrap() {
        val recipes =
            parse(
                """
                {"recipe":{
                  "scrap-recycling":{
                    "type":"recipe","name":"scrap-recycling","categories":["recycling"],
                    "ingredients":[{"type":"item","name":"scrap","amount":1}],
                    "results":[{"type":"item","name":"iron-gear-wheel","amount":1}]
                  },
                  "accumulator-recycling":{
                    "type":"recipe","name":"accumulator-recycling","hidden":true,
                    "categories":["recycling"],
                    "ingredients":[{"type":"item","name":"accumulator","amount":1}],
                    "results":[
                      {"type":"item","name":"battery","amount":0,"extra_count_fraction":0.2}
                    ]
                  }
                }}
                """,
            )

        assertAll(
            { assertContains(recipes.map(Recipe::name), "scrap-recycling") },
            { assertContainsNot(recipes.map(Recipe::name), "accumulator-recycling") },
        )
    }

    @Test
    fun parseSurfaceConditionsAndIndependentProbability() =
        assertEquals(
            listOf(
                Recipe(
                    name = "copper-bacteria",
                    ingredients = mapOf(yumakoMash to 3.0),
                    result = mapOf(copperBacteria to 0.1, spoilage to 1.0),
                    time = 1.0,
                    categories = setOf(Category.CRAFTING, Category.ORGANIC),
                    subgroup = Subgroup("agriculture-processes"),
                    surfaceConditions =
                        listOf(
                            SurfaceCondition(
                                property = SurfaceProperty.PRESSURE,
                                range = 2000..2000,
                            ),
                            SurfaceCondition(property = SurfaceProperty.GRAVITY),
                        ),
                ),
            ),
            parse(
                """
                {"recipe":{"copper-bacteria":{
                  "type":"recipe",
                  "name":"copper-bacteria",
                  "categories":["organic","crafting"],
                  "energy_required":1,
                  "ingredients":[{"type":"item","name":"yumako-mash","amount":3}],
                  "results":[
                    {"type":"item","name":"copper-bacteria","amount":1,"independent_probability":0.1},
                    {"type":"item","name":"spoilage","amount":1}
                  ],
                  "subgroup":"agriculture-processes",
                  "surface_conditions":[
                    {"property":"pressure","min":2000,"max":2000},
                    {"property":"gravity"}
                  ]
                }}}
                """,
            ),
        )

    @Test
    fun unknownSurfacePropertyIsRejected() =
        assertFailsWith<IllegalArgumentException> {
            parse(
                """
                {"recipe":{"bad-recipe":{
                  "type":"recipe","name":"bad-recipe","categories":["crafting"],
                  "ingredients":[{"type":"item","name":"iron-plate","amount":1}],
                  "results":[{"type":"item","name":"iron-gear-wheel","amount":1}],
                  "surface_conditions":[{"property":"unknown","min":1}]
                }}}
                """,
            )
        }

    @Test
    fun zeroEnergyRequiredIsRejected() =
        assertFailsWith<IllegalArgumentException> {
            parse(
                """
                {"recipe":{"bad-recipe":{
                  "type":"recipe","name":"bad-recipe","categories":["crafting"],
                  "energy_required":0,
                  "ingredients":[{"type":"item","name":"iron-plate","amount":1}],
                  "results":[{"type":"item","name":"iron-gear-wheel","amount":1}]
                }}}
                """,
            )
        }

    @Test
    fun negativeEnergyRequiredIsRejected() =
        assertFailsWith<IllegalArgumentException> {
            parse(
                """
                {"recipe":{"bad-recipe":{
                  "type":"recipe","name":"bad-recipe","categories":["crafting"],
                  "energy_required":-1,
                  "ingredients":[{"type":"item","name":"iron-plate","amount":1}],
                  "results":[{"type":"item","name":"iron-gear-wheel","amount":1}]
                }}}
                """,
            )
        }

    @Test
    fun zeroIngredientAmountIsRejected() =
        assertFailsWith<IllegalArgumentException> {
            parse(
                """
                {"recipe":{"bad-recipe":{
                  "type":"recipe","name":"bad-recipe","categories":["crafting"],
                  "ingredients":[{"type":"item","name":"iron-plate","amount":0}],
                  "results":[{"type":"item","name":"iron-gear-wheel","amount":1}]
                }}}
                """,
            )
        }

    @Test
    fun negativeIngredientAmountIsRejected() =
        assertFailsWith<IllegalArgumentException> {
            parse(
                """
                {"recipe":{"bad-recipe":{
                  "type":"recipe","name":"bad-recipe","categories":["crafting"],
                  "ingredients":[{"type":"item","name":"iron-plate","amount":-1}],
                  "results":[{"type":"item","name":"iron-gear-wheel","amount":1}]
                }}}
                """,
            )
        }

    @Test
    fun zeroResultAmountIsRejected() =
        assertFailsWith<IllegalArgumentException> {
            parse(
                """
                {"recipe":{"bad-recipe":{
                  "type":"recipe","name":"bad-recipe","categories":["crafting"],
                  "ingredients":[{"type":"item","name":"iron-plate","amount":1}],
                  "results":[{"type":"item","name":"iron-gear-wheel","amount":0}]
                }}}
                """,
            )
        }

    @Test
    fun negativeResultAmountIsRejected() =
        assertFailsWith<IllegalArgumentException> {
            parse(
                """
                {"recipe":{"bad-recipe":{
                  "type":"recipe","name":"bad-recipe","categories":["crafting"],
                  "ingredients":[{"type":"item","name":"iron-plate","amount":1}],
                  "results":[{"type":"item","name":"iron-gear-wheel","amount":-1}]
                }}}
                """,
            )
        }

    @Test
    fun parseMultipleCategories() {
        val recipe =
            parse(
                    """
                    {"recipe":{"carbon":{
                      "type":"recipe",
                      "name":"carbon",
                      "categories":["chemistry","cryogenics"],
                      "ingredients":[{"type":"item","name":"coal","amount":2}],
                      "results":[{"type":"item","name":"carbon","amount":1}]
                    }}}
                    """,
                )
                .single()

        assertEquals(setOf(Category.CHEMISTRY, Category.CRYOGENICS), recipe.categories)
    }

    /** Filling a barrel is never planned; emptying one is how an imported fluid is produced. */
    @Test
    fun theParserKeepsTheUnbarrelRecipesOnly() {
        val recipes =
            parse(
                """
                {"fluid":{"water":{"type":"fluid","name":"water"}},
                 "recipe":{
                  "water-barrel":{
                    "type":"recipe","name":"water-barrel","categories":["crafting-with-fluid"],
                    "energy_required":0.2,"subgroup":"fill-barrel",
                    "ingredients":[
                      {"type":"fluid","name":"water","amount":50},
                      {"type":"item","name":"barrel","amount":1}],
                    "results":[{"type":"item","name":"water-barrel","amount":1}]},
                  "empty-water-barrel":{
                    "type":"recipe","name":"empty-water-barrel",
                    "categories":["crafting-with-fluid"],
                    "energy_required":0.2,"subgroup":"empty-barrel",
                    "ingredients":[{"type":"item","name":"water-barrel","amount":1}],
                    "results":[
                      {"type":"fluid","name":"water","amount":50},
                      {"type":"item","name":"barrel","amount":1}]}
                }}
                """,
            )

        assertEquals(
            listOf(
                Recipe(
                    name = "empty-water-barrel",
                    ingredients = mapOf(Material("water-barrel") to 1.0),
                    result = mapOf(water to 50.0, Material("barrel") to 1.0),
                    time = 0.2,
                    categories = setOf(Category.CRAFTING_WITH_FLUID),
                    subgroup = Subgroup("empty-barrel"),
                ),
            ),
            recipes,
        )
    }
}
