// The panel props are read below; light-mode detekt cannot see external interface members.
@file:Suppress("UnusedParameter")

package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.MaterialFlow
import de.bjrke.factorio.optimizer.common.blueprint.flow.materialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.facingDirection
import de.bjrke.factorio.optimizer.common.blueprint.planning.blueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlanResult
import de.bjrke.factorio.optimizer.common.blueprint.preview.SpriteCatalog
import de.bjrke.factorio.optimizer.common.blueprint.preview.SpriteRef
import de.bjrke.factorio.optimizer.common.blueprint.preview.TileBox
import de.bjrke.factorio.optimizer.common.blueprint.preview.bounds
import de.bjrke.factorio.optimizer.common.blueprint.preview.placement
import de.bjrke.factorio.optimizer.common.blueprint.preview.spriteNeighbours
import de.bjrke.factorio.optimizer.common.blueprint.printing.json.toJson
import de.bjrke.factorio.optimizer.common.blueprint.printing.model.Blueprint
import de.bjrke.factorio.optimizer.common.blueprint.printing.output.blueprintString
import de.bjrke.factorio.optimizer.common.blueprint.rowLayout
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.boundingBox
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import emotion.react.css
import react.ChildrenBuilder
import react.FC
import react.Key
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.svg.ReactSVG.foreignObject
import react.dom.svg.ReactSVG.svg
import react.useMemo
import react.useState
import web.cssom.Border
import web.cssom.BoxSizing
import web.cssom.ClassName
import web.cssom.Display
import web.cssom.LineStyle
import web.cssom.None
import web.cssom.Position
import web.cssom.deg
import web.cssom.pct
import web.cssom.px
import web.cssom.rotate
import web.html.InputType
import web.html.checkbox

private const val TILE = 24.0

/** Turns an entity's direction into the clockwise rotation its icon needs; icons face east. */
private fun rotationDegrees(direction: Direction) =
    when (direction) {
        Direction.NORTH -> 270
        Direction.EAST -> 0
        Direction.SOUTH -> 90
        Direction.WEST -> 180
    }

/**
 * The clockwise rotation the entity's icon needs on screen. Most icons face east, but a loader's
 * arrow points north and a splitter's arrows point west; an underground exit opens the other way
 * than the belt it feeds. The blueprint itself is never changed, only the preview.
 */
internal fun blueprintDisplayRotation(entity: LayoutEntity): Int {
    if (entity is MachineEntity) return 0
    val direction = entity.facingDirection ?: return 0
    val extra =
        when (entity) {
            is LoaderEntity -> 90
            is SplitterEntity -> 180
            is UndergroundBeltEntity -> if (entity.io == Io.OUTPUT) 180 else 0
            else -> 0
        }
    return (rotationDegrees(direction) + extra) % 360
}

/** The recipe or material signal an entity displays, or null when it shows nothing. */
internal fun blueprintOverlay(entity: LayoutEntity): String? =
    when (entity) {
        is MachineEntity -> entity.recipe
        is MarkerEntity -> entity.signal.material.name
        is InfinityChestEntity -> entity.settings.item?.name
        else -> null
    }

/**
 * Copies [text] to the clipboard. The async Clipboard API is missing outside a secure context and
 * can reject when the document is not focused, so a rejected or absent API falls back to the
 * textarea + `execCommand` path instead of silently doing nothing.
 */
private fun copyToClipboard(text: String) {
    js(
        """
        function fallbackCopy(value) {
            var area = document.createElement("textarea");
            area.value = value;
            area.setAttribute("readonly", "");
            area.style.position = "fixed";
            area.style.opacity = "0";
            document.body.appendChild(area);
            area.select();
            try { document.execCommand("copy"); } finally { document.body.removeChild(area); }
        }
        if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(text).catch(function () { fallbackCopy(text); });
        } else {
            fallbackCopy(text);
        }
        """,
    )
}

external interface BlueprintViewProps : Props {
    var blueprint: Blueprint
    var issues: List<LayoutIssue>

    /**
     * The baked pictures to draw, or null to draw the entity icons. The panel passes the loaded
     * catalog; the tests and a build that has not run `updateSprites` yet leave it null.
     */
    var catalog: SpriteCatalog?

    /** Null keeps the default-on overlay for callers that do not expose the panel's toggle. */
    var flowVisible: Boolean?
}

