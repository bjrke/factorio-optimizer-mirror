package de.bjrke.factorio.optimizer.common.fixtures

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.game.prototype.BeltStats
import de.bjrke.factorio.optimizer.common.game.prototype.BeltTier
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculatorSelection

/**
 * A placer over the transport belt and the yellow inserter, with a test-chosen underground range.
 * The range would otherwise come from [testLogistics]'s prototype, so the copy lets a suite pin a
 * specific reach without changing the shared prototype map.
 */
internal fun testPlacer(
    bounds: Area = Area(0, 0, 256, 256),
    undergroundRange: Int = 4,
) =
    LayoutPlacer(
        bounds,
        LogisticsCalculator(
            testLogistics.copy(
                belts =
                    testLogistics.belts +
                        ("transport-belt" to
                            BeltStats(speed = 0.03125, undergroundRange = undergroundRange)),
            ),
            LogisticsCalculatorSelection(
                belt = BeltTier.TRANSPORT_BELT,
                inserter = InserterTier.INSERTER,
            ),
        ),
    )
