package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.LineSide.NORTH
import de.bjrke.factorio.optimizer.common.core.model.LineSide.SOUTH
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTable
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** The band the tables below put their machines in; a row's own rows start here. */
private const val BAND_TOP = 10

/** The four slots of a machine, north near first, then the south pair. */
private val SLOTS =
    listOf(
        NORTH to BeltSlot.NEAR,
        NORTH to BeltSlot.FAR,
        SOUTH to BeltSlot.NEAR,
        SOUTH to BeltSlot.FAR,
    )

/** A reach expected on the row edge with a short inserter: (rows outside the band, long). */
private val EDGE_SHORT = 1 to false

/** A reach expected on the row edge with a long inserter: (rows outside the band, long). */
private val EDGE_LONG = 1 to true

/** A reach expected on the band's outer machine row with a long inserter. */
private val INSET_LONG = 0 to true

private fun bandBottom(bandHeight: Int) = BAND_TOP + bandHeight - 1

private fun reach(
    machineHeight: Int,
    bandHeight: Int,
    offset: Int,
    side: LineSide,
    slot: BeltSlot,
): SlotReach? =
    reachSlot(
        machineTop = BAND_TOP + offset,
        machineHeight = machineHeight,
        band = RowBand(BAND_TOP, bandBottom(bandHeight)),
        side = side,
        slot = slot,
    )

/**
 * A expected reach as `SlotReach`; a null expectation means no single inserter reaches the slot.
 */
private fun Pair<Int, Boolean>?.toReach(bandHeight: Int, side: LineSide): SlotReach? {
    if (this == null) return null
    val (outside, long) = this
    val row = if (side == NORTH) BAND_TOP - outside else bandBottom(bandHeight) + outside
    return SlotReach(row, long)
}

/** A reach as (rows outside the band, long), so a north and a south slot can be compared. */
private fun SlotReach?.relative(bandHeight: Int, side: LineSide): Pair<Int, Boolean>? {
    if (this == null) return null
    val outside = if (side == NORTH) BAND_TOP - y else y - bandBottom(bandHeight)
    return outside to long
}

/** One expected slot of one machine placement. */
private data class SlotCase(
    val machineHeight: Int,
    val bandHeight: Int,
    val offset: Int,
    val side: LineSide,
    val slot: BeltSlot,
    val expected: Pair<Int, Boolean>?,
)

/**
 * The four slots of a machine [offset] rows below the band top; omitted slots must be unreachable.
 */
private fun at(
    machineHeight: Int,
    bandHeight: Int,
    offset: Int,
    northNear: Pair<Int, Boolean>? = null,
    northFar: Pair<Int, Boolean>? = null,
    southNear: Pair<Int, Boolean>? = null,
    southFar: Pair<Int, Boolean>? = null,
): List<SlotCase> =
    listOf(
        SlotCase(machineHeight, bandHeight, offset, NORTH, BeltSlot.NEAR, northNear),
        SlotCase(machineHeight, bandHeight, offset, NORTH, BeltSlot.FAR, northFar),
        SlotCase(machineHeight, bandHeight, offset, SOUTH, BeltSlot.NEAR, southNear),
        SlotCase(machineHeight, bandHeight, offset, SOUTH, BeltSlot.FAR, southFar),
    )

private fun assertSlots(vararg groups: List<SlotCase>) =
    assertTableOf(*groups.flatMap { it }.toTypedArray()) { case ->
        val expected = case.expected.toReach(case.bandHeight, case.side)
        val actual = reach(case.machineHeight, case.bandHeight, case.offset, case.side, case.slot)
        if (expected == null) assertNull(actual) else assertEquals(expected, actual)
    }

/** A machine of [machineHeight] rows inside a band of [bandHeight] rows, [offset] below the top. */
private data class Shape(val machineHeight: Int, val bandHeight: Int, val offset: Int)

