package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.PlannedRow
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.blueprint.printing.json.toJson
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.jelly
import de.bjrke.factorio.optimizer.common.fixtures.spoilage
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Spoiling rows are real chests with filtered inserters, not pseudo machines. */
class BlueprintSpoilingTest : BaseGameCtxTest() {

    @Test
    fun steelSpoilingTargetWritesChestsAndExactFilters() {
        val layout = Layout("spoilage", surface = Surface.GLEBA)
        val entities = wireEntities(layout)
        val chests = entities.filter { it["name"] == JsonPrimitive("steel-chest") }
        val inserters = entities.filter {
            (it["name"] as? JsonPrimitive)?.content?.endsWith("inserter") == true
        }
        val inputFilter =
            Json.parseToJsonElement(
                """[{"index":1,"name":"jelly","quality":"normal","comparator":"=","count":1},""" +
                    """{"index":2,"name":"spoilage","quality":"normal","comparator":"=","count":1}]""",
            )
        val outputFilter =
            Json.parseToJsonElement(
                """[{"index":1,"name":"spoilage","quality":"normal","comparator":"=","count":1}]""",
            )
        val spoiling = spoilingRow(layout)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(2, spoiling.machines.size) },
            { assertEquals(setOf(jelly), spoiling.links.mapTo(mutableSetOf()) { it.material }) },
            { assertEquals(1, chests.size) },
            { assertEquals(emptyList(), chests.filter { "recipe" in it }) },
            {
                assertEquals(
                    emptyList(),
                    entities.filter { it["name"] == JsonPrimitive("spoilage") },
                )
            },
            { assertEquals(1, inserters.count { it["filters"] == inputFilter }) },
            { assertEquals(1, inserters.count { it["filters"] == outputFilter }) },
            {
                assertEquals(
                    emptyList(),
                    inserters.filter {
                        "filters" in it && it["use_filters"] != JsonPrimitive(true)
                    },
                )
            },
            { assertEquals("steel-chest", layout.blueprint.icons[1].name) },
        )
    }

    @Test
    fun woodenSelectionUsesWoodenChests() {
        // jelly is inserter-limited in both chests at this rate, so the smaller chest sizes the
        // same single machine; the capacity difference is covered by SpoilingPlanTest.
        val layout =
            Layout(
                "spoilage",
                surface = Surface.GLEBA,
                beltEnd = BeltEnd.WOODEN_CHEST,
            )
        val chests =
            layout.entities.filterIsInstance<ChestEntity>().filter {
                it.name == "wooden-chest" && it.bar == null
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(2, spoilingRow(layout).machines.size) },
            { assertEquals(1, chests.size) },
            { assertEquals("wooden-chest", layout.blueprint.icons[1].name) },
        )
    }

    @Test
    fun carbonBuildsADirectFeedBandThroughTheSpoilingChest() {
        val layout = layoutFromUrl("http://localhost:8080/#/0.25/carbon/CFSXbgmry/1/2/10/-")
        val band = spoilingRow(layout)
        val filters =
            wireEntities(layout)
                .filter { it["name"] == JsonPrimitive("bulk-inserter") }
                .mapNotNull { it["filters"] }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            {
                assertEquals(
                    setOf("jellynut-processing", "jelly-spoiling", "burnt-spoilage"),
                    band.machines.mapTo(mutableSetOf()) { it.recipe.name },
                )
            },
            {
                assertEquals(
                    setOf(jelly, spoilage),
                    band.links.mapTo(mutableSetOf()) { it.material },
                )
            },
            { assertContainsNot(layout.plan.beltMaterials, jelly) },
            { assertContainsNot(layout.plan.beltMaterials, spoilage) },
            {
                assertEquals(
                    setOf(
                        Json.parseToJsonElement(
                            """[{"index":1,"name":"jelly","quality":"normal","comparator":"=","count":1},""" +
                                """{"index":2,"name":"spoilage","quality":"normal","comparator":"=","count":1}]""",
                        ),
                        Json.parseToJsonElement(
                            """[{"index":1,"name":"spoilage","quality":"normal","comparator":"=","count":1}]""",
                        ),
                    ),
                    filters.mapTo(mutableSetOf()) {
                        Json.parseToJsonElement(it.toString())
                    },
                )
            },
        )
    }

    @Test
    fun intermediateSpoilingIsBuiltAsAnUnbandedChestRow() {
        val layout = Layout("iron-plate", surface = Surface.GLEBA)
        val row = spoilingRow(layout)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals("iron-bacteria-spoiling", row.machines.first().recipe.name) },
            { assertEquals(emptyList(), row.links) },
        )
    }

    private fun spoilingRow(layout: Layout): PlannedRow =
        layout.plan.rows.single { row ->
            row.machines.any { it.factory == Factory.SPOILING }
        }

    private fun wireEntities(layout: Layout): List<JsonObject> =
        Json.parseToJsonElement(layout.blueprint.toJson())
            .jsonObject
            .getValue("blueprint")
            .jsonObject
            .getValue("entities")
            .jsonArray
            .map { it.jsonObject }
}
