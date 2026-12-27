package de.bjrke.factorio.optimizer.common.blueprint.planning.plan

import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironBacteria
import de.bjrke.factorio.optimizer.common.fixtures.ironBacteriaSpoilingRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironPlateRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.SpoilingChest
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

class MachineBodyTest : BaseGameCtxTest() {

    @Test
    fun aSpoilingRecipeIsBuiltAsAFilteringChestBody() {
        val body = production(ironBacteriaSpoilingRecipe, Factory.SPOILING).machineBody()

        assertAll(
            { assertEquals(SpoilingChestMachine, body) },
            { assertEquals(1, body.size.width) },
            { assertEquals(1, body.size.height) },
            { assertEquals("steel-chest", body.blueprintName(SpoilingChest.STEEL)) },
            { assertEquals("wooden-chest", body.blueprintName(SpoilingChest.WOODEN)) },
            { assertEquals(emptyList(), body.fluidPorts(Direction.NORTH, false)) },
        )
    }

    @Test
    fun spoilingDirectLinksFilterBothSides() {
        val production = production(ironBacteriaSpoilingRecipe, Factory.SPOILING)
        val body = production.machineBody()

        assertAll(
            {
                assertEquals(
                    InserterFilter(filters = setOf(ironOre)),
                    body.linkInserterFilter(production, producer = true, ironOre),
                )
            },
            {
                assertEquals(
                    InserterFilter(filters = setOf(ironBacteria, ironOre), spoilResult = ironOre),
                    body.linkInserterFilter(production, producer = false, ironBacteria),
                )
            },
            {
                assertEquals(
                    InserterFilter(filters = setOf(ironBacteria, ironOre), spoilResult = ironOre),
                    body.beltInserterFilter(production, Io.INPUT, setOf(ironBacteria)),
                )
            },
        )
    }

    @Test
    fun aRecipeMachineLeavesDirectLinksUnfiltered() {
        val production = production(ironPlateRecipe, Factory.ASSEMBLING_MACHINE_3)
        val body = production.machineBody()

        assertAll(
            { assertEquals(FactoryMachine(Factory.ASSEMBLING_MACHINE_3), body) },
            { assertEquals(InserterFilter(), body.linkInserterFilter(production, true, ironOre)) },
            { assertEquals(InserterFilter(), body.linkInserterFilter(production, false, ironOre)) },
        )
    }
}
