package de.bjrke.factorio.optimizer.common.blueprint.planning.band

import de.bjrke.factorio.optimizer.common.blueprint.planning.failingBandGroups
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.plannedMachines
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuit
import de.bjrke.factorio.optimizer.common.fixtures.advancedCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.calculator
import de.bjrke.factorio.optimizer.common.fixtures.castingIronRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperCableRecipe
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.findProductionByRecipe
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironOreMiningRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateSmeltingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.optimizationResult
import de.bjrke.factorio.optimizer.common.fixtures.plasticBarRecipe
import de.bjrke.factorio.optimizer.common.fixtures.processingUnit
import de.bjrke.factorio.optimizer.common.fixtures.processingUnitRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.rocketFuelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.solidFuelFromLightOilRecipe
import de.bjrke.factorio.optimizer.common.fixtures.solidFuelFromPetroleumGasRecipe
import de.bjrke.factorio.optimizer.common.fixtures.transportBeltRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTable
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Every recipe in row order; a recipe may appear once per row. */
private val DirectFeed.recipes
    get() = rows.flatMap { it.productions }.map { it.recipe.recipe }

/** The direct-feed bands among the rows. */
private val DirectFeed.bands
    get() = rows.filter { it.links.isNotEmpty() }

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

class DirectFeedTest : BaseGameCtxTest() {

    private val logistics = calculator()

    @Test
    fun aPreferredCycleAllowsOverfeedAndPenalizesUnderfeed() =
        assertTable(
            listOf<Pair<Double, CycleRatio?>>(
                // overfeed is allowed; an underfed pattern loses to an exact or overfed one but is
                // not rejected here. Actual feasibility is decided by the plan-rate window.
                0.8 to CycleRatio(1, 1),
                1.0 to CycleRatio(1, 1),
                1.05 to CycleRatio(1, 1),
                1.1 to CycleRatio(3, 2),
                1.5 to CycleRatio(3, 2),
                2.0 to CycleRatio(2, 1),
                0.5 to CycleRatio(1, 2),
                20.0 to CycleRatio(5, 1),
                0.05 to CycleRatio(1, 5),
                0.66 to CycleRatio(2, 3),
            ),
        ) { (ratio, expected) ->
            assertEquals(expected, cycleRatio(ratio))
        }

    @Test
    fun anExactRatioHasNoCyclePenalty() =
        assertTable(
            listOf(1.0, 1.5, 2.0, 0.5),
        ) { ratio ->
            assertEquals(0.0, cyclePenalty(ratio), TOLERANCE)
        }

    @Test
    fun perMachineRatesFollowTheRecipeAndTheProductivity() {
        val machine = production(ironPlateRecipe, speed = 2.0, productivity = 0.5)

        assertAll(
            { assertEquals(2.0, machine.inputPerMachine(ironOre), TOLERANCE) },
            // the productivity bonus is what a direct-fed consumer really receives
            { assertEquals(3.0, machine.outputPerMachine(), TOLERANCE) },
        )
    }

    @Test
    fun aPairInASmallMachineRatioIsBuiltAsOneBand() {
        val ecProduction = production(electronicCircuitRecipe, amount = 2.0, speed = 1.0)
        val feed =
            directFeed(
                optimizationResult(
                    ecProduction,
                    production(copperCableRecipe, amount = 3.0, speed = 1.0),
                ),
                logistics = logistics,
            )

        val band = feed.bands.single()
        assertAll(
            // a cable machine makes 4/s, a circuit machine takes 6/s: the 3:2 cycle is built
            {
                assertEquals(
                    mapOf("copper-cable" to 3, "electronic-circuit" to 2),
                    band.machines.groupingBy { it.recipe.name }.eachCount(),
                )
            },
            { assertEquals(List(4) { copperCable }, band.links.map { it.material }) },
            { assertEquals(12.0, band.links.sumOf { it.flow }, TOLERANCE) },
            // the cable only feeds the band, so no belt row of it is built
            {
                assertEquals(
                    setOf(copperCableRecipe, electronicCircuitRecipe),
                    feed.recipes.toSet(),
                )
            },
        )
    }

    @Test
    fun aRealGearAndBeltChainFormsABand() {
        val beltProduction = production(transportBeltRecipe)
        val feed =
            directFeed(
                optimizationResult(
                    beltProduction,
                    production(ironPlateSmeltingRecipe),
                    production(ironGearWheelRecipe),
                ),
                logistics = logistics,
            )

        val band = feed.bands.single()
        assertAll(
            {
                assertEquals(
                    setOf(ironGearWheelRecipe, transportBeltRecipe),
                    band.machines.mapTo(mutableSetOf()) { it.recipe.recipe },
                )
            },
            { assertNotNull(band.links.firstOrNull { it.material == gear }) },
        )
    }

