package de.bjrke.factorio.optimizer.common.blueprint.placing.special

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutPlacer
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entityAt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.layout.placePipe
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validatePower
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.area
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.steelPlate
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.factorio.optimizer.common.fixtures.water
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
    fun aPoleSearchAtTheBoardEdgeReportsInsteadOfThrowing() {
        val area = Area(0, 0, 3, 3)
        val entity = MachineEntity(Factory.ELECTRIC_FURNACE, area, "iron-plate")
        val placer = testPlacer(area).also { it.place(entity) }

        placePoles(placer)

        val failures = mutableListOf<LayoutIssue>()
        validatePower(placer.placed, smallPole.supplyRadius, failures)
        assertAll(
            { assertEquals(emptyList(), poles(placer)) },
            {
                assertEquals(
                    listOf(
                        LayoutIssue("electric-furnace at (0,0) has no power pole", area),
                    ),
                    failures,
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

    /**
     * A mixed band whose two input belts fill the machine edge with three inserters per machine.
     * The belts above and the machines below leave a medium pole no free tile in the inserters'
     * supply square, so the pole pass tunnels the near belt under a pole at a long inserter's
     * column instead of leaving the row unpowered.
     */
    @Test
    fun aFullyPackedInserterRowTunnelsTheBeltUnderItsPole() {
        val placer = testPlacer()
        val mediumPole = PoleStats(supplyRadius = 3, wireReach = 9.0)
        for (x in 1..12) {
            // the row above's product belt, the band's far and near input belts
            placer.placeBelt(Coordinate(x, 1), steelPlate, Direction.EAST)
            placer.placeBelt(Coordinate(x, 2), steelPlate, Direction.EAST)
            placer.placeBelt(Coordinate(x, 3), copperPlate, Direction.EAST)
        }
        for (left in listOf(1, 4, 7)) {
            placer.place(
                MachineEntity(Factory.ASSEMBLING_MACHINE_3, Area(left, 5, 3, 3), "battery"),
            )
            placer.place(inserter(Coordinate(left, 4), copperPlate, long = false))
            placer.place(inserter(Coordinate(left + 1, 4), copperPlate, long = false))
            placer.place(inserter(Coordinate(left + 2, 4), steelPlate, long = true))
        }

        PowerPlacer(placer, 0, PowerPole.MEDIUM_ELECTRIC_POLE, mediumPole).place()

        val poleTiles = poles(placer).map { it.area.topLeft }
        val covered = poleTiles.flatMapTo(mutableSetOf()) { it.area().grow(3) }
        val inserterEnds =
            placer.placed.filterIsInstance<InserterEntity>().flatMap {
                val reach = if (it.long) 2 else 1
                listOf(
                    it.area.topLeft + it.direction.step * reach,
                    it.area.topLeft - it.direction.step * reach,
                )
            }
        assertAll(
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
            {
                assertEquals(
                    emptyList(),
                    placer.placed.filter { it.isPowered && it.area.none(covered::contains) },
                    "unpowered entities",
                )
            },
            {
                assertTrue(
                    placer.placed.any { it is UndergroundBeltEntity },
                    "the packed row's belt did not tunnel under a pole",
                )
            },
            { assertTrue(inserterEnds.none(poleTiles::contains), "a pole took an inserter end") },
        )
    }

    /**
     * The reported Vulcanus heat-exchanger shape: a wall of belts hides the straight line between
     * two pole clusters, so the bridge must follow the free tiles around the wall instead of
     * stopping. Both clusters have to end up in one wired network.
     */
    @Test
    fun aBridgeDetoursWhenTheStraightLineIsWalledOff() {
        val placer = testPlacer()
        val mediumPole = PoleStats(supplyRadius = 3, wireReach = 9.0)
        placer.place(MachineEntity(Factory.ASSEMBLING_MACHINE_3, Area(0, 3, 3, 3), "battery"))
        placer.place(MachineEntity(Factory.ASSEMBLING_MACHINE_3, Area(12, 3, 3, 3), "battery"))
        for (y in 1..3) {
            for (x in 4..9) placer.placeBelt(Coordinate(x, y), ironPlate, Direction.EAST)
        }

        PowerPlacer(placer, 0, PowerPole.MEDIUM_ELECTRIC_POLE, mediumPole).place()

        val errors = mutableListOf<LayoutIssue>()
        validatePower(placer.placed, supplyRadius = 3, errors)
        assertAll(
            { assertEquals(emptyList(), errors) },
            { assertEquals(emptyList(), validateLayout(placer.placed)) },
        )
    }

    /**
     * The fallback is a straight belt only: when the row bends within the tunnel's reach, the two
     * tunnel ends would feed a belt that no longer continues the row, so the tile cannot be
     * borrowed. With the whole supply square filled, the inserter stays unpowered instead of the
     * pole cutting a lane.
     */
    @Test
    fun aBeltThatBendsIsNotBorrowedForAPole() {
        val placer = packedSupplySquare()
        for (y in 3..6) placer.placeBelt(Coordinate(5, y), copperPlate, Direction.NORTH)
        placer.placeBelt(Coordinate(5, 1), copperPlate, Direction.EAST)
        placer.placeBelt(Coordinate(5, 2), copperPlate, Direction.SOUTH)
        placer.placeBelt(Coordinate(5, 7), copperPlate, Direction.EAST)

        placePoleOverPackedSquare(placer)

        assertNoBeltBorrowed(placer)
    }

    /** A belt whose neighbours carry a different load looks straight but would lose that load. */
    @Test
    fun aBeltWithAnotherLoadIsNotBorrowedForAPole() {
        val placer = packedSupplySquare()
        for (y in 3..6) placer.placeBelt(Coordinate(5, y), copperPlate, Direction.NORTH)
        placer.placeBelt(Coordinate(5, 1), copperPlate, Direction.NORTH)
        placer.placeBelt(Coordinate(5, 2), ironPlate, Direction.NORTH)
        placer.placeBelt(Coordinate(5, 7), ironPlate, Direction.NORTH)

        placePoleOverPackedSquare(placer)

        assertNoBeltBorrowed(placer)
    }

    /**
     * An inserter whose whole 3x3 supply square is taken. Its pole has no free tile, so only a belt
     * tile in the column at x = 5 could host it.
     */
    private fun packedSupplySquare(): LayoutPlacer {
        val placer = testPlacer()
        placer.place(inserter(Coordinate(4, 4), copperPlate, long = false))
        for (tile in
            listOf(
                Coordinate(3, 3),
                Coordinate(4, 3),
                Coordinate(3, 4),
                Coordinate(3, 5),
                Coordinate(4, 5),
            )) {
            placer.placePipe(tile, water)
        }
        return placer
    }

    private fun placePoleOverPackedSquare(placer: LayoutPlacer) =
        PowerPlacer(
                placer,
                0,
                PowerPole.SMALL_ELECTRIC_POLE,
                PoleStats(supplyRadius = 1, wireReach = 7.5),
            )
            .place()

    /** No tunnel and no pole: every belt tile in the square was unfit to bury. */
    private fun assertNoBeltBorrowed(placer: LayoutPlacer) =
        assertAll(
            {
                assertEquals(
                    emptyList(),
                    placer.placed.filterIsInstance<UndergroundBeltEntity>(),
                    "an unfit belt was tunnelled under a pole",
                )
            },
            {
                assertEquals(
                    emptyList(),
                    poles(placer),
                    "no free tile and no straight belt to borrow",
                )
            },
        )

    private fun placePoles(placer: LayoutPlacer) =
        PowerPlacer(placer, 0, PowerPole.SMALL_ELECTRIC_POLE, smallPole).place()

    private fun poles(placer: LayoutPlacer) = placer.placed.filterIsInstance<PoleEntity>()

    private fun machine(factory: Factory) =
        MachineEntity(factory, Area(4, 4, 3, 3), recipe = "iron-plate")

    private fun inserter(topLeft: Coordinate) =
        InserterEntity(
            area = topLeft.area(),
            name = "fast-inserter",
            materials = setOf(ironPlate),
            direction = Direction.EAST,
            long = false,
        )

    private fun inserter(topLeft: Coordinate, material: Material, long: Boolean) =
        InserterEntity(
            area = topLeft.area(),
            name = if (long) "long-handed-inserter" else "fast-inserter",
            materials = setOf(material),
            direction = Direction.NORTH,
            long = long,
        )

    private fun placerWith(vararg entities: LayoutEntity) =
        testPlacer().also { placer -> entities.forEach(placer::place) }
}
