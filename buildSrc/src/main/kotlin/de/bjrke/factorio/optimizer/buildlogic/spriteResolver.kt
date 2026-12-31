package de.bjrke.factorio.optimizer.buildlogic

import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * One sprite sheet rectangle to composite, already resolved from a prototype declaration.
 *
 * [sourceX]/[sourceY] are the top-left of the frame inside [file], [width]/[height] the frame size
 * in source pixels. [scale] is the prototype's, so the baker draws the frame at `scale * 2` output
 * pixels per source pixel: Factorio's art is authored at 32 pixels per tile, the preview renders
 * at 64. [shiftX]/[shiftY] are tiles relative to the entity centre.
 *
 * [tint] is a Factorio tint, RGB (optionally RGBA) in `0..1`; it is applied while compositing
 * because the infinity pipe is the same art recoloured.
 */
internal data class SpriteLayer(
    val file: File,
    val sourceX: Int,
    val sourceY: Int,
    val width: Int,
    val height: Int,
    val scale: Double = 1.0,
    val shiftX: Double = 0.0,
    val shiftY: Double = 0.0,
    val tint: List<Double>? = null,
    /** A shadow layer is baked as its own picture, never painted into the entity's image. */
    val drawAsShadow: Boolean = false,
    /**
     * Whether to mirror this layer across the entity's horizontal axis. Factorio draws an
     * underground belt's or loader's output structure with its hood facing back toward the
     * entrance, while the sheet frame is authored facing into it; the art's shadow must stay on the
     * south-east side, so the frame is flipped north-to-south rather than turned around.
     */
    val flipY: Boolean = false,
)

/**
 * The layers of one catalog variant. [mirror] flips the finished picture horizontally about the
 * entity centre before any rotation, which is how the game draws a mirrored machine or inserter.
 */
internal data class SpriteRecipe(val layers: List<SpriteLayer>, val mirror: Boolean = false)

/** How a curated prototype's graphics are laid out; each kind reads a different set of fields. */
internal enum class SpriteKind {
    MACHINE,
    INSERTER,
    BELT,
    UNDERGROUND,
    SPLITTER,
    LOADER,
    PIPE,
    PIPE_TO_GROUND,
    DEFAULT,
}

/** A direction in the bake's north-first order, independent of the app's own direction model. */
internal enum class Facing {
    NORTH,
    EAST,
    SOUTH,
    WEST;

    /** The key Factorio uses for this direction in per-direction sprite objects. */
    val key: String
        get() =
            when (this) {
                NORTH -> "north"
                EAST -> "east"
                SOUTH -> "south"
                WEST -> "west"
            }

    /** The catalog's one-letter variant prefix for this direction. */
    val letter: String
        get() =
            when (this) {
                NORTH -> "n"
                EAST -> "e"
                SOUTH -> "s"
                WEST -> "w"
            }

    /** The axis the two belt lanes of a splitter are offset along, half a tile each way. */
    val perpendicular: Pair<Double, Double>
        get() =
            when (this) {
                NORTH,
                SOUTH -> 0.5 to 0.0
                EAST,
                WEST -> 0.0 to 0.5
            }
}

/**
 * The upstream belt rows of a `belt_animation_set` sheet, ported from FactorioTools'
 * `packages/renderer/src/neighbours/beltGraph.ts` (MIT).
 *
 * A belt sheet has one animation frame per column and one connection pose per row. The bake only
 * uses frame 0; the row is what picks straight versus a curve. `left` is the lane on the left of
 * the belt's facing, the same side the preview's `-l` variant names.
 */
internal object BeltRows {
    private val straightRows =
        mapOf(Facing.NORTH to 2, Facing.EAST to 0, Facing.SOUTH to 3, Facing.WEST to 1)

    private val curveRows =
        mapOf(
            Facing.NORTH to mapOf(BeltSide.LEFT to 6, BeltSide.RIGHT to 4),
            Facing.EAST to mapOf(BeltSide.LEFT to 5, BeltSide.RIGHT to 8),
            Facing.SOUTH to mapOf(BeltSide.LEFT to 9, BeltSide.RIGHT to 11),
            Facing.WEST to mapOf(BeltSide.LEFT to 10, BeltSide.RIGHT to 7),
        )

