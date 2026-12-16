package de.bjrke.factorio.optimizer.buildlogic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private const val CATALOG_VERSION = 1

private val prettyJson = Json { prettyPrint = true }

/**
 * The `catalog.json` the preview loads: every name, every variant and the box of its pictures.
 *
 * The boxes are tiles relative to the entity centre, which is the blueprint's `position`; the
 * preview therefore never has to reconcile a layer's overhang with the entity's footprint. The
 * names and variants are sorted so a regenerated catalog only differs where the art changed.
 */
internal fun catalogJson(entities: Map<String, Map<String, BakedSprite>>): JsonObject =
    buildJsonObject {
        put("version", CATALOG_VERSION)
        put("pixelsPerTile", SPRITE_OUTPUT_PIXELS_PER_TILE)
        putJsonObject("entities") {
            for ((name, variants) in entities.toSortedMap()) {
                putJsonObject(name) {
                    for ((variant, sprite) in variants.toSortedMap()) {
                        putJsonObject(variant) {
                            put(
                                "image",
                                spriteRef(name, variant, sprite.image),
                            )
                            sprite.shadow?.let {
                                put("shadow", spriteRef(name, "$variant-shadow", it))
                            }
                        }
                    }
                }
            }
        }
    }

/** The catalog as the UTF-8 text the task writes. */
internal fun catalogText(entities: Map<String, Map<String, BakedSprite>>): String =
    prettyJson.encodeToString(JsonObject.serializer(), catalogJson(entities)) + "\n"

private fun spriteRef(name: String, fileStem: String, sprite: RenderedSprite): JsonObject =
    buildJsonObject {
        put("file", "$name/$fileStem.png")
        put("x", JsonPrimitive(roundTiles(sprite.x)))
        put("y", JsonPrimitive(roundTiles(sprite.y)))
        put("w", JsonPrimitive(roundTiles(sprite.w)))
        put("h", JsonPrimitive(roundTiles(sprite.h)))
    }
