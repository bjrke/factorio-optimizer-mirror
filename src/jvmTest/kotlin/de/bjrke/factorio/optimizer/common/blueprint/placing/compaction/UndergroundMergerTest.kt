package de.bjrke.factorio.optimizer.common.blueprint.placing.compaction

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.isReserved
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeInfinityPipe
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeInserter
import de.bjrke.factorio.optimizer.common.blueprint.layout.placePipe
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeTunnel
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The whole-lane merge: fewer runs for the same crossings, plus the surface tiles around them. */
class UndergroundMergerTest : BaseGameCtxTest() {

    private fun placer(range: Int = 4) = testPlacer(undergroundRange = range)

    private fun LayoutPlacer.merge(protected: Set<Coordinate> = emptySet()) =
        UndergroundMerger(this).mergeChains(protected)

    private fun LayoutPlacer.beltEnds() =
        placed.filterIsInstance<UndergroundBeltEntity>().sortedBy { it.area.y }

    @Test
    fun twoAdjacentRunsWithinTheReachBecomeOne() {
        val placer = placer(range = 5)
        placer.placeBelt(Coordinate(0, 0), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 3), SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 4), Coordinate(0, 6), SOUTH)
        placer.placeBelt(Coordinate(0, 7), ironPlate, SOUTH)

        placer.merge()

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
            { assertEquals(2, ends.size) },
            { assertEquals(Coordinate(0, 1), ends.first().area.topLeft) },
            { assertEquals(Io.INPUT, ends.first().io) },
            { assertEquals(Coordinate(0, 6), ends.last().area.topLeft) },
            { assertEquals(Io.OUTPUT, ends.last().io) },
            { assertNull(placer.entityAt(Coordinate(0, 3))) },
            { assertNull(placer.entityAt(Coordinate(0, 4))) },
        )
    }

    /** The pair is longer than the reach, so the run is shortened and its ends surface. */
    @Test
    fun aLongerChainIsShortenedToItsReach() {
        val placer = placer(range = 4)
        placer.placeBelt(Coordinate(0, 0), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 5), SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 6), Coordinate(0, 10), SOUTH)
        placer.placeBelt(Coordinate(0, 11), ironPlate, SOUTH)

        placer.merge()

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
            { assertEquals(2, ends.size) },
            {
                assertEquals(
                    Coordinate(0, 3),
                    ends.first().area.topLeft,
                    "the run is centred on the old join",
                )
            },
            { assertEquals(Coordinate(0, 7), ends.last().area.topLeft) },
            {
                listOf(1, 2, 8, 9, 10).forEach { y ->
                    assertIs<BeltEntity>(placer.entityAt(Coordinate(0, y)))
                }
            },
        )
    }

    /** A belt between two runs is part of the same lane and is swallowed by the merged run. */
    @Test
    fun plainBeltsBetweenRunsAreMergedToo() {
        val placer = placer(range = 4)
        placer.placeBelt(Coordinate(0, 0), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 3), SOUTH)
        placer.placeBelt(Coordinate(0, 4), ironPlate, SOUTH)
        placer.placeBelt(Coordinate(0, 5), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 6), Coordinate(0, 9), SOUTH)
        placer.placeBelt(Coordinate(0, 10), ironPlate, SOUTH)

        placer.merge()

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
            { assertEquals(2, ends.size) },
            { assertEquals(Coordinate(0, 3), ends.first().area.topLeft) },
            { assertEquals(Coordinate(0, 7), ends.last().area.topLeft) },
            {
                listOf(1, 2, 8, 9).forEach { y ->
                    assertIs<BeltEntity>(placer.entityAt(Coordinate(0, y)))
                }
            },
        )
    }

    @Test
    fun aHalfLoadSurvivesTheMerge() {
        val load = LaneLoad.half(ironPlate, left = false)
        val placer = placer(range = 4)
        placer.placeBelt(Coordinate(0, 0), load, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 3), SOUTH, load = load)
        placer.placeTunnel(ironPlate, Coordinate(0, 4), Coordinate(0, 6), SOUTH, load = load)
        placer.placeBelt(Coordinate(0, 7), load, SOUTH)

        placer.merge()

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
            { assertEquals(2, ends.size) },
            { assertEquals(load, ends.first().load) },
            { assertEquals(load, ends.last().load) },
            {
                assertEquals(
                    load,
                    (placer.entityAt(Coordinate(0, 6)) as BeltEntity).load,
                    "the surfaced belt keeps the lane",
                )
            },
        )
    }

    @Test
    fun aForeignMaterialIsNotMerged() {
        val placer = placer(range = 4)
        placer.placeBelt(Coordinate(0, 0), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 3), SOUTH)
        placer.placeTunnel(copperPlate, Coordinate(0, 4), Coordinate(0, 6), SOUTH)
        placer.placeBelt(Coordinate(0, 7), copperPlate, SOUTH)

        placer.merge()

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(4, ends.size) },
            { assertEquals(listOf(1, 3, 4, 6), ends.map { it.area.y }) },
        )
    }

    /** A belt that crosses the lane has to stay buried; the run is placed around it. */
    @Test
    fun aCrossingBeltStaysBuried() {
        val placer = placer(range = 4)
        placer.placeBelt(Coordinate(0, 0), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 5), SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 6), Coordinate(0, 10), SOUTH)
        placer.placeBelt(Coordinate(0, 11), ironPlate, SOUTH)
        // the crossing is on the first run's empty span, so it stands above the run
        placer.placeBelt(Coordinate(0, 4), copperPlate, EAST)

        placer.merge()

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(2, ends.size) },
            { assertEquals(Coordinate(0, 2), ends.first().area.topLeft) },
            { assertEquals(Io.INPUT, ends.first().io) },
            { assertEquals(Coordinate(0, 6), ends.last().area.topLeft) },
            { assertEquals(Io.OUTPUT, ends.last().io) },
            {
                assertEquals(
                    copperPlate,
                    (placer.entityAt(Coordinate(0, 4)) as BeltEntity).material,
                    "the crossing was swallowed by the run",
                )
            },
        )
    }

    @Test
    fun twoPipeRunsMergeIntoOne() {
        val placer = testPlacer()
        // the lane needs an external source, or no layout of it can validate
        placer.placeInfinityPipe(Coordinate(0, 0), water)
        placer.placeTunnel(water, Coordinate(0, 1), Coordinate(0, 11), SOUTH)
        placer.placeTunnel(water, Coordinate(0, 12), Coordinate(0, 22), SOUTH)
        placer.placePipe(Coordinate(0, 23), water)

        placer.merge()

        val ends = placer.placed.filterIsInstance<PipeToGroundEntity>().sortedBy { it.area.y }
        assertAll(
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
            { assertEquals(2, ends.size) },
            { assertEquals(Coordinate(0, 6), ends.first().area.topLeft) },
            { assertEquals(Io.INPUT, ends.first().io) },
            { assertEquals(Coordinate(0, 16), ends.last().area.topLeft) },
            { assertEquals(Io.OUTPUT, ends.last().io) },
            {
                listOf(1, 2, 3, 4, 5, 17, 18, 19, 20, 21, 22).forEach { y ->
                    assertIs<PipeEntity>(placer.entityAt(Coordinate(0, y)))
                }
            },
        )
    }

    /** A tile an inserter takes from must stay a surface belt, so the run shifts away from it. */
    @Test
    fun aProtectedTileMovesTheRunInsteadOfBeingBuried() {
        val placer = placer(range = 4)
        placer.placeBelt(Coordinate(0, 0), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 4), SOUTH)
        for (y in 5..8) placer.placeBelt(Coordinate(0, y), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 9), Coordinate(0, 12), SOUTH)
        // an inserter at (1,5) facing west takes from the lane at (0,5) and drops onto (2,5)
        placer.placeInserter(Coordinate(1, 5), WEST, setOf(ironPlate))
        placer.placeBelt(Coordinate(2, 5), ironPlate, WEST)

        placer.merge(setOf(Coordinate(0, 5), Coordinate(2, 5)))

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(2, ends.size) },
            { assertEquals(Coordinate(0, 6), ends.first().area.topLeft) },
            { assertEquals(Coordinate(0, 10), ends.last().area.topLeft) },
            {
                assertEquals(
                    ironPlate,
                    (placer.entityAt(Coordinate(0, 5)) as BeltEntity).material,
                    "the inserter lost its source",
                )
            },
        )
    }

    /** A reserved tile that is currently an empty span may not become a surface belt. */
    @Test
    fun aChainWithAReservedSurfaceTileIsLeftAlone() {
        val placer = placer(range = 4)
        placer.placeBelt(Coordinate(0, 0), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 4), SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 5), Coordinate(0, 8), SOUTH)
        placer.placeBelt(Coordinate(0, 9), ironPlate, SOUTH)
        placer.reserve(Coordinate(0, 7), copperPlate)

        placer.merge()

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(4, ends.size) },
            { assertEquals(listOf(1, 4, 5, 8), ends.map { it.area.y }) },
            { assertTrue(placer.isReserved(Coordinate(0, 7))) },
        )
    }

    @Test
    fun aSingleRunIsNotTouched() {
        val placer = placer(range = 6)
        placer.placeBelt(Coordinate(0, 0), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 3), SOUTH)
        placer.placeBelt(Coordinate(0, 4), ironPlate, SOUTH)

        placer.merge()

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(2, ends.size) },
            { assertEquals(Coordinate(0, 1), ends.first().area.topLeft) },
            { assertEquals(Coordinate(0, 3), ends.last().area.topLeft) },
        )
    }

    /** A layout whose compaction is skipped keeps its runs; the gate is the `merge` flag. */
    @Test
    fun aFailingLayoutDoesNotMerge() {
        val placer = placer(range = 4)
        placer.placeBelt(Coordinate(0, 0), ironPlate, SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 1), Coordinate(0, 4), SOUTH)
        placer.placeTunnel(ironPlate, Coordinate(0, 5), Coordinate(0, 8), SOUTH)
        placer.placeBelt(Coordinate(0, 9), ironPlate, SOUTH)

        UndergroundStretcher(placer).stretchAll(merge = false)

        val ends = placer.beltEnds()
        assertAll(
            { assertEquals(4, ends.size) },
            { assertEquals(listOf(1, 4, 5, 8), ends.map { it.area.y }) },
        )
    }
}
