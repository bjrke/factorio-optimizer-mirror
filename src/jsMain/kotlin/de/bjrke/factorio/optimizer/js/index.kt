// index.kt is the web entry point; the props type is named after the app component.
@file:Suppress("MatchingDeclarationName")

package de.bjrke.factorio.optimizer.js

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.production.RecipeLoader
import de.bjrke.factorio.optimizer.common.game.production.normalizeTargetFromUrl
import de.bjrke.factorio.optimizer.common.game.production.normalizeTargetToUrl
import de.bjrke.factorio.optimizer.common.game.prototype.BeltTier
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculatorSelection
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsConfig
import de.bjrke.factorio.optimizer.common.game.prototype.ParsedRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.game.prototype.validIntermediateLimit
import de.bjrke.factorio.optimizer.common.game.selection.EMPTY_SELECTION
import de.bjrke.factorio.optimizer.common.game.selection.Selection
import de.bjrke.factorio.optimizer.common.game.selection.excludedMaterialsFromUrl
import de.bjrke.factorio.optimizer.common.game.selection.excludedMaterialsToUrl
import de.bjrke.factorio.optimizer.common.game.selection.selectionFromUrl
import de.bjrke.factorio.optimizer.common.game.selection.selectionString
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import de.bjrke.factorio.optimizer.common.optimize.Optimizer
import de.bjrke.factorio.optimizer.js.component.appFooter
import de.bjrke.factorio.optimizer.js.component.blueprintCopyButton
import de.bjrke.factorio.optimizer.js.component.blueprintPanel
import de.bjrke.factorio.optimizer.js.component.blueprintPreview
import de.bjrke.factorio.optimizer.js.component.planFailurePanel
import de.bjrke.factorio.optimizer.js.component.urlFactorySelector
import de.bjrke.factorio.optimizer.js.component.urlIntermediateLimitInput
import de.bjrke.factorio.optimizer.js.component.urlLogisticsSelector
import de.bjrke.factorio.optimizer.js.component.urlMaterialSelector
import de.bjrke.factorio.optimizer.js.component.urlOptimizationResultPresenter
import de.bjrke.factorio.optimizer.js.component.urlPlanetSelector
import de.bjrke.factorio.optimizer.js.component.urlSpaceAgeToggle
import react.FC
import react.Props
import react.create
import react.dom.client.createRoot
import react.dom.html.ReactHTML.div
import react.useMemo
import tanstack.history.RouterHistory
import tanstack.history.createHashHistory
import tanstack.react.router.RootRoute
import tanstack.react.router.RouteOptions
import tanstack.react.router.RouterOptions
import tanstack.react.router.RouterProvider
import tanstack.react.router.createRootRoute
import tanstack.react.router.createRoute
import tanstack.react.router.createRouter
import tanstack.react.router.useNavigate
import tanstack.react.router.useParams
import tanstack.router.core.ParamName
import tanstack.router.core.RoutePath
import web.cssom.ClassName
import web.dom.document
import web.events.EventHandler
import web.window.window

/** Resolves a real parsed target without interning unknown names or accepting pseudo materials. */
internal fun ParsedRecipe.urlTarget(name: String?): Material {
    val targetName = name ?: "processing-unit"
    return gameCtx.materialRegistry.existing(targetName)?.takeIf { it in materials }
        ?: error("Unknown material '$targetName'")
}

/**
 * The memo key of the web optimizer: its whole configuration except the target, which the result
 * cache looks up separately. Built from the parsed values, not the raw selection string, so two URL
 * forms that parse to different game versions or factory sets never share a cached optimizer —
 * materials are reference-equal per registry, so a stale optimizer would plan with the other game's
 * materials.
 */
internal fun optimizerCacheKey(
    spaceAge: Boolean,
    surface: Surface,
    factories: Set<Factory>,
    intermediateLimit: Int,
    excludedMaterials: Set<Material>,
): String =
    "$spaceAge/$surface/${factories.sorted().joinToString(",") { it.name }}/$intermediateLimit/" +
        excludedMaterials.map { it.name }.sorted().joinToString(",")

