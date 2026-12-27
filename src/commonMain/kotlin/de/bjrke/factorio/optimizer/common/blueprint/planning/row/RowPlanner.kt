package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.IMPORT_FEED
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.WIDE_ROUTE_MARGIN
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BeltGroup
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.MAX_ROW_BELTS
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.fits
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineBody
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.oneLaneCapacity
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.rowBeltPacking
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Dimension
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.model.FactoryProduction

/**
 * The column the machine rows start on: ten columns east of [IMPORT_FEED], the width of the west
 * corridor. That corridor holds the import connectors, their feed belts and a mixed lane's merge,
 * so it must hold the widest connector (five tiles for a chest), the merge column
 * [EAST_MERGE_OFFSET] columns west of the machines and that merge's approach tile, which puts its
 * floor at eight. Starting the machines east of the import markers keeps every placed tile on a
 * non-negative column, and the layout grows east from here. The import trimmer later moves every
 * connector to the furthest west column with a straight feed and removes the straight feed prefix,
 * so this offsets the blueprint instead of widening it — the finished layout starts at the
 * connector, not here.
 */
internal const val FIRST_MACHINE_X = IMPORT_FEED + 10

/** Free rows between two recipe rows, so their belts can be routed between them. */
private const val ROW_GAP = 17

/**
 * The first row starts this far south of the top of the coordinate field: the north lanes, the
 * fluid lanes and the route margin then stay on non-negative rows, so every absolute tile is
 * positive. It deliberately does not follow [ROW_GAP]: the row spacing may shrink, while this floor
 * must still hold the three rows of a north lane, a stack of fluid lanes and the router's margin.
 * Compaction removes empty corridors inside the placed bounds only, so it preserves this lower
 * bound.
 */
internal const val NORTH_MARGIN = 17

/**
 * How far west of the row an east-fed mixed lane starts its T merge. A fluid lane may sit on the
 * merge's turn row, so the turn column must stay west of the machine column where the lane head
 * starts; three columns leave both the merge and its U-turn clear of it.
 */
internal const val EAST_MERGE_OFFSET = 3

/** How far east of the row a west-fed mixed lane starts its T merge, clear of the product end. */
private const val WEST_MERGE_OFFSET = 8

/** One row to place, north to south, with the side its own producers sit on. */
internal data class RowUnit(val index: Int, val row: PlannedRow, val side: LineSide?)

/**
 * The plan-level decisions and machine geometry a layout needs before it places anything: the row
 * order, the side every belt should face, the feed side of every material network and the side its
 * producer exits on, plus every row's machines and lane rows.
 *
 * [planRows] turns a plain production into a row of copies and a direct-feed band into one row of
 * interleaved machines. Every second electromagnetic plant is turned 180° and mirrored, so a
 * touching neighbour's side result boxes meet and no pipe is needed between them. The result is
 * pure machine geometry, not an entity: the caller sizes the board from the machine boxes, then
 * [placeRows] writes the same rows; a machine's top is the lanes above it, so the plan cannot drop
 * them. A row whose solid belts do not fit is reported in the `failures` list passed to [planRows]
 * instead of being silently truncated.
 *
 * Capacity-safe inputs pair greedily, one material per lane, fed by a T merge west or east of the
 * row. Pairing a row that already fits still saves a belt row, the far-lane long inserter and often
 * a free machine column for a pole. An import anchors its pair west to east; two produced feeds
 * from opposite directions stay separate so neither has to cross the row. A single-recipe row that
 * would otherwise need more than [MAX_ROW_BELTS] solid rows may also pair over-capacity inputs as a
 * last resort; a multi-recipe band may not, so the band search rejects it and builds the recipes as
 * their own rows.
 */
