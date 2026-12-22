package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.crudeOil
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LayoutPlacerTest : BaseGameCtxTest() {

    @Test
    fun aRowReservationStartsAtItsWestBound() {
        val placer = testPlacer()
        placer.reserveRow(y = 5, fromX = 10, material = crudeOil)

        assertAll(
            { assertTrue(placer.isReserved(Coordinate(10, 5))) },
            { assertTrue(placer.isReserved(Coordinate(20, 5))) },
            { assertFalse(placer.isReserved(Coordinate(9, 5))) },
            { assertFalse(placer.isReserved(Coordinate(10, 6))) },
            { assertEquals(crudeOil, placer.reservedMaterialAt(Coordinate(10, 5))) },
        )
    }

    @Test
    fun clearingTheRowSectionsReleasesEveryRow() {
        val placer = testPlacer()
        placer.reserveRow(y = 5, fromX = 10, material = crudeOil)

        placer.clearRowReservations()

        assertAll(
            { assertFalse(placer.isReserved(Coordinate(10, 5))) },
            { assertNull(placer.reservedMaterialAt(Coordinate(10, 5))) },
        )
    }

    @Test
    fun aTunnelIsRecordedUnderItsSpanAndNotOnItsEnds() {
        val placer = testPlacer()
        placer.markTunnel(Coordinate(5, 3), Coordinate(5, 6), pipe = false)
        val step = Coordinate(0, 1)

        assertAll(
            { assertTrue(placer.hasTunnel(Coordinate(5, 4), step, pipe = false)) },
            { assertTrue(placer.hasTunnel(Coordinate(5, 5), step, pipe = false)) },
            { assertFalse(placer.hasTunnel(Coordinate(5, 3), step, pipe = false)) },
            { assertFalse(placer.hasTunnel(Coordinate(5, 6), step, pipe = false)) },
        )
    }

    /**
     * Two runs may share a tile when their axes differ, or when their underground kinds differ, so
     * the tunnel flags carry both facts per tile instead of one set entry per run.
     */
    @Test
    fun runsOnDifferentAxesOrKindsShareATile() {
        val placer = testPlacer()
        val south = Coordinate(0, 1)
        val east = Coordinate(1, 0)
        placer.markTunnel(Coordinate(5, 3), Coordinate(5, 6), pipe = false)
        placer.markTunnel(Coordinate(3, 5), Coordinate(6, 5), pipe = true)

        assertAll(
            { assertTrue(placer.hasTunnel(Coordinate(5, 5), south, pipe = false)) },
            { assertTrue(placer.hasTunnel(Coordinate(5, 5), east, pipe = true)) },
            { assertFalse(placer.hasTunnel(Coordinate(5, 5), south, pipe = true)) },
            { assertFalse(placer.hasTunnel(Coordinate(5, 5), east, pipe = false)) },
        )
    }

    @Test
    fun aQueryOutsideTheFixedRectangleIsEmpty() {
        val placer = testPlacer()

        assertAll(
            { assertNull(placer.entityAt(Coordinate(64, 0))) },
            { assertNull(placer.entityAt(Coordinate(0, 64))) },
            { assertTrue(placer.isFree(Coordinate(64, 0))) },
            { assertFalse(placer.isReserved(Coordinate(64, 0))) },
        )
    }

    @Test
    fun aWriteOutsideTheFixedRectangleIsRejected() {
        val outside = Coordinate(256, 0)

        assertAll(
            {
                assertFailsWith<IllegalStateException> {
                    testPlacer().placeBelt(outside, crudeOil, EAST)
                }
            },
            {
                assertFailsWith<IllegalStateException> {
                    testPlacer().reserve(outside, crudeOil)
                }
            },
            {
                assertFailsWith<IllegalStateException> {
                    testPlacer()
                        .markTunnel(Coordinate(255, 255), Coordinate(262, 255), pipe = false)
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
        val placer = testPlacer()
        placer.placeBelt(Coordinate(1, 1), crudeOil, EAST)
        placer.reserve(Coordinate(2, 2), crudeOil)
        placer.markTunnel(Coordinate(0, 5), Coordinate(0, 8), pipe = false)
        val moved =
            BeltEntity(
                Coordinate(10, 10).area(),
                placer.logistics.belt.identifier,
                EAST,
                LaneLoad.full(crudeOil),
            )

        placer.replaceAll(listOf(moved))

        assertAll(
            { assertNull(placer.entityAt(Coordinate(1, 1))) },
            { assertFalse(placer.isReserved(Coordinate(2, 2))) },
            { assertFalse(placer.hasTunnel(Coordinate(0, 6), Coordinate(0, 1), pipe = false)) },
            { assertNotNull(placer.entityAt(Coordinate(10, 10))) },
        )
    }

    @Test
    fun restoringASnapshotRestoresTileAndRowReservations() {
        val placer = testPlacer()
        val blocking = Coordinate(2, 2)
        val approach = Coordinate(3, 2)
        val transient = Coordinate(4, 4)
        placer.reserve(blocking, crudeOil)
        placer.reserve(approach, crudeOil, approach = true)
        placer.reserveRow(y = 5, fromX = 10, material = crudeOil)
        val snapshot = placer.snapshot
        placer.reserve(transient, crudeOil)
        placer.clearRowReservations()

        placer.restore(snapshot)

        assertAll(
            { assertTrue(placer.isReserved(blocking)) },
            { assertEquals(crudeOil, placer.reservedMaterialAt(blocking)) },
            { assertFalse(placer.isReserved(approach)) },
            { assertEquals(crudeOil, placer.reservedMaterialAt(approach)) },
            { assertTrue(placer.isReserved(Coordinate(10, 5))) },
            { assertEquals(crudeOil, placer.reservedMaterialAt(Coordinate(10, 5))) },
            { assertFalse(placer.isReserved(transient)) },
            { assertNull(placer.reservedMaterialAt(transient)) },
        )
    }

    /** A pole's wired copy replaces the placed one, so every tile query must return the copy. */
    @Test
    fun replacingAnEntityUpdatesTheTileQuery() {
        val placer = testPlacer()
        val original =
            BeltEntity(
                Coordinate(1, 1).area(),
                placer.logistics.belt.identifier,
                EAST,
                LaneLoad.full(crudeOil),
            )
        val replacement = original.copy(direction = WEST)
        placer.place(original)

        placer.replaceAt(0, replacement)

        assertSame(replacement, placer.entityAt(Coordinate(1, 1)))
    }

    /** The tile slots stay fixed, so a replace may not move the entity it replaces. */
    @Test
    fun replacingAnEntityWithADifferentAreaIsRejected() {
        val placer = testPlacer()
        placer.placeBelt(Coordinate(1, 1), crudeOil, EAST)
        val moved =
            BeltEntity(
                Coordinate(2, 2).area(),
                placer.logistics.belt.identifier,
                EAST,
                LaneLoad.full(crudeOil),
            )

        assertFailsWith<IllegalArgumentException> { placer.replaceAt(0, moved) }
    }
}