    fun straight(facing: Facing): Int = straightRows.getValue(facing)

    fun curve(facing: Facing, side: BeltSide): Int = curveRows.getValue(facing).getValue(side)
}

/** Which side of a belt its feed comes from, for [BeltRows.curve]. */
internal enum class BeltSide {
    LEFT,
    RIGHT,
}

/**
 * The pipe connection mask to the prototype's sprite name, the same table the preview's
 * `SpriteVariant.kt` uses: bit 0 north, bit 1 east, bit 2 south, bit 3 west.
 */
internal val PIPE_SPRITES: Map<Int, String> =
    mapOf(
        0 to "straight_vertical_single",
        1 to "ending_up",
        2 to "ending_right",
        3 to "corner_up_right",
        4 to "ending_down",
        5 to "straight_vertical",
        6 to "corner_down_right",
        7 to "t_right",
        8 to "ending_left",
        9 to "corner_up_left",
        10 to "straight_horizontal",
        11 to "t_up",
        12 to "corner_down_left",
        13 to "t_left",
        14 to "t_down",
        15 to "cross",
    )

/**
 * The catalog variants baked for [kind], with [prototype] as the raw `data.raw` entry.
 *
 * A missing or unrecognised graphic shape yields an empty map and a warning instead of failing the
 * whole bake: the preview falls back to the entity's icon for that name.
 */
internal fun resolveEntity(
    kind: SpriteKind,
    prototype: JsonObject,
    artRoot: File,
    warn: (String) -> Unit,
): Map<String, SpriteRecipe> =
    when (kind) {
        SpriteKind.MACHINE -> machineRecipes(prototype, artRoot, warn)
        SpriteKind.INSERTER -> inserterRecipes(prototype, artRoot, warn)
        SpriteKind.BELT -> beltRecipes(prototype, artRoot, warn)
        SpriteKind.UNDERGROUND -> undergroundRecipes(prototype, artRoot, warn)
        SpriteKind.SPLITTER -> splitterRecipes(prototype, artRoot, warn)
        SpriteKind.LOADER -> undergroundRecipes(prototype, artRoot, warn)
        SpriteKind.PIPE -> pipeRecipes(prototype, artRoot, warn)
        SpriteKind.PIPE_TO_GROUND -> pipeToGroundRecipes(prototype, artRoot, warn)
        SpriteKind.DEFAULT -> defaultRecipes(prototype, artRoot, warn)
    }

private fun machineRecipes(
    prototype: JsonObject,
    artRoot: File,
    warn: (String) -> Unit,
): Map<String, SpriteRecipe> {
    val sources = machineSources(prototype, warn)
    val directional = sources.filter { it.directional }
    if (directional.isEmpty()) {
        val layers =
            sources.flatMap { it.at(Facing.NORTH) }.mapNotNull { layerFromJson(it, artRoot) }
        return variantsFor(DEFAULT_MACHINE_VARIANT, layers)
    }
    val facings = directional.flatMap { it.byFacing.keys }.toSet()
    return buildMap {
        for (facing in facings) {
            val layers = sources.flatMap { it.at(facing) }.mapNotNull { layerFromJson(it, artRoot) }
            if (layers.none { !it.drawAsShadow }) continue
            put(facing.letter, SpriteRecipe(layers))
            put("${facing.letter}-m", SpriteRecipe(layers, mirror = true))
        }
    }
}

/**
 * The catalog variant of a machine that has no direction-dependent art. The view draws it as-is
 * whatever the entity's direction: the game only selects another frame where the art has one, so a
 * rotated single frame would show the machine upside down.
 */
private const val DEFAULT_MACHINE_VARIANT = "default"

/** A variant plus its horizontally mirrored twin, or nothing when no body layer survived. */
private fun variantsFor(prefix: String, layers: List<SpriteLayer>): Map<String, SpriteRecipe> {
    if (layers.none { !it.drawAsShadow }) return emptyMap()
    return linkedMapOf(
        prefix to SpriteRecipe(layers),
        "$prefix-m" to SpriteRecipe(layers, mirror = true),
    )
}

