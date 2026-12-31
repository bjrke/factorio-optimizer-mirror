package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator

internal const val MARKER = "constant-combinator"
internal const val INFINITY_CHEST = "infinity-chest"
internal const val INFINITY_PIPE = "infinity-pipe"
internal const val PIPE = "pipe"
internal const val PIPE_TO_GROUND = "pipe-to-ground"

/**
 * The first tile that is not part of an import marker: every imported feed starts here, so the
 * marker design only changes how far west the marker reaches. No route may use a tile west of this
 * column, whatever marker a layout selects.
 *
 * It sits ten columns (the west corridor) west of the first machine column (`FIRST_MACHINE_X` in
 * `RowPlanner.kt`), which keeps the whole layout on non-negative columns: a chest marker reaches
 * five tiles further west, still east of zero. Tests that pin the column read this constant instead
 * of a literal.
 */
internal const val IMPORT_FEED = 22

/**
 * A point-in-time board copy for rolling back a failed stage. Unlike an entity-only rebuild, this
 * includes the per-tile and row reservations that later routing and compaction stages read.
 */
internal class LayoutSnapshot
internal constructor(
    internal val placed: List<LayoutEntity>,
    private val reserved: BooleanArray,
    private val reservedFor: Array<Material?>,
    private val rowFromX: IntArray,
    private val rowMaterials: Array<Material?>,
) {
    internal fun copyTilesInto(targetReserved: BooleanArray, targetReservedFor: Array<Material?>) {
        reserved.copyInto(targetReserved)
        reservedFor.copyInto(targetReservedFor)
    }

    internal fun copyRowsInto(targetFromX: IntArray, targetMaterials: Array<Material?>) {
        rowFromX.copyInto(targetFromX)
        rowMaterials.copyInto(targetMaterials)
    }
}

/**
 * The one editing surface over a layout: the tile grid, its read/write primitives and the entity
 * kind vocabulary that needs the selected prototypes.
 *
 * It knows only tiles and prototype facts: [bounds] is the fixed rectangle every placed tile must
 * fall in, chosen once from the machine rows plus a routing margin (see `placerArea` in
 * `RowPlanner.kt`). A write outside it is a bug and is rejected, so the layout never has to grow,
 * move its origin or silently pad itself. Every entity name and tier fact (belt/inserter tier,
 * underground range, fluid temperatures) comes from [logistics].
 *
 * A stage holds this placer and nothing else: it asks the tiles ([entityAt], [isFree],
 * [isReserved], the live extent) and writes through [place]/[removeAt]/[replaceAll]. The mutable
 * grid itself is private, so no stage can keep a second copy of it or bypass the rectangle check.
 */
internal class LayoutPlacer(
    /** The fixed rectangle, from the origin; every tile a stage may touch lies in it. */
    val bounds: Area,
    val logistics: LogisticsCalculator,
) {

    private val board = LayoutBoard(bounds)

    /** Everything placed so far, in placement order. */
    val placed: List<LayoutEntity>
        get() = board.placed

    val tunnels
        get() = board.tunnels

    /**
     * The extent of everything placed, so a route search stays near the blueprint: [minY] is the
     * first tile of the extent, [endX]/[endY] the first tile past it, like `Area.endX`.
     */
    val endX: Int
        get() = board.endX

    val minY: Int
        get() = board.minY

    val endY: Int
        get() = board.endY

    /**
     * The tile query without building a [Coordinate], for hot route neighbors. Out-of-board queries
     * look empty (`entityAt` returns null and [isFree] is true), so placement searches must clip
     * both axes and the complete entity footprint to [bounds] before writing.
     */
    fun entityAt(x: Int, y: Int) = board.entityAt(x, y)

    /** The tile query without building a [Coordinate], for hot route neighbors. */
    fun isReserved(x: Int, y: Int) = board.isReserved(x, y)

    /**
     * The tile query without building a [Coordinate], for hot route neighbors. [rowWalls] adds
     * row-wide product reservations, which only surface routes must avoid; a feed check reads the
     * tile reservation alone.
     */
    fun reservedMaterialAt(x: Int, y: Int, rowWalls: Boolean = true) =
        board.reservedMaterialAt(x, y, rowWalls)

    /**
     * Marks [coordinate] as needed by a feed or source of [material]. `approach = true` marks the
     * tile a solid feed takes from behind without blocking its route; [reservedMaterialAt] reads
     * that material, and [BeltRouteRules] admits only that material there.
     */
    fun reserve(coordinate: Coordinate, material: Material, approach: Boolean = false) =
        board.reserve(coordinate, material, approach)

    /** Reserves [y] from [fromX] east for [material], so only a tunnel may cross it there. */
    fun reserveRow(y: Int, fromX: Int, material: Material) =
        board.rowReservations.reserve(y, fromX, material)

    /** Releases every row section; the drain markers re-reserve what they keep. */
    fun clearRowReservations() = board.rowReservations.clear()

    /** Records [entity] and marks every tile it covers as occupied. */
    fun place(entity: LayoutEntity) = board.place(entity)

    /**
     * Replaces the placed entity at [index] with [entity], which must cover the same tiles: the
     * pole stage records a wire on a pole by swapping in a copy with its neighbors. The tile
     * queries return [entity] afterwards, so the grid and [placed] cannot disagree.
     */
    fun replaceAt(index: Int, entity: LayoutEntity) = board.replaceAt(index, entity)

    /** Removes the entity covering [tile], if any, from the placed entities and the grid. */
    fun removeAt(tile: Coordinate) = board.removeAt(tile)

    /** A new point-in-time copy, including every reservation, for a failed-stage rollback. */
    val snapshot: LayoutSnapshot
        get() = board.snapshot()

    /** Restores [snapshot] exactly, including reservations and tunnel marks. */
    fun restore(snapshot: LayoutSnapshot) {
        board.restore(snapshot)
        rebuildTunnels()
    }

    /**
     * Replaces the whole layout and rebuilds the tile grid and tunnel marks from the entities.
     * Per-tile reservations are dropped; rollback must use [snapshot] and [restore] instead.
     */
    fun replaceAll(entities: List<LayoutEntity>) {
        board.clear()
        entities.forEach(board::place)
        rebuildTunnels()
    }
}

