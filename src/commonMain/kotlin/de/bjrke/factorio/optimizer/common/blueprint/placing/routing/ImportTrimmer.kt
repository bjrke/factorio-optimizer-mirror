package de.bjrke.factorio.optimizer.common.blueprint.placing.routing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.IMPORT_FEED
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltLikeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.fluidSourceTiles
import de.bjrke.factorio.optimizer.common.blueprint.layout.rebuildTunnels
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.BeltEndConnector
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.FluidFeed
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportFeed
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST

/**
 * Moves every import marker to one common column and removes the straight belt prefix in front of
 * it. The routing already happened, so the router saw the old, wide west corridor and did not have
 * to route around the markers; only the unused prefix disappears. The common column is the furthest
 * east every feed has a straight eastward run, so the import bus stays straight.
 *
 * The fluid lane markers join that same column: [FluidFeedLinker] keeps their source blocks on the
 * shared import column and joins each one to its lane head with a pipe-to-ground run along the lane
 * row, so the west corridor stays walkable and the player only has to connect one column when
 * placing the blueprint. A fluid marker is a label, so it shares the solid marker's east edge and
 * reaches less far west than a chest marker.
 *
 * The shared column is the feed tile just east of the marker strip, the same anchor
 * [BeltEndConnector.placeSolidConnector] takes, so one column also means one strip: the strip
 * occupies `column - connector.width until column`.
 */
