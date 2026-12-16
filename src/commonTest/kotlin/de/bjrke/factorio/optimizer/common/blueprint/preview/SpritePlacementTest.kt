package de.bjrke.factorio.optimizer.common.blueprint.preview

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpritePlacementTest : BaseGameCtxTest() {

    private fun entry(file: String) = SpriteEntry(SpriteRef(file, 0.0, 0.0, 1.0, 1.0))

    private val catalog =
        SpriteCatalog(
            mapOf(
                "assembling-machine-3" to
                    mapOf(
                        DEFAULT_SPRITE_VARIANT to entry("assembling-machine-3/default.png"),
                        "default-m" to entry("assembling-machine-3/default-m.png"),
                    ),
                "chemical-plant" to
                    mapOf(
                        "n" to entry("chemical-plant/n.png"),
                        "n-m" to entry("chemical-plant/n-m.png"),
                    ),
                "transport-belt" to
                    mapOf(
                        "n-s" to entry("transport-belt/n-s.png"),
                        "n-l" to entry("transport-belt/n-l.png"),
                    ),
                "underground-belt" to mapOf("n-out" to entry("underground-belt/n-out.png")),
                "inserter" to
                    mapOf(
                        "n" to entry("inserter/n.png"),
                        "n-m" to entry("inserter/n-m.png"),
                    ),
                "pipe" to
                    mapOf(
                        "m1" to entry("pipe/m1.png"),
                        DEFAULT_SPRITE_VARIANT to entry("pipe/default.png"),
                    ),
                "wooden-chest" to
                    mapOf(DEFAULT_SPRITE_VARIANT to entry("wooden-chest/default.png")),
            ),
        )

    private fun machineAt(
        direction: Direction,
        mirror: Boolean = false,
        factory: Factory = Factory.ASSEMBLING_MACHINE_3,
    ) = MachineEntity(factory, Area(1, 1, 3, 3), "iron-gear-wheel", direction, mirror)

    private fun beltAt(direction: Direction) =
        BeltEntity(areaTile(1, 1), "transport-belt", water, direction)

    @Test
    fun anExactVariantIsDrawnUpright() {
        val belt = beltAt(Direction.NORTH)
        assertEquals(
            SpritePlacement(entry("transport-belt/n-s.png")),
            catalog.placement(belt, listOf(belt).spriteNeighbours()),
        )
    }

    @Test
    fun aMachineInAnotherDirectionUsesTheNorthArtRotated() =
        assertTableOf(
            Direction.EAST to 90,
            Direction.SOUTH to 180,
            Direction.WEST to 270,
        ) { (direction, rotation) ->
            val machine = machineAt(direction, factory = Factory.CHEMICAL_PLANT)
            assertEquals(
                SpritePlacement(entry("chemical-plant/n.png"), rotation),
                catalog.placement(machine, NeighbourLookup.EMPTY),
            )
        }

    @Test
    fun aMirroredMachineUsesTheMirroredNorthArtRotated() =
        assertEquals(
            SpritePlacement(entry("chemical-plant/n-m.png"), 90),
            catalog.placement(
                machineAt(Direction.EAST, mirror = true, factory = Factory.CHEMICAL_PLANT),
                NeighbourLookup.EMPTY,
            ),
        )

    @Test
    fun aMachineWithoutDirectionArtIsDrawnUnrotated() =
        assertTableOf(
            Triple(Direction.EAST, false, "assembling-machine-3/default.png"),
            Triple(Direction.SOUTH, false, "assembling-machine-3/default.png"),
            Triple(Direction.SOUTH, true, "assembling-machine-3/default-m.png"),
        ) { (direction, mirror, file) ->
            val machine = machineAt(direction, mirror)
            assertEquals(
                SpritePlacement(entry(file)),
                catalog.placement(machine, NeighbourLookup.EMPTY),
            )
        }

    @Test
    fun aCurvedBeltKeepsItsShapeWhenItFallsBackToTheNorthArt() {
        val belt = beltAt(Direction.EAST)
        val feeder = BeltEntity(areaTile(1, 0), "transport-belt", water, Direction.SOUTH)
        assertEquals(
            SpritePlacement(entry("transport-belt/n-l.png"), 90),
            catalog.placement(belt, listOf<LayoutEntity>(belt, feeder).spriteNeighbours()),
        )
    }

    @Test
    fun anUndergroundEndKeepsItsHalfWhenItFallsBackToTheNorthArt() {
        val underground =
            UndergroundBeltEntity(
                areaTile(1, 1),
                "underground-belt",
                water,
                Direction.WEST,
                Io.OUTPUT,
            )
        assertEquals(
            SpritePlacement(entry("underground-belt/n-out.png"), 270),
            catalog.placement(underground, NeighbourLookup.EMPTY),
        )
    }

    @Test
    fun aMirroredInserterUsesTheMirroredNorthArtRotated() {
        val inserter =
            InserterEntity(
                areaTile(1, 1),
                "inserter",
                setOf(water),
                Direction.SOUTH,
                false,
                mirror = true,
            )
        assertEquals(
            SpritePlacement(entry("inserter/n-m.png"), 180),
            catalog.placement(inserter, NeighbourLookup.EMPTY),
        )
    }

    @Test
    fun anExactPipeMaskIsDrawnUpright() {
        val pipe = PipeEntity(areaTile(1, 1), "pipe", water)
        val layout = listOf<LayoutEntity>(pipe, PipeEntity(areaTile(1, 0), "pipe", water))
        assertEquals(
            SpritePlacement(entry("pipe/m1.png")),
            catalog.placement(pipe, layout.spriteNeighbours()),
        )
    }

    @Test
    fun aPipeWithoutItsMaskFallsBackToTheDefaultPose() {
        val pipe = PipeEntity(areaTile(1, 1), "pipe", water)
        assertEquals(
            SpritePlacement(entry("pipe/default.png")),
            catalog.placement(pipe, NeighbourLookup.EMPTY),
        )
    }

    @Test
    fun aChestUsesItsDefaultPose() {
        val chest = ChestEntity(areaTile(1, 1), "wooden-chest")
        assertEquals(
            SpritePlacement(entry("wooden-chest/default.png")),
            catalog.placement(chest, NeighbourLookup.EMPTY),
        )
    }

    @Test
    fun aNameTheBakeSkippedHasNoPlacement() {
        val pole = PoleEntity(areaTile(1, 1), "medium-electric-pole")
        assertNull(catalog.placement(pole, NeighbourLookup.EMPTY))
    }
}
