package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.rowInputs
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.rowOutputs
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.Material

/**
 * The row shape for a target-last layout: every producer branch sits above the target, so the
 * target row is the southmost row and its product leaves on the south side.
 *
 * That shape is what makes the layout mirrorable north to south: a mirrored copy placed below has
 * its product row at its own northern edge, directly against the original's southern product row,
 * so the two half-lanes can be merged into one full belt. Never distribute the target's branches
 * around it again; a target in the middle breaks that adjacency.
 *
 * The target's direct producer branches are ordered largest first, so the largest branch sits
 * nearest the target, and every branch stays contiguous outward. Rows disconnected from the target
 * have no feed side; they go above the target too, so the target stays last. The result is the
 * north-to-south [units] order plus the preferred side of every belt: an input faces its producer
 * and a product faces the consumer that placed the row. The target material always exits south,
 * because it is the final product; another row that consumes it still takes its feed from the
 * target's south side.
 *
 * Nodes are the row **positions** in `BlueprintPlan.rows`, never row values: two structurally equal
 * rows are two occurrences and must not collapse into one graph node.
 */
internal class RowTopology(plan: BlueprintPlan) {

    private val targetMaterial = plan.target

    /** One plan row and the belt facts the graph needs, indexed by its plan position. */
    private class RowInfo(
        val row: PlannedRow,
        val inputs: Map<Material, Double>,
        val outputs: Map<Material, Double>,
        val beltMaterials: Set<Material>,
        val right: Int,
    )

    private val infos: List<RowInfo> =
        plan.rows.map { row ->
            val linked = row.links.mapTo(mutableSetOf()) { it.material }
            RowInfo(
                row = row,
                // The topology keeps the whole-machine rates: they only rank producers and pick a
                // side, and scaling them changes the row order enough to separate power networks.
                // The scaled rates drive the belts, not the graph (`BlueprintPlan.machineRate`).
                inputs = rowInputs(row.machines).minus(row.fullyInternalInputs),
                outputs = rowOutputs(row.machines).minus(linked),
                beltMaterials = row.beltMaterials,
                right =
                    FIRST_MACHINE_X +
                        row.machines.sumOf { it.factory.size.width } +
                        row.links.map { it.gap }.toSet().size - 1,
            )
        }

    private val targetIndex: Int? =
        infos.indexOfFirst { targetMaterial in it.beltMaterials }.takeIf { it >= 0 }
            ?: infos
                .indexOfFirst { info ->
                    info.row.productions.any { it.recipe.name == targetMaterial.name }
                }
                .takeIf { it >= 0 }
            ?: infos.lastIndex.takeIf { it >= 0 }

    /** The first row that exports a material, matching `BlueprintPlan.producerOf`. */
    private val producerIndex: Map<Material, Int> = buildMap {
        infos.forEachIndexed { index, info ->
            for (material in info.beltMaterials) {
                if (material !in this) put(material, index)
            }
        }
    }

    /** The feed side of every material on a belt, and the side its producer's product exits on. */
    val feedSides: FeedSides =
        FeedSides(
            inputs = infos.map { it.inputs },
            rowRights = infos.map { it.right },
            producerIndex = producerIndex,
            beltMaterials = plan.beltMaterials,
            target = targetMaterial,
        )

    private val parent = MutableList<Int?>(infos.size) { null }
    private val children = List(infos.size) { mutableListOf<Int>() }
    private val branchSide = MutableList<LineSide?>(infos.size) { null }
    private val layoutIndex = MutableList(infos.size) { -1 }

    fun build(): List<RowUnit> {
        val root =
            targetIndex
                ?: return infos.mapIndexed { index, info ->
                    RowUnit(index, info.row, null)
                }
        val discovered = BooleanArray(infos.size)
        val queue = ArrayDeque<Int>()
        discovered[root] = true
        queue += root

        while (queue.isNotEmpty()) {
            val consumer = queue.removeFirst()
            val candidates =
                producersOf(consumer)
                    .filter { it != consumer && !discovered[it] }
                    .sortedWith(
                        compareByDescending<Int> { producer ->
                                val supplied = infos[producer].beltMaterials
                                infos[consumer].inputs.entries.sumOf { (material, rate) ->
                                    if (material in supplied) rate else 0.0
                                }
                            }
                            .thenBy { it }
                            .thenBy {
                                infos[it]
                                    .row
                                    .productions
                                    .map { p -> p.recipe.name }
                                    .sorted()
                                    .joinToString("+")
                            },
                    )
            for (producer in candidates) {
                parent[producer] = consumer
                children[consumer] += producer
                discovered[producer] = true
                queue += producer
            }
        }

        assignSides(root)

        val targetLast = mutableListOf<Pair<Int, LineSide?>>()
        val emitted = BooleanArray(infos.size)
        emit(root, targetLast, emitted)
        // rows with no path to the target have no feed relation to it; they still go above it so
        // the target stays the southmost row
        val disconnected =
            infos.indices
                .filter { !emitted[it] }
                .sortedBy {
                    infos[it].row.productions.map { p -> p.recipe.name }.sorted().joinToString("+")
                }
                .map { it to null }
        val ordered = disconnected + targetLast
        ordered.forEachIndexed { position, (index, _) -> layoutIndex[index] = position }
        return ordered.map { (index, side) -> RowUnit(index, infos[index].row, side) }
    }

