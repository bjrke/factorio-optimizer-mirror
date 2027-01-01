package de.bjrke.factorio.optimizer.js.component.fixtures

import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.calculator
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import de.bjrke.factorio.optimizer.js.component.optimizationResult
import de.bjrke.test.ComponentTest
import de.bjrke.test.MouseDownOptions
import de.bjrke.test.render
import de.bjrke.test.screen
import react.create
import web.dom.Element
import web.html.HTMLInputElement

/**
 * Shared render and result helpers for component suites that capture per-test callbacks. The class
 * stays public because its subclasses are public and Kotlin rejects a public subtype of an internal
 * base.
 */
abstract class OptimizationResultTestBase : ComponentTest() {
    protected val normalizedTo = mutableListOf<Double>()
    protected val changedMaterials = mutableListOf<Material>()
    protected val changedExclusions = mutableListOf<Pair<Material, Boolean>>()

    protected val logistics = calculator()

    protected fun resultElement(
        result: OptimizationResult,
        calculator: LogisticsCalculator = logistics,
        normalizeTarget: Double = 1.0,
        excludedMaterials: Set<Material> = emptySet(),
        extractedMaterials: Set<Material> = emptySet(),
        barrelledFluids: Set<Material> = emptySet(),
        surface: Surface = Surface.NAUVIS,
        spaceAge: Boolean = true,
        producesMaterial: (Material) -> Boolean = { true },
    ) = optimizationResult.create {
        optimizationResult = result
        logistics = calculator
        this.normalizeTarget = normalizeTarget
        this.excludedMaterials = excludedMaterials
        this.extractedMaterials = extractedMaterials
        this.barrelledFluids = barrelledFluids
        this.surface = surface
        this.spaceAge = spaceAge
        this.producesMaterial = producesMaterial
        changeMaterial = { changedMaterials += it }
        changeNormalizeTo = { normalizedTo += it }
        editNormalizeTo = { normalizedTo += it }
        setExcluded = { material, excluded -> changedExclusions += material to excluded }
    }

    protected fun renderResult(
        result: OptimizationResult,
        calculator: LogisticsCalculator = logistics,
        normalizeTarget: Double = 1.0,
        excludedMaterials: Set<Material> = emptySet(),
        extractedMaterials: Set<Material> = emptySet(),
        barrelledFluids: Set<Material> = emptySet(),
        surface: Surface = Surface.NAUVIS,
        spaceAge: Boolean = true,
        producesMaterial: (Material) -> Boolean = { true },
    ) =
        render(
            resultElement(
                result,
                calculator,
                normalizeTarget,
                excludedMaterials,
                extractedMaterials,
                barrelledFluids,
                surface,
                spaceAge,
                producesMaterial,
            ),
        )

    protected fun blockWidths(container: Element): List<Double> {
        val blocks = container.querySelectorAll(":scope > div")
        return (0 until blocks.length).map { blocks.item(it)!!.getBoundingClientRect().width }
    }

    /** The bordered group boxes: `block > column > material group`. */
    protected fun materialGroups(container: Element) =
        container.querySelectorAll(":scope > div > div > div")

    protected fun imageTitles(container: Element): List<String?> {
        val images = container.querySelectorAll("img")
        return (0 until images.length).map { images.item(it)!!.getAttribute("title") }
    }

    /** `{ button: 1 }` as expected by `fireEvent.mouseDown` for the middle button. */
    protected fun middleButton(): MouseDownOptions = MouseDownOptions(button = 1)

    protected fun firstBeltInput(): HTMLInputElement =
        screen.getAllByTitle("belts").first() as HTMLInputElement

    /** The exclusion box under [title]; the title sits on its wrapper, which outlives hiding. */
    protected fun exclusionCheckbox(title: String): HTMLInputElement =
        screen.getByTitle(title).querySelector("input") as HTMLInputElement

    protected fun beltInput(index: Int): Double =
        (screen.getAllByTitle("belts")[index] as HTMLInputElement).value.toDouble()

    protected fun inserterInput(index: Int): Double =
        (screen.getAllByTitle("inserters")[index] as HTMLInputElement).value.toDouble()
}
