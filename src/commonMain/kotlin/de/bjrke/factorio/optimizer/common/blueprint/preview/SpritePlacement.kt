package de.bjrke.factorio.optimizer.common.blueprint.preview

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.facingDirection
import de.bjrke.factorio.optimizer.common.core.model.Direction

/**
 * One sprite to draw for an entity: the baked [entry] and the clockwise [rotation] that turns its
 * image to the entity's facing. The entry's shadow is never turned: a shadow falls to the same side
 * of the entity whatever way it faces.
 */
data class SpritePlacement(val entry: SpriteEntry, val rotation: Int = 0)

/**
 * The picture to draw for [entity]: its exact variant when the bake wrote one, else the upright
 * (`n`) pose of that variant rotated to the entity's facing, else the name's `default` (or
 * `default-m`) pose, else null so the preview falls back to the entity's icon.
 *
 * The upright fallback is what keeps the bake small: inserters are baked once facing north
 * (mirrored ones as `n-m`), and belts and underground ends keep their suffix (`e-l` → `n-l`,
 * `w-out` → `n-out`); only the direction letter is replaced, because the game's 90° turns of that
 * art are exact. A machine whose art has no direction frames is baked as `default` and drawn
 * unrotated: the game does not turn a single-frame machine, so turning it here would show it upside
 * down.
 */
fun SpriteCatalog.placement(entity: LayoutEntity, neighbours: NeighbourLookup): SpritePlacement? {
    val variant = entity.spriteVariant(neighbours)
    val exact = entry(entity.name, variant)
    val facing = entity.facingDirection
    val upright = facing?.let { entry(entity.name, variant.replaceDirectionWithNorth()) }
    val defaultVariant = if (variant.endsWith("-m")) "default-m" else DEFAULT_SPRITE_VARIANT
    val fallback = entry(entity.name, defaultVariant) ?: entry(entity.name, DEFAULT_SPRITE_VARIANT)
    return when {
        exact != null -> SpritePlacement(exact)
        facing != null && upright != null -> SpritePlacement(upright, facing.clockwiseDegrees)
        else -> fallback?.let { SpritePlacement(it) }
    }
}

/** The same variant drawn facing north: `e-s` → `n-s`, `e-m` → `n-m`, anything else unchanged. */
private fun String.replaceDirectionWithNorth(): String {
    val first = firstOrNull() ?: return this
    return if (first in DIRECTION_NAMES) "n" + drop(1) else this
}

private const val DIRECTION_NAMES = "nesw"

/** The clockwise turn from the north-facing art to this facing, in degrees. */
private val Direction.clockwiseDegrees
    get() =
        when (this) {
            Direction.NORTH -> 0
            Direction.EAST -> 90
            Direction.SOUTH -> 180
            Direction.WEST -> 270
        }
