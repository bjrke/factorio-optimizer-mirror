package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeInserter
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineBody
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.util.epsilonCeil

/**
 * Builds the inserters that move a direct-feed band's internal material straight from one machine
 * into the next. They sit in the gap column between the two machines, on every row both bodies
 * share that neither neighbor needs for a fluid port, as many as the link's flow needs. The gap
 * column lies between the two machine boxes, so the row plan only needs the machine boxes to size
 * the board.
 */
internal class BandInterfacePlacer(private val placer: LayoutPlacer) {

    fun place(row: Row) {
        for ((gap, links) in row.interfaces.groupBy { it.gap }) placeGap(row, gap, links)
    }

    /**
     * Places every link of [gap]. Two links may share one gap; each takes its own slice of the free
     * rows in link order, so their inserters cannot end up on the same tile. A mixed band's shape
     * is solved with its link rooms enforced, so a short gap there is a bug; a uniform row keeps
     * the old behavior and places the inserters that still fit, because the row planner only
     * rejects a short link once the band sizes differ.
     */
    private fun placeGap(row: Row, gap: Int, links: List<PlannedLink>) {
        val left = row.machines[gap]
        val right = row.machines[gap + 1]
        val blocked =
            facingPortRows(left, left.top, east = true) +
                facingPortRows(right, right.top, east = false)
        val free =
            (maxOf(left.top, right.top)..minOf(left.bottom, right.bottom)).filterNot(
                blocked::contains,
            )
        val needed = links.map {
            maxOf(1, epsilonCeil(placer.logistics.directInserterCount(it.flow)))
        }
        val mixed = row.machines.any { it.size.height != row.bandHeight }
        check(!mixed || free.size >= needed.sum()) {
            "gap $gap of machines ${left.production.material.name} and " +
                "${right.production.material.name} keeps ${free.size} rows " +
                "${left.top}..${right.bottom} after its fluid ports, its links need $needed"
        }
        val x = left.left + left.size.width
        var cursor = 0
        for ((link, count) in links.zip(needed)) {
            val producer = if (link.producerIsLeft) left else right
            val consumer = if (link.producerIsLeft) right else left
            val outFilter =
                producer.production
                    .machineBody()
                    .linkInserterFilter(producer.production, producer = true, link.material)
            val inFilter =
                consumer.production
                    .machineBody()
                    .linkInserterFilter(consumer.production, producer = false, link.material)
            val filters = outFilter.filters + inFilter.filters
            val spoilResult = inFilter.spoilResult ?: outFilter.spoilResult
            for (y in free.drop(cursor).take(count)) {
                placer.placeInserter(
                    Coordinate(x, y),
                    if (link.producerIsLeft) WEST else EAST,
                    setOf(link.material),
                    filters = filters,
                    spoilResult = spoilResult,
                )
            }
            cursor += count
        }
    }
}
