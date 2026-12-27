package de.bjrke.factorio.optimizer.jvm

import de.bjrke.factorio.optimizer.common.blueprint.LayoutResult
import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.planning.blueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlanResult
import de.bjrke.factorio.optimizer.common.blueprint.printing.inspection.layoutAscii
import de.bjrke.factorio.optimizer.common.blueprint.printing.json.toJson
import de.bjrke.factorio.optimizer.common.blueprint.printing.output.blueprintString
import de.bjrke.factorio.optimizer.common.blueprint.rowLayout
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.production.ALL_SCIENCE_PACKS
import de.bjrke.factorio.optimizer.common.game.production.DEFAULT_NORMALIZE_TARGET
import de.bjrke.factorio.optimizer.common.game.production.GameVersion
import de.bjrke.factorio.optimizer.common.game.production.RecipeLoader
import de.bjrke.factorio.optimizer.common.game.production.gameVersion
import de.bjrke.factorio.optimizer.common.game.prototype.BeltTier
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.DEFAULT_INTERMEDIATE_LIMIT
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculatorSelection
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsConfig
import de.bjrke.factorio.optimizer.common.game.prototype.ParsedRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.game.selection.excludedMaterialsFromUrl
import de.bjrke.factorio.optimizer.common.game.selection.fullBeltIn
import de.bjrke.factorio.optimizer.common.game.selection.surfaceFromUrl
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import de.bjrke.factorio.optimizer.common.model.factoryProductionComparator
import de.bjrke.factorio.optimizer.common.model.sourceIdentifier
import de.bjrke.factorio.optimizer.common.optimize.Optimizer
import de.bjrke.factorio.optimizer.common.util.superRound
import kotlin.system.exitProcess

/**
 * Which artifact(s) the CLI prints. Several may be requested at once; [order] is the order they are
 * printed in (resolved settings first, the large paste-able string last), so one run can show the
 * settings, the listing, the text layout, the raw JSON and the blueprint string together.
 */
enum class Output(val blueprint: Boolean = false) {
    SETTINGS,
    LISTING,
    LAYOUT(blueprint = true),
    JSON(blueprint = true),
    BLUEPRINT(blueprint = true);

    companion object {
        val order = listOf(SETTINGS, LISTING, LAYOUT, JSON, BLUEPRINT)
    }
}

/** The command line arguments the optimizer understands. */
data class CliArgs(
    val material: String = ALL_SCIENCE_PACKS,
    val spaceAge: Boolean = true,
    val surface: Surface = Surface.NAUVIS,
    /** How a solid belt ends; `--belt-end`/`--cheats` or the URL, clamped to [surface]. */
    val beltEnd: BeltEnd = BeltEnd.CONSTANT_COMBINATOR,
    val normalizeTarget: Double = DEFAULT_NORMALIZE_TARGET,
    /**
     * The `selection` URL segment, decoded by [FactoryConfig]/[LogisticsConfig]/[surfaceFromUrl].
     * Explicit flags and [factories]/[belt]/[inserter]/[fullBelt] override it.
     */
    val selection: String? = null,
    /** Machines to switch on in addition to the URL/default selection, e.g. `--factory=foundry`. */
    val factories: List<Factory> = emptyList(),
    val belt: BeltTier? = null,
    val inserter: InserterTier? = null,
    /** `--full-belt` (both belt lanes); null keeps the URL/default choice. */
    val fullBelt: Boolean? = null,
    val beltStack: String? = null,
    val inserterStack: String? = null,
    /** How many produced materials besides the target the plan may build. */
    val intermediates: Int = DEFAULT_INTERMEDIATE_LIMIT,
    /** The URL's `excluded` segment, resolved against the parsed material registry. */
    val excludedSegment: String? = null,
    /** Explicit `--exclude` names; they replace the URL's list. */
    val excludedNames: List<String> = emptyList(),
    /** The requested [Output]s; empty means the default listing. */
    val outputs: Set<Output> = emptySet(),
)

fun main(args: Array<String>) {
    exitProcess(runCli(args))
}

/**
 * Runs the CLI, writes through [out]/[err] and returns the process exit code. The sinks keep the
 * rejection path testable without replacing the process streams; [main] only adds the exit.
 */