class FactorioOptimizerProps {
    private val params = useParams()
    private val navigate = useNavigate()

    var normalizeTarget = normalizeTargetFromUrl(params[ParamName("normalizeTarget")])
    private val selection = params[ParamName("selection")]
    private val stored = selectionFromUrl(selection)
    var spaceAgeEnabled = stored.spaceAge
    var spaceAgeCaptured = stored.spaceAgeCaptured
    var storedSurface = stored.surface
    val surface = if (spaceAgeEnabled) storedSurface else Surface.NAUVIS
    val factoryConfig = FactoryConfig(spaceAgeEnabled, surface)
    var storedFactories = stored.factories
    val factories = factoryConfig.resolveStored(storedFactories)
    var intermediateLimit = validIntermediateLimit(params[ParamName("intermediates")])

    val parsedRecipes = RecipeLoader.forSurface(spaceAgeEnabled, surface)
    val materialRegistry = parsedRecipes.gameCtx.materialRegistry
    var target = parsedRecipes.urlTarget(params[ParamName("target")])
    // a material an extraction recipe supplies or a barrel unbarrels cannot be excluded
    var excludedMaterials =
        materialRegistry.excludedMaterialsFromUrl(params[ParamName("excluded")]) -
            parsedRecipes.nonExcludableMaterials

    // recent target results stay cached; every configuration input drops the optimizer
    val optimizer =
        useMemo(
            optimizerCacheKey(
                spaceAgeEnabled,
                surface,
                factories,
                intermediateLimit,
                excludedMaterials,
            ),
        ) {
            Optimizer(parsedRecipes, factories, intermediateLimit, excludedMaterials)
        }
    val optimizationResult: OptimizationResult = optimizer[target]

    val logisticsConfig = LogisticsConfig(parsedRecipes.logistics, spaceAgeEnabled)
    var storedBelt = stored.belt ?: logisticsConfig.defaultBelt
    val belt =
        storedBelt.takeIf { it in logisticsConfig.availableBelts } ?: logisticsConfig.defaultBelt
    var storedInserter = stored.inserter ?: logisticsConfig.defaultInserter
    val inserter =
        storedInserter.takeIf { it in logisticsConfig.availableInserters }
            ?: logisticsConfig.defaultInserter
    var beltLanes = logisticsConfig.beltLanes(stored.fullBelt)
    var storedBeltEnd = stored.beltEnd
    val beltEnd = storedBeltEnd.takeIf { it.allowedOn(surface) } ?: BeltEnd.CONSTANT_COMBINATOR
    var storedBeltStack = params[ParamName("beltStack")]?.toIntOrNull()
    val beltStack = logisticsConfig.beltStack(storedBeltStack?.toString(), inserter)
    var storedInserterStack = params[ParamName("inserterStack")]?.toIntOrNull()
    val inserterStack = logisticsConfig.inserterStack(storedInserterStack?.toString(), inserter)
    val logistics =
        LogisticsCalculator(
            parsedRecipes.logistics,
            LogisticsCalculatorSelection(
                belt,
                inserter,
                beltLanes,
                beltStack,
                inserterStack,
            ),
        )

    /** The URL the current settings produce; it fully determines the blueprint. */
    val urlKey: String
        get() = createNewUrl()

    private fun createNewUrl(): String {
        val encodedSelection =
            selectionString(
                Selection(
                    storedFactories,
                    spaceAgeEnabled,
                    storedSurface,
                    fullBelt = beltLanes == BeltTier.MAX_LANES,
                    storedBelt,
                    storedInserter,
                    storedBeltEnd,
                    spaceAgeCaptured,
                ),
            )
        // the segment is never empty so the route always matches; '-' marks the all-defaults choice
        val selectionSegment = encodedSelection.ifEmpty { EMPTY_SELECTION }
        val selectedBeltStack = storedBeltStack ?: beltStack
        val selectedInserterStack = storedInserterStack ?: inserterStack
        return "/${normalizeTargetToUrl(normalizeTarget)}/${target.name}/$selectionSegment" +
            "/$selectedBeltStack/$selectedInserterStack/$intermediateLimit/" +
            excludedMaterialsToUrl(excludedMaterials)
    }

