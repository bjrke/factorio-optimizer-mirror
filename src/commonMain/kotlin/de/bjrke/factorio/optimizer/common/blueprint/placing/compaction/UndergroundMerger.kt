package de.bjrke.factorio.optimizer.common.blueprint.placing.compaction

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltLikeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.isReserved
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placePipe
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeTunnel
import de.bjrke.factorio.optimizer.common.blueprint.layout.rangeOf
import de.bjrke.factorio.optimizer.common.blueprint.layout.rebuildTunnels
import de.bjrke.factorio.optimizer.common.blueprint.layout.touchesForeign
import de.bjrke.factorio.optimizer.common.blueprint.layout.undergroundOutputOf
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.east
import de.bjrke.factorio.optimizer.common.core.model.manhattanDist
import kotlin.math.abs

/** Whether [input] belongs to a fixed connector: the tile after it holds the marker or inserter. */
internal fun LayoutPlacer.isConnectorTunnel(input: UndergroundEntity): Boolean {
    val after = entityAt(input.area.topLeft.east())
    return after is MarkerEntity || after is InserterEntity
}

/**
 * Re-lays the tunneled span of one straight lane as the fewest underground runs that still cross
 * every foreign tile, and surfaces the rest. A lane is every run of the same material and direction
 * connected through plain belts or pipes, so a chain with a single belt between two runs merges
 * too.
 *
 * The whole chain is laid out in one decision, not run by run: the stretcher that follows can only
 * grow a run, and every run placed here is already at its reach, so growing and merging cannot undo
 * each other. The outer free tiles are surfaced; only a tile another entity stands on has to stay
 * buried. A chain is left exactly as it was when a protected tile would be buried, a surfaced tile
 * is reserved or occupied, or `validateLayout` rejects the result.
 */
internal class UndergroundMerger(private val placer: LayoutPlacer) {

    fun mergeChains(protected: Set<Coordinate>) {
        while (mergeOne(protected)) {
            // the placed runs changed, so the next chain is searched on the new board
        }
    }

    private fun mergeOne(protected: Set<Coordinate>): Boolean {
        for (chain in chains()) {
            if (mergeChain(chain, protected)) return true
        }
        return false
    }

    /** Every maximal chain of runs joined through lane tiles, each starting at its first run. */
    private fun chains(): List<List<Run>> {
        val runs =
            placer.placed
                .filterIsInstance<UndergroundEntity>()
                .filter { it.io == Io.INPUT }
                .filterNot { placer.isConnectorTunnel(it) }
                .mapNotNull { input -> placer.undergroundOutputOf(input)?.let { Run(input, it) } }
        val byInput = runs.associateBy { it.input.area.topLeft }
        return runs.filterNot(::hasPredecessor).map { chainFrom(it, byInput) }
    }

    private fun chainFrom(first: Run, byInput: Map<Coordinate, Run>): List<Run> {
        val chain = mutableListOf(first)
        var current = first
        while (true) {
            current = nextRun(current, byInput) ?: return chain
            chain += current
        }
    }

    /**
     * Whether a run of the same lane precedes [run] through plain lane tiles. Only the first run of
     * a chain is laid out, so a chain that starts in the middle cannot shadow the longer one.
     */
    private fun hasPredecessor(run: Run): Boolean {
        val lane = laneOf(run.input)
        var tile = run.input.area.topLeft - lane.step
        while (true) {
            val entity = placer.entityAt(tile)
            if (entity is UndergroundEntity) {
                return entity.io == Io.OUTPUT && lane.isRun(entity)
            }
            if (!lane.isPlain(entity, tile, placer)) return false
            tile -= lane.step
        }
    }

    /** The next run after [current] along the same lane, across at most plain lane tiles. */
    private fun nextRun(current: Run, byInput: Map<Coordinate, Run>): Run? {
        val lane = laneOf(current.input)
        var tile = current.output.area.topLeft + lane.step
        while (true) {
            val entity = placer.entityAt(tile)
            if (entity is UndergroundEntity) {
                return if (lane.isInput(entity)) byInput[tile] else null
            }
            if (!lane.isPlain(entity, tile, placer)) return null
            tile += lane.step
        }
    }

    private fun mergeChain(chain: List<Run>, protected: Set<Coordinate>): Boolean {
        if (chain.size < 2) return false
        if (chain.any { placer.isConnectorTunnel(it.input) }) return false
        val lane = laneOf(chain.first().input)
        val start = chain.first().input.area.topLeft
        val end = chain.last().output.area.topLeft
        val distance = start.manhattanDist(end)
        if (distance < 2) return false
        if (end != start + lane.step * distance) return false
        val tiles = List(distance + 1) { start + lane.step * it }
        val plan = ChainPlanner(placer, lane, tiles, protected).plan() ?: return false
        if (plan.runs.size >= chain.size) return false
        return ChainWriter(placer, lane, tiles, plan).write()
    }

