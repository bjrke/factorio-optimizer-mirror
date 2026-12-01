package de.bjrke.factorio.optimizer.common.blueprint.placing.routing

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.isFree
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeSurface
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.drainColumnWest
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.BeltEndConnector
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.placePath
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.Row
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.producerRow
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.boundingBox

/** How often one delivery is routed again after a path wanted two facings on one belt tile. */
private const val ROUTE_ATTEMPTS = 4

/**
 * Routes the solid belts of the layout: the target's output belt, the sink of every row input, the
 * producer trunk a material runs on and the splitters that branch off it, and the import
 * connectors. A produced material's trunk reaches its farthest consumer and the nearer consumers
 * split off it; an import gets one belt connector per sink, so unrelated consumers are not tied to
 * one long belt. The fluid lanes and markers belong to [FluidFeeder], whose lanes go in before the
 * import deliveries.
 */
internal class DeliveryRouter(
    private val placer: LayoutPlacer,
    private val plan: BlueprintPlan,
    private val router: LayoutRouter,
    private val connector: BeltEndConnector,
    private val imports: ImportExtension,
    private val failures: MutableList<LayoutIssue>,
) {

    private val networks = DeliveryNetworks(plan.beltMaterials)
    private val rules = BeltRouteRules(placer)
    private val splits = SplitDeliveryRouter(placer, router, networks, rules, failures)

    /** Places the sinks and sources; [prepareDeliveries] delegates to it. */
    private val preparation = DeliveryPreparation(placer, plan, connector, imports, failures)

    /**
     * Places every solid source up front and returns the deliveries to route. The sinks' feeds are
     * reserved first, then the sources are placed, so a long early route cannot occupy a marker or
     * producer outlet that a later delivery needs.
     */
    fun prepareDeliveries(rows: List<Row>): SolidDeliveries = preparation.prepareDeliveries(rows)

    /**
     * Routes the imported inputs before any produced delivery. An import gets the direct path along
     * its marker row; a produced trunk then tunnels under it instead of forcing the import to turn.
     */
    fun routeImports(deliveries: List<Delivery>) = routeGroup(deliveries)

    /**
     * Routes the produced deliveries, shortest first so a long belt can go around a confined one. A
     * produced material's split-offs only enter the queue once its trunk exists, but then compete
     * with the remaining deliveries.
     */
    fun routeProduced(deliveries: List<Delivery>) = routeGroup(deliveries)

    private fun routeGroup(deliveries: List<Delivery>) {
        val pending = deliveries.toMutableList()
        while (pending.isNotEmpty()) {
            val next = pending.minBy { it.distance }
            pending.remove(next)
            val routed =
                if (next.split) splits.deliver(next.material, next.sink)
                else deliver(next.material, next.start, next.direction, next.sink)
            if (routed) {
                for (sink in next.followUps) {
                    pending += Delivery(next.material, next.start, EAST, sink, split = true)
                }
            }
        }
    }

    /**
     * Routes one belt or pipe from [start] to [sink]'s feed tile, arriving on the surface and, for
     * a belt, heading into the target. The target itself is never touched.
     */
    private fun deliver(
        material: Material,
        start: Coordinate,
        direction: Direction,
        sink: Sink,
        load: LaneLoad? = null,
    ): Boolean {
        if (!placer.isFree(start)) {
            failures += start.issue("${material.name} from $start (start blocked)")
            return false
        }
        if (start == sink.feed) {
            val heading = sink.heading ?: direction
            if (load != null && !material.isFluid) {
                placer.placeBelt(sink.feed, load, heading)
            } else {
                placer.placeSurface(material, sink.feed, heading)
            }
            return true
        }
        // a route can come back onto a tile it already used and want another facing there; that
        // would drop the belt an earlier tunnel exit empties onto, so those tiles are excluded and
        // the route is searched again
        val blocked = mutableSetOf<Coordinate>()
        repeat(ROUTE_ATTEMPTS) {
            val segment =
                router.findRoute(
                    start,
                    direction,
                    sink.feed,
                    rules.allowed(material, sink, blocked),
                ) ?: return fail(material, start, sink)
            val nodes = buildList {
                add(start)
                addAll(segment)
            }
            val conflicts = placer.placePath(material, nodes, sink.heading, load)
            if (conflicts.isEmpty()) {
                networks.record(material, nodes, sink)
                return true
            }
            blocked += conflicts
        }
        return fail(material, start, sink)
    }

    private fun fail(material: Material, start: Coordinate, sink: Sink): Boolean {
        val feed = sink.feed
        failures += Area(start, feed).issue("${material.name} $start to $feed (no route)")
        return false
    }

    /** Reserves the product row east of its placed belt, before any route runs. */
    fun reserveTargetOutput(rows: List<Row>) {
        val targetMaterial = plan.target
        if (targetMaterial.isFluid) return
        val row = rows.producerRow(plan, targetMaterial)
        val outputBelt =
            row?.belts?.firstOrNull { it.io == Io.OUTPUT && it.material == targetMaterial }
                ?: return
        placer.reserveRow(outputBelt.y, row.right + 1, targetMaterial)
    }

    /**
     * Places the target's output connector after compaction and connects the product belt to it. A
     * plan with fluid drains anchors the connector on the west edge of their shared marker block,
     * found from the block's own fluid markers: compaction may move the column and an entity east
     * of it must not. The east markers align on that edge, whatever their width. A cheat sink is
     * one tile, so the loader takes its column.
     */
    fun placeTargetOutput(rows: List<Row>) {
        val targetMaterial = plan.target
        // a fluid target leaves through the pipe outlet the feeder hands to the output pass
        if (targetMaterial.isFluid) return
        val row = rows.producerRow(plan, targetMaterial)
        // the southernmost target belt is the target row's product: another row that consumes the
        // target has its feed lane north of it, and must not take the output connector
        val endBelt =
            placer.placed
                .filterIsInstance<BeltEntity>()
                .filter { it.material == targetMaterial }
                .maxWithOrNull(compareBy<BeltEntity> { it.area.y }.thenBy { it.area.endX })
                ?: run {
                    val area =
                        row?.box ?: placer.placed.map { it.area }.boundingBox() ?: Area(0, 0, 1, 1)
                    failures += area.issue("${targetMaterial.name} has no output belt on its row")
                    return
                }
        val rowY = endBelt.area.y
        val east =
            placer.drainColumnWest(imports.drainOutlets.mapTo(mutableSetOf()) { it.material })
                ?: run {
                    // no drain marker sets the column: the connector is the eastmost entity
                    var column = placer.endX
                    while (!placer.isFree(Coordinate(column - 1, rowY))) column++
                    column
                }
        val connectorEnd = east + connector.width
        val beltEnd = trimProductBelt(targetMaterial, rowY, east, connectorEnd, endBelt)
        connector.placeSolidConnector(targetMaterial, connectorEnd, rowY, input = false)
        val start = beltEnd.area.endX
        // a loader at [east] takes directly from the belt at [east] - 1; only the tiles before
        // its feed tile need a route
        if (start < east) {
            deliver(
                targetMaterial,
                Coordinate(start, rowY),
                EAST,
                Sink(Coordinate(east, rowY), Coordinate(east - 1, rowY), EAST),
                load = beltEnd.load,
            )
        }
        val eastOfConnector =
            placer.placed.filterIsInstance<ConveyorEntity>().filter { it.area.x >= connectorEnd }
        if (eastOfConnector.isNotEmpty()) {
            val area = eastOfConnector.map { it.area }.boundingBox() ?: endBelt.area
            failures += area.issue("${targetMaterial.name} has a belt east of its output connector")
        }
    }

    /**
     * Pulls [targetMaterial]'s belt on [rowY] back to the tile before the connector's tunnel.
     * Compaction can splice the belt onto the connector's column, and the tunnel takes items from
     * the belt west of it, so a belt on the strip would share the tunnel's tile. Returns the belt
     * to deliver from after the trim.
     *
     * The producer row's belt spans the row, so the trim always leaves a belt west of the strip.
     */
    private fun trimProductBelt(
        targetMaterial: Material,
        rowY: Int,
        east: Int,
        connectorEnd: Int,
        endBelt: BeltEntity,
    ): BeltEntity {
        val onConnector =
            placer.placed.filterIsInstance<BeltEntity>().filter {
                it.material == targetMaterial &&
                    it.area.y == rowY &&
                    it.area.x in east until connectorEnd
            }
        for (belt in onConnector) placer.removeAt(belt.area.topLeft)
        return placer.placed
            .filterIsInstance<BeltEntity>()
            .filter { it.material == targetMaterial }
            .maxByOrNull { it.area.endX } ?: endBelt
    }
}
