package de.bjrke.factorio.optimizer.common.blueprint

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutBoard
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutNames
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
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
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.LayoutStage
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlacer
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlanner
import de.bjrke.factorio.optimizer.common.blueprint.printing.inspection.LayoutDump
import de.bjrke.factorio.optimizer.common.blueprint.printing.model.Blueprint
import de.bjrke.factorio.optimizer.common.blueprint.printing.model.BlueprintIcon
import de.bjrke.factorio.optimizer.common.blueprint.printing.output.chestWires
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier

internal class RowLayout(
    val plan: BlueprintPlan,
    private val logistics: LogisticsCalculator,
    private val beltEnd: BeltEnd = BeltEnd.CONSTANT_COMBINATOR,
    private val powerPole: PowerPole = PowerPole.MEDIUM_ELECTRIC_POLE,
) {

    /**
     * What the layout could not do: an input whose belt did not route, or a route that only exists
     * outside the compact search box. Each entry carries the area it blames, so the web preview can
     * mark it; a non-empty list means the layout needs attention.
     */
    private val failures = mutableListOf<LayoutIssue>()

    /** The finished board, once [build] ran; every accessor below reads this. */
    private var built: LayoutBoard? = null

    private fun build(): LayoutBoard {
        built?.let {
            return it
        }
        val names =
            LayoutNames(
                belt = logistics.belt.identifier,
                inserter = logistics.inserter.identifier,
                longInserter = InserterTier.LONG_HANDED_INSERTER.identifier,
                pole = powerPole.identifier,
            )
        val planner = RowPlanner(plan, logistics)
        val rowPlacer = RowPlacer(plan, logistics, planner, names, failures)
        // the machine geometry is pure, so the rows can be planned before the board exists: its
        // fixed rectangle is their machine boxes plus the routing margin
        val rows = rowPlacer.plan()
        val board = rowPlacer.board(rows, logistics.undergroundRange, logistics::fluidTemperature)
        rowPlacer.place(rows, board)
        if (plan.rows.isNotEmpty()) runStages(board, planner, rowPlacer)
        built = board
        return board
    }

    /** The ordered stage pipeline; only the board, the rows and the failures outlive it. */
    private fun runStages(
        board: LayoutBoard,
        planner: RowPlanner,
        rowPlacer: RowPlacer,
    ) {
        val router = LayoutRouter(board, failures)
        val connector = BeltEndConnector(board, beltEnd)
        // the import markers and west bounds the trim, compaction and power stages share
        val imports = ImportExtension()
        val stage = LayoutStage(board, plan, planner, rowPlacer, router)
        val fluidFeeder = FluidFeeder(stage, beltEnd, imports, failures)
        // places every fluid drain marker on the mirror of the import column, east of the factory
        val outputColumn = FluidOutputColumn(board, router, beltEnd, imports, failures)
        val importTrimmer = ImportTrimmer(board, connector, beltEnd, imports)
        val compactionPass = CompactionPass(board, beltEnd, imports)
        val deliveryRouter = DeliveryRouter(stage, connector, imports, beltEnd, failures)

        deliveryRouter.reserveTargetOutput()
        // prepare every source before routing anything, so a long early route cannot occupy a
        // marker or producer outlet that a later delivery needs
        val deliveries = deliveryRouter.prepareDeliveries()
        // the fluid lanes and markers go first: their geometry is fixed and a lane can read
        // the belts it passes under. The solid imports then take their direct path before the
        // produced trunks.
        fluidFeeder.placeImports()
        deliveryRouter.routeImports(deliveries.imports)
        deliveryRouter.routeProduced(deliveries.produced)
        fluidFeeder.connectLanes()
        fluidFeeder.placeDrains()
        // a failure recorded before these passes names a tile on the current board; the import
        // trim and compaction move those tiles, so keep the failing layout in the coordinates
        // its issues were found in
        // shortcut: one failure, even a report-only fluid one, skips the trim and compaction
        // below; revisit if report-only failures become common
        val canOptimize = failures.isEmpty()
        if (canOptimize) importTrimmer.trim()
        UndergroundStretcher(board).stretchAll()
        // the fluid drains set the shared output column the product connector joins later
        outputColumn.place()
        if (canOptimize) compactionPass.compact()
        // the connector goes last so compaction cannot drag it back over the routes
        deliveryRouter.placeTargetOutput()
        val poleStats =
            if (powerPole == PowerPole.NONE) null
            else logistics.poles.getValue(powerPole.identifier)
        PowerPlacer(board, imports.poleWestBound, powerPole, poleStats).place()
        // compaction accepts a corridor only when the whole layout validates, so an earlier
        // error silently turns the pass off; surface it instead of shipping a broken layout
        failures += validateLayout(board.placed.toList())
    }

    /**
     * The failures the preview marks, each with the area it blames; builds the layout like
     * [blueprint].
     */
    internal val issues: List<LayoutIssue>
        get() {
            build()
            return failures.toList()
        }

    /** The placed entities and the feed routes that failed, for the CLI's text layout. */
    internal fun layoutDump(): LayoutDump {
        val board = build()
        return LayoutDump(board.placed.toList(), failures.toList())
    }

    /**
     * Lays out [plan] as rows of connected factories. A plain recipe is one row of touching
     * machines, while a direct-feed band leaves a column at every linked machine pair, fed by belt
     * lanes just above (a short inserter for the near lane, a long inserter for the far one) and
     * drained by an output belt just below. Rows flow top to bottom; imports enter from the left,
     * and a material built inside the plan runs on one trunk from its producer's output belt, with
     * a splitter on that belt for every further recipe that takes it. A fluid row gets one pipe
     * lane on a row beyond its belts, with an underground shaft down to every machine port; a
     * machine input the lane cannot reach is reported as a missing fluid lane.
     *
     * The [beltEnd] chooses how a solid belt ends: the constant-combinator label (the default), an
     * infinity chest, or a chest the belt's inserters feed from or to. A fluid belt always keeps
     * the constant-combinator/pipe label, since a chest cannot carry a fluid.
     */
    internal fun blueprint(): Blueprint {
        val board = build()
        return Blueprint(
            label = plan.label,
            icons = blueprintIcons(board),
            entities = board.placed.toList(),
            wires = chestWires(board.placed),
        )
    }

    /**
     * The icon strip: the target, the factory that builds it, and the belt and inserter the layout
     * actually placed. A fluid-only plan therefore shows two icons, not unused logistics.
     */
    private fun blueprintIcons(board: LayoutBoard): List<BlueprintIcon> {
        val placedNames = board.placed.map { it.name }.toSet()
        val beltNames =
            setOf(
                board.names.belt,
                board.names.undergroundBelt,
                board.names.splitter,
                board.names.loader,
            )
        val usedInserter =
            when {
                board.names.inserter in placedNames -> board.names.inserter
                board.names.longInserter in placedNames -> board.names.longInserter
                else -> null
            }
        return buildList {
            add(BlueprintIcon(plan.target.name, fluid = plan.target.isFluid))
            targetFactory()?.let { add(BlueprintIcon(it.identifier)) }
            if (beltNames.any { it in placedNames }) add(BlueprintIcon(board.names.belt))
            usedInserter?.let { add(BlueprintIcon(it)) }
        }
    }

    /** The factory that makes the target, or null when the plan imports it. */
    private fun targetFactory() =
        plan.producerOf(plan.target)?.producerOf(plan.target)?.factory?.takeIf {
            it != Factory.NO_FACTORY
        }
}
