package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeSettings
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.core.model.east
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.crudeOil
import de.bjrke.factorio.optimizer.common.fixtures.lubricant
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import kotlin.test.Test
import kotlin.test.assertEquals

/** Every fluid network must end at a source, a producer or a sink. */
class LayoutValidationFluidTest : BaseGameCtxTest() {

    private fun pipe(x: Int, y: Int) = PipeEntity(areaTile(x, y), "pipe", water)

    private fun source(x: Int, y: Int) =
        InfinityPipeEntity(
            areaTile(x, y),
            "infinity-pipe",
            water,
            InfinityPipeSettings(water, temperature = 15),
        )

    private fun sink(x: Int, y: Int) = InfinityPipeEntity(areaTile(x, y), "infinity-pipe", water)

    @Test
    fun anUnsourcedNetworkReportsItsWholeBox() {
        val errors = validateLayout(listOf(pipe(1, 0), pipe(2, 0)))

        assertEquals(
            listOf(
                LayoutIssue(
                    "water network without a source, producer or drain at (1,0)",
                    Area(1, 0, 2, 1),
                ),
            ),
            errors,
        )
    }

    @Test
    fun onlyTheUnsourcedNetworkOfAFluidIsReported() {
        val errors = validateLayout(listOf(source(-1, 0), pipe(0, 0), pipe(5, 0), pipe(6, 0)))
        val network =
            errors.singleOrNull { it.area.x in 5..6 }
                ?: error("no network error: ${errors.joinToString { it.message }}")

        assertEquals("water network without a source, producer or drain at (5,0)", network.message)
        assertEquals(Area(5, 0, 2, 1), network.area)
    }

    @Test
    fun aSourcedOrSunkNetworkIsAccepted() {
        assertEquals(emptyList(), validateLayout(listOf(source(0, 0), pipe(1, 0), pipe(2, 0))))
        assertEquals(emptyList(), validateLayout(listOf(sink(0, 0), pipe(1, 0))))
    }

    @Test
    fun differentFluidsKeepTheirOwnNetworks() {
        val crude = PipeEntity(areaTile(5, 0), "pipe", crudeOil)
        val errors = validateLayout(listOf(source(0, 0), pipe(1, 0), crude))

        assertEquals(
            listOf(
                LayoutIssue(
                    "crude-oil network without a source, producer or drain at (5,0)",
                    Area(5, 0, 1, 1),
                ),
            ),
            errors,
        )
    }

    @Test
    fun adjacentFluidsDoNotShareASource() {
        val crude = PipeEntity(areaTile(2, 0), "pipe", crudeOil)
        val errors = mutableListOf<LayoutIssue>()

        validateFluidNetworks(listOf(source(0, 0), pipe(1, 0), crude), errors)

        assertEquals(
            listOf(
                LayoutIssue(
                    "crude-oil network without a source, producer or drain at (2,0)",
                    Area(2, 0, 1, 1),
                ),
            ),
            errors,
        )
    }

    @Test
    fun aMachineOutputIsAProducer() {
        val machine = MachineEntity(Factory.CHEMICAL_PLANT, Area(0, 0, 3, 3), "lubricant")
        val port =
            prototypeFluidPorts(machine.factory, machine.direction, machine.mirror).first {
                Io.OUTPUT in it.flow.io
            }
        val entities: List<LayoutEntity> =
            listOf(
                machine,
                PipeEntity((machine.area.topLeft + port.tile).area(), "pipe", lubricant),
            )

        assertEquals(emptyList(), validateLayout(entities))
    }

    @Test
    fun aMachineOutputDoesNotSourceAnotherFluid() {
        val machine = MachineEntity(Factory.CHEMICAL_PLANT, Area(0, 0, 3, 3), "lubricant")
        val port =
            prototypeFluidPorts(machine.factory, machine.direction, machine.mirror).first {
                Io.OUTPUT in it.flow.io
            }
        val output = machine.area.topLeft + port.tile
        val foreign = output.east()
        val entities: List<LayoutEntity> =
            listOf(
                machine,
                PipeEntity(output.area(), "pipe", water),
                PipeEntity(foreign.area(), "pipe", crudeOil),
            )
        val errors = mutableListOf<LayoutIssue>()

        validateFluidNetworks(entities, errors)

        assertEquals(
            listOf(
                LayoutIssue(
                    "crude-oil network without a source, producer or drain at $foreign",
                    foreign.area(),
                ),
            ),
            errors,
        )
    }
}
