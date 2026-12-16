package de.bjrke.factorio.optimizer.buildlogic

import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Point2D
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Output pixels per tile, the value the catalog declares. */
internal const val SPRITE_OUTPUT_PIXELS_PER_TILE = 64

/**
 * One composited picture and its box in tiles relative to the entity centre.
 *
 * [w] and [h] are derived from the PNG pixel size, so `w * 64` is exactly [image].width; the
 * preview can scale the picture without accumulating a rounding error of its own.
 */
internal data class RenderedSprite(
    val image: BufferedImage,
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
)

/** A body picture plus the separate shadow picture the preview draws under every entity. */
internal data class BakedSprite(val image: RenderedSprite, val shadow: RenderedSprite?)

/** Reads a decoded PNG; returns null when the file is missing or unreadable. */
internal fun interface ImageSource {
    fun read(file: File): BufferedImage?
}

/**
 * A per-bake image cache. The same sheet is shared by every belt tier variant and every layer of
 * one machine, so decoding it once keeps the task fast; a null result is cached too, so a missing
 * file is warned about once per bake instead of once per variant.
 */
internal class CachedImages(private val load: (File) -> BufferedImage? = ::readImage) :
    ImageSource {
    private val cache = HashMap<File, BufferedImage?>()

    override fun read(file: File): BufferedImage? {
        if (cache.containsKey(file)) return cache[file]
        return load(file).also { cache[file] = it }
    }
}

private fun readImage(file: File): BufferedImage? = if (file.isFile) ImageIO.read(file) else null

/**
 * Composites [recipe] into the catalog pictures: the body into one PNG and every `draw_as_shadow`
 * layer into a second, so the preview can draw all shadows before all bodies. Returns null when no
 * body layer survives, which makes the bake skip the entity.
 */
internal fun bakeRecipe(
    recipe: SpriteRecipe,
    images: ImageSource,
    warn: (String) -> Unit,
): BakedSprite? {
    val body =
        renderLayers(
            layers = recipe.layers.filterNot { it.drawAsShadow },
            mirror = recipe.mirror,
            images = images,
            warn = warn,
        ) ?: return null
    val shadow =
        renderLayers(
            layers = recipe.layers.filter { it.drawAsShadow },
            mirror = recipe.mirror,
            images = images,
            warn = warn,
        )
    return BakedSprite(body, shadow)
}

/**
 * Draws [layers] about the entity centre with an optional [mirror] first and [rotation] degrees
 * clockwise afterwards, then crops to the non-transparent pixels.
 *
 * The canvas origin is the entity centre with a margin that covers the furthest layer corner plus
 * one tile, so a rotation can never clip art; cropping after transforming is what produces the
 * centre-relative catalog box. A layer is drawn 1:1 for the usual 0.5 scale (the art is 2x) and
 * with bilinear filtering only when it is downscaled, because pixel art upscaled with a smooth
 * filter looks blurry.
 */
internal fun renderLayers(
    layers: List<SpriteLayer>,
    images: ImageSource,
    warn: (String) -> Unit,
    mirror: Boolean = false,
    rotation: Int = 0,
): RenderedSprite? {
    val placed = layers.mapNotNull { place(it, images, warn) }
    if (placed.isEmpty()) return null

    val transform = transformOf(mirror, rotation)
    val radius = placed.maxOf { layer ->
        val layerTransform = layerTurn(layer.flipY)
        val corners =
            listOf(
                Point2D.Double(layer.left, layer.top),
                Point2D.Double(layer.left + layer.width, layer.top),
                Point2D.Double(layer.left, layer.top + layer.height),
                Point2D.Double(layer.left + layer.width, layer.top + layer.height),
            )
        corners.maxOf { corner ->
            val mapped = transform.transform(layerTransform.transform(corner, null), null)
            hypot(mapped.x, mapped.y)
        }
    }
    val centre = ceil(radius).toInt() + SPRITE_OUTPUT_PIXELS_PER_TILE
    val canvas = BufferedImage(centre * 2 + 1, centre * 2 + 1, BufferedImage.TYPE_INT_ARGB)
    val graphics = canvas.createGraphics()
    try {
        graphics.setRenderingHint(
            RenderingHints.KEY_ANTIALIASING,
            RenderingHints.VALUE_ANTIALIAS_OFF,
        )
        graphics.translate(centre.toDouble(), centre.toDouble())
        graphics.transform(transform)
        for (layer in placed) {
            graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                if (layer.downscaled) RenderingHints.VALUE_INTERPOLATION_BILINEAR
                else RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR,
            )
            val tinted = layer.tint?.let { tint(layer.image, it) } ?: layer.image
            val placement =
                AffineTransform.getTranslateInstance(layer.left, layer.top).apply {
                    scale(layer.width / tinted.width, layer.height / tinted.height)
                }
            if (!layer.flipY) {
                graphics.drawImage(tinted, placement, null)
            } else {
                val turned = graphics.create() as Graphics2D
                turned.transform(layerTurn(layer.flipY))
                turned.drawImage(tinted, placement, null)
                turned.dispose()
            }
        }
    } finally {
        graphics.dispose()
    }

    val bounds = opaqueBounds(canvas) ?: return null
    val cropped = canvas.getSubimage(bounds.x, bounds.y, bounds.width, bounds.height)
    val image = BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_ARGB)
    val copy = image.createGraphics()
    try {
        copy.drawImage(cropped, 0, 0, null)
    } finally {
        copy.dispose()
    }
    return RenderedSprite(
        image = image,
        x = (bounds.x - centre) / SPRITE_OUTPUT_PIXELS_PER_TILE.toDouble(),
        y = (bounds.y - centre) / SPRITE_OUTPUT_PIXELS_PER_TILE.toDouble(),
        w = bounds.width / SPRITE_OUTPUT_PIXELS_PER_TILE.toDouble(),
        h = bounds.height / SPRITE_OUTPUT_PIXELS_PER_TILE.toDouble(),
    )
}

