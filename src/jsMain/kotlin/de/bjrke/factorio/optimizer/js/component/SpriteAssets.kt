package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.preview.SpriteCatalog
import de.bjrke.factorio.optimizer.common.blueprint.preview.parseSpriteCatalog

/**
 * The baked entity pictures, imported as text because the webpack config serves the JSON files of
 * the `sprites` folder as `asset/source` (the same rule the prototype dumps use). Parsing once
 * keeps every render off the JSON walk. Until the host has run `./gradlew updateSprites`, the file
 * is the empty stub and the preview draws the entity icons.
 */
@JsModule("./sprites/catalog.json") @JsNonModule private external val spriteCatalogJson: String

internal val spriteCatalog: SpriteCatalog by lazy { parseSpriteCatalog(spriteCatalogJson) }
