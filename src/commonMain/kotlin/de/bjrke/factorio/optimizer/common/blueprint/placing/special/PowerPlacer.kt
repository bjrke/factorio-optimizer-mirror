package de.bjrke.factorio.optimizer.common.blueprint.placing.special

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.isFree
import de.bjrke.factorio.optimizer.common.blueprint.layout.placePole
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeTunnel
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.distanceSq
import de.bjrke.factorio.optimizer.common.game.prototype.PoleStats
import de.bjrke.factorio.optimizer.common.util.connectedComponents
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.sqrt

/** Bound on the pole-connection rounds, so a gap that cannot be bridged terminates. */
private const val MAX_POLE_CONNECT_ATTEMPTS = 40

/**
 * Covers every powered entity with the configured [pole] and wires the poles into one network.
 * Poles stay east of [westBound], which keeps them out of the import extension; a tile that no free
 * spot can reach borrows a belt tile instead, tunnelling the belt under the pole. [PowerPole.NONE]
 * places nothing because a space platform powers its machines without poles. [stats] are the
 * prototype's supply area and wire reach and are ignored for [PowerPole.NONE].
 */
internal class PowerPlacer(
    private val placer: LayoutPlacer,
    private val westBound: Int,
    private val pole: PowerPole,
    private val stats: PoleStats?,
) {

    private val supplyRadius = stats?.supplyRadius ?: 0
    private val wireReach = stats?.wireReach ?: 0.0
    private val wireReachSq = wireReach * wireReach

    /**
     * Places the poles and, unless [wire] is false, wires them. A caller that still moves entities
     * afterwards passes false and calls [wirePoles] against the final list, because the entity list
     * position is the blueprint's `entity_number`.
     */
    fun place(wire: Boolean = true) {
        if (pole == PowerPole.NONE) return
        requireNotNull(stats) { "${pole.identifier} has no electric-pole prototype" }
        placePoles()
        if (wire) wirePoles()
    }

    /**
     * Covers every machine, inserter and loader with a pole and wires the poles together. A tile
     * with no free spot in reach borrows a belt tile instead: the belt tunnels under the pole (see
     * [tunnelBeltUnderPole]).
     */
    private fun placePoles() {
        val machineAreas =
            placer.placed
                .filter { it.isPowered }
                .map { it.area }
                .sortedWith(compareBy({ it.y }, { it.x }))
        if (machineAreas.isEmpty()) return

        val covered = mutableSetOf<Coordinate>()
        val poles = mutableSetOf<Coordinate>()
        for (area in machineAreas) {
            if (!area.any(covered::contains)) {
                val spot =
                    bestPoleSpot(area, covered, poles)
                        ?: tunnelBeltUnderPole(area, covered, poles)
                        ?: continue
                poles += spot
                placer.placePole(spot, pole)
                covered.addAll(spot.area().grow(supplyRadius))
            }
        }
        connectPoles(poles)
    }

    /**
     * The pole tile a belt gives up when no free tile is in reach: the pole takes the belt tile and
     * the two tiles beside it become the ends of a one-tile tunnel, so the lane keeps its load and
     * the pole costs no tile. This is the power fix for a machine edge packed end to end with
     * inserters: its belts above and its machines below leave a medium pole no free tile at all.
     * The belt is rewritten as a side effect; the returned tile is the one the caller must pole.
     *
     * The pole tile may not be an inserter end, or that inserter would lose the belt or machine it
     * reaches. A tunnel end is fine: it stays a transport tile and still feeds the inserter. Among
     * the belts that can tunnel, the one that powers the most still-uncovered entities wins; ties
     * go to the tile nearest the uncovered entity, then to the smaller y and x, so the pole lands
     * in the row that needs it rather than in a neighbouring row's belt.
     */
    private fun tunnelBeltUnderPole(
        area: Area,
        covered: Set<Coordinate>,
        poles: MutableSet<Coordinate>,
    ): Coordinate? {
        val tiles =
            area
                .grow(supplyRadius)
                .filter { it.x >= westBound }
                .mapNotNull { tile -> beltToBury(tile)?.let { tile to it } }
        if (tiles.isEmpty()) return null

        val comparator = compareBy<Coordinate>({ tileDistance(it, area) }, { it.y }, { it.x })
        val (spot, belt) =
            tiles
                .filter { (pos) -> poles.any { pos.distanceSq(it) <= wireReachSq } }
                .ifEmpty { tiles }
                .sortedWith(compareBy(comparator) { (tile) -> tile })
                .maxByOrNull { (it) -> coverageScore(it, covered) } ?: return null

        val step = belt.direction.step
        val from = spot - step
        val to = spot + step

        placer.removeAt(from)
        placer.removeAt(spot)
        placer.removeAt(to)

        placer.placeTunnel(belt.material, from, to, belt.direction, belt.load)
        return spot
    }

    /**
     * The plain belt at [tile] if it can tunnel under a pole there: the tile is not an inserter end
     * and the two tiles on each side run straight along the belt's direction with the same load, so
     * both a one-tile run and the belts feeding and leaving it stay valid.
     */
    private fun beltToBury(tile: Coordinate): BeltEntity? {
        if (tile in inserterEnds) return null
        val belt = placer.entityAt(tile) as? BeltEntity ?: return null
        val step = belt.direction.step

        val b1 = tile - step
        val b2 = b1 - step

        val f1 = tile + step
        val f2 = f1 + step

        for (coordinate in arrayOf(b1, b2, f1, f2)) {
            val entityAt = placer.entityAt(coordinate)
            val didntFit =
                entityAt !is BeltEntity ||
                    entityAt.direction != belt.direction ||
                    entityAt.load != belt.load
            if (didntFit) return null
        }
        return belt
    }

    /**
     * Every tile an inserter picks from or drops onto. A pole may not take one: the inserter would
     * find a pole instead of the belt or machine it reaches.
     */
    private val inserterEnds: Set<Coordinate> by lazy {
        placer.placed.filterIsInstance<InserterEntity>().flatMapTo(mutableSetOf()) { inserter ->
            val reach = if (inserter.long) 2 else 1
            listOf(
                inserter.area.topLeft + inserter.direction.step * reach,
                inserter.area.topLeft - inserter.direction.step * reach,
            )
        }
    }

    /** The free tile near [tile] that powers the most not-yet-[covered] machines, if any. */
    private fun bestPoleSpot(
        tile: Area,
        covered: Set<Coordinate>,
        poles: MutableSet<Coordinate>,
    ): Coordinate? {
        val tilesWhichWouldCover =
            tile.grow(supplyRadius).filter { placer.isFree(it) && it.x >= westBound }
        val tilesInReachOfOtherPoles = tilesWhichWouldCover.filter { pos ->
            poles.any { pos.distanceSq(it) <= wireReachSq }
        }
        val possibleTiles = tilesInReachOfOtherPoles.ifEmpty { tilesWhichWouldCover }

        return possibleTiles.maxByOrNull { coverageScore(it, covered) }
    }

    /** How many entities a pole at [spot] powers, weighting a powered entity over plain ground. */
    private fun coverageScore(spot: Coordinate, covered: Set<Coordinate>) =
        spot.area().grow(supplyRadius).sumOf { other ->
            when {
                other in covered -> 0
                placer.entityAt(other)?.isPowered == true -> 2
                else -> 1
            }
        }

    /** Adds poles until every pole can reach another, so the whole set is one wire network. */
    private fun connectPoles(poles: MutableSet<Coordinate>) {
        val components =
            connectedComponents(poles) { center ->
                    poles.filter { it.distanceSq(center) <= wireReachSq }
                }
                .mapTo(mutableListOf()) { it.toMutableSet() }
        repeat(MAX_POLE_CONNECT_ATTEMPTS) {
            val bridge = closestBridge(components) ?: return
            if (!placeBridgeSteps(bridge, poles, components)) return
            components[bridge.fromIndex] += components[bridge.toIndex]
            components.removeAt(bridge.toIndex)
        }
    }

    /** The closest pair of poles in two different components, with the components' indices. */
    private fun closestBridge(components: List<Set<Coordinate>>): Bridge? {
        var best: Bridge? = null
        for (i in components.indices) {
            for (j in i + 1 until components.size) {
                val bridge = closestPair(components[i], components[j], i, j) ?: continue
                if (best == null || bridge.distanceSq < best.distanceSq) best = bridge
            }
        }
        return best
    }

    /**
     * Places the intermediate poles on the line between the bridge ends. Returns whether it placed
     * any, so a line with no free tile stops the connection rounds instead of looping.
     */
    private fun placeBridgeSteps(
        bridge: Bridge,
        poles: MutableSet<Coordinate>,
        components: List<MutableSet<Coordinate>>,
    ): Boolean {
        var added = false
        val steps =
            ceil(sqrt(bridge.distanceSq.toDouble()) / (wireReach - 1)).toInt().coerceAtLeast(1)
        for (step in 1 until steps) {
            val fraction = step.toDouble() / steps
            val x = round(bridge.from.x + (bridge.to.x - bridge.from.x) * fraction).toInt()
            val y = round(bridge.from.y + (bridge.to.y - bridge.from.y) * fraction).toInt()
            val spot = freeNear(Coordinate(x, y)) ?: continue
            poles += spot
            placer.placePole(spot, pole)
            components[bridge.fromIndex] += spot
            added = true
        }
        return added
    }

    /** The nearest free tile within one tile of ([c]), if any. */
    private fun freeNear(c: Coordinate): Coordinate? {
        for (radius in 0..1) {
            for (dx in -radius..radius) {
                for (dy in -radius..radius) {
                    val toTest = Coordinate(c.x + dx, c.y + dy)
                    if (placer.isFree(toTest) && toTest.x >= westBound) return toTest
                }
            }
        }
        return null
    }

    /**
     * Wires every pair of poles within reach. A blueprint does not rebuild pole wires on its own,
     * so they have to be part of it. It runs again after the final stretch because the underground
     * stretcher reorders the placed entities, which changes every pole's blueprint entity number.
     */
    fun wirePoles() {
        val poles = placer.placed.withIndex().filter { it.value is PoleEntity }
        // a previous wiring pass used the old list order; rebuild the lists from this one
        for ((index, entity) in poles) {
            val pole = entity as PoleEntity
            if (pole.neighbors.isNotEmpty())
                placer.replaceAt(index, pole.copy(neighbors = emptyList()))
        }
        for (i in poles.indices) {
            for (j in i + 1 until poles.size) {
                val a = poles[i]
                val b = poles[j]
                if (a.value.area.topLeft.distanceSq(b.value.area.topLeft) <= wireReachSq) {
                    val first = placer.placed[a.index] as PoleEntity
                    val second = placer.placed[b.index] as PoleEntity
                    placer.replaceAt(
                        a.index,
                        first.copy(neighbors = first.neighbors + (b.index + 1)),
                    )
                    placer.replaceAt(
                        b.index,
                        second.copy(neighbors = second.neighbors + (a.index + 1)),
                    )
                }
            }
        }
    }
}

/** The two poles a bridge joins. */
private data class Bridge(
    val from: Coordinate,
    val to: Coordinate,
    val fromIndex: Int,
    val toIndex: Int,
) {
    val distanceSq = from.distanceSq(to)
}

/** The Chebyshev distance from [tile] to the closest tile of [area], zero inside it. */
private fun tileDistance(tile: Coordinate, area: Area): Int =
    maxOf(
        area.x - tile.x,
        tile.x - area.endX + 1,
        area.y - tile.y,
        tile.y - area.endY + 1,
        0,
    )

/** The closest pair of poles in two different components, with the components' indices. */
private fun closestPair(
    left: Set<Coordinate>,
    right: Set<Coordinate>,
    leftIndex: Int,
    rightIndex: Int,
): Bridge? =
    left
        .flatMap { a ->
            right.map { b -> Bridge(a, b, leftIndex, rightIndex) }
        }
        .minByOrNull { it.distanceSq }
