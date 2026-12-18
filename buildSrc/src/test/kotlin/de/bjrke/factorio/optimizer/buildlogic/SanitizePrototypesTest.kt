package de.bjrke.factorio.optimizer.buildlogic

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class SanitizePrototypesTest {
    @Test
    fun `a corrupt second dump leaves all outputs unchanged`() {
        val root = Files.createTempDirectory("sanitize-prototypes").toFile()
        try {
            val rawDir = root.resolve("raw").apply { mkdirs() }
            val outputDir = root.resolve("output").apply { mkdirs() }
            val original =
                mapOf(
                    "base.json" to "{\"recipe\":{\"old-base\":{}}}\n",
                    "space-age.json" to "{\"recipe\":{\"old-space-age\":{}}}\n",
                    "version.json" to "{\"major\":2,\"minor\":1,\"patch\":25}\n",
                )
            for ((name, content) in original) outputDir.resolve(name).writeText(content)

            rawDir
                .resolve("base.json")
                .writeText(
                    """{"recipe":{"new-base":{"type":"recipe","name":"new-base"}}}""",
                )
            rawDir.resolve("space-age.json").writeText("{ corrupt")

            assertFails { sanitizePrototypes(rawDir, outputDir) }

            val actual = original.keys.associateWith { outputDir.resolve(it).readText() }
            assertEquals(original, actual)
        } finally {
            root.deleteRecursively()
        }
    }
}
