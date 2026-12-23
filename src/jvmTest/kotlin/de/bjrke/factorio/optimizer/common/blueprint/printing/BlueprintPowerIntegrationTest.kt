package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Pole coverage, pole networks and the neighbor list a blueprint needs to rebuild wires. */
class BlueprintPowerIntegrationTest : BaseGameCtxTest() {

    @Test
    fun realBlueprintsPowerEveryMachine() =
        assertTableOf(
            "advanced-circuit" to 1.0,
            "electronic-circuit" to 1.0,
            "logistic-science-pack" to 1.0,
            "processing-unit" to 1.0,
            "utility-science-pack" to 1.0,
            "lubricant" to 1.0,
            "petroleum-gas" to 50.0,
        ) { (target, scale) ->
            val layout = Layout(target, scale)
            assertAll(
                { assertEquals(emptyList(), layout.failures) },
            )
        }

    @Test
    fun assemblingMachine1UsesSmallPoles() {
        val factories = buildSet {
            addAll(FactoryConfig().defaults)
            remove(Factory.ASSEMBLING_MACHINE_3)
            add(Factory.ASSEMBLING_MACHINE_1)
        }
        val layout = Layout("advanced-circuit", factories = factories)
        val entities = layout.blueprint.entities

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertNotNull(
                    entities.firstOrNull {
                        it.name == PowerPole.SMALL_ELECTRIC_POLE.identifier
                    },
                    "no small electric pole",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    entities.filter { it.name == PowerPole.MEDIUM_ELECTRIC_POLE.identifier },
                )
            },
        )
    }

    /**
     * The reported early furnace URL: the merged fuel/ore belt leaves a column for the small pole.
     */
    @Test
    fun theReportedCopperPlateUrlPowersEveryInserter() {
        val layout = layoutFromUrl("http://localhost:8080/#/7.5/copper-plate/1CEFSXbfirt/1/1/10/-")

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
        )
    }

    /**
     * The reported Vulcanus heat-exchanger URL: two 5x5 foundries fill the straight line between
     * the main pole network and the east cluster, so the bridge has to detour over the free row
     * above.
     */
    @Test
    fun theReportedHeatExchangerUrlConnectsOnePoleNetwork() {
        val layout = layoutFromUrl("http://localhost:8080/#/0.5/heat-exchanger/CFLSbmrv/1/1/50/-")

        assertEquals(emptyList(), layout.failures)
    }

    /**
     * The reported splitter URLs: excluding copper ore does not change the blueprint because the
     * plan imports it either way. A one-ULP machine count used to draw a third band inserter and
     * move the poles.
     */
    @Test
    fun theReportedSplitterUrlsDrawTheSamePoles() {
        val ironOnly =
            layoutFromUrl("http://localhost:8080/#/1.8/splitter/CFSXbmr/1/1/10/iron-plate")
        val withCopperOre =
            layoutFromUrl(
                "http://localhost:8080/#/1.8/splitter/CFSXbmr/1/1/10/copper-ore,iron-plate",
            )

        assertAll(
            { assertEquals(emptyList(), ironOnly.failures) },
            { assertEquals(emptyList(), withCopperOre.failures) },
            { assertEquals(ironOnly.blueprint, withCopperOre.blueprint) },
        )
    }

    /**
     * A biochamber runs on nutrients instead of electricity, so its body needs no pole; the
     * surrounding inserters still do.
     */
    @Test
    fun glebaBiochambersDoNotNeedPower() {
        val layout = Layout("bioflux", surface = Surface.GLEBA)
        val machines = layout.machineEntities

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertNotNull(machines.firstOrNull(), "the biochamber row has no machines") },
            {
                assertEquals(
                    emptyList(),
                    machines.filter { it.isPowered },
                    "a biochamber body must not require a pole",
                )
            },
        )
    }

    @Test
    fun spacePlatformsHaveNoPoles() {
        val layout = Layout("space-science-pack", surface = Surface.SPACE)
        val entities = layout.blueprint.entities

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertNotNull(entities.firstOrNull(), "space platform blueprint has no entities") },
            {
                assertEquals(
                    emptyList(),
                    entities.filter { it.name.endsWith("electric-pole") },
                )
            },
        )
    }
}
