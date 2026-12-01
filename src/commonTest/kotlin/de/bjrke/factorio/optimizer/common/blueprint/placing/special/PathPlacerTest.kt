package de.bjrke.factorio.optimizer.common.blueprint.placing.special

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class PathPlacerTest : BaseGameCtxTest() {

    /**
     * A belt tile carries one entity, so a route that comes back onto a tile it already used would
     * silently drop the first run's belt there (in the reported rocket-silo layout, the belt a
     * tunnel exit empties onto). Such a path is rejected before anything is placed.
     */
    @Test
    fun aBeltPathThatRevisitsATileIsRejected() {
        val placer = testPlacer()
        val nodes =
            listOf(
                Coordinate(0, 0),
                Coordinate(1, 0),
                Coordinate(1, 1),
                Coordinate(1, 0),
                Coordinate(2, 0),
            )

        val conflicts = placer.placePath(ironPlate, nodes, finalHeading = EAST)

        assertAll(
            { assertEquals(setOf(Coordinate(1, 0)), conflicts) },
            { assertEquals(emptyList(), placer.placed) },
        )
    }

    /** A pipe tile is a junction, so a pipe route may revisit a tile and still be placed. */
    @Test
    fun aPipePathMayRevisitATile() {
        val placer = testPlacer()
        val nodes =
            listOf(
                Coordinate(0, 0),
                Coordinate(1, 0),
                Coordinate(1, 1),
                Coordinate(1, 0),
                Coordinate(2, 0),
            )

        val conflicts = placer.placePath(water, nodes)

        assertAll(
            { assertEquals(emptySet(), conflicts) },
            { assertNotNull(placer.placed.firstOrNull(), "nothing was placed") },
        )
    }

    /** A half product lane keeps its filled side across an underground run. */
    @Test
    fun aHalfLoadSurvivesAnUndergroundRun() {
        val placer = testPlacer()
        val load = LaneLoad.half(ironPlate, left = false)

        placer.placePath(
            ironPlate,
            listOf(Coordinate(0, 0), Coordinate(3, 0), Coordinate(4, 0)),
            load = load,
        )

        val input = placer.entityAt(Coordinate(0, 0)) as UndergroundBeltEntity
        val output = placer.entityAt(Coordinate(3, 0)) as UndergroundBeltEntity
        val surface = placer.entityAt(Coordinate(4, 0)) as BeltEntity

        assertAll(
            { assertEquals(load, input.load) },
            { assertEquals(load, output.load) },
            { assertEquals(load, surface.load) },
        )
    }
}