internal fun LayoutPlacer.isFree(coordinate: Coordinate) = entityAt(coordinate) == null

internal fun LayoutPlacer.entityAt(coordinate: Coordinate) = entityAt(coordinate.x, coordinate.y)

internal fun LayoutPlacer.isReserved(coordinate: Coordinate) =
    isReserved(coordinate.x, coordinate.y)

internal fun LayoutPlacer.reservedMaterialAt(coordinate: Coordinate) =
    reservedMaterialAt(coordinate.x, coordinate.y)

/**
 * Whether a tile beside [x]/[y] is reserved, checked north, east, south and west. Reading the four
 * neighbors directly avoids the list and four [Coordinate]s `Coordinate.neighbors.any` allocates.
 */
internal fun LayoutPlacer.hasReservedNeighbor(x: Int, y: Int) =
    isReserved(x, y - 1) or isReserved(x + 1, y) or isReserved(x, y + 1) or isReserved(x - 1, y)

/**
 * The tile grid and the entities placed on it: the single mutable kernel behind a [LayoutPlacer].
 *
 * It knows only tiles: [bounds] is the fixed rectangle every placed tile must fall in. A write
 * outside it is a bug and is rejected, so the grid never has to grow, move its origin or silently
 * pad the layout. [endX]/[minY]/[endY] are the *live* extent of what is placed, which is narrower
 * than [bounds] and changes as stages place and compaction shifts; the route search reads the live
 * extent and clips its box at the rectangle.
 *
 * It owns only what a tile can answer (the entity covering it, whether a feed reserved it, which
 * underground runs pass under it) and the primitives that place or remove an entity. The placer is
 * the only caller, so the grid cannot be reached around the prototype vocabulary or the bounds
 * check.
 */
private class LayoutBoard(
    /** The fixed rectangle, from the origin; every tile a stage may touch lies in it. */
    val bounds: Area,
) {

    private val tiles = TileGrid(bounds.width, bounds.height)

    /** The underground runs under the placed tiles; see `LayoutUnderground.kt`. */
    val tunnels = Tunnels(bounds.width, bounds.height)

    /** The row sections a feed owns; see [LayoutPlacer.reserveRow]. */
    val rowReservations = RowReservations(bounds.height)

    /** Everything placed so far, in placement order. */
    val placed = mutableListOf<LayoutEntity>()

    var endX = Int.MIN_VALUE
        private set

    var minY = Int.MAX_VALUE
        private set

    var endY = Int.MIN_VALUE
        private set

    fun entityAt(x: Int, y: Int) = tiles.entityAt(x, y)

    fun isReserved(x: Int, y: Int) = rowReservations.isReserved(x, y) || tiles.isReserved(x, y)

    /** Marks [coordinate] as needed by a feed or source of [material]. */
    fun reserve(coordinate: Coordinate, material: Material, approach: Boolean = false) {
        check(tiles.contains(coordinate.x, coordinate.y)) {
            "reservation of $coordinate leaves the board $bounds"
        }
        tiles.reserve(coordinate.x, coordinate.y, material, approach)
    }

    fun reservedMaterialAt(x: Int, y: Int, rowWalls: Boolean = true) =
        tiles.reservedMaterialAt(x, y) ?: if (rowWalls) rowReservations.materialAt(x, y) else null

    /** Records [entity] and marks every tile it covers as occupied. */
    fun place(entity: LayoutEntity) {
        check(bounds.contains(entity.area)) {
            "entity ${entity.name} at ${entity.area} leaves the board $bounds"
        }
        placed += entity
        entity.area.forEachTile { x, y -> tiles.setEntity(x, y, entity) }
        val area = entity.area
        endX = maxOf(endX, area.endX)
        minY = minOf(minY, area.y)
        endY = maxOf(endY, area.endY)
    }

    /** Replaces the entity at [index]; it must cover the same tiles as the one it replaces. */
    fun replaceAt(index: Int, entity: LayoutEntity) {
        val previous = placed[index]
        require(previous.area == entity.area) {
            "replacing ${previous.name} at ${previous.area} with ${entity.name} at ${entity.area}"
        }
        placed[index] = entity
        entity.area.forEachTile { x, y -> tiles.setEntity(x, y, entity) }
    }

    /** Removes the entity covering [tile], if any, from [placed] and the grid. */
    fun removeAt(tile: Coordinate) {
        val entity = entityAt(tile.x, tile.y) ?: return
        placed.remove(entity)
        entity.area.forEachTile { x, y ->
            if (tiles.entityAt(x, y) === entity) tiles.clearEntity(x, y)
        }
    }

    /** Drops every placed entity and tile fact; the placer re-places what it keeps. */
    fun clear() {
        placed.clear()
        tiles.clear()
        endX = Int.MIN_VALUE
        minY = Int.MAX_VALUE
        endY = Int.MIN_VALUE
    }

    fun snapshot(): LayoutSnapshot {
        val (reserved, reservedFor) = tiles.reservedArrays()
        val (rowFromX, rowMaterials) = rowReservations.reservationArrays()
        return LayoutSnapshot(placed.toList(), reserved, reservedFor, rowFromX, rowMaterials)
    }

    fun restore(snapshot: LayoutSnapshot) {
        clear()
        snapshot.placed.forEach(::place)
        tiles.restore(snapshot)
        rowReservations.restore(snapshot)
    }
}

