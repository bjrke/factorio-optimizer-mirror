package de.bjrke.factorio.optimizer.common.blueprint.printing.inspection

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity

internal data class LayoutDump(
    val entities: List<LayoutEntity>,
    val failures: List<LayoutIssue>,
)
