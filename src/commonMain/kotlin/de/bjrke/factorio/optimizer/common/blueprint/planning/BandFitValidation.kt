package de.bjrke.factorio.optimizer.common.blueprint.planning

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.RowPlanner
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.model.RecipeIndex

/**
 * The recipe sets of the finished [rows] whose row cannot be placed. `bandBeltFits` can only count
 * lanes while the band search runs, before the feed sides are known; this check asks the real row
 * planner for the placed rows, so a band that fails to fit is reported instead of failing in the
 * layout. The check covers each mixed row's packing with the finished feed sides and its placement:
 * the shape solver must fit every machine beside its belts and leave room for the link inserters of
 * its differently sized machines. A rejected group is rebuilt as its own rows.
 */
internal fun failingBandGroups(
    rows: List<PlannedRow>,
    target: Material,
    scale: Double,
    logistics: LogisticsCalculator,
): Set<Set<RecipeIndex>> {
    if (rows.none { it.links.isNotEmpty() }) return emptySet()
    // `RowTopology`/`FeedSides` read only the rows and the target, so this plan's feed directions
    // match the real plan even though its external sources are not computed yet.
    val plan =
        BlueprintPlan(
            target = target,
            rows = rows,
            sources = emptyList(),
            scale = scale,
            label = "",
        )
    val planner = RowPlanner(plan, logistics)
    return buildSet {
        for (unit in planner.units) {
            val row = unit.row
            if (row.links.isEmpty()) continue
            if (!planner.rowFits(unit.index)) {
                add(row.productions.mapTo(mutableSetOf()) { it.index })
            }
        }
    }
}
