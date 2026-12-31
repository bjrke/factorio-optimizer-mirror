package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue

/**
 * The invariant checks a compacted layout has to keep. It is deliberately absolute rather than a
 * diff: the original layout satisfies these, so any corridor that keeps them cannot merge two
 * materials, split a fluid network or leave it without a source, misalign an underground run, put a
 * loader above a tunnel span, leave an inserter without a source or target, claim a belt lane
 * without a feeder at a connection, starve a splitter or loop a belt back into itself.
 *
 * Each check group lives in its own file (`LayoutValidationTransport.kt`,
 * `LayoutValidationUnderground.kt`, `LayoutValidationInserter.kt`,
 * `LayoutValidationLaneCoverage.kt`, `LayoutValidationFlow.kt`, `LayoutValidationFluid.kt`,
 * `LayoutValidationLoader.kt`) and appends to the shared error list; their order is the order the
 * errors are reported in.
 *
 * A belt fed by several materials is only a merge when its own lanes cannot hold them: the
 * ahead/side-load checks compare the LaneLoad of every belt tile against the material it receives,
 * so a planned mixed input belt joining two single-material lanes is valid while a merge into an
 * occupied lane is reported. `LayoutValidationTransportTest` pins both sides.
 */
internal fun validateLayout(entities: List<LayoutEntity>): List<LayoutIssue> {
    val errors = mutableListOf<LayoutIssue>()
    val index = validateOverlaps(entities, errors)
    validateMaterials(index, entities, errors)
    validateUndergrounds(index, entities, errors)
    validateInserters(index, entities, errors)
    validateLaneCoverage(index, errors)
    validateBeltFlow(index, entities, errors)
    validateFluidNetworks(entities, errors)
    return errors
}

/**
 * Fills [errors] with one entry per tile that two entities claim, and returns the tile index of
 * [entities] for the other checks.
 */
private fun validateOverlaps(
    entities: List<LayoutEntity>,
    errors: MutableList<LayoutIssue>,
): LayoutIndex = LayoutIndex(entities) { tile -> errors += tile.issue("overlap at $tile") }