internal class RowPlanner(
    private val plan: BlueprintPlan,
    private val logistics: LogisticsCalculator,
) {

    private val topology = RowTopology(plan)

    /** The rows to place, north to south, in the target-last topology order. */
    val units: List<RowUnit> = topology.build()

    /** The material this plan builds; its row owns the layout's southern product belt. */
    internal val targetMaterial: Material = plan.target

    fun isTargetRow(unit: RowUnit) = topology.isTargetRow(unit.index)

    fun isTopologyAware(unit: RowUnit) = topology.isTopologyAware(unit.index)

    fun preferredInputSide(unit: RowUnit, material: Material) =
        topology.preferredInputSide(unit.index, material)

    fun preferredOutputSide(unit: RowUnit, material: Material) =
        topology.preferredOutputSide(unit.index, material)

    /**
     * The direction [material]'s consumer belts run: `EAST` fed from the west, `WEST` from the
     * east.
     */
    fun feedDirection(material: Material) = topology.feedSides.feedDirection(material)

    /** The side [material]'s product belt exits on, opposite to its consumers' feed side. */
    fun productDirection(material: Material) = topology.feedSides.productDirection(material)

    /**
     * Plans every row's geometry once, then aligns produced inputs and turn tiles with their actual
     * producer outlet loads, without placing a single entity. A row whose solid belts do not fit
     * appends an issue to [failures], so the caller must pass the list the layout reports from.
     */
    fun planRows(failures: MutableList<LayoutIssue>): List<Row> {
        var y = NORTH_MARGIN
        val rows = buildList {
            for (unit in units) {
                val row = planRow(unit, y, failures)
                add(row)
                y = row.belts.map { it.y }.plus(row.factoryBottom).max() + ROW_GAP
            }
        }
        val producedLoads = rows.producedOutputLoads(plan)
        return rows.map { row ->
            val belts =
                row.belts.map { belt ->
                    val produced =
                        if (belt.io == Io.INPUT && belt.merge == null) {
                            producedLoads[belt.material]
                        } else {
                            null
                        }
                    if (produced == null) belt else belt.copy(load = produced)
                }
            Row(
                row.plannedRow,
                row.machines,
                row.bandHeight,
                row.lanes.copy(belts = belts),
                producedLoads,
            )
        }
    }

    /**
     * Whether the row [index] can be placed beside its belts. Runs the real [planRow] — the belt
     * packing, the shape solver and, for a mixed row, the link rooms — with the issue list thrown
     * away, so a caller that validates a finished band sees exactly what the layout would report. A
     * row index the plan does not hold fits nothing.
     */
    internal fun rowFits(index: Int): Boolean {
        val unit = units.firstOrNull { it.index == index } ?: return false
        val issues = mutableListOf<LayoutIssue>()
        planRow(unit, NORTH_MARGIN, issues)
        return issues.isEmpty()
    }

    /**
     * Builds a row: a plain production repeats its machine, while a direct-feed band interleaves
     * machines. A gap with a link gets an extra column for the inserters that move the intermediate
     * between the two machines; every other neighbor pair touches. The column advance follows each
     * machine's own factory width, so a band can pair machines of different sizes.
     */
    private fun planRow(
        unit: RowUnit,
        bandTop: Int,
        failures: MutableList<LayoutIssue>,
    ): Row {
        val plannedRow = unit.row

        val linkedGaps = plannedRow.links.mapTo(mutableSetOf()) { it.gap }
        linkedGaps += sidePortGaps(plannedRow.machines)
        val lefts = buildList {
            var left = FIRST_MACHINE_X
            for ((index, production) in plannedRow.machines.withIndex()) {
                add(left)
                left += production.machineBody().size.width
                if (index in linkedGaps) left += 1
            }
        }

        val shape = rowShape(bandTop, unit, lefts.last(), failures)
        val machines =
            plannedRow.machines.mapIndexed { index, production ->
                PlacedMachine(
                    production,
                    lefts[index],
                    shape.lanes.factoryTop + shape.offsets[index],
                    alternate = index % 2 == 1,
                )
            }
        return Row(
            plannedRow = plannedRow,
            machines = machines,
            bandHeight = shape.bandHeight,
            lanes = shape.lanes,
        )
    }

    /**
     * The lane rows and the band of a row, with every machine slid to an offset it can reach its
     * belts from. The row's own packing decides the groups and their sides, while `solveRowShape`
     * chooses the lane pair of every belt and where the machines sit; a row of equally sized copies
     * keeps every machine on the band top and its lanes where they always were.
     */
    private fun rowShape(
        bandTop: Int,
        unit: RowUnit,
        lastLeft: Int,
        failures: MutableList<LayoutIssue>,
    ): RowShapeFit {
        val plannedRow = unit.row
        val bandHeight = plannedRow.machines.maxOf { it.machineBody().size.height }
        val producerOrders = producerOrder(units, plan)
        val (inputs, outputs, groups) =
            rowBeltPacking(
                plannedRow,
                plan.beltMaterials,
                logistics,
                plan::machineRate,
                ::feedDirection,
                producerOrders,
            )

        val rates = RowRates(inputs, outputs, logistics.oneLaneCapacity(), producerOrders)
        val assigned = assignRowBelts(this, unit, groups, rates)
        // a mixed-size band has to keep its link rooms, because its machines no longer stand on one
        // edge; a uniform row places its interface inserters where it always did
        val solved =
            solveRowShape(
                plannedRow,
                assigned.map { SolverBelt(it.group, it.location.side) },
                logistics,
                requireLinkRoom =
                    plannedRow.machines.any { it.machineBody().size.height != bandHeight },
                nearOnly = groups.size <= 2,
            )
        // an unfittable row keeps the planned lanes and the band top so the caller still gets the
        // row it can report; the plan's band check rejects such a band before it is laid out
        val slots = solved?.slots ?: assigned.map { it.location.slot }
        val offsets = solved?.offsets ?: List(plannedRow.machines.size) { 0 }
        val placements = assigned.mapIndexed { index, placement ->
            BeltPlacement(locationFor(placement.location.side, slots[index]), placement.group)
        }
        val northRows =
            placements
                .filter { it.location.side == LineSide.NORTH }
                .maxOfOrNull { if (it.location.slot == BeltSlot.NEAR) 1 else 2 } ?: 0

        val factoryTop = bandTop + northRows + 1
        val factoryBottom = factoryTop + bandHeight - 1
        val rowRight = lastLeft + plannedRow.machines.last().machineBody().size.width - 1

        // the box covers the machines and the belt rows above them, which is where the row runs out
        // of room
        val area =
            Area(
                Coordinate(FIRST_MACHINE_X, bandTop),
                Dimension(rowRight - FIRST_MACHINE_X + 1, factoryBottom - bandTop + 1),
            )
        reportRowIssues(area, groups, solved == null, failures)

        val belts = placements.map { (location, group) ->
            beltFor(location, group, location.yfun(factoryTop, factoryBottom), rowRight, rates)
        }

        return RowShapeFit(
            lanes = RowLanes(factoryTop = factoryTop, belts = belts),
            bandHeight = bandHeight,
            offsets = offsets,
        )
    }

    /** One belt row: a single input, a pair with its T merge, or the one-lane product belt. */
    private fun beltFor(
        location: FixedBeltLocation,
        group: BeltGroup,
        y: Int,
        rowRight: Int,
        rates: RowRates,
    ): RowBelt {
        val output = group.materials.firstOrNull { it in rates.outputs }
        val io = if (output != null) Io.OUTPUT else Io.INPUT
        val direction = if (output != null) productDirection(output) else group.direction ?: EAST
        val merge =
            if (group.materials.size > 1) {
                BeltMerge(
                    column =
                        if (direction == EAST) FIRST_MACHINE_X - EAST_MERGE_OFFSET
                        else rowRight + WEST_MERGE_OFFSET,
                    above = location.above,
                    westMaterial =
                        if (direction == EAST) group.materials[0] else group.materials[1],
                    eastMaterial =
                        if (direction == EAST) group.materials[1] else group.materials[0],
                    direction = direction,
                )
            } else null
        val load =
            when {
                output != null -> productLoad(output, location.side, direction)
                merge != null -> merge.load
                else -> LaneLoad.full(group.materials.single())
            }
        val sideLoadsTurn =
            merge?.sideLoadsTurn(
                location.side,
                produced = plan.producerOf(merge.turnMaterial) != null,
            ) ?: false
        return RowBelt(y, load, direction, io, location.side, location.slot, merge, sideLoadsTurn)
    }
}

