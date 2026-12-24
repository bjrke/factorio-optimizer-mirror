// Light-mode detekt cannot see the React harness's external props.
@file:Suppress("UnusedParameter")

package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.materialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.test.ComponentTest
import de.bjrke.test.assertAll
import de.bjrke.test.render
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import react.create

class BlueprintFlowArrowTest : ComponentTest(), GameCtxTestMixin by BaseGameCtxTest() {

    private fun renderFlow(vararg entities: LayoutEntity) =
        render(
            blueprintFlowOverlay.create {
                flow = materialFlow(entities.toList())
                colors = emptyMap()
                minX = 0
                minY = 0
                gridWidth = 240.0
                gridHeight = 120.0
                tileSize = 24.0
            },
        )

    @Test
    fun longRoutesRepeatArrowsWithAThinCasing() {
        val load = LaneLoad.half(ironPlate, left = true)
        val result =
            renderFlow(
                BeltEntity(areaTile(0, 0), "transport-belt", EAST, load),
                BeltEntity(areaTile(1, 0), "transport-belt", EAST, load),
                BeltEntity(areaTile(2, 0), "transport-belt", EAST, load),
                BeltEntity(areaTile(3, 0), "transport-belt", EAST, load),
                BeltEntity(areaTile(4, 0), "transport-belt", EAST, load),
                BeltEntity(areaTile(5, 0), "transport-belt", EAST, load),
            )
        val paths = result.container.querySelectorAll(".blueprint-flow-overlay path")
        val arrows =
            (0 until paths.length)
                .mapNotNull { paths.item(it) }
                .filter { it.getAttribute("fill") != "none" }

        assertAll(
            { assertEquals(2, arrows.size) },
            {
                assertEquals(
                    listOf("0.75", "0.75"),
                    arrows.map { it.getAttribute("stroke-width") },
                )
            },
        )
    }

    @Test
    fun boldRoutesScaleTheArrowGeometry() {
        val points = listOf(FlowPoint(0.0, 0.0), FlowPoint(192.0, 0.0))
        val normal = flowArrowData(points, null, widthScale = 1.0)
        val bold = flowArrowData(points, null, widthScale = 2.0)

        assertAll(
            { assertEquals(2, normal.size) },
            { assertEquals(2, bold.size) },
            {
                assertEquals(
                    "M 96 0 L 90 3 L 90 -3 Z",
                    normal.first(),
                )
            },
            {
                assertEquals(
                    "M 96 0 L 84 6 L 84 -6 Z",
                    bold.first(),
                )
            },
        )
    }

    @Test
    fun quadraticRoutesAlsoRepeatArrows() {
        val arrows =
            flowArrowData(
                listOf(FlowPoint(0.0, 0.0), FlowPoint(96.0, 0.0)),
                FlowPoint(48.0, 96.0),
                widthScale = 1.0,
            )

        assertTrue(arrows.size > 1)
    }
}
