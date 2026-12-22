package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.boundingBox
import de.bjrke.factorio.optimizer.common.core.model.neighbors
import de.bjrke.factorio.optimizer.common.core.model.west
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.factorio.optimizer.common.util.connectedComponents

/** How far a pipe-to-ground reaches; its buried partner may surface within this many tiles. */
private const val PIPE_REACH = 10

/**
 * Every fluid's pipe tiles must be reachable from a source, a producer or a drain. A pipe-to-ground
 * only joins on the side its surface pipe attaches on (plus its buried partner), so a run that
 * turned on an end would leave part of the fluid unreachable. A fluid may span more than one
 * network — a plan that feeds it to two distant rows lays a lane per row — but every network needs
 * its own external end.
 *
 * An unsourced network is reported once, with the box of the whole network so the preview marks the
 * fluid that would stall rather than a single pipe on it.
 */
internal fun validateFluidNetworks(entities: List<LayoutEntity>, errors: MutableList<LayoutIssue>) {
    val plumbing = entities.filterIsInstance<Plumbing>().associateBy { it.area.topLeft }
    if (plumbing.isEmpty()) return

    // only mutual, same-fluid links count: a pipe beside a pipe-to-ground's flank does not connect
    val adjacency =
        plumbing.keys.associateWith { tile ->
            val material = plumbing.getValue(tile).material
            pipeLinks(tile, plumbing)
                .filter { other ->
                    plumbing.getValue(other).material == material &&
                        pipeLinks(other, plumbing).contains(tile)
                }
                .toSet()
        }
    val components = connectedComponents(plumbing.keys) { adjacency.getValue(it) }
    val componentOf =
        components.withIndex().flatMap { (index, tiles) -> tiles.map { it to index } }.toMap()
    val terminals = fluidTerminals(entities, plumbing)

    for ((material, pipes) in plumbing.values.groupBy { it.material }) {
        for (part in pipes.map { componentOf.getValue(it.area.topLeft) }.distinct()) {
            val tiles = components[part]
            if (
                tiles.any { tile ->
                    tile in terminals.tiles || (tile to material) in terminals.sources
                }
            )
                continue
            val area = tiles.map { it.area() }.boundingBox() ?: continue
            errors +=
                area.issue(
                    "${material.name} network without a source, producer or drain at ${area.topLeft}",
                )
        }
    }
}

/** The points a fluid network may end at: a source tile/material, a sink, or a machine output. */
private class FluidTerminals(
    /** Tiles that terminate a network regardless of the fluid on it. */
    val tiles: Set<Coordinate>,
    /** Tiles that supply one particular fluid. */
    val sources: Set<Pair<Coordinate, Material>>,
)

/**
 * The external connections a fluid network may end at. A source is a cheat infinity pipe or the
 * input end of the source tunnel next to a fluid signal marker; a drain sink is an unfiltered
 * infinity pipe, and a machine output port supplies the fluid in the pipe on that port. A network
 * that reaches none of these has nothing to fill it and would stall its consumers.
 */
private fun fluidTerminals(
    entities: List<LayoutEntity>,
    plumbing: Map<Coordinate, Plumbing>,
): FluidTerminals {
    val tiles = mutableSetOf<Coordinate>()
    val sources = mutableSetOf<Pair<Coordinate, Material>>()
    entities.filterIsInstance<InfinityPipeEntity>().forEach { pipe ->
        tiles += pipe.area.topLeft
        if (pipe.settings != null) sources += pipe.area.topLeft to pipe.material
    }
    val inputEnds =
        entities
            .filterIsInstance<PipeToGroundEntity>()
            .filter { it.io == Io.INPUT }
            .associateBy { it.area.topLeft }
    entities
        .filterIsInstance<MarkerEntity>()
        .filter { it.signal.fluid }
        .forEach { marker ->
            val source = inputEnds[marker.area.topLeft.west()] ?: return@forEach
            if (source.material == marker.signal.material) {
                sources += source.area.topLeft to source.material
            }
        }
    for (machine in entities.filterIsInstance<MachineEntity>()) {
        prototypeFluidPorts(machine.factory, machine.direction, machine.mirror)
            .filter { Io.OUTPUT in it.flow.io }
            .forEach { port ->
                val tile = machine.area.topLeft + port.tile
                plumbing[tile]?.let { sources += tile to it.material }
            }
    }
    return FluidTerminals(tiles, sources)
}

private fun pipeLinks(tile: Coordinate, plumbing: Map<Coordinate, Plumbing>): Set<Coordinate> {
    val entity = plumbing[tile] ?: return emptySet()
    return when (entity) {
        is PipeEntity,
        is InfinityPipeEntity -> plainPipeLinks(tile, plumbing)
        is PipeToGroundEntity -> groundPipeLinks(entity, plumbing)
    }
}

private fun plainPipeLinks(tile: Coordinate, plumbing: Map<Coordinate, Plumbing>) =
    tile.neighbors.filterTo(mutableSetOf()) { it in plumbing }

private fun groundPipeLinks(
    pipe: PipeToGroundEntity,
    plumbing: Map<Coordinate, Plumbing>,
) = buildSet {
    val mouth = mouthOf(pipe)
    val front = pipe.area.topLeft + mouth.step
    val neighbor = plumbing[front]
    val connects =
        neighbor is PipeEntity ||
            neighbor is InfinityPipeEntity ||
            (neighbor is PipeToGroundEntity && mouthOf(neighbor) == mouth.opposite())
    if (connects) add(front)
    // a pipe-to-ground may surface in the next tile; the buried tile is the walkway
    for (distance in 1..PIPE_REACH) {
        val toward = if (pipe.io == Io.INPUT) pipe.direction.step else pipe.direction.step * -1
        val other = plumbing[pipe.area.topLeft + toward * distance]
        if (other !is PipeToGroundEntity) continue
        val opposite =
            other.material == pipe.material &&
                other.direction == pipe.direction &&
                other.io != pipe.io
        if (opposite) {
            add(other.area.topLeft)
            break
        }
    }
}

private fun mouthOf(pipe: PipeToGroundEntity) =
    if (pipe.io == Io.INPUT) pipe.direction.opposite() else pipe.direction