/**
 * A machine's layer declarations, optionally one set per direction. [directional] marks a source
 * whose art has direction keys: the game renders those frames per direction, while a plain source
 * is the same picture for every facing.
 */
private data class LayerSource(
    val byFacing: Map<Facing, List<JsonObject>>,
    val directional: Boolean,
) {
    fun at(facing: Facing): List<JsonObject> =
        if (!directional) byFacing.getValue(Facing.NORTH)
        else byFacing[facing] ?: byFacing[Facing.NORTH].orEmpty()
}

/**
 * Every layer source a machine is drawn from: the body, then each working visualisation that is
 * part of the idle body.
 *
 * Visualisations hold body art, not only lights: the foundry's pipe connections, the cryogenic
 * plant's glass and frost rings and the electromagnetic plant's main column are `always_draw`
 * entries whose animation lives beside `graphics_set.animation`. They are appended in declaration
 * order; glow/light layers are dropped because a static preview baking an additive glow as a normal
 * layer would wash out the body, and recipe-tinted masks are dropped because the preview has no
 * recipe to tint them with. Other recipe-tinted layers (an oil refinery's fluid pipes) stay, drawn
 * untinted.
 */
private fun machineSources(prototype: JsonObject, warn: (String) -> Unit): List<LayerSource> {
    val body = machineBodySource(prototype) ?: rocketSiloSource(prototype)
    val extras = bodyVisualisationSources(prototype)
    val sources = listOfNotNull(body) + extras
    if (sources.isEmpty()) {
        lastResortVisualisationSource(prototype)?.let {
            return listOf(it)
        }
        warn("no body layer found")
    }
    return sources
}

/**
 * The machine body from the first shape the game uses for it: a layered animation, the idle
 * animation (centrifuge, electromagnetic plant), a state animation, a lab's `on_animation`, or a
 * boiler's/heat exchanger's `pictures.<direction>.structure`.
 */
private fun machineBodySource(prototype: JsonObject): LayerSource? {
    val graphics = prototype.objectAt("graphics_set")
    if (graphics != null) {
        graphics["animation"]?.let { animation ->
            layerSource(animation, ::layersOf)?.let {
                return it
            }
        }
        graphics.objectAt("idle_animation")?.let { idle ->
            layerSource(idle, ::layersOf)?.let {
                return it
            }
        }
        (graphics["states"] as? JsonArray)?.objects()?.forEach { state ->
            state.objectAt("animation")?.let { animation ->
                layerSource(animation, ::layersOf)?.let {
                    return it
                }
            }
        }
    }
    prototype.objectAt("on_animation")?.let { onAnimation ->
        layerSource(onAnimation, ::layersOf)?.let {
            return it
        }
    }
    prototype.objectAt("pictures")?.let { pictures ->
        layerSource(pictures, ::pictureLayers)?.let {
            return it
        }
    }
    return null
}

/** The rocket silo is assembled from named sprites rather than a `graphics_set.animation`. */
private fun rocketSiloSource(prototype: JsonObject): LayerSource? {
    val base = prototype.objectAt("base_day_sprite") ?: return null
    val sprites =
        listOfNotNull(
            prototype.objectAt("hole_sprite"),
            base,
            prototype.objectAt("base_front_sprite"),
            prototype.objectAt("shadow_sprite"),
        )
    return LayerSource(mapOf(Facing.NORTH to sprites), directional = false)
}

/** Every `always_draw` visualisation drawn in the idle state, in declaration order. */
private fun bodyVisualisationSources(prototype: JsonObject): List<LayerSource> =
    (prototype.objectAt("graphics_set")?.get("working_visualisations") as? JsonArray)
        ?.objects()
        ?.filter { it.isIdleBody() }
        ?.mapNotNull { it.visualisationSource() }
        .orEmpty()

/**
 * A machine whose only body art is a working visualisation: the last resort before the icon
 * fallback, used when no `animation` or `idle_animation` shape is understood.
 */