internal class ImportTrimmer(
    private val placer: LayoutPlacer,
    private val connector: BeltEndConnector,
    private val beltEnd: BeltEnd,
    private val imports: ImportExtension,
) {

    private val fluidLinker = FluidFeedLinker(placer, beltEnd, imports)

    fun trim() {
        // a mixed feed that turns before its lane cannot be trimmed; it must not drag the common
        // column west for the straight imports, so only the straight runs decide the column
        val straight =
            imports.importFeeds.mapNotNull { feed ->
                lastStraightEast(feed)?.let { end -> feed to end }
            }

        val trimmable = straight.map { (feed, _) -> feed }
        val before = snapshot()
        val trimmedColumn = trimTogether(trimmable, wantedColumn(straight), before)
        val column =
            if (trimmedColumn != null) trimmedColumn
            else {
                restore(before)
                fallbackColumn()
            }
        // a chest marker is powered, so its poles may sit in the import extension
        if (!beltEnd.isChest && column > imports.poleWestBound) imports.poleWestBound = column

        pinSolidConnectors(
            trimmedColumn,
            if (trimmedColumn == null) emptySet() else trimmable.toSet(),
        )
        // the old connector marks are gone; re-index the tunnels before stretching
        placer.rebuildTunnels()
    }

    /**
     * The column the solid feeds and the fluid blocks would share, capped by the westmost foreign
     * entity and by every lane head: a block sits three tiles west of its head so its connection
     * run still has two ends.
     */
    private fun wantedColumn(straight: List<Pair<ImportFeed, Int>>): Int? =
        listOfNotNull(
                straight.minOfOrNull { (_, end) -> end },
                imports.fluidFeeds.minOfOrNull { it.head.x - 2 },
            )
            .minOrNull()
            ?.let { start -> blockedColumns()?.let { start.coerceAtMost(it) } ?: start }
            ?.takeIf { it > IMPORT_FEED }

    /**
     * Moves the solids and the fluid blocks together to the highest column the fluids can follow. A
     * routed belt may stand above the pre-routing link where the chosen column would put a surfaced
     * end, so a failed attempt is rolled back and the next column west is tried.
     */
    private fun trimTogether(
        trimmable: List<ImportFeed>,
        wanted: Int?,
        before: Snapshot,
    ): Int? {
        var attempt = wanted ?: 0
        while (attempt > IMPORT_FEED) {
            if (trimSolid(trimmable, attempt) && fluidLinker.link(attempt - 1)) return attempt
            restore(before)
            attempt--
        }
        return null
    }

    /**
     * The board, fluid source positions and pins the trim restores when it cannot move together.
     */
    private class Snapshot(
        val placed: List<LayoutEntity>,
        val sources: List<Pair<FluidFeed, Coordinate>>,
        val compactionWestBound: Int,
        val pinned: Set<Coordinate>,
    )

    private fun snapshot() =
        Snapshot(
            placer.placed.toList(),
            imports.fluidFeeds.map { it to it.source },
            imports.compactionWestBound,
            imports.pinnedImportTiles.toSet(),
        )

    private fun restore(before: Snapshot) {
        placer.replaceAll(before.placed)
        for ((feed, source) in before.sources) feed.source = source
        imports.compactionWestBound = before.compactionWestBound
        imports.pinnedImportTiles.clear()
        imports.pinnedImportTiles += before.pinned
    }

    /**
     * Moves the [feeds] connectors to [common], or restores the board and returns false when the
     * moved column breaks the layout.
     */
    private fun trimSolid(feeds: List<ImportFeed>, common: Int): Boolean {
        val width = connector.width
        val saved = placer.placed.toList()
        for (feed in feeds) {
            val (sx, sy) = feed.start
            for (x in (sx - width) until common) {
                placer.removeAt(Coordinate(x, sy))
            }
            connector.placeSolidConnector(feed.material, common, sy, input = true)
            placer.reserve(Coordinate(common, sy), feed.material)
        }
        if (validateLayout(placer.placed).isEmpty()) return true
        placer.replaceAll(saved)
        return false
    }

    /**
     * The westmost column a factory entity occupies. The connector and its labels lie west of
     * [IMPORT_FEED], a fluid feed owns its source block, and the straight prefix is the eastward
     * belt run on an import row, so none of them blocks the trim. An underground entry is an entity
     * too, so a tunnel is seen through the entries on its other rows even though its span has no
     * entity.
     */
    private fun blockedColumns(): Int? {
        val materialsByRow = imports.importFeeds.groupBy({ it.start.y }, { it.material })
        // a fluid feed owns its source block and the connection run from it to the lane head, so
        // the whole link may stay west of the trimmed column
        val fluidTiles = buildSet {
            for (feed in imports.fluidFeeds) addAll(fluidSourceTiles(feed.source, beltEnd))
        }
        val fluidLinks = buildSet {
            for (feed in imports.fluidFeeds) {
                for (x in feed.source.x + 1 until feed.head.x) add(Coordinate(x, feed.row))
            }
        }
        return placer.placed
            .mapNotNull { entity ->
                when {
                    entity.area.endX <= IMPORT_FEED -> null
                    entity.area.all { it in fluidTiles } -> null
                    entity is Plumbing && entity.area.all { it in fluidLinks } -> null
                    entity is BeltLikeEntity &&
                        entity.direction == EAST &&
                        entity.material in materialsByRow[entity.area.y].orEmpty() -> null
                    else -> entity.area.x
                }
            }
            .minOrNull()
    }

    /**
     * The column the import markers share when the solids keep theirs: the connector's own west
     * column, or the west edge of the fluid marker column when the plan has no solid imports.
     */
    private fun fallbackColumn() =
        if (imports.importFeeds.isEmpty()) imports.fluidMarkerEast?.plus(1) ?: (IMPORT_FEED)
        else IMPORT_FEED

    /**
     * Pins the whole connector, its feed tile and the lane tile that receives it together, so the
     * markers keep one column and a vertical corridor cannot slip between them and the lane.
     */
    private fun pinSolidConnectors(trimmedColumn: Int?, trimmed: Set<ImportFeed>) {
        val width = connector.width
        for (feed in imports.importFeeds) {
            val connectorEnd =
                if (feed in trimmed && trimmedColumn != null) trimmedColumn else feed.start.x
            for (x in connectorEnd - width..connectorEnd) {
                imports.pinnedImportTiles += Coordinate(x, feed.start.y)
            }
            laneTile(feed)?.let { imports.pinnedImportTiles += it }
        }
    }

    /**
     * The first lane tile behind [feed]'s connector: the tile the feed belt hands its material to.
     * A corridor that cut between the connector and this tile would leave the marker feeding a
     * different lane tile than the one the route filled, so compaction pins it as well.
     */
    private fun laneTile(feed: ImportFeed): Coordinate? {
        val feedTile = Coordinate(feed.feed.x, feed.feed.y)
        val belt = placer.entityAt(feedTile) as? BeltEntity ?: return null
        val target = placer.entityAt(feedTile + belt.direction.step) as? BeltEntity ?: return null
        // a mixed merge tile contains both feeder materials; a lane head contains its one
        return if (target.hasMaterial(feed.material)) target.area.topLeft else null
    }

    /**
     * The last column of the straight eastward belt run from [feed]'s source to its lane. The lane
     * itself starts behind [ImportFeed.feed] and is never part of the trim. A U-turn feed enters
     * the merge head-on from its own row, so its last belt may turn into the merge; the run behind
     * it is still straight and the marker can sit on the shared column.
     */
    private fun lastStraightEast(feed: ImportFeed): Int? {
        if (feed.feed.y != feed.start.y || feed.feed.x < feed.start.x) return null
        var end = feed.feed.x
        var straight = true
        for (x in feed.start.x..feed.feed.x) {
            val belt = placer.entityAt(Coordinate(x, feed.start.y)) as? BeltEntity
            when {
                belt == null || belt.material != feed.material -> straight = false
                belt.direction == EAST -> {}
                // only the tile the merge is entered from may leave the straight run
                x != feed.feed.x -> straight = false
                else -> end = x - 1
            }
        }
        return end.takeIf { straight }
    }
}
