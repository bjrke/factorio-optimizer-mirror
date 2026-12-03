package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class LayoutValidationInserterTest : BaseGameCtxTest() {

    private fun inserter(x: Int, y: Int) =
        InserterEntity(areaTile(x, y), "fast-inserter", ironPlate, EAST, long = false)

    private fun belt(x: Int, y: Int) = BeltEntity(areaTile(x, y), "transport-belt", ironPlate, EAST)

    @Test
    fun anInserterWithoutASourceIsReported() {
        val inserter = inserter(0, 0)
        val errors = validateLayout(listOf(inserter, belt(-1, 0)))

        assertNotNull(errors.firstOrNull { "has no source" in it.message }, errors.toString())
    }

    @Test
    fun anInserterBetweenTwoMatchingBeltsIsAccepted() {
        val entities = listOf(belt(1, 0), inserter(0, 0), belt(-1, 0))

        assertEquals(emptyList(), validateLayout(entities))
    }
}
