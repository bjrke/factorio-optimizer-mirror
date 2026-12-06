package de.bjrke.factorio.optimizer.common.game.production

internal actual fun loadPrototypeDump(spaceAge: Boolean): String =
    loadResource("/prototypes/${if (spaceAge) "space-age" else "base"}.json").readText()

internal actual fun loadGameVersionDump(): String =
    loadResource("/prototypes/version.json").readText()

private fun loadResource(s: String) = object {}.javaClass.getResource(s)!!
