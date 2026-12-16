package de.bjrke.factorio.optimizer.buildlogic

import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val RED = 0xffff0000.toInt()
private val GREEN = 0xff00ff00.toInt()
private val BLUE = 0xff0000ff.toInt()
private val YELLOW = 0xffffff00.toInt()

class SpriteRendererTest {

    @Test
    fun `a one-tile layer crops to a one-tile centre-relative box`() {
        val image = solid(64, 64, RED)
        val layer =
            SpriteLayer(
                file = File("sprite.png"),
                sourceX = 0,
                sourceY = 0,
                width = 64,
                height = 64,
                scale = 0.5,
            )

        val rendered = renderLayers(listOf(layer), ImageSource { image }, {})

        assertNotNull(rendered)
        assertEquals(64, rendered.image.width)
        assertEquals(64, rendered.image.height)
        assertEquals(-0.5, rendered.x, 1e-9)
        assertEquals(-0.5, rendered.y, 1e-9)
        assertEquals(1.0, rendered.w, 1e-9)
        assertEquals(1.0, rendered.h, 1e-9)
    }

    @Test
    fun `a vertically flipped layer lands on the opposite side of the centre`() {
        val image = solid(64, 64, RED)
        val layer =
            SpriteLayer(
                file = File("sprite.png"),
                sourceX = 0,
                sourceY = 0,
                width = 64,
                height = 64,
                scale = 0.5,
                shiftY = 0.5,
            )

        val upright = assertNotNull(renderLayers(listOf(layer), ImageSource { image }, {}))
        val turned =
            assertNotNull(
                renderLayers(listOf(layer.copy(flipY = true)), ImageSource { image }, {}),
            )

        assertEquals(0.0, upright.y, 1e-9)
        assertEquals(1.0, upright.h, 1e-9)
        assertEquals(-1.0, turned.y, 1e-9)
        assertEquals(1.0, turned.h, 1e-9)
    }

    @Test
    fun `a frame index picks the matching cell of a grid`() {
        val grid = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        fill(grid, 0, 0, 8, 8, RED)
        fill(grid, 8, 0, 8, 8, GREEN)
        fill(grid, 0, 8, 8, 8, BLUE)
        fill(grid, 8, 8, 8, 8, YELLOW)
        val declaration = buildJsonObject {
            put("filename", "__base__/graphics/grid.png")
            put("width", 8)
            put("height", 8)
            put("frame_count", 2)
            put("line_length", 2)
            put("scale", 1.0)
        }

        val layer = layerFromJson(declaration, File("/art"), frame = 3)
        assertNotNull(layer)
        assertEquals(8, layer.sourceX)
        assertEquals(8, layer.sourceY)

        val rendered = renderLayers(listOf(layer), ImageSource { grid }, {})

        assertNotNull(rendered)
        assertEquals(16, rendered.image.width)
        assertEquals(YELLOW, rendered.image.getRGB(8, 8))
    }

    @Test
    fun `bakeRecipe keeps the shadow as its own picture`() {
        val body = SpriteLayer(File("body.png"), 0, 0, 64, 64, scale = 0.5)
        val shadow =
            SpriteLayer(
                File("shadow.png"),
                0,
                0,
                32,
                64,
                scale = 0.5,
                shiftX = 1.0,
                drawAsShadow = true,
            )
        val red = solid(64, 64, RED)
        val blue = solid(32, 64, BLUE)

        val baked =
            bakeRecipe(
                SpriteRecipe(listOf(body, shadow)),
                ImageSource { if (it.name == "body.png") red else blue },
                {},
            )

        assertNotNull(baked)
        assertNotNull(baked.shadow)
        assertEquals(RED, baked.image.image.getRGB(32, 32))
        assertEquals(1.0, baked.image.w, 1e-9)
        assertEquals(0.75, baked.shadow!!.x, 1e-9)
        assertEquals(0.5, baked.shadow!!.w, 1e-9)
        assertEquals(BLUE, baked.shadow!!.image.getRGB(8, 32))
    }

    @Test
    fun `a mirrored layer reflects across the entity centre`() {
        val image = solid(64, 64, RED)
        val layer = SpriteLayer(File("sprite.png"), 0, 0, 64, 64, scale = 0.5, shiftX = 0.5)

        val unmirrored = renderLayers(listOf(layer), ImageSource { image }, {})
        val mirrored = renderLayers(listOf(layer), ImageSource { image }, {}, mirror = true)

        assertNotNull(unmirrored)
        assertNotNull(mirrored)
        assertEquals(0.0, unmirrored.x, 1e-9)
        assertEquals(-1.0, mirrored.x, 1e-9)
        assertEquals(-0.5, mirrored.y, 1e-9)
        assertEquals(1.0, mirrored.w, 1e-9)
    }

