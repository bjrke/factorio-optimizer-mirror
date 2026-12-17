package de.bjrke.factorio.optimizer.common.blueprint.planning.band

import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.calculator
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperCableRecipe
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.engineUnitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.findProductionByRecipe
import de.bjrke.factorio.optimizer.common.fixtures.gear as gearMaterial
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateRecipe
import de.bjrke.factorio.optimizer.common.fixtures.optimizationResult
import de.bjrke.factorio.optimizer.common.fixtures.processingUnitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.quantumProcessor
import de.bjrke.factorio.optimizer.common.fixtures.quantumProcessorRecipe
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The arrangement search's pruning, the machine budget before it, and the cached ratio penalty. */
class BandSearchTest : BaseGameCtxTest() {

    private val logistics = calculator()

    /** A quantum processor labels its plant with the hot fluoroketone it also gives. */
    private fun quantumProduction() =
        production(
            quantumProcessorRecipe,
            Factory.ELECTROMAGNETIC_PLANT,
            material = quantumProcessor,
        )

    @Test
    fun anArrangedPlanCarriesItsRatioPenalty() {
        val circuit = production(electronicCircuitRecipe, amount = 4.0)
        val cable = production(copperCableRecipe, amount = 6.0)
        val context = DirectFeedContext(optimizationResult(circuit, cable), logistics = logistics)
        val plan = assertNotNull(context.arrange(context.candidateLinks()))

        // the 6:4 need is the exact 3:2 cycle, so the stored penalty is zero
        assertEquals(0.0, plan.ratioPenalty, TOLERANCE)
    }

    @Test
    fun aBandDoesNotMixFluidUsingElectromagneticRecipes() {
        val quantum = quantumProduction()
        val processing = production(processingUnitRecipe, Factory.ELECTROMAGNETIC_PLANT)
        val context =
            DirectFeedContext(optimizationResult(quantum, processing), logistics = logistics)

        assertNull(context.arrange(context.candidateLinks()))
    }

    @Test
    fun theFluidPlantPolicyCountsMachinesAndOtherFactories() {
        val optimizationResult =
            optimizationResult(
                quantumProduction(),
                production(processingUnitRecipe, Factory.ELECTROMAGNETIC_PLANT),
                production(advancedCircuitRecipe),
                production(copperCableRecipe, Factory.ELECTROMAGNETIC_PLANT),
                production(electronicCircuitRecipe, Factory.ELECTROMAGNETIC_PLANT),
            )
        val context = DirectFeedContext(optimizationResult, logistics = logistics)

        val quantum = optimizationResult.findProductionByRecipe(quantumProcessorRecipe).index
        val processing = optimizationResult.findProductionByRecipe(processingUnitRecipe).index
        val advanced = optimizationResult.findProductionByRecipe(advancedCircuitRecipe).index
        val cable = optimizationResult.findProductionByRecipe(copperCableRecipe).index
        val circuit = optimizationResult.findProductionByRecipe(electronicCircuitRecipe).index
        assertAll(
            {
                assertTrue(
                    context.mixesElectromagneticPlants(mapOf(quantum to 1.0, processing to 1.0)),
                    "two different fluid recipes cannot chain their side boxes",
                )
            },
            {
                assertTrue(
                    context.mixesElectromagneticPlants(mapOf(quantum to 5.0, advanced to 1.0)),
                    "one recipe needing several machines counts as several plants",
                )
            },
            {
                assertFalse(
                    context.mixesElectromagneticPlants(mapOf(quantum to 1.0, advanced to 1.0)),
                    "a lone plant may share the band with another factory",
                )
            },
            {
                assertFalse(
                    context.mixesElectromagneticPlants(mapOf(cable to 1.0, advanced to 1.0)),
                )
            },
            {
                assertFalse(
                    context.mixesElectromagneticPlants(
                        mapOf(cable to 1.0, circuit to 1.0, advanced to 1.0),
                    ),
                    "fluid-free plants may share the band with another factory",
                )
            },
            {
                assertFalse(
                    context.mixesElectromagneticPlants(mapOf(cable to 1.0, circuit to 1.0)),
                    "fluid-free plants never use the side boxes",
                )
            },
        )
    }