private fun lastResortVisualisationSource(prototype: JsonObject): LayerSource? {
    val visuals = prototype.objectAt("graphics_set")?.get("working_visualisations") as? JsonArray
    return visuals?.objects()?.firstNotNullOfOrNull { visualisation ->
        visualisation["animation"]?.let { layerSource(it, ::layersOf) }
    }
}

/**
 * One working visualisation's layers. A foundry-style connection stub stores them per direction in
 * `north_animation`/`east_animation`/…, which is direction art even though the body is one frame;
 * everything else lives under `animation`.
 */
private fun JsonObject.visualisationSource(): LayerSource? {
    val perDirection = buildMap {
        for (facing in Facing.entries) {
            val value = objectAt("${facing.key}_animation") ?: continue
            put(facing, layersOf(value))
        }
    }
    val recipeTinted = stringAt("apply_recipe_tint") != null
    if (perDirection.isNotEmpty()) {
        return LayerSource(perDirection, directional = true).bodyLayers(recipeTinted)
    }
    return get("animation")?.let { animation ->
        layerSource(animation, ::layersOf)?.bodyLayers(recipeTinted)
    }
}

/** Whether this visualisation belongs to the idle body: always drawn and not state-restricted. */
private fun JsonObject.isIdleBody(): Boolean {
    if (booleanAt("always_draw") != true) return false
    val states =
        (get("draw_in_states") as? JsonArray)?.primitiveStrings()
            ?: (get("draw_when_states") as? JsonArray)?.primitiveStrings()
    return states == null || states.isEmpty() || "idle" in states
}

/** True for a layer the game blends additively as a light; a static preview leaves those out. */
private fun JsonObject.isGlow(): Boolean =
    booleanAt("draw_as_glow") == true ||
        booleanAt("draw_as_light") == true ||
        stringAt("blend_mode") == "additive"

/** Drops the layers a static, recipe-less preview must not draw: lights and recipe-tinted masks. */
private fun LayerSource.bodyLayers(recipeTinted: Boolean) =
    LayerSource(
        byFacing =
            byFacing.mapValues { (_, layers) ->
                layers.filterNot { it.isGlow() || (recipeTinted && it.isTintMask()) }
            },
        directional = directional,
    )

private fun JsonObject.isTintMask(): Boolean {
    val names =
        listOfNotNull(stringAt("filename")) +
            ((get("filenames") as? JsonArray)?.primitiveStrings().orEmpty())
    return names.any { it.contains("mask", ignoreCase = true) }
}

/** Reads an animation/sprite object into its per-direction layer lists, or a single set. */
private fun layerSource(
    element: JsonElement?,
    extract: (JsonObject) -> List<JsonObject>,
): LayerSource? {
    val json = element as? JsonObject ?: return null
    directionMap(json, extract)?.let {
        return LayerSource(it, directional = true)
    }
    val layers = extract(json)
    if (layers.isEmpty()) return null
    return LayerSource(mapOf(Facing.NORTH to layers), directional = false)
}

/** The layer lists of a direction-keyed object, or null when it has no direction keys. */
private fun directionMap(
    json: JsonObject,
    extract: (JsonObject) -> List<JsonObject>,
): Map<Facing, List<JsonObject>>? {
    val byFacing = buildMap {
        for (facing in Facing.entries) {
            val value = json.objectAt(facing.key) ?: continue
            val layers = extract(value)
            if (layers.isNotEmpty()) put(facing, layers)
        }
    }
    return byFacing.ifEmpty { null }
}

/** An animation's layers; a plain sprite declaration is one layer. */
private fun layersOf(json: JsonObject): List<JsonObject> {
    (json["layers"] as? JsonArray)?.let {
        return it.objects()
    }
    if (json.stringAt("filename") != null || json["filenames"] is JsonArray) return listOf(json)
    return emptyList()
}

/**
 * A `pictures.<direction>` value: the structure layers, else its animation, else a plain sprite.
 */
private fun pictureLayers(value: JsonObject): List<JsonObject> =
    value.objectAt("structure")?.let { layersOf(it) }
        ?: value.objectAt("animation")?.let { layersOf(it) }
        ?: layersOf(value)

