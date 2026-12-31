package de.bjrke.factorio.optimizer.buildlogic

import java.io.File
import javax.imageio.ImageIO
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.gradle.api.logging.Logging

private val LOGGER = Logging.getLogger("de.bjrke.factorio.optimizer.buildlogic.updateSprites")

/** A pinned prototype name and the shape its graphics use; the bake never guesses past this. */
internal data class SpriteEntity(val name: String, val kind: SpriteKind)

/**
 * The entity art the blueprint preview bakes, in the order it is written.
 *
 * The list is curated rather than derived from every prototype: a preview needs the entities a
 * layout can contain, and the game's art for the rest would only bloat the bundle. Space-age-only
 * names are looked up in the Space Age dump, which also carries the base game.
 */
internal val SPRITE_ENTITIES: List<SpriteEntity> =
    listOf(
            "assembling-machine-1",
            "assembling-machine-2",
            "assembling-machine-3",
            "oil-refinery",
            "chemical-plant",
            "centrifuge",
            "rocket-silo",
            "stone-furnace",
            "steel-furnace",
            "electric-furnace",
            "boiler",
            "heat-exchanger",
            "biochamber",
            "foundry",
            "cryogenic-plant",
            "electromagnetic-plant",
            "crusher",
            "asteroid-collector",
            "recycler",
            "captive-biter-spawner",
            "burner-mining-drill",
            "electric-mining-drill",
            "big-mining-drill",
            "pumpjack",
            "offshore-pump",
            "agricultural-tower",
            "lab",
            "biolab",
        )
        .map { SpriteEntity(it, SpriteKind.MACHINE) } +
        listOf(
                "transport-belt",
                "fast-transport-belt",
                "express-transport-belt",
                "turbo-transport-belt",
            )
            .map { SpriteEntity(it, SpriteKind.BELT) } +
        listOf(
                "underground-belt",
                "fast-underground-belt",
                "express-underground-belt",
                "turbo-underground-belt",
            )
            .map { SpriteEntity(it, SpriteKind.UNDERGROUND) } +
        listOf("splitter", "fast-splitter", "express-splitter", "turbo-splitter").map {
            SpriteEntity(it, SpriteKind.SPLITTER)
        } +
        listOf("loader", "fast-loader", "express-loader", "turbo-loader").map {
            SpriteEntity(it, SpriteKind.LOADER)
        } +
        listOf(
                "inserter",
                "fast-inserter",
                "long-handed-inserter",
                "bulk-inserter",
                "stack-inserter",
                "burner-inserter",
            )
            .map { SpriteEntity(it, SpriteKind.INSERTER) } +
        listOf("pipe", "pipe-to-ground", "infinity-pipe").map {
            SpriteEntity(
                it,
                if (it == "pipe-to-ground") SpriteKind.PIPE_TO_GROUND else SpriteKind.PIPE,
            )
        } +
        listOf(
                "wooden-chest",
                "iron-chest",
                "steel-chest",
                "buffer-chest",
                "storage-chest",
                "infinity-chest",
                "constant-combinator",
                "small-electric-pole",
                "medium-electric-pole",
                "big-electric-pole",
                "substation",
            )
            .map { SpriteEntity(it, SpriteKind.DEFAULT) }

/** The prototype types the curated names live in, searched in this order. */
internal val SPRITE_PROTOTYPE_TYPES: List<String> =
    listOf(
        "assembling-machine",
        "furnace",
        "boiler",
        "rocket-silo",
        "asteroid-collector",
        "mining-drill",
        "offshore-pump",
        "agricultural-tower",
        "lab",
        "transport-belt",
        "underground-belt",
        "splitter",
        "loader",
        "inserter",
        "pipe",
        "pipe-to-ground",
        "infinity-pipe",
        "container",
        "logistic-container",
        "infinity-container",
        "constant-combinator",
        "electric-pole",
    )

/**
 * Bakes the curated entity art from a Factorio install into [outputDir].
 *
 * The output is `sprites/<entity>/<variant>.png` plus `catalog.json` in the same directory; stale
 * PNGs are removed first so a variant that the current dumps no longer produce cannot linger. An
 * entity or variant the bake cannot understand is warned about and skipped, never fatal: the
 * preview falls back to that entity's icon. [rawDir] holds the `base.json`/`space-age.json`
 * `--dump-data` output, and [artRoot] is the install's `data` directory, so the frame metadata
 * always matches the art it reads.
 *
 * The preview shows static game art only: it vendors no third-party renderer and shows no animation
 * or zoom, because it answers whether the layout looks right rather than how it runs. Never
 * hand-write a sprite or resolve frame layout at runtime; a new entity kind or art shape gets a
 * variant baked here, and keeping a `draw_as_shadow` layer out of the entity picture is part of
 * that contract.
 */
