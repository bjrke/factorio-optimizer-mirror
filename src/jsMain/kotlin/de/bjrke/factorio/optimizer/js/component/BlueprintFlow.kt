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
import kotlin.math.hypot
import kotlinx.coroutines.ensureActive
import react.ChildrenBuilder
import react.FC
import react.Key
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.svg.ReactSVG.path
import react.dom.svg.ReactSVG.svg
import react.dom.svg.StrokeLinecap
import react.dom.svg.StrokeLinejoin
import react.useEffect
import react.useMemo
import react.useState
import web.cssom.ClassName
import web.cssom.Display
import web.cssom.None
import web.cssom.Position
import web.cssom.pct
import web.cssom.px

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
/** Dash and gap in screen pixels; the wide gap keeps buried routes visually separate. */
private const val UNDERGROUND_DASH_PATTERN = "6 16"

/**
 * Loads icon colors through the existing cache, then assigns one distinct palette per blueprint.
 */
internal fun useFlowColors(
    flow: MaterialFlow,
    loadColor: (String) -> Promise<String?> = ::iconColor,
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
        val loaded = materials.associate { material ->
            material.name to loadColor(material.prototypeName).await()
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
                    pointerEvents = None.none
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
        val arrow = flowArrowData(points, control)
        if (arrow != null) {
            path {
                key = Key("${flowPath.id}-arrow")
                d = arrow
                fill = core
                stroke = color.casing
                strokeWidth = 1.5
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

/** The rounded-polyline SVG data shared by the casing and the colored core. */
internal fun flowPathData(points: List<FlowPoint>, control: FlowPoint? = null): String {
    if (points.size < 2) return ""
    if (control != null) {
        return "M ${points[0].x} ${points[0].y} Q ${control.x} ${control.y} " +
            "${points[1].x} ${points[1].y}"
    }
    if (points.size == 2) {
        return "M ${points[0].x} ${points[0].y} L ${points[1].x} ${points[1].y}"
    }
    return buildString {
        append("M ${points[0].x} ${points[0].y}")
        for (index in 1 until points.lastIndex) {
            if (index == 1) {
                val start = points[index].midpoint(points[index - 1])
                append(" L ${start.x} ${start.y}")
            }
            val end = points[index + 1].midpoint(points[index])
            append(" Q ${points[index].x} ${points[index].y} ${end.x} ${end.y}")
        }
        append(" L ${points.last().x} ${points.last().y}")
    }
}

private fun FlowPoint.midpoint(other: FlowPoint) =
    FlowPoint((x + other.x) / 2.0, (y + other.y) / 2.0)

/** A filled triangle with the same contrasting outline as the curve it terminates. */
private fun flowArrowData(points: List<FlowPoint>, control: FlowPoint?): String? {
    val end = points.lastOrNull() ?: return null
    val previous =
        control
            ?: points.getOrElse(points.lastIndex - 1) {
                return null
            }
    val dx = end.x - previous.x
    val dy = end.y - previous.y
    val length = hypot(dx, dy)
    if (length == 0.0) return null
    val ux = dx / length
    val uy = dy / length
    val baseX = end.x - ux * 6.0
    val baseY = end.y - uy * 6.0
    val leftX = baseX - uy * 3.0
    val leftY = baseY + ux * 3.0
    val rightX = baseX + uy * 3.0
    val rightY = baseY - ux * 3.0
    return "M ${end.x} ${end.y} L $leftX $leftY L $rightX $rightY Z"
}

/** A deterministic fallback for a standalone renderer with an incomplete palette. */
private fun flowColor(material: Material, colors: Map<String, FlowColor>): FlowColor =
    colors[material.name]
        ?: FlowColor(
            OklchColor(0.62, 0.16, (material.index * 137.508) % 360),
            FLOW_CASING_CSS,
        )
