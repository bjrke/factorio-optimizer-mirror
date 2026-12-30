package de.bjrke.factorio.optimizer.common.game.prototype

import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTable
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FactoryTest {

    private val base = FactoryConfig(spaceAge = false)
    private val spaceAge = FactoryConfig(spaceAge = true)
    private val space = FactoryConfig(spaceAge = true, surface = Surface.SPACE)
    private val vulcanus = FactoryConfig(spaceAge = true, surface = Surface.VULCANUS)

    private val spaceAgeOnlyFactories =
        listOf(
            Factory.FOUNDRY,
            Factory.CRYOGENIC_PLANT,
            Factory.ELECTROMAGNETIC_PLANT,
            Factory.BIOCHAMBER,
            Factory.CRUSHER,
            Factory.ASTEROID_COLLECTOR,
            Factory.CAPTIVE_BITER_SPAWNER,
            Factory.BIG_MINING_DRILL,
            Factory.AGRICULTURAL_TOWER,
            Factory.SPOILING,
        )

    private val baseAlwaysOnFactories =
        listOf(
            Factory.NO_FACTORY,
            Factory.PUMPJACK,
            Factory.OFFSHORE_PUMP,
            Factory.OIL_REFINERY,
            Factory.CHEMICAL_PLANT,
            Factory.CENTRIFUGE,
            Factory.ROCKET_SILO,
        )

    private val spaceAgeAlwaysOnFactories =
        listOf(
            Factory.CRUSHER,
            Factory.ASTEROID_COLLECTOR,
            Factory.CENTRIFUGE,
            Factory.CAPTIVE_BITER_SPAWNER,
            Factory.AGRICULTURAL_TOWER,
            Factory.SPOILING,
            Factory.ROCKET_SILO,
        )

    private val specialtyBonuses =
        mapOf(
            Factory.FOUNDRY to 0.5,
            Factory.ELECTROMAGNETIC_PLANT to 0.5,
            Factory.BIOCHAMBER to 0.5,
            // the cryogenic plant has no bonus but should still be preferred
            Factory.CRYOGENIC_PLANT to 0.0,
        )

    @Test
    fun defaultSelectsElectricMiningDrillOnly() =
        assertTableOf(
            Factory.ELECTRIC_MINING_DRILL to true,
            Factory.BURNER_MINING_DRILL to false,
            Factory.BIG_MINING_DRILL to false,
        ) { (factory, included) ->
            assertEquals(included, factory in base.defaults, "$factory")
        }

    @Test
    fun selectingAMinerDeselectsTheOthers() {
        val selected = base.add(base.defaults, Factory.BURNER_MINING_DRILL)
        assertTableOf(
            Factory.BURNER_MINING_DRILL to true,
            Factory.ELECTRIC_MINING_DRILL to false,
            Factory.BIG_MINING_DRILL to false,
        ) { (factory, included) ->
            assertEquals(included, factory in selected, "$factory")
        }
    }

    @Test
    fun removingAMinerLeavesNoMiner() {
        val removed = base.remove(base.defaults, Factory.ELECTRIC_MINING_DRILL)
        val miners =
            listOf(
                Factory.BURNER_MINING_DRILL,
                Factory.ELECTRIC_MINING_DRILL,
                Factory.BIG_MINING_DRILL,
            )
        assertEquals(emptyList(), removed.filter { it in miners })
    }

    private fun defaultUrl(spaceAge: Boolean) =
        FactoryConfig.encodeStored(FactoryConfig.storedDefaults(spaceAge))

    @Test
    fun urlRoundTrip() =
        assertTable(listOf(base, spaceAge)) { config ->
            assertEquals(
                config.defaults,
                config.fromUrl(defaultUrl(config.spaceAge)),
            )
        }

    @Test
    fun urlDecodingIgnoresTheSurfaceBeltAndFlagCodes() =
        assertTable(listOf(base, spaceAge)) { config ->
            assertEquals(
                config.defaults,
                config.fromUrl(defaultUrl(config.spaceAge) + "opteySL"),
            )
        }

    @Test
    fun urlRoundTripKeepsAlwaysEnabledFactories() {
        val decoded = base.fromUrl(defaultUrl(spaceAge = false))
        assertTableOf(Factory.PUMPJACK, Factory.OFFSHORE_PUMP) { factory ->
            assertContains(decoded, factory)
        }
    }

    @Test
    fun groupDefaultsAreNotEncoded() {
        assertAll(
            // the assembler-3, electric furnace and electric mining drill hold no codes, so the
            // base-game defaults encode to the empty string
            { assertEquals("", defaultUrl(spaceAge = false)) },
            // with Space Age only the independently toggled machines remain in the parameter
            {
                assertEquals(
                    spaceAge.singles.mapNotNull { it.code }.sorted().joinToString(""),
                    defaultUrl(spaceAge = true),
                )
            },
        )
    }

    @Test
    fun absentSelectionTurnsOnTheDefaultMachines() =
        assertTableOf(
            base to null,
            base to "",
            spaceAge to null,
            spaceAge to "",
        ) { (config, selection) ->
            assertEquals(config.defaults, config.fromUrl(selection))
        }

    @Test
    fun aSelectionWithoutAMachinesCodeTurnsItOff() =
        // Space Age on but no factory code: the independently toggled machines are all off
        assertEquals(spaceAge.defaults - spaceAge.singles, spaceAge.fromUrl("S"))

    @Test
    fun rocketSiloIsAlwaysOnInBothGames() =
        assertTable(listOf(base, spaceAge)) { config ->
            assertAll(
                { assertContains(config.available, Factory.ROCKET_SILO) },
                { assertContains(config.defaults, Factory.ROCKET_SILO) },
                { assertContains(config.alwaysEnabled, Factory.ROCKET_SILO) },
                { assertContainsNot(config.singles, Factory.ROCKET_SILO) },
                {
                    assertEquals(
                        config.defaults,
                        config.remove(config.defaults, Factory.ROCKET_SILO),
                    )
                },
            )
        }

    @Test
    fun scienceLabIsAlwaysOn() =
        assertAll(
            { assertContains(base.available, Factory.SCIENCE_LAB) },
            { assertContains(spaceAge.available, Factory.SCIENCE_LAB) },
            { assertContains(base.defaults, Factory.SCIENCE_LAB) },
            { assertContains(spaceAge.defaults, Factory.SCIENCE_LAB) },
            { assertContainsNot(base.singles, Factory.SCIENCE_LAB) },
            { assertContainsNot(spaceAge.singles, Factory.SCIENCE_LAB) },
        )

    /**
     * The boiler and heat exchanger are a mutually exclusive, surface-aware steam machine group.
     */
    @Test
    fun theSteamMachineGroupFollowsTheSurface() =
        assertAll(
            { assertContains(base.defaults, Factory.BOILER) },
            { assertContains(base.available, Factory.HEAT_EXCHANGER) },
            { assertContainsNot(base.defaults, Factory.HEAT_EXCHANGER) },
            { assertContains(space.defaults, Factory.HEAT_EXCHANGER) },
            { assertContainsNot(space.available, Factory.BOILER) },
            { assertContainsNot(space.defaults, Factory.BOILER) },
            { assertContainsNot(vulcanus.available, Factory.BOILER) },
            { assertContainsNot(vulcanus.available, Factory.HEAT_EXCHANGER) },
        )

    /** A space platform has no atmosphere, so no burner device can be placed there. */
    @Test
    fun spaceExcludesBurnerMachines() =
        assertAll(
            { assertContainsNot(space.available, Factory.STONE_FURNACE) },
            { assertContainsNot(space.available, Factory.STEEL_FURNACE) },
            { assertContainsNot(space.available, Factory.BURNER_MINING_DRILL) },
            { assertContainsNot(space.available, Factory.BOILER) },
            { assertContains(space.available, Factory.ELECTRIC_FURNACE) },
            { assertContains(space.available, Factory.HEAT_EXCHANGER) },
        )

    @Test
    fun theSteamMachineGroupIsMutuallyExclusive() {
        val withHeatExchanger = spaceAge.add(spaceAge.defaults, Factory.HEAT_EXCHANGER)
        val withBoiler = spaceAge.add(withHeatExchanger, Factory.BOILER)

        assertAll(
            { assertContains(withHeatExchanger, Factory.HEAT_EXCHANGER) },
            { assertContainsNot(withHeatExchanger, Factory.BOILER) },
            { assertContains(withBoiler, Factory.BOILER) },
            { assertContainsNot(withBoiler, Factory.HEAT_EXCHANGER) },
        )
    }

    @Test
    fun theHeatExchangerSelectionRoundTripsOnAPlanet() {
        val selected = spaceAge.add(spaceAge.defaults, Factory.HEAT_EXCHANGER)
        val encoded = FactoryConfig.encodeStored(selected)

        assertAll(
            { assertContains(encoded, "h") },
            { assertEquals(selected, spaceAge.fromUrl(encoded)) },
            {
                assertEquals(
                    space.defaults,
                    space.fromUrl(FactoryConfig.encodeStored(FactoryConfig.storedDefaults(true))),
                )
            },
        )
    }

    @Test
    fun spaceAgeMachinesAreHiddenWithoutSpaceAge() =
        assertTable(spaceAgeOnlyFactories) { factory ->
            assertContainsNot(base.available, factory)
        }

    @Test
    fun spaceAgeMachinesAreAvailableWithSpaceAge() =
        assertTable(spaceAgeOnlyFactories) { factory ->
            assertContains(spaceAge.available, factory)
        }

    @Test
    fun recyclerIsSpaceAgeOnly() =
        assertAll(
            { assertContainsNot(base.available, Factory.RECYCLER) },
            { assertContains(spaceAge.available, Factory.RECYCLER) },
        )

    @Test
    fun alwaysEnabledMachinesAreSelectedByDefault() =
        assertTable(baseAlwaysOnFactories) { factory ->
            assertContains(base.defaults, factory)
        }

    @Test
    fun alwaysEnabledMachinesAreNotSingles() =
        assertTable(baseAlwaysOnFactories) { factory ->
            assertContainsNot(base.singles, factory)
        }

    @Test
    fun alwaysEnabledMachinesCannotBeRemoved() =
        assertTable(baseAlwaysOnFactories) { factory ->
            assertEquals(base.defaults, base.remove(base.defaults, factory), "$factory")
        }

    @Test
    fun spaceAgeAlwaysEnabledMachinesAreSelectedByDefault() =
        assertTable(spaceAgeAlwaysOnFactories) { factory ->
            assertContains(spaceAge.defaults, factory)
        }

    @Test
    fun spaceAgeAlwaysEnabledMachinesAreNotSingles() =
        assertTable(spaceAgeAlwaysOnFactories) { factory ->
            assertContainsNot(spaceAge.singles, factory)
        }

    @Test
    fun spaceAgeAlwaysEnabledMachinesCannotBeRemoved() =
        assertTable(spaceAgeAlwaysOnFactories) { factory ->
            assertEquals(spaceAge.defaults, spaceAge.remove(spaceAge.defaults, factory), "$factory")
        }

    @Test
    fun groupsHaveExactlyOneSelected() =
        assertTable(listOf(base, spaceAge)) { config ->
            assertTable(config.groups) { group ->
                assertEquals(1, group.count { it in config.defaults }, "group $group")
            }
        }

    @Test
    fun groupMembersAreNotSingles() =
        assertTable(listOf(base, spaceAge)) { config ->
            assertEquals(emptyList(), config.groups.flatten().filter { it in config.singles })
        }

    @Test
    fun singlesAreNotGroupMembers() =
        assertTable(listOf(base, spaceAge)) { config ->
            val groups = config.groups.flatten()
            assertEquals(emptyList(), config.singles.filter { it in groups }, "$config")
        }

    @Test
    fun specialtyMachinesHaveProductivity() =
        assertTable(specialtyBonuses.entries) { (factory, productivity) ->
            assertEquals(productivity, factory.productivity, "$factory")
        }

    @Test
    fun specialtyMachinesArePreferred() =
        assertTable(specialtyBonuses.keys) { factory ->
            assertTrue(factory.preferred, "$factory")
        }

    @Test
    fun regularMachinesHaveNoProductivityAndAreNotPreferred() =
        assertAll(
            { assertFalse(Factory.ELECTRIC_FURNACE.preferred) },
            { assertFalse(Factory.ASSEMBLING_MACHINE_3.preferred) },
            { assertEquals(0.0, Factory.ELECTRIC_FURNACE.productivity) },
        )

    @Test
    fun specialtyMachinesMatchGameCategories() =
        assertTableOf(
            Factory.FOUNDRY to setOf(Category.METALLURGY),
            Factory.ELECTROMAGNETIC_PLANT to setOf(Category.ELECTROMAGNETICS),
            Factory.CRYOGENIC_PLANT to setOf(Category.CRYOGENICS),
            Factory.BIOCHAMBER to setOf(Category.ORGANIC),
        ) { (factory, categories) ->
            assertEquals(categories, factory.categories, "$factory")
        }

    @Test
    fun specialtyMachinesMatchGameSpeeds() =
        assertTableOf(
            Factory.FOUNDRY to 4.0,
            Factory.ELECTROMAGNETIC_PLANT to 2.0,
            Factory.CRYOGENIC_PLANT to 2.0,
            Factory.BIOCHAMBER to 2.0,
        ) { (factory, speed) ->
            assertEquals(speed, factory.speed, "$factory")
        }

    @Test
    fun drillsAndRecyclerOutputDirectly() =
        assertTable(
            listOf(
                Factory.BURNER_MINING_DRILL,
                Factory.ELECTRIC_MINING_DRILL,
                Factory.BIG_MINING_DRILL,
                Factory.RECYCLER,
            ),
        ) { factory ->
            assertTrue(factory.outputsDirectly, "$factory")
        }

    /** The furnaces burn the surface's combustible fuel; the biochamber consumes nutrients. */
    @Test
    fun fuelKindsFollowTheMachine() =
        assertTable(Factory.entries) { factory ->
            val expected =
                when (factory) {
                    Factory.STONE_FURNACE,
                    Factory.STEEL_FURNACE,
                    Factory.BOILER -> FactoryFuel.BURNING
                    Factory.BIOCHAMBER -> FactoryFuel.NUTRIENTS
                    else -> null
                }
            assertEquals(expected, factory.fuel, "$factory")
        }

    /** Machines that run on fuel or their own process need no power pole. */
    @Test
    fun onlyUnpoweredMachinesRunWithoutPower() =
        assertTable(Factory.entries) { factory ->
            assertEquals(factory !in unpoweredMachines, factory.needsPower, "$factory")
        }

    private val unpoweredMachines =
        setOf(
            Factory.STONE_FURNACE,
            Factory.STEEL_FURNACE,
            Factory.BOILER,
            Factory.HEAT_EXCHANGER,
            Factory.BIOCHAMBER,
            Factory.CAPTIVE_BITER_SPAWNER,
            Factory.BURNER_MINING_DRILL,
            Factory.SPOILING,
        )

    @Test
    fun onlyTheBigMiningDrillAndTheRecyclerStackTheirOutput() =
        assertTable(Factory.entries) { factory ->
            assertEquals(
                factory in setOf(Factory.BIG_MINING_DRILL, Factory.RECYCLER),
                factory.stacksOnBelt,
                "$factory",
            )
        }

    @Test
    fun enablingSpaceAgeAddsDefaultSinglesWithoutReplacingBaseGroupChoices() {
        val baseChoice =
            FactoryConfig.storedDefaults(false) - Factory.BIG_MINING_DRILL +
                Factory.ELECTRIC_MINING_DRILL
        val enabled = FactoryConfig(true).addDefaultSingles(baseChoice)

        assertAll(
            { assertContains(enabled, Factory.ELECTRIC_MINING_DRILL) },
            { assertContainsNot(enabled, Factory.BIG_MINING_DRILL) },
            { assertContains(enabled, Factory.RECYCLER) },
            {
                assertEquals(
                    FactoryConfig.storedDefaults(true),
                    FactoryConfig(true).addDefaultSingles(FactoryConfig.storedDefaults(false)),
                )
            },
        )
    }

    @Test
    fun choosingAnAvailableMinerInBaseReplacesTheStoredBigMiningDrill() {
        val stored = FactoryConfig.storedDefaults(false)
        val chosen = base.add(stored, Factory.BURNER_MINING_DRILL)

        assertAll(
            { assertContains(chosen, Factory.BURNER_MINING_DRILL) },
            { assertContainsNot(chosen, Factory.BIG_MINING_DRILL) },
            { assertContains(spaceAge.resolveStored(chosen), Factory.BURNER_MINING_DRILL) },
        )
    }
}
