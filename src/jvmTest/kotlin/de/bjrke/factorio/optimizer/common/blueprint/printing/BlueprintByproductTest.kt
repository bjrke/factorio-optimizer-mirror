package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.planning.blueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlanResult
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.blueprint.printing.json.toJson
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.jelly
import de.bjrke.factorio.optimizer.common.fixtures.recipes
import de.bjrke.factorio.optimizer.common.fixtures.uranium235
import de.bjrke.factorio.optimizer.common.fixtures.uranium238
import de.bjrke.factorio.optimizer.common.fixtures.yumakoMash
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculator
import de.bjrke.factorio.optimizer.common.game.prototype.MAX_INTERMEDIATE_LIMIT
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.optimize.Optimizer
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** Multi-solid recipes on Gleba and in uranium processing: by-products, filters and sinks. */
class BlueprintByproductTest : BaseGameCtxTest() {

    @Test
    fun biofluxUrlBuildsItsProcessingRowsAndExportsSeedSinks() {
        val layout = layoutFromUrl("http://localhost:8080/#/2.4/bioflux/CFSbgmr/1/1/10/-")
        val planned = layout.plan
        val recipeNames = planned.recipes.map { it.recipe.name }
        val seed = Material("yumako-seed")
        val jellynutSeed = Material("jellynut-seed")
        val markers = layout.entities.filterIsInstance<MarkerEntity>()
        val seedInserters =
            layout.entities.filterIsInstance<InserterEntity>().filter {
                seed in it.materials || jellynutSeed in it.materials
            }
        val json = layout.blueprint.toJson()

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            {
                assertEquals(
                    emptyList(),
                    listOf("yumako-processing", "jellynut-processing", "bioflux").filterNot {
                        it in recipeNames
                    },
                )
            },
            { assertContains(planned.beltMaterials, yumakoMash) },
            // jelly may be direct-fed into bioflux instead of riding a belt, but stays in the plan
            {
                assertNotNull(
                    planned.rows.firstOrNull { row ->
                        jelly in row.beltMaterials || row.links.any { it.material == jelly }
                    },
                    "jelly is neither belted nor directly fed",
                )
            },
            { assertContainsNot(planned.sources.map { it.material }, yumakoMash) },
            { assertContainsNot(planned.sources.map { it.material }, jelly) },
            { assertContains(planned.solidSinks, seed) },
            { assertContains(planned.solidSinks, jellynutSeed) },
            { assertConnectorLabels(listOf(seed, jellynutSeed), markers) },
            { assertNotNull(seedInserters.firstOrNull(), "no seed inserters") },
            {
                assertEquals(
                    emptyList(),
                    seedInserters.filter { it.filters.isEmpty() },
                    seedInserters.toString(),
                )
            },
            {
                assertContains(
                    json,
                    "\"filters\":[{\"index\":1,\"name\":\"yumako-seed\",\"quality\":\"normal\"," +
                        "\"comparator\":\"=\",\"count\":1}],\"use_filters\":true",
                    message = json,
                )
            },
        )
    }

    private fun assertConnectorLabels(
        materials: List<Material>,
        markers: List<MarkerEntity>,
    ) =
        assertTableOf(*materials.toTypedArray()) { material ->
            assertNotNull(
                markers.firstOrNull { it.signal.material == material },
                "no ${material.name} connector label",
            )
        }

    @Test
    fun glebaExplosiveRocketRoutesItsSulfurPastTheSpoilingBand() {
        val layout = layoutFromUrl("http://localhost:8080/#/1.0/explosive-rocket/CFLSbgmr/1/1/50/-")

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
        )
    }

    @Test
    fun glebaCarbonFiberPlansItsYumakoProcessingRow() {
        val layout = layoutFromUrl("http://localhost:8080/#/1.0/carbon-fiber/CFLSbgmr/1/1/50/-")
        val recipeNames = layout.plan.recipes.map { it.recipe.name }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            {
                assertEquals(
                    emptyList(),
                    listOf("carbon-fiber", "yumako-processing").filterNot { it in recipeNames },
                )
            },
        )
    }

    @Test
    fun uranium235TargetGetsFilteredOutputBeltsAndByproductSink() {
        val layout = Layout("uranium-235")
        val markers = layout.entities.filterIsInstance<MarkerEntity>()
        val outputInserters =
            layout.entities.filterIsInstance<InserterEntity>().filter {
                uranium235 in it.materials || uranium238 in it.materials
            }
        val filters = outputInserters.map { it.filters }.toSet()

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            {
                assertEquals(
                    emptyList(),
                    listOf(uranium235, uranium238).filterNot { it in layout.plan.solidSinks },
                )
            },
            { assertEquals(setOf(setOf(uranium235), setOf(uranium238)), filters) },
            {
                assertNotNull(
                    markers.firstOrNull { it.signal.material == uranium235 },
                    "no uranium-235 connector label",
                )
            },
            {
                assertNotNull(
                    markers.firstOrNull { it.signal.material == uranium238 },
                    "no uranium-238 connector label",
                )
            },
        )
    }

    @Test
    fun aFulgoraRecyclingTargetWithMultipleSolidResultsIsUnavailable() {
        val parsed = forSurface(Surface.FULGORA)
        val result =
            Optimizer(
                parsed,
                FactoryConfig(spaceAge = true, surface = Surface.FULGORA).defaults,
                MAX_INTERMEDIATE_LIMIT,
            )[Material("iron-plate")]
        val outcome = blueprintPlan(result, LogisticsCalculator(parsed.logistics))
        val unavailable = assertIs<BlueprintPlanResult.Unavailable>(outcome)

        assertContains(unavailable.reason, "iron-plate")
    }
}
