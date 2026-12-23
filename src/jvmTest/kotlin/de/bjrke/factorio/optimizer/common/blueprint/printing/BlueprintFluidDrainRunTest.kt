package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.isFree
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placePipe
import de.bjrke.factorio.optimizer.common.blueprint.layout.tunnelPlan
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowFluidLane
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.FluidStage
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.twoFluidOutputPlan
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.south
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.petroleum
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** How a drain reaches the shared output column when its straight run is blocked. */
class BlueprintFluidDrainRunTest : BaseGameCtxTest() {

    /**
     * A belt just east of a drain lane's tail blocks the straight run to the shared output column.
     * The drain leaves from the free side of the tail and routes around the belt: the belt is left
     * untouched and the marker still lands on the column.
     */
    @Test
    fun aBlockedStraightDrainRoutesAroundTheBelt() {
        val stage = FluidStage(twoFluidOutputPlan())
        stage.feeder.placeImports(stage.rows)
        stage.feeder.placeDrains(stage.rows)
        val outlet = stage.imports.drainOutlets.single { it.material == petroleum }
        // a belt closes the tile the straight run would start on
        assertTrue(stage.placer.isFree(outlet.runStart), "${outlet.runStart} is already taken")
        stage.placer.placeBelt(outlet.runStart, ironPlate, EAST)
        stage.outputColumn.place()

        assertAll(
            { assertEquals(emptyList(), stage.failures) },
            {
                assertIs<BeltEntity>(
                    stage.placer.entityAt(outlet.runStart),
                    "the drain overwrote the belt",
                )
            },
            {
                assertNotNull(
                    stage.placer.placed.filterIsInstance<MarkerEntity>().firstOrNull {
                        it.signal.material == petroleum && it.area.y == outlet.runStart.y
                    },
                    "the drain has no marker on its row",
                )
            },
            { assertEquals(emptyList(), validateLayout(stage.placer.placed)) },
        )
    }

    /**
     * The east side port's run is longer than the pipe's reach, so its straight placement splits
     * into two runs; a belt blocks the first run's surface end. The output pass falls back to
     * routing from the port itself: the port becomes a surface pipe (a straight run would start
     * with a pipe-to-ground end there) and the marker still lands on the shared output column.
     */
    @Test
    fun aBlockedSidePortDrainRoutesFromThePortItself() {
        val stage =
            FluidStage(
                twoFluidOutputPlan(Factory.ELECTROMAGNETIC_PLANT, Category.ELECTROMAGNETICS),
            )
        stage.feeder.placeImports(stage.rows)
        stage.feeder.placeDrains(stage.rows)
        val outlet = stage.imports.drainOutlets.single { it.material == petroleum }
        val port = outlet.runStart
        assertTrue(stage.placer.isFree(port), "$port is already taken")
        // a belt past the pipe's reach sets the east edge, so the straight run splits and has a
        // surface landing to block
        val far = Coordinate(maxOf(stage.placer.endX, port.x + 12), port.y)
        assertTrue(stage.placer.isFree(far), "$far is already taken")
        stage.placer.placeBelt(far, ironPlate, EAST)
        val feed = Coordinate(far.x + 1, port.y)
        val run = stage.placer.tunnelPlan(petroleum, port, feed)
        val landing =
            assertNotNull(run.runs.firstOrNull(), "the run has no landing to block").second
        assertTrue(stage.placer.isFree(landing), "$landing is already taken")
        stage.placer.placeBelt(landing, ironPlate, EAST)
        // the far belt is the eastmost entity, so the output pass picks the column just past it
        assertEquals(far.x, stage.placer.endX - 1, "the far belt is not the eastmost entity")
        assertTrue(stage.placer.isFree(feed), "$feed is already taken")

        stage.outputColumn.place()

        assertAll(
            { assertEquals(emptyList(), stage.failures) },
            // a straight run would put a pipe-to-ground end here; the fallback puts a plain pipe
            { assertIs<PipeEntity>(stage.placer.entityAt(port), "the side port was not routed") },
            {
                assertIs<BeltEntity>(
                    stage.placer.entityAt(landing),
                    "the drain overwrote the landing belt",
                )
            },
            {
                assertIs<BeltEntity>(
                    stage.placer.entityAt(far),
                    "the drain overwrote the eastmost belt",
                )
            },
            {
                assertNotNull(
                    stage.placer.placed.filterIsInstance<MarkerEntity>().firstOrNull {
                        it.signal.material == petroleum && it.area.y == port.y
                    },
                    "the drain has no marker on its row",
                )
            },
            { assertEquals(emptyList(), validateLayout(stage.placer.placed)) },
        )
    }