private fun inserterRecipes(
    prototype: JsonObject,
    artRoot: File,
    warn: (String) -> Unit,
): Map<String, SpriteRecipe> {
    val layers =
        listOfNotNull(
                prototype.objectAt("platform_picture")?.let { sheetLayer(it, artRoot) },
                prototype.objectAt("hand_base_picture")?.let { layerFromJson(it, artRoot) },
                prototype.objectAt("hand_closed_picture")?.let { layerFromJson(it, artRoot) },
                prototype.objectAt("hand_base_shadow")?.let { layerFromJson(it, artRoot) },
                prototype.objectAt("hand_closed_shadow")?.let { layerFromJson(it, artRoot) },
            )
            .ifEmpty {
                warn("no inserter hand/platform layers")
                emptyList()
            }
    return variantsFor("n", layers)
}

private fun beltRecipes(
    prototype: JsonObject,
    artRoot: File,
    warn: (String) -> Unit,
): Map<String, SpriteRecipe> {
    val sheet = beltSheet(prototype)
    if (sheet == null) {
        warn("no belt_animation_set.animation_set")
        return emptyMap()
    }
    val variants =
        listOf(
            "n-s" to BeltRows.straight(Facing.NORTH),
            "n-l" to BeltRows.curve(Facing.NORTH, BeltSide.LEFT),
            "n-r" to BeltRows.curve(Facing.NORTH, BeltSide.RIGHT),
        )
    return variants
        .mapNotNull { (variant, row) ->
            beltSurface(sheet, artRoot, row)?.let { variant to SpriteRecipe(listOf(it)) }
        }
        .toMap()
}

/**
 * An underground belt or loader: the straight belt surface, then the tunnel art for the input or
 * output end. The output structure is turned a half turn: the sheet frame is authored with its hood
 * facing into the tunnel (the entrance's pose), and the exit is drawn with the hood facing back
 * toward the entrance instead. The belt frame is not cropped to the half that stays visible in the
 * game; the structure covers the rest, which is the documented static approximation.
 */
private fun undergroundRecipes(
    prototype: JsonObject,
    artRoot: File,
    warn: (String) -> Unit,
): Map<String, SpriteRecipe> {
    val sheet = beltSheet(prototype)
    val structure = prototype.objectAt("structure")
    if (sheet == null || structure == null) {
        warn("no belt_animation_set or structure")
        return emptyMap()
    }
    val surface = beltSurface(sheet, artRoot, BeltRows.straight(Facing.NORTH))
    if (surface == null) {
        warn("no straight north belt surface")
        return emptyMap()
    }
    val input = structure.objectAt("direction_in")?.let { sheetLayer(it, artRoot) }
    val output =
        structure.objectAt("direction_out")?.let { sheetLayer(it, artRoot)?.copy(flipY = true) }
    return buildMap {
        if (input != null) put("n-in", SpriteRecipe(listOf(surface, input)))
        if (output != null) put("n-out", SpriteRecipe(listOf(surface, output)))
    }
}

/**
 * A splitter is its own per-direction structure over two belt lanes. The game animates both lanes;
 * the bake draws frame 0 of the straight belt row twice, offset half a tile to either side of the
 * facing, so the lanes sit where the splitter's footprint expects them.
 */
private fun splitterRecipes(
    prototype: JsonObject,
    artRoot: File,
    warn: (String) -> Unit,
): Map<String, SpriteRecipe> {
    val sheet = beltSheet(prototype)
    val structure = prototype.objectAt("structure")
    if (sheet == null || structure == null) {
        warn("no belt_animation_set or structure")
        return emptyMap()
    }
    return Facing.entries
        .mapNotNull { facing ->
            val structureLayer =
                structure.objectAt(facing.key)?.let { layerFromJson(it, artRoot) }
                    ?: return@mapNotNull null
            val row = BeltRows.straight(facing)
            val (dx, dy) = facing.perpendicular
            val laneA = beltSurface(sheet, artRoot, row, dx, dy) ?: return@mapNotNull null
            val laneB = beltSurface(sheet, artRoot, row, -dx, -dy) ?: return@mapNotNull null
            facing.letter to SpriteRecipe(listOf(laneA, laneB, structureLayer))
        }
        .toMap()
}

