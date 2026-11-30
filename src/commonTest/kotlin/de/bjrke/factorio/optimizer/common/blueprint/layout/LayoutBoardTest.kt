package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.crudeOil
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayoutBoardTest : BaseGameCtxTest() {

    private fun newBoard() =
        LayoutBoard(
            names =
                LayoutNames(
                    belt = "transport-belt",
                    inserter = "inserter",
                    longInserter = "long-handed-inserter",
                ),
            undergroundRange = 4,
            temperatureOf = { 0 },
            bounds = Area(0, 0, 64, 64),
        )

    @Test
    fun aRowReservationStartsAtItsWestBound() {
        val board = newBoard()
        board.reserveRow(y = 5, fromX = 10, material = crudeOil)

        assertAll(
            { assertTrue(board.isReserved(Coordinate(10, 5))) },
            { assertTrue(board.isReserved(Coordinate(20, 5))) },
            { assertFalse(board.isReserved(Coordinate(9, 5))) },
            { assertFalse(board.isReserved(Coordinate(10, 6))) },
            { assertEquals(crudeOil, board.reservedMaterialAt(Coordinate(10, 5))) },
        )
    }

    @Test
    fun clearingTheRowSectionsReleasesEveryRow() {
        val board = newBoard()
        board.reserveRow(y = 5, fromX = 10, material = crudeOil)

        board.rowReservations.clear()

        assertAll(
            { assertFalse(board.isReserved(Coordinate(10, 5))) },
            { assertNull(board.reservedMaterialAt(Coordinate(10, 5))) },
        )
    }

    @Test
    fun aTunnelIsRecordedUnderItsSpanAndNotOnItsEnds() {
        val board = newBoard()
        board.markTunnel(Coordinate(5, 3), Coordinate(5, 6), board.names.undergroundBelt)
        val step = Coordinate(0, 1)

        assertAll(
            { assertTrue(board.hasTunnel(Coordinate(5, 4), step, board.names.undergroundBelt)) },
            { assertTrue(board.hasTunnel(Coordinate(5, 5), step, board.names.undergroundBelt)) },
            { assertFalse(board.hasTunnel(Coordinate(5, 3), step, board.names.undergroundBelt)) },
            { assertFalse(board.hasTunnel(Coordinate(5, 6), step, board.names.undergroundBelt)) },
        )
    }

    /**
     * Two runs may share a tile when their axes differ, or when their underground kinds differ, so
     * the tunnel flags carry both facts per tile instead of one set entry per run.
     */
    @Test
    fun runsOnDifferentAxesOrKindsShareATile() {
        val board = newBoard()
        val south = Coordinate(0, 1)
        val east = Coordinate(1, 0)
        board.markTunnel(Coordinate(5, 3), Coordinate(5, 6), board.names.undergroundBelt)
        board.markTunnel(Coordinate(3, 5), Coordinate(6, 5), board.names.pipeToGround)

        assertAll(
            { assertTrue(board.hasTunnel(Coordinate(5, 5), south, board.names.undergroundBelt)) },
            { assertTrue(board.hasTunnel(Coordinate(5, 5), east, board.names.pipeToGround)) },
            { assertFalse(board.hasTunnel(Coordinate(5, 5), south, board.names.pipeToGround)) },
            { assertFalse(board.hasTunnel(Coordinate(5, 5), east, board.names.undergroundBelt)) },
        )
    }

    @Test
    fun aQueryOutsideTheFixedRectangleIsEmpty() {
        val board = newBoard()

        assertAll(
            { assertNull(board.entityAt(Coordinate(64, 0))) },
            { assertNull(board.entityAt(Coordinate(0, 64))) },
            { assertTrue(board.isFree(Coordinate(64, 0))) },
            { assertFalse(board.isReserved(Coordinate(64, 0))) },
        )
    }

    @Test
    fun aWriteOutsideTheFixedRectangleIsRejected() {
        val outside = Coordinate(64, 0)

        assertAll(
            {
                assertFailsWith<IllegalStateException> {
                    newBoard().placeBelt(outside, crudeOil, EAST)
                }
            },
            {
                assertFailsWith<IllegalStateException> {
                    newBoard().reserve(outside, crudeOil)
                }
            },
            {
                assertFailsWith<IllegalStateException> {
                    newBoard()
                        .markTunnel(Coordinate(63, 63), Coordinate(70, 63), "underground-belt")
                }
            },
        )
    }

    /**
     * Compaction rebuilds the board from a shifted entity list; every tile the old list covered
     * must be clear again, or a shrunk layout would keep a stale entity or reservation behind.
     */
    @Test
    fun replaceAllDropsTilesTheNewLayoutDoesNotCover() {
        val board = newBoard()
        board.placeBelt(Coordinate(1, 1), crudeOil, EAST)
        board.reserve(Coordinate(2, 2), crudeOil)
        board.markTunnel(Coordinate(0, 5), Coordinate(0, 8), board.names.undergroundBelt)
        val moved =
            BeltEntity(
                Coordinate(10, 10).area(),
                board.names.belt,
                EAST,
                LaneLoad.full(crudeOil),
            )

        board.replaceAll(listOf(moved))

        assertAll(
            { assertNull(board.entityAt(Coordinate(1, 1))) },
            { assertFalse(board.isReserved(Coordinate(2, 2))) },
            {
                assertFalse(
                    board.hasTunnel(
                        Coordinate(0, 6),
                        Coordinate(0, 1),
                        board.names.undergroundBelt,
                    ),
                )
            },
            { assertNotNull(board.entityAt(Coordinate(10, 10))) },
        )
    }
}
