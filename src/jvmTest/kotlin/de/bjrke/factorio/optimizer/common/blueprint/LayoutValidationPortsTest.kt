package de.bjrke.factorio.optimizer.common.blueprint

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.core.model.Dimension
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.lubricant
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class LayoutValidationPortsTest : BaseGameCtxTest() {

    @Test
    fun aPlumbedLayoutHasNoPortIssues() {
        val layout = Layout("lubricant")

        assertEquals(emptyList(), layout.failures)
        assertEquals(emptyList(), validateFluidPorts(layout.plan, layout.entities))
    }

    @Test
    fun everyMissingPipeIsReportedOnItsPortTile() {
        val layout = Layout("lubricant")
        val withoutPlumbing = layout.entities.filterNot { it is Plumbing }

        val errors = validateFluidPorts(layout.plan, withoutPlumbing)

        assertNotNull(errors.firstOrNull(), errors.toString())
        assertEquals(emptyList(), errors.filterNot { "has no pipe" in it.message })
        assertEquals(emptyList(), errors.filter { it.area.dimension != Dimension(1, 1) })
    }

    @Test
    fun aPipeCarryingAnotherFluidDoesNotFillAPort() {
        val layout = Layout("lubricant")
        val tile = layout.outputPipes.entries.first { it.value == lubricant }.key
        val entities =
            layout.entities.map { entity ->
                if (entity is Plumbing && entity.area.topLeft == tile) {
                    PipeEntity(entity.area, entity.name, water)
                } else {
                    entity
                }
            }

        val errors = validateFluidPorts(layout.plan, entities)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertEquals(
                    listOf(LayoutIssue("lubricant at $tile has no pipe", tile.area())),
                    errors,
                )
            },
        )
    }
}
