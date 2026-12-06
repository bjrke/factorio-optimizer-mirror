package de.bjrke.factorio.optimizer.buildlogic

import java.io.File
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.gradle.api.logging.Logging

private val LOGGER = Logging.getLogger("de.bjrke.factorio.optimizer.buildlogic.gameVersion")

/** The version banner `factorio --dump-data` writes to its log. */
private val VERSION_LINE = Regex("""Factorio (\d+)\.(\d+)\.(\d+)""")

/**
 * Writes `version.json` beside the sanitized dumps: the Factorio version the recipes came from.
 *
 * It is read from the raw dump logs, not from a code constant, so the version cannot drift from the
 * data. A blueprint carries its packed form as `version` and the UI and CLI show it. Both variants
 * come from one [dumpPrototypes] run and must agree. When the logs are gone (a `clean` checkout
 * without a dump) an already generated file is kept.
 */
fun writeGameVersion(rawDir: File, outputDir: File) {
    val versions =
        listOf("base", "space-age")
            .mapNotNull { variant ->
                val log = rawDir.resolve(variant).resolve("factorio-current.log")
                if (!log.exists()) return@mapNotNull null
                VERSION_LINE.find(log.readText())?.let { match ->
                    Triple(
                        match.groupValues[1].toInt(),
                        match.groupValues[2].toInt(),
                        match.groupValues[3].toInt(),
                    )
                }
            }
            .toSet()

    val target = outputDir.resolve("version.json")
    if (versions.isEmpty()) {
        check(target.exists()) {
            "no raw dump log under $rawDir and no $target; run ./gradlew dumpPrototypes first"
        }
        LOGGER.lifecycle("Kept $target (no raw dump log to read)")
        return
    }
    check(versions.size == 1) {
        "the base and Space Age dumps came from different versions: $versions"
    }
    val (major, minor, patch) = versions.single()

    val json = buildJsonObject {
        put("major", major)
        put("minor", minor)
        put("patch", patch)
    }
        .toString()
    target.writeText("$json\n")
    LOGGER.lifecycle("Wrote $target (Factorio $major.$minor.$patch)")
}
