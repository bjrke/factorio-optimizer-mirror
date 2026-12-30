package de.bjrke.factorio.optimizer.common.blueprint.preview

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io

/**
 * The catalog variant that draws this entity with its [neighbours].
 *
 * The keys are the contract between the preview and the bake:
 * - `default` is one picture with no connections: a chest, a pole, a combinator, an undirected
 *   machine.
 * - `<direction>` is art that faces that way, and a mirrored machine or inserter adds `-m`. The
 *   bake may keep only the `n` pose; [placement] then rotates it.
 * - `n-in`, `n-out` and so on is an underground belt's or loader's end, which the game draws
 *   differently from the downstream half.
 * - `m0`…`m15` is a pipe's connection mask: bit 0 north, bit 1 east, bit 2 south, bit 3 west. The
 *   bake crops the matching pipe name from the prototype's own set (`straight_vertical`,
 *   `corner_up_right`, `t_up`, `cross`, …), so the mask is the whole selection rule.
 * - `<direction>-s`, `<direction>-l` and `<direction>-r` is a belt: straight, bent by a feed from
 *   the left of its facing, or bent by a feed from the right.
 */
fun LayoutEntity.spriteVariant(neighbours: NeighbourLookup): String =
    when (this) {
        is MachineEntity -> direction.variantName + if (mirror) "-m" else ""
        is BeltEntity -> beltVariant(neighbours)
        is UndergroundBeltEntity -> "${direction.variantName}-${io.variantName}"
        is SplitterEntity -> direction.variantName
        is InserterEntity -> direction.variantName + if (mirror) "-m" else ""
        is LoaderEntity -> "${direction.variantName}-${io.variantName}"
        is PipeEntity -> pipeVariant(neighbours)
        is InfinityPipeEntity -> pipeVariant(neighbours)
        is PipeToGroundEntity -> mouth.variantName
        is ChestEntity,
        is InfinityChestEntity,
        is MarkerEntity,
        is PoleEntity -> DEFAULT_SPRITE_VARIANT
    }

/**
 * A belt's art row depends on where it is fed from, not on where it points alone: a feed from the
 * left or right with nothing behind bends the belt, while a feed from behind keeps it straight and
 * a side feed on top of that is a merge, which the game draws with the same straight art. A
 * neighbour that does not face into this tile is no feed, so two belts placed nose to nose or back
 * to back stay straight runs.
 */
private fun BeltEntity.beltVariant(neighbours: NeighbourLookup): String {
    val fromLeft = feeds(neighbours, direction.left)
    val fromRight = feeds(neighbours, direction.right)
    val fromBehind = feeds(neighbours, direction.opposite())
    val shape =
        when {
            fromLeft && !fromRight && !fromBehind -> "l"
            fromRight && !fromLeft && !fromBehind -> "r"
            else -> "s"
        }
    return "${direction.variantName}-$shape"
}

/** Whether the neighbour on [side] of this entity is a belt-like entity that feeds into it. */
private fun LayoutEntity.feeds(neighbours: NeighbourLookup, side: Direction): Boolean {
    val neighbour = neighbours.entityAt(area.topLeft + side.step) ?: return false
    return neighbour.canFeed() && neighbour.conveyorDirection == side.opposite()
}

/** The direction a belt-like entity moves material in; null for every other entity. */
private val LayoutEntity.conveyorDirection: Direction?
    get() =
        when (this) {
            is BeltEntity -> direction
            is UndergroundBeltEntity -> direction
            is SplitterEntity -> direction
            is LoaderEntity -> direction
            else -> null
        }

/**
 * Whether this entity feeds the tile it faces. An underground belt or loader has no surface output
 * on its [Io.INPUT] half, so only the [Io.OUTPUT] half connects to the belt beside it; a splitter
 * feeds like a belt even though its art has two lanes.
 */
private fun LayoutEntity.canFeed() =
    when (this) {
        is BeltEntity,
        is SplitterEntity -> true
        is UndergroundBeltEntity -> io == Io.OUTPUT
        is LoaderEntity -> io == Io.OUTPUT
        else -> false
    }

/** A pipe connection bit per side, north first and clockwise; the bake's sprite names share it. */
private const val NORTH_BIT = 1
private const val EAST_BIT = 2
private const val SOUTH_BIT = 4
private const val WEST_BIT = 8

/**
 * A pipe's connection mask: every side with a pipe-like neighbour that opens onto this tile. A
 * pipe-to-ground opens only on its [PipeToGroundEntity.mouth] side, while a pipe and an infinity
 * pipe open on all four. A machine's fluid box is deliberately not consulted, so a pipe next to a
 * machine ends with plain pipe art instead of the machine's own port stub.
 */
private fun Plumbing.pipeVariant(neighbours: NeighbourLookup): String {
    val mask =
        Direction.entries.fold(0) { mask, side ->
            val neighbour = neighbours.entityAt(area.topLeft + side.step)
            if (neighbour != null && neighbour.opensOnto(side.opposite())) mask or side.pipeBit
            else mask
        }
    return "m$mask"
}

/** Whether this entity connects to a pipe on its [side], the side the pipe stands on. */
private fun LayoutEntity.opensOnto(side: Direction) =
    when (this) {
        is PipeEntity,
        is InfinityPipeEntity -> true
        is PipeToGroundEntity -> mouth == side
        else -> false
    }

private val Direction.pipeBit
    get() =
        when (this) {
            Direction.NORTH -> NORTH_BIT
            Direction.EAST -> EAST_BIT
            Direction.SOUTH -> SOUTH_BIT
            Direction.WEST -> WEST_BIT
        }

/**
 * The side 90° counter-clockwise from this facing, seen along it: facing east, the left side is
 * north. The bake's curve rows use the same side, so `e-l` is a belt facing east that is fed from
 * the north.
 */
private val Direction.left
    get() =
        when (this) {
            Direction.NORTH -> Direction.WEST
            Direction.EAST -> Direction.NORTH
            Direction.SOUTH -> Direction.EAST
            Direction.WEST -> Direction.SOUTH
        }

/** The side 90° clockwise from this facing, the mirror of [left]. */
private val Direction.right
    get() = left.opposite()

private val Direction.variantName
    get() =
        when (this) {
            Direction.NORTH -> "n"
            Direction.EAST -> "e"
            Direction.SOUTH -> "s"
            Direction.WEST -> "w"
        }

private val Io.variantName
    get() =
        when (this) {
            Io.INPUT -> "in"
            Io.OUTPUT -> "out"
        }