private fun pipeRecipes(
    prototype: JsonObject,
    artRoot: File,
    warn: (String) -> Unit,
): Map<String, SpriteRecipe> {
    val pictures = prototype.objectAt("pictures")
    if (pictures == null) {
        warn("no pipe pictures")
        return emptyMap()
    }
    return buildMap {
        for ((mask, spriteName) in PIPE_SPRITES) {
            val picture = pictures.objectAt(spriteName)
            val layer = picture?.let { layerFromJson(it, artRoot) }
            if (layer == null) {
                warn("pipe picture '$spriteName' (mask $mask) is missing")
                continue
            }
            put("m$mask", SpriteRecipe(listOf(layer)))
        }
    }
}

private fun pipeToGroundRecipes(
    prototype: JsonObject,
    artRoot: File,
    warn: (String) -> Unit,
): Map<String, SpriteRecipe> {
    val pictures = prototype.objectAt("pictures")
    if (pictures == null) {
        warn("no pipe-to-ground pictures")
        return emptyMap()
    }
    return Facing.entries
        .mapNotNull { facing ->
            val layer = pictures.objectAt(facing.key)?.let { layerFromJson(it, artRoot) }
            if (layer == null) {
                warn("pipe-to-ground picture '${facing.key}' is missing")
                null
            } else {
                facing.letter to SpriteRecipe(listOf(layer))
            }
        }
        .toMap()
}

/** Chests, poles and combinators: one picture, whatever the entity's facing. */
private fun defaultRecipes(
    prototype: JsonObject,
    artRoot: File,
    warn: (String) -> Unit,
): Map<String, SpriteRecipe> {
    val layers =
        ((prototype.objectAt("picture")?.get("layers") as? JsonArray)
                ?: (prototype.objectAt("sprites")?.objectAt("north")?.get("layers") as? JsonArray)
                ?: (prototype.objectAt("pictures")?.get("layers") as? JsonArray)
                ?: (prototype.objectAt("robot_door")?.objectAt("animation")?.get("layers")
                    as? JsonArray))
            ?.objects()
            ?.mapNotNull { layerFromJson(it, artRoot) }
            .orEmpty()
    if (layers.isEmpty()) {
        warn("no picture/sprites/pictures layers")
        return emptyMap()
    }
    return mapOf("default" to SpriteRecipe(layers))
}

private fun beltSheet(prototype: JsonObject): JsonObject? =
    prototype.objectAt("belt_animation_set")?.objectAt("animation_set")

/** One frame of a belt sheet: [row] picks the connection pose, the column is always frame 0. */
private fun beltSurface(
    sheet: JsonObject,
    artRoot: File,
    row: Int,
    shiftX: Double = 0.0,
    shiftY: Double = 0.0,
): SpriteLayer? {
    val base = layerFromJson(sheet, artRoot) ?: return null
    return base.copy(
        sourceX = 0,
        sourceY = row * base.height,
        shiftX = base.shiftX + shiftX,
        shiftY = base.shiftY + shiftY,
    )
}

/** A declaration wrapped in `sheet`, as loader and underground structures are. */
private fun sheetLayer(json: JsonObject, artRoot: File): SpriteLayer? =
    layerFromJson(json.objectAt("sheet") ?: json, artRoot)

/**
 * One layer declaration to a [SpriteLayer], or null when it names no file or frame size.
 *
 * Frame [frame] is only used by tests and non-zero frames; every baked variant uses frame 0. The
 * columns follow the dump's convention: an explicit `x`/`y` wins, otherwise `frame_count` or
 * `line_length` give the column count.
 */