/**
 * Draws one baked picture. The anchor div sits on the entity's centre and has no size, so a
 * rotation turns the picture about that centre; the picture then hangs off it in tiles. That keeps
 * the catalog free of rotated boxes: the `n` pose served for an east-facing entity is simply turned
 * 90°. The picture ignores pointer events, so its transparent overhang does not cover a neighbour's
 * hover target; a footprint box carries the entity's title instead.
 */
private fun ChildrenBuilder.spriteImage(
    entity: LayoutEntity,
    ref: SpriteRef,
    rotation: Int,
    minX: Int,
    minY: Int,
    domKey: String,
    alt: String,
) {
    val centreX = entity.area.x + entity.area.width / 2.0
    val centreY = entity.area.y + entity.area.height / 2.0
    div {
        key = Key(domKey)
        css {
            position = Position.absolute
            left = ((centreX - minX) * TILE).px
            top = ((centreY - minY) * TILE).px
            width = 0.px
            height = 0.px
            if (rotation != 0) transform = rotate(rotation.deg)
        }
        img {
            src = "sprites/${ref.file}"
            this.alt = alt
            css {
                position = Position.absolute
                left = (ref.x * TILE).px
                top = (ref.y * TILE).px
                width = (ref.w * TILE).px
                height = (ref.h * TILE).px
                pointerEvents = None.none
            }
        }
    }
}

/**
 * Renders the blueprint as the game's own art inside an SVG, so the whole plan scales down to
 * whatever space the dialog offers. Each entity draws the picture the baked catalog has for it: the
 * exact variant when the layout's neighbours select one, an upright pose rotated to its facing
 * otherwise, and its icon when the bake has nothing. A recipe or material signal still sits centred
 * on top, and hovering an entity (or its signal) shows its [blueprintTitle], which is a native
 * tooltip because the picture covers the tile and the SVG scale would shrink any text drawn inside
 * it. Baked pictures ignore pointer events, so a transparent footprint box over the entity's area
 * carries the title and an overhanging sprite cannot steal a neighbour's hover.
 *
 * Shadows are drawn before every picture, not with the entity that casts them: a shadow belongs
 * under the neighbouring machine it falls on, and the bake keeps it as a separate image for that.
 * The pictures themselves follow the plan from its top (north) to its bottom (south), as the game
 * paints them, so a southern entity covers a northern neighbour's overhang rather than the reverse.
 *
 * The view is sized from everything it paints, not only from the entity footprints: the game's art
 * overhangs its tile (a belt's curve, a pole's shadow), and the viewport cuts off anything left
 * outside it.
 *
 * The default-on flow overlay traces the shared material graph above entity pictures but below
 * recipe and material signals: solid curves for belts, dashed curves for underground runs,
 * hover-style pipe connections and bowed inserter arrows. It ignores pointer events so every
 * footprint keeps its native tooltip. The panel's local Flow toggle hides it without changing the
 * URL or blueprint.
 *
 * A layout [LayoutIssue] draws a translucent red box over the area it blames; issues that share an
 * area share one box, and its native tooltip lists their messages. The boxes come after the
 * pictures and flow curves, so they paint above them, and they are part of the bounding box so an
 * issue outside every entity is still visible instead of being clipped.
 */
