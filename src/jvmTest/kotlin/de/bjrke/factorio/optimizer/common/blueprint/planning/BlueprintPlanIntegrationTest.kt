package de.bjrke.factorio.optimizer.common.blueprint.planning

import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.assertOneBeltSourcePerMaterial
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuit
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.crudeOil
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.lightOil
import de.bjrke.factorio.optimizer.common.fixtures.moltenIron
import de.bjrke.factorio.optimizer.common.fixtures.petroleum
import de.bjrke.factorio.optimizer.common.fixtures.recipes
import de.bjrke.factorio.optimizer.common.fixtures.stone
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.game.prototype.biochamberFuel
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTableOf
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.assertTimeoutPreemptively

/** Which recipes a real optimization result reduces to, and which materials it imports. */
class BlueprintPlanIntegrationTest : BaseGameCtxTest() {

    @Test
    fun advancedCircuitsBuildTheirPlasticAndCopperCable() {
        // plastic is a simple chemistry recipe, so it is built; its oil chain stays imported as
        // petroleum gas instead of planning an oil refinery
        val layout = Layout("advanced-circuit")
        val planned = layout.plan
        val categories = planned.recipes.flatMap { it.recipe.categories }.toSet()
        val sourceMaterials = planned.sources.map { it.material }
        val recipeNames = planned.recipes.map { it.recipe.name }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertContains(
                    recipeNames,
                    "plastic-bar",
                    "plastic should be built from the imported petroleum gas",
                )
            },
            {
                assertContains(
                    recipeNames,
                    "copper-cable",
                    "copper cable should be built",
                )
            },
            {
                assertContainsNot(
                    sourceMaterials,
                    copperCable,
                    "copper cable should not be imported",
                )
            },
            {
                assertContains(
                    recipeNames,
                    "copper-plate",
                    "copper plate should be built by the smelter",
                )
            },
            {
                assertContainsNot(
                    sourceMaterials,
                    copperPlate,
                    "copper plate should not be imported",
                )
            },
            { assertContains(sourceMaterials, petroleum, "plastic's fluid input is imported") },
            {
                assertEquals(
                    emptyList(),
                    categories.filter { it == Category.OIL_PROCESSING },
                    "the oil chain should be cut off, categories: $categories",
                )
            },
        )
    }

    @Test
    fun lubricantIsBuiltAndItsHeavyOilIsImported() {
        val layout = Layout("lubricant")
        val planned = layout.plan

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertContains(planned.recipes.map { it.recipe.name }, "lubricant") },
            {
                assertNotNull(
                    planned.sources.firstOrNull { it.material == heavyOil && it.fluid },
                    "sources: ${planned.sources.map { it.material }}",
                )
            },
        )
    }

    @Test
    fun aSolidFuelTargetStillImportsItsLightOil() {
        // only the light-oil solid-fuel recipe is planned, and its fluid input stays an import
        val layout = Layout("solid-fuel")
        val planned = layout.plan

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertContains(planned.sources.map { it.material }, lightOil) },
        )
    }

    /**
     * A fluid the surface cannot make is a target the planner can build: the unbarrel recipe is the
     * target row, and the fluid arrives as the solid barrel item that the row consumes.
     */
    @Test
    fun aFluidTargetIsBuiltByUnbarrellingItsBarrel() {
        val layout = Layout("crude-oil", surface = Surface.SPACE)
        val planned = layout.plan

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertContains(
                    planned.rows.flatMap { row -> row.machines }.map { it.recipe.name },
                    "empty-crude-oil-barrel",
                )
            },
            { assertContains(planned.sources.map { it.material }, Material("crude-oil-barrel")) },
            { assertContainsNot(planned.sources.map { it.material }, crudeOil) },
        )
    }

    @Test
    fun uranium235IsBuiltByProcessingNotKovarex() {
        // kovarex is discarded even as the target's producer; uranium-processing is the allowed way
        val layout = Layout("uranium-235")
        val planned = layout.plan
        val recipes = planned.recipes.map { it.recipe.name }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertContains(recipes, "uranium-processing") },
            { assertContainsNot(recipes, "kovarex-enrichment-process") },
        )
    }

    @Test
    fun nutrientsAreNotBredFromFish() {
        // both fish recipes are banned in the optimizer, so the real plan must not contain the
        // cycle
        val layout = Layout("nutrients")
        val recipes = layout.plan.recipes.map { it.recipe.name }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertContainsNot(recipes, "fish-breeding") },
            { assertContainsNot(recipes, "nutrients-from-fish") },
        )
    }

    @Test
    fun vulcanusStoneIsImported() {
        // stone is a byproduct of the molten-metal recipes, so it is not a buildable row: a
        // stone-brick plan imports it instead of running a lava foundry
        val layout = Layout("stone-brick", surface = Surface.VULCANUS)
        val planned = layout.plan

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertContainsNot(
                    planned.recipes.map { it.recipe.name },
                    "molten-copper-from-lava",
                )
            },
            { assertContains(planned.sources.map { it.material }, stone) },
        )
    }

    /**
     * The concrete and stone-brick foundry rows, the pipe and the silo share one mixed band, and
     * the band search's replan rejects the pipe seed that would pair the silo with the stone brick.
     * Growth swaps that seed out of its group, so it must not go back into the pool, or the
     * identical growth and rejection repeat forever.
     */
    @Test
    fun theVulcanusRocketSiloBandsItsConcreteInsteadOfRetryingARejectedSeed() {
        val layout =
            assertTimeoutPreemptively(Duration.ofSeconds(30)) {
                Layout("rocket-silo", surface = Surface.VULCANUS)
            }
        val band =
            layout.plan.rows.single { row ->
                row.machines.any { it.recipe.name == "concrete-from-molten-iron" }
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertEquals(
                    setOf(
                        "concrete-from-molten-iron",
                        "stone-brick",
                        "rocket-silo",
                        "casting-pipe",
                    ),
                    band.machines.mapTo(mutableSetOf()) { it.recipe.name },
                )
            },
        )
    }

    @Test
    fun rocketFuelUsesTheLightOilSolidFuelRecipe() {
        // only the light-oil recipe is planned, so solid fuel is built and light oil is the single
        // source instead of solid fuel being direct-fed from one of several producers
        val layout = Layout("rocket-fuel")
        val planned = layout.plan

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertContains(
                    planned.recipes.map { it.recipe.name },
                    "solid-fuel-from-light-oil",
                )
            },
            {
                assertContainsNot(
                    planned.recipes.map { it.recipe.name },
                    "solid-fuel-from-heavy-oil",
                )
            },
            {
                assertContainsNot(
                    planned.recipes.map { it.recipe.name },
                    "solid-fuel-from-petroleum-gas",
                )
            },
            {
                // the biochamber's pseudo fuel is an import of its own; the real solid-fuel chain
                // still has light oil as its single source
                assertEquals(
                    listOf(lightOil),
                    planned.sources
                        .map { it.material }
                        .filter { it != materialRegistry.biochamberFuel() },
                )
            },
        )
    }

    @Test
    fun aquiloSolidFuelUsesAmmonia() {
        // Aquilo is the one surface where the ammonia recipe replaces the oil-based source
        val layout = Layout("solid-fuel", surface = Surface.AQUILO)
        val planned = layout.plan

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertContains(
                    planned.recipes.map { it.recipe.name },
                    "solid-fuel-from-ammonia",
                )
            },
            {
                assertContainsNot(
                    planned.recipes.map { it.recipe.name },
                    "solid-fuel-from-light-oil",
                )
            },
            {
                assertContainsNot(
                    planned.recipes.map { it.recipe.name },
                    "solid-fuel-from-petroleum-gas",
                )
            },
        )
    }

    @Test
    fun theAquiloIcePlatformBuildsBothItsSolidAndFluidInputs() {
        // ammoniacal-solution-separation gives ice and ammonia, and ice-platform takes both; the
        // band links ice only instead of failing on two shared materials
        val layout =
            assertTimeoutPreemptively(Duration.ofSeconds(30)) {
                layoutFromUrl("http://localhost:8080/#/1/ice-platform/Sa/1/1/10/-")
            }
        val recipes = layout.plan.recipes.map { it.recipe.name }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertContains(recipes, "ammoniacal-solution-separation") },
            { assertContains(recipes, "ice-platform") },
        )
    }

    @Test
    fun anUnbuiltMultiOutputRecipeStillReportsItsFluidAsASource() {
        // molten-iron-from-lava yields stone as well; this plan does not consume the stone, so no
        // row is built for it, but the layout still imports its molten iron. The reported sources
        // must follow the rows that are actually built, not the optimizer's producer index.
        val layout = Layout("iron-plate", surface = Surface.VULCANUS)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertContains(layout.plan.sources.map { it.material }, moltenIron) },
            {
                assertContains(
                    layout.inputPipes.values,
                    moltenIron,
                    "the layout imports molten iron",
                )
            },
        )
    }

    @Test
    fun theReportedUtilityScienceUrlsKeepCircuitAsABandOutput() =
        assertTableOf(
            // the shared-product rule needs the circuit chain built, so this case keeps the
            // intermediate limit high instead of exercising the default limit
            "http://localhost:8080/#/1/utility-science-pack/CFSXbmr/1/1/50",
            "http://localhost:8080/#/0.66666/processing-unit/CFSXbmr/1/1/50",
        ) { url ->
            val layout = layoutFromUrl(url)
            val plan = layout.plan
            // a plain cable row may cover the advanced circuits: cable is no longer inserted in
            // two bands, so the second consumer gets a row of its own. The circuit must stay a
            // band output for the robot frames.
            val plainCircuit =
                plan.rows.filter { row ->
                    row.links.isEmpty() && row.machines.first().recipe.name == "electronic-circuit"
                }
            assertAll(
                { assertEquals(emptyList(), layout.failures, "$url failures: ${layout.failures}") },
                {
                    assertEquals(
                        emptyList(),
                        plainCircuit.map { it.machines.first().recipe.name },
                        "$url still has a plain circuit row",
                    )
                },
                {
                    // cable feeds circuit directly, and the circuit machines stay an output so the
                    // robot frames can draw them
                    assertTrue(
                        plan.rows.any { row ->
                            row.links.any { it.material == copperCable } &&
                                row.machines.any { it.recipe.name == "electronic-circuit" }
                        },
                        "$url has no cable-to-circuit band",
                    )
                },
                {
                    // processing units use sulfuric acid, so the band search keeps them out of
                    // any mixed electromagnetic-plant band; the advanced circuits arrive on a belt
                    assertEquals(
                        emptyList(),
                        plan.rows.filter { row ->
                            row.links.any { it.material == advancedCircuit }
                        },
                        "$url still bands advanced circuits into a fluid-using plant",
                    )
                },
                { assertContains(plan.beltMaterials, electronicCircuit) },
                { assertContainsNot(plan.sourceMaterials, electronicCircuit) },
                { assertContainsNot(plan.sourceMaterials, copperCable) },
                {
                    val built =
                        plan.rows
                            .flatMap { row ->
                                row.machines.flatMap { it.recipe.result.keys }
                            }
                            .toSet()
                    assertEquals(
                        emptyList(),
                        plan.sources.map { it.material }.filter { it in built },
                        "$url imports a material it builds",
                    )
                },
                { assertOneBeltSourcePerMaterial(plan) },
            )
        }

    @Test
    fun theReportedChemicalScienceUrlBuildsCableOnlyInSelfContainedBands() {
        val layout = layoutFromUrl("http://localhost:8080/#/1/chemical-science-pack/CFSXbmr/1/1")
        val plan = layout.plan
        val cableBands =
            plan.rows.filter { row ->
                row.links.isNotEmpty() && row.machines.any { copperCable in it.recipe.result.keys }
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures, layout.failures.toString()) },
            {
                assertTrue(
                    cableBands.isNotEmpty(),
                    "no band makes cable: ${plan.rows.map { it.machines.map { m -> m.recipe.name } }}",
                )
            },
            // a band may make cable now, but only when every machine that takes it is linked:
            // a cable band that had to keep a belt for another machine would still need a cable
            // row of its own, which is what the belt row used to be
            {
                assertEquals(
                    emptyList(),
                    cableBands
                        .filterNot { copperCable in it.fullyInternalInputs }
                        .map { band -> band.machines.map { it.recipe.name } },
                    "a cable band still needs a cable belt",
                )
            },
            // the plate/circuit band and the cable/circuit band insert every cable, so none is
            // belted or imported
            { assertContainsNot(plan.beltMaterials, copperCable) },
            { assertContainsNot(plan.sourceMaterials, copperCable) },
            { assertOneBeltSourcePerMaterial(plan) },
        )
    }

    @Test
    fun theReportedLogisticSciencePackUrlBuildsNoRedundantFactory() {
        val layout = layoutFromUrl("http://localhost:8080/#/2.5/logistic-science-pack/CFSXbmr/1/1")
        val plan = layout.plan
        val machines = plan.rows.flatMap { it.machines }.groupingBy { it.recipe.name }.eachCount()
        val foundryBand =
            plan.rows.single { row ->
                row.machines.any { it.factory == Factory.FOUNDRY }
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertOneBeltSourcePerMaterial(plan) },
            // Every band is now mixed: copper plate comes straight from the smelters into the
            // cable plants, the gear machine inserts into the inserter, and the foundry casting
            // transport belts takes its plate from the two furnaces beside it. Only the science
            // row's own gear and plate still arrive on belts, so one plain gear row and nine
            // plain plate furnaces are built next to the two banded ones; no second cable,
            // circuit, inserter or belt factory is planned.
            {
                assertEquals(
                    mapOf(
                        "copper-cable" to 3,
                        "electronic-circuit" to 3,
                        "iron-gear-wheel" to 2,
                        "inserter" to 1,
                        "transport-belt" to 1,
                        "logistic-science-pack" to 9,
                        "copper-plate" to 3,
                        "iron-plate" to 11,
                    ),
                    machines,
                )
            },
            // the foundry band inserts its plate from the furnaces, so its row keeps no plate belt
            {
                assertEquals(
                    setOf(Factory.FOUNDRY, Factory.ELECTRIC_FURNACE),
                    foundryBand.machines.mapTo(mutableSetOf()) { it.factory },
                )
            },
            {
                assertEquals(
                    setOf(ironPlate),
                    foundryBand.links.mapTo(mutableSetOf()) { it.material },
                )
            },
            { assertTrue(ironPlate in foundryBand.fullyInternalInputs) },
        )
    }
}
