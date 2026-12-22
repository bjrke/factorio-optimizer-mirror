package de.bjrke.factorio.optimizer.jvm

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.printing.output.blueprintString
import de.bjrke.factorio.optimizer.common.core.model.BIOCHAMBER_FUEL_NAME
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.calculator
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.game.production.ALL_SCIENCE_PACKS
import de.bjrke.factorio.optimizer.common.game.production.GameVersion
import de.bjrke.factorio.optimizer.common.game.production.RecipeLoader
import de.bjrke.factorio.optimizer.common.game.prototype.BeltTier
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.LogisticsCalculatorSelection
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CliOptimizerTest : BaseGameCtxTest() {

    private val url = "http://localhost:8080/#/4.5/advanced-circuit/CFSXbmr/1/1"
    private val vulcanusUrl = "#/2/advanced-circuit/Sv/1/1"

    @Test
    fun defaultsToSpaceAgeAllSciencePacksAndNauvis() {
        val args = parseArgs(emptyArray())

        assertAll(
            { assertEquals(ALL_SCIENCE_PACKS, args.material) },
            { assertTrue(args.spaceAge) },
            { assertEquals(Surface.NAUVIS, args.surface) },
            { assertEquals(emptySet(), args.outputs) },
        )
    }

    @Test
    fun baseGameTurnsSpaceAgeOff() =
        assertAll(
            { assertFalse(parseArgs(arrayOf("--base-game")).spaceAge) },
            // unrelated flags keep Space Age on
            { assertTrue(parseArgs(arrayOf("--planet=vulcanus")).spaceAge) },
        )

    @Test
    fun positionalArgumentSelectsTheMaterial() {
        val args = parseArgs(arrayOf("iron-plate", "--base-game"))

        assertAll(
            { assertEquals("iron-plate", args.material) },
            { assertFalse(args.spaceAge) },
        )
    }

    @Test
    fun outputFlagsAreNotExclusive() =
        assertAll(
            {
                assertEquals(
                    setOf(Output.LAYOUT, Output.JSON),
                    parseArgs(arrayOf("--json", "--layout")).outputs,
                )
            },
            { assertContains(parseArgs(arrayOf("--blueprint")).outputs, Output.BLUEPRINT) },
            { assertEquals(emptySet(), parseArgs(arrayOf("iron-plate")).outputs) },
        )

    @Test
    fun planetSelectsTheSurfaceByIdentifierOrCode() =
        assertTableOf(
            "vulcanus" to Surface.VULCANUS,
            "fulgora" to Surface.FULGORA,
            "p" to Surface.SPACE,
            "n" to Surface.NAUVIS,
        ) { (planet, expected) ->
            assertEquals(expected, parseArgs(arrayOf("--planet=$planet")).surface, planet)
        }

    @Test
    fun planetOverridesAPastedUrl() =
        assertTableOf(
            "nauvis" to Surface.NAUVIS,
            "n" to Surface.NAUVIS,
            "fulgora" to Surface.FULGORA,
        ) { (planet, expected) ->
            assertEquals(
                expected,
                parseArgs(arrayOf(vulcanusUrl, "--planet=$planet")).surface,
                planet,
            )
        }

    @Test
    fun aPastedUrlProvidesMaterialSelectionAndStacks() {
        val args = parseArgs(arrayOf(url))

        assertAll(
            { assertEquals("advanced-circuit", args.material) },
            { assertEquals(4.5, args.normalizeTarget) },
            { assertEquals("CFSXbmr", args.selection) },
            { assertEquals("1", args.beltStack) },
            { assertEquals("1", args.inserterStack) },
            { assertEquals(10, args.intermediates) },
            // CFSXbmr contains S (Space Age) and X (the infinity chest)
            { assertTrue(args.spaceAge) },
            { assertEquals(BeltEnd.INFINITY_CHEST, args.beltEnd) },
        )
    }

    @Test
    fun theExcludedMaterialsComeFromTheUrlOrTheFlags() =
        assertAll(
            {
                assertEquals(
                    "gear,pipe",
                    parseArgs(arrayOf("#/4.5/advanced-circuit/CFSXbmr/1/1/10/gear,pipe"))
                        .excludedSegment,
                )
            },
            {
                assertEquals(
                    listOf("gear"),
                    parseArgs(arrayOf("--exclude=gear")).excludedNames,
                )
            },
            {
                assertEquals(
                    listOf("gear", "pipe"),
                    parseArgs(arrayOf("--exclude=gear", "--exclude=pipe")).excludedNames,
                )
            },
            // explicit flags replace the URL's list
            {
                assertEquals(
                    listOf("pipe"),
                    parseArgs(
                            arrayOf(
                                "#/4.5/advanced-circuit/CFSXbmr/1/1/10/gear",
                                "--exclude=pipe",
                            ),
                        )
                        .excludedNames,
                )
            },
            { assertEquals(emptyList(), parseArgs(emptyArray()).excludedNames) },
        )

    @Test
    fun beltEndIsParsedByIdentifierOrCode() =
        assertAll(
            {
                assertEquals(
                    BeltEnd.BUFFER_CHEST,
                    parseArgs(arrayOf("--belt-end=buffer-chest")).beltEnd,
                )
            },
            { assertEquals(BeltEnd.BUFFER_CHEST, parseArgs(arrayOf("--belt-end=H")).beltEnd) },
            // --cheats still selects the infinity chest
            { assertEquals(BeltEnd.INFINITY_CHEST, parseArgs(arrayOf("--cheats")).beltEnd) },
            { assertEquals(BeltEnd.CONSTANT_COMBINATOR, parseArgs(emptyArray()).beltEnd) },
            // a real chest marker needs ground, so it falls back to the label on a space platform
            {
                assertEquals(
                    BeltEnd.CONSTANT_COMBINATOR,
                    parseArgs(arrayOf("--planet=p", "--belt-end=buffer-chest")).beltEnd,
                )
            },
            // the infinity chest is a cheat entity and may be built there
            {
                assertEquals(
                    BeltEnd.INFINITY_CHEST,
                    parseArgs(arrayOf("--planet=p", "--cheats")).beltEnd,
                )
            },
            {
                assertEquals(
                    BeltEnd.INFINITY_CHEST,
                    parseArgs(arrayOf("--planet=p", "--belt-end=infinity-chest")).beltEnd,
                )
            },
        )

    @Test
    fun aBaseGameUrlHasNoSpaceAgeFlag() =
        assertAll(
            { assertFalse(parseArgs(arrayOf("#/4.5/advanced-circuit/-/1/1")).spaceAge) },
            // and always runs on Nauvis
            {
                assertEquals(
                    Surface.NAUVIS,
                    parseArgs(arrayOf("#/4.5/advanced-circuit/-/1/1")).surface,
                )
            },
        )

    @Test
    fun theUrlSurfaceCodeSelectsTheSurface() {
        val args = parseArgs(arrayOf(vulcanusUrl))

        assertAll(
            { assertEquals(2.0, args.normalizeTarget) },
            { assertEquals(Surface.VULCANUS, args.surface) },
        )
    }

    @Test
    fun aTruncatedUrlDefaultsToSpaceAge() {
        val args = parseArgs(arrayOf("#/4.5/advanced-circuit"))

        assertAll(
            { assertEquals("advanced-circuit", args.material) },
            { assertNull(args.selection) },
            { assertTrue(args.spaceAge) },
            { assertEquals(Surface.NAUVIS, args.surface) },
        )
    }

    @Test
    fun explicitFlagsOverrideTheUrl() =
        assertAll(
            // a positional material wins over the URL target
            { assertEquals("iron-plate", parseArgs(arrayOf(url, "iron-plate")).material) },
            // --base-game wins over the URL's Space Age flag
            { assertFalse(parseArgs(arrayOf(url, "--base-game")).spaceAge) },
            // --planet= wins over the URL's surface code
            {
                assertEquals(
                    Surface.FULGORA,
                    parseArgs(arrayOf(url, "--planet=fulgora")).surface,
                )
            },
            // --normalize= wins over the URL's normalize target
            { assertEquals(3.0, parseArgs(arrayOf(url, "--normalize=3")).normalizeTarget) },
        )

    @Test
    fun logisticsFlagsAreParsedByIdentifierOrCode() =
        assertAll(
            {
                assertTableOf(
                    listOf("--belt=e") to BeltTier.EXPRESS_TRANSPORT_BELT,
                    listOf("--belt=express-transport-belt") to BeltTier.EXPRESS_TRANSPORT_BELT,
                ) { (args, expected) ->
                    assertEquals(expected, parseArgs(args.toTypedArray()).belt)
                }
            },
            {
                assertEquals(
                    InserterTier.STACK_INSERTER,
                    parseArgs(arrayOf("--inserter=stack-inserter")).inserter,
                )
            },
            { assertEquals("4", parseArgs(arrayOf("--belt-stack=4")).beltStack) },
            { assertEquals("3", parseArgs(arrayOf("--inserter-stack=3")).inserterStack) },
            { assertEquals(true, parseArgs(arrayOf("--full-belt")).fullBelt) },
            { assertNull(parseArgs(emptyArray()).fullBelt) },
        )

    @Test
    fun factoryFlagsCollectMachinesByIdentifierOrCode() =
        assertTableOf(
            listOf("--factory=assembling-machine-2") to listOf(Factory.ASSEMBLING_MACHINE_2),
            listOf("--factory=F") to listOf(Factory.FOUNDRY),
            listOf("--factory=foundry", "--factory=assembling-machine-2") to
                listOf(Factory.FOUNDRY, Factory.ASSEMBLING_MACHINE_2),
        ) { (args, expected) ->
            assertEquals(expected, parseArgs(args.toTypedArray()).factories)
        }

    @Test
    fun settingsIsAnOutput() =
        assertAll(
            { assertContains(parseArgs(arrayOf("--settings")).outputs, Output.SETTINGS) },
            { assertContainsNot(parseArgs(arrayOf("--json")).outputs, Output.SETTINGS) },
        )

    @Test
    fun anUnknownTargetFailsInsteadOfPrintingAPlan() =
        assertTableOf(
            "positional" to arrayOf("no-such-material"),
            "url" to arrayOf("#/4.5/no-such-material/-/1/1"),
        ) { (case, args) ->
            val output = mutableListOf<String>()
            val errors = mutableListOf<String>()

            val code = runCli(args, out = { output += it }, err = { errors += it })

            assertAll(
                { assertEquals(1, code, case) },
                { assertEquals(emptyList(), output, "$case printed a plan") },
                {
                    assertContains(
                        errors.single(),
                        "no-such-material",
                        message = errors.toString(),
                    )
                },
            )
        }

    @Test
    fun unknownOptionValuesExitNonZero() =
        assertTableOf(
            listOf("--belt=yellow") to "Unknown --belt value 'yellow'",
            listOf("--inserter=yellow") to "Unknown --inserter value 'yellow'",
            listOf("--planet=mars") to "Unknown --planet value 'mars'",
            listOf("--belt-end=Debug") to "Unknown --belt-end value 'Debug'",
            listOf("--factory=nonsense") to "Unknown --factory value 'nonsense'",
        ) { (args, message) ->
            val output = mutableListOf<String>()
            val errors = mutableListOf<String>()

            val code = runCli(args.toTypedArray(), out = { output += it }, err = { errors += it })

            assertAll(
                { assertEquals(1, code) },
                { assertEquals(emptyList(), output) },
                { assertEquals(message, errors.single()) },
            )
        }

    @Test
    fun argumentsTheParserCannotUseAreRejected() =
        assertTableOf(
            // a valued option written with a space would silently keep the default
            arrayOf("--planet", "vulcanus"),
            // a misspelled flag would silently print the listing
            arrayOf("--blueprints"),
            // a stray second material would silently be dropped
            arrayOf("iron-plate", "extra"),
            // only one pasted URL is understood
            arrayOf(url, vulcanusUrl),
            // a mode flag takes no value
            arrayOf("--full-belt=true"),
        ) { args ->
            assertFailsWith<CliUsageException>(args.joinToString(" ")) { parseArgs(args) }
        }

    @Test
    fun anUnknownExclusionIsRejected() =
        assertAll(
            {
                assertFailsWith<CliUsageException> {
                    resolveExclusions(listOf("iron-plat"), listOf(ironPlate))
                }
            },
            {
                assertEquals(
                    setOf(ironPlate, gear),
                    resolveExclusions(
                        listOf("iron-plate", "iron-gear-wheel"),
                        listOf(ironPlate, gear),
                    ),
                )
            },
            { assertEquals(emptySet(), resolveExclusions(emptyList(), listOf(ironPlate))) },
        )

    @Test
    fun anUnknownTargetExitsWithoutInterningIt() {
        val registry = RecipeLoader.forSurface(false, Surface.NAUVIS).gameCtx.materialRegistry
        val initialSize = registry.size
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(
                arrayOf("iron-plat", "--base-game"),
                out = { output += it },
                err = { errors += it },
            )

        assertAll(
            { assertEquals(1, code) },
            { assertEquals(emptyList(), output) },
            { assertEquals(listOf("Unknown material 'iron-plat'"), errors) },
            { assertEquals(initialSize, registry.size) },
            { assertNull(registry.existing("iron-plat")) },
        )
    }

    @Test
    fun anUnknownExcludedMaterialExitsNonZero() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(
                arrayOf("iron-plate", "--base-game", "--exclude=iron-plat"),
                out = { output += it },
                err = { errors += it },
            )

        assertAll(
            { assertEquals(1, code) },
            { assertEquals(emptyList(), output) },
            { assertContains(errors.single(), "iron-plat", message = errors.toString()) },
        )
    }

    @Test
    fun theBlueprintOutputsShareOneLayout() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(
                arrayOf("iron-plate", "--base-game", "--json", "--blueprint"),
                out = { output += it },
                err = { errors += it },
            )

        assertAll(
            { assertEquals(0, code) },
            { assertEquals(emptyList(), errors) },
            // the JSON first, then the blueprint string that encodes exactly that JSON
            { assertEquals(2, output.size) },
            { assertEquals(blueprintString(output[0]), output[1]) },
        )
    }

    @Test
    fun anExcludedMinedMaterialIsStillExtracted() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(
                arrayOf("iron-plate", "--base-game", "--exclude=iron-ore"),
                out = { output += it },
                err = { errors += it },
            )
        val text = output.joinToString("\n")

        assertAll(
            { assertEquals(0, code) },
            { assertEquals(emptyList(), errors) },
            { assertContains(text, "in electric-mining-drill", message = text) },
            { assertContainsNot(text, "in infinity-chest", message = text) },
        )
    }

    @Test
    fun theListingPrintsPrototypeIdentifiers() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(
                arrayOf("iron-gear-wheel", "--base-game", "--exclude=iron-plate"),
                out = { output += it },
                err = { errors += it },
            )
        val text = output.joinToString("\n")

        assertAll(
            { assertEquals(0, code) },
            { assertEquals(emptyList(), errors) },
            { assertContains(text, "in assembling-machine-3", message = text) },
            { assertContains(text, "in infinity-chest", message = text) },
            { assertContainsNot(text, "ASSEMBLING_MACHINE_3", message = text) },
            { assertContainsNot(text, "NO_FACTORY", message = text) },
        )
    }

    @Test
    fun theListingNamesAnInterplanetaryImportsSource() =
        assertTableOf(
            listOf("copper-ore", "--planet=fulgora") to "in cargo-landing-pad",
            listOf("wood", "--planet=p") to "in space-platform-hub",
        ) { (args, expected) ->
            val output = mutableListOf<String>()
            val errors = mutableListOf<String>()

            val code = runCli(args.toTypedArray(), out = { output += it }, err = { errors += it })
            val text = output.joinToString("\n")

            assertAll(
                { assertEquals(0, code) },
                { assertEquals(emptyList(), errors) },
                { assertContains(text, expected, message = text) },
            )
        }

    @Test
    fun theListingShowsTheBiochamberNutrientFuel() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(
                arrayOf("bioflux", "--planet=gleba", "--listing"),
                out = { output += it },
                err = { errors += it },
            )
        val text = output.joinToString("\n")

        assertAll(
            { assertEquals(0, code) },
            { assertEquals(emptyList(), errors) },
            // the pseudo material is shown as the real nutrient item it supplies
            { assertContains(text, "in  nutrients:", message = text) },
            { assertContains(text, "x nutrients in infinity-chest", message = text) },
            { assertContainsNot(text, BIOCHAMBER_FUEL_NAME, message = text) },
        )
    }

    @Test
    fun aRecipeBelowTheDisplayEpsilonIsNotListed() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        // Gleba makes lubricant with biolubricant; the solver also leaves the heavy-oil chain at
        // roughly 1e-6 machines, which the view renders as 0.0 and cannot edit.
        val code =
            runCli(
                arrayOf(
                    "http://localhost:8080/#/1/lubricant/CFSbghmr/1/1/50/-",
                    "--listing",
                ),
                out = { output += it },
                err = { errors += it },
            )
        val text = output.joinToString("\n")

        assertAll(
            { assertEquals(0, code) },
            { assertEquals(emptyList(), errors) },
            { assertContains(text, "x biolubricant in biochamber", message = text) },
            { assertContainsNot(text, "x coal-liquefaction", message = text) },
            { assertContainsNot(text, "x lubricant in chemical-plant", message = text) },
        )
    }

    @Test
    fun settingsTextListsTheResolvedConfiguration() {
        val logistics =
            calculator(
                LogisticsCalculatorSelection(
                    belt = BeltTier.EXPRESS_TRANSPORT_BELT,
                    inserter = InserterTier.STACK_INSERTER,
                    beltStack = 4,
                    inserterStack = 6,
                ),
            )
        val cli =
            parseArgs(
                arrayOf(
                    "advanced-circuit",
                    "--belt=express-transport-belt",
                    "--inserter=stack-inserter",
                    "--full-belt",
                    "--belt-stack=4",
                    "--exclude=iron-gear-wheel",
                ),
            )
        val text =
            settingsText(
                cli,
                factories = setOf(Factory.ASSEMBLING_MACHINE_3, Factory.FOUNDRY),
                logistics = logistics,
                excluded = cli.excludedNames.mapTo(mutableSetOf()) { Material(it) },
                gameVersion = GameVersion(2, 1, 25),
            )

        assertAll(
            { assertTrue(text.startsWith("settings\n"), text) },
            {
                assertTableOf(
                    "  gameVersion: 2.1.25",
                    "  material: advanced-circuit",
                    "  beltEnd: constant-combinator",
                    "  belt: express-transport-belt",
                    "  inserter: stack-inserter",
                    "  beltLanes: 2",
                    "  beltStack: 4",
                    "  intermediates: 10",
                    "  excluded: iron-gear-wheel",
                    "  factories: assembling-machine-3, foundry",
                ) { expected ->
                    assertContains(text, expected, message = text)
                }
            },
        )
    }
}
