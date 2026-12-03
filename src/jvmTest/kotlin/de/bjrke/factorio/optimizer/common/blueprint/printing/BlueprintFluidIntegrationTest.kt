package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.lubricant
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plumbing validity and fluid network connectivity on the real prototype dump. */
class BlueprintFluidIntegrationTest : BaseGameCtxTest() {

    /**
     * One layout per target feeds the finished-layout checks: plumbing validity, network
     * connectivity and every fluid port. The failures list carries all of them.
     */
    @Test
    fun realBlueprintsHaveValidPlumbingAndConnectedNetworks() =
        assertTableOf(
            "advanced-circuit",
            "battery",
            "electronic-circuit",
            "logistic-science-pack",
            "processing-unit",
            "sulfuric-acid",
            "utility-science-pack",
            "lubricant",
            "plastic-bar",
            "petroleum-gas",
        ) { target ->
            val layout = Layout(target)
            assertEquals(emptyList(), layout.failures)
        }

    @Test
    fun aFluidOnlyPlanOmitsTheUnusedBeltAndInserterIcons() {
        val layout = Layout("lubricant")
        val icons = layout.blueprint.icons

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertEquals(
                    listOf(lubricant.name, Factory.CHEMICAL_PLANT.identifier),
                    icons.map { it.name },
                )
            },
            { assertEquals(listOf(true, false), icons.map { it.fluid }) },
        )
    }
}
