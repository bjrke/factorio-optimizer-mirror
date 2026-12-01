package de.bjrke.factorio.optimizer.common.blueprint.placing.special

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.PoleStats
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A burner machine (furnace, biochamber, captive biter spawner) runs on fuel instead of the
 * electric grid, so its body needs no pole; the inserters around it still do.
 */
class PowerPlacerTest : BaseGameCtxTest() {

    private val smallPole = PoleStats(supplyRadius = 2, wireReach = 7.5)

    @Test
    fun aBurnerMachineNeedsNoPole() {
        val placer = placerWith(machine(Factory.STONE_FURNACE))

        placePoles(placer)

        assertEquals(emptyList(), poles(placer))
    }

    @Test
    fun anElectricMachineIsCovered() {
        val placer = placerWith(machine(Factory.ELECTRIC_FURNACE))

        placePoles(placer)

        assertAll(
            { assertEquals(1, poles(placer).size) },
            {
                assertEquals(
                    PowerPole.SMALL_ELECTRIC_POLE.identifier,
                    poles(placer).single().name,
                )
            },
        )
    }

    @Test
    fun nearbyPolesAreWiredAndTheTileQuerySeesTheWire() {
        val left = PoleEntity(Area(4, 4, 1, 1), PowerPole.SMALL_ELECTRIC_POLE.identifier)
        val right = PoleEntity(Area(8, 4, 1, 1), PowerPole.SMALL_ELECTRIC_POLE.identifier)
        val placer = placerWith(left, right)

        placePoles(placer)

        val wired = poles(placer)
        assertAll(
            { assertEquals(listOf(2), wired[0].neighbors) },
            { assertEquals(listOf(1), wired[1].neighbors) },
            { assertEquals(wired[0], placer.entityAt(left.area.topLeft)) },
            { assertEquals(wired[1], placer.entityAt(right.area.topLeft)) },
        )
    }

    @Test
    fun aBurnerMachineRowStillPowersItsInserter() {
        val inserter = inserter(Coordinate(3, 5))
        val placer = placerWith(machine(Factory.STONE_FURNACE), inserter)

        placePoles(placer)

        val covered = poles(placer).flatMapTo(mutableSetOf()) { it.area.topLeft.area().grow(2) }
        assertAll(
            { assertTrue(poles(placer).isNotEmpty(), "no pole at all") },
            { assertTrue(inserter.area.topLeft in covered, "the inserter is outside the poles") },
        )
    }

    private fun placePoles(placer: LayoutPlacer) =
        PowerPlacer(placer, 0, PowerPole.SMALL_ELECTRIC_POLE, smallPole).place()

    private fun poles(placer: LayoutPlacer) = placer.placed.filterIsInstance<PoleEntity>()

    private fun machine(factory: Factory) =
        MachineEntity(factory, Area(4, 4, 3, 3), recipe = "iron-plate")

    private fun inserter(topLeft: Coordinate) =
        InserterEntity(
            area = topLeft.area(),
            name = "fast-inserter",
            material = ironPlate,
            direction = Direction.EAST,
            long = false,
        )

    private fun placerWith(vararg entities: LayoutEntity) =
        testPlacer().also { placer -> entities.forEach(placer::place) }
}