    @Test
    fun `rotations move the box clockwise`() {
        val image = solid(64, 64, RED)
        val layer = SpriteLayer(File("sprite.png"), 0, 0, 64, 64, scale = 0.5, shiftX = 0.5)

        val east = renderLayers(listOf(layer), ImageSource { image }, {}, rotation = 90)
        val south = renderLayers(listOf(layer), ImageSource { image }, {}, rotation = 180)
        val west = renderLayers(listOf(layer), ImageSource { image }, {}, rotation = 270)

        assertNotNull(east)
        assertNotNull(south)
        assertNotNull(west)
        assertEquals(-0.5, east.x, 1e-9)
        assertEquals(0.0, east.y, 1e-9)
        assertEquals(-1.0, south.x, 1e-9)
        assertEquals(-0.5, south.y, 1e-9)
        assertEquals(-0.5, west.x, 1e-9)
        assertEquals(-1.0, west.y, 1e-9)
    }

    @Test
    fun `mirroring happens before rotation`() {
        val image = solid(64, 64, RED)
        val layer = SpriteLayer(File("sprite.png"), 0, 0, 64, 64, scale = 0.5, shiftX = 0.5)

        val rendered =
            renderLayers(listOf(layer), ImageSource { image }, {}, mirror = true, rotation = 90)

        assertNotNull(rendered)
        assertEquals(-0.5, rendered.x, 1e-9)
        assertEquals(-1.0, rendered.y, 1e-9)
    }

    @Test
    fun `a tint multiplies the layer colours`() {
        val white = solid(64, 64, 0xffffffff.toInt())
        val layer =
            SpriteLayer(
                File("infinity-pipe.png"),
                0,
                0,
                64,
                64,
                scale = 0.5,
                tint = listOf(0.5, 0.5, 1.0),
            )

        val rendered = renderLayers(listOf(layer), ImageSource { white }, {})

        assertNotNull(rendered)
        assertEquals(0xff8080ff.toInt(), rendered.image.getRGB(32, 32))
    }

    @Test
    fun `a missing file or a frame outside the sheet is skipped`() {
        val missing = SpriteLayer(File("missing.png"), 0, 0, 64, 64, scale = 0.5)
        val outside = SpriteLayer(File("small.png"), 32, 0, 64, 64, scale = 0.5)
        val warnings = mutableListOf<String>()
        val small = solid(64, 64, RED)

        assertNull(renderLayers(listOf(missing), ImageSource { null }, { warnings += it }))
        assertNull(
            renderLayers(
                listOf(outside),
                ImageSource { if (it.name == "small.png") small else null },
                { warnings += it },
            ),
        )
        assertEquals(2, warnings.size)
    }

    @Test
    fun `the catalog names files and keeps exact tile boxes`() {
        val image = solid(64, 96, RED)
        val layer = SpriteLayer(File("sprite.png"), 0, 0, 64, 96, scale = 0.5, shiftY = 0.5)
        val rendered = renderLayers(listOf(layer), ImageSource { image }, {})
        assertNotNull(rendered)

        val text = catalogText(mapOf("name" to mapOf("n" to BakedSprite(rendered, null))))

        assertTrue("\"version\": 1" in text)
        assertTrue("\"pixelsPerTile\": 64" in text)
        assertTrue("\"file\": \"name/n.png\"" in text)
        assertTrue("\"w\": 1.0" in text)
        assertTrue("\"h\": 1.5" in text)
    }

    @Test
    fun `loaded pngs are composited from disk`() {
        val directory = Files.createTempDirectory("sprite-bake").toFile()
        try {
            val file = directory.resolve("sprite.png")
            ImageIO.write(solid(64, 64, GREEN), "png", file)
            val layer = SpriteLayer(file, 0, 0, 64, 64, scale = 0.5)

            val rendered = renderLayers(listOf(layer), CachedImages(), {})

            assertNotNull(rendered)
            assertEquals(GREEN, rendered.image.getRGB(32, 32))
        } finally {
            directory.deleteRecursively()
        }
    }
}

private fun solid(width: Int, height: Int, colour: Int): BufferedImage {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    fill(image, 0, 0, width, height, colour)
    return image
}

private fun fill(image: BufferedImage, x: Int, y: Int, width: Int, height: Int, colour: Int) {
    for (row in y until y + height) {
        for (column in x until x + width) {
            image.setRGB(column, row, colour)
        }
    }
}
