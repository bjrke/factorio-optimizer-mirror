package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.uranium235
import de.bjrke.factorio.optimizer.common.fixtures.uranium238
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** One single-material wording case: the source, drop and wanted material, plus the report. */
private data class SingleMaterialCase(
    val source: Material,
    val drop: Material,
    val wanted: Material,
    val expected: String,
)

class LayoutValidationInserterTest : BaseGameCtxTest() {

    private fun inserter(
        x: Int,
        y: Int,
        materials: Set<Material> = setOf(ironPlate),
        filters: Set<Material> = emptySet(),
    ) =
        InserterEntity(
            areaTile(x, y),
            "fast-inserter",
            materials,
            EAST,
            long = false,
            filters = filters,
        )

    private fun belt(x: Int, y: Int, material: Material = ironPlate) =
        BeltEntity(areaTile(x, y), "transport-belt", material, EAST)

    private fun mixedBelt(x: Int, y: Int, load: LaneLoad) =
        BeltEntity(areaTile(x, y), "transport-belt", EAST, load)

    @Test
    fun anInserterWithoutASourceIsReported() {
        val inserter = inserter(0, 0)
        val errors = validateLayout(listOf(inserter, belt(-1, 0)))

        assertNotNull(errors.firstOrNull { "has no source" in it.message }, errors.toString())
    }

    @Test
    fun anInserterBetweenTwoMatchingBeltsIsAccepted() {
        val entities = listOf(belt(1, 0), inserter(0, 0), belt(-1, 0))

        assertEquals(emptyList(), validateLayout(entities))
    }

    @Test
    fun aMixedInserterBetweenBeltsCarryingBothMaterialsIsAccepted() {
        val both = LaneLoad.mixed(ironPlate, copperPlate)
        val entities =
            listOf(
                mixedBelt(1, 0, both),
                inserter(0, 0, setOf(ironPlate, copperPlate)),
                mixedBelt(-1, 0, both),
            )

        assertEquals(emptyList(), validateLayout(entities))
    }

    @Test
    fun aSourceBeltMissingTheSecondMaterialNamesIt() {
        val both = LaneLoad.mixed(ironPlate, copperPlate)
        val entities =
            listOf(
                belt(1, 0, ironPlate),
                inserter(0, 0, setOf(ironPlate, copperPlate)),
                mixedBelt(-1, 0, both),
            )

        assertEquals(
            listOf(
                LayoutIssue(
                    "inserter at (0,0) draws iron-plate instead of copper-plate",
                    areaTile(0, 0),
                ),
            ),
            validateLayout(entities),
        )
    }

    @Test
    fun aDropBeltMissingTheSecondMaterialNamesIt() {
        val both = LaneLoad.mixed(ironPlate, copperPlate)
        val entities =
            listOf(
                mixedBelt(1, 0, both),
                inserter(0, 0, setOf(ironPlate, copperPlate)),
                belt(-1, 0, ironPlate),
            )

        assertEquals(
            listOf(
                LayoutIssue(
                    "inserter at (0,0) drops iron-plate instead of copper-plate",
                    areaTile(0, 0),
                ),
            ),
            validateLayout(entities),
        )
    }

    @Test
    fun aFilteredOutputInserterIsAcceptedWhenItsFilterIsOneOfItsMaterials() {
        val machine = MachineEntity(Factory.CENTRIFUGE, areaTile(1, 0), "uranium-processing")
        val entities =
            listOf(
                machine,
                inserter(0, 0, setOf(uranium235), filters = setOf(uranium235)),
                belt(-1, 0, uranium235),
            )

        assertEquals(emptyList(), validateLayout(entities))
    }

    @Test
    fun anInserterFilterOutsideItsMaterialsIsReported() {
        val entities =
            listOf(
                belt(1, 0, ironPlate),
                inserter(0, 0, setOf(ironPlate), filters = setOf(copperPlate)),
                belt(-1, 0, ironPlate),
            )

        assertEquals(
            listOf(
                LayoutIssue(
                    "inserter at (0,0) filters for copper-plate it does not move",
                    areaTile(0, 0),
                ),
            ),
            validateLayout(entities),
        )
    }

    @Test
    fun aMultiResultOutputInserterReportsTheMissingResultOnItsDropBelt() {
        val machine = MachineEntity(Factory.CENTRIFUGE, areaTile(1, 0), "uranium-processing")
        val entities =
            listOf(
                machine,
                inserter(0, 0, setOf(uranium235, uranium238)),
                belt(-1, 0, uranium235),
            )

        assertEquals(
            listOf(
                LayoutIssue(
                    "inserter at (0,0) drops uranium-235 instead of uranium-238",
                    areaTile(0, 0),
                ),
            ),
            validateLayout(entities),
        )
    }

    @Test
    fun aSpoilingInputAcceptsTheResultThatAlreadySpoiledOnItsBelt() {
        val inserter =
            inserter(
                    0,
                    0,
                    materials = setOf(ironPlate),
                    filters = setOf(ironPlate, copperPlate),
                )
                .copy(spoilResult = copperPlate)
        val entities =
            listOf(
                belt(1, 0, ironPlate),
                inserter,
                belt(-1, 0, ironPlate),
            )

        assertEquals(emptyList(), validateLayout(entities))
    }

    @Test
    fun singleMaterialMessagesKeepTheirWording() {
        assertTableOf(
            SingleMaterialCase(
                ironPlate,
                copperPlate,
                copperPlate,
                "inserter at (0,0) draws iron-plate instead of copper-plate",
            ),
            SingleMaterialCase(
                copperPlate,
                ironPlate,
                copperPlate,
                "inserter at (0,0) drops iron-plate instead of copper-plate",
            ),
        ) { case ->
            val entities =
                listOf(
                    belt(1, 0, case.source),
                    inserter(0, 0, setOf(case.wanted)),
                    belt(-1, 0, case.drop),
                )

            assertEquals(
                listOf(LayoutIssue(case.expected, areaTile(0, 0))),
                validateLayout(entities),
            )
        }
    }
}
