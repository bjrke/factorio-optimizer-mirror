package de.bjrke.factorio.optimizer.js.component

import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class IconColorTest {
    @Test
    fun pngColorsAreLoadedAndCached(): dynamic {
        val iron = iconColorCss("iron-gear-wheel")
        val copper = iconColorCss("copper-plate")
        return iron.flatThen { ironColor ->
            copper.then { copperColor ->
                val ironCss = assertNotNull(ironColor)
                val copperCss = assertNotNull(copperColor)
                assertAll(
                    { assertSame(iron, iconColorCss("iron-gear-wheel")) },
                    { assertEquals(0.0, ironCss.cssChroma()) },
                    { assertTrue(copperCss.cssChroma() > 0.04) },
                )
                null
            }
        }
    }

    @Test
    fun ironPlatePngStaysGray(): dynamic =
        iconColorCss("iron-plate").then { color ->
            assertEquals(0.0, assertNotNull(color).cssChroma())
            null
        }

    @Test
    fun anUnreadableIconFallsBackToNoColor(): dynamic =
        iconColorCss("not-a-real-icon").then { color ->
            assertNull(color)
            null
        }
}

private fun String.cssChroma(): Double = removePrefix("oklch(").split(" ")[1].toDouble()
