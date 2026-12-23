package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.findUndergroundOutput
import de.bjrke.factorio.optimizer.common.blueprint.layout.issue
import de.bjrke.factorio.optimizer.common.core.model.Io

/**
 * A loader is two tiles long, so neither tile may sit above the span of an underground belt run:
 * the buried belt would pass under the loader, which the game cannot build.
 */
internal fun validateLoaderSpans(
    index: LayoutIndex,
    entities: List<LayoutEntity>,
    errors: MutableList<LayoutIssue>,
) {
    val spans = buildSet {
        for (input in entities.filterIsInstance<UndergroundBeltEntity>()) {
            if (input.io != Io.INPUT) continue
            val output = findUndergroundOutput(index, input) ?: continue
            val step = input.direction.step
            var tile = input.area.topLeft + step
            while (tile != output.area.topLeft) {
                add(tile)
                tile += step
            }
        }
    }
    if (spans.isEmpty()) return
    for (loader in entities.filterIsInstance<LoaderEntity>()) {
        if (loader.area.any { it in spans }) {
            errors += loader.area.issue("loader at ${loader.area.topLeft} covers a tunnel span")
        }
    }
}