    /**
     * A foreign fluid pipe beside an east side port would merge with the drain's plain port pipe.
     * The output pass reports the port instead of placing that pipe: a pipe-to-ground end would be
     * closed beside the foreign fluid, but the zero-length straight run and the fallback both need
     * a plain pipe.
     */
    @Test
    fun aForeignPipeBesideTheSidePortIsReportedInsteadOfMerged() {
        val stage =
            FluidStage(
                twoFluidOutputPlan(Factory.ELECTROMAGNETIC_PLANT, Category.ELECTROMAGNETICS),
            )
        stage.feeder.placeImports(stage.rows)
        stage.feeder.placeDrains(stage.rows)
        val row = stage.rows.single()
        val machine = row.machines.single()
        val port =
            assertNotNull(
                RowFluidLane().assignedPort(machine, petroleum, Io.OUTPUT),
                "the table assigns the byproduct no port",
            )
        val foreign = port.south()
        assertTrue(stage.placer.isFree(foreign), "$foreign is already taken")
        stage.placer.placePipe(foreign, water)

        stage.outputColumn.place()

        assertAll(
            {
                assertEquals(
                    listOf(
                        LayoutIssue(
                            "petroleum-gas from its drain (output is blocked)",
                            port.area().grow(1),
                        ),
                    ),
                    stage.failures,
                )
            },
            { assertTrue(stage.placer.isFree(port), "the port merged with the foreign fluid") },
        )
    }

    @Test
    fun aMarkerSearchAtTheBoardEdgeReportsInsteadOfThrowing() {
        val stage =
            FluidStage(
                twoFluidOutputPlan(Factory.ELECTROMAGNETIC_PLANT, Category.ELECTROMAGNETICS),
            )
        val machine = stage.rows.single().machines.single()
        val port =
            assertNotNull(
                RowFluidLane().assignedPort(machine, heavyOil, Io.OUTPUT),
                "the table assigns the target no port",
            )
        val sourceX = port.x - 1
        val firstColumn = sourceX - BeltEnd.CONSTANT_COMBINATOR.fluidMarkerWidth
        for (y in port.y until stage.placer.bounds.endY) {
            for (x in firstColumn..sourceX) {
                val tile = Coordinate(x, y)
                if (stage.placer.isFree(tile)) stage.placer.placeBelt(tile, ironPlate, EAST)
            }
        }

        stage.feeder.placeDrains(stage.rows)

        assertEquals(
            listOf(
                LayoutIssue(
                    "heavy-oil from electromagnetic-plant (no fluid marker)",
                    machine.area,
                ),
            ),
            stage.failures,
        )
    }

    @Test
    fun anOutputColumnSearchAtTheBoardEdgeReportsInsteadOfThrowing() {
        val stage = FluidStage(twoFluidOutputPlan())
        stage.feeder.placeImports(stage.rows)
        stage.feeder.placeDrains(stage.rows)
        val outlets = stage.imports.drainOutlets.toList()
        assertNotNull(outlets.firstOrNull(), "the plan has no drain outlet")
        assertEquals(emptyList(), stage.failures)
        val firstEast = stage.placer.endX - 1
        for (outlet in outlets) {
            for (x in firstEast until stage.placer.bounds.endX) {
                val tile = Coordinate(x, outlet.runStart.y)
                if (stage.placer.isFree(tile)) stage.placer.placeBelt(tile, ironPlate, EAST)
            }
        }

        stage.outputColumn.place()

        val expected = outlets.map {
            LayoutIssue(
                "${it.material.name} from its drain (no output column)",
                it.outlet.area().grow(1),
            )
        }
        assertEquals(expected, stage.failures)
    }

    /**
     * `outputColumn.place()` runs after the point where `rowLayout` used to freeze `canOptimize`,
     * and it can append a failure. The compaction gate must read `failures.isEmpty()` at its own
     * point in the pipeline — after the output pass — not a snapshot taken before it, or compaction
     * would move the tiles the just-recorded issue names. This test pins the state the gate reads:
     * the output pass has appended a failure whose area names the blocked port, so
     * `failures.isEmpty()` is false and the fixed `rowLayout` skips compaction.
     */
    @Test
    fun aDrainFailureAppendedAfterTheTrimGateIsVisibleToTheCompactionGate() {
        val stage =
            FluidStage(
                twoFluidOutputPlan(Factory.ELECTROMAGNETIC_PLANT, Category.ELECTROMAGNETICS),
            )
        stage.feeder.placeImports(stage.rows)
        stage.feeder.placeDrains(stage.rows)
        val machine = stage.rows.single().machines.single()
        val port =
            assertNotNull(
                RowFluidLane().assignedPort(machine, petroleum, Io.OUTPUT),
                "the table assigns the byproduct no port",
            )
        // the old rowLayout froze canOptimize = failures.isEmpty() here, before the output pass
        assertEquals(emptyList(), stage.failures)
        stage.placer.placePipe(port.south(), water)

        stage.outputColumn.place()

        val issue = assertNotNull(stage.failures.firstOrNull(), "the blocked drain must report it")
        assertAll(
            { assertContains(issue.message, "from its drain") },
            { assertTrue(port in issue.area, "the issue area must name the blocked port") },
            {
                assertFalse(
                    stage.failures.isEmpty(),
                    "the compaction gate reads failures.isEmpty() after the output pass",
                )
            },
        )
    }
}
