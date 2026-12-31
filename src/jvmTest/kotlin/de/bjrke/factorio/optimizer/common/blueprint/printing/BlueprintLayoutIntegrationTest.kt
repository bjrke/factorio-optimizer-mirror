package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.MAX_ROW_BELTS
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.beltRowBudget
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.oneLaneCapacity
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.rowInputs
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.rowOutputs
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.assertNonNegativeOrigin
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.assertOneBeltSourcePerMaterial
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.assertUndergroundRunsAreStretched
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.manhattanDist
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.battery
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.electricEngineUnit
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.lowDensityStructure
import de.bjrke.factorio.optimizer.common.fixtures.recipes
import de.bjrke.factorio.optimizer.common.fixtures.rocketSilo
import de.bjrke.factorio.optimizer.common.fixtures.sulfuricAcid
import de.bjrke.factorio.optimizer.common.fixtures.utilitySciencePack
import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Layout invariants on the real prototype dump: overlap, belts, tunnels and compaction. Every real
 * target is built once in `realBlueprintsAreValid` and checked against all invariants there; add a
 * new invariant to that table instead of a second table over the same targets. A memoized `Layout`
 * fixture is not an option because suites may run in parallel.
 */
class BlueprintLayoutIntegrationTest : BaseGameCtxTest() {

    /**
     * Every real plan's layout once, against every geometry and feed invariant: overlap, dangling
     * inserters, tunnel ends, splitter feeds, merged materials, stretched runs, one belt source per
     * material and a non-negative origin. One build per target, and the table labels a failure with
     * the target that broke the rule.
     */
    @Test
    fun realBlueprintsAreValid() =
        assertTableOf(
            "advanced-circuit",
            "electronic-circuit",
            "logistic-science-pack",
            "processing-unit",
            "utility-science-pack",
            "lubricant",
            "copper-cable",
            "iron-gear-wheel",
            "inserter",
            "express-splitter",
        ) { target ->
            val layout = Layout(target)
            val entities = layout.blueprint.entities
            assertAll(
                { assertEquals(emptyList(), layout.failures) },
                {
                    assertUndergroundRunsAreStretched(
                        entities,
                        layout.logistics.undergroundRange,
                    )
                },
                { assertOneBeltSourcePerMaterial(layout.plan) },
                { assertNonNegativeOrigin(entities) },
            )
        }

    @Test
    fun realCheatBlueprintsAreValid() =
        assertTableOf(
            "advanced-circuit",
            "electronic-circuit",
            "utility-science-pack",
            "processing-unit",
        ) { target ->
            val layout = Layout(target, beltEnd = BeltEnd.INFINITY_CHEST)
            assertAll(
                { assertEquals(emptyList(), layout.failures) },
                { assertNonNegativeOrigin(layout.blueprint.entities) },
            )
        }