    @Test
    fun aProducerWithASolidAndAFluidResultLinksOnlyTheSolid() {
        // a separation recipe gives ice and ammonia; the consumer takes both, and only the solid
        // becomes a direct-feed link
        val producer =
            production(
                Recipe(
                    name = "plate-and-water",
                    ingredients = emptyMap(),
                    result = mapOf(ironPlate to 1.0, water to 1.0),
                    time = 1.0,
                    categories = setOf(Category.CRAFTING),
                ),
                material = ironPlate,
            )
        val consumer =
            production(
                Recipe(
                    name = "wet-gear",
                    ingredients = mapOf(ironPlate to 1.0, water to 1.0),
                    result = mapOf(gearMaterial to 1.0),
                    time = 1.0,
                    categories = setOf(Category.CRAFTING),
                ),
            )
        val result = optimizationResult(consumer, producer)
        val context = DirectFeedContext(result, logistics = logistics)
        val indexedProducer = result.findProductionByRecipe(producer.recipe.recipe)
        val indexedConsumer = result.findProductionByRecipe(consumer.recipe.recipe)
        val links = context.candidateLinks()
        val solid = context.feedLink(indexedProducer, indexedConsumer, ironPlate)
        val fluid = context.feedLink(indexedProducer, indexedConsumer, water)

        assertAll(
            { assertEquals(listOf(ironPlate), links.map { it.material }) },
            { assertEquals(solid, links.single()) },
            { assertEquals(ironPlate, solid.material) },
            { assertEquals(water, fluid.material) },
        )
    }

    @Test
    fun severalMachinesOfOneRecipeStillChain() {
        val result = optimizationResult(quantumProduction())
        val context = DirectFeedContext(result, logistics = logistics)
        val quantum = result.findProductionByRecipe(quantumProcessorRecipe).index

        assertFalse(
            context.mixesElectromagneticPlants(mapOf(quantum to 5.0)),
            "several machines of one recipe still chain",
        )
    }

    @Test
    fun aWindowThatCannotHitTheRatioCarriesItsPenalty() {
        // the consumer wants 1.2 producer machines; only a 5:4 window fits the machine budget,
        // so it overfeeds the link by 1/24 of the wanted ratio and pays half of that
        val wire = Material("wire")
        val gadget = Material("gadget")
        val producer =
            production(
                Recipe(
                    name = "make-wire",
                    ingredients = emptyMap(),
                    result = mapOf(wire to 1.0),
                    time = 1.0,
                    categories = setOf(Category.CRAFTING),
                ),
            )
        val consumer =
            production(
                Recipe(
                    name = "make-gadget",
                    ingredients = mapOf(wire to 1.2),
                    result = mapOf(gadget to 1.0),
                    time = 1.0,
                    categories = setOf(Category.CRAFTING),
                ),
                amount = 4.0,
            )
        val context =
            DirectFeedContext(optimizationResult(consumer, producer), logistics = logistics)
        val plan = assertNotNull(context.arrange(context.candidateLinks()))

        assertEquals(9, plan.machines.size)
        assertEquals(1.0 / 48.0, plan.ratioPenalty, TOLERANCE)
    }

    @Test
    fun arrangePicksTheShortestWindow() {
        val circuit = production(electronicCircuitRecipe, amount = 4.0)
        val cable = production(copperCableRecipe, amount = 6.0)
        val context = DirectFeedContext(optimizationResult(circuit, cable), logistics = logistics)
        val plan = assertNotNull(context.arrange(context.candidateLinks()))

        // 6 cable + 4 circuit is the shortest window; a longer valid window must not win
        assertEquals(10, plan.machines.size)
    }

    @Test
    fun arrangeRealizesEveryLinkAroundTheCycle() {
        // three recipes in a triangle: one link is only adjacent across the cycle's wrap boundary,
        // so the search must close the cycle before it accepts the arrangement
        val advanced = production(advancedCircuitRecipe)
        val circuit = production(electronicCircuitRecipe, amount = 4.0)
        val cable = production(copperCableRecipe, amount = 6.0)
        val context =
            DirectFeedContext(optimizationResult(advanced, circuit, cable), logistics = logistics)
        val links = context.candidateLinks()
        val plan = assertNotNull(context.arrange(links))

        assertEquals(
            emptyList(),
            links.filterNot { link -> plan.feeds.any { it.link == link } },
            links.toString(),
        )
    }

