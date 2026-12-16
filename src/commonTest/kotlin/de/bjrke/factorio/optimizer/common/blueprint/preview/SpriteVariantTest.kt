package de.bjrke.factorio.optimizer.common.blueprint.preview

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinitySettings
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Signal
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpriteVariantTest : BaseGameCtxTest() {

    private fun pipeAt(x: Int, y: Int) = PipeEntity(areaTile(x, y), "pipe", water)

    private fun beltAt(x: Int, y: Int, direction: Direction) =
        BeltEntity(areaTile(x, y), "transport-belt", water, direction)

    private fun splitterAt(x: Int, y: Int, direction: Direction) =
        SplitterEntity(Area(x, y, 2, 1), "splitter", water, direction)

    private fun loaderAt(x: Int, y: Int, io: Io, direction: Direction) =
        LoaderEntity(Area(x, y, 2, 1), "loader", water, io, direction)

    private fun undergroundAt(x: Int, y: Int, direction: Direction, io: Io) =
        UndergroundBeltEntity(areaTile(x, y), "underground-belt", water, direction, io)

    private fun pipeToGroundAt(x: Int, y: Int, direction: Direction, io: Io) =
        PipeToGroundEntity(areaTile(x, y), "pipe-to-ground", water, direction, io)

    private fun inserterAt(x: Int, y: Int, direction: Direction, mirror: Boolean = false) =
        InserterEntity(areaTile(x, y), "inserter", setOf(water), direction, false, mirror)

    private fun machineAt(direction: Direction = Direction.NORTH, mirror: Boolean = false) =
        MachineEntity(
            Factory.ASSEMBLING_MACHINE_1,
            Area(1, 1, 3, 3),
            "iron-gear-wheel",
            direction,
            mirror,
        )

    /** The variant of the centre pipe in a one-tile cross whose [mask] sides hold another pipe. */
    private fun pipeVariantWith(mask: Int): String {
        val sides =
            mapOf(
                Direction.NORTH to 1,
                Direction.EAST to 2,
                Direction.SOUTH to 4,
                Direction.WEST to 8,
            )
        val entities = buildList {
            add(pipeAt(1, 1))
            for ((side, bit) in sides) {
                if (mask and bit != 0) add(pipeAt(1 + side.step.x, 1 + side.step.y))
            }
        }
        return entities.first().spriteVariant(entities.spriteNeighbours())
    }

    @Test
    fun aLoneBeltIsStraightInEveryDirection() =
        assertTableOf(
            Direction.NORTH to "n-s",
            Direction.EAST to "e-s",
            Direction.SOUTH to "s-s",
            Direction.WEST to "w-s",
        ) { (direction, variant) ->
            val belt = beltAt(1, 1, direction)
            assertEquals(variant, belt.spriteVariant(NeighbourLookup.EMPTY))
        }

    @Test
    fun aBeltFedFromTheLeftBendsLeft() {
        val centre = beltAt(1, 1, Direction.EAST)
        val layout = listOf(centre, beltAt(1, 0, Direction.SOUTH))
        assertEquals("e-l", centre.spriteVariant(layout.spriteNeighbours()))
    }

    @Test
    fun aBeltFedFromTheRightBendsRight() {
        val centre = beltAt(1, 1, Direction.EAST)
        val layout = listOf(centre, beltAt(1, 2, Direction.NORTH))
        assertEquals("e-r", centre.spriteVariant(layout.spriteNeighbours()))
    }

    @Test
    fun aSideFeedWithABeltBehindStaysStraight() {
        val centre = beltAt(1, 1, Direction.EAST)
        val layout =
            listOf(
                centre,
                beltAt(0, 1, Direction.EAST),
                beltAt(1, 0, Direction.SOUTH),
            )
        assertEquals("e-s", centre.spriteVariant(layout.spriteNeighbours()))
    }

    @Test
    fun sideFeedsFromBothSidesStayStraight() {
        val centre = beltAt(1, 1, Direction.EAST)
        val layout =
            listOf(
                centre,
                beltAt(1, 0, Direction.SOUTH),
                beltAt(1, 2, Direction.NORTH),
            )
        assertEquals("e-s", centre.spriteVariant(layout.spriteNeighbours()))
    }

    @Test
    fun aBeltBehindThatFacesAwayIsNoFeed() {
        val centre = beltAt(1, 1, Direction.EAST)
        val layout = listOf(centre, beltAt(0, 1, Direction.WEST))
        assertEquals("e-s", centre.spriteVariant(layout.spriteNeighbours()))
    }

    @Test
    fun aBeltAheadNeverBendsTheBelt() {
        val centre = beltAt(1, 1, Direction.EAST)
        val layout = listOf(centre, beltAt(2, 1, Direction.WEST))
        assertEquals("e-s", centre.spriteVariant(layout.spriteNeighbours()))
    }

    @Test
    fun onlyAnUndergroundOutputFeedsTheBeltBesideIt() =
        assertTableOf(
            Io.OUTPUT to "e-l",
            Io.INPUT to "e-s",
        ) { (io, variant) ->
            val centre = beltAt(1, 1, Direction.EAST)
            val layout = listOf(centre, undergroundAt(1, 0, Direction.SOUTH, io))
            assertEquals(variant, centre.spriteVariant(layout.spriteNeighbours()))
        }

    @Test
    fun onlyALoaderOutputFeedsTheBeltBesideIt() =
        assertTableOf(
            Io.OUTPUT to "e-l",
            Io.INPUT to "e-s",
        ) { (io, variant) ->
            val centre = beltAt(1, 1, Direction.EAST)
            val layout = listOf(centre, loaderAt(0, 0, io, Direction.SOUTH))
            assertEquals(variant, centre.spriteVariant(layout.spriteNeighbours()))
        }

    @Test
    fun aSplitterFeedsLikeABelt() {
        val centre = beltAt(1, 1, Direction.EAST)
        val layout = listOf(centre, splitterAt(0, 0, Direction.SOUTH))
        assertEquals("e-l", centre.spriteVariant(layout.spriteNeighbours()))
    }

    @Test
    fun aPipeMaskCountsEveryOpenSide() =
        assertTableOf(*Array(16) { it }) { mask -> assertEquals("m$mask", pipeVariantWith(mask)) }

    @Test
    fun aPipeToGroundOpensOnlyOnItsMouth() =
        assertTableOf(
            Triple(Direction.WEST, Io.OUTPUT, "m2"),
            Triple(Direction.EAST, Io.OUTPUT, "m0"),
            Triple(Direction.EAST, Io.INPUT, "m2"),
        ) { (direction, io, variant) ->
            val centre = pipeAt(1, 1)
            val layout = listOf(centre, pipeToGroundAt(2, 1, direction, io))
            assertEquals(variant, centre.spriteVariant(layout.spriteNeighbours()))
        }

    @Test
    fun anInfinityPipeCountsPipesLikeAPipe() {
        val infinity = InfinityPipeEntity(areaTile(1, 1), "infinity-pipe", water)
        val layout = listOf(infinity, pipeAt(2, 1))
        assertEquals("m2", infinity.spriteVariant(layout.spriteNeighbours()))
    }

    @Test
    fun anInserterNamesItsFacing() =
        assertTableOf(
            Direction.NORTH to "n",
            Direction.EAST to "e",
            Direction.SOUTH to "s",
            Direction.WEST to "w",
        ) { (direction, variant) ->
            assertEquals(variant, inserterAt(1, 1, direction).spriteVariant(NeighbourLookup.EMPTY))
        }

    @Test
    fun aMirroredInserterAsksForMirroredArt() =
        assertEquals(
            "e-m",
            inserterAt(1, 1, Direction.EAST, mirror = true).spriteVariant(NeighbourLookup.EMPTY),
        )

    @Test
    fun aSplitterNamesItsFacing() =
        assertTableOf(
            Direction.NORTH to "n",
            Direction.EAST to "e",
            Direction.SOUTH to "s",
            Direction.WEST to "w",
        ) { (direction, variant) ->
            assertEquals(variant, splitterAt(0, 0, direction).spriteVariant(NeighbourLookup.EMPTY))
        }

    @Test
    fun anUndergroundEndNamesItsFacingAndItsHalf() =
        assertTableOf(
            Triple(Direction.NORTH, Io.INPUT, "n-in"),
            Triple(Direction.NORTH, Io.OUTPUT, "n-out"),
            Triple(Direction.WEST, Io.INPUT, "w-in"),
            Triple(Direction.WEST, Io.OUTPUT, "w-out"),
        ) { (direction, io, variant) ->
            assertEquals(
                variant,
                undergroundAt(1, 1, direction, io).spriteVariant(NeighbourLookup.EMPTY),
            )
        }

    @Test
    fun aLoaderNamesItsFacingAndItsHalf() =
        assertTableOf(
            Triple(Direction.EAST, Io.INPUT, "e-in"),
            Triple(Direction.SOUTH, Io.OUTPUT, "s-out"),
        ) { (direction, io, variant) ->
            assertEquals(
                variant,
                loaderAt(0, 0, io, direction).spriteVariant(NeighbourLookup.EMPTY),
            )
        }

    @Test
    fun aPipeToGroundNamesItsMouth() =
        assertTableOf(
            Triple(Direction.EAST, Io.OUTPUT, "e"),
            Triple(Direction.EAST, Io.INPUT, "w"),
            Triple(Direction.NORTH, Io.INPUT, "s"),
        ) { (direction, io, variant) ->
            assertEquals(
                variant,
                pipeToGroundAt(1, 1, direction, io).spriteVariant(NeighbourLookup.EMPTY),
            )
        }

    @Test
    fun aMachineNamesItsFacingAndMirror() =
        assertTableOf(
            Triple(Direction.NORTH, false, "n"),
            Triple(Direction.EAST, false, "e"),
            Triple(Direction.SOUTH, false, "s"),
            Triple(Direction.WEST, true, "w-m"),
        ) { (direction, mirror, variant) ->
            assertEquals(
                variant,
                machineAt(direction, mirror).spriteVariant(NeighbourLookup.EMPTY),
            )
        }

    @Test
    fun entitiesWithoutConnectionArtAreDefault() =
        assertTableOf(
            ChestEntity(areaTile(1, 1), "wooden-chest"),
            InfinityChestEntity(areaTile(1, 1), "infinity-chest", InfinitySettings()),
            MarkerEntity(areaTile(1, 1), "constant-combinator", Signal(ironPlate)),
            PoleEntity(areaTile(1, 1), "medium-electric-pole"),
        ) { entity ->
            assertEquals(DEFAULT_SPRITE_VARIANT, entity.spriteVariant(NeighbourLookup.EMPTY))
        }

    @Test
    fun aNeighbourLookupAnswersOnEveryTileOfAMultiTileEntity() {
        val machine = machineAt()
        val neighbours = listOf<LayoutEntity>(machine).spriteNeighbours()
        assertAll(
            { assertEquals(machine, neighbours.entityAt(Coordinate(1, 1))) },
            { assertEquals(machine, neighbours.entityAt(Coordinate(3, 3))) },
            { assertNull(neighbours.entityAt(Coordinate(4, 4))) },
        )
    }

    @Test
    fun theEmptyLookupHasNothing() = assertNull(NeighbourLookup.EMPTY.entityAt(Coordinate(0, 0)))
}