internal val blueprintView =
    FC<BlueprintViewProps>("blueprintView") { props ->
        val entities = props.blueprint.entities
        val issues = props.issues
        val catalog = props.catalog ?: SpriteCatalog.EMPTY
        val neighbours = entities.spriteNeighbours()
        val placements = entities.map { catalog.placement(it, neighbours) }
        val flow =
            useMemo(entities, props.flowVisible != false) {
                if (props.flowVisible == false) {
                    MaterialFlow(emptyList(), emptyList(), emptyList())
                } else {
                    materialFlow(entities)
                }
            }
        val palette = useFlowColors(flow)

        val boxes =
            entities.map { it.area } +
                issues.map { it.area } +
                flow.inserters.map { Area(it.source, it.drop).grow(1) }
        var extent = boxes.boundingBox()?.let(TileBox::of) ?: TileBox.of(Area(0, 0, 1, 1))
        for ((index, entity) in entities.withIndex()) {
            extent = placements[index]?.let { extent.union(it.bounds(entity.area)) } ?: extent
        }
        val view = extent.wholeTiles()

        val minX = view.left.toInt()
        val minY = view.top.toInt()
        val gridWidth = (view.right - view.left) * TILE
        val gridHeight = (view.bottom - view.top) * TILE

        // ties keep the blueprint's placement order, which is stable across renders
        val drawOrder =
            entities.indices.sortedWith(
                compareBy<Int>(
                    { entities[it].area.y + entities[it].area.height / 2.0 },
                    { entities[it].area.x },
                ),
            )

        svg {
            viewBox = "0 0 $gridWidth $gridHeight"
            preserveAspectRatio = "xMidYMid meet"
            css {
                width = 100.pct
                height = 100.pct
                display = Display.block
            }
            foreignObject {
                this.width = gridWidth
                this.height = gridHeight
                div {
                    className = ClassName("blueprint-view")
                    css {
                        position = Position.relative
                        width = gridWidth.px
                        height = gridHeight.px
                        backgroundColor = web.cssom.Color("var(--factory-panel, #fff)")
                    }
                    for (index in drawOrder) {
                        val placement = placements[index] ?: continue
                        val shadow = placement.entry.shadow ?: continue
                        spriteImage(
                            entity = entities[index],
                            ref = shadow,
                            // a shadow falls to the same side whatever way the entity faces;
                            // turning
                            // it with the picture would put a south-facing machine's shadow north
                            rotation = 0,
                            minX = minX,
                            minY = minY,
                            domKey = "shadow-$index",
                            alt = "",
                        )
                    }
                    for (index in drawOrder) {
                        val entity = entities[index]
                        val cell = entity.area
                        val cellWidth = cell.width * TILE
                        val cellHeight = cell.height * TILE
                        val entityTitle = blueprintTitle(index, entity)
                        val placement = placements[index]
                        if (placement != null) {
                            spriteImage(
                                entity = entity,
                                ref = placement.entry.image,
                                rotation = placement.rotation,
                                minX = minX,
                                minY = minY,
                                domKey = "sprite-$index",
                                alt = entity.name,
                            )
                            div {
                                key = Key("footprint-$index")
                                title = entityTitle
                                css {
                                    position = Position.absolute
                                    left = ((cell.x - minX) * TILE).px
                                    top = ((cell.y - minY) * TILE).px
                                    width = cellWidth.px
                                    height = cellHeight.px
                                }
                            }
                            continue
                        }
                        val iconRotation = blueprintDisplayRotation(entity)
                        // a quarter turn swaps the icon's box, so the rotated icon still fills the
                        // cell
                        val quarterTurn = iconRotation % 180 != 0
                        val iconWidth = if (quarterTurn) cellHeight else cellWidth
                        val iconHeight = if (quarterTurn) cellWidth else cellHeight
                        div {
                            key = Key(index.toString())
                            css {
                                position = Position.absolute
                                left = ((cell.x - minX) * TILE).px
                                top = ((cell.y - minY) * TILE).px
                                width = cellWidth.px
                                height = cellHeight.px
                            }
                            div {
                                css {
                                    position = Position.absolute
                                    left = ((cellWidth - iconWidth) / 2).px
                                    top = ((cellHeight - iconHeight) / 2).px
                                    width = iconWidth.px
                                    height = iconHeight.px
                                }
                                icon(entity.name) {
                                    width = iconWidth
                                    height = iconHeight
                                    if (iconRotation != 0) rotation = iconRotation
                                    title = entityTitle
                                }
                            }
                        }
                    }
                    if (props.flowVisible != false) {
                        blueprintFlowOverlay {
                            this.flow = flow
                            colors = palette
                            this.minX = minX
                            this.minY = minY
                            this.gridWidth = gridWidth
                            this.gridHeight = gridHeight
                            this.tileSize = TILE
                        }
                    }
                    for (index in drawOrder) {
                        val entity = entities[index]
                        val overlay = blueprintOverlay(entity) ?: continue
                        val cell = entity.area
                        val cellWidth = cell.width * TILE
                        val cellHeight = cell.height * TILE
                        // the overlay stays square: an unstretched tile on a scaled entity,
                        // otherwise half the entity, centred on it in both cases
                        val overlaySize = if (cellWidth == cellHeight) cellWidth / 2 else TILE
                        div {
                            key = Key("overlay-$index")
                            className = ClassName("blueprint-overlay-icon")
                            css {
                                position = Position.absolute
                                left = ((cell.x - minX) * TILE + (cellWidth - overlaySize) / 2).px
                                top = ((cell.y - minY) * TILE + (cellHeight - overlaySize) / 2).px
                                width = overlaySize.px
                                height = overlaySize.px
                            }
                            icon(overlay) {
                                size = overlaySize.toInt()
                                title = blueprintTitle(index, entity)
                            }
                        }
                    }
                    for ((area, areaIssues) in issues.groupBy { it.area }) {
                        val issueWidth = area.width * TILE
                        val issueHeight = area.height * TILE
                        div {
                            key = Key("issue-${area.x},${area.y}")
                            title = areaIssues.map { it.message }.distinct().joinToString("\n")
                            css {
                                position = Position.absolute
                                left = ((area.x - minX) * TILE).px
                                top = ((area.y - minY) * TILE).px
                                width = issueWidth.px
                                height = issueHeight.px
                                boxSizing = BoxSizing.borderBox
                                border =
                                    Border(
                                        2.px,
                                        LineStyle.solid,
                                        web.cssom.Color("rgb(215, 38, 38)"),
                                    )
                                backgroundColor = web.cssom.Color("rgba(215, 38, 38, 0.08)")
                            }
                        }
                    }
                }
            }
        }
    }

