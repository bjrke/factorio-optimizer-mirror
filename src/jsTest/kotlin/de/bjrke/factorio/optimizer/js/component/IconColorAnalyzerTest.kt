package de.bjrke.factorio.optimizer.js.component

import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IconColorAnalyzerTest {
    @Test
    fun chromaticMinorityWinsOverGrayMajority() {
        val color =
            dominantIconColor(
                rgba(
                    0x808080ff,
                    0x808080ff,
                    0x808080ff,
                    0x7f7f7fff,
                    0x83816dff,
                    0xff0000ff,
                ),
            )

        assertEquals("oklch(0.628 0.258 29.234)", color?.toCss())
    }

    @Test
    fun similarHuesFormOneDominantCluster() {
        val color =
            dominantIconColor(
                rgba(
                    // Two shades of red total four pixels; three blue pixels would win if each
                    // red shade formed its own cluster.
                    0xff0000ff,
                    0xff0000ff,
                    0xff2000ff,
                    0xff2000ff,
                    0x0000ffff,
                    0x0000ffff,
                    0x0000ffff,
                ),
            )

        val actual = assertNotNull(color)
        assertTrue(actual.hue in 29.0..40.0, "red cluster hue was ${actual.hue}")
    }

    @Test
    fun hueClusterCrossesZeroWithoutSplitting() {
        val color =
            dominantIconColor(
                rgba(
                    0xff0080ff,
                    0xff0080ff,
                    0xff00c0ff,
                    0xff00c0ff,
                    0x0000ffff,
                    0x0000ffff,
                    0x0000ffff,
                ),
            )

        val actual = assertNotNull(color)
        assertTrue(
            actual.hue > 340.0 || actual.hue < 20.0,
            "wrapped red cluster hue was ${actual.hue}",
        )
    }

    @Test
    fun entirelyGrayIconUsesItsDominantGray() {
        val expected = dominantIconColor(rgba(0x404040ff))
        val actual =
            dominantIconColor(
                rgba(
                    0x404040ff,
                    0x404040ff,
                    0x404040ff,
                    0xc0c0c0ff,
                ),
            )

        assertAll(
            { assertEquals(expected?.toCss(), actual?.toCss()) },
            { assertEquals(0.0, actual?.chroma) },
            { assertEquals(0.0, actual?.hue) },
        )
    }

    @Test
    fun transparentPixelsAreIgnored() {
        assertEquals(
            dominantIconColor(rgba(0x808080ff)),
            dominantIconColor(rgba(0xff000000, 0x808080ff)),
        )
    }

    @Test
    fun alphaWeightsProminence() {
        assertEquals(
            dominantIconColor(rgba(0x0000ffff)),
            dominantIconColor(rgba(0xff000080, 0x0000ffff)),
        )
    }

    @Test
    fun noVisiblePixelsMeansNoColor() =
        assertTableOf(
            intArrayOf(),
            rgba(0xff000000),
        ) { pixels ->
            assertNull(dominantIconColor(pixels))
        }
}

/** Packs pixels as 0xRRGGBBAA to keep the test cases readable. */
private fun rgba(vararg pixels: Long): IntArray =
    pixels
        .flatMap { pixel ->
            listOf(
                ((pixel ushr 24) and 0xff).toInt(),
                ((pixel ushr 16) and 0xff).toInt(),
                ((pixel ushr 8) and 0xff).toInt(),
                (pixel and 0xff).toInt(),
            )
        }
        .toIntArray()
