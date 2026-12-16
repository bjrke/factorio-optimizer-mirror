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
 */
fun SpritePlacement.bounds(area: Area): TileBox {
    val centreX = area.x + area.width / 2.0
    val centreY = area.y + area.height / 2.0
    val picture = entry.image.boundsAt(centreX, centreY, rotation)
    return entry.shadow?.boundsAt(centreX, centreY, rotation = 0)?.let(picture::union) ?: picture
}

/** The axis-aligned box of a picture [rotation]° clockwise about ([centreX], [centreY]). */
private fun SpriteRef.boundsAt(centreX: Double, centreY: Double, rotation: Int): TileBox {
    val left = centreX + x
    val top = centreY + y
    val right = left + w
    val bottom = top + h
    return when (rotation.mod(360)) {
        0 -> TileBox(left, top, right, bottom)
        // a clockwise quarter turn: the box's east extent becomes its south extent
        90 ->
            TileBox(
                centreX - bottom + centreY,
                left - centreX + centreY,
                centreX - top + centreY,
                right - centreX + centreY,
            )
        180 ->
            TileBox(
                2 * centreX - right,
                2 * centreY - bottom,
                2 * centreX - left,
                2 * centreY - top,
            )
        270 ->
            TileBox(
                centreX + top - centreY,
                centreY - right + centreX,
                centreX + bottom - centreY,
                centreY - left + centreX,
            )
        else -> error("a sprite turns by a quarter turn, not $rotation°")
    }
}
