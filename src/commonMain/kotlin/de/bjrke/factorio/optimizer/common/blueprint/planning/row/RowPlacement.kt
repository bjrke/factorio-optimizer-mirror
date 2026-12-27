package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.isFree
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.FactoryMachine
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.SpoilingChestMachine
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineBody
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.game.prototype.SpoilingChest

/**
 * Writes every row planned by `RowPlanner.planRows` into [placer]: the machines first, then the
 * inserters and band interfaces that serve them, then the lane belts and their merges. A spoiling
 * production places its selected [spoilingChest] instead of a pseudo machine. Only a merge needs a
 * free-tile check, and the placer answers it instead of a set of planned coordinates.
 */
internal fun placeRows(
    placer: LayoutPlacer,
    rows: List<Row>,
    failures: MutableList<LayoutIssue>,
    spoilingChest: SpoilingChest = SpoilingChest.STEEL,
) {
    val machineInserters = MachineInserterPlacer(placer, failures)
    val bandInterfaces = BandInterfacePlacer(placer)
    for (row in rows) {
        for (machine in row.machines) {
            val production = machine.production
            when (val body = production.machineBody()) {
                is FactoryMachine ->
                    placer.place(
                        MachineEntity(
                            body.factory,
                            machine.area,
                            production.recipe.name,
                            machine.direction,
                            machine.mirror,
                        ),
                    )
                SpoilingChestMachine ->
                    placer.place(
                        ChestEntity(machine.area, body.blueprintName(spoilingChest)),
                    )
            }
        }
        machineInserters.place(row)
        bandInterfaces.place(row)
        placeLanes(row, placer, failures)
    }
}

/**
 * Places the input output belts of [row] across the whole row, including the gaps of a band. A
 * mixed belt also gets its T merge: the mixed merge tile, and the U-turn turn and approach tiles
 * unless [RowBelt.sideLoadsTurn] says a produced turn feeder feeds the merge from the outside. The
 * two feeders' last straight tiles are left to the delivery router.
 */
private fun placeLanes(
    row: Row,
    placer: LayoutPlacer,
    failures: MutableList<LayoutIssue>,
) {
    for (belt in row.belts) {
        val merge = belt.merge
        if (merge == null) {
            for (x in row.left..row.right) {
                placer.placeBelt(Coordinate(x, belt.y), belt.load, belt.direction)
            }
            continue
        }
        for (x in merge.laneColumns(row.right, row.left)) {
            placer.placeBelt(Coordinate(x, belt.y), belt.load, belt.direction)
        }
        val mergeRow = merge.mergeRow(belt.y)
        mergeBelt(
            Coordinate(merge.column, mergeRow),
            merge.load,
            merge.mergeDirection,
            placer,
            failures,
        )
        if (!belt.sideLoadsTurn) {
            val turnRow = merge.turnRow(belt.y)
            val turnLoad =
                row.producedLoads[merge.turnMaterial] ?: LaneLoad.full(merge.turnMaterial)
            mergeBelt(
                Coordinate(merge.turnColumn, turnRow),
                turnLoad,
                merge.mergeDirection,
                placer,
                failures,
            )
            mergeBelt(
                Coordinate(merge.turnColumn, mergeRow),
                turnLoad,
                merge.approachDirection,
                placer,
                failures,
            )
        }
    }
}

private fun mergeBelt(
    coordinate: Coordinate,
    load: LaneLoad,
    direction: Direction,
    placer: LayoutPlacer,
    failures: MutableList<LayoutIssue>,
) {
    if (!placer.isFree(coordinate)) {
        failures += coordinate.issue("merge tile $coordinate is already occupied")
        return
    }
    placer.placeBelt(coordinate, load, direction)
}
