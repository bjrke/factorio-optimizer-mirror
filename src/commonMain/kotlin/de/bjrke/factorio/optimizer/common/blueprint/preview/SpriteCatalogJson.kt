package de.bjrke.factorio.optimizer.common.blueprint.preview

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parses the catalog the bake writes. Unknown top-level fields (`version`, `pixelsPerTile`) are
 * ignored: both ship inside the same web bundle as the pictures, so a new field never has to wait
 * for an old parser, and `pixelsPerTile` only matters to the bake's PNG size, not to the placement.
 */
fun parseSpriteCatalog(json: String): SpriteCatalog {
    val entities =
        Json.parseToJsonElement(json).jsonObject[ENTITIES]?.jsonObject
            ?: return SpriteCatalog(emptyMap())
    return SpriteCatalog(
        entities.mapValues { (_, variants) ->
            variants.jsonObject.mapValues { (_, entry) -> entry.jsonObject.toEntry() }
        },
    )
}

private const val ENTITIES = "entities"

private fun JsonObject.toEntry() =
    SpriteEntry(
        image = getValue(IMAGE).jsonObject.toRef(),
        shadow = this[SHADOW]?.jsonObject?.toRef(),
    )

private fun JsonObject.toRef() =
    SpriteRef(
        file = getValue(FILE).jsonPrimitive.contentOrNull.orEmpty(),
        offsetXTiles = getValue(X).jsonPrimitive.double,
        offsetYTiles = getValue(Y).jsonPrimitive.double,
        widthTiles = getValue(W).jsonPrimitive.double,
        heightTiles = getValue(H).jsonPrimitive.double,
    )

private const val IMAGE = "image"
private const val SHADOW = "shadow"
private const val FILE = "file"
private const val X = "x"
private const val Y = "y"
private const val W = "w"
private const val H = "h"
