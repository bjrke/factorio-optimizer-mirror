package de.bjrke.factorio.optimizer.common.blueprint.placing.compaction

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.isSingleMaterial
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io

/**
 * A belt is spliceable when the run on both sides is the same material and direction, or when it is
 * a corner: the belt behind it feeds it straight and the tile ahead is a perpendicular belt of the
 * same material. Dropping the corner frees the row for the shift and lets the belt behind side-load
 * the lane that moved up; the perpendicular lane is never itself in the corridor, so the corner
 * sits at the corridor's edge. No belt may side-load into the cut tile. Anything other than a plain
 * belt next to it (a loader, an underground end, a machine) stops the corridor, so a shift can
 * never pull a belt off such a neighbor.
 *
 * A tunnel output right behind the belt is the one exception: removing the belt lands the output on
 * its tile, so the output takes over the feed and only the straight consumer ahead has to continue
 * the lane. That consumer may be a splitter, which takes items on its back, or the input end of the
 * next run, which the output feeds directly. A plain belt behind is the same case: the shift lands
 * it on the cut tile, so a splitter or the next run's input ahead stays fed without the cut belt.
 */
internal fun beltCuttable(
    index: LayoutIndex,
    tile: Coordinate,
    belt: BeltEntity,
    orientation: SeamOrientation,
): Boolean {
    if (losesSideLoad(index, tile, orientation)) return false
    val behind = index.at(tile - belt.direction.step)
    val ahead = index.at(tile + belt.direction.step)

    return when {
        fedFromBehind(behind, belt) && takesStraightAhead(ahead, belt) -> true
        replacedByTunnelOutput(behind, ahead, belt) -> true
        fedFromPlainBelt(behind, belt) && takesConsumableAhead(ahead, belt) -> true

        // a corner into a perpendicular lane: drop the turn belt, the one behind it turns into the
        // lane
        else -> cornersIntoPerpendicularLane(behind, ahead, belt)
    }
}

/** A perpendicular belt facing into the cut tile would lose its side-load. */
private fun losesSideLoad(
    index: LayoutIndex,
    tile: Coordinate,
    orientation: SeamOrientation,
): Boolean =
    acrossTiles(orientation, tile).any { side ->
        val other = index.at(side)
        other is ConveyorEntity && other.direction.step == tile - side
    }

/**
 * Whether [ahead] takes [belt]'s load straight on, or is empty. A null [behind] is part of the
 * straight rule: a belt with nothing on either side is a wall of its own, not a feed.
 */
private fun takesStraightAhead(ahead: LayoutEntity?, belt: BeltEntity): Boolean =
    ahead == null ||
        (ahead is BeltEntity &&
            ahead.direction == belt.direction &&
            ahead.load.takesStraightFrom(belt.load))

/** Whether the tile behind actually feeds [belt]'s lane. */
private fun fedFromPlainBelt(behind: LayoutEntity?, belt: BeltEntity): Boolean =
    behind is BeltEntity &&
        behind.direction == belt.direction &&
        belt.load.takesStraightFrom(behind.load)

/** The same rule, with an empty back counting as "needs no feed" for the straight splice. */
private fun fedFromBehind(behind: LayoutEntity?, belt: BeltEntity): Boolean =
    behind == null || fedFromPlainBelt(behind, belt)

/**
 * Whether [ahead] takes [belt]'s load straight as a consumer: a splitter takes items on its back,
 * and the input end of the next run takes them directly. Both keep the lane after the shift.
 */
private fun takesConsumableAhead(ahead: LayoutEntity?, belt: BeltEntity): Boolean =
    when (ahead) {
        is SplitterEntity ->
            ahead.direction == belt.direction && ahead.load.takesStraightFrom(belt.load)
        is UndergroundBeltEntity ->
            ahead.io == Io.INPUT &&
                ahead.direction == belt.direction &&
                ahead.load.feedsInto(belt.load)
        else -> false
    }

/**
 * Whether the belt behind turns into a perpendicular lane [belt] can feed: the lane head the shift
 * moves onto the corner keeps the feeder's lane frame, so a mixed feeder survives only when both
 * sides agree lane for lane. Material sets alone would splice a swapped corner and merge its lanes.
 */
private fun cornersIntoPerpendicularLane(
    behind: LayoutEntity?,
    ahead: LayoutEntity?,
    belt: BeltEntity,
): Boolean =
    behind is BeltEntity &&
        behind.direction == belt.direction &&
        behind.load.sameMaterialsAs(belt.load) &&
        ahead is BeltEntity &&
        ahead.direction != belt.direction &&
        ahead.direction != belt.direction.opposite() &&
        ahead.load.takesStraightFrom(behind.load)

/**
 * Whether the tunnel output behind [belt] takes over its feed when a corridor removes it: the
 * output lands on the belt's tile and pours into [ahead], so the belt itself is redundant. The
 * output and the consumer must carry the belt's single material and face along the lane; a splitter
 * is a consumer because it takes items on its back, and the input of the next run is one because
 * the output feeds it directly.
 */
private fun replacedByTunnelOutput(
    behind: LayoutEntity?,
    ahead: LayoutEntity?,
    belt: BeltEntity,
): Boolean =
    behind is UndergroundBeltEntity &&
        behind.io == Io.OUTPUT &&
        behind.direction == belt.direction &&
        behind.isSingleMaterial(belt.load.material) &&
        belt.isSingleMaterial(behind.material) &&
        when (ahead) {
            is BeltEntity ->
                ahead.direction == belt.direction && ahead.load.sameMaterialsAs(belt.load)
            is SplitterEntity ->
                ahead.direction == belt.direction && ahead.isSingleMaterial(behind.material)
            else ->
                ahead is UndergroundBeltEntity &&
                    ahead.io == Io.INPUT &&
                    ahead.direction == belt.direction &&
                    ahead.load.feedsInto(belt.load)
        }