    @Test
    fun aRateThatNoSmallCycleFitsKeepsBothRecipesBelted() {
        val ironOreRecipe = ironOreMiningRecipe
        val ironPlateProduction = production(ironPlateSmeltingRecipe)
        val feed =
            directFeed(
                optimizationResult(
                    ironPlateProduction,
                    production(ironOreRecipe, amount = 0.05),
                ),
                logistics = logistics,
            )

        assertAll(
            { assertEquals(emptyList(), feed.bands) },
            { assertEquals(setOf(ironPlateSmeltingRecipe), feed.recipes.toSet()) },
        )
    }

    @Test
    fun aBandedProductionDoesNotRoundUpFloatingPointNoise() {
        // the foundry and the assembling machine now share a band. The plan needs 3.0 + 5e-7
        // foundry machines, which is still three; the band's fourth foundry is the cycle, because
        // three whole gear machines take 15 plates/s and a foundry makes 3.75/s.
        val plate = production(castingIronRecipe, Factory.FOUNDRY, amount = 3.0 + 5e-7)
        val gearBase = production(ironGearWheelRecipe)
        val gearAmount =
            plate.amount * plate.outputPerMachine() / gearBase.inputPerMachine(ironPlate)
        val gearProduction = gearBase.copy(amount = gearAmount)
        val feed =
            directFeed(
                optimizationResult(gearProduction, plate),
                logistics = logistics,
            )

        val band = feed.bands.single()
        assertAll(
            { assertEquals(1, feed.rows.size) },
            {
                assertEquals(
                    mapOf("casting-iron" to 4, "iron-gear-wheel" to 3),
                    band.machines.groupingBy { it.recipe.name }.eachCount(),
                )
            },
            // the plate crosses machine to machine, so it keeps no belt row of its own
            { assertEquals(setOf(ironPlate), band.links.mapTo(mutableSetOf()) { it.material }) },
            { assertEquals(setOf(gear), band.beltMaterials) },
            // the noisy plan need still rounds to three foundry machines, not four
            { assertEquals(3, plannedMachines(plate, 1.0)) },
            // the mixed row keeps this band: the plate link fits the three rows both bodies share
            { assertEquals(emptySet(), failingBandGroups(feed.rows, gear, 1.0, logistics)) },
        )
    }

    @Test
    fun aMixedFootprintBandInsertsItsLinkedMaterial() {
        // a 4x4 electromagnetic plant and a 3x3 assembling machine now band; the circuit crosses
        // machine to machine while the cable and the plastic stay imports
        val circuit = production(electronicCircuitRecipe, Factory.ELECTROMAGNETIC_PLANT)
        val advanced = production(advancedCircuitRecipe)
        val feed =
            directFeed(
                optimizationResult(advanced, circuit),
                logistics = logistics,
            )

        val band = feed.bands.single()
        assertAll(
            {
                assertEquals(
                    setOf(electronicCircuitRecipe, advancedCircuitRecipe),
                    band.machines.mapTo(mutableSetOf()) { it.recipe.recipe },
                )
            },
            { assertEquals(listOf(electronicCircuit), band.links.map { it.material }) },
            { assertEquals(setOf(advancedCircuit), band.beltMaterials) },
            {
                assertEquals(1, band.machines.count { it.factory == Factory.ELECTROMAGNETIC_PLANT })
            },
            {
                assertEquals(
                    1,
                    band.machines.count { it.recipe.recipe == advancedCircuitRecipe },
                )
            },
            // the 4x4 plant and the 3x3 assembler share enough rows for the circuit link
            {
                assertEquals(
                    emptySet(),
                    failingBandGroups(feed.rows, advancedCircuit, 1.0, logistics),
                )
            },
        )
    }

    @Test
    fun aMaterialWithASecondConsumerStaysInTheBand() {
        val acProduction = production(advancedCircuitRecipe)
        val feed =
            directFeed(
                optimizationResult(
                    acProduction,
                    production(electronicCircuitRecipe),
                    production(copperCableRecipe),
                ),
                logistics = logistics,
            )

        val band = feed.bands.single()
        assertAll(
            // the cable feeds both the circuit and the advanced circuit from one band
            {
                assertEquals(
                    setOf(copperCableRecipe, electronicCircuitRecipe, advancedCircuitRecipe),
                    band.machines.map { it.recipe.recipe }.toSet(),
                )
            },
            { assertEquals(4, band.machines.size) },
            {
                assertEquals(
                    2,
                    band.machines.count { it.recipe.name == copperCableRecipe.name },
                )
            },
            {
                assertEquals(
                    setOf(
                        copperCableRecipe,
                        electronicCircuitRecipe,
                        advancedCircuitRecipe,
                    ),
                    feed.recipes.toSet(),
                )
            },
        )
    }