/** A layer after decoding and placement in output pixels relative to the entity centre. */
private data class PlacedLayer(
    val image: BufferedImage,
    val left: Double,
    val top: Double,
    val width: Double,
    val height: Double,
    val tint: List<Double>?,
    val downscaled: Boolean,
    val flipY: Boolean,
)

private fun place(
    layer: SpriteLayer,
    images: ImageSource,
    warn: (String) -> Unit,
): PlacedLayer? {
    val image = images.read(layer.file)
    if (image == null) {
        warn("missing sprite file ${layer.file}")
        return null
    }
    if (
        layer.sourceX < 0 ||
            layer.sourceY < 0 ||
            layer.sourceX + layer.width > image.width ||
            layer.sourceY + layer.height > image.height
    ) {
        warn(
            "frame ${layer.sourceX},${layer.sourceY} ${layer.width}x${layer.height} is outside " +
                "${layer.file} (${image.width}x${image.height})",
        )
        return null
    }
    val width = layer.width * layer.scale * 2.0
    val height = layer.height * layer.scale * 2.0
    return PlacedLayer(
        image = image.getSubimage(layer.sourceX, layer.sourceY, layer.width, layer.height),
        left = layer.shiftX * SPRITE_OUTPUT_PIXELS_PER_TILE - width / 2,
        top = layer.shiftY * SPRITE_OUTPUT_PIXELS_PER_TILE - height / 2,
        width = width,
        height = height,
        tint = layer.tint,
        downscaled = width / layer.width < 1.0,
        flipY = layer.flipY,
    )
}

/** Mirror first, then the clockwise rotation, as the game draws a mirrored entity. */
private fun transformOf(mirror: Boolean, rotation: Int): AffineTransform =
    AffineTransform().apply {
        concatenate(
            when ((rotation % 360 + 360) % 360) {
                90 -> AffineTransform(0.0, 1.0, -1.0, 0.0, 0.0, 0.0)
                180 -> AffineTransform(-1.0, 0.0, 0.0, -1.0, 0.0, 0.0)
                270 -> AffineTransform(0.0, -1.0, 1.0, 0.0, 0.0, 0.0)
                else -> AffineTransform()
            },
        )
        if (mirror) scale(-1.0, 1.0)
    }

/** A layer's own mirror across the horizontal axis, applied before the variant transform. */
private fun layerTurn(flipY: Boolean): AffineTransform =
    if (flipY) AffineTransform(1.0, 0.0, 0.0, -1.0, 0.0, 0.0) else AffineTransform()

/** Multiplies RGB (and alpha when the tint carries it) by the Factorio tint. */
private fun tint(image: BufferedImage, tint: List<Double>): BufferedImage {
    val red = tint.getOrElse(0) { 1.0 }
    val green = tint.getOrElse(1) { 1.0 }
    val blue = tint.getOrElse(2) { 1.0 }
    val alpha = tint.getOrElse(3) { 1.0 }
    val tinted = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
    for (y in 0 until image.height) {
        for (x in 0 until image.width) {
            val argb = image.getRGB(x, y)
            val a = ((argb ushr 24 and 0xff) * alpha).roundToInt().coerceIn(0, 255)
            val r = ((argb shr 16 and 0xff) * red).roundToInt().coerceIn(0, 255)
            val g = ((argb shr 8 and 0xff) * green).roundToInt().coerceIn(0, 255)
            val b = ((argb and 0xff) * blue).roundToInt().coerceIn(0, 255)
            tinted.setRGB(x, y, a shl 24 or (r shl 16) or (g shl 8) or b)
        }
    }
    return tinted
}

private data class Bounds(val x: Int, val y: Int, val width: Int, val height: Int)

/** The bounding box of pixels with a non-zero alpha channel, or null for a blank canvas. */
private fun opaqueBounds(image: BufferedImage): Bounds? {
    var minX = image.width
    var minY = image.height
    var maxX = -1
    var maxY = -1
    val row = IntArray(image.width)
    for (y in 0 until image.height) {
        image.getRGB(0, y, image.width, 1, row, 0, image.width)
        for (x in 0 until image.width) {
            if ((row[x] ushr 24) != 0) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
    }
    if (maxX < minX) return null
    return Bounds(minX, minY, maxX - minX + 1, maxY - minY + 1)
}

/** Rounds a tile value for the catalog; six decimals represent every `1/64` exactly. */
internal fun roundTiles(value: Double): Double = "%.6f".format(Locale.ROOT, value).toDouble()