    @Test
    fun aSingleLinkGroupFillsItsTenMachineBudget() =
        assertTableOf(
            // 4 circuits need 6 cable machines, so the group's need is exactly the ten machines a
            // one-link band may build; a fraction more circuit no longer fits
            4.0 to true,
            4.4 to false,
        ) { (circuitAmount, expected) ->
            val result =
                optimizationResult(
                    production(electronicCircuitRecipe, amount = circuitAmount),
                    production(copperCableRecipe, amount = circuitAmount * 1.5),
                )
            val context = DirectFeedContext(result, logistics = logistics)
            val circuit = result.findProductionByRecipe(electronicCircuitRecipe)
            val cable = result.findProductionByRecipe(copperCableRecipe)

            assertEquals(
                expected,
                context.groupMayFit(listOf(context.feedLink(cable, circuit, copperCable))),
            )
        }

    @Test
    fun aTwoLinkGroupIsOneMachineShorter() =
        assertTableOf(
            // 6 engine units need one gear and two plate machines, so six, one and two machines
            // fill the nine a band of two links may build
            6.0 to true,
            // 7 engine units need ten machines: the same need a single link may build, which the
            // two-link budget rejects
            7.0 to false,
        ) { (engineAmount, expected) ->
            val result =
                optimizationResult(
                    production(engineUnitRecipe, amount = engineAmount),
                    production(ironGearWheelRecipe),
                    production(ironPlateRecipe),
                )
            val context = DirectFeedContext(result, logistics = logistics)
            val engine = result.findProductionByRecipe(engineUnitRecipe)
            val gear = result.findProductionByRecipe(ironGearWheelRecipe)
            val plate = result.findProductionByRecipe(ironPlateRecipe)
            val links =
                listOf(
                    context.feedLink(plate, gear, ironPlate),
                    context.feedLink(gear, engine, gearMaterial),
                )

            assertEquals(expected, context.groupMayFit(links))
        }

    @Test
    fun aLinkHoldingAnEqualCopyStillPairsByRecipeSlot() =
        assertTableOf(CopiedEndpoint.PRODUCER, CopiedEndpoint.CONSUMER, CopiedEndpoint.BOTH) {
            copied ->
            val cable = production(copperCableRecipe, amount = 6.0)
            val circuit = production(electronicCircuitRecipe, amount = 4.0)
            val result = optimizationResult(circuit, cable)
            val context = DirectFeedContext(result, logistics = logistics)
            val original =
                context.feedLink(
                    result.findProductionByRecipe(copperCableRecipe),
                    result.findProductionByRecipe(electronicCircuitRecipe),
                    copperCable,
                )
            // the link holds an equal copy of an endpoint, not the instance the context owns; an
            // identity match would never pair it with the canonical machine
            val copyLink =
                FeedLink(
                    if (copied == CopiedEndpoint.CONSUMER) original.producer
                    else FeedNode(context, original.producer.production.copy()),
                    if (copied == CopiedEndpoint.PRODUCER) original.consumer
                    else FeedNode(context, original.consumer.production.copy()),
                    original.material,
                )

            val plan = assertNotNull(context.arrange(listOf(copyLink)))

            assertContains(plan.feeds.map { it.link }, copyLink)
        }

    @Test
    fun aLinkHoldingAnUnequalCopyStillPairsByRecipeSlot() {
        val cable = production(copperCableRecipe, amount = 6.0)
        val circuit = production(electronicCircuitRecipe, amount = 4.0)
        val result = optimizationResult(circuit, cable)
        val context = DirectFeedContext(result, logistics = logistics)
        val original =
            context.feedLink(
                result.findProductionByRecipe(copperCableRecipe),
                result.findProductionByRecipe(electronicCircuitRecipe),
                copperCable,
            )
        // the belted pass copies a production with its own amount, so a copy can share the slot
        // but not be value-equal; a value match would miss the slot's machine
        val copyLink =
            FeedLink(
                FeedNode(context, original.producer.production.copy(amount = 7.0)),
                original.consumer,
                original.material,
            )

        val plan = assertNotNull(context.arrange(listOf(copyLink)))

        assertContains(plan.feeds.map { it.link }, copyLink)
    }

