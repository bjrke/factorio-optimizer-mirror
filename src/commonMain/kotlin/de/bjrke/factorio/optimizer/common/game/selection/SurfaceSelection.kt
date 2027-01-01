package de.bjrke.factorio.optimizer.common.game.selection

import de.bjrke.factorio.optimizer.common.game.prototype.Surface

private val surfacesByCode = Surface.entries.filter { it.code != null }.associateBy { it.code }

/**
 * The code the CLI accepts for Nauvis. It stays out of [surfacesByCode] because Nauvis is the
 * default surface and therefore carries no code in a URL; `--planet=n` still names it explicitly.
 */
private val cliSurfaceCodes = mapOf('n' to Surface.NAUVIS)

/**
 * The surface whose code appears in [combinedSelection], or null; Nauvis is the default surface and
 * carries no code.
 */
fun surfaceFromUrl(combinedSelection: String?) = combinedSelection?.firstNotNullOfOrNull {
    surfacesByCode[it]
}

/**
 * Resolves the CLI's `--planet=` value strictly: an exact [Surface.identifier] or exactly one code
 * character. Returns null for anything else, so the caller can reject it.
 */
fun surfaceFromPlanet(planet: String?) =
    Surface.entries.firstOrNull { it.identifier == planet }
        ?: planet?.singleOrNull()?.let { surfacesByCode[it] ?: cliSurfaceCodes[it] }
