package de.bjrke.factorio.optimizer.common.blueprint.placing.compaction

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIndex
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private const val BELT = "express-transport-belt"
private const val UNDERGROUND_BELT = "express-underground-belt"
private const val MACHINE = "assembling-machine-3"
private const val SPLITTER = "express-splitter"

/** The seam rules for belts that end at a splitter or a tunnel run instead of a plain belt. */
class LayoutCompactionSpliceTest : BaseGameCtxTest() {

    private fun belt(
        x: Int,
        y: Int,
        material: Material = ironOre,
        direction: Direction = NORTH,
    ) = BeltEntity(areaTile(x, y), BELT, material, direction)

    /** A splitter facing [direction]; its two tiles lie across that facing. */
    private fun splitter(x: Int, y: Int, direction: Direction, material: Material = ironOre) =
        SplitterEntity(
            if (direction == Direction.EAST || direction == Direction.WEST) Area(x, y, 1, 2)
            else Area(x, y, 2, 1),
            SPLITTER,
            material,
            direction,
        )

    private fun machine(x: Int, y: Int) =
        MachineEntity(Factory.ASSEMBLING_MACHINE_3, Area(x, y, 3, 3), MACHINE)

    private fun underground(
        x: Int,
        y: Int,
        direction: Direction,
        io: Io,
        material: Material = ironOre,
    ) = UndergroundBeltEntity(areaTile(x, y), UNDERGROUND_BELT, material, direction, io)

    /**
     * A tunnel output right behind a belt takes its place when the corridor is cut: the shift lands
     * the output on the belt's tile and it pours straight into the splitter ahead, which takes
     * items on its back. The reported logistic-science layout's iron-plate exit fed a belt that fed
     * a splitter, and that lone belt kept its row from compacting.
     */
    @Test
    fun aBeltBeforeATunnelOutputIsDroppedWhenTheOutputFeedsItsSplitter() {
        val entities = tunnelBehindSplitter(ironOre, ironOre)

        val result =
            assertNotNull(nextCompaction(LayoutIndex(entities), SeamOrientation.HORIZONTAL))
        val output =
            result.entities.filterIsInstance<UndergroundBeltEntity>().single { it.io == Io.OUTPUT }
        val splitter = result.entities.filterIsInstance<SplitterEntity>().single()

        assertAll(
            { assertEquals(1, result.width, "the lone belt row goes in one shift") },
            { assertEquals(Coordinate(0, 1), output.area.topLeft, "the exit takes the belt tile") },
            { assertEquals(Coordinate(0, 0), splitter.area.topLeft, "the splitter stays") },
            { assertEquals(emptyList(), validateLayout(result.entities)) },
        )
    }

    /** The output and the belt must carry the same material; a foreign exit cannot replace it. */
    @Test
    fun aTunnelOutputOnlyReplacesABeltOfItsOwnMaterial() {
        val entities = tunnelBehindSplitter(beltMaterial = ironOre, runMaterial = ironPlate)
        assertNull(nextCompaction(LayoutIndex(entities), SeamOrientation.HORIZONTAL))
    }

    /**
     * A belt before a splitter is spliceable when the belt behind it continues the lane: the shift
     * lands that feeder on the cut tile and the splitter still takes items on its back.
     */
    @Test
    fun aBeltBeforeASplitterIsDroppedWhenItsFeederContinues() {
        val result =
            assertNotNull(
                nextCompaction(LayoutIndex(beltBeforeSplitter()), SeamOrientation.HORIZONTAL),
            )
        val splitter = result.entities.filterIsInstance<SplitterEntity>().single()
        val belts = result.entities.filterIsInstance<BeltEntity>()

        assertAll(
            { assertEquals(1, result.width, "the lone belt row goes in one shift") },
            { assertEquals(Coordinate(0, 0), splitter.area.topLeft, "the splitter stays") },
            { assertEquals(1, belts.size, "the cut belt is gone") },
            {
                assertEquals(
                    Coordinate(0, 1),
                    belts.single().area.topLeft,
                    "the feeder takes the cut tile",
                )
            },
            { assertEquals(emptyList(), validateLayout(result.entities)) },
        )
    }

