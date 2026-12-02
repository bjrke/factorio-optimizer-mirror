package de.bjrke.factorio.optimizer.common.blueprint.planning.band

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.calculator
import de.bjrke.factorio.optimizer.common.fixtures.fluoroketoneHot
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.optimizationResult
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.quantumProcessorRecipe
import de.bjrke.factorio.optimizer.common.fixtures.railgunRecipe
import de.bjrke.factorio.optimizer.common.fixtures.transportBeltRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import kotlin.test.Test
import kotlin.test.assertEquals

/** The belted rows beside a band: what the plan still has to build on a belt, and at what rate. */
class DirectFeedBeltTest : BaseGameCtxTest() {

    @Test
    fun aFluidLabelledRecipeSizesItsBeltRowByTheSolidProduct() {
        // the quantum plant uses a fluid, so it cannot share a band with the cryogenic plant's
        // railgun; the quantum processor stays belted. The plan labels its production with the
        // fluoroketone it also makes, not with the processor it exports.
        val rail = production(railgunRecipe, Factory.CRYOGENIC_PLANT, amount = 0.15)
        val quantum =
            production(
                quantumProcessorRecipe,
                Factory.ELECTROMAGNETIC_PLANT,
                material = fluoroketoneHot,
            )
        val feed =
            directFeed(
                optimizationResult(rail, quantum),
                logistics = calculator(),
            )

        assertEquals(emptyList(), feed.rows.filter { it.links.isNotEmpty() })

        // 0.6 quantum processors/s at 0.1 per electromagnetic-plant machine needs six machines, not
        // the two the five-times-larger fluoroketone result would suggest
        assertEquals(
            6,
            feed.rows
                .single { it.machines.first().recipe.recipe == quantumProcessorRecipe }
                .machines
                .size,
        )
    }

    @Test
    fun aTargetThatAnotherIncludedRecipeConsumesGetsOneRow() {
        val gearProduction = production(ironGearWheelRecipe)
        val beltProduction = production(transportBeltRecipe)
        val feed =
            directFeed(
                optimizationResult(gearProduction, beltProduction),
                logistics = calculator(),
            )

        // the belt recipe consumes gear, but the target row is the only gear row: the belted pass
        // must not add a second one
        assertEquals(
            1,
            feed.rows.count { row ->
                row.machines.any { it.recipe.recipe == ironGearWheelRecipe }
            },
        )
    }
}
