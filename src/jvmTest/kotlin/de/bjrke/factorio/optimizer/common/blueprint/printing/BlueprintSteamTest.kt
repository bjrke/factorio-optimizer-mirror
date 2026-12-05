package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.fluidRowPlan
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.steam
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The two steam machines: their chained water feed, their south steam lane and the surface-aware
 * boiler/heat exchanger choice.
 */
class BlueprintSteamTest : BaseGameCtxTest() {

    private val waterToSteam =
        Recipe(
            name = "water-to-steam",
            ingredients = mapOf(water to 6.0),
            result = mapOf(steam to 60.0),
            time = 1.0,
            categories = setOf(Category.BOILING),
        )

    /**
     * The boiler and heat exchanger chain their water through the west/east boxes: the first
     * machine gets one source marker, the following machines are fed by their touching neighbour,
     * and every machine drains its steam onto the south lane.
     */
    @Test
    fun chainedSteamMachinesShareOneWaterFeed() =
        assertTableOf(Factory.BOILER, Factory.HEAT_EXCHANGER) { factory ->
            val layout = Layout(fluidRowPlan(factory, waterToSteam, machines = 2.0))

            assertAll(
                { assertEquals(emptyList(), layout.failures) },
                { assertEquals(2, layout.machineEntities.count { it.name == factory.identifier }) },
                { assertEquals(1, layout.inputPipes.count { it.value == water }) },
                { assertEquals(2, layout.outputPipes.count { it.value == steam }) },
            )
        }

    /** The default steam target on Nauvis builds the boiler and drains its steam to the south. */
    @Test
    fun theDefaultSteamTargetBuildsTheBoiler() {
        val layout = Layout("steam")
        val boiler = layout.machineEntities.single { it.name == Factory.BOILER.identifier }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(SOUTH, layout.direction(boiler)) },
            { assertEquals(1, layout.inputPipes.count { it.value == water }) },
            { assertEquals(1, layout.outputPipes.count { it.value == steam }) },
        )
    }

    /** The same planet can select the heat exchanger; its heat supply is left to the player. */
    @Test
    fun aPlanetCanSelectTheHeatExchangerForSteam() {
        val config = FactoryConfig(spaceAge = true, surface = Surface.NAUVIS)
        val layout =
            Layout(
                "steam",
                factories = config.add(config.defaults, Factory.HEAT_EXCHANGER),
            )

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertEquals(
                    Factory.HEAT_EXCHANGER,
                    layout.machineEntities
                        .single { it.name == Factory.HEAT_EXCHANGER.identifier }
                        .factory,
                )
            },
            { assertEquals(1, layout.inputPipes.count { it.value == water }) },
            { assertEquals(1, layout.outputPipes.count { it.value == steam }) },
        )
    }

    /** Space offers only the heat exchanger, since a boiler is a burner. */
    @Test
    fun spaceBuildsSteamInAHeatExchanger() {
        val layout = Layout("steam", surface = Surface.SPACE)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertEquals(
                    Factory.HEAT_EXCHANGER,
                    layout.machineEntities
                        .single { it.name == Factory.HEAT_EXCHANGER.identifier }
                        .factory,
                )
            },
            { assertEquals(1, layout.outputPipes.count { it.value == steam }) },
        )
    }
}