/** The actual outlet load each plan producer puts on its material's belt. */
private fun List<Row>.producedOutputLoads(plan: BlueprintPlan) = buildMap {
    for (row in this@producedOutputLoads) {
        for (belt in row.belts) {
            if (
                belt.io == Io.OUTPUT &&
                    plan.producerOf(belt.material) == row.plannedRow &&
                    belt.material !in this
            ) {
                put(belt.material, belt.load)
            }
        }
    }
}

/**
 * Reports a row the lanes cannot hold. An unfitted shape still returns a row on the band top, so
 * this keeps the failure inside the row's own area; the plan's band check rejects such a row
 * earlier.
 */
private fun reportRowIssues(
    area: Area,
    groups: List<BeltGroup>,
    unfitted: Boolean,
    failures: MutableList<LayoutIssue>,
) {
    if (unfitted) {
        failures += area.issue("row cannot place its differently sized machines beside its belts")
    }
    if (!groups.fits()) {
        failures +=
            area.issue(
                "row needs ${groups.size} solid belt rows, only $MAX_ROW_BELTS fit: " +
                    groups.drop(MAX_ROW_BELTS).flatMap { it.materials }.joinToString { it.name },
            )
    }
}

/**
 * The lane rows and band of a planned row: the geometry `rowShape` decides before a [Row] exists.
 * [offsets] is one row per machine, relative to [RowLanes.factoryTop].
 */
