package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import kotlin.test.Test
import kotlin.test.assertEquals

class LayoutValidationUndergroundTest : BaseGameCtxTest() {

    private fun belt(x: Int) = BeltEntity(areaTile(x, 0), "transport-belt", ironOre, EAST)

    private fun tunnel(x: Int, io: Io) =
        UndergroundBeltEntity(areaTile(x, 0), "underground-belt", ironOre, EAST, io)

    private fun run() = listOf(belt(-1), tunnel(0, Io.INPUT), tunnel(4, Io.OUTPUT), belt(5))

    @Test
    fun aLoaderMayNotStandOnATunnelSpan() {
        val loader = LoaderEntity(Area(2, 0, 2, 1), "loader", ironOre, Io.INPUT, EAST)
        val errors = validateLayout(run() + loader)

        assertEquals(
            listOf(LayoutIssue("loader at (2,0) covers a tunnel span", loader.area)),
            errors,
        )
    }

    @Test
    fun aLoaderBesideATunnelSpanIsAccepted() {
        val loader = LoaderEntity(Area(2, 1, 2, 1), "loader", ironOre, Io.INPUT, EAST)

        assertEquals(emptyList(), validateLayout(run()))
        assertEquals(emptyList(), validateLayout(run() + loader))
    }
}