internal fun runCli(
    args: Array<String>,
    out: (String) -> Unit = { println(it) },
    err: (String) -> Unit = { System.err.println(it) },
): Int {
    val cli =
        try {
            parseArgs(args)
        } catch (exception: CliUsageException) {
            err(exception.message ?: "Invalid arguments")
            return 1
        }
    val parsedRecipes = RecipeLoader.forSurface(cli.spaceAge, cli.surface)
    val materialRegistry = parsedRecipes.gameCtx.materialRegistry
    val target = materialRegistry.existing(cli.material)
    if (target == null || target !in parsedRecipes.materials) {
        err("Unknown material '${cli.material}'")
        return 1
    }
    val requestedExclusions =
        try {
            if (cli.excludedNames.isEmpty()) {
                materialRegistry.excludedMaterialsFromUrl(cli.excludedSegment)
            } else {
                resolveExclusions(cli.excludedNames, parsedRecipes.materials)
            }
        } catch (exception: CliUsageException) {
            err(exception.message ?: "Invalid arguments")
            return 1
        }
    // a material an extraction recipe supplies or a barrel unbarrels cannot be excluded
    val excluded = requestedExclusions - parsedRecipes.nonExcludableMaterials

    val run = resolve(cli, parsedRecipes, target, excluded)
    val outputs = cli.outputs.ifEmpty { setOf(Output.LISTING) }
    val blueprintOutputs = Output.order.filter { it.blueprint && it in outputs }
    val outcome =
        if (blueprintOutputs.isEmpty()) null
        else
            blueprintPlan(
                run.result,
                run.logistics,
                cli.normalizeTarget,
                cli.beltEnd.spoilingChest,
            )

    val sections = mutableListOf<() -> Unit>()
    if (Output.SETTINGS in outputs) {
        sections += {
            out(settingsText(cli, run.factories, run.logistics, excluded, gameVersion))
        }
    }
    if (Output.LISTING in outputs) {
        sections += { printListing(run.result, run.logistics, parsedRecipes, cli, out) }
    }
    val blueprintSucceeded =
        sections.addBlueprintSections(outcome, blueprintOutputs, run, cli, OutputSinks(out, err))
    sections.forEach { it() }
    return if (blueprintSucceeded) 0 else 1
}

/**
 * The CLI's output sinks, kept together so the blueprint section builder stays within its budget.
 */
private class OutputSinks(val out: (String) -> Unit, val err: (String) -> Unit)

/** Everything the blueprint outputs need besides the plan itself. */
private data class BlueprintContext(
    val plan: BlueprintPlan,
    val logistics: LogisticsCalculator,
    val beltEnd: BeltEnd,
    val powerPole: PowerPole,
    val out: (String) -> Unit,
) {
    /** Laid out once on the first blueprint output, so a run that prints none never lays it out. */
    val layout by lazy { rowLayout(plan, logistics, beltEnd, powerPole) }
}

/** The resolved configuration and plan one CLI run prints. */
private data class Run(
    val factories: Set<Factory>,
    val logistics: LogisticsCalculator,
    val result: OptimizationResult,
)

/** Resolves the selection and logistics, then optimizes [target] with them. */
private fun resolve(
    cli: CliArgs,
    parsedRecipes: ParsedRecipe,
    target: Material,
    excluded: Set<Material>,
): Run {
    val factoryConfig = FactoryConfig(cli.spaceAge, cli.surface)
    val factories =
        cli.factories.fold(factoryConfig.fromUrl(cli.selection)) { chosen, factory ->
            factoryConfig.add(chosen, factory)
        }

    val logisticsConfig = LogisticsConfig(parsedRecipes.logistics, cli.spaceAge)
    val inserter = cli.inserter ?: logisticsConfig.inserter(cli.selection)
    val belt = cli.belt ?: logisticsConfig.belt(cli.selection)
    val lanes =
        if (cli.fullBelt == true) BeltTier.MAX_LANES
        else logisticsConfig.beltLanes(fullBeltIn(cli.selection))
    val beltStack = logisticsConfig.beltStack(cli.beltStack, inserter)
    val inserterStack = logisticsConfig.inserterStack(cli.inserterStack, inserter)
    val logistics =
        LogisticsCalculator(
            parsedRecipes.logistics,
            LogisticsCalculatorSelection(
                belt,
                inserter,
                lanes,
                beltStack,
                inserterStack,
            ),
        )

    val result = Optimizer(parsedRecipes, factories, cli.intermediates, excluded)[target]
    return Run(factories, logistics, result)
}

/**
 * Appends the requested blueprint outputs. Returns false when the plan cannot be built or the
 * layout has failures; the reasons go to [sinks]' error stream, and JSON/blueprint artifacts are
 * suppressed so a failed generation cannot pass as usable output. The text layout stays available
 * for diagnosis.
 */
