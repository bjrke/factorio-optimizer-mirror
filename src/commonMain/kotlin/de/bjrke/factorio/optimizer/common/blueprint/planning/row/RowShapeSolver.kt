package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BeltGroup
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.MAX_ROW_BELTS
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedLink
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineBody
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.usesFluid
import de.bjrke.factorio.optimizer.common.core.model.LineSide
import de.bjrke.factorio.optimizer.common.core.model.LineSide.NORTH
import de.bjrke.factorio.optimizer.common.core.model.LineSide.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.util.epsilonCeil

/** The belt rows one side of a row can hold, as `assignRowBelts` reads them. */
private const val MAX_BELTS_PER_SIDE = MAX_ROW_BELTS / 2

/**
 * One belt group and the side of the machines it runs on: the solver's input, because the row's own
 * [RowBelt]s only exist once a shape is chosen.
 */
internal data class SolverBelt(val group: BeltGroup, val side: LineSide)

/**
 * A row shape the solver accepts: where each machine sits inside the two to five row band, the lane
 * pair every belt group takes, and how many free body rows each direct link got.
 *
 * [offsets] and [slots] are per machine and per [SolverBelt] in input order; [linkRooms] is per
 * [PlannedRow.links] entry. The values are diagnostics as much as geometry: a caller that wires the
 * shape in can read the link room back to explain why a band failed to fit.
 */
internal data class RowShape(
    /** The machine rows each machine starts on, relative to the band's top row. */
    val offsets: List<Int>,
    /** The lane pair of every solver belt, aligned with the belt list handed to the solver. */
    val slots: List<BeltSlot>,
    /** The free body rows of every link, in link order, before the inserters are placed. */
    val linkRooms: List<Int>,
)

/**
 * The first shape of [row] whose machines all reach the [belts] they need and, unless
 * [requireLinkRoom] is off, whose links keep room for the inserters that move their material.
 * Returns null when no shape fits, which a caller reports rather than silently dropping a belt.
 *
 * The search is in band coordinates: the tallest machine sets the band height, a machine's offset
 * is its distance from the band's top row, and `reachSlot` answers whether a belt row is reachable
 * from there. The belt rows themselves are tried near first, so a uniform row keeps its lanes as
 * close to the machines as before, and a machine that can reach several offsets keeps its body
 * against the band top. Every free row of a link is a row for an inserter, so a link whose two
 * bodies do not overlap, or whose shared rows a fluid port claims, is rejected here rather than
 * built and reported later.
 *
 * [requireLinkRoom] stays on for a caller that places the link inserters from the shape. The row
 * geometry is fitted before the interface inserters move to their machine offsets, and only a band
 * search that knows the inserter count can reject a band no shape feeds, so a stage that fits the
 * lanes alone turns the criterion off and still reads the rooms back as diagnostics.
 */
internal fun solveRowShape(
    row: PlannedRow,
    belts: List<SolverBelt>,
    logistics: LogisticsCalculator,
    requireLinkRoom: Boolean = true,
    nearOnly: Boolean = false,
): RowShape? {
    val bandHeight = row.machines.maxOf { it.machineBody().size.height }
    val bySide = belts.groupBy { it.side }
    val north = bySide[NORTH].orEmpty()
    val south = bySide[SOUTH].orEmpty()
    if (north.size > MAX_BELTS_PER_SIDE || south.size > MAX_BELTS_PER_SIDE) return null
    val needs = row.machines.indices.map { neededMaterials(row, it, row.internalInputs) }
    if (!anyBeltCarries(needs, belts)) return null
    val neededBelts =
        row.machines.indices.map { index ->
            belts.indices.filter { belt -> belts[belt].group.materials.any { it in needs[index] } }
        }

    for (northSlots in slotOrders(north.size, nearOnly)) {
        for (southSlots in slotOrders(south.size, nearOnly)) {
            val slots = slotsInInputOrder(belts, northSlots, southSlots)
            val domains = offsetDomains(row, bandHeight, neededBelts, belts, slots)
            if (domains.any { it.isEmpty() }) continue
            val search = ShapeSearch(row, domains, logistics, requireLinkRoom)
            val result = search.run() ?: continue
            return RowShape(result.offsets, slots, result.linkRooms)
        }
    }
    return null
}

