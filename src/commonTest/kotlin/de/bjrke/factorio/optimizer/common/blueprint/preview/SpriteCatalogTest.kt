package de.bjrke.factorio.optimizer.common.blueprint.preview

import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpriteCatalogTest {

    private fun entry(file: String) = SpriteEntry(SpriteRef(file, 0.0, 0.0, 1.0, 1.0))

    private val straight = entry("transport-belt/n-s.png")

    private val catalog =
        SpriteCatalog(
            mapOf(
                "transport-belt" to mapOf("n-s" to straight),
            ),
        )

    @Test
    fun theEntryBakedForTheVariantIsReturned() =
        assertEquals(straight, catalog.entry("transport-belt", "n-s"))

    @Test
    fun aVariantTheBakeSkippedHasNoEntry() = assertNull(catalog.entry("transport-belt", "e-s"))

    @Test
    fun aNameTheBakeSkippedHasNoEntry() =
        assertNull(catalog.entry("assembling-machine-3", DEFAULT_SPRITE_VARIANT))

    @Test
    fun anEmptyCatalogHasNoEntry() =
        assertAll(
            { assertTrue(SpriteCatalog.EMPTY.isEmpty()) },
            { assertNull(SpriteCatalog.EMPTY.entry("pipe", "m5")) },
        )

    @Test
    fun theBakedCatalogParsesItsImagesAndShadows() {
        val parsed =
            parseSpriteCatalog(
                """
                {
                  "version": 1,
                  "pixelsPerTile": 64,
                  "entities": {
                    "assembling-machine-3": {
                      "n": {
                        "image": {"file": "assembling-machine-3/n.png", "x": -1.5, "y": -1.4, "w": 3.0625, "h": 3.0},
                        "shadow": {"file": "assembling-machine-3/n-shadow.png", "x": 0.0, "y": 1.0, "w": 1.2, "h": 2.6}
                      }
                    }
                  }
                }
                """,
            )

        assertEquals(
            SpriteEntry(
                image = SpriteRef("assembling-machine-3/n.png", -1.5, -1.4, 3.0625, 3.0),
                shadow = SpriteRef("assembling-machine-3/n-shadow.png", 0.0, 1.0, 1.2, 2.6),
            ),
            parsed.entry("assembling-machine-3", "n"),
        )
    }

    @Test
    fun aCatalogWithoutEntitiesIsEmpty() {
        val parsed = parseSpriteCatalog("""{"version": 1, "pixelsPerTile": 64}""")

        assertTrue(parsed.isEmpty())
    }
}
