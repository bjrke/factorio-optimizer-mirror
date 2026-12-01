package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineDirection
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineMirror
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.model.FactoryProduction

/** One machine of a row: the production it builds, the column it starts on and its facing. */
internal class PlacedMachine(
    val production: FactoryProduction,
    val left: Int,
    /** The blueprint direction; every second electromagnetic plant is turned 180°. */
    val direction: Direction = blueprintMachineDirection(production.factory),
    /** Whether the blueprint mirrors the machine before applying [direction]. */
    val mirror: Boolean = false,
) {

    /**
     * A machine at an alternating slot: the turn and the mirror are set together, so a facing
     * cannot be placed without the reflection its port table needs.
     */
    constructor(
        production: FactoryProduction,
        left: Int,
        alternate: Boolean,
    ) : this(
        production,
        left,
        blueprintMachineDirection(production.factory, alternate),
        blueprintMachineMirror(production.factory, alternate),
    )
}

/** The footprint [this] machine covers inside [row]; a row's box is one machine's footprint. */
internal fun PlacedMachine.machineArea(row: Row) =
    Area(Coordinate(left, row.factoryTop), row.box.dimension)

/**
 * The T merge that turns two single-material feeds into one mixed lane.
 *
 * The merge tile sits on [column] in the row beyond the lane (above for a far north lane and a near
 * south lane, below for a near north lane and a far south lane). One feeder enters from the west
 * and one from the east; the [direction] says which side the two source belts come from and
 * therefore which feeder is the straight one and which makes the U-turn. The two feeder sides map
 * to the lanes by the merge tile's own direction: an above merge (south) fills its right lane from
 * the west and its left lane from the east; a below merge (north) fills left from the west and
 * right from the east. A turn keeps the lane slots.
 *
 * A **produced** turn feeder on an outer lane (see [sideLoadsTurn]) feeds the merge from its open
 * side instead of making the U-turn, so only the merge tile is placed; the delivery router puts the
 * turn belt on the merge row, still leaving the merge fed from both sides.
 */
internal data class BeltMerge(
    val column: Int,
    val above: Boolean,
    val westMaterial: Material,
    val eastMaterial: Material,
    /** The lane's travel direction: the source belts approach from this side. */
    val direction: Direction,
) {

    /** The mixed lane load; a turn keeps these left/right slots. */
    val load: LaneLoad
        get() =
            if (above) LaneLoad.mixed(left = eastMaterial, right = westMaterial)
            else LaneLoad.mixed(left = westMaterial, right = eastMaterial)

    /** The merge tile's own facing (it is perpendicular to the lane). */
    val mergeDirection: Direction
        get() = if (above) SOUTH else NORTH

    /** The feeder that enters the merge straight from the lane's source side. */
    val straightMaterial: Material
        get() = if (direction == EAST) westMaterial else eastMaterial

    /** The feeder that makes the U-turn into the other side of the merge. */
    val turnMaterial: Material
        get() = if (direction == EAST) eastMaterial else westMaterial

    /** The column of the U-turn feeder's turn and approach tiles, or of its direct side-load. */
    val turnColumn: Int
        get() = if (direction == EAST) column + 1 else column - 1

    /** The direction of the U-turn feeder's approach tile (it feeds the merge from the side). */
    val approachDirection: Direction
        get() = if (direction == EAST) WEST else EAST

    /**
     * Whether the turn feeder can approach this merge from the outside instead of making the U-turn
     * around it. Only a merge beyond the lane qualifies: an outer lane has a free row behind its
     * turn, while an inner lane's turn row lies between the lane and the machines and can only be
     * reached by routing around the lane.
     */
    fun turnFeedsFromOutside(side: LineSide): Boolean = above == (side == LineSide.NORTH)

    /**
     * Whether the turn feeder feeds the merge from its open side instead of using the U-turn: only
     * a produced feed may do so, because an imported feed has to keep its marker route straight.
     */
    fun sideLoadsTurn(side: LineSide, produced: Boolean): Boolean =
        produced && turnFeedsFromOutside(side)

    fun mergeRow(y: Int) = if (above) y - 1 else y + 1

    fun turnRow(y: Int) = if (above) y - 2 else y + 2

    /** The lane's columns, including the merge column. */
    fun laneColumns(right: Int, left: Int) = if (direction == EAST) column..right else left..column
}

/**
 * One belt row of a row. A plain input belt fills both lanes with [LaneLoad.material]; a mixed
 * input belt has one material per lane; a product belt fills only the lane its inserters drop onto.
 */
internal data class RowBelt(
    val y: Int,
    val load: LaneLoad,
    val direction: Direction,
    val io: Io,
    val side: LineSide,
    /** Set only for a mixed input belt. */
    val merge: BeltMerge? = null,
    /**
     * Whether [merge]'s turn feeder feeds the merge from its open side instead of making the
     * U-turn. The plan decides it while planning, so placement and the delivery router read the
     * same answer. Always `false` without a [merge]; every constructor states it so no hand-built
     * mixed belt can silently fall back to the wrong turn shape.
     */
    val sideLoadsTurn: Boolean,
) {
    val material: Material
        get() = load.material

    val materials: Set<Material>
        get() = load.materials

    val isMixed: Boolean
        get() = load.isMixed
}

/**
 * The input and output belt rows of a row and the solid materials those lanes carry.
 *
 * The row geometry before a row exists: where the machines start and which belt rows they need.
 * [nearRow] and [farRow] are the input belts above the machines, [belowRow] a third input belt
 * below them, [outputRow] the product belt.
 */
internal data class RowLanes(
    val factoryTop: Int,
    val belts: List<RowBelt>,
)

/**
 * One row of machines, with its input lanes and output belt. A plain recipe is a row of copies of
 * it; a direct-feed band is a row of differently-built machines whose [interfaces] insert the
 * intermediate straight from one machine into the next.
 */
internal class Row(
    /** The plan row this geometry places. */
    val plannedRow: PlannedRow,
    /** The production each machine builds, left to right; one entry per machine. */
    val machines: List<PlacedMachine>,
    val box: Area,
    val lanes: RowLanes,
) {

    /** The direct insertions between the machines, by the gap they sit in. */
    val interfaces: List<PlannedLink>
        get() = plannedRow.links

    val copies
        get() = machines.size

    val left
        get() = box.x

    val factoryTop
        get() = box.y

    val width
        get() = box.width

    val height
        get() = box.height

    val factoryBottom
        get() = factoryTop + height - 1

    val right
        get() = machines.last().left + width - 1

    val belts
        get() = lanes.belts

    fun inserterRow(side: LineSide) =
        when (side) {
            LineSide.NORTH -> factoryTop - 1
            LineSide.SOUTH -> factoryBottom + 1
        }
}

/**
 * The row that puts [material] on a belt, or null while it is not placed or when the plan imports
 * it. The query belongs to the planned rows, so a stage that receives them does not need the
 * planner that produced them.
 */
internal fun List<Row>.producerRow(plan: BlueprintPlan, material: Material): Row? {
    val producer = plan.producerOf(material) ?: return null
    return firstOrNull { row -> row.plannedRow == producer }
}