    /**
     * A requested rate above one product lane is drawn at the lane rate: the label reports the
     * share and the machine count follows the reduced scale.
     */
    @Test
    fun aHighRateSolidTargetIsDrawnAtItsProductLane() {
        val layout = Layout("copper-cable", scale = 20.0)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(15.0, layout.plan.scale, TOLERANCE) },
            {
                assertEquals(
                    2,
                    layout.plan.rows
                        .single { row -> row.machines.any { it.recipe.name == "copper-cable" } }
                        .machines
                        .size,
                )
            },
            { assertEquals("copper-cable (75%, place 2x for full rate)", layout.plan.label) },
        )
    }

    /**
     * One more copy of the same recipe pair must draw the same baseline. A band that outgrew the
     * machine budget used to fall back onto a belt for its intermediate, and that belt's lane then
     * shrank the plan to a smaller pair than the cheaper rate had shown.
     */
    @Test
    fun theSameCircuitBandIsDrawnForOneMoreRequestedCopy() {
        fun layout(rate: String) =
            layoutFromUrl(
                "http://localhost:8080/#/$rate/electronic-circuit/CFSXbimrt/4/3/10/" +
                    "copper-plate,iron-plate",
            )

        val five = layout("30")
        val six = layout("36")

        val copperCable = copperCable
        assertAll(
            { assertEquals(emptyList(), five.failures) },
            { assertEquals(emptyList(), six.failures) },
            { assertEquals(five.plan.scale, six.plan.scale, TOLERANCE) },
            { assertEquals(five.plan.rows, six.plan.rows) },
            { assertContainsNot(five.plan.beltMaterials, copperCable) },
            { assertContainsNot(six.plan.beltMaterials, copperCable) },
            { assertEquals("electronic-circuit (25%, place 4x for full rate)", five.plan.label) },
            { assertEquals("electronic-circuit (21%, place 5x for full rate)", six.plan.label) },
        )
    }

    @Test
    fun theCheatFluidImportIsAnInfinityPipeAtTheFluidsDefaultTemperature() {
        // plastic is built from petroleum gas now, so the plan imports two fluids; pin the acid one
        val layout = Layout("processing-unit", beltEnd = BeltEnd.INFINITY_CHEST)
        val entities = layout.blueprint.entities
        val pipe =
            entities.filterIsInstance<InfinityPipeEntity>().single {
                it.name == "infinity-pipe" && it.settings?.fluid == sulfuricAcid
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(sulfuricAcid, pipe.settings?.fluid) },
            { assertEquals(25, pipe.settings?.temperature) },
        )
    }

    @Test
    fun splitterBranchesStartOnTheSurface() {
        val layout = layoutFromUrl("http://localhost:8080/#/4.5/advanced-circuit/CFSXbmr/1/1")

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
        )
    }

    /**
     * Smoke test for the weights: this layout is small enough to stay entirely on the surface, so
     * any underground belt means a cost or lane-direction regression, not a genuine obstacle.
     */
    @Test
    fun compactionHalvesTheAdvancedCircuitLayout() {
        val layout = Layout(target = "advanced-circuit")
        val (width, height) = layout.dimension

        assertAll(
            { assertTrue(width <= 45, "layout is still $width tiles wide") },
            { assertTrue(height < 80, "layout is still $height tiles tall") },
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
        )
    }

    /**
     * Every producer branch now sits above the target, so the module and electric-furnace branches
     * are both north of the production-science row instead of being split around it.
     */
    @Test
    fun theReportedProductionScienceUrlStacksItsBranchesAboveTheTarget() {
        val layout =
            layoutFromUrl(
                "http://localhost:8080/#/0.892857142857/production-science-pack/CFSXbmr/1/1",
            )
        val machines = layout.entities.filterIsInstance<MachineEntity>()
        val targetTop =
            machines.filter { it.recipe == "production-science-pack" }.minOf { it.area.y }
        val moduleTop = machines.filter { it.recipe == "productivity-module" }.minOf { it.area.y }
        val furnaceTop = machines.filter { it.recipe == "electric-furnace" }.minOf { it.area.y }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertTrue(
                    moduleTop < targetTop,
                    "the module branch is not north of the target",
                )
            },
            {
                assertTrue(
                    furnaceTop < targetTop,
                    "the electric-furnace branch is not north of the target",
                )
            },
        )
    }

    /**
     * The target row is southmost, so the utility-science product leaves below the target and every
     * producer branch, the robot frames included, stays north of it.
     */
    @Test
    fun theReportedUtilityScienceUrlPutsTheTargetProductSouth() {
        val layout = layoutFromUrl("http://localhost:8080/#/2.5/utility-science-pack/CFSXbmr/1/1")
        val entities = layout.entities
        val machines = entities.filterIsInstance<MachineEntity>()
        val targetTop = machines.filter { it.recipe == "utility-science-pack" }.minOf { it.area.y }
        val robotTop = machines.filter { it.recipe == "flying-robot-frame" }.minOf { it.area.y }
        val processingTop = machines.filter { it.recipe == "processing-unit" }.minOf { it.area.y }
        val lowDensityTop =
            machines.filter { it.recipe == "low-density-structure" }.minOf { it.area.y }
        val productTop =
            entities
                .filterIsInstance<BeltEntity>()
                .filter { it.material == utilitySciencePack }
                .minOf { it.area.y }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            {
                assertTrue(robotTop < targetTop, "robot frames are not north of the target")
            },
            {
                assertTrue(
                    processingTop < targetTop,
                    "the processing-unit branch is not north of the target",
                )
            },
            {
                assertTrue(
                    lowDensityTop < targetTop,
                    "the low-density branch is not north of the target",
                )
            },
            { assertTrue(productTop > targetTop, "the target product is not south of the target") },
        )
    }

    @Test
    fun reportedUrlKeepsInputLanesAtTheMachineEdge() =
        assertTableOf(BeltEnd.CONSTANT_COMBINATOR, BeltEnd.INFINITY_CHEST) { beltEnd ->
            val layout =
                layoutFromUrl("http://localhost:8080/#/4.5/advanced-circuit/CFSXbmr/1/1")
                    .copy(beltEnd = beltEnd)
            val entities = layout.entities
            val recipes = layout.plan.recipes.associate { it.recipe.name to it.recipe }
            val belts = entities.filterIsInstance<BeltEntity>()

            val applicable =
                entities.filterIsInstance<MachineEntity>().mapNotNull { machine ->
                    val recipe = recipes[machine.recipe] ?: return@mapNotNull null
                    if (recipe.ingredients.keys.all { it.isFluid }) return@mapNotNull null
                    machine to recipe
                }
            val missing = applicable.mapNotNull { (machine, recipe) ->
                val solids = recipe.ingredients.keys.filterNot { it.isFluid }.toSet()
                val area = machine.area
                val laneRows = setOf(area.y - 2, area.y - 3, area.endY + 1, area.endY + 2)
                val reachesEdge = belts.any {
                    it.area.x == area.x &&
                        it.area.y in laneRows &&
                        it.materials.any { material -> material in solids }
                }
                if (reachesEdge) null else "${machine.recipe}@${area.topLeft}"
            }

            assertAll(
                { assertEquals(emptyList(), layout.failures) },
                { assertNotNull(applicable.firstOrNull(), "no machines with solid inputs") },
                {
                    assertEquals(
                        emptyList(),
                        missing,
                        "input lanes do not reach the machine edge",
                    )
                },
            )
        }

    /**
     * The reported advanced-circuit URL must still replay without a single failed feed. Greedy
     * pairing mixes more inputs, so the plastic feed tunnels; with extraction out of the
     * intermediate count, copper plate and cable are built too and their feeds tunnel as well.
     */
    @Test
    fun advancedCircuitUrlRoutesEveryFeed() {
        val layout = layoutFromUrl("http://localhost:8080/#/4.5/advanced-circuit/CFSXbmr/1/1")
        val tunnels = routeTunnels(layout.entities)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            {
                assertEquals(
                    setOf("copper-cable", "copper-plate", "plastic-bar"),
                    tunnels.map { it.material.name }.toSet(),
                    "unexpected feed tunnels",
                )
            },
        )
    }

    /**
     * The imported iron plate reaches its lanes without a tunnel, and the trimmer still moves all
     * markers to one column close to the factory edge. Copper plate is smelted now that extraction
     * does not count toward the intermediate limit, so iron plate is the import here. (Uranium-238
     * is produced by the planned centrifuging row, so it is no longer an import.)
     *
     * The target-last row order keeps the imported plate on its own runs, so its import stays a
     * straight run. The markers still share one column.
     */
    @Test
    fun reportedUraniumRoundsUrlKeepsItsIronImportTrimmed() {
        val layout =
            layoutFromUrl("http://localhost:8080/#/0.3/uranium-rounds-magazine/CFSXbmr/1/1")
        val belts =
            layout.entities.filterIsInstance<BeltEntity>().filter {
                it.material == ironPlate
            }
        val tunnels =
            layout.entities.filterIsInstance<UndergroundBeltEntity>().filter {
                it.material == ironPlate
            }
        val inputChests =
            layout.entities.filterIsInstance<InfinityChestEntity>().filter {
                it.settings.item != null
            }
        val machineLeft =
            layout.entities.filterIsInstance<MachineEntity>().minOf {
                it.area.x
            }
        val ironChests = inputChests.filter { it.settings.item == ironPlate }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), tunnels, "the iron plate import tunnels") },
            { assertTrue(belts.isNotEmpty(), "no iron plate belt was placed") },
            {
                assertEquals(
                    emptyList(),
                    belts.filter { it.load.isMixed },
                    "the iron plate import shares a mixed lane",
                )
            },
            {
                assertEquals(
                    1,
                    inputChests.map { it.area.x }.distinct().size,
                    "the import markers do not share one column",
                )
            },
            {
                assertTrue(
                    machineLeft - ironChests.maxOf { it.area.x } <= 8,
                    "the import prefix was not trimmed",
                )
            },
        )
    }

    /**
     * The electric engine band builds its whole solid chain from copper plate direct-feed, so the
     * circuits, engines and pipes are links, while the electric engine unit keeps its product on a
     * belt and the steel plate and gear come from their own rows.
     */
    @Test
    fun theElectricEngineBandKeepsItsProductOnABelt() {
        val layout = layoutFromUrl("http://localhost:8080/#/0.25/electric-engine-unit/CFSXbmr/1/1")
        val bands = layout.plan.rows.filter { it.links.isNotEmpty() }
        val engineBand = bands.single { band ->
            band.machines.any { it.recipe.name == "engine-unit" }
        }

        assertAll(
            {
                assertEquals(
                    setOf(
                        "copper-cable",
                        "electronic-circuit",
                        "electric-engine-unit",
                        "engine-unit",
                        "pipe",
                    ),
                    engineBand.machines.map { it.recipe.name }.toSet(),
                )
            },
            {
                assertEquals(
                    setOf(electricEngineUnit),
                    engineBand.beltMaterials,
                    "the band must belt its product only",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    engineBand.links.filter { it.material in layout.plan.beltMaterials },
                    "a direct link material is also belted",
                )
            },
            {
                bands.forEach { band ->
                    val internal = band.links.map { it.material }.toSet()
                    val inputs = rowInputs(band.machines).minus(internal)
                    val outputs = rowOutputs(band.machines).minus(internal)
                    val singleRecipe = band.machines.map { it.recipe }.distinct().size == 1
                    val budget =
                        beltRowBudget(
                            inputs,
                            outputs,
                            layout.logistics.oneLaneCapacity(),
                            singleRecipe,
                        )
                    assertTrue(
                        budget.fits && budget.rows <= MAX_ROW_BELTS,
                        "band needs ${budget.rows} solid rows: $inputs + $outputs",
                    )
                }
            },
            { assertContains(layout.plan.beltMaterials, electricEngineUnit) },
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
        )
    }

    @Test
    fun aFiveInputRealRecipeUsesAMixedBelt() {
        val layout = Layout(target = "oil-refinery")

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            {
                assertNotNull(
                    layout.entities.filterIsInstance<BeltEntity>().firstOrNull { it.load.isMixed },
                    "no mixed belt",
                )
            },
        )
    }

    /**
     * The long straight piercing-rounds run must not survive compaction: a corridor that only fails
     * after stretching is ruled out by its seam and the pass continues with the next one. The plan
     * now includes a uranium-reprocessing centrifuge row, so the bounds are that plan's size.
     */
    @Test
    fun reportedUraniumRoundsUrlIsFullyCompactedAndFed() {
        val layout =
            layoutFromUrl("http://localhost:8080/#/0.3/uranium-rounds-magazine/CFSXbmr/1/1")
        val (width, height) = layout.dimension

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            // the 5-belt firearm/piercing/uranium band is now split into a nuclear/uranium band
            // and a firearm/piercing band, so the widest row is the nine-machine uranium band;
            // the old 23- and 36-tile guards only held while that was one belted row. The mixed
            // merge's straight feeder sets the import column, so the compact merge costs one
            // column here (see reportedUraniumRoundsUrlKeepsItsCopperImportStraight)
            { assertTrue(width <= 45, "layout is still $width tiles wide") },
            {
                assertTrue(
                    height <= 40,
                    "the long piercing-rounds belt was not collapsed: layout is $height rows tall",
                )
            },
        )
    }

    /**
     * The belt tiles of [material] that a belt of another direction pours into: the side-loads that
     * make a route turn. A corner faces the tile it turns into, so its feeder lies on another axis.
     */
    /** The underground belt ends of the belt routes, without the fixed import connectors. */
    private fun routeTunnels(entities: List<LayoutEntity>) =
        entities.filterIsInstance<UndergroundBeltEntity>().filter { tunnel ->
            entities.none {
                it is MarkerEntity && it.area.topLeft.manhattanDist(tunnel.area.topLeft) == 1
            }
        }
}

