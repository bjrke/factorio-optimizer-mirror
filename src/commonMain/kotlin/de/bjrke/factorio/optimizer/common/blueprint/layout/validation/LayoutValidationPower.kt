package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.boundingBox
import de.bjrke.factorio.optimizer.common.util.connectedComponents

/**
 * Every powered entity must sit in a pole's supply area, and the poles must form one wired network.
 * A blueprint carries its pole wires in the entity neighbours rather than rebuilding them from
 * geometry, so a pole with no valid neighbour leaves part of the factory unpowered even when the
 * poles are close enough to connect.
 *
 * [supplyRadius] is the selected pole prototype's supply distance; [PowerPole.NONE] layouts skip
 * this check because a space platform powers its machines directly.
 */
internal fun validatePower(
    entities: List<LayoutEntity>,
    supplyRadius: Int,
    errors: MutableList<LayoutIssue>,
) {
    validatePoleCoverage(entities, supplyRadius, errors)
    validatePoleWiring(entities, errors)
}

private fun validatePoleCoverage(
    entities: List<LayoutEntity>,
    supplyRadius: Int,
    errors: MutableList<LayoutIssue>,
) {
    val coveredByPoles =
        entities.filterIsInstance<PoleEntity>().flatMapTo(mutableSetOf()) {
            it.area.topLeft.area().grow(supplyRadius)
        }
    for (entity in entities) {
        if (!entity.isPowered) continue
        if ((entity.area intersect coveredByPoles).isEmpty()) {
            errors +=
                entity.area.issue("${entity.name} at ${entity.area.topLeft} has no power pole")
        }
    }
}

private fun validatePoleWiring(entities: List<LayoutEntity>, errors: MutableList<LayoutIssue>) {
    val poles = entities.filterIsInstance<PoleEntity>()
    if (poles.size < 2) return

    val byNumber =
        entities
            .withIndex()
            .mapNotNull { (index, entity) ->
                (entity as? PoleEntity)?.let { index + 1 to it }
            }
            .toMap()
    val reported = mutableSetOf<PoleEntity>()
    for (pole in poles) {
        val invalid = pole.neighbors.any { it !in byNumber }
        if (invalid || pole.neighbors.isEmpty()) {
            errors += pole.area.issue("pole at ${pole.area.topLeft} is not wired")
            reported += pole
        }
    }

    val components =
        connectedComponents(poles) { pole -> pole.neighbors.mapNotNull { byNumber[it] } }
    for (component in components.drop(1)) {
        val unreported = component.filterNot { it in reported }
        if (unreported.isEmpty()) continue
        val area = unreported.map { it.area }.boundingBox() ?: continue
        errors += area.issue("power pole network at ${area.topLeft} is not wired to the rest")
    }
}
