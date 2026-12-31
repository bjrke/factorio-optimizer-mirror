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
     * [tunnelBeltUnderPole]). An area with neither stays uncovered for the final power validation
     * to report.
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
     * inserters: its belts above and its machines below leave a medium pole no free tile at all,
     * and a burner furnace's fuel belt fills the inserter row the same way for a small pole. The
     * belt is rewritten as a side effect; the returned tile is the one the caller must pole.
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

        val comparator =
            compareBy<Coordinate>({ chebyshevDistanceTo(it, area) }, { it.y }, { it.x })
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

    /** The free on-board tile near [tile] that powers the most not-yet-[covered] machines. */
    private fun bestPoleSpot(
        tile: Area,
        covered: Set<Coordinate>,
        poles: MutableSet<Coordinate>,
    ): Coordinate? {
        val tilesWhichWouldCover =
            tile.grow(supplyRadius).filter {
                it in placer.bounds && placer.isFree(it) && it.x >= westBound
            }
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

    /**
     * Adds poles until every pole can reach another, so the whole set is one wire network. The
     * larger cluster is the search's start and the nearest other cluster its target, so every
     * bridge grows the network that already covers the most ground; see [PoleBridge.path].
     */
    private fun connectPoles(poles: MutableSet<Coordinate>) {
        val bridge = PoleBridge(placer, westBound, inserterEnds, wireReach)
        while (true) {
            val components =
                connectedComponents(poles) { center ->
                    poles.filter { it.distanceSq(center) <= wireReachSq }
                }
            if (components.size < 2) return
            val start = components.maxBy { it.size }
            val target =
                components
                    .filter { it !== start }
                    .minBy { other ->
                        start.minOf { from -> other.minOf { to -> from.distanceSq(to) } }
                    }
            val path = bridge.path(start, target) ?: return
            for (spot in path) {
                poles += spot
                placer.placePole(spot, pole)
            }
        }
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

private fun chebyshevDistanceTo(tile: Coordinate, area: Area): Int =
    maxOf(
        area.x - tile.x,
        tile.x - area.endX + 1,
        area.y - tile.y,
        tile.y - area.endY + 1,
        0,
    )
