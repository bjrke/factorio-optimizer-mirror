package de.bjrke.factorio.optimizer.common.blueprint.layout.entity

import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** One inserter material case: the stored set, the materials it should know, and its label. */
private data class InserterMaterialCase(
    val materials: Set<Material>,
    val present: List<Material>,
    val absent: Material,
    val label: String,
)

class LayoutEntityTest : BaseGameCtxTest() {

    /** A burner machine draws no power, so the pole pass must not cover its body. */
    @Test
    fun machinePowerNeedFollowsTheFactory() =
        assertTableOf(
            MachineEntity(
                Factory.STONE_FURNACE,
                Area(2, 3, 2, 2),
                "iron-plate",
            ) to false,
            MachineEntity(
                Factory.BIOCHAMBER,
                Area(2, 3, 3, 3),
                "bioflux",
            ) to false,
            MachineEntity(
                Factory.ASSEMBLING_MACHINE_3,
                Area(2, 3, 3, 3),
                "iron-gear-wheel",
            ) to true,
        ) { (machine, powered) ->
            assertEquals(powered, machine.isPowered, machine.name)
        }

    @Test
    fun anInserterExposesItsMaterialSetAndDeterministicLabel() =
        assertTableOf(
            InserterMaterialCase(
                materials = setOf(ironPlate),
                present = listOf(ironPlate),
                absent = copperPlate,
                label = "iron-plate",
            ),
            InserterMaterialCase(
                materials = setOf(ironPlate, copperPlate),
                present = listOf(ironPlate, copperPlate),
                absent = gear,
                label = "copper-plate, iron-plate",
            ),
            InserterMaterialCase(
                materials = setOf(copperPlate, ironPlate),
                present = listOf(ironPlate, copperPlate),
                absent = gear,
                label = "copper-plate, iron-plate",
            ),
        ) { case ->
            val inserter =
                InserterEntity(
                    Area(0, 0, 1, 1),
                    "fast-inserter",
                    case.materials,
                    Direction.NORTH,
                    long = false,
                )
            assertAll(
                { assertEquals(case.materials, inserter.materials) },
                { assertEquals(case.label, inserter.materialLabel) },
                { assertEquals(emptyList(), case.present.filterNot(inserter::hasMaterial)) },
                { assertFalse(inserter.hasMaterial(case.absent)) },
            )
        }

    @Test
    fun anInserterNeedsAtLeastOneMaterial() {
        assertFailsWith<IllegalArgumentException> {
            InserterEntity(
                Area(0, 0, 1, 1),
                "fast-inserter",
                emptySet(),
                Direction.NORTH,
                long = false,
            )
        }
    }
}
