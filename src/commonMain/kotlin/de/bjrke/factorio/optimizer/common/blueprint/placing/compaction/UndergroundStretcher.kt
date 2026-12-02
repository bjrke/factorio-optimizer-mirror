package de.bjrke.factorio.optimizer.common.blueprint.placing.compaction

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.isSingleMaterial
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.hasTunnel
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeTunnel
import de.bjrke.factorio.optimizer.common.blueprint.layout.rangeOf
import de.bjrke.factorio.optimizer.common.blueprint.layout.undergroundOutputOf
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io.INPUT
import de.bjrke.factorio.optimizer.common.core.model.east
import de.bjrke.factorio.optimizer.common.core.model.manhattanDist

/**
 * Grows underground runs along their own straight surface run, up to the tier's reach. It runs
 * after all feeding and before electricity, so it may rewrite belts and pipes; a run only grows by
 * swallowing the plain belts/pipes of its own material that already continue it.
 */
internal class UndergroundStretcher(private val placer: LayoutPlacer) {

    fun stretchAll() {
        val protected = portTiles() + inserterTiles()
        for (input in
            placer.placed.filterIsInstance<UndergroundEntity>().filter { it.io == INPUT }) {
            // the import connector is a fixed marker or chest, not a route to stretch
            if (isConnectorTunnel(input)) continue
            stretchRun(input, protected)
        }
    }

    /**
     * The tiles an inserter takes from or drops onto, so a run never swallows the belt under one. A
     * short inserter reaches one tile either side, a long inserter two.
     */
    private fun inserterTiles() = buildSet {
        for (inserter in placer.placed.filterIsInstance<InserterEntity>()) {
            val reach = if (inserter.long) 2 else 1
            for (distance in 1..reach) {
                add(inserter.area.topLeft + inserter.direction.step * distance)
                add(inserter.area.topLeft - inserter.direction.step * distance)
            }
        }
    }

    /**
     * The plain pipes that touch a machine: every routed machine port. Derived from the settled
     * board, so a compaction shift cannot leave the set naming tiles that no longer hold a port; a
     * lane port is a pipe-to-ground, which [RunGrowth] never swallows anyway.
     */
    private fun portTiles() = buildSet {
        for (machine in placer.placed.filterIsInstance<MachineEntity>()) {
            for (neighbor in machine.area.neighbors()) {
                if (placer.entityAt(neighbor) is PipeEntity) add(neighbor)
            }
        }
    }

    /**
     * Whether [input] is the buried run of a fixed belt connector: its first tile after the input
     * is the connector's label or inserter, not a plain belt the run could swallow.
     */
    private fun isConnectorTunnel(input: UndergroundEntity): Boolean {
        val after = placer.entityAt(input.area.topLeft.east())
        return after is MarkerEntity || after is InserterEntity
    }

    private fun stretchRun(input: UndergroundEntity, protected: Set<Coordinate>) {
        if (input !in placer.placed) return
        val output = placer.undergroundOutputOf(input) ?: return
        RunGrowth(
                placer,
                input,
                output.area.topLeft,
                protected,
            )
            .stretch()
    }
}

/**
 * One underground run to grow. Grows both ends at most its reach, spreading the extra tiles evenly;
 * when one end runs out the other takes the remainder, so the run grows toward the end that still
 * has plain material to swallow (fewer free tiles). The end entities are re-placed and the
 * swallowed tiles become part of the run.
 */
