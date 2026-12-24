package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.flow.materialFlow
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import de.bjrke.test.assertTable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BlueprintFlowCurveTest : BaseGameCtxTest() {

    @Test
    fun mixedBeltCornersKeepBothLanesOnAxisAlignedCurves() {
        val load = LaneLoad.mixed(ironPlate, copperPlate)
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

        assertEquals(setOf(ironPlate, copperPlate), paths.map { it.material }.toSet())
        assertEquals(2, paths.size)
        assertTable(paths) { path ->
            assertAll(
                { assertEquals(3, path.points.size) },
                { assertEquals(path.points[0].y, path.points[1].y, TOLERANCE) },
                { assertEquals(path.points[1].x, path.points[2].x, TOLERANCE) },
                { assertFalse(path.bold) },
            )
        }
    }

    @Test
    fun aFullToMixedCornerKeepsItsCurveAtTheTileBoundary() {
        val mixed = LaneLoad.mixed(ironPlate, copperPlate)
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(0, 1), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(1, 1), "transport-belt", NORTH, mixed),
                        BeltEntity(areaTile(1, 0), "transport-belt", EAST, mixed),
                    ),
                ),
            )
        val full = assertNotNull(paths.singleOrNull { it.material == ironPlate && it.bold })
        val thin = assertNotNull(paths.singleOrNull { it.material == ironPlate && !it.bold })

        assertAll(
            { assertEquals(1.0, full.points.last().x, TOLERANCE) },
            { assertEquals(1.5, full.points.last().y, TOLERANCE) },
            { assertEquals(full.points.last(), thin.points.first()) },
            { assertEquals(1.32, thin.points[1].x, TOLERANCE) },
            { assertEquals(1.32, thin.points[1].y, TOLERANCE) },
        )
    }

    @Test
    fun aLowerSplitterInputAlsoKeepsTheThroughBeltStraight() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        BeltEntity(areaTile(-1, 1), "transport-belt", ironPlate, EAST),
                        SplitterEntity(Area(0, 0, 1, 2), "fast-splitter", ironPlate, EAST),
                        BeltEntity(areaTile(1, 0), "transport-belt", ironPlate, EAST),
                        BeltEntity(areaTile(1, 1), "transport-belt", ironPlate, EAST),
                    ),
                ),
            )
        val junction = FlowPoint(0.5, 1.5)
        val input = assertNotNull(paths.singleOrNull { it.points.first().x < 0.0 })
        val outputs = paths.filter { it.points.first() == junction }

        assertAll(
            { assertEquals(listOf(FlowPoint(-0.5, 1.5), junction), input.points) },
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
    fun aSurfacePipeCornerTracesOneRoundedPath() {
        val path =
            assertNotNull(
                flowDrawPaths(
                        materialFlow(
                            listOf(
                                PipeEntity(areaTile(0, 0), "pipe", water),
                                PipeEntity(areaTile(1, 0), "pipe", water),
                                PipeEntity(areaTile(1, 1), "pipe", water),
                            ),
                        ),
                    )
                    .singleOrNull(),
            )

        assertAll(
            {
                assertEquals(
                    listOf(FlowPoint(0.5, 0.5), FlowPoint(1.5, 0.5), FlowPoint(1.5, 1.5)),
                    path.points,
                )
            },
            {
                assertEquals(
                    "M 0.5 0.5 L 1 0.5 Q 1.5 0.5 1.5 1 L 1.5 1.5",
                    flowPathData(path.points),
                )
            },
            { assertFalse(path.arrow) },
            { assertTrue(path.bold) },
        )
    }

    @Test
    fun aPipeJunctionKeepsEachBranchSeparate() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        PipeEntity(areaTile(-1, 0), "pipe", water),
                        PipeEntity(areaTile(0, 0), "pipe", water),
                        PipeEntity(areaTile(1, 0), "pipe", water),
                        PipeEntity(areaTile(0, 1), "pipe", water),
                    ),
                ),
            )

        assertEquals(3, paths.size)
        assertEquals(listOf(2, 2, 2), paths.map { it.points.size })
    }

    @Test
    fun anUndergroundPipeTransitionStaysSeparateFromSurfacePaths() {
        val paths =
            flowDrawPaths(
                materialFlow(
                    listOf(
                        PipeEntity(areaTile(-1, 0), "pipe", water),
                        PipeToGroundEntity(
                            areaTile(0, 0),
                            "pipe-to-ground",
                            water,
                            EAST,
                            Io.INPUT,
                        ),
                        PipeToGroundEntity(
                            areaTile(2, 0),
                            "pipe-to-ground",
                            water,
                            EAST,
                            Io.OUTPUT,
                        ),
                        PipeEntity(areaTile(3, 0), "pipe", water),
                    ),
                ),
            )
        val underground = assertNotNull(paths.singleOrNull { it.underground })
        val surface = paths.filterNot { it.underground }

        assertAll(
            { assertEquals(3, paths.size) },
            { assertEquals(listOf(2, 2), surface.map { it.points.size }) },
            { assertTrue(underground.arrow) },
            { assertTrue(underground.bold) },
            { assertEquals(listOf(true, true), surface.map { it.bold }) },
        )
    }

    @Test
    fun anIsolatedFullBeltMarkIsBold() {
        val path =
            assertNotNull(
                flowDrawPaths(
                        materialFlow(
                            listOf(BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, EAST)),
                        ),
                    )
                    .singleOrNull(),
            )

        assertTrue(path.bold)
    }

    @Test
    fun anIsolatedPipeMarkIsBold() {
        val path =
            assertNotNull(
                flowDrawPaths(
                        materialFlow(listOf(PipeEntity(areaTile(0, 0), "pipe", water))),
                    )
                    .singleOrNull(),
            )

        assertTrue(path.bold)
    }
}
