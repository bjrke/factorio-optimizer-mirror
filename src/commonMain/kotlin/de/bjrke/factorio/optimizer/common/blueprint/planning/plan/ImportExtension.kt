package de.bjrke.factorio.optimizer.common.blueprint.planning.plan

import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material

/**
 * One imported input: its belt connector (label, cheat chest or chest marker) and the tile its belt
 * starts on. The prefix between the two is trimmed after routing, so the import bus does not have
 * to cross the whole layout before the compactor sees it.
 */
internal class ImportFeed(
    val material: Material,
    val start: Coordinate,
    /** The lane tile the route feeds; the trim must never eat into the lane beyond it. */
    val feed: Coordinate,
)

/**
 * One imported fluid: the lane row and head its marker feeds, the direction its lane flows and the
 * inline source block it placed. The trimmer moves the source to the common import column and joins
 * it to the head with underground runs, so one column serves both the solid and the fluid markers.
 */
internal class FluidFeed(
    val material: Material,
    val row: Int,
    val head: Coordinate,
    /** The eastmost tile of the source block as placed inline. */
    var source: Coordinate,
    /** Whether the lane drains its fluid, so its source block is an unfiltered sink. */
    val io: Io,
)

/**
 * One fluid drain waiting for the shared output column: the pipe the row ends in — a drain lane's
 * east junction or a side port's tile — the tile its straight run starts on (the port itself, or
 * the tile east of the junction) and the fluid it carries. The run and the marker are placed once
 * every output is known, so all of them share one column; a run whose surface ends are taken is
 * routed around the obstacle instead.
 */
internal class DrainOutlet(
    val outlet: Coordinate,
    val runStart: Coordinate,
    val material: Material,
)

/**
 * The import extension west of the factory: the marker rows already claimed, the imports to trim,
 * the tiles compaction must not move and the west bounds that keep poles and compaction out of the
 * extension. It is shared state, so the marker, trim, compaction and power stages agree on one
 * picture of the extension instead of keeping a copy each. The drain outlets are the mirror image
 * on the east: every output marker lines up in one column, which the compaction seam cannot cut.
 */
internal class ImportExtension {

    /** Rows already claimed by an import or fluid marker, so two markers never share a row. */
    val markerRows = mutableSetOf<Int>()

    /** The imported inputs to trim, in placement order. */
    val importFeeds = mutableListOf<ImportFeed>()

    /** The fluid lanes whose marker joins the solid import column, in placement order. */
    val fluidFeeds = mutableListOf<FluidFeed>()

    /** The fluid drains whose marker joins the shared output column, in placement order. */
    val drainOutlets = mutableListOf<DrainOutlet>()

    /**
     * The east edge of the fluid source block the lane planner placed, the shared import column one
     * tile west of the feed. A fluid marker is a label, so it shares the solid marker's east edge;
     * the marker size then decides how far west it reaches. The trimmer moves the block east with
     * the solids and leaves this value unchanged. Null when the plan has no fluid lane.
     */
    var fluidMarkerEast: Int? = null

    /**
     * The import marker tiles. A vertical corridor may not move them, so the markers stay in one
     * straight column even after the layout is compacted.
     */
    val pinnedImportTiles = mutableSetOf<Coordinate>()

    /**
     * West of this column lies the import extension (markers and supply belts), not the factory. A
     * chest marker is powered, so the sites that update this bound skip it when `beltEnd.isChest`
     * and poles may sit in the extension.
     */
    var poleWestBound = Int.MIN_VALUE

    /**
     * West of this column the imported rows may not be compacted: the input lane starts at the
     * factory edge, and moving the factory west of it would pull the lane over the marker.
     */
    var compactionWestBound = Int.MIN_VALUE
}