private class RunGrowth(
    private val placer: LayoutPlacer,
    input: UndergroundEntity,
    private val outputTile: Coordinate,
    /** Tiles the run must leave on the surface: machine ports and inserter pickup/drop tiles. */
    private val protected: Set<Coordinate>,
) {

    private val inputTile = input.area.topLeft
    private val direction = input.direction
    private val material = input.material
    private val load = (input as? UndergroundBeltEntity)?.load
    private val step = direction.step
    private val backward = step * -1
    private val budget = placer.rangeOf(material) - inputTile.manhattanDist(outputTile)
    private val fluid = material.isFluid

    fun stretch() {
        if (budget <= 0) return
        val (back, forward) = share(budget, length(inputTile, backward), length(outputTile, step))
        if (back == 0 && forward == 0) return

        for (i in 1..back) placer.removeAt(inputTile + backward * i)
        for (i in 1..forward) placer.removeAt(outputTile + step * i)
        placer.removeAt(inputTile)
        placer.removeAt(outputTile)
        val newInput = inputTile + backward * back
        val newOutput = outputTile + step * forward

        placer.placeTunnel(material, newInput, newOutput, direction, load)
    }

    /**
     * How far the end at [start] can grow in [step], at most [budget] tiles: every swallowed tile
     * must be [swallowable], a same-material belt or splitter must still face into the run beyond
     * it (never another underground end of a belt), and the tile that becomes part of the run must
     * not already carry a tunnel of the same kind on the same axis.
     */
    private fun length(start: Coordinate, step: Coordinate): Int {
        // an end an inserter or machine port already takes from stays put: moving it would leave
        // that end on an empty tunnel span, and the inserter would lose its source
        if (start in protected) return 0
        var count = 0
        while (count < budget && growsOne(start, step, count)) count++
        return count
    }

    /** Whether the run may swallow the tile [count] steps past [start]. */
    private fun growsOne(start: Coordinate, step: Coordinate, count: Int): Boolean {
        val next = start + step * (count + 1)
        val beyond = placer.entityAt(next + step) ?: return false
        if (!swallowable(next)) return false
        // a belt exit/entrance joins a surface belt, not the next run's underground end
        if (!fluid && beyond is UndergroundBeltEntity) return false
        // the new end must still join a conveyor of its own material: the feed behind a moved
        // entrance and the lane in front of a moved exit both face into the run
        if (!fluid && !continues(beyond, entrance = step == backward)) return false
        return !placer.hasTunnel(start + step * count, step, fluid)
    }

    /**
     * Whether the conveyor past [tile] carries the run's material and faces into it. A splitter may
     * receive the run's exit, but it must not feed a moved entrance: the splitter's output would
     * then feed one side of a tunnel end directly.
     */
    private fun continues(tile: LayoutEntity, entrance: Boolean): Boolean =
        when (tile) {
            is BeltEntity ->
                tile.isSingleMaterial(material) && tile.load.isFull && tile.direction == direction
            // a splitter may receive the run's exit, but its output may not feed an entrance:
            // that would feed one side of a tunnel end directly
            is SplitterEntity ->
                !entrance && tile.isSingleMaterial(material) && tile.direction == direction
            else -> false
        }

    private fun swallowable(tile: Coordinate) =
        when (val entity = placer.entityAt(tile)) {
            is BeltEntity ->
                !fluid &&
                    tile !in protected &&
                    // a mixed or half belt would lose its lanes; only a plain full belt continues
                    entity.isSingleMaterial(material) &&
                    entity.load.isFull &&
                    entity.direction == direction
            // a pipe is only swallowable when it is a straight pass-through of the same fluid;
            // a machine port or a corner must stay a surface tile, or the run would end on it
            is PipeEntity ->
                fluid && entity.material == material && tile !in protected && isStraight(tile)
            else -> false
        }

    /** A straight pipe has no plumbing neighbor across the run's axis (a turn has one). */
    private fun isStraight(tile: Coordinate): Boolean {
        val across =
            if (step.x != 0) listOf(Coordinate.north, Coordinate.south)
            else listOf(Coordinate.east, Coordinate.west)
        return across.none { placer.entityAt(tile + it) is Plumbing }
    }

    /**
     * Splits [budget] extra tiles as evenly as possible, the remainder to the end with more room.
     */
    private fun share(budget: Int, maxBack: Int, maxForward: Int): Pair<Int, Int> {
        var back = minOf(maxBack, budget / 2)
        val forward = minOf(maxForward, budget - back)
        val left = budget - back - forward
        if (left > 0) back = minOf(maxBack, back + left)
        return back to forward
    }
}
