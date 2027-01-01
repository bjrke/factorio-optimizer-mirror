// Light-mode detekt cannot see the React harness's external props.
@file:Suppress("UnusedParameter", "MatchingDeclarationName")

package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.MaterialFlow
import de.bjrke.factorio.optimizer.common.blueprint.flow.materialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Signal
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.preview.SpriteCatalog
import de.bjrke.factorio.optimizer.common.blueprint.printing.model.Blueprint
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io.INPUT
import de.bjrke.factorio.optimizer.common.core.model.Io.OUTPUT
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.test.ComponentTest
import de.bjrke.test.TOLERANCE
import de.bjrke.test.TestingLibrary
import de.bjrke.test.assertAll
import de.bjrke.test.fireEvent
import de.bjrke.test.render
import de.bjrke.test.screen
import js.promise.Promise
import js.promise.PromiseResolve
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import web.cssom.ClassName
import web.html.HTMLInputElement

internal external interface FlowColorHarnessProps : Props {
    var flow: MaterialFlow
    var loadColor: (String) -> Promise<String?>
}

private val flowColorHarness =
    FC<FlowColorHarnessProps>("flowColorHarness") { props ->
        val colors = useFlowColors(props.flow, props.loadColor)
        div {
            className = ClassName("flow-color-harness")
            +colors.entries.joinToString(",") { "${it.key}=${it.value.core.toCss()}" }
        }
    }

class BlueprintFlowTest : ComponentTest(), GameCtxTestMixin by BaseGameCtxTest() {

    private fun renderView(vararg entities: LayoutEntity, flowVisible: Boolean? = null) =
        render(
            blueprintView.create {
                blueprint = Blueprint("test", entities = entities.toList())
                issues = emptyList()
                catalog = SpriteCatalog(emptyMap())
                this.flowVisible = flowVisible
            },
        )