    /**
     * Navigates to the URL [change] describes. A text-field edit passes [replace] so typing does
     * not push one history entry per keystroke; a discrete icon click keeps pushing entries.
     */
    fun changeUrl(
        replace: Boolean = false,
        change: FactorioOptimizerProps.() -> Unit = {},
    ) {
        navigate {
            to = RoutePath(apply(change).createNewUrl())
            this.replace = replace
        }
    }
}

val RouterBasedParams =
    FC<Props> {
        val props = FactorioOptimizerProps()
        // the URL fully determines the blueprint, so a render that keeps it reuses the layout
        val preview =
            useMemo(props.urlKey) {
                blueprintPreview(
                    props.optimizationResult,
                    props.logistics,
                    props.normalizeTarget,
                    props.beltEnd,
                    PowerPole.forSelection(props.surface, props.factories),
                )
            }
        div {
            className = ClassName("app-layout")
            div {
                className = ClassName("app-header")
                urlMaterialSelector(props)
                urlPlanetSelector(props)
                urlFactorySelector(props)
                urlLogisticsSelector(props)
                urlIntermediateLimitInput(props)
                urlSpaceAgeToggle(props)
                blueprintCopyButton {
                    outcome = preview.outcome
                    blueprint = preview.blueprint
                }
            }
            div {
                className = ClassName("app-content")
                div {
                    className = ClassName("app-result")
                    urlOptimizationResultPresenter(props)
                }
                blueprintPanel {
                    blueprint = preview.blueprint
                    issues = preview.issues
                }
            }
        }
    }

private fun childRoute(rootRoute: RootRoute, path: String) =
    createRoute(
        RouteOptions(
            getParentRoute = { rootRoute },
            path = RoutePath(path),
            component = RouterBasedParams,
        ),
    )

internal fun createAppRouter(history: RouterHistory = createHashHistory()) =
    createRootRoute().let { rootRoute ->
        val indexRoute =
            childRoute(
                rootRoute,
                $$"/$normalizeTarget/$target/$selection/$beltStack/$inserterStack/$intermediates/$excluded",
            )

        // a URL from before the exclusions has no seventh segment; it still decodes to no
        // exclusions
        val legacyExcludedRoute =
            childRoute(
                rootRoute,
                $$"/$normalizeTarget/$target/$selection/$beltStack/$inserterStack/$intermediates",
            )

        // a pasted short URL has only the target pair; the selection and stacks default
        val shortRoute = childRoute(rootRoute, $$"/$normalizeTarget/$target")

        // a URL from before the intermediate limit has no sixth segment; it still decodes to the
        // default limit
        val legacyRoute =
            childRoute(
                rootRoute,
                $$"/$normalizeTarget/$target/$selection/$beltStack/$inserterStack",
            )

        val catchAllRoute = childRoute(rootRoute, "$")

        rootRoute.addChildren(
            arrayOf(indexRoute, legacyExcludedRoute, legacyRoute, shortRoute, catchAllRoute),
        )

        createRouter(
            RouterOptions(
                routeTree = rootRoute,
                history = history,
                defaultErrorComponent = planFailurePanel,
            ),
        )
    }

fun main() {

    window.onload = EventHandler {
        val root = document.createElement("div")
        root.className = ClassName("app-root")
        document.body.prepend(root)

        document.querySelector("#footer")?.let { footerElement ->
            createRoot(footerElement).render(appFooter.create())
        }

        val appRouter = createAppRouter()
        val app = FC { RouterProvider { router = appRouter } }

        createRoot(root).render(app.create())
    }
}
