package de.bjrke.factorio.optimizer.common.game.production

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The Factorio version the shipped recipe dumps were taken from, e.g. `2.1.25`.
 *
 * It is generated beside the dumps (`version.json`) rather than pinned in code, so recipes and the
 * version that describes them cannot drift apart. A blueprint writes [packed] as its `version`
 * field, which editors validate and the game uses for its migrations.
 */
data class GameVersion(val major: Int, val minor: Int, val patch: Int) {

    /** The game's packed version: `major << 48 | minor << 32 | patch << 16`, with `dev` zero. */
    val packed: Long
        get() = (major.toLong() shl 48) or (minor.toLong() shl 32) or (patch.toLong() shl 16)

    override fun toString() = "$major.$minor.$patch"
}

/** The generated `version.json`, a JSON object with the `major`, `minor` and `patch` fields. */
internal expect fun loadGameVersionDump(): String

/** The rules version behind the prototype dumps, parsed and shared once per process. */
internal val gameVersion: GameVersion by lazy { parseGameVersion(loadGameVersionDump()) }

/** Parses the generated `version.json`; a missing field or a non-object root fails. */
internal fun parseGameVersion(json: String): GameVersion {
    val root = Json.parseToJsonElement(json).jsonObject
    fun field(name: String) = root.getValue(name).jsonPrimitive.int
    return GameVersion(field("major"), field("minor"), field("patch"))
}
