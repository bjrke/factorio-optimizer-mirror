package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BeltGroup
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.MAX_ROW_BELTS
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.FixedBeltLocation.FAR_BOTTOM
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.FixedBeltLocation.FAR_TOP
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.FixedBeltLocation.NEAR_BOTTOM
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.FixedBeltLocation.NEAR_TOP
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material

/** The belt rows one side of a row can hold: the north and south half of [MAX_ROW_BELTS]. */
private const val MAX_BELT_ROWS_PER_SIDE = MAX_ROW_BELTS / 2

/** The row's solid input and output rates and the lane capacity every belt decision reads. */
internal data class RowRates(
    val inputs: Map<Material, Double>,
    val outputs: Map<Material, Double>,
    val laneCapacity: Double,
    /**
     * The north-to-south position of each produced input's producer row. A spill-over merge gives
     * the west feeder to the more northern producer, matching `packRowBelts`.
     */
    val producerOrder: Map<Material, Int> = emptyMap(),
)

/** One belt group and the fixed row beside the machines it was assigned to. */
internal data class BeltPlacement(val location: FixedBeltLocation, val group: BeltGroup)

/**
 * Assigns every belt group a row beside the machines. A topology-aware row puts a product on the
 * side of its consumer and an input on the side of its producer; each side holds at most two rows,
 * so an overflowing group first shares a lane with a pair that still fits and moves to the other
 * side only when no pair does. A row that needs at most two belts gives each side one row, so both
 * belts sit on the near rows; the far rows are only used from three belts on. A row without
 * producer/consumer rows keeps the rate-ranked layout that stands for a single-row plan.
 */
internal fun assignRowBelts(
    planner: RowPlanner,
    unit: RowUnit,
    groups: List<BeltGroup>,
    rates: RowRates,
): List<BeltPlacement> {
    val used = groups.take(MAX_ROW_BELTS)
    return if (planner.isTopologyAware(unit)) topologyPlacements(planner, unit, used, rates)
    else legacyPlacements(used, rates.outputs)
}

private fun legacyPlacements(
    used: List<BeltGroup>,
    outputs: Map<Material, Double>,
): List<BeltPlacement> {
    val firstOutput = used.indexOfFirst { group -> group.materials.any { it in outputs } }
    val locations =
        when (firstOutput) {
            0 -> listOf(NEAR_BOTTOM, NEAR_TOP, FAR_TOP, FAR_BOTTOM)
            2 -> listOf(NEAR_TOP, NEAR_BOTTOM, FAR_BOTTOM, FAR_TOP)
            else -> listOf(NEAR_TOP, NEAR_BOTTOM, FAR_TOP, FAR_BOTTOM)
        }
    return used.zip(locations).map { (group, location) -> BeltPlacement(location, group) }
}

private fun topologyPlacements(
    planner: RowPlanner,
    unit: RowUnit,
    used: List<BeltGroup>,
    rates: RowRates,
): List<BeltPlacement> {
    val bySide = LineSide.entries.associateWith { mutableListOf<BeltGroup>() }
    val perSide = if (used.size <= 2) 1 else MAX_BELT_ROWS_PER_SIDE
    val ordered =
        used.sortedWith(
            compareByDescending<BeltGroup> { group -> group.materials.any { it in rates.outputs } }
                .thenByDescending { group ->
                    group.materials.maxOf { rates.inputs[it] ?: rates.outputs[it] ?: 0.0 }
                },
        )
    for (group in ordered) {
        val preferred = preferredSide(planner, unit, group, rates)
        if (preferred != null && bySide.getValue(preferred).size < perSide) {
            bySide.getValue(preferred) += group
            continue
        }
        // A full preferred side can still take the group by sharing a belt with one of its
        // single-input lanes, which keeps a fast input off the far side of the row.
        if (preferred != null && mergeInto(bySide.getValue(preferred), group, rates)) {
            continue
        }
        val available = LineSide.entries.filter { bySide.getValue(it).size < perSide }
        val side = available.minByOrNull { bySide.getValue(it).size } ?: LineSide.SOUTH
        bySide.getValue(side) += group
    }
    return placementsBySide(
        bySide,
        if (planner.isTargetRow(unit)) planner.targetMaterial else null,
    )
}

/** A product follows its consumer, an input its producer; the largest input wins a mixed group. */
private fun preferredSide(
    planner: RowPlanner,
    unit: RowUnit,
    group: BeltGroup,
    rates: RowRates,
): LineSide? {
    val output = group.materials.firstOrNull { it in rates.outputs }
    return if (output != null) planner.preferredOutputSide(unit, output)
    else
        group.materials
            .maxByOrNull { rates.inputs[it] ?: 0.0 }
            ?.let { planner.preferredInputSide(unit, it) }
}

/**
 * A target row's product must be the southmost belt, so a mirrored copy's product row meets it.
 * When an input also sits south of the machines, the product takes the far row and the input the
 * near one; with no other south group the product already is the southmost belt.
 */
private fun placementsBySide(bySide: Map<LineSide, List<BeltGroup>>, targetMaterial: Material?) =
    buildList {
        bySide.getValue(LineSide.NORTH).forEachIndexed { index, group ->
            add(BeltPlacement(if (index == 0) NEAR_TOP else FAR_TOP, group))
        }
        val south =
            if (targetMaterial == null) bySide.getValue(LineSide.SOUTH)
            else
                bySide.getValue(LineSide.SOUTH).sortedBy { group ->
                    group.materials.any { it == targetMaterial }
                }
        south.forEachIndexed { index, group ->
            add(BeltPlacement(if (index == 0) NEAR_BOTTOM else FAR_BOTTOM, group))
        }
    }

/**
 * Pairs a spill-over input with a single-lane input already on its preferred side. Both rates must
 * fit one lane, so the mixed belt costs no throughput.
 */
private fun mergeInto(
    sideGroups: MutableList<BeltGroup>,
    group: BeltGroup,
    rates: RowRates,
): Boolean {
    if (group.materials.size != 1) return false
    val material = group.materials.single()
    if (material in rates.outputs) return false
    if ((rates.inputs[material] ?: 0.0) > rates.laneCapacity) return false
    val index = sideGroups.indexOfFirst { candidate ->
        candidate.materials.size == 1 &&
            candidate.direction == group.direction &&
            candidate.materials.none { it in rates.outputs } &&
            (rates.inputs[candidate.materials.single()] ?: 0.0) <= rates.laneCapacity
    }
    if (index < 0) return false
    val candidate = sideGroups[index]
    sideGroups[index] =
        BeltGroup(
            mergedMaterials(candidate, group, rates),
            candidate.direction ?: group.direction,
        )
    return true
}

/**
 * The merged pair's material order. The candidate keeps the straight feeder unless both rows have a
 * producer position, in which case the more northern producer takes the west feeder, which is the
 * straight one for an eastbound pair and the turn for a westbound one.
 */
private fun mergedMaterials(
    candidate: BeltGroup,
    group: BeltGroup,
    rates: RowRates,
): List<Material> {
    val candidateMaterial = candidate.materials.single()
    val material = group.materials.single()
    val order = rates.producerOrder
    val candidateOrder = order[candidateMaterial]
    val materialOrder = order[material]
    val north =
        if (candidateOrder != null && materialOrder != null) {
            if (candidateOrder < materialOrder) candidateMaterial else material
        } else null
    val reorder =
        north != null &&
            if (candidate.direction == EAST) north != candidateMaterial
            else north == candidateMaterial
    return if (reorder) listOf(material, candidateMaterial)
    else candidate.materials + group.materials
}
