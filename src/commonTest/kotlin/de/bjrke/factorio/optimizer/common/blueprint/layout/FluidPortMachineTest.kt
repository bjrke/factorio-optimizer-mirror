package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.electrolyte
import de.bjrke.factorio.optimizer.common.fixtures.steam
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FluidPortMachineTest : BaseGameCtxTest() {

    private fun electromagneticPlant(
        x: Int,
        direction: Direction,
        mirror: Boolean,
        outputs: List<Material>,
    ) =
        FluidPortMachine(
            area = Area(x, 0, 4, 4),
            factory = Factory.ELECTROMAGNETIC_PLANT,
            direction = direction,
            mirror = mirror,
            fluidInputs = emptyList(),
            fluidOutputs = outputs,
        )

    private fun boiler(x: Int, inputs: List<Material>) =
        FluidPortMachine(
            area = Area(x, 0, 3, 2),
            factory = Factory.BOILER,
            direction = Direction.SOUTH,
            mirror = false,
            fluidInputs = inputs,
            fluidOutputs = listOf(steam),
        )

    @Test
    fun aTouchingOutputPortOfTheSameFluidConnectsDirectly() {
        val left =
            electromagneticPlant(0, Direction.EAST, mirror = false, outputs = listOf(electrolyte))
        val right =
            electromagneticPlant(4, Direction.WEST, mirror = true, outputs = listOf(electrolyte))
        val port = Coordinate(4, 1)

        assertTrue(connectsToNeighborPort(left, port, electrolyte, Io.OUTPUT, right))
        assertFalse(connectsToNeighborPort(left, port, water, Io.OUTPUT, right))
        assertFalse(connectsToNeighborPort(left, port, electrolyte, Io.INPUT, right))
    }

    @Test
    fun aTouchingOutputPortOfAnotherFluidDoesNotConnect() {
        val left =
            electromagneticPlant(0, Direction.EAST, mirror = false, outputs = listOf(electrolyte))
        val right = electromagneticPlant(4, Direction.WEST, mirror = true, outputs = listOf(water))

        assertFalse(connectsToNeighborPort(left, Coordinate(4, 1), electrolyte, Io.OUTPUT, right))
    }

    @Test
    fun eachFluidResultMatchesOnlyItsOwnTouchingPort() {
        val left =
            electromagneticPlant(
                0,
                Direction.EAST,
                mirror = false,
                outputs = listOf(water, electrolyte),
            )
        val right =
            electromagneticPlant(
                4,
                Direction.WEST,
                mirror = true,
                outputs = listOf(water, electrolyte),
            )

        assertTrue(connectsToNeighborPort(left, Coordinate(4, 1), electrolyte, Io.OUTPUT, right))
        assertFalse(connectsToNeighborPort(left, Coordinate(4, 1), water, Io.OUTPUT, right))
    }

    @Test
    fun aTouchingChainedInputConnectsOnlyForChainedMachinesWithOneFluid() {
        val left = boiler(0, listOf(water))
        val right = boiler(3, listOf(water))
        val port = Coordinate(2, 0)

        assertTrue(connectsToNeighborPort(right, port, water, Io.INPUT, left))
        assertFalse(connectsToNeighborPort(right, port, steam, Io.INPUT, left))
        assertFalse(
            connectsToNeighborPort(right, port, water, Io.INPUT, boiler(3, listOf(water, steam))),
        )
        assertFalse(
            connectsToNeighborPort(
                right,
                port,
                water,
                Io.INPUT,
                left.copy(factory = Factory.STEEL_FURNACE),
            ),
        )
    }
}
