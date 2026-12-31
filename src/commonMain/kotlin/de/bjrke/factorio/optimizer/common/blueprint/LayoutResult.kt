package de.bjrke.factorio.optimizer.common.blueprint

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.FactoryMachine
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.SpoilingChestMachine
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.machineBody
import de.bjrke.factorio.optimizer.common.blueprint.printing.inspection.LayoutDump
import de.bjrke.factorio.optimizer.common.blueprint.printing.model.Blueprint
import de.bjrke.factorio.optimizer.common.blueprint.printing.model.BlueprintIcon
import de.bjrke.factorio.optimizer.common.blueprint.printing.output.chestWires
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator

/**
 * The finished layout [rowLayout] built: the placed entities, the issues found while building it
 * and the printed artifact. It is kept apart from the builder so the ordered pipeline and the
 * read-back cannot grow into one class.
 */
internal class LayoutResult(
    private val plan: BlueprintPlan,
    private val entities: List<LayoutEntity>,
    private val logistics: LogisticsCalculator,
    /** The failures the preview marks, each with the area it blames. */
    val issues: List<LayoutIssue>,
) {

    /**
     * The one read-back of the built layout: placed entities plus issues with the area each blames.
     * CLI `--layout`, tests and the web preview's issue boxes all read this same list.
     */
    fun layoutDump(): LayoutDump = LayoutDump(entities, issues)

    fun blueprint(): Blueprint =
        Blueprint(
            label = plan.label,
            icons = blueprintIcons(),
            entities = entities,
            wires = chestWires(entities),
        )

    /**
     * The icon strip: the target, the factory that builds it, and the belt and inserter the layout
     * actually placed. A fluid-only plan therefore shows two icons, not unused logistics.
     */
    private fun blueprintIcons(): List<BlueprintIcon> {
        val placedNames = entities.map { it.name }.toSet()
        val belt = logistics.belt
        val beltNames = setOf(belt.identifier, belt.undergroundBelt, belt.splitter, belt.loader)
        val inserter = logistics.inserter.identifier
        val longInserter = InserterTier.LONG_HANDED_INSERTER.identifier
        val usedInserter =
            when {
                inserter in placedNames -> inserter
                longInserter in placedNames -> longInserter
                else -> null
            }
        return buildList {
            add(BlueprintIcon(plan.target.name, fluid = plan.target.isFluid))
            targetFactory()?.let { add(BlueprintIcon(it)) }
            if (beltNames.any { it in placedNames }) add(BlueprintIcon(belt.identifier))
            usedInserter?.let { add(BlueprintIcon(it)) }
        }
    }

    /** The prototype that makes the target, or null when the plan imports it. */
    private fun targetFactory(): String? {
        val production = plan.producerOf(plan.target)?.producerOf(plan.target) ?: return null
        val body = production.machineBody()
        return when (body) {
            is FactoryMachine ->
                if (body.factory == Factory.NO_FACTORY) null else body.factory.identifier
            SpoilingChestMachine -> body.blueprintName(plan.spoilingChest)
        }
    }
}