    @Test
    fun theGrowthBudgetUsesPropagatedNeedsInsteadOfThePlanMachineCounts() {
        val processing = production(processingUnitRecipe, amount = 2.0)
        // the plan machine counts alone sum to more than a multi-link band may hold; the rates the
        // window actually has to cover are lower once plastic feeds the advanced circuits
        val advanced = production(advancedCircuitRecipe, amount = 4.0)
        val plastic = production(plasticBarRecipe, amount = 4.0)
        val feed =
            directFeed(
                optimizationResult(processing, advanced, plastic),
                logistics = calculator(),
            )
        assertEquals(
            setOf(plasticBarRecipe, advancedCircuitRecipe, processingUnitRecipe),
            feed.bands.single().machines.mapTo(mutableSetOf()) { it.recipe.recipe },
        )
    }

    @Test
    fun aCircuitChainWithSharedConsumersBuildsTheTargetOnce() {
        val targetProduction = production(processingUnitRecipe)
        val feed =
            directFeed(
                optimizationResult(
                    targetProduction,
                    production(advancedCircuitRecipe),
                    production(electronicCircuitRecipe),
                    production(copperCableRecipe),
                ),
                logistics = logistics,
            )

        assertAll(
            { assertContains(feed.recipes, processingUnitRecipe) },
            // the target row is built exactly once even though the chain splits at its shared
            // circuit and cable consumers
            { assertEquals(1, feed.recipes.count { it == processingUnitRecipe }) },
            { assertTrue(feed.rows.any { row -> row.links.any { it.material == copperCable } }) },
        )
    }

    @Test
    fun aRealGearAndBeltChainStaysOneBand() {
        val beltProduction = production(transportBeltRecipe)
        val feed =
            directFeed(
                optimizationResult(
                    beltProduction,
                    production(ironPlateSmeltingRecipe),
                    production(ironGearWheelRecipe),
                ),
                logistics = logistics,
            )

        assertAll(
            {
                assertEquals(
                    setOf(
                        ironGearWheelRecipe,
                        transportBeltRecipe,
                    ),
                    feed.bands.single().machines.mapTo(mutableSetOf()) { it.recipe.recipe },
                )
            },
            // the smelter is planned now, but its ratio does not fit the gear/belt band, so it
            // stays a row of its own
            {
                assertEquals(
                    setOf(ironPlateSmeltingRecipe, ironGearWheelRecipe, transportBeltRecipe),
                    feed.recipes.toSet(),
                )
            },
        )
    }

    @Test
    fun nodeOfCreatesANodeEvenWhenTheProductionIsNotIncluded() {
        // two recipes make solid fuel, so neither is part of the plan's producer index; nodeOf
        // still resolves them lazily and returns the same node for repeated lookups
        val optimizationResult =
            optimizationResult(
                production(rocketFuelRecipe),
                production(solidFuelFromLightOilRecipe),
                production(solidFuelFromPetroleumGasRecipe),
            )

        val fromLightOilProduction =
            optimizationResult.findProductionByRecipe(solidFuelFromLightOilRecipe)

        val context =
            DirectFeedContext(
                optimizationResult,
                logistics = logistics,
            )
        val node = context.nodeOf(fromLightOilProduction)

        assertAll(
            {
                assertContainsNot(
                    context.included.values.map { it.recipe.recipe },
                    solidFuelFromLightOilRecipe,
                )
            },
            { assertEquals(node, context.nodeOf(fromLightOilProduction)) },
            // the target node is the cached one, not a second node for the same production
            { assertEquals(context.target, context.nodeOf(context.targetProduction)) },
        )
    }

    @Test
    fun theTargetStaysIncludedWhenItsMaterialHasTwoProducers() {
        // the multi-producer solid fuel cannot be included, but the target row must still be
        // planned instead of disappearing from included
        val targetProduction = production(rocketFuelRecipe)
        val context =
            DirectFeedContext(
                optimizationResult(
                    targetProduction,
                    production(solidFuelFromLightOilRecipe),
                    production(solidFuelFromPetroleumGasRecipe),
                ),
                logistics = logistics,
            )

        assertEquals(listOf(rocketFuelRecipe), context.included.values.map { it.recipe.recipe })
    }

