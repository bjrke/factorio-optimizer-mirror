package de.bjrke.factorio.optimizer.common.blueprint.preview

import de.bjrke.factorio.optimizer.common.core.model.Area
import kotlin.math.ceil
import kotlin.math.floor

/**
 * An axis-aligned box in layout tiles. [right] and [bottom] are exclusive, as on [Area], and the
 * edges may fall inside a tile because the game's art overhangs its footprint.
 *
 * The preview unions these boxes with the entity and issue areas to size its view: a sprite that
 * sticks out of its footprint (a belt's curve, a pole's shadow) must widen the view, or the edge of
 * the viewport cuts the art off.
 */
data class TileBox(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
) {

    /** The smallest box covering both this one and [other]. */
    fun union(other: TileBox) =
        TileBox(
            left = minOf(left, other.left),
            top = minOf(top, other.top),
            right = maxOf(right, other.right),
            bottom = maxOf(bottom, other.bottom),
        )

    /** The smallest whole-tile box around this one, so no edge falls inside a tile. */
    fun wholeTiles() = TileBox(floor(left), floor(top), ceil(right), ceil(bottom))

    companion object {

        fun of(area: Area) =
            TileBox(
                left = area.x.toDouble(),
                top = area.y.toDouble(),
                right = area.endX.toDouble(),
                bottom = area.endY.toDouble(),
            )
    }
}

/**
 * The box this placement paints around an entity occupying [area]: its picture turned to
 * [SpritePlacement.rotation] plus the shadow, which is never turned. The shadow still widens the
 * box because it falls outside the entity's footprint, and the preview draws it under every body.
 * The view is sized from these boxes, not from entity footprints alone: the game's art overhangs
 * its tile (a belt's curve, a pole's shadow, the electromagnetic plant's two-tile east shadow), so
 * omit this and the foreignObject clips the overhang in a straight cut at the view edge.
 */
fun SpritePlacement.bounds(area: Area): TileBox {
    val centerX = area.x + area.width / 2.0
    val centerY = area.y + area.height / 2.0
    val picture = entry.image.boundsAt(centerX, centerY, rotation)
    return entry.shadow?.boundsAt(centerX, centerY, rotation = 0)?.let(picture::union) ?: picture
}

/** The axis-aligned box of a picture [rotation]° clockwise about ([centerX], [centerY]). */
private fun SpriteRef.boundsAt(centerX: Double, centerY: Double, rotation: Int): TileBox {
    val left = centerX + offsetXTiles
    val top = centerY + offsetYTiles
    val right = left + widthTiles
    val bottom = top + heightTiles
    return when (rotation.mod(360)) {
        0 -> TileBox(left, top, right, bottom)
        // a clockwise quarter turn: the box's east extent becomes its south extent
        90 ->
            TileBox(
                centerX - bottom + centerY,
                left - centerX + centerY,
                centerX - top + centerY,
                right - centerX + centerY,
            )
        180 ->
            TileBox(
                2 * centerX - right,
                2 * centerY - bottom,
                2 * centerX - left,
                2 * centerY - top,
            )
        270 ->
            TileBox(
                centerX + top - centerY,
                centerY - right + centerX,
                centerX + bottom - centerY,
                centerY - left + centerX,
            )
        else -> error("a sprite turns by a quarter turn, not $rotation°")
    }
}