/** One reach must touch the belt and the machine on opposite sides of the inserter. */
private fun assertReachSpansTheInserter(shape: Shape, side: LineSide, slot: BeltSlot) {
    val slotReach = reach(shape.machineHeight, shape.bandHeight, shape.offset, side, slot) ?: return
    val step = if (side == NORTH) -1 else 1
    val span = if (slotReach.long) 2 else 1
    val top = BAND_TOP + shape.offset
    val body = top..(top + shape.machineHeight - 1)
    assertAll(
        {
            assertEquals(
                slotY(BAND_TOP, bandBottom(shape.bandHeight), side, slot),
                slotReach.y + step * span,
            )
        },
        { assertContains(body, slotReach.y - step * span, body.toString()) },
        { assertContainsNot(body, slotReach.y, body.toString()) },
    )
}

class BeltReachTest {

    @Test
    fun theSlotsSitOnThePlannedBeltRows() {
        assertAll(
            {
                assertEquals(
                    FixedBeltLocation.NEAR_TOP.yfun(BAND_TOP, 15),
                    slotY(BAND_TOP, 15, NORTH, BeltSlot.NEAR),
                )
            },
            {
                assertEquals(
                    FixedBeltLocation.FAR_TOP.yfun(BAND_TOP, 15),
                    slotY(BAND_TOP, 15, NORTH, BeltSlot.FAR),
                )
            },
            {
                assertEquals(
                    FixedBeltLocation.NEAR_BOTTOM.yfun(BAND_TOP, 15),
                    slotY(BAND_TOP, 15, SOUTH, BeltSlot.NEAR),
                )
            },
            {
                assertEquals(
                    FixedBeltLocation.FAR_BOTTOM.yfun(BAND_TOP, 15),
                    slotY(BAND_TOP, 15, SOUTH, BeltSlot.FAR),
                )
            },
        )
    }

    @Test
    fun aFourRowBandFitsAThreeTallMachineAtEitherEnd() {
        assertSlots(
            at(3, 4, 0, EDGE_SHORT, EDGE_LONG, INSET_LONG, EDGE_LONG),
            at(3, 4, 1, INSET_LONG, EDGE_LONG, EDGE_SHORT, EDGE_LONG),
        )
    }

    @Test
    fun aFiveRowBandDropsTheFarSlotOnTheEmptySide() {
        assertSlots(
            at(3, 5, 0, EDGE_SHORT, EDGE_LONG, INSET_LONG),
            at(3, 5, 1, INSET_LONG, EDGE_LONG, INSET_LONG, EDGE_LONG),
            at(3, 5, 2, INSET_LONG, null, EDGE_SHORT, EDGE_LONG),
        )
    }

    @Test
    fun aThreeRowBandFitsATwoTallMachineAtEitherEnd() {
        assertSlots(
            at(2, 3, 0, EDGE_SHORT, EDGE_LONG, INSET_LONG, EDGE_LONG),
            at(2, 3, 1, INSET_LONG, EDGE_LONG, EDGE_SHORT, EDGE_LONG),
        )
    }

    @Test
    fun aFourRowBandReachesTheFarSlotOnlyNearTheEdge() {
        assertSlots(
            at(2, 4, 0, EDGE_SHORT, EDGE_LONG, INSET_LONG),
            at(2, 4, 1, INSET_LONG, EDGE_LONG, INSET_LONG, EDGE_LONG),
            at(2, 4, 2, INSET_LONG, null, EDGE_SHORT, EDGE_LONG),
        )
    }