    @Test
    fun aProductionWithTwoConsumersIsOneNodeAndIsTraversedOnce() {
        // electronic circuits feed both advanced circuits and processing units, so the circuit
        // producer has two parents. The walk must expand its upstream cable chain and still yield
        // both outgoing links.
        val optimizationResult =
            optimizationResult(
                production(processingUnitRecipe),
                production(advancedCircuitRecipe),
                production(electronicCircuitRecipe),
                production(copperCableRecipe),
            )

        val context = DirectFeedContext(optimizationResult, logistics = logistics)
        val cableNode = context.nodeOf(optimizationResult.findProductionByRecipe(copperCableRecipe))
        val circuitNode =
            context.nodeOf(optimizationResult.findProductionByRecipe(electronicCircuitRecipe))
        val links =
            context
                .nodeOf(optimizationResult.findProductionByRecipe(processingUnitRecipe))
                .traverse()
                .toList()

        assertAll(
            {
                assertEquals(
                    setOf(advancedCircuit, processingUnit),
                    circuitNode.consumers.map { it.consumer.production.material }.toSet(),
                )
            },
            // the shared cable producer expands once per consumer link it has (circuit and
            // advanced circuit)
            { assertEquals(2, links.count { it.producer == cableNode }) },
            // but each consumer link is still yielded
            { assertEquals(2, links.count { it.producer == circuitNode }) },
        )
    }

    @Test
    fun aMultiSolidBeltedRowSizesByTheMaximumOfItsProducts() {
        val plate = Material("belt-plate")
        val slag = Material("belt-slag")
        val outputA = Material("belt-output-a")
        val outputB = Material("belt-output-b")
        val producerRecipe =
            syntheticRecipe("belt-multi", emptyMap(), mapOf(plate to 1.0, slag to 1.0))
        val aRecipe = syntheticRecipe("belt-take-plate", mapOf(plate to 2.0), mapOf(outputA to 1.0))
        val bRecipe = syntheticRecipe("belt-take-slag", mapOf(slag to 1.0), mapOf(outputB to 1.0))
        val result =
            optimizationResult(
                production(aRecipe, amount = 1.0),
                production(bRecipe, amount = 1.0),
                production(producerRecipe, amount = 2.0, material = plate),
            )
        val producer = result.findProductionByRecipe(producerRecipe)
        val consumerA = result.findProductionByRecipe(aRecipe)
        // reject the pair's band so the producer is sized as a belted multi-solid row
        val feed =
            directFeed(
                result,
                logistics = logistics,
                policy = BandPolicy(rejectedGroups = setOf(setOf(producer.index, consumerA.index))),
            )
        val row =
            assertNotNull(
                feed.rows.firstOrNull { row ->
                    row.machines.any { it.recipe.recipe == producerRecipe }
                },
            )

        assertAll(
            // 2.5 plate/s needs two machines and 1.25 slag/s needs one: the max is two, not three
            { assertEquals(2, row.machines.size) },
            { assertEquals(setOf(plate, slag), row.beltMaterials) },
        )
    }

    @Test
    fun aDirectFeedBandOfAMultiSolidProducerKeepsItsByproductBelt() {
        val plate = Material("band-plate")
        val slag = Material("band-slag")
        val output = Material("band-output")
        val producerRecipe =
            syntheticRecipe("band-multi-producer", emptyMap(), mapOf(plate to 2.0, slag to 1.0))
        val targetRecipe =
            syntheticRecipe("band-target-recipe", mapOf(plate to 1.0), mapOf(output to 1.0))
        val feed =
            directFeed(
                optimizationResult(
                    production(targetRecipe, amount = 1.0),
                    production(producerRecipe, amount = 1.0, material = plate),
                ),
                logistics = logistics,
            )
        val band = feed.bands.single()

        assertAll(
            {
                assertEquals(
                    setOf("band-multi-producer", "band-target-recipe"),
                    band.machines.mapTo(mutableSetOf()) { it.recipe.name },
                )
            },
            { assertEquals(setOf(plate), band.links.mapTo(mutableSetOf()) { it.material }) },
            { assertEquals(setOf(slag, output), band.beltMaterials) },
            { assertEquals(1, feed.rows.size) },
        )
    }

    @Test
    fun linkNamesAndTheCanonicalKeyIgnoreWalkOrder() {
        // the cached arrangement key must canonicalize links by name, never by score or by the
        // order the walk discovered them in: a pair of nodes may be reached from either end.
        val productProduction = production(processingUnitRecipe)
        val context =
            DirectFeedContext(
                optimizationResult(
                    productProduction,
                    production(advancedCircuitRecipe),
                    production(electronicCircuitRecipe),
                    production(copperCableRecipe),
                ),
                logistics = logistics,
            )
        val links = context.candidateLinks()

        assertAll(
            { assertTrue(links.size > 1) },
            {
                assertTrue(
                    links.all {
                        it.name ==
                            "${it.material.name}#${it.producer.recipe.name}#${it.consumer.recipe.name}"
                    },
                )
            },
            // seeded and grown groups look their key up in either direction
            { assertEquals(linkKey(links), linkKey(links.reversed())) },
            {
                assertEquals(
                    linkKey(links).map { it.name }.sorted(),
                    linkKey(links).map { it.name },
                )
            },
            // best first, as the walk's seed and growth order expect
            {
                assertEquals(
                    links.map { it.candidateScore }.sortedDescending(),
                    links.map { it.candidateScore },
                )
            },
        )
    }
}
