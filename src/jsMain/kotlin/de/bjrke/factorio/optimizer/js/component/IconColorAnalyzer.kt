package de.bjrke.factorio.optimizer.js.component

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Below this OKLCH chroma a pixel is gray; this ignores slight tint noise in gray game art. */
private const val GRAY_CHROMA = 0.04

/** Hues this far apart still belong to one color family despite shading and highlights. */
private const val HUE_CLUSTER_WIDTH = 30.0

/** Lightness width of the histogram bins used only when an icon has no chromatic pixels. */
private const val GRAY_LIGHTNESS_BIN = 0.08

internal data class OklchColor(
    val lightness: Double,
    val chroma: Double,
    val hue: Double,
) {
    fun toCss(): String = "oklch(${lightness.cssNumber()} ${chroma.cssNumber()} ${hue.cssNumber()})"
}

private data class WeightedColor(
    val color: OklchColor,
    val weight: Double,
)

/**
 * Finds the prominent visible color in RGBA pixels. Chromatic pixels win over gray ones; when
 * several color families exist, the family with the greatest alpha-weighted area wins. OKLCH keeps
 * that comparison perceptual, and clustering by hue keeps shaded pixels in the same family.
 */
internal fun dominantIconColor(rgba: IntArray): OklchColor? {
    require(rgba.size % 4 == 0) { "RGBA data must contain four channels per pixel" }
    val colors = visibleColors(rgba)
    val chromatic = colors.filter { it.color.chroma >= GRAY_CHROMA }
    return if (chromatic.isNotEmpty()) dominantChromatic(chromatic) else dominantGray(colors)
}

private fun visibleColors(rgba: IntArray): List<WeightedColor> = buildList {
    for (index in rgba.indices step 4) {
        val alpha = rgba[index + 3]
        if (alpha == 0) continue
        add(
            WeightedColor(
                rgbToOklch(rgba[index], rgba[index + 1], rgba[index + 2]),
                alpha / 255.0,
            ),
        )
    }
}

private fun dominantChromatic(colors: List<WeightedColor>): OklchColor? =
    circularHueClusters(colors.sortedBy { it.color.hue })
        .maxByOrNull { cluster -> cluster.sumOf { it.weight } }
        ?.representative()

/**
 * Cuts the hue circle at its largest gap before clustering, so a red family around 0°/360° is not
 * split merely because it crosses the numeric boundary. Limiting each cluster's total width stops
 * chains of small gaps from merging unrelated colors around the whole circle.
 */
private fun circularHueClusters(sorted: List<WeightedColor>): List<List<WeightedColor>> {
    if (sorted.isEmpty()) return emptyList()
    if (sorted.size == 1) return listOf(sorted)
    val gaps =
        sorted.indices.map { index ->
            val next = (index + 1) % sorted.size
            val gap =
                if (next == 0) {
                    sorted.first().color.hue + 360.0 - sorted.last().color.hue
                } else {
                    sorted[next].color.hue - sorted[index].color.hue
                }
            index to gap
        }
    val start = ((gaps.maxByOrNull { it.second }?.first ?: 0) + 1) % sorted.size
    val ordered =
        List(sorted.size) { offset ->
            val index = start + offset
            val original = sorted[index % sorted.size]
            val hue = original.color.hue + 360.0 * (index / sorted.size)
            original.copy(color = original.color.copy(hue = hue))
        }

    return buildList {
        var cluster = mutableListOf<WeightedColor>()
        ordered.forEach { color ->
            if (
                cluster.isNotEmpty() &&
                    color.color.hue - cluster.first().color.hue > HUE_CLUSTER_WIDTH
            ) {
                add(cluster)
                cluster = mutableListOf()
            }
            cluster += color
        }
        if (cluster.isNotEmpty()) add(cluster)
    }
}

private fun dominantGray(colors: List<WeightedColor>): OklchColor? {
    if (colors.isEmpty()) return null
    val dominant =
        colors
            .groupBy { floor(it.color.lightness / GRAY_LIGHTNESS_BIN).toInt() }
            .maxByOrNull { (_, cluster) -> cluster.sumOf { it.weight } }
            ?.value ?: return null
    val totalWeight = dominant.sumOf { it.weight }
    val lightness = dominant.sumOf { it.weight * it.color.lightness } / totalWeight
    return OklchColor(lightness, chroma = 0.0, hue = 0.0)
}

private fun List<WeightedColor>.representative(): OklchColor {
    val totalWeight = sumOf { it.weight }
    val lightness = sumOf { it.weight * it.color.lightness } / totalWeight
    val chroma = sumOf { it.weight * it.color.chroma } / totalWeight
    val x = sumOf { it.weight * cos(it.color.hue * PI / 180.0) }
    val y = sumOf { it.weight * sin(it.color.hue * PI / 180.0) }
    return OklchColor(lightness, chroma, hueDegrees(x, y))
}

/** Converts one sRGB pixel to OKLCH using the CSS Color 4 reference transform. */
private fun rgbToOklch(red: Int, green: Int, blue: Int): OklchColor {
    val r = linearChannel(red)
    val g = linearChannel(green)
    val b = linearChannel(blue)

    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)

    val lightness = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
    val a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    val bAxis = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    return OklchColor(lightness, sqrt(a * a + bAxis * bAxis), hueDegrees(a, bAxis))
}

private fun linearChannel(channel: Int): Double {
    val value = channel / 255.0
    return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
}

private fun hueDegrees(x: Double, y: Double): Double {
    val hue = atan2(y, x) * 180.0 / PI
    return if (hue < 0.0) hue + 360.0 else hue
}

private fun Double.cssNumber(): Double = (this * 1000.0).roundToInt() / 1000.0