    private fun laneOf(input: UndergroundEntity) =
        Lane(input.material, input.direction, (input as? BeltLikeEntity)?.load)
}

/**
 * Chooses the runs of one chain: every foreign tile strictly inside a run, every protected tile
 * outside, and as few runs as the reach allows. Returns null when no such layout exists.
 */
private class ChainPlanner(
    private val placer: LayoutPlacer,
    private val lane: Lane,
    private val tiles: List<Coordinate>,
    private val protected: Set<Coordinate>,
) {

    private val distance = tiles.lastIndex
    private val reach = placer.rangeOf(lane.material)

    fun plan(): LanePlan? =
        classify()?.let { classified ->
            planRuns(classified)?.let { runs -> LanePlan(runs, classified) }
        }

    /** Splits the chain's tiles into foreign tiles that must stay buried and protected ones. */
    private fun classify(): Classified? {
        val blocked = BooleanArray(tiles.size)
        val protectedAt = BooleanArray(tiles.size)
        for (i in tiles.indices) {
            val tile = tiles[i]
            protectedAt[i] = tile in protected
            val entity = placer.entityAt(tile)
            blocked[i] = entity != null && !lane.isLane(entity, tile, placer)
            // a protected tile an old end occupies cannot stay fed once the runs are re-laid
            val impossible = protectedAt[i] && (blocked[i] || entity is UndergroundEntity)
            if (impossible) return null
        }
        // the interface tiles of the chain are lane entities; a foreign entity there has no room
        return if (blocked.first() || blocked.last()) null else Classified(blocked, protectedAt)
    }

    private fun planRuns(classified: Classified): List<IntRange>? {
        val mandatory = classified.blocked.indices.filter { classified.blocked[it] }
        return when {
            distance <= reach -> listOf(0..distance).takeIf { fitsWindow(0, distance, classified) }
            mandatory.isEmpty() -> centredRun(classified)
            else -> coverMandatory(mandatory, classified)
        }
    }

    private fun centredRun(classified: Classified): List<IntRange>? {
        val ideal = (distance - reach) / 2
        val start =
            (0..distance - reach)
                .sortedBy { abs(it - ideal) }
                .firstOrNull { fitsWindow(it, it + reach, classified) } ?: return null
        return listOf(start..start + reach)
    }

    private fun coverMandatory(mandatory: List<Int>, classified: Classified): List<IntRange>? {
        val runs = mutableListOf<IntRange>()
        var index = 0
        var failed = false
        while (index < mandatory.size && !failed) {
            val first = mandatory[index]
            var last = index
            while (last + 1 < mandatory.size && mandatory[last + 1] - first <= reach - 2) last++
            val run = clusterWindow(first, mandatory[last], classified)
            if (run == null || (runs.isNotEmpty() && run.first <= runs.last().last)) {
                failed = true
            } else {
                runs += run
                index = last + 1
            }
        }
        val uncovered = mandatory.any { tile -> runs.none { tile > it.first && tile < it.last } }
        return if (failed || uncovered) null else runs
    }

    /**
     * The run covering one cluster of foreign tiles, centred on it. The run ends have to be
     * placeable, so a cluster close to the chain's start or end moves the run inwards.
     */
    private fun clusterWindow(first: Int, last: Int, classified: Classified): IntRange? {
        val minStart = maxOf(0, last + 1 - reach)
        val maxStart = minOf(first - 1, distance - reach)
        val ideal = first - (reach - (last - first)) / 2
        return if (minStart > maxStart) {
            null
        } else {
            (minStart..maxStart)
                .sortedBy { abs(it - ideal) }
                .firstOrNull { fitsWindow(it, it + reach, classified) }
                ?.let { it..it + reach }
        }
    }

    private fun fitsWindow(start: Int, end: Int, classified: Classified): Boolean =
        start >= 0 &&
            end < tiles.size &&
            (start..end).all { i -> fitsTile(i, start, end, classified) }

    /** A run tile may not be protected; its two ends may not be foreign or reserved. */
    private fun fitsTile(i: Int, start: Int, end: Int, classified: Classified): Boolean {
        if (classified.protectedAt[i]) return false
        val endpoint = i == start || i == end
        return !endpoint || placeable(placer, tiles[i], classified.blocked[i])
    }
}

/**
 * Writes one chosen chain back: surface belt/pipe on every free tile, the chosen runs underground.
 * The old board is restored when a surface tile is unusable or `validateLayout` rejects the result.
 */
