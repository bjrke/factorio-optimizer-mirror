package de.bjrke.factorio.optimizer.js.component

import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FlowColorTest {
    @Test
    fun grayAndLowChromaIconsReceiveVisiblyDistinctColors() =
        assertTableOf(
            "oklch(0.45 0 0)" to "oklch(0.8 0 0)",
            "oklch(0.45 0.01 80)" to "oklch(0.8 0.03 80)",
            "oklch(0.45 0 0)" to "oklch(0.8 0.03 80)",
        ) { (first, second) ->
            val colors =
                flowColors(
                    listOf("first", "second"),
                    mapOf("first" to first, "second" to second),
                )
            assertPanelSafeAndDistinct(colors.values.map { it.core })
        }

    @Test
    fun similarChromaticIconsKeepTheirMaterialHue() {
        val green = "oklch(0.7 0.17 142.495)"
        val colors =
            flowColors(
                listOf("electronic-circuit", "advanced-circuit"),
                mapOf("electronic-circuit" to green, "advanced-circuit" to green),
            )
        val circuit = colors.getValue("electronic-circuit").core
        val advanced = colors.getValue("advanced-circuit").core

        assertAll(
            { assertPanelSafeAndDistinct(listOf(circuit, advanced)) },
            { assertEquals(142.495, circuit.hue, TOLERANCE) },
            { assertEquals(142.495, advanced.hue, TOLERANCE) },
            { assertNotEquals(circuit, advanced) },
        )
    }

    @Test
    fun distinctChromaticIconHuesArePreserved() =
        assertTableOf(
            Triple("red", 29.234, 0.628),
            Triple("green", 142.495, 0.65),
            Triple("blue", 264.052, 0.55),
        ) { (name, hue, lightness) ->
            val colors =
                flowColors(
                    listOf("red", "green", "blue"),
                    mapOf(
                        "red" to "oklch(0.628 0.258 29.234)",
                        "green" to "oklch(0.7 0.17 142.495)",
                        "blue" to "oklch(0.45 0.2 264.052)",
                    ),
                )
            val core = colors.getValue(name).core
            assertAll(
                { assertEquals(hue, core.hue, TOLERANCE) },
                { assertEquals(lightness, core.lightness, TOLERANCE) },
            )
        }

    @Test
    fun resultsAreSortedDeterministicAndOrderIndependent() {
        val names = listOf("steel-plate", "iron-plate", "copper-plate", "plastic-bar")
        val icons =
            mapOf(
                "steel-plate" to "oklch(0.628 0.258 29.234)",
                "iron-plate" to null,
                "copper-plate" to "oklch(0.628 0.258 29.234)",
            )
        val expected = flowColors(names, icons)
        val reversedIcons = icons.entries.reversed().associate { it.key to it.value }
        val actual = flowColors(names.reversed() + names.first(), reversedIcons)

        assertAll(
            { assertEquals(expected, actual) },
            { assertEquals(names.sorted(), expected.keys.toList()) },
        )
    }

    @Test
    fun nullAndUnparseableColorsUseDeterministicHighContrastFallback() =
        assertTableOf<String?>(
            null,
            "",
            "rgb(1, 2, 3)",
            "oklch(0.6 nope 30)",
            "oklch(1.2 0.2 30)",
            "oklch(0.6 -0.1 30)",
            "oklch(NaN 0.2 30)",
        ) { css ->
            val color =
                flowColors(listOf("material"), mapOf("material" to css)).getValue("material").core
            assertEquals(OklchColor(0.62, 0.18, 29.0), color)
        }

    @Test
    fun simultaneousMissingColorsUseDistinctFallbacks() {
        val names = listOf("g", "f", "e", "d", "c", "b", "a")
        val missing = flowColors(names)
        val explicitNulls = flowColors(names, names.associateWith { null })

        assertAll(
            { assertEquals(missing, explicitNulls) },
            { assertPanelSafeAndDistinct(missing.values.map { it.core }) },
        )
    }

    @Test
    fun casingAdaptsToLightAndDarkPanels() {
        val color = flowColors(listOf("material")).getValue("material")

        assertAll(
            {
                assertEquals(
                    "light-dark(oklch(0.16 0 0), oklch(0.98 0 0))",
                    color.casing,
                )
            },
            { assertTrue(color.core.lightness in 0.55..0.65) },
            { assertTrue(color.core.chroma >= 0.12) },
        )
    }
}

private fun assertPanelSafeAndDistinct(colors: List<OklchColor>) {
    val closePairs =
        colors.indices.flatMap { first ->
            (first + 1 until colors.size).mapNotNull { second ->
                if (colorDistance(colors[first], colors[second]) < 0.12) {
                    first to second
                } else {
                    null
                }
            }
        }
    assertAll(
        { assertEquals(colors.size, colors.distinct().size) },
        { assertEquals(emptyList(), closePairs) },
        { assertEquals(emptyList(), colors.filter { it.chroma < 0.12 }) },
        { assertEquals(emptyList(), colors.filterNot { it.lightness in 0.50..0.70 }) },
    )
}

private fun colorDistance(first: OklchColor, second: OklchColor): Double {
    val firstAngle = first.hue * PI / 180.0
    val secondAngle = second.hue * PI / 180.0
    val a = first.chroma * cos(firstAngle) - second.chroma * cos(secondAngle)
    val b = first.chroma * sin(firstAngle) - second.chroma * sin(secondAngle)
    val lightness = first.lightness - second.lightness
    return sqrt(lightness * lightness + a * a + b * b)
}
