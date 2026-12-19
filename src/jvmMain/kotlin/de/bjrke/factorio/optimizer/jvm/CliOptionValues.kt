package de.bjrke.factorio.optimizer.jvm

import de.bjrke.factorio.optimizer.common.blueprint.printing.output.FactorioUrl
import de.bjrke.factorio.optimizer.common.game.production.DEFAULT_NORMALIZE_TARGET
import de.bjrke.factorio.optimizer.common.game.production.RecipeLoader
import de.bjrke.factorio.optimizer.common.game.production.validNormalizeTarget
import de.bjrke.factorio.optimizer.common.game.prototype.BeltTier
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsConfig
import de.bjrke.factorio.optimizer.common.game.prototype.MAX_INTERMEDIATE_LIMIT
import de.bjrke.factorio.optimizer.common.game.prototype.MIN_INTERMEDIATE_LIMIT
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.game.prototype.validIntermediateLimit

/** The first value of a singular `--name=<value>` option; later repeats are ignored. */
internal fun Array<String>.valueOption(name: String): String? = firstOrNull {
    it.startsWith("--$name=")
}
    ?.removePrefix("--$name=")

/** Every value of a repeatable `--name=<value>` option, in command-line order. */
internal fun Array<String>.valueOptions(name: String): List<String> = filter {
    it.startsWith("--$name=")
}
    .map { it.removePrefix("--$name=") }

/**
 * An explicit normalize target must be valid; the URL decoder already falls back to the default.
 */
internal fun resolveNormalizeTarget(args: Array<String>, url: FactorioUrl?): Double {
    val explicit =
        args.valueOption("normalize") ?: return url?.normalizeTarget ?: DEFAULT_NORMALIZE_TARGET
    return validNormalizeTarget(explicit.toDoubleOrNull()) ?: unknownOption("--normalize", explicit)
}

/** An explicit intermediate limit must be an integer in range; the URL value still clamps. */
internal fun resolveIntermediates(args: Array<String>, url: FactorioUrl?): Int {
    val explicit =
        args.valueOption("intermediates") ?: return validIntermediateLimit(url?.intermediates)
    return explicit.toIntOrNull()?.takeIf { it in MIN_INTERMEDIATE_LIMIT..MAX_INTERMEDIATE_LIMIT }
        ?: unknownOption("--intermediates", explicit)
}

/** The game setup and explicit inserter an explicit stack value is validated against. */
internal data class StackContext(
    val spaceAge: Boolean,
    val surface: Surface,
    val selection: String?,
    val explicitInserter: InserterTier?,
)

/**
 * Explicit stack levels must be exact values the selected inserter can realize; URL stack segments
 * keep the [LogisticsConfig] clamp. Returns the explicit or URL raw values for later resolution.
 */
internal fun resolveStacks(
    args: Array<String>,
    url: FactorioUrl?,
    context: StackContext,
): Pair<String?, String?> {
    val beltValue = args.valueOption("belt-stack")
    val inserterValue = args.valueOption("inserter-stack")
    if (beltValue == null && inserterValue == null) return url?.beltStack to url?.inserterStack
    val beltRequested = parseStack("--belt-stack", beltValue)
    val inserterRequested = parseStack("--inserter-stack", inserterValue)
    val config =
        LogisticsConfig(
            RecipeLoader.forSurface(context.spaceAge, context.surface).logistics,
            context.spaceAge,
        )
    val inserter = context.explicitInserter ?: config.inserter(context.selection)
    requireWithin(
        "--belt-stack",
        beltValue,
        beltRequested,
        config.beltStackMin(inserter)..config.beltStackMax,
    )
    requireWithin(
        "--inserter-stack",
        inserterValue,
        inserterRequested,
        config.minStack(inserter)..config.maxStack(inserter),
    )
    return (beltValue ?: url?.beltStack) to (inserterValue ?: url?.inserterStack)
}

private fun parseStack(option: String, raw: String?): Int? = raw?.let { value ->
    value.toIntOrNull() ?: unknownOption(option, value)
}

private fun requireWithin(option: String, raw: String?, requested: Int?, range: IntRange) {
    if (raw != null && requested != null && requested !in range) unknownOption(option, raw)
}

/** Resolves `--belt=` strictly by prototype identifier or exactly one code character. */
internal fun beltTier(value: String?, spaceAge: Boolean) = value?.let { raw ->
    val entry =
        BeltTier.entries.firstOrNull { entry ->
            entry.identifier == raw || (raw.length == 1 && entry.code == raw[0])
        }
    entry?.takeIf { spaceAge || !it.spaceAgeOnly } ?: unknownOption("--belt", raw)
}

/**
 * Resolves `--inserter=` strictly by prototype identifier or exactly one code character, rejecting
 * tiers the layout cannot place or that are unavailable in the base game.
 */
internal fun inserterTier(value: String?, spaceAge: Boolean) = value?.let { raw ->
    val entry =
        InserterTier.entries.firstOrNull { entry ->
            entry.identifier == raw || (raw.length == 1 && entry.code == raw[0])
        }
    entry?.takeIf { it.selectable && (spaceAge || !it.spaceAgeOnly) }
        ?: unknownOption("--inserter", raw)
}

/**
 * Resolves `--factory=` strictly by prototype identifier or code, within the surface's machines.
 */
internal fun machine(value: String, available: Set<Factory>) =
    Factory.entries
        .firstOrNull { entry ->
            entry.identifier == value || entry.code?.toString() == value
        }
        ?.takeIf { it in available } ?: unknownOption("--factory", value)