/**
 * The tile storage of one [LayoutBoard]: one slot per tile of the board's fixed rectangle, indexed
 * `x + y * width`. The layout keeps every tile on a non-negative row and column, so a slot is plain
 * arithmetic and needs no origin.
 *
 * Every tile keeps three independent facts, in parallel arrays instead of one object per tile: the
 * entity covering it (shared by every tile of a multi-tile entity), whether a feed reserved it, and
 * the material that reservation carries. A tile outside the rectangle is empty for every query;
 * writing one is a bug and the layout's [LayoutPlacer.reserve] rejects it.
 */
private class TileGrid(private val width: Int, private val height: Int) {

    private val entities = arrayOfNulls<LayoutEntity>(width * height)
    private val reserved = BooleanArray(width * height)
    private val reservedFor = arrayOfNulls<Material>(width * height)

    /** Whether ([x], [y]) lies in the rectangle; a query on any other tile is empty. */
    fun contains(x: Int, y: Int) = x in 0 until width && y in 0 until height

    private fun slot(x: Int, y: Int) = x + y * width

    fun entityAt(x: Int, y: Int): LayoutEntity? = if (contains(x, y)) entities[slot(x, y)] else null

    /** Records [entity] on one tile; the board walks the entity's area. */
    fun setEntity(x: Int, y: Int, entity: LayoutEntity) {
        entities[slot(x, y)] = entity
    }

    /** Clears one tile, keeping any reservation it carries. */
    fun clearEntity(x: Int, y: Int) {
        entities[slot(x, y)] = null
    }

    fun isReserved(x: Int, y: Int) = contains(x, y) && reserved[slot(x, y)]

    fun reservedMaterialAt(x: Int, y: Int): Material? =
        if (contains(x, y)) reservedFor[slot(x, y)] else null

    /**
     * Marks ([x], [y]) as needed by a feed of [material]. An approach tile is one the feed takes
     * its items from: its own material's route may use it, while a foreign one would cut the feed
     * off from behind, so only a blocking reservation sets [reserved].
     */
    fun reserve(x: Int, y: Int, material: Material, approach: Boolean) {
        val slot = slot(x, y)
        reservedFor[slot] = material
        if (!approach) reserved[slot] = true
    }

    /** Drops every tile fact; the board re-places the entities it still wants. */
    fun clear() {
        entities.fill(null)
        reserved.fill(false)
        reservedFor.fill(null)
    }

    fun reservedArrays() = reserved.copyOf() to reservedFor.copyOf()

    fun restore(snapshot: LayoutSnapshot) = snapshot.copyTilesInto(reserved, reservedFor)
}

/**
 * Row sections a feed owns. A route may not run on them, so a crossing has to tunnel under; the
 * west side of the row stays free for a route to go around. Rows are the board's rows, so the
 * sections are two arrays over the board height instead of a hashed row map.
 */
private class RowReservations(private val height: Int) {
    private val fromX = IntArray(height) { NO_SECTION }
    private val materials = arrayOfNulls<Material>(height)

    fun reserve(y: Int, fromX: Int, material: Material) {
        check(y in 0 until height) { "row $y leaves the board" }
        this.fromX[y] = fromX
        materials[y] = material
    }

    fun isReserved(x: Int, y: Int) = y in 0 until height && x >= fromX[y]

    fun materialAt(x: Int, y: Int) =
        if (y in 0 until height && x >= fromX[y]) materials[y] else null

    fun clear() {
        fromX.fill(NO_SECTION)
        materials.fill(null)
    }

    fun reservationArrays() = fromX.copyOf() to materials.copyOf()

    fun restore(snapshot: LayoutSnapshot) = snapshot.copyRowsInto(fromX, materials)

    private companion object {
        const val NO_SECTION = Int.MAX_VALUE
    }
}
