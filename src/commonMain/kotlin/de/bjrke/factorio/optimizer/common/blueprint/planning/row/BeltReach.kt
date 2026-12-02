package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.core.model.LineSide

/**
 * The two belt rows a lane pair puts beside a machine band: the one next to it and the one beyond.
 */
internal enum class BeltSlot {
    NEAR,
    FAR,
}

/**
 * The rows a machine band covers, its top machines' row through its last one. A row's machines need
 * not fill it: a band of differently sized machines leaves the shorter ones a choice of rows.
 */
internal data class RowBand(val top: Int, val bottom: Int) {

    /** The rows the band covers. */
    val height
        get() = bottom - top + 1
}

/**
 * One insertable tile: the row an inserter stands on and whether it is a long one.
 *
 * [y] is the inserter's own row. Its belt end and its machine end are one row away for a short
 * inserter and two rows away for a long one, on opposite sides of [y].
 */
internal data class SlotReach(val y: Int, val long: Boolean)

/**
 * The belt row of [slot] on [side]: the near lane sits two rows beyond the machine band's edge and
 * the far lane three, the rows [FixedBeltLocation] plans for a row.
 */
internal fun slotY(bandTop: Int, bandBottom: Int, side: LineSide, slot: BeltSlot): Int =
    when (side) {
        LineSide.NORTH -> if (slot == BeltSlot.NEAR) bandTop - 2 else bandTop - 3
        LineSide.SOUTH -> if (slot == BeltSlot.NEAR) bandBottom + 2 else bandBottom + 3
    }

/**
 * How one inserter of [side] reaches [slot] for a machine that starts at [machineTop] and is
 * [machineHeight] tall inside [band], or null when no single inserter reaches both the belt and the
 * machine.
 *
 * The rows mirror `LayoutValidationInserter`'s 1/2 reach: the belt tile and the machine tile are
 * both `reach` rows from the inserter, on opposite sides of it, so a short inserter spans one row
 * each way and a long one two. The inserter therefore stands either on the row edge, the row just
 * outside the band ([RowBand.top] - 1 or [RowBand.bottom] + 1), or on the band's outer machine row
 * ([RowBand.top] or [RowBand.bottom]), which is the second row inside the band once its inserter
 * row is counted. A near belt for a machine inset one or two rows from its band edge is reachable
 * only from that outer machine row with a long inserter; the far belt only from the row edge.
 *
 * @throws IllegalArgumentException when [machineHeight] does not fit the band: a machine taller
 *   than its row cannot be placed, so it is a caller bug rather than an unreachable slot.
 */
internal fun reachSlot(
    machineTop: Int,
    machineHeight: Int,
    band: RowBand,
    side: LineSide,
    slot: BeltSlot,
): SlotReach? {
    require(machineHeight in 1..band.height) {
        "a machine height of $machineHeight does not fit the ${band.height}-row band " +
            "${band.top}..${band.bottom}"
    }
    val bodyBottom = machineTop + machineHeight - 1
    val step = if (side == LineSide.NORTH) -1 else 1
    val want = slotY(band.top, band.bottom, side, slot)
    val edge = if (side == LineSide.NORTH) band.top - 1 else band.bottom + 1
    val inset = if (side == LineSide.NORTH) band.top else band.bottom
    for ((y, long) in listOf(edge to false, edge to true, inset to true)) {
        val reach = if (long) 2 else 1
        if (y + step * reach != want) continue
        if (y - step * reach !in machineTop..bodyBottom) continue
        if (y in machineTop..bodyBottom) continue
        return SlotReach(y, long)
    }
    return null
}