    @Test
    fun aFiveRowBandNeverReachesAllFourSlotsOfATwoTallMachine() {
        assertSlots(
            at(2, 5, 0, EDGE_SHORT, EDGE_LONG),
            at(2, 5, 1, INSET_LONG, EDGE_LONG, INSET_LONG),
            at(2, 5, 2, INSET_LONG, null, INSET_LONG, EDGE_LONG),
            at(2, 5, 3, null, null, EDGE_SHORT, EDGE_LONG),
        )
        val reached =
            (0..3).associateWith { offset ->
                SLOTS.count { (side, slot) -> reach(2, 5, offset, side, slot) != null }
            }
        assertAll(
            { assertEquals(emptyMap(), reached.filterValues { it > 3 }, reached.toString()) },
            { assertEquals(emptyMap(), reached.filterValues { it == 4 }, reached.toString()) },
            { assertEquals(mapOf(0 to 2, 1 to 3, 2 to 3, 3 to 2), reached) },
        )
    }

    @Test
    fun aTallBandDropsTheFarSlotOnceTheMachineClearsTheEdge() {
        assertSlots(
            at(3, 9, 0, EDGE_SHORT, EDGE_LONG),
            at(3, 9, 1, INSET_LONG, EDGE_LONG),
            at(3, 9, 2, INSET_LONG),
            at(3, 9, 3),
            at(3, 9, 4, southNear = INSET_LONG),
            at(3, 9, 5, southNear = INSET_LONG, southFar = EDGE_LONG),
            at(3, 9, 6, southNear = EDGE_SHORT, southFar = EDGE_LONG),
        )
    }

    @Test
    fun theSouthSideMirrorsTheNorthSideOffset() {
        // the machine's room to slide inside the band; its mirrored copy starts `slide - offset`
        // rows below the band top, so the same side of the machine faces the opposite lane
        val slide = 9 - 3
        assertTable(0..6) { offset ->
            assertAll(
                {
                    assertEquals(
                        reach(3, 9, offset, NORTH, BeltSlot.NEAR).relative(9, NORTH),
                        reach(3, 9, slide - offset, SOUTH, BeltSlot.NEAR).relative(9, SOUTH),
                    )
                },
                {
                    assertEquals(
                        reach(3, 9, offset, NORTH, BeltSlot.FAR).relative(9, NORTH),
                        reach(3, 9, slide - offset, SOUTH, BeltSlot.FAR).relative(9, SOUTH),
                    )
                },
            )
        }
    }

    @Test
    fun aMachineTallerThanItsBandIsRejected() {
        val failure =
            assertFailsWith<IllegalArgumentException> {
                reachSlot(
                    machineTop = BAND_TOP,
                    machineHeight = 5,
                    band = RowBand(BAND_TOP, bandBottom(4)),
                    side = NORTH,
                    slot = BeltSlot.NEAR,
                )
            }
        assertContains(
            failure.message.orEmpty(),
            "does not fit",
            message = failure.message.orEmpty(),
        )
    }

    @Test
    fun everyReachSpansTheBeltAndTheMachine() {
        val shapes =
            (1..4).flatMap { machineHeight ->
                (machineHeight..5).flatMap { bandHeight ->
                    (0..bandHeight - machineHeight).map { offset ->
                        Shape(machineHeight, bandHeight, offset)
                    }
                }
            }
        assertTableOf(*shapes.toTypedArray()) { shape ->
            for ((side, slot) in SLOTS) assertReachSpansTheInserter(shape, side, slot)
        }
    }

    @Test
    fun aCentredThreeByThreeReachesEverySlot() {
        assertAll(
            {
                assertEquals(
                    SlotReach(BAND_TOP, long = true),
                    reach(3, 5, 1, NORTH, BeltSlot.NEAR),
                )
            },
            {
                assertEquals(
                    SlotReach(BAND_TOP - 1, long = true),
                    reach(3, 5, 1, NORTH, BeltSlot.FAR),
                )
            },
            {
                assertEquals(
                    SlotReach(bandBottom(5), long = true),
                    reach(3, 5, 1, SOUTH, BeltSlot.NEAR),
                )
            },
            {
                assertEquals(
                    SlotReach(bandBottom(5) + 1, long = true),
                    reach(3, 5, 1, SOUTH, BeltSlot.FAR),
                )
            },
        )
    }
}
