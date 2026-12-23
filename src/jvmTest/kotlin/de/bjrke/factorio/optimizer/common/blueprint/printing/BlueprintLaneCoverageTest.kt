package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

class BlueprintLaneCoverageTest : BaseGameCtxTest() {

    @Test
    fun theReportedProcessingUnitUrlKeepsCopperPlateOnOneLane() {
        val layout = layoutFromUrl("http://localhost:8080/#/1/processing-unit/CFSbmr/1/1/10/-")
        val nearby =
            layout.entities.filterIsInstance<ConveyorEntity>().filter {
                it.area.topLeft.y == 17 && it.area.topLeft.x in 33..38
            }
        val expected = LaneLoad.half(copperPlate, left = false)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(6, nearby.size) },
            { assertEquals(setOf(WEST), nearby.map { it.direction }.toSet()) },
            { assertEquals(setOf(expected), nearby.map { it.load }.toSet()) },
        )
    }
}