fun updateSprites(rawDir: File, artRoot: File, outputDir: File) {
    val base = rawDir.resolve("base.json")
    val spaceAge = rawDir.resolve("space-age.json")
    check(base.isFile || spaceAge.isFile) {
        "no prototype dump below $rawDir; run ./gradlew dumpPrototypes first"
    }
    check(artRoot.isDirectory) { "Factorio data directory not found at $artRoot" }

    val warn: (String) -> Unit = { LOGGER.warn("skipped $it") }
    val prototypes = loadPrototypes(base, spaceAge, warn)
    val images = CachedImages()

    outputDir.mkdirs()
    clearSprites(outputDir)

    val catalog = LinkedHashMap<String, Map<String, BakedSprite>>()
    var pngCount = 0
    for (entity in SPRITE_ENTITIES) {
        val prototype = prototypes[entity.name]
        if (prototype == null) {
            warn("${entity.name}: absent from the prototype dump")
            continue
        }
        val recipes =
            resolveEntity(entity.kind, prototype, artRoot) { message ->
                warn("${entity.name}: $message")
            }
        if (recipes.isEmpty()) {
            warn("${entity.name}: no graphics shape understood")
            continue
        }
        val baked = LinkedHashMap<String, BakedSprite>()
        for ((variant, recipe) in recipes) {
            val sprite =
                bakeRecipe(recipe, images) { message ->
                    warn("${entity.name} $variant: $message")
                }
            if (sprite == null) {
                warn("${entity.name} $variant: no visible body layer")
                continue
            }
            writePng(outputDir, "${entity.name}/$variant.png", sprite.image)
            pngCount++
            sprite.shadow?.let {
                writePng(outputDir, "${entity.name}/$variant-shadow.png", it)
                pngCount++
            }
            baked[variant] = sprite
        }
        if (baked.isEmpty()) {
            warn("${entity.name}: every variant was empty")
            continue
        }
        catalog[entity.name] = baked
    }

    val catalogFile = outputDir.resolve("catalog.json")
    catalogFile.writeText(catalogText(catalog))
    optimizeSprites(outputDir)
    LOGGER.lifecycle(
        "baked ${catalog.size} entities, $pngCount PNGs and ${catalogFile.name} into $outputDir",
    )
}

/**
 * Shrinks the written PNGs with the same tools `updateImages` needs (`pngquant`, `optipng`). The
 * composites are 32-bit RGBA and several megabytes larger than the palettised game art they come
 * from; the preview shows them at a fraction of their native size, so a palette is enough.
 */
private fun optimizeSprites(outputDir: File) {
    val names =
        outputDir
            .walkTopDown()
            .filter { it.isFile && it.extension == "png" }
            .sortedBy { it.path }
            .map { it.relativeTo(outputDir).invariantSeparatorsPath }
            .toList()
    if (names.isEmpty()) return
    // pngquant exits 98 for an already-palettised image and 99 when --skip-if-larger kept the
    // original; both are fine. One call for the whole list: per-file launches cost minutes.
    val pngquant =
        listOf(
            "pngquant",
            "--strip",
            "--speed",
            "1",
            "--ext=.png",
            "--force",
            "--skip-if-larger",
        ) + names
    runTool(pngquant, outputDir, acceptedExitCodes = setOf(0, 98, 99))
    runTool(listOf("optipng", "-o2", "-zm1-9") + names, outputDir)
}

/** Deletes every generated child of [outputDir] but keeps the directory itself. */
private fun clearSprites(outputDir: File) {
    outputDir.listFiles()?.forEach { child ->
        if (child.isDirectory) child.deleteRecursively() else child.delete()
    }
}

private fun writePng(outputDir: File, relativePath: String, sprite: RenderedSprite) {
    val target = outputDir.resolve(relativePath)
    target.parentFile.mkdirs()
    check(ImageIO.write(sprite.image, "png", target)) { "no PNG writer for $target" }
}

/**
 * Every curated prototype by name, with the Space Age dump taking precedence over the base dump
 * when both carry a name (Space Age is the superset and the one the UI runs against).
 */
internal fun loadPrototypes(
    base: File,
    spaceAge: File,
    warn: (String) -> Unit,
): Map<String, JsonObject> {
    val dumps =
        listOf(base, spaceAge)
            .filter { it.isFile }
            .map { file ->
                Json.parseToJsonElement(file.readText()) as JsonObject
            }
    if (dumps.isEmpty()) return emptyMap()
    val byName = LinkedHashMap<String, JsonObject>()
    for (dump in dumps) {
        for (type in SPRITE_PROTOTYPE_TYPES) {
            val prototypes = dump[type] as? JsonObject ?: continue
            for ((name, prototype) in prototypes) {
                if (prototype is JsonObject) byName[name] = prototype
            }
        }
    }
    if (byName.isEmpty()) warn("no curated prototype found in the dump")
    return byName
}