    /**
     * Puts every branch above the target, largest branch nearest it. Every row keeps its producers
     * on its north side, so the target is emitted last and its product can exit south.
     */
    private fun assignSides(root: Int) {
        val ordered = children[root].sortedByDescending { subtreeSize(it) }
        children[root].clear()
        children[root] += ordered
        val queue = ArrayDeque<Int>()
        ordered.forEach { child ->
            branchSide[child] = LineSide.NORTH
            queue += child
        }
        while (queue.isNotEmpty()) {
            val row = queue.removeFirst()
            for (child in children[row]) {
                branchSide[child] = LineSide.NORTH
                queue += child
            }
        }
    }

    private fun emit(
        row: Int,
        out: MutableList<Pair<Int, LineSide?>>,
        emitted: BooleanArray,
    ) {
        if (emitted[row]) return
        emitted[row] = true
        val north = children[row].filter { branchSide[it] == LineSide.NORTH }
        val south = children[row].filter { branchSide[it] == LineSide.SOUTH }
        north.asReversed().forEach { emit(it, out, emitted) }
        out += row to branchSide[row]
        south.forEach { emit(it, out, emitted) }
    }

    /** The rows that put one of [row]'s external inputs on a belt. */
    private fun producersOf(row: Int): List<Int> =
        infos[row].inputs.keys.mapNotNull { producerIndex[it] }.distinct()

    /** How many rows the branch rooted at [row] contains, for nearest-first branch ordering. */
    private fun subtreeSize(row: Int): Int = 1 + children[row].sumOf { subtreeSize(it) }

    /** Whether [index] is the row that builds the target. */
    fun isTargetRow(index: Int): Boolean = index == targetIndex

    /** Whether the row at [index] has a producer or consumer row, so its belts have a side. */
    fun isTopologyAware(index: Int): Boolean =
        parent[index] != null ||
            infos[index].inputs.keys.any { producerIndex[it] != null } ||
            infos[index].outputs.keys.any { consumersOf(it, index).isNotEmpty() }

    /** The side [material]'s producer sits on, or the row's own producer side for an import. */
    fun preferredInputSide(index: Int, material: Material): LineSide? {
        val producer = producerIndex[material]
        if (producer == null || producer == index) return branchSide[index]
        val rowPosition = layoutIndex[index]
        val producerPosition = layoutIndex[producer]
        if (rowPosition < 0 || producerPosition < 0) return branchSide[index]
        return if (producerPosition < rowPosition) LineSide.NORTH else LineSide.SOUTH
    }

    /**
     * The side [material]'s consumer sits on. The target material always exits south, whether or
     * not another row consumes it: it is the final product and must stay on the layout's south edge
     * so a mirrored copy can merge its product belt.
     */
    fun preferredOutputSide(index: Int, material: Material): LineSide? {
        if (index == targetIndex && material == targetMaterial) return LineSide.SOUTH
        val consumers = consumersOf(material, index)
        val rowPosition = layoutIndex[index]
        if (rowPosition < 0) return null
        val placingSide =
            parent[index]
                ?.takeIf { it in consumers }
                ?.let { placing -> layoutIndex[placing].takeIf { it >= 0 } }
                ?.let { position -> if (position < rowPosition) LineSide.NORTH else LineSide.SOUTH }
        val positioned = consumers.mapNotNull { consumer ->
            layoutIndex[consumer].takeIf { it >= 0 }?.let { consumer to it }
        }
        val north =
            positioned
                .filter { (_, position) -> position < rowPosition }
                .sumOf { (consumer, _) -> infos[consumer].inputs[material] ?: 0.0 }
        val south =
            positioned
                .filterNot { (_, position) -> position < rowPosition }
                .sumOf { (consumer, _) -> infos[consumer].inputs[material] ?: 0.0 }
        return placingSide
            ?: when {
                consumers.isEmpty() -> null
                south >= north -> LineSide.SOUTH
                else -> LineSide.NORTH
            }
    }

    /** The rows that take [material] from [producer] over a belt. */
    private fun consumersOf(material: Material, producer: Int): List<Int> =
        infos.indices.filter { it != producer && material in infos[it].inputs }
}

/**
 * Which side of [unit] each produced material's producer row sits on, in the north-to-south [units]
 * order. A pair whose producers straddle the consumer gives its west feeder to the northern
 * producer: that trunk comes down the open west corridor, while the southern producer loops around
 * the east side. Imports have no producer row, so they keep the import rule.
 */
internal fun producerSides(
    units: List<RowUnit>,
    plan: BlueprintPlan,
    unit: RowUnit,
): Map<Material, LineSide> {
    val order = units.withIndex().associate { (index, rowUnit) -> rowUnit.row to index }
    val consumer = order.getValue(unit.row)
    return buildMap {
        for (material in plan.rows.flatMapTo(mutableSetOf()) { it.beltMaterials }) {
            val producer = plan.producerOf(material) ?: continue
            val producerOrder = order[producer] ?: continue
            when {
                producerOrder < consumer -> put(material, LineSide.NORTH)
                producerOrder > consumer -> put(material, LineSide.SOUTH)
            }
        }
    }
}