    /**
     * A belt between a tunnel exit and the next run's input is redundant: the shift lands the exit
     * on its tile and the exit feeds the entrance directly. The reported satellite layout's battery
     * and low-density-structure lanes kept row 69 in place this way.
     */
    @Test
    fun aBeltBetweenATunnelOutputAndTheNextInputIsDropped() {
        val result =
            assertNotNull(
                nextCompaction(
                    LayoutIndex(tunnelOutputBeforeTunnelInput(ironOre, ironOre)),
                    SeamOrientation.HORIZONTAL,
                ),
            )
        val runs = result.entities.filterIsInstance<UndergroundBeltEntity>()
        val outputs = runs.filter { it.io == Io.OUTPUT }.sortedBy { it.area.y }
        val inputs = runs.filter { it.io == Io.INPUT }.sortedBy { it.area.y }

        assertAll(
            { assertEquals(1, result.width, "the lone belt row goes in one shift") },
            {
                assertEquals(
                    listOf(Coordinate(0, -3), Coordinate(0, 1)),
                    outputs.map { it.area.topLeft },
                    "the exit behind the belt takes its tile",
                )
            },
            {
                assertEquals(
                    listOf(Coordinate(0, 0), Coordinate(0, 4)),
                    inputs.map { it.area.topLeft },
                    "the entrance moves up under the exit",
                )
            },
            { assertEquals(emptyList(), validateLayout(result.entities)) },
        )
    }

    /** A tunnel output only takes over a belt of the next run's material, not a foreign one. */
    @Test
    fun aNextRunInputMustCarryTheTunnelOutputsMaterial() {
        val entities =
            tunnelOutputBeforeTunnelInput(beltMaterial = ironOre, runMaterial = ironPlate)
        assertNull(nextCompaction(LayoutIndex(entities), SeamOrientation.HORIZONTAL))
    }

    /**
     * A belt with a tunnel output behind it and a splitter ahead, walled east so the empty tunnel
     * span cannot become a corridor of its own. The only horizontal corridor is the belt's row.
     */
    private fun tunnelBehindSplitter(beltMaterial: Material, runMaterial: Material) =
        listOf(
            splitter(0, 0, NORTH, beltMaterial),
            belt(0, 1, beltMaterial, NORTH),
            underground(0, 2, NORTH, Io.OUTPUT, runMaterial),
            underground(0, 5, NORTH, Io.INPUT, runMaterial),
            belt(0, 6, beltMaterial, NORTH),
            machine(1, 2),
            machine(1, 5),
        )

    /**
     * A belt before a splitter with the feeding belt behind it, walled east like its twin above.
     */
    private fun beltBeforeSplitter() =
        listOf(
            splitter(0, 0, NORTH, ironOre),
            belt(0, 1, ironOre, NORTH),
            belt(0, 2, ironOre, NORTH),
            machine(1, 2),
            machine(1, 5),
        )

    /**
     * A lone belt between a tunnel exit and the next run's input, walled east so the empty spans
     * cannot become a corridor of their own. The only horizontal corridor is the belt's row.
     */
    private fun tunnelOutputBeforeTunnelInput(
        beltMaterial: Material,
        runMaterial: Material,
    ) =
        listOf(
            belt(0, -4, beltMaterial, NORTH),
            underground(0, -3, NORTH, Io.OUTPUT, runMaterial),
            underground(0, 0, NORTH, Io.INPUT, runMaterial),
            belt(0, 1, beltMaterial, NORTH),
            underground(0, 2, NORTH, Io.OUTPUT, runMaterial),
            underground(0, 5, NORTH, Io.INPUT, runMaterial),
            belt(0, 6, beltMaterial, NORTH),
            machine(1, -5),
            machine(1, -2),
            machine(1, 2),
            machine(1, 5),
        )
}
