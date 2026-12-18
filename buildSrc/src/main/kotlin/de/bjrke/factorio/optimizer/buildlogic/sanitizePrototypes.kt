package de.bjrke.factorio.optimizer.buildlogic

import java.io.File
import org.gradle.api.logging.Logging

private val LOGGER = Logging.getLogger("de.bjrke.factorio.optimizer.buildlogic.sanitizePrototypes")

/**
 * Sanitizes every available variant before writing any output, so a bad second dump cannot leave
 * resources from different game versions.
 */
fun sanitizePrototypes(rawDir: File, outputDir: File) {
    val dumps =
        listOf("base", "space-age").mapNotNull { variant ->
            val rawSource = rawDir.resolve("$variant.json")
            val target = outputDir.resolve("$variant.json")
            val source =
                when {
                    rawSource.exists() -> rawSource
                    target.exists() -> target
                    else -> {
                        LOGGER.warn("Skipping missing $target")
                        return@mapNotNull null
                    }
                }

            target to sanitizePrototypeDump(source)
        }
    val version = gameVersion(rawDir, outputDir)

    outputDir.mkdirs()
    for ((target, content) in dumps) {
        target.writeText(content)
        LOGGER.lifecycle("Sanitized $target (${target.length()} bytes)")
    }

    val versionTarget = outputDir.resolve("version.json")
    if (version == null) {
        LOGGER.lifecycle("Kept $versionTarget (no raw dump log to read)")
    } else {
        versionTarget.writeText(version)
        LOGGER.lifecycle("Wrote $versionTarget")
    }
}
