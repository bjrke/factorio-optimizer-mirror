package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeInserter
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.usesFluid
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.factorio.optimizer.common.util.epsilonCeil

/**
 * Builds the inserters that move a direct-feed band's internal material straight from one machine
 * into the next. They sit in the gap column between the two machines, on every machine row that
 * neither neighbor needs for a fluid port, as many as fit. The gap column lies between the machine
 * boxes, so the row plan only needs the machine boxes to size the board.
 */
internal class BandInterfacePlacer(private val logistics: LogisticsCalculator) {

    fun place(row: Row, placer: LayoutPlacer) {
        for (link in row.interfaces) placeInterface(row, link, placer)
    }

    private fun placeInterface(row: Row, link: PlannedLink, placer: LayoutPlacer) {
        val left = row.machines[link.gap]
        val right = row.machines[link.gap + 1]
        val blocked = portRows(row, left, east = true) + portRows(row, right, east = false)
        val free = (row.factoryTop..row.factoryBottom).filterNot(blocked::contains)
        val needed = maxOf(1, epsilonCeil(logistics.directInserterCount(link.flow)))
        val x = left.left + row.width
        for (y in free.take(needed)) {
            placer.placeInserter(
                Coordinate(x, y),
                if (link.producerIsLeft) WEST else EAST,
                link.material,
            )
        }
    }

    /** The machine rows [machine] keeps free for a fluid port on the side facing the gap. */
    private fun portRows(row: Row, machine: PlacedMachine, east: Boolean): Set<Int> {
        val production = machine.production
        if (!production.usesFluid()) return emptySet()
        val edge = if (east) row.width else -1
        return prototypeFluidPorts(production.factory, machine.direction, machine.mirror)
            .filter { it.tile.x == edge }
            .mapTo(mutableSetOf()) { row.factoryTop + it.tile.y }
    }
}
