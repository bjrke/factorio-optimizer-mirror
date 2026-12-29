package de.bjrke.factorio.optimizer.common.blueprint

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validatePower
import de.bjrke.factorio.optimizer.common.blueprint.placing.compaction.CompactionPass
import de.bjrke.factorio.optimizer.common.blueprint.placing.compaction.UndergroundStretcher
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.FluidFeeder
import de.bjrke.factorio.optimizer.common.blueprint.placing.plumbing.FluidOutputColumn
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.blueprint.placing.routing.DeliveryRouter
import de.bjrke.factorio.optimizer.common.blueprint.placing.routing.ImportTrimmer
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.BeltEndConnector
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.PowerPlacer
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlanner
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.placeRows
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.placerArea
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator

/**
 * Builds the blueprint of [plan] in one ordered pass. The builder owns only the pipeline; the
 * finished entities, its issues and the printed artifact are a [LayoutResult].
 *
 * Lays out [plan] as rows of connected factories. A plain recipe is one row of touching machines,
 * while a direct-feed band leaves a column at every linked machine pair, fed by belt lanes just
 * above (a short inserter for the near lane, a long inserter for the far one) and drained by an
 * output belt just below. Rows flow top to bottom; imports enter from the left, and a material
 * built inside the plan runs on one trunk from its producer's output belt, with a splitter on that
 * belt for every further recipe that takes it. A fluid row gets one pipe lane on a row beyond its
 * belts, with an underground shaft down to every machine port; a machine input the lane cannot
 * reach is reported as a missing fluid lane.
 *
 * The [beltEnd] chooses how a solid belt ends: the constant-combinator label (the default), an
 * infinity chest, or a chest the belt's inserters feed from or to. A fluid belt always keeps the
 * constant-combinator/pipe label, since a chest cannot carry a fluid.
 */
internal fun rowLayout(
    plan: BlueprintPlan,
    logistics: LogisticsCalculator,
    beltEnd: BeltEnd = BeltEnd.CONSTANT_COMBINATOR,
    powerPole: PowerPole = PowerPole.MEDIUM_ELECTRIC_POLE,
): LayoutResult {
    if (plan.rows.isEmpty()) return LayoutResult(plan, emptyList(), logistics, emptyList())

    val failures = mutableListOf<LayoutIssue>()
    // the machine geometry is pure, so the rows can be planned before the placer exists: its
    // fixed rectangle is their machine boxes plus the routing margin
    val rows = RowPlanner(plan, logistics).planRows(failures)
    val placer = LayoutPlacer(placerArea(rows), logistics)
    placeRows(placer, rows, failures, plan.spoilingChest)

    val router = LayoutRouter(placer, failures)
    val connector = BeltEndConnector(placer, beltEnd)
    // the import markers and west bounds the trim, compaction and power stages share
    val imports = ImportExtension()
    val fluidFeeder = FluidFeeder(placer, plan, router, beltEnd, imports, failures)
    // places every fluid drain marker on the mirror of the import column, east of the factory
    val outputColumn = FluidOutputColumn(placer, router, beltEnd, imports, failures)
    val importTrimmer = ImportTrimmer(placer, connector, beltEnd, imports)
    val compactionPass = CompactionPass(placer, beltEnd, imports)
    val deliveryRouter = DeliveryRouter(placer, plan, router, connector, imports, failures)
    deliveryRouter.reserveSinkOutputRows(rows)
    // prepare every source before routing anything, so a long early route cannot occupy a
    // marker or producer outlet that a later delivery needs
    val deliveries = deliveryRouter.prepareDeliveries(rows)
    // the fluid lanes and markers go first: their geometry is fixed and a lane can read
    // the belts it passes under. The solid imports then take their direct path before the
    // produced trunks.
    fluidFeeder.placeImports(rows)
    deliveryRouter.routeImports(deliveries.imports)
    deliveryRouter.routeProduced(deliveries.produced)
    fluidFeeder.connectLanes()
    fluidFeeder.placeDrains(rows)
    // a failure recorded before these passes names a tile on the current board; the import
    // trim and compaction move those tiles, so keep the failing layout in the coordinates
    // its issues were found in. Each gate reads failures.isEmpty() at its own point in the
    // pipeline: outputColumn.place() and placeTargetOutput() can append failures after an
    // earlier gate passed, and a frozen snapshot would let compaction move the tiles a
    // just-recorded issue names
    // shortcut: one failure, even a report-only fluid one, skips the trim and compaction
    // below; revisit if report-only failures become common
    if (failures.isEmpty()) importTrimmer.trim()
    UndergroundStretcher(placer).stretchAll(merge = failures.isEmpty())
    // the fluid drains set the shared output column the product connector joins later
    outputColumn.place()
    if (failures.isEmpty()) compactionPass.compact()
    // the connector goes last so compaction cannot drag it back over the routes
    deliveryRouter.placeTargetOutput(rows)
    val poleStats =
        if (powerPole == PowerPole.NONE) null else logistics.poles.getValue(powerPole.identifier)
    val powerPlacer = PowerPlacer(placer, imports.poleWestBound, powerPole, poleStats)
    powerPlacer.place(wire = false)
    // a pole can claim a belt tile and bury the belt under itself, which is the last run the layout
    // gains; stretch it along the plain belts on either side like every other run
    UndergroundStretcher(placer).stretchAll(merge = failures.isEmpty())
    // the stretcher rewrites the placed list, so wire the poles against the final entity numbers
    if (poleStats != null) powerPlacer.wirePoles()
    // compaction accepts a corridor only when the whole layout validates, so an earlier
    // error silently turns the pass off; surface it instead of shipping a broken layout
    failures += validateLayout(placer.placed)
    // the finished layout has to feed every fluid port and power every machine, which the
    // entity-only checks cannot see
    failures += validateFluidPorts(plan, placer.placed)
    if (poleStats != null) validatePower(placer.placed, poleStats.supplyRadius, failures)
    return LayoutResult(plan, placer.placed, logistics, failures)
}
