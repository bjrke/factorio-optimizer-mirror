package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.coal
import de.bjrke.factorio.optimizer.common.fixtures.copperOre
import de.bjrke.factorio.optimizer.common.fixtures.rocketFuel
import de.bjrke.factorio.optimizer.common.fixtures.solidFuel
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A burner furnace needs a second solid input, and the plan pays for it: the fuel becomes a
 * material the layout feeds, whether the surface imports it (coal on Nauvis) or builds it (solid
 * fuel from ammonia on Aquilo, rocket fuel from jelly on Gleba).
 */
class BlueprintFurnaceFuelTest : BaseGameCtxTest() {

    private val stoneFurnace: Set<Factory> =
        FactoryConfig().let { config -> config.add(config.defaults, Factory.STONE_FURNACE) }

    /**
     * Early-game choices: a stone furnace and assembling machine 1, so the blueprint uses small
     * poles.
     */
    private val earlyFurnace: Set<Factory> =
        FactoryConfig().let { config ->
            config.add(
                config.add(config.defaults, Factory.STONE_FURNACE),
                Factory.ASSEMBLING_MACHINE_1,
            )
        }

    /** The solid materials the layout's belts carry, mixed lanes included. */
    private fun Layout.belted(): List<Material> = beltLoads.values.flatMap { it.materials }

    private fun Layout.furnaceIngredients(): Set<Material> =
        plan.rows.flatMap { row -> row.machines }.flatMap { it.recipe.ingredients.keys }.toSet()

    @Test
    fun aStoneFurnaceRowIsFedWithImportedCoal() {
        val layout = Layout("iron-plate", factories = stoneFurnace)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertContains(layout.plan.sources.map { it.material }, coal) },
            { assertContains(layout.belted(), coal) },
            { assertContains(layout.furnaceIngredients(), coal) },
        )
    }

    /**
     * Fuel and ore share one belt, one per lane, so the furnace row keeps a column for its pole.
     */
    @Test
    fun anEarlyStoneFurnaceSharesTheOreBeltWithItsFuel() {
        val layout = Layout("copper-plate", scale = 7.5, factories = earlyFurnace)
        val mixed =
            layout.entities.filterIsInstance<BeltEntity>().filter {
                it.load.materials == setOf(copperOre, coal)
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertTrue(mixed.isNotEmpty(), "fuel and ore do not share a belt") },
        )
    }

    /**
     * On Aquilo the cryogenic plant builds the furnace's solid fuel from ammonia and inserts it
     * straight into the furnaces of its band, so the fuel never needs a belt or a source.
     */
    @Test
    fun aquiloDirectFeedsTheSolidFuelItsFurnaceBurns() {
        val layout = Layout("iron-plate", surface = Surface.AQUILO, factories = stoneFurnace)
        val furnaceBand =
            layout.plan.rows.single { row ->
                row.links.any { it.material == solidFuel }
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertContains(
                    furnaceBand.machines.map { it.recipe.name },
                    "solid-fuel-from-ammonia",
                )
            },
            { assertContains(furnaceBand.fullyInternalInputs, solidFuel) },
            { assertContainsNot(layout.plan.beltMaterials, solidFuel) },
            { assertEquals(emptyList(), layout.plan.sources.filter { it.material == solidFuel }) },
        )
    }

    /**
     * Counting the biochamber's nutrient fuel makes importing rocket fuel cheaper than building the
     * jelly chain, so the furnace fuel comes from a source. It is still the surface's rocket fuel,
     * and it is still a solid the layout feeds.
     */
    @Test
    fun glebaFeedsTheRocketFuelItsFurnaceBurns() {
        val layout = Layout("iron-plate", surface = Surface.GLEBA, factories = stoneFurnace)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertContains(layout.plan.sources.map { it.material }, rocketFuel) },
            { assertContains(layout.belted(), rocketFuel) },
            { assertContains(layout.furnaceIngredients(), rocketFuel) },
        )
    }
}
