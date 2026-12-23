package de.bjrke.factorio.optimizer.js.component

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val MIN_ICON_CHROMA = 0.04
private const val MIN_CORE_CHROMA = 0.12
private const val MAX_CORE_CHROMA = 0.2
private const val MIN_PANEL_LIGHTNESS = 0.55
private const val MAX_PANEL_LIGHTNESS = 0.65
private const val MIN_VISIBLE_DISTANCE = 0.12

private val LIGHTNESS_STEPS = listOf(0.50, 0.60, 0.70)
private val CHROMA_STEPS = listOf(MIN_CORE_CHROMA, MAX_CORE_CHROMA, 0.28)

/** Six high-chroma, mid-lightness hues keep missing icon colors visible on either panel theme. */
private val FALLBACK_COLORS =
    listOf(
        OklchColor(0.62, 0.18, 29.0),
        OklchColor(0.62, 0.16, 142.0),
        OklchColor(0.62, 0.18, 264.0),
        OklchColor(0.62, 0.16, 78.0),
        OklchColor(0.62, 0.16, 195.0),
        OklchColor(0.62, 0.18, 330.0),
    )

private val OKLCH_CSS = Regex("""oklch\(\s*(\S+)\s+(\S+)\s+(\S+)\s*\)""")

/**
 * CSS for a wide outline beneath [FlowColor.core]: near-black on light panels and near-white on
 * dark panels. The root's `color-scheme: light dark` makes `light-dark()` follow the panel theme.
 */
internal const val FLOW_CASING_CSS = "light-dark(oklch(0.16 0 0), oklch(0.98 0 0))"

/** A panel-safe curve core and its recommended wide casing for CSS strokes. */
internal data class FlowColor(
    val core: OklchColor,
    val casing: String,
)

/**
 * Assigns deterministic, perceptually distinct OKLCH colors to simultaneous materials. Names are
 * sorted before collision resolution, so entity order cannot change the result. Chromatic icon hues
 * survive collision adjustments; only lightness and chroma change. Gray icons and missing or
 * invalid CSS use deterministic fallbacks. The casing keeps adjusted shades readable on either
 * panel theme.
 */
internal fun flowColors(
    materialNames: Iterable<String>,
    iconColors: Map<String, String?> = emptyMap(),
): Map<String, FlowColor> {
    val assigned = mutableListOf<OklchColor>()
    return materialNames.distinct().sorted().associateWith { name ->
        val base = baseColor(iconColors[name], assigned.size)
        val core = distinctColor(base, assigned)
        assigned += core
        FlowColor(core, FLOW_CASING_CSS)
    }
}

private fun baseColor(css: String?, index: Int): OklchColor {
    val icon = parseOklch(css)
    val fallback = FALLBACK_COLORS[index % FALLBACK_COLORS.size]
    return when {
        icon == null -> fallback
        icon.chroma < MIN_ICON_CHROMA ->
            fallback.copy(
                lightness = icon.lightness.coerceIn(MIN_PANEL_LIGHTNESS, MAX_PANEL_LIGHTNESS),
            )
        else ->
            icon.copy(
                lightness = icon.lightness.coerceIn(MIN_PANEL_LIGHTNESS, MAX_PANEL_LIGHTNESS),
                chroma = icon.chroma.coerceIn(MIN_CORE_CHROMA, MAX_CORE_CHROMA),
            )
    }
}

private fun parseOklch(css: String?): OklchColor? {
    val match = OKLCH_CSS.matchEntire(css?.trim() ?: return null) ?: return null
    val values = match.groupValues.drop(1).map { it.toDoubleOrNull() ?: return null }
    if (values.any { !it.isFinite() }) return null
    val lightness = values[0]
    val chroma = values[1]
    val hue = values[2]
    if (lightness !in 0.0..1.0 || chroma < 0.0) return null
    return OklchColor(lightness, chroma, (hue % 360.0 + 360.0) % 360.0)
}

/** Uses the first separated candidate, or the most separated one when the palette is crowded. */
private fun distinctColor(base: OklchColor, assigned: List<OklchColor>): OklchColor {
    val candidates =
        listOf(base) +
            LIGHTNESS_STEPS.flatMap { lightness ->
                CHROMA_STEPS.map { chroma -> base.copy(lightness = lightness, chroma = chroma) }
            }
    return candidates.firstOrNull { candidate ->
        assigned.all { colorDistance(candidate, it) >= MIN_VISIBLE_DISTANCE }
    }
        ?: candidates.maxByOrNull { candidate ->
            assigned.minOfOrNull { colorDistance(candidate, it) } ?: Double.MAX_VALUE
        }
        ?: base
}

/** Euclidean OKLab distance: lightness plus the two chroma axes, unlike a bare hue difference. */
private fun colorDistance(first: OklchColor, second: OklchColor): Double {
    val firstAngle = first.hue * PI / 180.0
    val secondAngle = second.hue * PI / 180.0
    val a = first.chroma * cos(firstAngle) - second.chroma * cos(secondAngle)
    val b = first.chroma * sin(firstAngle) - second.chroma * sin(secondAngle)
    val lightness = first.lightness - second.lightness
    return sqrt(lightness * lightness + a * a + b * b)
}