/**
 * The solid materials [row]'s machine [index] has to take from a belt: every solid ingredient no
 * link inserts directly, plus every solid result the row exports. A linked ingredient is fed from
 * the neighbour, and a linked product leaves the row machine to machine, so neither needs a lane.
 * [internalInputs] is [PlannedRow.internalInputs], passed in because the walk is per machine.
 */
private fun neededMaterials(
    row: PlannedRow,
    index: Int,
    internalInputs: Set<Pair<Int, Material>>,
): Set<Material> {
    val production = row.machines[index]
    val inputs =
        production.recipe.ingredients.keys.filter {
            !it.isFluid && (index to it) !in internalInputs
        }
    val outputs =
        production.recipe.result.keys.filter { !it.isFluid && row.exports(production, it) }
    return (inputs + outputs).toSet()
}

/**
 * Whether every material the row needs is carried by one of [belts]. A plan that needs a solid the
 * belt packing never gave a row is inconsistent, not merely too tall: no shape can fix it, so the
 * solver rejects the row instead of searching for the impossible belt.
 */
private fun anyBeltCarries(needs: List<Set<Material>>, belts: List<SolverBelt>): Boolean {
    val carried = belts.flatMapTo(mutableSetOf()) { it.group.materials }
    return needs.all { need -> need.all { it in carried } }
}

/**
 * The lane pairs one side may hand its belts, most even first: the near row for a single belt, and
 * for two belts the near one before the far one, so the near belt of a uniform row stays the first
 * the packing listed. A side never gives two belts the same row. A row that needs at most two belts
 * sets [nearOnly], so its one belt per side cannot fall back to the far row.
 */
private fun slotOrders(count: Int, nearOnly: Boolean): List<List<BeltSlot>> =
    when (count) {
        0 -> listOf(emptyList())
        1 -> if (nearOnly) listOf(listOf(BeltSlot.NEAR)) else FAR_OR_NEAR
        2 -> listOf(listOf(BeltSlot.NEAR, BeltSlot.FAR), listOf(BeltSlot.FAR, BeltSlot.NEAR))
        else -> emptyList()
    }

/** The single-belt slot orders, near first. */
private val FAR_OR_NEAR = listOf(listOf(BeltSlot.NEAR), listOf(BeltSlot.FAR))

/** The slot of every solver belt, keeping the [belts] order but reading each side's own rows. */
private fun slotsInInputOrder(
    belts: List<SolverBelt>,
    northSlots: List<BeltSlot>,
    southSlots: List<BeltSlot>,
): List<BeltSlot> {
    var north = 0
    var south = 0
    return belts.map { belt ->
        when (belt.side) {
            NORTH -> northSlots[north++]
            SOUTH -> southSlots[south++]
        }
    }
}

/**
 * The offsets every machine may take for [slots]: it must fit the band and reach the row of each
 * belt it needs. A machine no belt feeds may sit anywhere; a machine that needs no lane at all
 * keeps every offset, so a fluid-only machine can be nudged by a neighbour's link.
 */
private fun offsetDomains(
    row: PlannedRow,
    bandHeight: Int,
    neededBelts: List<List<Int>>,
    belts: List<SolverBelt>,
    slots: List<BeltSlot>,
): List<List<Int>> {
    val band = RowBand(0, bandHeight - 1)
    return row.machines.mapIndexed { index, production ->
        val height = production.machineBody().size.height
        (0..bandHeight - height).filter { offset ->
            neededBelts[index].all { belt ->
                reachSlot(offset, height, band, belts[belt].side, slots[belt]) != null
            }
        }
    }
}

