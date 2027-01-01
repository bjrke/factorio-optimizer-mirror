package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironOreMiningRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateSmeltingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.optimizationResult
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.solidFuelFromLightOilRecipe
import de.bjrke.factorio.optimizer.common.fixtures.testLogistics
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import de.bjrke.factorio.optimizer.js.component.fixtures.OptimizationResultTestBase
import de.bjrke.test.TestingLibrary
import de.bjrke.test.assertAll
import de.bjrke.test.normalizedColor
import de.bjrke.test.screen
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import web.cssom.Display
import web.cssom.LineStyle
import web.cssom.Visibility
import web.cssom.functions.rgb
import web.cssom.getComputedStyle
import web.cssom.hidden
import web.cssom.inlineBlock
import web.cssom.solid
import web.cssom.visible
import web.dom.Element

/** What the result block renders: the boxes, the material rows, the order and the icons. */
class OptimizationResultPresenterTest :
    OptimizationResultTestBase(), GameCtxTestMixin by BaseGameCtxTest() {

    @Test
    fun recipeWithoutIngredientsRendersTheFactoryOutputAndLogisticsInputs() {
        val result = optimizationResult(ironOreMiningRecipe, Factory.ELECTRIC_MINING_DRILL)

        val rendered = renderResult(result)

        // factory amount, output amount and the output's belt (a drill needs no inserter)
        assertEquals(3, rendered.container.querySelectorAll("input[type=number]").length)
    }

    @Test
    fun recipeWithIngredientsRendersIngredientAndOutputInputs() {
        val result = optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1)

        val rendered = renderResult(result)

        // factory amount; then per material row the amount plus its belt and inserter counts
        assertEquals(7, rendered.container.querySelectorAll("input[type=number]").length)
    }

    @Test
    fun solidIngredientAndOutputShowBeltAndInserterCounts() {
        val result = optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1)

        renderResult(result)

        // one belt/inserter indicator for the ingredient and one of each for the output
        assertEquals(2, screen.getAllByTitle("belts").size)
        assertEquals(2, screen.getAllByTitle("inserters").size)
    }

    @Test
    fun eachMaterialIsGroupedInABorderedBox() {
        val rendered =
            renderResult(
                optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1),
            )

        val groups = materialGroups(rendered.container)
        // one box for the ingredient and one for the output
        assertEquals(2, groups.length)
        for (index in 0 until groups.length) {
            assertEquals(
                LineStyle.solid,
                getComputedStyle(groups.item(index)!!).borderTopStyle,
                "group $index is not boxed",
            )
        }
    }

    @Test
    fun themedFactoryBlocksAndGroupBoxesKeepTheirBackgroundAndBorder() {
        val rendered =
            renderResult(
                optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1),
            )

        val block = rendered.container.querySelector(":scope > div")!!
        val group = materialGroups(rendered.container).item(0)!!

        // the colours come from theme tokens; the light fallbacks must still resolve on the bare
        // test page, which defines no stylesheet tokens
        assertAll(
            {
                assertNotEquals(
                    normalizedColor(rgb(0, 0, 0, 0.0)),
                    getComputedStyle(block).backgroundColor,
                )
            },
            {
                assertNotEquals(
                    normalizedColor(rgb(0, 0, 0, 0.0)),
                    getComputedStyle(group).borderTopColor,
                )
            },
        )
    }

    @Test
    fun factoryBlockChangesFromFallbackToIconTint(): dynamic =
        iconColorCss(gear.prototypeName).then {
            val rendered =
                renderResult(
                    optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1),
                )
            val block = rendered.container.querySelector(":scope > div")!!
            val fallback = getComputedStyle(block).backgroundColor

            TestingLibrary.waitFor(
                {
                    val background = getComputedStyle(block).backgroundColor
                    assertNotEquals(fallback, background)
                    background
                },
            )
        }

    @Test
    fun theFactoryAndRecipeAreBoxedTogetherInTheRow() {
        renderResult(optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1))

        // the factory icon hangs in an <a> inside the factory group box
        val box =
            screen
                .getByTitle(Factory.ASSEMBLING_MACHINE_1.identifier)
                .parentElement!!
                .parentElement!!

        assertAll(
            { assertEquals(LineStyle.solid, getComputedStyle(box).borderTopStyle) },
            { assertEquals(Display.inlineBlock, getComputedStyle(box).display) },
        )
    }

    @Test
    fun ingredientsComeBeforeTheFactoryAndOutputsAfterIt() {
        val rendered =
            renderResult(
                optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1),
            )

        val titles = imageTitles(rendered.container)
        val ingredient = titles.indexOf(ironPlate.name)
        val factory = titles.indexOf(Factory.ASSEMBLING_MACHINE_1.identifier)
        // the recipe icon shares the output material's title, so the output column is the last
        // match
        val output = titles.lastIndexOf(gear.name)

        assertAll(
            {
                assertContains(
                    0 until factory,
                    ingredient,
                    "ingredient at $ingredient, factory at $factory",
                )
            },
            { assertTrue(factory < output, "factory at $factory, output at $output") },
        )
    }

    @Test
    fun theMaterialPickerIsReplacedByMiddleClicks() {
        val rendered =
            renderResult(
                optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1),
            )

        assertEquals(0, rendered.container.querySelectorAll("button").length)
    }

    @Test
    fun fluidIngredientsShowAPumpAndAPipeMarker() {
        val calculator = LogisticsCalculator(testLogistics)

        renderResult(
            optimizationResult(solidFuelFromLightOilRecipe, Factory.CHEMICAL_PLANT),
            calculator,
        )

        // the fluid ingredient gets a pump + pipe, the solid output a belt + inserter
        assertEquals(1, screen.getAllByTitle("pumps").size)
        assertEquals(1, screen.getAllByTitle("pipe").size)
        assertEquals(1, screen.getAllByTitle("belts").size)
        assertEquals(1, screen.getAllByTitle("inserters").size)
    }

    private val importRecipe =
        Recipe(
            name = ironPlate.name,
            ingredients = emptyMap(),
            result = mapOf(ironPlate to 1.0),
            time = 1.0,
            categories = setOf(Category.IMPORT),
        )

    private fun resultWithImport() =
        optimizationResult(
            production(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1),
            production(importRecipe, Factory.NO_FACTORY),
        )

    @Test
    fun everyBuiltRowOffersAnExclusionCheckbox() {
        val gears = production(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1)
        val plates = production(ironPlateSmeltingRecipe, Factory.ELECTRIC_FURNACE)
        renderResult(optimizationResult(gears, plates))

        val checkbox = exclusionCheckbox("Exclude ${ironPlate.name} from the blueprint")

        assertAll(
            { assertEquals(false, checkbox.checked) },
            { assertEquals(false, checkbox.disabled) },
            { assertEquals(Visibility.visible, getComputedStyle(checkbox).visibility) },
        )
    }

    @Test
    fun anExtractedRowKeepsAHiddenExclusionCheckbox() {
        val gears = production(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1)
        val ore = production(ironOreMiningRecipe, Factory.ELECTRIC_MINING_DRILL)
        renderResult(optimizationResult(gears, ore), extractedMaterials = setOf(ironOre))

        val checkbox =
            exclusionCheckbox(
                "${ironOre.name} is extracted from the map, so there is nothing to exclude",
            )

        assertAll(
            { assertTrue(checkbox.disabled) },
            { assertEquals(false, checkbox.checked) },
            { assertEquals(Visibility.hidden, getComputedStyle(checkbox).visibility) },
        )
    }

    /** A fluid only a barrel supplies cannot be excluded either, so its row keeps a hidden box. */
    @Test
    fun aBarrelledFluidRowKeepsAHiddenExclusionCheckbox() {
        val gears = production(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1)
        val ore = production(ironOreMiningRecipe, Factory.ELECTRIC_MINING_DRILL)
        renderResult(optimizationResult(ore, gears), barrelledFluids = setOf(gear))

        val checkbox =
            exclusionCheckbox(
                "${gear.name} can only be unbarrelled from an imported barrel, " +
                    "so there is nothing to exclude",
            )

        assertAll(
            { assertTrue(checkbox.disabled) },
            { assertEquals(false, checkbox.checked) },
            { assertEquals(Visibility.hidden, getComputedStyle(checkbox).visibility) },
        )
    }

    @Test
    fun theTargetRowKeepsAHiddenExclusionCheckbox() {
        renderResult(optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1))

        val checkbox = exclusionCheckbox("The target cannot be excluded from the blueprint")

        assertAll(
            { assertTrue(checkbox.disabled) },
            { assertEquals(false, checkbox.checked) },
            { assertEquals(Visibility.hidden, getComputedStyle(checkbox).visibility) },
        )
    }

    @Test
    fun aPlainImportRowKeepsAHiddenExclusionCheckbox() {
        renderResult(resultWithImport())

        val checkbox =
            exclusionCheckbox(
                "${ironPlate.name} is already imported, so there is nothing to exclude",
            )

        assertAll(
            { assertTrue(checkbox.disabled) },
            { assertEquals(false, checkbox.checked) },
            { assertEquals(Visibility.hidden, getComputedStyle(checkbox).visibility) },
        )
    }

    @Test
    fun anInterplanetaryImportShowsTheCargoLandingPad() {
        val rendered = renderResult(resultWithImport(), producesMaterial = { false })

        assertContains(imageTitles(rendered.container), "cargo-landing-pad")
    }

    @Test
    fun anInterplanetaryImportOnASpacePlatformShowsTheHub() {
        val rendered =
            renderResult(resultWithImport(), surface = Surface.SPACE, producesMaterial = { false })

        assertContains(imageTitles(rendered.container), "space-platform-hub")
    }

    @Test
    fun anImportTheSurfaceCanProduceKeepsTheInfinityChest() {
        val rendered = renderResult(resultWithImport())

        assertContains(imageTitles(rendered.container), Factory.NO_FACTORY.identifier)
    }

    @Test
    fun anExcludedImportRowShowsACheckedCheckbox() {
        renderResult(resultWithImport(), excludedMaterials = setOf(ironPlate))

        val checkbox = exclusionCheckbox("Include ${ironPlate.name} in the blueprint")

        assertEquals(true, checkbox.checked)
    }

    @Test
    fun anExcludedMaterialWithoutARowKeepsACheckedCheckbox() {
        renderResult(
            optimizationResult(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1),
            excludedMaterials = setOf(ironPlate),
        )

        val checkbox = exclusionCheckbox("Include ${ironPlate.name} in the blueprint")

        assertEquals(true, checkbox.checked)
    }

    @Test
    fun aRowKeepsItsPlaceWhenItsPlanRowTurnsIntoAnImport() {
        val rendered = renderResult(rowOrderResult(circuitImport = false))
        assertEquals(
            listOf(
                Factory.ASSEMBLING_MACHINE_2.identifier,
                Factory.ASSEMBLING_MACHINE_1.identifier,
                Factory.ELECTRIC_FURNACE.identifier,
            ),
            factoryOrder(rendered.container),
        )

        rendered.rerender(resultElement(rowOrderResult(circuitImport = true)))

        // the material keeps its alphabetical slot even though the row is now an import
        assertEquals(
            listOf(
                Factory.NO_FACTORY.identifier,
                Factory.ASSEMBLING_MACHINE_1.identifier,
                Factory.ELECTRIC_FURNACE.identifier,
            ),
            factoryOrder(rendered.container),
        )
    }

    private fun rowOrderResult(circuitImport: Boolean): OptimizationResult {
        val circuitRecipe = if (circuitImport) circuitImportRecipe else electronicCircuitRecipe
        val circuitFactory = if (circuitImport) Factory.NO_FACTORY else Factory.ASSEMBLING_MACHINE_2
        return optimizationResult(
            production(ironGearWheelRecipe, Factory.ASSEMBLING_MACHINE_1),
            production(ironPlateSmeltingRecipe, Factory.ELECTRIC_FURNACE),
            production(circuitRecipe, circuitFactory),
        )
    }

    private val circuitImportRecipe =
        Recipe(
            name = electronicCircuit.name,
            ingredients = emptyMap(),
            result = mapOf(electronicCircuit to 1.0),
            time = 1.0,
            categories = setOf(Category.IMPORT),
        )

    /** The row order as the factory icons render it. */
    private fun factoryOrder(container: Element): List<String?> {
        val identifiers =
            listOf(
                    Factory.ASSEMBLING_MACHINE_1,
                    Factory.ASSEMBLING_MACHINE_2,
                    Factory.ELECTRIC_FURNACE,
                    Factory.NO_FACTORY,
                )
                .map { it.identifier }
        return imageTitles(container).filter { it in identifiers }
    }
}
