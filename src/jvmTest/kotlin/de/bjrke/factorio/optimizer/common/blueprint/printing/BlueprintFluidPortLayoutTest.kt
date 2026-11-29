package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.usesFluid
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.FIRST_MACHINE_X
import de.bjrke.factorio.optimizer.common.blueprint.planning.row.NORTH_MARGIN
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.assertEveryFluidPortIsPlumbed
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.fluidNetworkProblems
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.electrolyte
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.holmiumSolution
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.petroleum
import de.bjrke.factorio.optimizer.common.fixtures.sulfur
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The four reported fluid layouts, replayed from their web-UI URLs. Each case pins the machine
 * rotation and the fluid at the machine's real pipe connections, so a port-table or lane change
 * cannot silently move a fluid to another port.
 */
class BlueprintFluidPortLayoutTest : BaseGameCtxTest() {

    @Test
    fun theReportedLayoutsKeepEveryFluidRouted() =
        assertTableOf(
            "http://localhost:8080/#/0.03511777708/plastic-bar/CFSXmr/1/1",
            "http://localhost:8080/#/0.03511777708/sulfuric-acid/FSXmr/1/1",
            "http://localhost:8080/#/0.03511777708/light-oil/FSXmor/1/1",
            "http://localhost:8080/#/6/electrolyte/FSXmor/1/1",
        ) { url ->
            assertEquals(emptyList(), layoutFromUrl(url).failures)
        }

