package de.bjrke.factorio.optimizer.common.blueprint.preview

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.core.model.Coordinate

/**
 * The entity covering a tile, for sprite variant selection. A plain [LayoutEntity] carries every
 * connection rule (facing, prototype name, end); the lookup only answers which entity stands there.
 */
fun interface NeighborLookup {
    fun entityAt(tile: Coordinate): LayoutEntity?

    companion object {

        /** Empty ground: draws a single entity as if it stood alone. */
        val EMPTY = NeighborLookup { null }
    }
}

/**
 * A lookup over every tile the entities cover, so a multi-tile machine answers on each of its
 * tiles. Build it once per layout and pass it to every `spriteVariant` call.
 */
fun List<LayoutEntity>.spriteNeighbors(): NeighborLookup {
    val byTile = buildMap {
        for (entity in this@spriteNeighbors) {
            for (tile in entity.area) put(tile, entity)
        }
    }
    return NeighborLookup { byTile[it] }
}
