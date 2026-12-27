package de.bjrke.factorio.optimizer.jvm

import de.bjrke.factorio.optimizer.common.core.model.BIOCHAMBER_FUEL_NAME
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class CliListingTest : BaseGameCtxTest() {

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
    fun theListingScalesWithTheNormalizeTarget() {
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val code =
            runCli(
                arrayOf("iron-plate", "--base-game", "--normalize=2", "--listing"),
                out = { output += it },
                err = { errors += it },
            )
        val text = output.joinToString("\n")

        assertAll(
            { assertEquals(0, code) },
            { assertEquals(emptyList(), errors) },
            { assertContains(text, "3.2 x iron-plate in", message = text) },
            { assertContains(text, "in  iron-ore: 2.0 ->", message = text) },
        )
    }
}