    @Test
    fun thePlasticCryogenicPlantIsTurnedAround() {
        val layout = layoutFromUrl("http://localhost:8080/#/0.03511777708/plastic-bar/CFSXmr/1/1")
        val machine = layout.machine("cryogenic-plant")
        val north = machine.area.topLeft + Coordinate(2, -1)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(Direction.SOUTH, layout.direction(machine)) },
            { assertEquals(petroleum, layout.plumbing[north]) },
        )
    }

    @Test
    fun theSulfuricChemicalPlantFeedsItsSolidInputs() {
        // sulfur is direct-fed in the band; the acid machine still takes iron plate from the row
        // above, and the smelter's ore import sits beside it without blocking the fluid ports
        val layout = layoutFromUrl("http://localhost:8080/#/0.03511777708/sulfuric-acid/FSXmr/1/1")
        val inserters = layout.entities.filterIsInstance<InserterEntity>()

        assertAll(
            { assertEquals(setOf("fast-inserter"), inserters.map { it.name }.toSet()) },
            {
                assertEquals(
                    mapOf(
                        Coordinate(FIRST_MACHINE_X + 1, NORTH_MARGIN + 1) to ironOre,
                        Coordinate(FIRST_MACHINE_X + 3, NORTH_MARGIN + 2) to ironPlate,
                        Coordinate(FIRST_MACHINE_X + 7, NORTH_MARGIN + 2) to sulfur,
                    ),
                    inserters.associateBy({ it.area.topLeft }, { it.material }),
                )
            },
            { assertEquals(emptyList(), layout.failures) },
        )
    }

    @Test
    fun theLightOilChemicalPlantFeedsWaterFromTheNorthLane() {
        val layout = layoutFromUrl("http://localhost:8080/#/0.03511777708/light-oil/FSXmor/1/1")
        val machine = layout.machine("chemical-plant")
        val left = machine.area.topLeft + Coordinate(0, -1)
        val right = machine.area.topLeft + Coordinate(2, -1)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(water, layout.plumbing[left]) },
            { assertEquals(heavyOil, layout.plumbing[right]) },
        )
    }

    /**
     * Heavy oil is the chemical plant's second top corner. It gets a lane like the water import,
     * stacked one row further out with its marker in the same west column, instead of a routed feed
     * that loops around the row.
     */
    @Test
    fun theLightOilHeavyOilLaneMirrorsTheWaterLane() {
        val layout = layoutFromUrl("http://localhost:8080/#/0.03511777708/light-oil/FSXmor/1/1")
        val machine = layout.machine("chemical-plant")
        val left = machine.area.x
        val top = machine.area.y
        val marker =
            layout.entities.filterIsInstance<InfinityPipeEntity>().single {
                it.material == heavyOil
            }
        val waterMarker =
            layout.entities.filterIsInstance<InfinityPipeEntity>().single { it.material == water }
        val markerRow = marker.area.y
        val pipes = layout.entities.filterIsInstance<Plumbing>().filter { it.material == heavyOil }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            // the same west column as the water marker, one lane further out
            { assertEquals(waterMarker.area.x, marker.area.x) },
            { assertTrue(markerRow < waterMarker.area.y) },
            // a junction pipe above the second top corner and a shaft down onto the port
            {
                assertNotNull(
                    pipes.firstOrNull {
                        it is PipeEntity && it.area.topLeft == Coordinate(left + 2, markerRow)
                    },
                    "no heavy-oil junction above the second top corner",
                )
            },
            {
                assertNotNull(
                    pipes.firstOrNull {
                        it is PipeToGroundEntity && it.area.topLeft == Coordinate(left + 2, top - 1)
                    },
                    "no heavy-oil shaft on the second top corner",
                )
            },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
        )
    }

    @Test
    fun theLightOilLaneReachesEverySecondTopCorner() {
        val layout = layoutFromUrl("http://localhost:8080/#/60/light-oil/FSXmor/1/1")
        val markers = layout.entities.filterIsInstance<InfinityPipeEntity>()
        val heavyMarker = markers.single { it.material == heavyOil }
        val waterMarker = markers.single { it.material == water }
        val heavy = layout.entities.filterIsInstance<Plumbing>().filter { it.material == heavyOil }
        val secondPorts =
            layout.entities.filterIsInstance<MachineEntity>().map {
                it.area.topLeft + Coordinate(2, -1)
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            // one west column for both lane markers, the heavy lane further out
            { assertEquals(waterMarker.area.x, heavyMarker.area.x) },
            { assertTrue(heavyMarker.area.y < waterMarker.area.y) },
            // every machine's second top corner is reached by the lane, not by a routed pipe
            {
                assertEquals(
                    emptyList(),
                    secondPorts.filterNot { port -> heavy.any { it.area.topLeft == port } },
                    "a second top corner has no heavy-oil pipe",
                )
            },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
        )
    }

    @Test
    fun theElectrolyteElectromagneticPlantTurnsClockwiseAndSwapsItsPipes() {
        val layout = layoutFromUrl("http://localhost:8080/#/6/electrolyte/FSXmor/1/1")
        val machine = layout.machine("electromagnetic-plant")
        val topLeft = machine.area.topLeft

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(Direction.EAST, layout.direction(machine)) },
            { assertEquals(heavyOil, layout.plumbing[topLeft + Coordinate(1, -1)]) },
            { assertEquals(holmiumSolution, layout.plumbing[topLeft + Coordinate(2, 4)]) },
            { assertEquals(electrolyte, layout.plumbing[topLeft + Coordinate(4, 1)]) },
            { assertNull(layout.plumbing[topLeft + Coordinate(-1, 2)]) },
        )
    }

    @Test
    fun theElectrolyteOutputDrainsThroughItsEastPort() {
        val layout = layoutFromUrl("http://localhost:8080/#/6/electrolyte/FSXmor/1/1")
        val machine = layout.machine("electromagnetic-plant")
        val port = machine.area.topLeft + Coordinate(4, 1)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(electrolyte, layout.plumbing[port]) },
            {
                assertEquals(
                    1,
                    layout.entities.filterIsInstance<InfinityPipeEntity>().count {
                        it.material == electrolyte
                    },
                    "the electrolyte output lost its infinity pipe",
                )
            },
        )
    }

    /**
     * Every second plant is turned 180°, so a plant's east result box faces the next plant's west
     * result box across the shared edge. Only the last plant's east port is free and gets the
     * external drain; no pipe stands between the machines.
     */
    @Test
    fun theElectrolyteRowChainsItsOutputsEastWithoutSeamPipes() =
        assertTableOf(
            "http://localhost:8080/#/24/electrolyte/FSXmor/1/1",
            "http://localhost:8080/#/45/electrolyte/CFSXbmor/1/1/10/-",
        ) { url ->
            val layout = layoutFromUrl(url)
            val plants = layout.entities.filterIsInstance<MachineEntity>()
            val machineRows = plants.first().area.y..plants.last().area.let { it.y + it.height - 1 }
            val span = plants.first().area.x..plants.last().area.let { it.x + it.width - 1 }
            val seamPipes =
                layout.entities.filterIsInstance<Plumbing>().filter {
                    it.material == electrolyte && it.area.y in machineRows && it.area.x in span
                }
            assertAll(
                { assertTrue(plants.size >= 4) },
                {
                    assertEquals(
                        listOf(Direction.EAST, Direction.WEST),
                        plants.map { it.direction }.distinct(),
                    )
                },
                {
                    assertTrue(
                        plants.zipWithNext().all { (left, right) ->
                            left.direction != right.direction
                        },
                        "the plants do not alternate their facing",
                    )
                },
                {
                    assertTrue(
                        plants.all {
                            it.mirror == (it.direction == Direction.WEST)
                        },
                        "the west-turned plants are not mirrored",
                    )
                },
                { assertElectrolyteIngredients(layout, plants, listOf(heavyOil, holmiumSolution)) },
                { assertEquals(emptyList(), layout.failures) },
                { assertEquals(emptyList(), validateLayout(layout.entities)) },
                { assertEveryFluidPortIsPlumbed(layout) },
                { assertEquals(emptyList(), seamPipes, "a pipe stands between the plants") },
                {
                    assertEquals(
                        1,
                        layout.entities.filterIsInstance<InfinityPipeEntity>().count {
                            it.material == electrolyte
                        },
                        "the row must have exactly one external electrolyte drain",
                    )
                },
            )
        }

    /**
     * The alternation is not electrolyte-specific: processing units take sulfuric acid as a fluid
     * input next to the solid ones, and every turned plant still gets its own acid port fed.
     */
    @Test
    fun aProcessingUnitRowFeedsAcidThroughItsAlternatingInputPorts() {
        val layout = layoutFromUrl("http://localhost:8080/#/4.5/processing-unit/Som/1/1/10")
        val plants =
            layout.entities.filterIsInstance<MachineEntity>().filter {
                it.factory == Factory.ELECTROMAGNETIC_PLANT
            }

        assertAll(
            { assertTrue(plants.size > 1, "the URL no longer builds processing units in plants") },
            {
                assertTrue(
                    plants.any { it.direction == Direction.EAST && !it.mirror } &&
                        plants.any { it.direction == Direction.WEST && it.mirror },
                )
            },
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEveryFluidPortIsPlumbed(layout) },
        )
    }

    /**
     * The reported quantum-processor chains used to band processing units and quantum processors in
     * one row. The quantum processor's hot fluoroketone leaves through a side box, and the
     * processing unit covers it, so the band search now keeps the fluid-using plants in same-recipe
     * rows. The benchmark configuration is the full intermediate limit and both belt lanes.
     */
    @Test
    fun theReportedQuantumProcessorLayoutsPlumbEveryPlant() =
        assertTableOf(
            "http://localhost:8080/#/0.5/quantum-processor/CFSabmr/1/1/10/-",
            "http://localhost:8080/#/0.5/quantum-processor/CFSabmrL/1/1/50/-",
            "http://localhost:8080/#/0.5/quantum-processor/CFSbmpr/1/1/10/-",
            "http://localhost:8080/#/0.5/quantum-processor/CFSbmprL/1/1/50/-",
        ) { url ->
            val layout = layoutFromUrl(url)
            val mixedRows =
                layout.plan.rows.filter { row ->
                    val plants = row.machines.filter { it.factory == Factory.ELECTROMAGNETIC_PLANT }
                    plants.size >= 2 &&
                        (row.machines.any { it.factory != Factory.ELECTROMAGNETIC_PLANT } ||
                            (plants.any { it.usesFluid() } &&
                                plants.map { it.recipe.name }.distinct().size > 1))
                }

            assertAll(
                { assertEquals(emptyList(), layout.failures, url) },
                { assertEquals(emptyList(), validateLayout(layout.entities)) },
                { assertEquals(emptyList(), fluidNetworkProblems(layout.entities)) },
                { assertEveryFluidPortIsPlumbed(layout) },
                { assertEquals(emptyList(), mixedRows, "$url mixes electromagnetic plants") },
            )
        }
}

/** Every plant's input pipes carry the recipe's ingredients in table order. */
private fun assertElectrolyteIngredients(
    layout: Layout,
    plants: List<MachineEntity>,
    ingredients: List<Material>,
) {
    val inputTiles = plants.map { machine ->
        prototypeFluidPorts(machine.factory, machine.direction, machine.mirror)
            .filter { Io.INPUT in it.flow.io }
            .map { machine.area.topLeft + it.tile }
    }
    assertEquals(
        plants.map { ingredients },
        inputTiles.map { tiles -> tiles.map { layout.plumbing[it] } },
        "an input lane feeds the wrong ingredient port",
    )
    assertEquals(
        inputTiles.flatten().toSet(),
        layout.inputPipes.keys,
        "an input port of a turned plant is not read as an input pipe",
    )
}
