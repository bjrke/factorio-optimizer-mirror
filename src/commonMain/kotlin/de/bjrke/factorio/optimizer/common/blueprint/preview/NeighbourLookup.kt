package de.bjrke.factorio.optimizer.common.blueprint.preview

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.core.model.Coordinate

/**
 * What the variant selection needs to know about the tiles beside an entity: which entity stands on
 * one. A plain [LayoutEntity] is enough because every connection rule reads a direction, a
 * prototype name or an end from it.
 */
fun interface NeighbourLookup {
    fun entityAt(tile: Coordinate): LayoutEntity?

    companion object {

        /** A lookup over empty ground, for drawing a single entity as if it stood alone. */
        val EMPTY = NeighbourLookup { null }
    }
}

/**
 * A lookup over every tile the layout's entities cover, so a multi-tile machine answers on each of
 * its tiles. This is what a preview builds once per blueprint and passes to every `spriteVariant`
 * call; it is a map lookup per query, not a scan of the entity list.
 */
fun List<LayoutEntity>.spriteNeighbours(): NeighbourLookup {
    val byTile = buildMap {
        for (entity in this@spriteNeighbours) {
            for (tile in entity.area) put(tile, entity)
        }
    }
    return NeighbourLookup { byTile[it] }
}
