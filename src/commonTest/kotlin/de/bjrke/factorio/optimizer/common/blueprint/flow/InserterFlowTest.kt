package de.bjrke.factorio.optimizer.common.blueprint.flow

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals

class InserterFlowTest : BaseGameCtxTest() {

    @Test
    fun shortAndLongInsertersUseTheirReachAtBothEnds() =
        assertTableOf(false to 1, true to 2) { (long, reach) ->
            val inserter =
                InserterEntity(
                    areaTile(3, 4),
                    "inserter",
                    setOf(ironOre),
                    EAST,
                    long = long,
                )

            val flow = materialFlow(listOf(inserter))

            assertAll(
                {
                    assertEquals(
                        listOf(
                            InserterFlow(
                                0,
                                Coordinate(3 + reach, 4),
                                Coordinate(3 - reach, 4),
                            ),
                        ),
                        flow.inserters,
                    )
                },
                { assertEquals(emptyList(), flow.edges) },
            )
        }
}
