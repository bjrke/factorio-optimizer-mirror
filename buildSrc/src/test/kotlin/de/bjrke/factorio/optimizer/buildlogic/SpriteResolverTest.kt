package de.bjrke.factorio.optimizer.buildlogic

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private val ART_ROOT = File("/factorio/install/data")

class SpriteResolverTest {

    private val warnings = mutableListOf<String>()

    private fun resolve(kind: SpriteKind, prototype: JsonObject): Map<String, SpriteRecipe> =
        resolveEntity(kind, prototype, ART_ROOT) { warnings += it }

    @Test
    fun `a single-frame machine is baked as default and its mirror`() {
        val prototype = machinePrototype()

        val variants = resolve(SpriteKind.MACHINE, prototype)

        assertEquals(listOf("default", "default-m"), variants.keys.toList())
        val north = variants.getValue("default")
        assertEquals(3, north.layers.size)
        assertEquals(listOf(false, false, true), north.layers.map { it.drawAsShadow })
        assertEquals(File(ART_ROOT, "base/graphics/entity/x/base.png"), north.layers[0].file)
        assertEquals(196, north.layers[0].width)
        assertEquals(192, north.layers[0].height)
        assertEquals(0.5, north.layers[0].scale)
        assertEquals(-0.015625, north.layers[0].shiftX)
        assertEquals(0.078125, north.layers[0].shiftY)
        assertEquals(0, north.layers[0].sourceX)
        assertEquals(0, north.layers[0].sourceY)
        assertTrue(variants.getValue("default-m").mirror)
        assertEquals(north.layers, variants.getValue("default-m").layers)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `machine reads the direction-keyed animation`() {
        val prototype = buildJsonObject {
            putJsonObject("graphics_set") {
                putJsonObject("animation") {
                    putJsonObject("north") {
                        putJsonArray("layers") {
                            add(sprite("__base__/graphics/entity/x/n.png", 64, 64))
                        }
                    }
                }
            }
        }

        val variants = resolve(SpriteKind.MACHINE, prototype)

        assertEquals(setOf("n", "n-m"), variants.keys)
        assertEquals(
            File(ART_ROOT, "base/graphics/entity/x/n.png"),
            variants.getValue("n").layers.single().file,
        )
    }

    @Test
    fun `a direction-keyed body bakes every direction and mirror`() {
        val prototype = buildJsonObject {
            putJsonObject("graphics_set") {
                putJsonObject("animation") {
                    for (facing in Facing.entries) {
                        putJsonObject(facing.key) {
                            putJsonArray("layers") {
                                add(sprite("__base__/graphics/entity/x/${facing.key}.png", 64, 64))
                            }
                        }
                    }
                }
            }
        }

        val variants = resolve(SpriteKind.MACHINE, prototype)

        assertEquals(
            listOf("n", "n-m", "e", "e-m", "s", "s-m", "w", "w-m"),
            variants.keys.toList(),
        )
        assertEquals(
            File(ART_ROOT, "base/graphics/entity/x/south.png"),
            variants.getValue("s").layers.single().file,
        )
        assertTrue(variants.getValue("s-m").mirror)
    }

    @Test
    fun `a split sheet reads the file its frame falls in`() {
        val json = buildJsonObject {
            put(
                "filenames",
                JsonArray(
                    listOf(JsonPrimitive("__base__/a.png"), JsonPrimitive("__base__/b.png")),
                ),
            )
            put("width", 8)
            put("height", 8)
            put("line_length", 8)
            put("lines_per_file", 8)
            put("scale", 0.5)
        }

        val first = assertNotNull(layerFromJson(json, ART_ROOT))
        assertEquals(File(ART_ROOT, "base/a.png"), first.file)
        assertEquals(0, first.sourceX)
        assertEquals(0, first.sourceY)
        // 8 columns x 8 rows per file: frame 66 is the second file's third column
        val deeper = assertNotNull(layerFromJson(json, ART_ROOT, frame = 66))
        assertEquals(File(ART_ROOT, "base/b.png"), deeper.file)
        assertEquals(16, deeper.sourceX)
        assertEquals(0, deeper.sourceY)
    }

    @Test
    fun `an always-drawn visualisation joins the idle body and glows stay out`() {
        val prototype = buildJsonObject {
            putJsonObject("graphics_set") {
                putJsonObject("animation") {
                    putJsonArray("layers") { add(sprite("__base__/body.png", 64, 64)) }
                }
                putJsonArray("working_visualisations") {
                    add(
                        buildJsonObject {
                            put("always_draw", true)
                            putJsonObject("animation") {
                                putJsonArray("layers") {
                                    add(sprite("__base__/glass.png", 40, 40))
                                    add(
                                        buildJsonObject {
                                            put("filename", "__base__/light.png")
                                            put("width", 8)
                                            put("height", 8)
                                            put("scale", 0.5)
                                            put("draw_as_glow", true)
                                        },
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }

        val variants = resolve(SpriteKind.MACHINE, prototype)

        val layers = variants.getValue("default").layers
        assertEquals(2, layers.size)
        assertEquals(File(ART_ROOT, "base/glass.png"), layers[1].file)
    }

    @Test
    fun `a direction-keyed connection stub makes a single-frame machine directional`() {
        val prototype = buildJsonObject {
            putJsonObject("graphics_set") {
                putJsonObject("animation") {
                    putJsonArray("layers") { add(sprite("__base__/body.png", 64, 64)) }
                }
                putJsonArray("working_visualisations") {
                    add(
                        buildJsonObject {
                            put("always_draw", true)
                            for (facing in Facing.entries) {
                                putJsonObject("${facing.key}_animation") {
                                    put("filename", "__base__/${facing.key}-pipe.png")
                                    put("width", 16)
                                    put("height", 16)
                                    put("scale", 0.5)
                                }
                            }
                        },
                    )
                }
            }
        }

        val variants = resolve(SpriteKind.MACHINE, prototype)

        assertEquals(
            listOf("n", "n-m", "e", "e-m", "s", "s-m", "w", "w-m"),
            variants.keys.toList(),
        )
        val south = variants.getValue("s").layers
        assertEquals(2, south.size)
        assertEquals(File(ART_ROOT, "base/south-pipe.png"), south[1].file)
        // the body itself is the same picture in every direction
        assertEquals(variants.getValue("n").layers[0].file, south[0].file)
    }

    @Test
    fun `a visualisation of another state is not part of the idle body`() {
        val prototype = buildJsonObject {
            putJsonObject("graphics_set") {
                putJsonObject("animation") {
                    putJsonArray("layers") { add(sprite("__base__/body.png", 64, 64)) }
                }
                putJsonArray("working_visualisations") {
                    add(
                        buildJsonObject {
                            put("always_draw", true)
                            putJsonArray("draw_in_states") { add(JsonPrimitive("working-1")) }
                            putJsonObject("animation") {
                                putJsonArray("layers") { add(sprite("__base__/arm.png", 16, 16)) }
                            }
                        },
                    )
                }
            }
        }

        assertEquals(
            1,
            resolve(SpriteKind.MACHINE, prototype).getValue("default").layers.size,
        )
    }

    @Test
    fun `machine reads a lab's on_animation and splits its shadow`() {
        val prototype = buildJsonObject {
            putJsonObject("on_animation") {
                putJsonArray("layers") {
                    add(sprite("__base__/graphics/entity/lab/lab.png", 194, 174))
                    add(
                        sprite(
                            "__base__/graphics/entity/lab/lab-shadow.png",
                            242,
                            136,
                            shadow = true,
                        ),
                    )
                }
            }
        }

        val variants = resolve(SpriteKind.MACHINE, prototype)

        assertEquals(2, variants.getValue("default").layers.size)
        assertEquals(1, variants.getValue("default").layers.count { it.drawAsShadow })
    }

    @Test
    fun `inserter composes platform, base, closed hand and shadows`() {
        val prototype = buildJsonObject {
            putJsonObject("platform_picture") {
                putJsonObject("sheet") {
                    put("filename", "__base__/graphics/entity/inserter/inserter-platform.png")
                    put("width", 105)
                    put("height", 79)
                    put(
                        "shift",
                        JsonArray(listOf(JsonPrimitive(0.046875), JsonPrimitive(0.203125))),
                    )
                    put("scale", 0.5)
                }
            }
            putJsonObject("hand_base_picture") {
                put("filename", "__base__/graphics/entity/inserter/inserter-hand-base.png")
                put("width", 32)
                put("height", 136)
                put("scale", 0.25)
            }
            putJsonObject("hand_closed_picture") {
                put("filename", "__base__/graphics/entity/inserter/inserter-hand-closed.png")
                put("width", 72)
                put("height", 164)
                put("scale", 0.25)
            }
            putJsonObject("hand_base_shadow") {
                put("filename", "__base__/graphics/entity/inserter/inserter-hand-base-shadow.png")
                put("width", 32)
                put("height", 132)
                put("scale", 0.25)
                put("draw_as_shadow", true)
            }
            putJsonObject("hand_closed_shadow") {
                put("filename", "__base__/graphics/entity/inserter/inserter-hand-closed-shadow.png")
                put("width", 72)
                put("height", 164)
                put("scale", 0.25)
                put("draw_as_shadow", true)
            }
        }

        val variants = resolve(SpriteKind.INSERTER, prototype)

        assertEquals(listOf("n", "n-m"), variants.keys.toList())
        val layers = variants.getValue("n").layers
        assertEquals(5, layers.size)
        assertEquals(3, layers.count { !it.drawAsShadow })
        assertEquals(2, layers.count { it.drawAsShadow })
        assertEquals(105, layers[0].width)
        assertEquals(0.25, layers[1].scale)
        assertTrue(variants.getValue("n-m").mirror)
    }

    @Test
    fun `working visualisations are the last resort body layers`() {
        val prototype = buildJsonObject {
            putJsonObject("graphics_set") {
                putJsonArray("working_visualisations") {
                    add(
                        buildJsonObject {
                            putJsonObject("animation") {
                                put("filename", "__base__/graphics/entity/x/fire.png")
                                put("width", 41)
                                put("height", 100)
                                put("scale", 0.5)
                            }
                        },
                    )
                }
            }
        }

        val variants = resolve(SpriteKind.MACHINE, prototype)

        assertEquals(
            File(ART_ROOT, "base/graphics/entity/x/fire.png"),
            variants.getValue("default").layers.single().file,
        )
    }

    @Test
    fun `boiler reads pictures north structure`() {
        val prototype = buildJsonObject {
            putJsonObject("pictures") {
                putJsonObject("north") {
                    putJsonObject("structure") {
                        putJsonArray("layers") {
                            add(
                                sprite(
                                    "__base__/graphics/entity/boiler/boiler-N-idle.png",
                                    269,
                                    221,
                                ),
                            )
                            add(
                                sprite(
                                    "__base__/graphics/entity/boiler/boiler-N-shadow.png",
                                    274,
                                    164,
                                    shadow = true,
                                ),
                            )
                        }
                    }
                }
            }
        }

        val variants = resolve(SpriteKind.MACHINE, prototype)

        assertEquals(setOf("n", "n-m"), variants.keys)
        assertEquals(2, variants.getValue("n").layers.size)
    }

    @Test
    fun `rocket silo is assembled from its named sprites`() {
        val prototype = buildJsonObject {
            put("base_day_sprite", sprite("__base__/graphics/entity/rocket-silo/06.png", 628, 612))
            putJsonObject("base_front_sprite") {
                put("filename", "__base__/graphics/entity/rocket-silo/14.png")
                put("width", 586)
                put("height", 262)
            }
            putJsonObject("shadow_sprite") {
                put("filename", "__base__/graphics/entity/rocket-silo/00.png")
                put("width", 656)
                put("height", 600)
                put("draw_as_shadow", true)
            }
        }

        val variants = resolve(SpriteKind.MACHINE, prototype)

        val layers = variants.getValue("default").layers
        assertEquals(3, layers.size)
        assertEquals(1, layers.count { it.drawAsShadow })
        assertEquals(586, layers[1].width)
    }

    @Test
    fun `belt rows are the north straight, left curve and right curve`() {
        val prototype = beltPrototype()

        val variants = resolve(SpriteKind.BELT, prototype)

        assertEquals(listOf("n-s", "n-l", "n-r"), variants.keys.toList())
        val layers = variants.mapValues { it.value.layers.single() }
        assertEquals(BeltRows.straight(Facing.NORTH), 2)
        assertEquals(BeltRows.curve(Facing.NORTH, BeltSide.LEFT), 6)
        assertEquals(BeltRows.curve(Facing.NORTH, BeltSide.RIGHT), 4)
        assertEquals(listOf(256, 768, 512), layers.values.map { it.sourceY })
        assertEquals(128, layers.getValue("n-s").width)
        assertEquals(0.5, layers.getValue("n-s").scale)
        assertEquals(
            File(ART_ROOT, "base/graphics/entity/belt/belt.png"),
            layers.getValue("n-s").file,
        )
    }

    @Test
    fun `belt row table covers every direction`() {
        assertEquals(listOf(2, 0, 3, 1), Facing.entries.map { BeltRows.straight(it) })
        assertEquals(
            listOf(6, 5, 9, 10),
            Facing.entries.map { BeltRows.curve(it, BeltSide.LEFT) },
        )
        assertEquals(
            listOf(4, 8, 11, 7),
            Facing.entries.map { BeltRows.curve(it, BeltSide.RIGHT) },
        )
    }

    @Test
    fun `underground keeps the belt surface under the two ends`() {
        val prototype =
            beltPrototype()
                .withStructure(
                    buildJsonObject {
                        putJsonObject("direction_in") {
                            putJsonObject("sheet") {
                                put("filename", "__base__/graphics/entity/underground/ug.png")
                                put("width", 192)
                                put("height", 192)
                                put("y", 192)
                                put("scale", 0.5)
                            }
                        }
                        putJsonObject("direction_out") {
                            putJsonObject("sheet") {
                                put("filename", "__base__/graphics/entity/underground/ug.png")
                                put("width", 192)
                                put("height", 192)
                                put("scale", 0.5)
                            }
                        }
                    },
                )

        val variants = resolve(SpriteKind.UNDERGROUND, prototype)

        assertEquals(listOf("n-in", "n-out"), variants.keys.toList())
        val input = variants.getValue("n-in").layers
        assertEquals(2, input.size)
        assertEquals(256, input[0].sourceY)
        assertEquals(192, input[1].sourceY)
        assertFalse(input[1].flipY)
        val output = variants.getValue("n-out").layers
        assertEquals(0, output[1].sourceY)
        // the exit's hood faces back toward the entrance, so its authored frame is flipped
        assertTrue(output[1].flipY)
    }

    @Test
    fun `splitter uses real per-direction structure over two belt lanes`() {
        val prototype =
            beltPrototype()
                .withStructure(
                    buildJsonObject {
                        for (facing in Facing.entries) {
                            putJsonObject(facing.key) {
                                put(
                                    "filename",
                                    "__base__/graphics/entity/splitter/${facing.key}.png",
                                )
                                put("width", 160)
                                put("height", 70)
                                put("frame_count", 32)
                                put("line_length", 8)
                                put(
                                    "shift",
                                    JsonArray(listOf(JsonPrimitive(0.21875), JsonPrimitive(0.0))),
                                )
                                put("scale", 0.5)
                            }
                        }
                    },
                )

        val variants = resolve(SpriteKind.SPLITTER, prototype)

        assertEquals(listOf("n", "e", "s", "w"), variants.keys.toList())
        val north = variants.getValue("n").layers
        assertEquals(3, north.size)
        assertEquals(listOf(256, 256), north.take(2).map { it.sourceY })
        assertEquals(listOf(0.5, -0.5), north.take(2).map { it.shiftX })
        assertEquals(listOf(0.0, 0.0), north.take(2).map { it.shiftY })
        assertEquals(0.21875, north[2].shiftX)
        val east = variants.getValue("e").layers
        assertEquals(listOf(0, 0), east.take(2).map { it.sourceY })
        assertEquals(listOf(0.5, -0.5), east.take(2).map { it.shiftY })
    }

    @Test
    fun `pipe bakes every connection mask and keeps the tint`() {
        val prototype = buildJsonObject {
            putJsonObject("pictures") {
                for ((_, name) in PIPE_SPRITES) {
                    putJsonObject(name) {
                        put("filename", "__base__/graphics/entity/pipe/$name.png")
                        put("width", 128)
                        put("height", 128)
                        put("scale", 0.5)
                        if (name == "cross") {
                            putJsonArray("tint") {
                                add(0.5)
                                add(0.5)
                                add(1.0)
                            }
                        }
                    }
                }
            }
        }

        val variants = resolve(SpriteKind.PIPE, prototype)

        assertEquals(16, variants.size)
        assertEquals(
            File(ART_ROOT, "base/graphics/entity/pipe/corner_up_right.png"),
            variants.getValue("m3").layers.single().file,
        )
        assertEquals(listOf(0.5, 0.5, 1.0), variants.getValue("m15").layers.single().tint)
        assertEquals(null, variants.getValue("m0").layers.single().tint)
    }

    @Test
    fun `pipe-to-ground bakes the four real pictures`() {
        val prototype = buildJsonObject {
            putJsonObject("pictures") {
                for (facing in Facing.entries) {
                    putJsonObject(facing.key) {
                        put("filename", "__base__/graphics/entity/pipe-to-ground/${facing.key}.png")
                        put("width", 128)
                        put("height", 128)
                        put("scale", 0.5)
                    }
                }
            }
        }

        val variants = resolve(SpriteKind.PIPE_TO_GROUND, prototype)

        assertEquals(listOf("n", "e", "s", "w"), variants.keys.toList())
        assertEquals(
            File(ART_ROOT, "base/graphics/entity/pipe-to-ground/west.png"),
            variants.getValue("w").layers.single().file,
        )
    }

    @Test
    fun `default bakes a chest picture with its shadow`() {
        val prototype = buildJsonObject {
            putJsonObject("picture") {
                putJsonArray("layers") {
                    add(sprite("__base__/graphics/entity/chest/chest.png", 62, 72))
                    add(
                        sprite(
                            "__base__/graphics/entity/chest/chest-shadow.png",
                            104,
                            40,
                            shadow = true,
                        ),
                    )
                }
            }
        }

        val variants = resolve(SpriteKind.DEFAULT, prototype)

        assertEquals(listOf("default"), variants.keys.toList())
        assertEquals(2, variants.getValue("default").layers.size)
        assertEquals(1, variants.getValue("default").layers.count { it.drawAsShadow })
    }

    @Test
    fun `a logistic chest reads its robot-door animation body and shadow`() {
        val prototype = buildJsonObject {
            putJsonObject("robot_door") {
                putJsonObject("animation") {
                    putJsonArray("layers") {
                        add(
                            buildJsonObject {
                                put(
                                    "filename",
                                    "__base__/graphics/entity/logistic-chest/buffer-chest.png",
                                )
                                put("width", 66)
                                put("height", 74)
                                put("frame_count", 7)
                                put("scale", 0.5)
                            },
                        )
                        add(
                            buildJsonObject {
                                put(
                                    "filename",
                                    "__base__/graphics/entity/logistic-chest/logistic-chest-shadow.png",
                                )
                                put("width", 112)
                                put("height", 46)
                                put("repeat_count", 7)
                                put("draw_as_shadow", true)
                                put("scale", 0.5)
                            },
                        )
                    }
                }
            }
        }

        val variants = resolve(SpriteKind.DEFAULT, prototype)

        assertEquals(listOf("default"), variants.keys.toList())
        val layers = variants.getValue("default").layers
        assertEquals(2, layers.size)
        assertEquals(listOf(false, true), layers.map { it.drawAsShadow })
        assertEquals(
            File(ART_ROOT, "base/graphics/entity/logistic-chest/buffer-chest.png"),
            layers[0].file,
        )
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `the curated entities include the selectable logistic chests`() {
        val chests = SPRITE_ENTITIES.filter { it.name in setOf("buffer-chest", "storage-chest") }

        assertEquals(listOf("buffer-chest", "storage-chest"), chests.map { it.name })
        assertEquals(listOf(SpriteKind.DEFAULT, SpriteKind.DEFAULT), chests.map { it.kind })
    }

    @Test
    fun `a pole's direction count stays a single frame`() {
        val prototype = buildJsonObject {
            putJsonObject("pictures") {
                putJsonArray("layers") {
                    add(
                        sprite(
                            "__base__/graphics/entity/pole/pole.png",
                            72,
                            220,
                            directionCount = 4,
                        ),
                    )
                }
            }
        }

        val layer = resolve(SpriteKind.DEFAULT, prototype).getValue("default").layers.single()

        assertEquals(0, layer.sourceX)
        assertEquals(0, layer.sourceY)
        assertEquals(72, layer.width)
        assertEquals(220, layer.height)
    }

    @Test
    fun `frame origin honours explicit coordinates first`() {
        val explicit = buildJsonObject {
            put("width", 8)
            put("height", 8)
            put("frame_count", 16)
            put("x", 24)
            put("y", 16)
        }
        assertEquals(24 to 16, frameOrigin(explicit, 3))
    }

    @Test
    fun `frame origin uses line length when there is no frame count`() {
        val sheet = buildJsonObject {
            put("width", 8)
            put("height", 8)
            put("line_length", 8)
        }

        assertEquals(24 to 0, frameOrigin(sheet, 3))
        assertEquals(24 to 8, frameOrigin(sheet, 11))
    }

    @Test
    fun `frame origin prefers line length over the total frame count`() {
        val sheet = buildJsonObject {
            put("width", 8)
            put("height", 8)
            put("frame_count", 128)
            put("line_length", 8)
        }

        assertEquals(24 to 0, frameOrigin(sheet, 3))
    }

    @Test
    fun `frame origin treats frame count as the column count`() {
        val sheet = buildJsonObject {
            put("width", 8)
            put("height", 8)
            put("frame_count", 2)
            put("line_length", 2)
        }

        assertEquals(8 to 8, frameOrigin(sheet, 3))
        assertEquals(0 to 0, frameOrigin(sheet, 0))
    }

    @Test
    fun `space-age and mod prefixes resolve under the install data directory`() {
        assertEquals(
            File(ART_ROOT, "space-age/graphics/entity/biolab/biolab-anim.png"),
            resolveArtFile("__space-age__/graphics/entity/biolab/biolab-anim.png", ART_ROOT),
        )
        assertEquals(
            File(ART_ROOT, "recycler/graphics/entity/recycler/recycler-N.png"),
            resolveArtFile("__recycler__/graphics/entity/recycler/recycler-N.png", ART_ROOT),
        )
    }

    @Test
    fun `the space-age dump wins over the base dump`() {
        val directory = Files.createTempDirectory("sprite-dumps").toFile()
        try {
            directory.resolve("base.json").writeText("""{"pipe":{"pipe":{"marker":"base"}}}""")
            directory
                .resolve("space-age.json")
                .writeText("""{"pipe":{"pipe":{"marker":"space-age"}}}""")

            val prototypes =
                loadPrototypes(
                    directory.resolve("base.json"),
                    directory.resolve("space-age.json"),
                ) {}

            assertEquals(
                "space-age",
                prototypes.getValue("pipe").getValue("marker").jsonPrimitive.content,
            )
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `an unknown shape warns and resolves to nothing`() {
        assertEquals(emptyMap(), resolve(SpriteKind.MACHINE, buildJsonObject {}))
        assertEquals(emptyMap(), resolve(SpriteKind.INSERTER, buildJsonObject {}))
        assertTrue(warnings.isNotEmpty())
    }
}

private fun machinePrototype(): JsonObject = buildJsonObject {
    putJsonObject("graphics_set") {
        putJsonObject("animation") {
            putJsonArray("layers") {
                add(
                    sprite(
                        "__base__/graphics/entity/x/base.png",
                        196,
                        192,
                        shift = listOf(-0.015625, 0.078125),
                    ),
                )
                add(
                    sprite(
                        "__base__/graphics/entity/x/anim.png",
                        140,
                        160,
                        shift = listOf(0.03125, -0.5),
                        frameCount = 64,
                        lineLength = 8,
                    ),
                )
                add(
                    sprite(
                        "__base__/graphics/entity/x/shadow.png",
                        78,
                        168,
                        shift = listOf(1.703125, 0.046875),
                        lineLength = 8,
                        shadow = true,
                    ),
                )
            }
        }
    }
}

private fun beltPrototype(): JsonObject = buildJsonObject {
    putJsonObject("belt_animation_set") {
        putJsonObject("animation_set") {
            put("filename", "__base__/graphics/entity/belt/belt.png")
            put("size", 128)
            put("scale", 0.5)
            put("frame_count", 16)
            put("direction_count", 20)
        }
    }
}

private fun JsonObject.withStructure(structure: JsonObject): JsonObject =
    JsonObject(this + ("structure" to structure))

private fun sprite(
    filename: String,
    width: Int,
    height: Int,
    shift: List<Double> = emptyList(),
    scale: Double = 0.5,
    frameCount: Int? = null,
    lineLength: Int? = null,
    directionCount: Int? = null,
    shadow: Boolean = false,
): JsonObject = buildJsonObject {
    put("filename", filename)
    put("width", width)
    put("height", height)
    put("scale", scale)
    if (shift.isNotEmpty())
        put("shift", JsonArray(shift.map { kotlinx.serialization.json.JsonPrimitive(it) }))
    frameCount?.let { put("frame_count", it) }
    lineLength?.let { put("line_length", it) }
    directionCount?.let { put("direction_count", it) }
    if (shadow) put("draw_as_shadow", true)
}