internal fun layerFromJson(json: JsonObject, artRoot: File, frame: Int = 0): SpriteLayer? {
    val filenames = (json["filenames"] as? JsonArray)?.primitiveStrings().orEmpty()
    val single = json.stringAt("filename")
    if (single == null && filenames.isEmpty()) return null
    val width = json.intAt("width") ?: json.intAt("size") ?: return null
    val height = json.intAt("height") ?: json.intAt("size") ?: return null
    // a split sheet (`filenames`/`lines_per_file`) holds a run of rows per file; frame 0 lives in
    // the first file, and a deeper frame has to pick the file its row falls in
    val perFile = framesPerFile(json)
    val fileIndex = if (perFile == Int.MAX_VALUE) 0 else frame / perFile
    val inFile = if (perFile == Int.MAX_VALUE) frame else frame % perFile
    val filename = filenames.getOrNull(fileIndex) ?: single ?: return null
    val (sourceX, sourceY) = frameOrigin(json, inFile)
    return SpriteLayer(
        file = resolveArtFile(filename, artRoot),
        sourceX = sourceX,
        sourceY = sourceY,
        width = width,
        height = height,
        scale = json.doubleAt("scale") ?: 1.0,
        shiftX = json.shift("shift", 0, 0.0),
        shiftY = json.shift("shift", 1, 0.0),
        tint = json.tint(),
        drawAsShadow = json.booleanAt("draw_as_shadow") ?: false,
    )
}

/** Frames one file of a split sheet holds, or `Int.MAX_VALUE` when the sheet is a single file. */
private fun framesPerFile(json: JsonObject): Int {
    val rows = json.intAt("lines_per_file") ?: return Int.MAX_VALUE
    return (sheetColumns(json).toLong() * rows).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

/** The top-left of frame [frame] in a sheet, honouring an explicit `x`/`y` first. */
internal fun frameOrigin(json: JsonObject, frame: Int): Pair<Int, Int> {
    val width = json.intAt("width") ?: json.intAt("size") ?: 0
    val height = json.intAt("height") ?: json.intAt("size") ?: 0
    val explicitX = json.intAt("x")
    val explicitY = json.intAt("y")
    if (explicitX != null || explicitY != null) return (explicitX ?: 0) to (explicitY ?: 0)
    val columns = sheetColumns(json)
    return (frame % columns) * width to (frame / columns) * height
}

/** A sheet's column count: `line_length` wins over `frame_count`, which counts all frames. */
private fun sheetColumns(json: JsonObject): Int =
    (json.intAt("line_length") ?: json.intAt("frame_count") ?: 1).coerceAtLeast(1)

/**
 * Resolves a Factorio `/graphics` path to the installed art.
 *
 * `__base__/graphics/x.png` lives at `<install>/data/base/graphics/x.png`; any other mod prefix
 * (`__space-age__`, `__recycler__`, `__core__`, …) resolves the same way under `<install>/data`.
 */
internal fun resolveArtFile(filename: String, artRoot: File): File {
    if (!filename.startsWith("__")) return File(filename)
    val prefixEnd = filename.indexOf("__", startIndex = 2)
    if (prefixEnd < 0) return File(filename)
    val mod = filename.substring(2, prefixEnd)
    return File(artRoot, "$mod/${filename.substring(prefixEnd + 2)}")
}

private fun JsonObject.objectAt(key: String): JsonObject? = get(key) as? JsonObject

private fun JsonObject.stringAt(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.doubleAt(key: String): Double? =
    (get(key) as? JsonPrimitive)?.content?.toDoubleOrNull()

private fun JsonObject.intAt(key: String): Int? = doubleAt(key)?.toInt()

private fun JsonObject.booleanAt(key: String): Boolean? =
    (get(key) as? JsonPrimitive)?.content?.toBooleanStrictOrNull()

private fun JsonObject.shift(key: String, index: Int, default: Double): Double {
    val values = get(key) as? JsonArray ?: return default
    return (values.getOrNull(index) as? JsonPrimitive)?.content?.toDoubleOrNull() ?: default
}

private fun JsonObject.tint(): List<Double>? {
    val values = get("tint") as? JsonArray ?: return null
    return values.mapNotNull { (it as? JsonPrimitive)?.content?.toDoubleOrNull() }
}

private fun JsonArray.objects(): List<JsonObject> = mapNotNull { it as? JsonObject }

private fun JsonArray.primitiveStrings(): List<String> = mapNotNull {
    (it as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content
}
