package de.bjrke.factorio.optimizer.jvm

import de.bjrke.factorio.optimizer.common.game.production.DEFAULT_NORMALIZE_TARGET
import de.bjrke.factorio.optimizer.common.game.prototype.MAX_INTERMEDIATE_LIMIT
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** Explicit CLI values are rejected instead of clamped or dropped; URL segments stay lenient. */
class CliValueValidationTest {

    @Test
    fun theIntermediateLimitComesFromTheUrlOrTheFlag() =
        assertAll(
            {
                assertEquals(
                    7,
                    parseArgs(arrayOf("#/4.5/advanced-circuit/CFSXbmr/1/1/7")).intermediates,
                )
            },
            { assertEquals(5, parseArgs(arrayOf("--intermediates=5")).intermediates) },
            // the flag wins over the URL
            {
                assertEquals(
                    3,
                    parseArgs(arrayOf("#/4.5/advanced-circuit/CFSXbmr/1/1/7", "--intermediates=3"))
                        .intermediates,
                )
            },
            // URL values clamp to the selectable range, and malformed ones use the default
            {
                assertEquals(
                    50,
                    parseArgs(arrayOf("#/4.5/advanced-circuit/CFSXbmr/1/1/99")).intermediates,
                )
            },
            {
                assertEquals(
                    1,
                    parseArgs(arrayOf("#/4.5/advanced-circuit/CFSXbmr/1/1/0")).intermediates,
                )
            },
            {
                assertEquals(
                    10,
                    parseArgs(arrayOf("#/4.5/advanced-circuit/CFSXbmr/1/1/ten")).intermediates,
                )
            },
        )

    @Test
    fun invalidExplicitValuesExitNonZero() =
        assertTableOf(
            listOf("fluid-unknown", "--base-game") to "Unknown material 'fluid-unknown'",
            listOf("parameter-0", "--base-game") to "Unknown material 'parameter-0'",
            listOf("--normalize=0") to "Unknown --normalize value '0'",
            listOf("--normalize=abc") to "Unknown --normalize value 'abc'",
            listOf("--normalize=1000001") to "Unknown --normalize value '1000001'",
            listOf("--intermediates=ten") to "Unknown --intermediates value 'ten'",
            listOf("--intermediates=0") to "Unknown --intermediates value '0'",
            listOf("--intermediates=51") to "Unknown --intermediates value '51'",
            listOf("--belt-stack=abc") to "Unknown --belt-stack value 'abc'",
            listOf("--belt-stack=0") to "Unknown --belt-stack value '0'",
            listOf("--belt-stack=5") to "Unknown --belt-stack value '5'",
            listOf("--belt-stack=4", "--base-game") to "Unknown --belt-stack value '4'",
            listOf("--belt-stack=1", "--inserter=stack-inserter") to
                "Unknown --belt-stack value '1'",
            listOf("--inserter-stack=abc") to "Unknown --inserter-stack value 'abc'",
            listOf("--inserter-stack=0") to "Unknown --inserter-stack value '0'",
            listOf("--inserter-stack=99") to "Unknown --inserter-stack value '99'",
            listOf("--inserter-stack=1", "--inserter=stack-inserter") to
                "Unknown --inserter-stack value '1'",
            listOf("--inserter=long-handed-inserter") to
                "Unknown --inserter value 'long-handed-inserter'",
            listOf("--inserter=burner-inserter") to "Unknown --inserter value 'burner-inserter'",
            listOf("--inserter=stack-inserter", "--base-game") to
                "Unknown --inserter value 'stack-inserter'",
            listOf("--belt=turbo-transport-belt", "--base-game") to
                "Unknown --belt value 'turbo-transport-belt'",
            listOf("--factory=foundry", "--base-game") to "Unknown --factory value 'foundry'",
            listOf("--factory=boiler", "--planet=p") to "Unknown --factory value 'boiler'",
            listOf("--factory=boiler", "--planet=vulcanus") to "Unknown --factory value 'boiler'",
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
    fun urlFallbacksAndClampsStayLenient() {
        val url = "http://localhost:8080/#/0/iron-plate/Sz/99/99/99"
        val args = parseArgs(arrayOf(url))
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(arrayOf(url, "--settings"), out = { output += it }, err = { errors += it })
        val text = output.joinToString("\n")

        assertAll(
            { assertEquals(DEFAULT_NORMALIZE_TARGET, args.normalizeTarget) },
            { assertEquals(MAX_INTERMEDIATE_LIMIT, args.intermediates) },
            { assertEquals("99", args.beltStack) },
            { assertEquals("99", args.inserterStack) },
            { assertEquals(0, code) },
            { assertEquals(emptyList(), errors) },
            { assertContains(text, "normalizeTarget: 1.0", message = text) },
            { assertContains(text, "beltStack: 4", message = text) },
            { assertContains(text, "inserterStack: 16", message = text) },
            { assertContains(text, "intermediates: 50", message = text) },
        )
    }

    @Test
    fun urlWithAnUnselectableInserterFallsBack() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(
                arrayOf("#/1/iron-plate/l/1/1/10", "--settings"),
                out = { output += it },
                err = { errors += it },
            )
        val text = output.joinToString("\n")

        assertAll(
            { assertEquals(0, code) },
            { assertEquals(emptyList(), errors) },
            { assertContains(text, "inserter: fast-inserter", message = text) },
        )
    }
}
