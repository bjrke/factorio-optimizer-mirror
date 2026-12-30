package de.bjrke.factorio.optimizer.jvm

import de.bjrke.factorio.optimizer.common.blueprint.printing.output.blueprintString
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class CliBlueprintFailureTest : BaseGameCtxTest() {

    @Test
    fun anUnavailableBlueprintFailsWithoutPrintingArtifacts() =
        assertTableOf(
            "json" to arrayOf("--json"),
            "blueprint" to arrayOf("all-science-packs", "--blueprint"),
            "layout" to arrayOf("all-science-packs", "--layout"),
        ) { (case, args) ->
            val output = mutableListOf<String>()
            val errors = mutableListOf<String>()

            val code = runCli(args, out = { output += it }, err = { errors += it })

            assertAll(
                { assertEquals(1, code, case) },
                { assertEquals(emptyList(), output, "$case printed an artifact") },
                { assertEquals(1, errors.size, errors.toString()) },
                {
                    assertContains(
                        errors.single(),
                        "No blueprint available",
                        message = errors.toString(),
                    )
                },
                {
                    assertContains(
                        errors.single(),
                        "all-science-packs",
                        message = errors.toString(),
                    )
                },
            )
        }

    @Test
    fun anUnavailableBlueprintStillPrintsRequestedSettings() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(arrayOf("--json", "--settings"), out = { output += it }, err = { errors += it })

        assertAll(
            { assertEquals(1, code) },
            { assertContains(output.single(), "settings\n", message = output.toString()) },
            {
                assertContains(
                    errors.single(),
                    "No blueprint available",
                    message = errors.toString(),
                )
            },
        )
    }

    @Test
    fun aLayoutFailureStillPrintsRequestedJsonAndBlueprintArtifacts() =
        assertTableOf(
            "json" to arrayOf("spidertron", "--base-game", "--json"),
            "blueprint" to arrayOf("spidertron", "--base-game", "--blueprint"),
            "json and blueprint" to arrayOf("spidertron", "--base-game", "--json", "--blueprint"),
        ) { (case, args) ->
            val output = mutableListOf<String>()
            val errors = mutableListOf<String>()

            val code = runCli(args, out = { output += it }, err = { errors += it })
            val expectedOutputs = args.count { it == "--json" || it == "--blueprint" }

            assertAll(
                { assertEquals(1, code, case) },
                { assertEquals(expectedOutputs, output.size, "$case artifacts: $output") },
                {
                    assertContains(
                        errors,
                        "Layout issue: spidertron has no output belt on its row",
                        message = errors.toString(),
                    )
                },
                {
                    if (expectedOutputs == 2) {
                        assertEquals(blueprintString(output[0]), output[1], case)
                    }
                },
            )
        }

    @Test
    fun aLayoutFailureStillPrintsTheTextLayoutAndOtherRequestedArtifacts() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(
                arrayOf("spidertron", "--base-game", "--layout", "--json"),
                out = { output += it },
                err = { errors += it },
            )

        assertAll(
            { assertEquals(1, code) },
            { assertEquals(2, output.size, output.toString()) },
            { assertContains(output[0], "failures (", message = output.toString()) },
            {
                assertContains(
                    output[0],
                    "spidertron has no output belt",
                    message = output.toString(),
                )
            },
            {
                assertContains(
                    errors.joinToString("\n"),
                    "Layout issue:",
                    message = errors.toString(),
                )
            },
        )
    }
}