internal data class RowShapeFit(
    val lanes: RowLanes,
    /** The band height: the tallest machine's. */
    val bandHeight: Int,
    /** The row every machine starts on, relative to [RowLanes.factoryTop]. */
    val offsets: List<Int>,
)

/** The fixed row [slot] takes on [side], mapping a solved lane pair back to a belt row. */
private fun locationFor(side: LineSide, slot: BeltSlot) =
    when (side) {
        LineSide.NORTH ->
            if (slot == BeltSlot.NEAR) FixedBeltLocation.NEAR_TOP else FixedBeltLocation.FAR_TOP
        LineSide.SOUTH ->
            if (slot == BeltSlot.NEAR) FixedBeltLocation.NEAR_BOTTOM
            else FixedBeltLocation.FAR_BOTTOM
    }

internal enum class FixedBeltLocation(
    val side: LineSide,
    /** The lane pair this row belongs to; a solved shape may swap the two rows of a side. */
    val slot: BeltSlot,
    /** Whether a mixed lane's T merge sits above this belt row. */
    val above: Boolean,
    val yfun: (Int, Int) -> Int,
) {
    NEAR_TOP(LineSide.NORTH, BeltSlot.NEAR, false, { top, _ -> top - 2 }),
    NEAR_BOTTOM(LineSide.SOUTH, BeltSlot.NEAR, true, { _, bottom -> bottom + 2 }),
    FAR_TOP(LineSide.NORTH, BeltSlot.FAR, true, { top, _ -> top - 3 }),
    FAR_BOTTOM(LineSide.SOUTH, BeltSlot.FAR, false, { _, bottom -> bottom + 3 }),
}

/**
 * A product belt is filled from the machine edge only. An inserter drops onto the lane farther from
 * it, in the belt's own left/right frame: an eastbound belt above the machines (inserters below it)
 * fills its left lane, one below them (inserters above it) its right lane; a westbound belt flips
 * both. The other lane stays free.
 */
private fun productLoad(material: Material, side: LineSide, direction: Direction) =
    LaneLoad.half(
        material,
        left = (side == LineSide.NORTH) == (direction == EAST),
    )

/**
 * The gaps a row reserves for the side boxes of a lone electromagnetic plant. The plant's west/east
 * boxes have no lane row, so a touching machine buries them; one plant may share a band, but only
 * with an empty column on each side that has a neighbour. A plant at a row edge needs no gap there:
 * the row's edge lies outside the machine row. A row with several plants is the band search's
 * concern (`mixesElectromagneticPlants`), which keeps them in their own same-recipe band.
 */
internal fun sidePortGaps(machines: List<FactoryProduction>): Set<Int> {
    val plants =
        machines.withIndex().filter { (_, production) ->
            production.factory == Factory.ELECTROMAGNETIC_PLANT
        }
    if (plants.size != 1) return emptySet()
    val index = plants.single().index
    return buildSet {
        if (index > 0) add(index - 1)
        if (index < machines.lastIndex) add(index)
    }
}

/**
 * How far east and south of the machine boxes the layout rectangle reaches. The lanes stay on the
 * machine columns except a west-fed row's merge, [WEST_MERGE_OFFSET] columns east of its last
 * machine, and the inserters sit on the machine edges. A route search then places up to
 * [WIDE_ROUTE_MARGIN] past the *live* extent of everything placed, measured from that live extent,
 * so the extent creeps as routes go in; the output connector and the fluid drain marker add a few
 * more tiles past the last one. Twice the wide margin covers the merge overhang and that creep
 * while staying capacity only: the printed layout is the entity extent, never the margin. A stage
 * that leaves the rectangle is a bug, and [LayoutPlacer.place] rejects the write.
 */
private const val BOARD_MARGIN = 2 * WIDE_ROUTE_MARGIN

/**
 * The placer covering the machine boxes of [rows] plus [BOARD_MARGIN] east and south. Its rectangle
 * starts at the origin: every machine tile is already east of the import corridor and south of the
 * north margin, and the lanes and merge stay inside the margin.
 */
internal fun placerArea(rows: List<Row>): Area {
    val width = rows.maxOf { it.right } + 1 + BOARD_MARGIN
    val height = rows.maxOf { it.factoryBottom } + 1 + BOARD_MARGIN
    return Area(0, 0, width, height)
}
