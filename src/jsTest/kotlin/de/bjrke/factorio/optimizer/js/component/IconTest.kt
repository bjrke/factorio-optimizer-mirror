package de.bjrke.factorio.optimizer.js.component

import de.bjrke.test.ComponentTest
import de.bjrke.test.RenderResult
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import de.bjrke.test.normalizedTransform
import de.bjrke.test.render
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import react.FC
import react.Props
import react.create
import web.cssom.constants.none
import web.cssom.functions.matrix
import web.cssom.getComputedStyle
import web.cssom.px
import web.dom.Element

private external interface IconHostProps : Props {
    var name: String
    var size: Int?
    var alt: String?
    var title: String?
    var width: Double?
    var height: Double?
    var rotation: Int?
    var flipHorizontal: Boolean?
}

private val iconHost =
    FC<IconHostProps>("iconHost") { props ->
        icon(props.name) {
            size = props.size
            alt = props.alt
            title = props.title
            width = props.width
            height = props.height
            rotation = props.rotation
            flipHorizontal = props.flipHorizontal
        }
    }

private fun RenderResult.images(): List<Element> {
    val nodes = container.querySelectorAll("img")
    return (0 until nodes.length).mapNotNull { nodes.item(it) }
}

private fun RenderResult.sources() = images().map { it.getAttribute("src") }

class IconTest : ComponentTest() {
    private fun renderIcon(
        name: String,
        size: Int? = null,
        alt: String? = null,
        title: String? = null,
        width: Double? = null,
        height: Double? = null,
        rotation: Int? = null,
        flipHorizontal: Boolean? = null,
    ) =
        render(
            iconHost.create {
                this.name = name
                this.size = size
                this.alt = alt
                this.title = title
                this.width = width
                this.height = height
                this.rotation = rotation
                this.flipHorizontal = flipHorizontal
            },
        )

    @Test
    fun plainMaterialRendersASingleImage() {
        val result = renderIcon("iron-gear-wheel")

        assertAll(
            { assertEquals(listOf("icons/iron-gear-wheel.png"), result.sources()) },
            { assertEquals("iron-gear-wheel", result.images().single().getAttribute("title")) },
        )
    }

    @Test
    fun prototypeNamesWithADifferentIconFileAreMapped() =
        assertTableOf(
            "stone-wall" to "wall",
            "raw-fish" to "fish",
            "asteroid-collection" to "asteroid-collector",
            "space-age" to "factorio-space-age-logo-11tiles",
            "fluoroketone" to "fluoroketone-hot",
            "barrel" to "empty-barrel",
            "heat-exchanger" to "heat-boiler",
            "capture-robot-rocket" to "capture-bot",
            "landing-pad-unloading-bay" to "cargo-unloading-bay",
        ) { (name, file) ->
            assertEquals(listOf("icons/$file.png"), renderIcon(name).sources())
        }

    /** The dump has no barrelled-fluid icon, so the UI draws the fluid inside a barrel. */
    @Test
    fun aBarrelledFluidShowsItsFluidInsideTheBarrel() =
        assertTableOf(
            "crude-oil-barrel" to "crude-oil",
            // the unbarrel recipe shows the same pair
            "empty-crude-oil-barrel" to "crude-oil",
        ) { (name, fluid) ->
            assertEquals(
                listOf("icons/barrel-fill.png", "icons/$fluid.png"),
                renderIcon(name).sources(),
            )
        }

    @Test
    fun theAltTextCanOverrideThePrototypeName() {
        val image = renderIcon("space-age", alt = "Space Age").images().single()

        assertAll(
            { assertEquals("Space Age", image.getAttribute("alt")) },
            { assertEquals("Space Age", image.getAttribute("title")) },
        )
    }

    @Test
    fun recyclingRecipeIsComposedOfTheRecyclingLayers() {
        val result = renderIcon("iron-gear-wheel-recycling")

        assertAll(
            {
                assertEquals(
                    listOf(
                        "icons/recycling.png",
                        "icons/iron-gear-wheel.png",
                        "icons/recycling-top.png",
                    ),
                    result.sources(),
                )
            },
            {
                assertEquals(
                    "iron-gear-wheel-recycling",
                    result.container.querySelector("span")?.getAttribute("title"),
                )
            },
        )
    }

    @Test
    fun recyclingRecipeMapsTheRecycledItemName() {
        val result = renderIcon("raw-fish-recycling")

        assertEquals(
            listOf("icons/recycling.png", "icons/fish.png", "icons/recycling-top.png"),
            result.sources(),
        )
    }

    @Test
    fun spoilingRecipeShowsTheItemWithASpoilageBadge() {
        val result = renderIcon("raw-fish-spoiling")

        assertEquals(listOf("icons/fish.png", "icons/spoilage.png"), result.sources())
    }

    @Test
    fun anExplicitTitleReplacesThePrototypeName() {
        val plain = renderIcon("space-age", alt = "Space Age", title = "#1 at (0, 0)\nrecipe: x")
        val layered = renderIcon("scrap-recycling", title = "#2 at (1, 0)")

        assertAll(
            { assertEquals("Space Age", plain.images().single().getAttribute("alt")) },
            {
                assertEquals(
                    "#1 at (0, 0)\nrecipe: x",
                    plain.images().single().getAttribute("title"),
                )
            },
            {
                assertEquals(
                    "#2 at (1, 0)",
                    layered.container.querySelector("span")?.getAttribute("title"),
                )
            },
        )
    }

    @Test
    fun sizeControlsTheRenderedDimensions() {
        val plain = renderIcon("iron-gear-wheel", size = 64)
        val layered = renderIcon("scrap-recycling", size = 100)

        assertAll(
            { assertEquals("64", plain.images().single().getAttribute("width")) },
            {
                assertEquals(
                    100.px,
                    getComputedStyle(assertNotNull(layered.container.querySelector("span"))).width,
                )
            },
            // the recycled item is scaled to 0.6 of the icon size
            { assertEquals(60.px, getComputedStyle(layered.images()[1]).width) },
        )
    }

    @Test
    fun explicitWidthAndHeightAllowNonSquareIcons() {
        val single = renderIcon("iron-gear-wheel", size = 64, width = 48.0, height = 24.0)
        val layered = renderIcon("scrap-recycling", width = 60.0, height = 20.0)

        assertAll(
            { assertEquals("48", single.images().single().getAttribute("width")) },
            { assertEquals("24", single.images().single().getAttribute("height")) },
            {
                assertEquals(
                    60.px,
                    getComputedStyle(assertNotNull(layered.container.querySelector("span"))).width,
                )
            },
            // the recycled item layer keeps the 0.6 scale in both dimensions
            { assertEquals(36.px, getComputedStyle(layered.images()[1]).width) },
        )
    }

    @Test
    fun rotationTurnsTheIconClockwise() {
        val rotated = renderIcon("transport-belt", rotation = 90)

        assertEquals(
            normalizedTransform(matrix(0.0, 1.0, -1.0, 0.0, 0.0, 0.0)),
            getComputedStyle(rotated.images().single()).transform,
        )
    }

    @Test
    fun flipHorizontalMirrorsTheIconAcrossTheVerticalAxis() {
        val mirrored = renderIcon("inserter", flipHorizontal = true)

        assertEquals(
            normalizedTransform(matrix(-1.0, 0.0, 0.0, 1.0, 0.0, 0.0)),
            getComputedStyle(mirrored.images().single()).transform,
        )
    }

    @Test
    fun anUprightIconIsNotTransformed() {
        val plain = renderIcon("transport-belt")

        assertEquals(none, getComputedStyle(plain.images().single()).transform)
    }
}