/** The blueprint a plan produces, its layout issues, and null when the plan cannot be built. */
internal data class BlueprintPreview(
    val outcome: BlueprintPlanResult,
    val blueprint: Blueprint?,
    val issues: List<LayoutIssue>,
)

/**
 * Plans and lays out the blueprint for [result] once, so the always-visible panel does not rerun
 * the layout on every render. The URL fully determines the inputs, so callers memoize on it.
 */
internal fun blueprintPreview(
    result: OptimizationResult,
    logistics: LogisticsCalculator,
    normalizeTarget: Double,
    beltEnd: BeltEnd,
    powerPole: PowerPole = PowerPole.MEDIUM_ELECTRIC_POLE,
): BlueprintPreview {
    val outcome = blueprintPlan(result, logistics, normalizeTarget, beltEnd.spoilingChest)
    val layout =
        (outcome as? BlueprintPlanResult.Planned)?.let {
            rowLayout(it.plan, logistics, beltEnd, powerPole)
        }
    return BlueprintPreview(outcome, layout?.blueprint(), layout?.issues.orEmpty())
}

external interface BlueprintPanelProps : Props {
    var blueprint: Blueprint?
    var issues: List<LayoutIssue>
}

/**
 * The blueprint preview next to the optimizer result. A plan without a blueprint (unavailable)
 * renders no panel at all; the copy button beside the selectors carries the reason.
 */
internal val blueprintPanel =
    FC<BlueprintPanelProps>("blueprintPanel") { props ->
        val blueprint = props.blueprint
        val (flowVisible, setFlowVisible) = useState(true)
        if (blueprint != null) {
            div {
                className = ClassName("blueprint-panel")
                div {
                    className = ClassName("blueprint-toolbar")
                    label {
                        className = ClassName("blueprint-flow-toggle")
                        input {
                            type = InputType.checkbox
                            checked = flowVisible
                            onChange = { event -> setFlowVisible(event.target.checked) }
                        }
                        +" Flow"
                    }
                }
                div {
                    className = ClassName("blueprint-preview")
                    blueprintView {
                        this.blueprint = blueprint
                        this.issues = props.issues
                        this.catalog = spriteCatalog
                        this.flowVisible = flowVisible
                    }
                }
            }
        }
    }

external interface BlueprintCopyButtonProps : Props {
    var outcome: BlueprintPlanResult
    var blueprint: Blueprint?
}

/**
 * Copies the blueprint string. It sits in the header next to the selectors, so the panel itself
 * only shows the preview; an unavailable plan disables it and explains why on hover.
 */
internal val blueprintCopyButton =
    FC<BlueprintCopyButtonProps>("blueprintCopyButton") { props ->
        val blueprint = props.blueprint
        selectionGroup {
            button {
                className = ClassName("icon-option icon-button")
                disabled = blueprint == null
                title =
                    when (val outcome = props.outcome) {
                        is BlueprintPlanResult.Planned -> "Copy blueprint string"
                        is BlueprintPlanResult.Unavailable -> outcome.reason
                    }
                onClick = { blueprint?.let { copyToClipboard(blueprintString(it.toJson())) } }
                icon("copy-paste-tool") { alt = "Copy blueprint" }
            }
        }
    }