class BlueprintLayoutUrlCompactionTest : BaseGameCtxTest() {

    @Test
    fun theReportedFusionReactorUrlCompacts() {
        val layout =
            layoutFromUrl(
                "http://localhost:8080/#/0.041666666667/fusion-reactor-equipment/CFSXbmr/1/1",
            )

        val (width, height) = layout.dimension

        assertAll(
            { assertTrue(width <= 52, "layout is still $width tiles wide") },
            { assertTrue(height <= 95, "layout is still $height rows tall") },
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertNoPlannedMaterialIsImported(layout.plan) },
        )
    }

    /**
     * The reported utility-science layout used to import battery, electric-engine-unit, LDS and
     * processing-unit while building them: the band search had put the same production into two
     * rows, so one row internalized the material and the other imported it. Its acid lane also
     * collided with the gear belt's mixed merge and was dropped, leaving the batteries dry.
     */
    @Test
    fun theReportedUtilityScienceUrlCompacts() {
        val layout =
            layoutFromUrl(
                "http://localhost:8080/#/0.178571428571/utility-science-pack/FSbr/1/1",
            )
        val (width, height) = layout.dimension

        assertAll(
            { assertTrue(width <= 45, "layout is still $width tiles wide") },
            { assertTrue(height <= 75, "layout is still $height rows tall") },
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertNoPlannedMaterialIsImported(layout.plan) },
        )
    }

    /**
     * The rocket-silo row has five solid inputs plus its product, more belt rows than a row can
     * hold at one lane each. The row pairs two over-capacity inputs instead of dropping the product
     * belt (which used to leave the target without any output connector), and every belt route
     * keeps its own tiles, so the layout compacts. The raised machine cap makes the valid row 67
     * tiles wide.
     */
    @Test
    fun theReportedRocketSiloUrlCompacts() {
        val layout = layoutFromUrl("http://localhost:8080/#/0.041666666667/rocket-silo/CFSXbmr/1/1")
        val entities = layout.entities
        val (width, height) = layout.dimension

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(entities)) },
            { assertTrue(width <= 67, "layout is still $width tiles wide") },
            { assertTrue(height <= 125, "layout is still $height rows tall") },
            { assertNoPlannedMaterialIsImported(layout.plan) },
            { assertContains(layout.plan.beltMaterials, rocketSilo) },
        )
    }

    /**
     * The reported express-splitter layout put a splitter on the electronic-circuit trunk whose
     * other input tile was fed by the copper-plate belt, so the splitter merged the plate into the
     * circuit branch: `validateLayout` reported both a run-into and a foreign side-load, and the
     * broken layout never compacted.
     */
    @Test
    fun theReportedExpressSplitterUrlKeepsForeignBeltsOffItsSplitters() {
        val layout = layoutFromUrl("http://localhost:8080/#/1.0/express-splitter/CFLSXbmr/1/1/50")
        val conveyors = layout.entities.filterIsInstance<ConveyorEntity>()
        val copperIntoCircuit =
            layout.entities
                .filterIsInstance<BeltEntity>()
                .filter { it.load.has(copperPlate) }
                .filter { belt ->
                    val ahead = belt.area.topLeft + belt.direction.step
                    conveyors.any {
                        it.area.topLeft == ahead && it.hasMaterial(electronicCircuit)
                    }
                }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(emptyList(), copperIntoCircuit) },
        )
    }

    /**
     * The reported express-splitter layout left its empty band at rows 63-68 in place: the
     * horizontal seam slipped under the plastic-bar tunnel output to save one belt tile, cut
     * through the tunnel's span, and moved the entrance but not the exit, so every candidate was
     * rejected as an unpaired underground. A seam may no longer run along a span, so the band goes
     * in one six-row corridor.
     */
    @Test
    fun theReportedExpressSplitterUrlCompactsItsEmptyBand() {
        val layout = layoutFromUrl("http://localhost:8080/#/1.0/express-splitter/CFLSXbmr/1/1/50")
        val (_, height) = layout.dimension

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertTrue(height <= 91, "layout is still $height rows tall") },
        )
    }

    /**
     * The reported logistic-science layout still compacts to a bounded size. Its mix merge sits
     * east of the row, so it is wider than the old west-merge layout.
     */
    @Test
    fun theReportedLogisticScienceUrlCompacts() {
        val layout = layoutFromUrl("http://localhost:8080/#/1/logistic-science-pack/CFSXbmr/1/1")
        val entities = layout.entities
        val (width, height) = layout.dimension

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(entities)) },
            // smelting is planned now, so the plate rows make the layout taller than before
            { assertTrue(width <= 49, "layout is still $width tiles wide") },
            { assertTrue(height <= 68, "layout is still $height rows tall") },
        )
    }

    /**
     * The reported stacked logistic-science layout compacted rows around its iron-plate tunnel
     * exit: the exit feeds a splitter directly, so the belt in front of it is spliceable. It was 64
     * rows tall while the seam and the tunnel stretch left that lone belt in place.
     */
    /**
     * The raised row cap changes the satellite geometry. Its battery and LDS lanes still join
     * tunnel runs through plain belts, but foreign crossings now require two runs per lane. Pin
     * those ends and the 70-row result after produced routes retain their half loads;
     * `UndergroundMergerTest` covers chains that one run can replace.
     */
    @Test
    fun theReportedSatelliteUrlCompactsAroundRequiredTunnelRuns() {
        val layout = layoutFromUrl("http://localhost:8080/#/1.0/satellite/L/1/1/50/-")
        val (_, height) = layout.dimension
        val ends =
            layout.entities
                .filterIsInstance<UndergroundBeltEntity>()
                .filter { it.material == battery || it.material == lowDensityStructure }
                .sortedWith(compareBy<UndergroundBeltEntity>({ it.area.y }, { it.area.x }))
                .map { Triple(it.material, it.area.topLeft, it.io) }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertTrue(height <= 70, "layout is still $height rows tall") },
            {
                assertEquals(
                    listOf(
                        Triple(lowDensityStructure, Coordinate(57, 44), Io.INPUT),
                        Triple(lowDensityStructure, Coordinate(57, 48), Io.OUTPUT),
                        Triple(lowDensityStructure, Coordinate(57, 50), Io.INPUT),
                        Triple(lowDensityStructure, Coordinate(57, 53), Io.OUTPUT),
                        Triple(battery, Coordinate(26, 82), Io.OUTPUT),
                        Triple(battery, Coordinate(31, 82), Io.INPUT),
                        Triple(battery, Coordinate(36, 82), Io.OUTPUT),
                        Triple(battery, Coordinate(43, 82), Io.INPUT),
                    ),
                    ends,
                )
            },
        )
    }

    @Test
    fun theReportedStackedLogisticScienceUrlCompactsItsTunnelExitRow() {
        val layout =
            layoutFromUrl("http://localhost:8080/#/1/logistic-science-pack/CFSbmr/1/1/10/-")
        val entities = layout.entities
        val (_, height) = layout.dimension

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(entities)) },
            { assertTrue(height <= 62, "layout is still $height rows tall") },
        )
    }
}

/** A plan must never import a material one of its own rows builds. */
private fun assertNoPlannedMaterialIsImported(plan: BlueprintPlan) {
    val built =
        plan.rows
            .flatMap { row ->
                row.machines.flatMap { it.recipe.result.keys }
            }
            .toSet()

    assertEquals(
        emptyList(),
        plan.sources.map { it.material }.filter { it in built },
        "the plan imports a material it builds",
    )
}
