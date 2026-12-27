package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineDirection
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineMirror
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineBody
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Dimension
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.model.FactoryProduction

/** One machine of a row: the production it builds, the tile it starts on and its facing. */
internal class PlacedMachine(
    val production: FactoryProduction,
    val area: Area,
    /** The blueprint direction; every second electromagnetic plant is turned 180°. */
    val direction: Direction = blueprintMachineDirection(production.factory),
    /** Whether the blueprint mirrors the machine before applying [direction]. */
    val mirror: Boolean = false,
) {

    val top
        get() = topLeft.y

    val left
        get() = topLeft.x

    /** The machine's last column, `left + width - 1`. */
    val right
        get() = left + size.width - 1

    val size
        get() = area.dimension

    /** The machine's last row, `top + height - 1`. */
    val bottom
        get() = top + size.height - 1

    val topLeft
        get() = area.topLeft

    constructor(
        production: FactoryProduction,
        left: Int,
        /** The row of the machine's north edge; the lane bands above the row end before it. */
        top: Int,
        /**
         * The machine's own footprint. It defaults to its factory's, so a band that pairs
         * differently sized machines still gives each one its own box instead of the row's
         * reference footprint.
         */
        size: Dimension = production.machineBody().size,
        /** The blueprint direction; every second electromagnetic plant is turned 180°. */
        direction: Direction = blueprintMachineDirection(production.factory),
        /** Whether the blueprint mirrors the machine before applying [direction]. */
        mirror: Boolean = false,
    ) : this(production, Area(Coordinate(left, top), size), direction, mirror)

    /**
     * A machine at an alternating slot: the turn and the mirror are set together, so a facing
     * cannot be placed without the reflection its port table needs.
     */
    constructor(
        production: FactoryProduction,
        left: Int,
        top: Int,
        alternate: Boolean,
    ) : this(
        production,
        Area(Coordinate(left, top), production.machineBody().size),
        direction = blueprintMachineDirection(production.factory, alternate),
        mirror = blueprintMachineMirror(production.factory, alternate),
    )
}

/**
 * The T merge that turns two single-material feeds into one mixed lane.
 *
 * The merge tile sits on [column] in the row beyond the lane (above for a far north lane and a near
 * south lane, below for a near north lane and a far south lane). One feeder enters from the west
 * and one from the east; the [direction] says which side the two source belts come from and
 * therefore which feeder is the straight one and which makes the U-turn. `packRowBelts` puts a
 * produced pair's northern producer on the west feeder; that trunk comes down the open west
 * corridor, so the pair does not cross the row to reach its merge. The two feeder sides map to the
 * lanes by the merge tile's own direction: an above merge (south) fills its right lane from the
 * west and its left lane from the east; a below merge (north) fills left from the west and right
 * from the east. A turn keeps the lane slots.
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
 * One belt row of a row. An imported plain input fills both lanes, a produced plain input inherits
 * its producer outlet's load, a mixed input has one material per lane, and a product belt fills
 * only the lane its inserters drop onto.
 */
internal data class RowBelt(
    val y: Int,
    val load: LaneLoad,
    val direction: Direction,
    val io: Io,
    val side: LineSide,
    /** The lane pair this belt takes beside the machines: the near row or the far one. */
    val slot: BeltSlot,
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
    /**
     * The row band's height: the tallest machine's, so a row that pairs differently sized machines
     * still gives each one its own [PlacedMachine.size] and leaves the shorter ones room to slide.
     */
    val bandHeight: Int,
    val lanes: RowLanes,
    /** Actual producer outlet loads used by produced inputs and their routed turn tiles. */
    val producedLoads: Map<Material, LaneLoad> = emptyMap(),
) {

    /** The direct insertions between the machines, by the gap they sit in. */
    val interfaces: List<PlannedLink>
        get() = plannedRow.links

    val copies
        get() = machines.size

    val left
        get() = machines.first().left

    val factoryTop
        get() = lanes.factoryTop

    /** The rows the band covers, the lane top's machines down to the last one. */
    val height
        get() = bandHeight

    val factoryBottom
        get() = factoryTop + height - 1

    /** The eastmost column any machine covers, so a narrower last machine still fits. */
    val right
        get() = machines.maxOf { it.right }

    /** The row band: every machine box and the rows it slides in. */
    val box: Area
        get() = Area(Coordinate(left, factoryTop), Dimension(right - left + 1, height))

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
