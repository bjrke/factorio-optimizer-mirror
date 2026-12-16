package de.bjrke.factorio.optimizer.common.blueprint.preview

/**
 * One baked picture of an entity in one variant, placed in the preview's tile grid.
 *
 * [file] names a PNG below the preview's sprite root. [x], [y], [w] and [h] are tiles relative to
 * the entity's **centre**, the point the blueprint stores as its `position`, so a picture may stick
 * out of the entity's footprint where the game's art does (a machine's overhang, a belt's curve)
 * and the placement never depends on the grid and the prototype agreeing about the footprint. The
 * PNG is `w * pixelsPerTile` by `h * pixelsPerTile` pixels; the preview draws it at `(x, y) * tile`
 * from the entity's centre.
 */
data class SpriteRef(
    val file: String,
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
)

/**
 * One baked variant: the entity's own [image] and, when the game draws one, its [shadow].
 *
 * A shadow is a separate picture because shadows belong under *every* entity, not only under the
 * one that casts them. Baked into the image, a pole's long shadow would paint over the machine it
 * is drawn after; the preview therefore draws every shadow first and every image afterwards.
 */
data class SpriteEntry(val image: SpriteRef, val shadow: SpriteRef? = null)

/** The variant a lookup uses when the bake wrote a single pose for a name. */
const val DEFAULT_SPRITE_VARIANT = "default"

/**
 * The preview's baked sprites, keyed by prototype name and variant.
 *
 * The bake (`updateSprites`) writes the pictures and this mapping together, so the catalog never
 * has to guess at a sprite sheet's frame layout at runtime. This class only answers exact lookups;
 * the fallback that lets one baked pose serve every rotation lives in [placement], which also knows
 * the rotation the fallback needs.
 */
class SpriteCatalog(private val entities: Map<String, Map<String, SpriteEntry>>) {

    /** The entry baked for exactly this [name] and [variant], or null when the bake has none. */
    fun entry(name: String, variant: String): SpriteEntry? = entities[name]?.get(variant)

    /**
     * Whether the bake produced no sprite at all, which only happens before a catalog is loaded.
     */
    fun isEmpty() = entities.isEmpty()

    companion object {

        val EMPTY = SpriteCatalog(emptyMap())
    }
}