    @Test
    fun aFullSingleMaterialBeltUsesOneBoldCenterCurve() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(1, 0), "transport-belt", ironPlate, EAST),
                    ),
                ),
            )

        val path = assertNotNull(paths.singleOrNull())
        assertAll(
            { assertEquals(ironPlate, path.material) },
            { assertEquals(2, path.points.size) },
            { assertEquals(0.5, path.points.first().y, TOLERANCE) },
            { assertTrue(path.bold) },
        )
    }

    @Test
    fun aFullFeedStaysBoldBeforeAMixedBelt() {
        val mixed = LaneLoad.mixed(ironPlate, copperPlate)
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(1, 0), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(2, 0), "transport-belt", EAST, mixed),
                        BeltEntity(areaTile(3, 0), "transport-belt", EAST, mixed),
                    ),
                ),
            )
        val full = assertNotNull(paths.singleOrNull { it.material == ironPlate && it.bold })
        val thin = assertNotNull(paths.singleOrNull { it.material == ironPlate && !it.bold })

        assertAll(
            { assertEquals(3, full.points.size) },
            { assertEquals(3, thin.points.size) },
            { assertEquals(FlowPoint(2.0, 0.5), full.points.last()) },
            { assertEquals(full.points.last(), thin.points.first()) },
        )
    }

    @Test
    fun reversedEntityOrderStillTracesFromTheSource() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(2, 0), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(1, 0), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, EAST),
                    ),
                ),
            )

        val path = assertNotNull(paths.singleOrNull())
        assertEquals(listOf(0.5, 1.5, 2.5), path.points.map { it.x })
    }

    @Test
    fun aMixedBeltKeepsTwoMaterialsOnTheirOwnLanes() {
        val load = LaneLoad.mixed(ironPlate, copperPlate)
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(0, 0), "transport-belt", EAST, load),
                        BeltEntity(areaTile(1, 0), "transport-belt", EAST, load),
                    ),
                ),
            )

        val heights = paths.map { it.points.first().y }.sorted()
        assertEquals(setOf(ironPlate, copperPlate), paths.map { it.material }.toSet())
        assertEquals(2, paths.size)
        assertAll(
            { assertEquals(0.32, heights[0], TOLERANCE) },
            { assertEquals(0.68, heights[1], TOLERANCE) },
        )
    }

    @Test
    fun aHalfProductRouteKeepsItsLaneThroughACorner() {
        val load = LaneLoad.half(ironPlate, left = true)
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(0, 0), "transport-belt", EAST, load),
                        BeltEntity(areaTile(1, 0), "transport-belt", SOUTH, load),
                        BeltEntity(areaTile(1, 1), "transport-belt", SOUTH, load),
                    ),
                ),
            )

        val path = assertNotNull(paths.singleOrNull())
        assertAll(
            { assertEquals(3, path.points.size) },
            { assertEquals(0.32, path.points.first().y, TOLERANCE) },
            { assertEquals(1.68, path.points[1].x, TOLERANCE) },
            { assertEquals(0.32, path.points[1].y, TOLERANCE) },
            { assertEquals(1.68, path.points.last().x, TOLERANCE) },
            {
                assertContains(
                    flowPathData(path.points),
                    "Q 1.68 0.32 1.68 0.91",
                    message = "half-belt corner",
                )
            },
        )
    }

    @Test
    fun undergroundRunsAreDashedAndPaintBehindSurfaceCurves() {
        val input =
            UndergroundBeltEntity(
                areaTile(0, 0),
                "fast-underground-belt",
                ironPlate,
                EAST,
                INPUT,
            )
        val output =
            UndergroundBeltEntity(
                areaTile(2, 0),
                "fast-underground-belt",
                ironPlate,
                EAST,
                OUTPUT,
            )
        val surface =
            listOf(
                BeltEntity(areaTile(1, -1), "transport-belt", copperPlate, SOUTH),
                BeltEntity(areaTile(1, 0), "transport-belt", copperPlate, SOUTH),
                BeltEntity(areaTile(1, 1), "transport-belt", copperPlate, SOUTH),
            )
        val entities = surface + listOf(input, output)
        val paths = flowDrawPaths(materialFlow(entities))
        val underground = assertNotNull(paths.singleOrNull { it.underground })
        val result = renderView(*entities.toTypedArray())
        val overlay = assertNotNull(result.container.querySelector(".blueprint-flow-overlay"))
        val svgPaths = overlay.querySelectorAll("path")
        val dashPattern =
            (0 until svgPaths.length).map { index ->
                svgPaths.item(index)?.getAttribute("stroke-dasharray")
            }

        assertAll(
            { assertEquals(0.5, underground.points.first().x, TOLERANCE) },
            { assertEquals(2.5, underground.points.last().x, TOLERANCE) },
            { assertEquals(listOf("6 16", "6 16"), dashPattern.take(2)) },
            { assertEquals(emptyList(), dashPattern.drop(2).filterNotNull()) },
        )
    }

    @Test
    fun flowCurvesUseASlimCasing() {
        val load = LaneLoad.half(ironPlate, left = true)
        val result =
            renderView(
                BeltEntity(areaTile(0, 0), "transport-belt", EAST, load),
                BeltEntity(areaTile(1, 0), "transport-belt", EAST, load),
            )
        val paths = result.container.querySelectorAll(".blueprint-flow-overlay path")

        assertAll(
            { assertEquals("4", paths.item(0)?.getAttribute("stroke-width")) },
            { assertEquals("3", paths.item(1)?.getAttribute("stroke-width")) },
        )
    }

    @Test
    fun aFullSingleMaterialBeltDoublesBothStrokeWidths() {
        val result =
            renderView(
                BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, EAST),
                BeltEntity(areaTile(1, 0), "transport-belt", ironPlate, EAST),
            )
        val paths = result.container.querySelectorAll(".blueprint-flow-overlay path")

        assertAll(
            { assertEquals("8", paths.item(0)?.getAttribute("stroke-width")) },
            { assertEquals("6", paths.item(1)?.getAttribute("stroke-width")) },
        )
    }

    @Test
    fun surfacePipeDirectionsShareOneHoverLine() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        PipeEntity(areaTile(0, 0), "pipe", water),
                        PipeEntity(areaTile(1, 0), "pipe", water),
                    ),
                ),
            )

        val path = assertNotNull(paths.singleOrNull())
        assertAll(
            { assertTrue(path.id.startsWith("pipe-")) },
            { assertFalse(path.underground) },
            { assertFalse(path.arrow) },
            { assertTrue(path.bold) },
        )
    }

    @Test
    fun longInsertersReachTwoTilesAndDrawOneArcPerMaterial() {
        val inserter =
            InserterEntity(
                areaTile(2, 2),
                "long-handed-inserter",
                setOf(ironPlate, copperPlate),
                EAST,
                long = true,
                mirror = true,
            )
        val flow = materialFlow(listOf(inserter))
        val endpoints = assertNotNull(flow.inserters.singleOrNull())
        val paths = flowDrawPaths(flow)

        assertAll(
            { assertEquals(Coordinate(4, 2), endpoints.pickup) },
            { assertEquals(Coordinate(0, 2), endpoints.drop) },
            { assertEquals(setOf(ironPlate, copperPlate), paths.map { it.material }.toSet()) },
            { assertEquals(2, paths.size) },
            { assertEquals(2, paths.count { it.control != null }) },
        )
    }

    @Test
    fun aMergeStartsANewCurveInsteadOfJoiningBothFeeders() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(0, 1), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(1, 0), "transport-belt", ironPlate, SOUTH),
                        BeltEntity(areaTile(1, 1), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(2, 1), "transport-belt", ironPlate, EAST),
                    ),
                ),
            )

        assertEquals(3, paths.size)
        assertEquals(setOf(ironPlate), paths.map { it.material }.toSet())
    }

    @Test
    fun aBeltCycleTerminatesAtItsStartingTile() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(1, 0), "transport-belt", ironPlate, SOUTH),
                        BeltEntity(areaTile(1, 1), "transport-belt", ironPlate, WEST),
                        BeltEntity(areaTile(0, 1), "transport-belt", ironPlate, NORTH),
                    ),
                ),
            )

        val path = assertNotNull(paths.singleOrNull())
        assertAll(
            { assertEquals(5, path.points.size) },
            { assertEquals(path.points.first(), path.points.last()) },
        )
    }

    @Test
    fun oneSplitterInputAndTwoOutputsKeepTheThroughBeltStraight() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(-1, 0), "transport-belt", ironPlate, EAST),
                        SplitterEntity(Area(0, 0, 1, 2), "fast-splitter", ironPlate, EAST),
                        BeltEntity(areaTile(1, 0), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(1, 1), "transport-belt", ironPlate, EAST),
                    ),
                ),
            )
        val junction = FlowPoint(0.5, 0.5)
        val input = assertNotNull(paths.singleOrNull { it.points.first().x < 0.0 })
        val outputs = paths.filter { it.points.first() == junction }

        assertAll(
            { assertEquals(3, paths.size) },
            { assertEquals(3, paths.count { it.points.size == 2 }) },
            { assertEquals(listOf(FlowPoint(-0.5, 0.5), junction), input.points) },
            {
                assertEquals(
                    setOf(
                        listOf(junction, FlowPoint(1.5, 0.5)),
                        listOf(junction, FlowPoint(1.5, 1.5)),
                    ),
                    outputs.map { it.points }.toSet(),
                )
            },
        )
    }

    @Test
    fun aDisconnectedMixedLaneKeepsItsDeadEndMark() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(
                            areaTile(0, 0),
                            "transport-belt",
                            EAST,
                            LaneLoad.mixed(ironPlate, copperPlate),
                        ),
                        BeltEntity(areaTile(1, 0), "transport-belt", ironPlate, EAST),
                    ),
                ),
            )

        val copper = assertNotNull(paths.singleOrNull { it.material == copperPlate })
        assertAll(
            { assertEquals(1, paths.count { it.material == copperPlate }) },
            { assertTrue(copper.id.startsWith("isolated-")) },
        )
    }

    @Test
    fun hiddenFlowDoesNotReserveInserterArrowSpace() {
        val inserter =
            InserterEntity(areaTile(0, 0), "fast-inserter", setOf(ironPlate), EAST, long = false)
        val hidden = renderView(inserter, flowVisible = false)
        val visible = renderView(inserter, flowVisible = true)

        assertAll(
            {
                assertEquals(
                    "0 0 24 24",
                    hidden.container.querySelector("svg")?.getAttribute("viewBox"),
                )
            },
            {
                assertEquals(
                    "0 0 120 72",
                    visible.container.querySelector("svg")?.getAttribute("viewBox"),
                )
            },
        )
    }

    @Test
    fun materialSignalsPaintAboveFlowCurves() {
        val input =
            UndergroundBeltEntity(
                areaTile(0, 0),
                "fast-underground-belt",
                ironPlate,
                EAST,
                INPUT,
            )
        val output =
            UndergroundBeltEntity(
                areaTile(2, 0),
                "fast-underground-belt",
                ironPlate,
                EAST,
                OUTPUT,
            )
        val marker = MarkerEntity(areaTile(1, 0), "constant-combinator", Signal(ironPlate))
        val result = renderView(input, marker, output)
        val view = assertNotNull(result.container.querySelector("foreignObject > div"))
        val children = (0 until view.children.length).mapNotNull { view.children.item(it) }
        val flowIndex = children.indexOfFirst {
            it.getAttribute("class") == "blueprint-flow-overlay"
        }
        val signalIndex = children.indexOfFirst {
            it.querySelector("img[alt=\"iron-plate\"]") != null
        }

        assertAll(
            { assertTrue(flowIndex >= 0) },
            { assertTrue(signalIndex > flowIndex) },
        )
    }

    @Test
    fun beltCornersUseRoundedSvgCurves() {
        val data =
            flowPathData(
                listOf(
                    FlowPoint(0.0, 0.0),
                    FlowPoint(1.0, 0.0),
                    FlowPoint(1.0, 1.0),
                ),
            )

        assertEquals("M 0 0 L 0.5 0 Q 1 0 1 0.5 L 1 1", data)
    }

    @Test
    fun flowColorsStartEveryIconLoadBeforeAwaitingAny(): dynamic {
        val resolvers = mutableMapOf<String, PromiseResolve<String?>>()
        val loader: (String) -> Promise<String?> = { name ->
            Promise<String?> { resolve -> resolvers[name] = resolve }
        }
        val flow =
            materialFlow(
                listOf(
                    BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, EAST),
                    BeltEntity(areaTile(1, 0), "transport-belt", copperPlate, EAST),
                ),
            )

        return Promise.resolve(Unit)
            .then {
                render(
                    flowColorHarness.create {
                        this.flow = flow
                        this.loadColor = loader
                    },
                )
                Promise.resolve(Unit)
            }
            .then {
                assertAll(
                    { assertNotNull(resolvers[ironPlate.prototypeName]) },
                    { assertNotNull(resolvers[copperPlate.prototypeName]) },
                )
                null
            }
    }

    @Test
    fun aStaleIconLoadCannotReplaceTheCurrentPalette(): dynamic {
        val resolvers = mutableMapOf<String, PromiseResolve<String?>>()
        val loader: (String) -> Promise<String?> = { name ->
            Promise<String?> { resolve -> resolvers[name] = resolve }
        }
        val ironFlow =
            materialFlow(
                listOf(BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, EAST)),
            )
        val copperFlow =
            materialFlow(
                listOf(BeltEntity(areaTile(0, 0), "transport-belt", copperPlate, EAST)),
            )
        fun harness(flow: MaterialFlow) = flowColorHarness.create {
            this.flow = flow
            this.loadColor = loader
        }
        val copperCss = "oklch(0.62 0.16 142)"
        val expected =
            flowColors(listOf(copperPlate.name), mapOf(copperPlate.name to copperCss))
                .getValue(copperPlate.name)
                .core
                .toCss()
        val expectedText = "${copperPlate.name}=$expected"

        return Promise.resolve(Unit).then {
            val rendered = render(harness(ironFlow))
            rendered.rerender(harness(copperFlow))
            val harnessText = {
                rendered.container.querySelector(".flow-color-harness")?.textContent
            }
            TestingLibrary.waitFor({ resolvers.containsKey(copperPlate.prototypeName) })
                .then {
                    resolvers.getValue(copperPlate.prototypeName)(copperCss)
                    Promise.resolve(Unit)
                }
                .then {
                    TestingLibrary.waitFor(
                        {
                            assertEquals(expectedText, harnessText())
                            harnessText()
                        },
                    )
                }
                .then { TestingLibrary.waitFor({ resolvers.containsKey(ironPlate.prototypeName) }) }
                .then {
                    resolvers.getValue(ironPlate.prototypeName)("oklch(0.62 0.18 29)")
                    Promise.resolve(Unit)
                }
                .then { Promise.resolve(Unit) }
                .then {
                    assertEquals(expectedText, harnessText())
                    null
                }
        }
    }

    @Test
    fun thePanelToggleHidesAndShowsTheOverlay() {
        val result =
            render(
                blueprintPanel.create {
                    blueprint =
                        Blueprint(
                            "test",
                            entities =
                                listOf(
                                    BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, EAST),
                                ),
                        )
                    issues = emptyList()
                },
            )
        val toggle = screen.getByRole("checkbox") as HTMLInputElement

        assertAll(
            { assertTrue(toggle.checked) },
            { assertNotNull(result.container.querySelector(".blueprint-flow-overlay")) },
        )
        fireEvent.click(toggle)
        assertAll(
            { assertFalse(toggle.checked) },
            { assertNull(result.container.querySelector(".blueprint-flow-overlay")) },
        )
        fireEvent.click(toggle)
        assertNotNull(result.container.querySelector(".blueprint-flow-overlay"))
    }
}
