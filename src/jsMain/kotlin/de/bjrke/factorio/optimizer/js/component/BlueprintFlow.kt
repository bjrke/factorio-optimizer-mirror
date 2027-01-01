// Light-mode detekt cannot see external members or the other declarations grouped in this React
// file.
@file:Suppress("UnusedParameter", "MatchingDeclarationName")

package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.MaterialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.TransportEntity
import de.bjrke.factorio.optimizer.common.core.model.Material
import emotion.react.css
import js.promise.Promise
import js.promise.await
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import react.ChildrenBuilder
import react.FC
import react.Key
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.svg.ReactSVG.path
import react.dom.svg.ReactSVG.svg
import react.useEffect
import react.useMemo
import react.useState
import web.cssom.ClassName
import web.cssom.Display
import web.cssom.Position
import web.cssom.StrokeLinecap
import web.cssom.StrokeLinejoin
import web.cssom.absolute
import web.cssom.block
import web.cssom.constants.none
import web.cssom.pct
import web.cssom.px
import web.cssom.round

internal external interface BlueprintFlowOverlayProps : Props {
    var flow: MaterialFlow
    var colors: Map<String, FlowColor>
    var minX: Int
    var minY: Int
    var gridWidth: Double
    var gridHeight: Double
    var tileSize: Double
}

private const val CASING_WIDTH = 4.0
private const val FLOW_WIDTH = 3.0
private const val ARROW_CASING_WIDTH = 0.75
/** Dash and gap in screen pixels; the wide gap keeps buried routes visually separate. */
private const val UNDERGROUND_DASH_PATTERN = "6 16"

/**
 * Loads icon colors through the existing cache, then assigns one distinct palette per blueprint.
 */
internal fun useFlowColors(
    flow: MaterialFlow,
    loadColor: (String) -> Promise<String?> = ::iconColorCss,
): Map<String, FlowColor> {
    val materials =
        useMemo(flow) {
            flow.nodes
                .flatMap { ((it.entity as? TransportEntity)?.materials ?: emptySet()) }
                .plus(flow.edges.map { it.material })
                .associateBy { it.name }
                .values
                .sortedBy { it.name }
        }
    val key = materials.joinToString(",") { "${it.name}:${it.prototypeName}" }
    val (iconColors, setIconColors) = useState<Map<String, String?>>(emptyMap())
    useEffect(key) {
        setIconColors(emptyMap())
        val loaded = coroutineScope {
            materials
                .map { material ->
                    async(start = CoroutineStart.UNDISPATCHED) {
                        material.name to loadColor(material.prototypeName).await()
                    }
                }
                .awaitAll()
                .toMap()
        }
        coroutineContext.ensureActive()
        setIconColors(loaded)
    }
    return flowColors(materials.map { it.name }, iconColors)
}

/**
 * Draws the shared material graph above the sprites without intercepting their hover targets.
 * Underground paths come first because SVG paints later siblings on top.
 */
internal val blueprintFlowOverlay =
    FC<BlueprintFlowOverlayProps>("blueprintFlowOverlay") { props ->
        val paths = useMemo(props.flow) { flowDrawPaths(props.flow).sortedBy { !it.underground } }
        div {
            // Emotion replaces className on an element that also has css; this plain wrapper keeps
            // a stable hook for browser tests without changing the SVG's generated style class.
            className = ClassName("blueprint-flow-overlay")
            svg {
                viewBox = "0 0 ${props.gridWidth} ${props.gridHeight}"
                width = props.gridWidth
                height = props.gridHeight
                css {
                    position = Position.absolute
                    left = 0.px
                    top = 0.px
                    width = 100.pct
                    height = 100.pct
                    display = Display.block
                    pointerEvents = none
                }
                for (flowPath in paths) {
                    drawFlowPath(flowPath, props)
                }
            }
        }
    }

private fun ChildrenBuilder.drawFlowPath(
    flowPath: FlowDrawPath,
    props: BlueprintFlowOverlayProps,
) {
    val points = flowPath.points.map { it.screen(props) }
    val control = flowPath.control?.screen(props)
    val data = flowPathData(points, control)
    if (data.isEmpty()) return
    val color = flowColor(flowPath.material, props.colors)
    val core = color.core.toCss()
    val widthScale = if (flowPath.bold) 2.0 else 1.0
    flowSvgPath(flowPath, data, color.casing, CASING_WIDTH * widthScale, "casing")
    flowSvgPath(flowPath, data, core, FLOW_WIDTH * widthScale, "core")
    if (flowPath.arrow) {
        flowArrowData(points, control, widthScale).forEachIndexed { index, arrow ->
            path {
                key = Key("${flowPath.id}-arrow-$index")
                d = arrow
                fill = core
                stroke = color.casing
                strokeWidth = ARROW_CASING_WIDTH
                strokeLinejoin = StrokeLinejoin.round
            }
        }
    }
}

private fun ChildrenBuilder.flowSvgPath(
    flowPath: FlowDrawPath,
    data: String,
    color: String,
    width: Double,
    layer: String,
) {
    path {
        key = Key("${flowPath.id}-$layer")
        d = data
        fill = "none"
        stroke = color
        strokeWidth = width
        strokeLinecap = StrokeLinecap.round
        strokeLinejoin = StrokeLinejoin.round
        if (flowPath.underground) strokeDasharray = UNDERGROUND_DASH_PATTERN
    }
}

private fun FlowPoint.screen(props: BlueprintFlowOverlayProps) =
    FlowPoint(
        (x - props.minX) * props.tileSize,
        (y - props.minY) * props.tileSize,
    )

/** A deterministic fallback for a standalone renderer with an incomplete palette. */
private fun flowColor(material: Material, colors: Map<String, FlowColor>): FlowColor =
    colors[material.name]
        ?: FlowColor(
            OklchColor(0.62, 0.16, (material.index * 137.508) % 360),
            FLOW_CASING_CSS,
        )
