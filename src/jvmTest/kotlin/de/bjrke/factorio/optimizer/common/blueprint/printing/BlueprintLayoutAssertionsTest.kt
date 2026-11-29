package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.assertSplittersOnlyFeedSurface
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Io.INPUT
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import kotlin.test.Test
import kotlin.test.assertFailsWith

/**
 * The splitter-output rule: a straight tunnel with the splitter's own load is fed, nothing else.
 */
class BlueprintLayoutAssertionsTest : BaseGameCtxTest() {

    private val splitter = SplitterEntity(Area(0, 0, 1, 2), "splitter", ironPlate, EAST)

    @Test
    fun aSplitterMayFeedATunnelStraightOn() {
        assertSplittersOnlyFeedSurface(
            listOf(
                splitter,
                UndergroundBeltEntity(Area(1, 0, 1, 1), "underground-belt", ironPlate, EAST, INPUT),
            ),
        )
    }

    @Test
    fun aSplitterMayNotFeedATurnedTunnel() {
        assertFailsWith<AssertionError> {
            assertSplittersOnlyFeedSurface(
                listOf(
                    splitter,
                    UndergroundBeltEntity(
                        Area(1, 0, 1, 1),
                        "underground-belt",
                        ironPlate,
                        SOUTH,
                        INPUT,
                    ),
                ),
            )
        }
    }

    @Test
    fun aSplitterMayNotFeedAForeignTunnelStraightOn() {
        assertFailsWith<AssertionError> {
            assertSplittersOnlyFeedSurface(
                listOf(
                    splitter,
                    UndergroundBeltEntity(
                        Area(1, 0, 1, 1),
                        "underground-belt",
                        copperPlate,
                        EAST,
                        INPUT,
                    ),
                ),
            )
        }
    }

    @Test
    fun aSplitterMayNotFeedATunnelWithSwappedLanes() {
        assertFailsWith<AssertionError> {
            assertSplittersOnlyFeedSurface(
                listOf(
                    SplitterEntity(
                        Area(0, 0, 1, 2),
                        "splitter",
                        ironPlate,
                        EAST,
                        LaneLoad(ironPlate, copperPlate),
                    ),
                    UndergroundBeltEntity(
                        Area(1, 0, 1, 1),
                        "underground-belt",
                        copperPlate,
                        EAST,
                        INPUT,
                        LaneLoad(copperPlate, ironPlate),
                    ),
                ),
            )
        }
    }

    @Test
    fun aSplitterMayFeedATunnelThatKeepsItsMixedLoad() {
        val mixed = LaneLoad(ironPlate, copperPlate)

        assertSplittersOnlyFeedSurface(
            listOf(
                SplitterEntity(Area(0, 0, 1, 2), "splitter", ironPlate, EAST, mixed),
                UndergroundBeltEntity(
                    Area(1, 0, 1, 1),
                    "underground-belt",
                    ironPlate,
                    EAST,
                    INPUT,
                    mixed,
                ),
            ),
        )
    }
}
