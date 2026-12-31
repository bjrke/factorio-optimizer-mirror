package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestLikeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.TransportEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.materialLabel
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue

/**
 * Every inserter needs a source behind it and a drop in front of it, both a machine, a transport or
 * a chest; a transport must carry the inserter's material.
 */
internal fun validateInserters(
    index: LayoutIndex,
    entities: List<LayoutEntity>,
    errors: MutableList<LayoutIssue>,
) {
    for (inserter in entities.filterIsInstance<InserterEntity>()) {
        checkInserter(inserter, index, errors)
    }
}

private fun checkInserter(
    inserter: InserterEntity,
    index: LayoutIndex,
    errors: MutableList<LayoutIssue>,
) {
    val tile = inserter.area.topLeft
    // a long-handed inserter reaches two tiles in both directions: pickup and drop use the same
    // reach
    val reach = if (inserter.long) 2 else 1
    checkSource(index.at(tile + inserter.direction.step * reach), inserter, errors)
    checkDrop(index.at(tile - inserter.direction.step * reach), inserter, errors)
    checkFilters(inserter, errors)
}

/**
 * An inserter filter must be one of the materials the inserter moves. A spoiling input additionally
 * accepts its [InserterEntity.spoilResult], which may already have spoiled on the source belt; the
 * steady-state transport checks still use only the source material. Every other filter must name a
 * product the machine makes or a material the belt carries.
 */
private fun checkFilters(inserter: InserterEntity, errors: MutableList<LayoutIssue>) {
    val unsupported =
        inserter.filters.filterNot { it in inserter.materials || it == inserter.spoilResult }
    if (unsupported.isNotEmpty())
        errors +=
            inserter.area.issue(
                "inserter at ${inserter.area.topLeft} filters for " +
                    "${materialLabel(unsupported)} it does not move",
            )
}

private fun checkSource(
    source: LayoutEntity?,
    inserter: InserterEntity,
    errors: MutableList<LayoutIssue>,
) {
    if (!canHold(source)) {
        errors += inserter.area.issue("inserter at ${inserter.area.topLeft} has no source")
    } else if (source is TransportEntity) {
        checkTransport(inserter, source, "draws", errors)
    }
}

private fun checkDrop(
    drop: LayoutEntity?,
    inserter: InserterEntity,
    errors: MutableList<LayoutIssue>,
) {
    if (!canHold(drop)) {
        errors += inserter.area.issue("inserter at ${inserter.area.topLeft} has no drop")
    } else if (drop is TransportEntity) {
        checkTransport(inserter, drop, "drops", errors)
    }
}

private fun checkTransport(
    inserter: InserterEntity,
    transport: TransportEntity,
    verb: String,
    errors: MutableList<LayoutIssue>,
) {
    val missing = inserter.materials.filterNot { transport.hasMaterial(it) }
    if (missing.isNotEmpty())
        errors +=
            inserter.area.issue(
                "inserter at ${inserter.area.topLeft} $verb ${transport.materialLabel} " +
                    "instead of ${materialLabel(missing)}",
            )
}

/** Whether an inserter end can take or leave items here: a machine, a transport or a chest. */
private fun canHold(end: LayoutEntity?) =
    end is MachineEntity || end is TransportEntity || end is ChestLikeEntity