/** A candidate shape while the search grows it, left to right. */
private class ShapeSearch(
    row: PlannedRow,
    private val domains: List<List<Int>>,
    private val logistics: LogisticsCalculator,
    /** Whether a link without room for its inserters rejects the shape. */
    private val requireLinkRoom: Boolean,
) {

    private val offsets = IntArray(row.machines.size)

    /**
     * The machines at band top: only their facing and footprint matter to a link, and both come
     * from the production. The alternating slot follows `RowPlanner`, so a plant's side port table
     * is the one the placement would use.
     */
    private val machines =
        row.machines.mapIndexed { index, production ->
            PlacedMachine(production, left = 0, top = 0, alternate = index % 2 == 1)
        }

    private val linksByGap = row.links.withIndex().groupBy { it.value.gap }

    private val rooms = IntArray(row.links.size)

    /** The offsets and link rooms of the first complete shape, or null when none fits. */
    fun run(): SearchResult? =
        if (place(0)) {
            SearchResult(offsets.toList(), rooms.toList())
        } else null

    private fun place(index: Int): Boolean {
        if (index == offsets.size) return true
        for (offset in domains[index]) {
            offsets[index] = offset
            if (index > 0 && !linksFit(index - 1)) continue
            if (place(index + 1)) return true
        }
        return false
    }

    /**
     * Whether every link after [gap] keeps the inserters its flow needs, and the room each got. The
     * links of one gap share its free rows, so their needs add up instead of each claiming the
     * whole room; the placer then gives each link its own slice. A stage that fits the lanes alone
     * reads the rooms but lets the shape through.
     */
    private fun linksFit(gap: Int): Boolean {
        val links = linksByGap[gap].orEmpty()
        if (links.isEmpty()) return true
        val room = freeLinkRows(gap)
        for (link in links) rooms[link.index] = room
        return room >= links.sumOf { insertersFor(it.value) } || !requireLinkRoom
    }

    private fun insertersFor(link: PlannedLink) =
        maxOf(1, epsilonCeil(logistics.directInserterCount(link.flow)))

    /**
     * The rows both bodies of [gap] cover, minus the fluid port rows either machine keeps free on
     * the edge facing the gap. Those are the rows the interface inserters can use.
     */
    private fun freeLinkRows(gap: Int): Int {
        val left = machines[gap]
        val right = machines[gap + 1]
        val leftTop = offsets[gap]
        val rightTop = offsets[gap + 1]
        val top = maxOf(leftTop, rightTop)
        val bottom = minOf(leftTop + left.size.height - 1, rightTop + right.size.height - 1)
        if (top > bottom) return 0
        val blocked =
            facingPortRows(left, leftTop, east = true) +
                facingPortRows(right, rightTop, east = false)
        return (top..bottom).count { it !in blocked }
    }
}

/** One accepted shape while it is still in band coordinates. */
private data class SearchResult(val offsets: List<Int>, val linkRooms: List<Int>)

/**
 * The rows [machine] keeps free for a fluid port on the edge a link faces: its east edge when
 * [east], its west edge otherwise. [top] is the row the machine starts on, so a caller may probe an
 * offset before the machine itself is placed.
 *
 * The rule mirrors `BandInterfacePlacer.portRows`, read from [prototypeFluidPorts] with the
 * machine's own footprint: a port is the tile just outside the box, so its `x` names the edge. A
 * recipe that uses no fluid reserves nothing for a port it does not have.
 */
internal fun facingPortRows(machine: PlacedMachine, top: Int, east: Boolean): Set<Int> {
    val production = machine.production
    if (!production.usesFluid()) return emptySet()
    val edge = if (east) machine.size.width else -1
    return production
        .machineBody()
        .fluidPorts(machine.direction, machine.mirror)
        .filter { it.tile.x == edge }
        .mapTo(mutableSetOf()) { top + it.tile.y }
}