private class ChainWriter(
    private val placer: LayoutPlacer,
    private val lane: Lane,
    private val tiles: List<Coordinate>,
    private val plan: LanePlan,
) {

    private val covered = covered(tiles.size, plan.runs)

    fun write(): Boolean {
        if (!targetsAreFree()) return false
        val saved = placer.placed.toList()
        removeLane()
        placeReplacement()
        val valid = validateLayout(placer.placed).isEmpty()
        if (!valid) placer.replaceAll(saved)
        return valid
    }

    /**
     * Every surface tile and every run end must be free after the lane is removed, and a tile that
     * is already empty may not be reserved for a feed. A protected tile keeps its belt/pipe, so it
     * is exempt; a fluid tile may not touch a foreign pipe.
     */
    private fun targetsAreFree(): Boolean {
        val endpoints = BooleanArray(tiles.size)
        for (run in plan.runs) {
            endpoints[run.first] = true
            endpoints[run.last] = true
        }
        return tiles.indices.all { i -> freeAt(i, endpoints) }
    }

    private fun freeAt(i: Int, endpoints: BooleanArray): Boolean {
        val tile = tiles[i]
        val entity = placer.entityAt(tile)
        val surface = !covered[i]
        val checked = surface || endpoints[i]
        return when {
            plan.protectedAt[i] -> entity != null
            surface && plan.blocked[i] -> false
            else -> {
                val reserved = checked && entity == null && placer.isReserved(tile)
                val foreign = lane.fluid && checked && placer.touchesForeign(tile, lane.material)
                !reserved && !foreign
            }
        }
    }

    private fun removeLane() {
        for (i in tiles.indices) {
            if (plan.protectedAt[i]) continue
            val entity = placer.entityAt(tiles[i])
            if (entity != null && lane.isLane(entity, tiles[i], placer)) placer.removeAt(tiles[i])
        }
    }

    private fun placeReplacement() {
        val load = lane.load
        for (i in tiles.indices) {
            // a protected belt/pipe stays where it is; it already carries the lane
            if (covered[i] || plan.protectedAt[i]) continue
            if (lane.fluid) placer.placePipe(tiles[i], lane.material)
            else placer.placeBelt(tiles[i], requireNotNull(load), lane.direction)
        }
        for (run in plan.runs) {
            placer.placeTunnel(
                lane.material,
                tiles[run.first],
                tiles[run.last],
                lane.direction,
                load,
            )
        }
        placer.rebuildTunnels()
    }
}

private data class Run(val input: UndergroundEntity, val output: UndergroundEntity)

private data class Classified(val blocked: BooleanArray, val protectedAt: BooleanArray)

private data class LanePlan(val runs: List<IntRange>, val classified: Classified) {

    val blocked: BooleanArray
        get() = classified.blocked

    val protectedAt: BooleanArray
        get() = classified.protectedAt
}

/** One straight lane: its material, travel direction and the belt lanes a solid run keeps. */
private data class Lane(val material: Material, val direction: Direction, val load: LaneLoad?) {
    val step = direction.step
    val fluid = material.isFluid

    fun isRun(entity: UndergroundEntity) =
        entity.material == material && entity.direction == direction

    fun isInput(entity: UndergroundEntity) =
        entity.io == Io.INPUT &&
            isRun(entity) &&
            (fluid || (entity as? BeltLikeEntity)?.load == load)

    /** A plain lane tile: a belt of the lane's load, or a straight pipe of its fluid. */
    fun isPlain(entity: LayoutEntity?, tile: Coordinate, placer: LayoutPlacer) =
        if (fluid) {
            entity is PipeEntity &&
                entity.material == material &&
                placer.isStraightPipe(tile, direction)
        } else {
            entity is BeltEntity &&
                entity.material == material &&
                entity.direction == direction &&
                entity.load == load
        }

    fun isLane(entity: LayoutEntity?, tile: Coordinate, placer: LayoutPlacer) =
        when (entity) {
            is UndergroundEntity -> isRun(entity)
            else -> isPlain(entity, tile, placer)
        }
}

/** A run end is placeable when it is free after the lane is removed and not reserved. */
private fun placeable(placer: LayoutPlacer, tile: Coordinate, blocked: Boolean) =
    !blocked && (placer.entityAt(tile) != null || !placer.isReserved(tile))

private fun covered(size: Int, runs: List<IntRange>) =
    BooleanArray(size).also { flags ->
        for (run in runs) for (i in run) flags[i] = true
    }

/** A straight pipe along [direction]: no plumbing branch across the lane's axis. */
private fun LayoutPlacer.isStraightPipe(tile: Coordinate, direction: Direction): Boolean {
    val across =
        if (direction.step.x != 0) listOf(Coordinate.north, Coordinate.south)
        else listOf(Coordinate.east, Coordinate.west)
    return across.none { entityAt(tile + it) is Plumbing }
}