    @Test
    fun aMultiSolidProducerLinksOnlyItsConsumedProductAndKeepsTheByproductOnBelt() {
        val plate = Material("band-plate")
        val slag = Material("band-slag")
        val output = Material("band-output")
        val producerRecipe =
            syntheticRecipe("band-producer", emptyMap(), mapOf(plate to 2.0, slag to 1.0))
        val consumerRecipe =
            syntheticRecipe("band-consumer", mapOf(plate to 1.0), mapOf(output to 1.0))
        val result =
            optimizationResult(
                production(consumerRecipe, amount = 1.0),
                production(producerRecipe, amount = 1.0, material = plate),
            )
        val context = DirectFeedContext(result, logistics = logistics)
        val links = context.candidateLinks()
        val plan = assertNotNull(context.arrange(links))
        val needs = assertNotNull(context.groupNeeds(links))
        val producer = result.findProductionByRecipe(producerRecipe)
        val consumer = result.findProductionByRecipe(consumerRecipe)

        assertAll(
            { assertEquals(listOf(plate), links.map { it.material }) },
            {
                assertEquals(
                    setOf("band-producer", "band-consumer"),
                    plan.machines.mapTo(mutableSetOf()) { it.recipe.name },
                )
            },
            { assertEquals(setOf(plate), plan.feeds.mapTo(mutableSetOf()) { it.link.material }) },
            { assertEquals(1.25, plan.feeds.sumOf { it.flow }, TOLERANCE) },
            // the by-product leaves on a belt, so the producer keeps its plan machine need
            { assertEquals(1.0, needs.getValue(producer.index), TOLERANCE) },
            { assertEquals(1.0, needs.getValue(consumer.index), TOLERANCE) },
        )
    }

    @Test
    fun separateProductsUseSeparateCapacityBucketsWhileSameMaterialLinksShareThem() {
        val plate = Material("split-plate")
        val slag = Material("split-slag")
        val outA = Material("split-a")
        val outB = Material("split-b")
        val outC = Material("split-c")
        val producerRecipe =
            syntheticRecipe("two-out", emptyMap(), mapOf(plate to 1.0, slag to 1.0))
        val aRecipe = syntheticRecipe("take-plate", mapOf(plate to 1.0), mapOf(outA to 1.0))
        val bRecipe = syntheticRecipe("take-slag", mapOf(slag to 1.0), mapOf(outB to 1.0))
        val cRecipe = syntheticRecipe("take-plate-too", mapOf(plate to 1.0), mapOf(outC to 1.0))
        val result =
            optimizationResult(
                production(aRecipe, amount = 1.0),
                production(bRecipe, amount = 1.0),
                production(cRecipe, amount = 1.0),
                production(producerRecipe, amount = 1.0, material = plate),
            )
        val context = DirectFeedContext(result, logistics = logistics)
        val producer = result.findProductionByRecipe(producerRecipe)
        val a = result.findProductionByRecipe(aRecipe)
        val b = result.findProductionByRecipe(bRecipe)
        val c = result.findProductionByRecipe(cRecipe)
        val twoProducts =
            listOf(context.feedLink(producer, a, plate), context.feedLink(producer, b, slag))
        val sameMaterial =
            listOf(context.feedLink(producer, a, plate), context.feedLink(producer, c, plate))
        val productNeeds = assertNotNull(context.groupNeeds(twoProducts))
        val sameMaterialNeeds = assertNotNull(context.groupNeeds(sameMaterial))
        val plan = assertNotNull(context.arrange(twoProducts))

        assertAll(
            // one machine supplies one machine's worth of each independent product
            { assertEquals(1.0, productNeeds.getValue(producer.index), TOLERANCE) },
            // two links of plate add up: the shared bucket needs two producer machines
            { assertEquals(2.0, sameMaterialNeeds.getValue(producer.index), TOLERANCE) },
            {
                assertEquals(
                    setOf(plate, slag),
                    plan.feeds.mapTo(mutableSetOf()) { it.link.material },
                )
            },
            { assertEquals(1.25, plan.feeds.single { it.link.material == plate }.flow, TOLERANCE) },
            { assertEquals(1.25, plan.feeds.single { it.link.material == slag }.flow, TOLERANCE) },
        )
    }

    private fun syntheticRecipe(
        name: String,
        ingredients: Map<Material, Double>,
        result: Map<Material, Double>,
    ) =
        Recipe(
            name = name,
            ingredients = ingredients,
            result = result,
            time = 1.0,
            categories = setOf(Category.CRAFTING),
        )
}

/** Which endpoint of a link the copy test replaces with an equal copy. */
private enum class CopiedEndpoint {
    PRODUCER,
    CONSUMER,
    BOTH,
}