private fun MutableList<() -> Unit>.addBlueprintSections(
    outcome: BlueprintPlanResult?,
    outputs: List<Output>,
    run: Run,
    cli: CliArgs,
    sinks: OutputSinks,
): Boolean =
    when (outcome) {
        null -> true
        is BlueprintPlanResult.Unavailable -> {
            sinks.err("No blueprint available: ${outcome.reason}")
            false
        }
        is BlueprintPlanResult.Planned -> {
            // one context, so several outputs print the same layout instead of laying it out again
            val context =
                BlueprintContext(
                    outcome.plan,
                    run.logistics,
                    cli.beltEnd,
                    PowerPole.forSelection(cli.surface, run.factories),
                    sinks.out,
                )
            val failures = context.layout.issues
            if (failures.isNotEmpty()) {
                failures.forEach { sinks.err("Layout issue: ${it.message}") }
                if (Output.LAYOUT in outputs) add { emitBlueprint(Output.LAYOUT, context) }
                false
            } else {
                for (output in outputs) add { emitBlueprint(output, context) }
                true
            }
        }
    }

/** The resolved configuration, so a pasted URL (or the defaults) can be read back at a glance. */
internal fun settingsText(
    cli: CliArgs,
    factories: Set<Factory>,
    logistics: LogisticsCalculator,
    excluded: Set<Material>,
    gameVersion: GameVersion,
) =
    """
    settings
      gameVersion: $gameVersion
      material: ${cli.material}
      spaceAge: ${cli.spaceAge}
      surface: ${cli.surface.identifier}
      beltEnd: ${cli.beltEnd.identifier}
      normalizeTarget: ${cli.normalizeTarget}
      belt: ${logistics.belt.identifier}
      inserter: ${logistics.inserter.identifier}
      beltLanes: ${logistics.lanes}
      beltStack: ${logistics.beltStack}
      inserterStack: ${logistics.inserterStack}
      intermediates: ${cli.intermediates}
      excluded: ${excluded.map { it.name }.sorted().joinToString(", ")}
      factories: ${factories.map { it.identifier }.sorted().joinToString(", ")}
    """
        .trimIndent()

/** Prints the requested blueprint [output]; the non-blueprint outputs never reach here. */
private fun emitBlueprint(output: Output, context: BlueprintContext) {
    blueprintGenerator(output)?.let { context.out(it(context.layout)) }
}

private fun blueprintGenerator(output: Output) =
    when (output) {
        Output.LAYOUT -> ::layout
        Output.JSON -> ::json
        Output.BLUEPRINT -> ::blueprint
        Output.SETTINGS -> null
        Output.LISTING -> null
    }

private fun blueprint(layoutResult: LayoutResult) = blueprintString(json(layoutResult))

private fun json(layoutResult: LayoutResult) = layoutResult.blueprint().toJson()

private fun layout(layoutResult: LayoutResult) = layoutAscii(layoutResult.layoutDump())

/** Prints the per-recipe production listing: rates, machines and how each material is moved. */
private fun printListing(
    result: OptimizationResult,
    logistics: LogisticsCalculator,
    parsedRecipes: ParsedRecipe,
    cli: CliArgs,
    out: (String) -> Unit,
) {
    val normalizeTarget = cli.normalizeTarget
    fun transport(
        factory: Factory,
        material: Material,
        rate: Double,
        isOutput: Boolean,
    ): String {
        val counts = logistics.transport(factory, material, rate, isOutput)
        if (material.isFluid) return "${superRound(counts.pumps)} pumps + pipe"
        val belts = "${superRound(counts.belts)} belts"
        return if (counts.directOutput) belts
        else "$belts + ${superRound(counts.inserters)} inserters"
    }

    result.factories.values.sortedWith(factoryProductionComparator).forEach { production ->
        // an imported pseudo material is named after the real item it supplies
        val name =
            if (Category.IMPORT in production.recipe.categories) production.material.prototypeName
            else production.recipe.name
        out(
            "${superRound(production.amount * normalizeTarget)} x $name in " +
                production.sourceIdentifier(
                    parsedRecipes.surface,
                    parsedRecipes.produces(production.material),
                    cli.spaceAge,
                ),
        )
        production.recipe.ingredients.keys.forEach { material ->
            val rate = production.consumption(material) * normalizeTarget
            val transport = transport(production.factory, material, rate, isOutput = false)
            out("  in  ${material.prototypeName}: ${superRound(rate)} -> $transport")
        }
        production.recipe.result.keys.forEach { material ->
            val rate = production.production(material) * normalizeTarget
            val transport = transport(production.factory, material, rate, isOutput = true)
            out("  out ${material.prototypeName}: ${superRound(rate)} -> $transport")
        }
    }
}
