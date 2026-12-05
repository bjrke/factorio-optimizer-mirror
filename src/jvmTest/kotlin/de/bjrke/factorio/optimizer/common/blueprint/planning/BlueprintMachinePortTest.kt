package de.bjrke.factorio.optimizer.common.blueprint.planning

import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineDirection
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdge
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineEdgeFlow
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineInputPort
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineMirror
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.blueprintMachineOutputPort
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Dimension
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.PortFlow
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.test.assertAll
import de.bjrke.test.assertTable
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The machine fluid-port table and its edges.
 *
 * The prototype dump in `resources/prototypes` cannot verify the ports: `sanitizePrototypeDump`
 * keeps only curated fields and none of them is a `pipe_connections` or `fluid_boxes`, so the dump
 * carries no pipe-connection data at all. The table therefore rests on the machines' real prototype
 * definitions. [prototypeFluidPorts] authors each port in the prototype's north-facing orientation
 * and turns it to the facing [blueprintMachineDirection] places the machine in, so the expected
 * tables below are the hard-coded tiles that used to live in the implementation. Every machine with
 * a port table is covered here, including the 180° placement of the cryogenic plant, foundry and
 * oil refinery and the 90° placement of the electromagnetic plant.
 */
class BlueprintMachinePortTest {

    /** A port with the side it sits on and the flow that side gives it. */
    private data class EdgePort(val tile: Coordinate, val edge: Direction, val flow: PortFlow)

    /** A machine at a requested facing and the ports the turn must produce, in table order. */
    private data class FacedPorts(
        val factory: Factory,
        val direction: Direction,
        val expected: List<Pair<Coordinate, PortFlow>>,
    )

    private val machines = Factory.entries.filter { prototypeFluidPorts(it).isNotEmpty() }

    private fun edgePorts(factory: Factory) =
        prototypeFluidPorts(factory).map {
            val edge = blueprintMachineEdge(factory, it)
            EdgePort(it.tile, edge, blueprintMachineEdgeFlow(factory, it, edge))
        }

    /** Whether this tile lies just outside the machine, within its edge's extent. */
    private fun Coordinate.onEdge(size: Dimension): Boolean {
        return (x == -1 && y in 0 until size.height) ||
            (x == size.width && y in 0 until size.height) ||
            (y == -1 && x in 0 until size.width) ||
            (y == size.height && x in 0 until size.width)
    }

    private fun Direction.reflectedEastWest() =
        when (this) {
            Direction.EAST -> Direction.WEST
            Direction.WEST -> Direction.EAST
            Direction.NORTH,
            Direction.SOUTH -> this
        }

    @Test
    fun everyInputPortFacesAHorizontalLaneSide() =
        assertTable(machines) { factory ->
            val ports = edgePorts(factory)
            assertAll(
                // an input the row cannot reach is a fluid the machine never gets
                {
                    assertEquals(
                        emptyList(),
                        ports.filter {
                            it.flow == PortFlow.INPUT &&
                                it.edge != Direction.NORTH &&
                                it.edge != Direction.SOUTH &&
                                // a chained machine's side input is fed through its neighbour
                                !factory.chainedFluid
                        },
                        "$factory has an input port no lane can reach",
                    )
                },
                {
                    // a machine that gives fluid must offer a drain port
                    assertEquals(
                        true,
                        ports.any { it.flow != PortFlow.INPUT },
                        "$factory has no port to drain it",
                    )
                },
            )
        }

    @Test
    fun eachMachineIsTurnedUntilItsInputsFaceALaneSide() =
        assertTableOf(
            Factory.CRYOGENIC_PLANT to Direction.SOUTH,
            Factory.FOUNDRY to Direction.SOUTH,
            Factory.OIL_REFINERY to Direction.SOUTH,
            Factory.ELECTROMAGNETIC_PLANT to Direction.EAST,
        ) { (factory, direction) ->
            assertEquals(direction, blueprintMachineDirection(factory))
        }

    @Test
    fun theAlternatePlantTurnsAndMirrorsItsSidePorts() {
        val base = prototypeFluidPorts(Factory.ELECTROMAGNETIC_PLANT)
        val alternate =
            prototypeFluidPorts(Factory.ELECTROMAGNETIC_PLANT, Direction.WEST, mirror = true)

        assertAll(
            {
                assertEquals(
                    Direction.WEST,
                    blueprintMachineDirection(Factory.ELECTROMAGNETIC_PLANT, alternate = true),
                )
            },
            { assertEquals(true, blueprintMachineMirror(Factory.ELECTROMAGNETIC_PLANT, true)) },
            { assertEquals(false, blueprintMachineMirror(Factory.ELECTROMAGNETIC_PLANT, false)) },
            {
                assertEquals(
                    base.map { it.copy(tile = Coordinate(3 - it.tile.x, it.tile.y)) },
                    alternate,
                    "the mirrored plant must reverse x and keep the input edges",
                )
            },
            {
                assertEquals(
                    listOf(
                        Coordinate(2, -1) to PortFlow.INPUT,
                        Coordinate(1, 4) to PortFlow.INPUT,
                        Coordinate(4, 2) to PortFlow.OUTPUT,
                        Coordinate(-1, 1) to PortFlow.OUTPUT,
                    ),
                    alternate.map { it.tile to it.flow },
                )
            },
        )
    }

    @Test
    fun theOtherMachinesKeepThePrototypeFacing() =
        assertTableOf(
            Factory.ASSEMBLING_MACHINE_2,
            Factory.ASSEMBLING_MACHINE_3,
            Factory.CHEMICAL_PLANT,
            Factory.BIOCHAMBER,
        ) { factory ->
            assertEquals(Direction.NORTH, blueprintMachineDirection(factory))
        }

    @Test
    fun everyPortSitsOnTheEdgeOfItsFootprint() =
        assertTable(machines) { factory ->
            assertTable(edgePorts(factory)) { port ->
                assertEquals(
                    true,
                    port.tile.onEdge(factory.size),
                    "$factory has a $port.edge port at ${port.tile}",
                )
            }
        }

    /**
     * A quarter turn moves a port by tile index around `Factory.size`, so it only fits a square
     * footprint. A 180° turn is valid for any rectangle, so a non-square port machine (the boiler
     * and heat exchanger) is placed north or south only.
     */
    @Test
    fun everyNonSquarePortMachineIsPlacedNorthOrSouth() =
        assertTable(machines.filter { it.size.width != it.size.height }) { factory ->
            assertTrue(
                factory.placedDirection == Direction.NORTH ||
                    factory.placedDirection == Direction.SOUTH,
                "$factory has fluid ports on a non-square footprint and a quarter turn",
            )
        }

    /**
     * The hard-coded tables the implementation used to carry, in the facing the row places each
     * machine in. The flow order (inputs, then outputs) is the recipe order and must not change.
     */
    @Test
    fun everyMachineMatchesItsCuratedPortTable() =
        assertTableOf(
            Factory.ASSEMBLING_MACHINE_2 to
                listOf(
                    Coordinate(1, -1) to PortFlow.INPUT,
                    Coordinate(1, 3) to PortFlow.OUTPUT,
                ),
            Factory.ASSEMBLING_MACHINE_3 to
                listOf(
                    Coordinate(1, -1) to PortFlow.INPUT,
                    Coordinate(1, 3) to PortFlow.OUTPUT,
                ),
            Factory.CHEMICAL_PLANT to
                listOf(
                    Coordinate(0, -1) to PortFlow.INPUT,
                    Coordinate(2, -1) to PortFlow.INPUT,
                    Coordinate(0, 3) to PortFlow.OUTPUT,
                    Coordinate(2, 3) to PortFlow.OUTPUT,
                ),
            Factory.BIOCHAMBER to
                listOf(
                    Coordinate(0, -1) to PortFlow.INPUT,
                    Coordinate(2, -1) to PortFlow.INPUT,
                    Coordinate(0, 3) to PortFlow.OUTPUT,
                    Coordinate(2, 3) to PortFlow.OUTPUT,
                ),
            Factory.OIL_REFINERY to
                listOf(
                    Coordinate(3, -1) to PortFlow.INPUT,
                    Coordinate(1, -1) to PortFlow.INPUT,
                    Coordinate(4, 5) to PortFlow.OUTPUT,
                    Coordinate(2, 5) to PortFlow.OUTPUT,
                    Coordinate(0, 5) to PortFlow.OUTPUT,
                ),
            Factory.FOUNDRY to
                listOf(
                    Coordinate(3, -1) to PortFlow.INPUT,
                    Coordinate(1, -1) to PortFlow.INPUT,
                    Coordinate(1, 5) to PortFlow.OUTPUT,
                    Coordinate(3, 5) to PortFlow.OUTPUT,
                ),
            Factory.CRYOGENIC_PLANT to
                listOf(
                    Coordinate(2, -1) to PortFlow.INPUT,
                    Coordinate(0, -1) to PortFlow.INPUT,
                    Coordinate(4, -1) to PortFlow.INPUT,
                    Coordinate(0, 5) to PortFlow.OUTPUT,
                    Coordinate(2, 5) to PortFlow.OUTPUT,
                    Coordinate(4, 5) to PortFlow.OUTPUT,
                ),
            Factory.ELECTROMAGNETIC_PLANT to
                listOf(
                    Coordinate(1, -1) to PortFlow.INPUT,
                    Coordinate(2, 4) to PortFlow.INPUT,
                    Coordinate(-1, 2) to PortFlow.OUTPUT,
                    Coordinate(4, 1) to PortFlow.OUTPUT,
                ),
        ) { (factory, expected) ->
            assertEquals(expected, prototypeFluidPorts(factory).map { it.tile to it.flow })
        }

    /** Both steam machines are placed south: water on the sides, steam on the south edge. */
    @Test
    fun theSteamMachinesMatchTheirCuratedPortTable() =
        assertTableOf(Factory.BOILER, Factory.HEAT_EXCHANGER) { factory ->
            assertEquals(
                listOf(
                    Coordinate(3, 0) to PortFlow.INPUT,
                    Coordinate(-1, 0) to PortFlow.INPUT,
                    Coordinate(1, 2) to PortFlow.OUTPUT,
                ),
                prototypeFluidPorts(factory).map { it.tile to it.flow },
            )
        }

    /**
     * The prototype table is authored north-facing, so the same table turned to any facing proves
     * that every machine — not only the electromagnetic plant — honours `direction`.
     */
    @Test
    fun thePortTableTurnsWithTheBlueprintDirection() =
        assertTableOf(
            FacedPorts(
                Factory.ASSEMBLING_MACHINE_3,
                Direction.SOUTH,
                listOf(
                    Coordinate(1, 3) to PortFlow.INPUT,
                    Coordinate(1, -1) to PortFlow.OUTPUT,
                ),
            ),
            FacedPorts(
                Factory.CHEMICAL_PLANT,
                Direction.WEST,
                listOf(
                    Coordinate(-1, 2) to PortFlow.INPUT,
                    Coordinate(-1, 0) to PortFlow.INPUT,
                    Coordinate(3, 2) to PortFlow.OUTPUT,
                    Coordinate(3, 0) to PortFlow.OUTPUT,
                ),
            ),
            FacedPorts(
                Factory.FOUNDRY,
                Direction.NORTH,
                listOf(
                    Coordinate(1, 5) to PortFlow.INPUT,
                    Coordinate(3, 5) to PortFlow.INPUT,
                    Coordinate(3, -1) to PortFlow.OUTPUT,
                    Coordinate(1, -1) to PortFlow.OUTPUT,
                ),
            ),
            FacedPorts(
                Factory.CRYOGENIC_PLANT,
                Direction.NORTH,
                listOf(
                    Coordinate(2, 5) to PortFlow.INPUT,
                    Coordinate(4, 5) to PortFlow.INPUT,
                    Coordinate(0, 5) to PortFlow.INPUT,
                    Coordinate(4, -1) to PortFlow.OUTPUT,
                    Coordinate(2, -1) to PortFlow.OUTPUT,
                    Coordinate(0, -1) to PortFlow.OUTPUT,
                ),
            ),
            FacedPorts(
                Factory.ELECTROMAGNETIC_PLANT,
                Direction.NORTH,
                listOf(
                    Coordinate(-1, 2) to PortFlow.INPUT,
                    Coordinate(4, 1) to PortFlow.INPUT,
                    Coordinate(2, 4) to PortFlow.OUTPUT,
                    Coordinate(1, -1) to PortFlow.OUTPUT,
                ),
            ),
        ) { (factory, direction, expected) ->
            assertEquals(
                expected,
                prototypeFluidPorts(factory, direction).map { it.tile to it.flow },
                "$factory at $direction",
            )
        }

    /** A mirrored machine is the reflection of the machine at the reflected facing. */
    @Test
    fun mirroringReflectsEveryMachinesPorts() =
        assertTable(machines) { factory ->
            val width = factory.size.width
            val expected =
                prototypeFluidPorts(factory).map {
                    Coordinate(width - 1 - it.tile.x, it.tile.y) to it.flow
                }
            assertEquals(
                expected,
                prototypeFluidPorts(
                        factory,
                        factory.placedDirection.reflectedEastWest(),
                        mirror = true,
                    )
                    .map { it.tile to it.flow },
                "$factory mirrored",
            )
        }

    /** Every valid facing and mirror keeps each port on the perimeter, within the edge's extent. */
    @Test
    fun everyPortStaysOnItsMachinesEdgeForEveryFacing() =
        assertTable(machines) { factory ->
            assertTable(factory.validFacings()) { direction ->
                assertTableOf(false, true) { mirror ->
                    assertEquals(
                        emptyList(),
                        prototypeFluidPorts(factory, direction, mirror).filterNot {
                            it.tile.onEdge(factory.size)
                        },
                        "$factory at $direction mirror=$mirror",
                    )
                }
            }
        }

    /** A square machine turns to every facing; a rectangle only to north or south. */
    private fun Factory.validFacings() =
        if (size.width == size.height) Direction.entries
        else listOf(Direction.NORTH, Direction.SOUTH)

    /** A machine with no prototype pipe connection has no port, whatever facing is asked for. */
    @Test
    fun machinesWithoutAPortTableStayEmptyForEveryFacing() =
        assertTable(Factory.entries - machines.toSet()) { factory ->
            assertTable(Direction.entries) { direction ->
                assertTableOf(false, true) { mirror ->
                    assertEquals(emptyList(), prototypeFluidPorts(factory, direction, mirror))
                }
            }
        }

    /**
     * The feed and the placer each pick one port per direction: the feed's input port feeds and the
     * placer's output port drains, and both are ports the table really lists.
     */
    @Test
    fun theChosenPortsAreOnePerDirectionAndComeFromTheTable() =
        assertTable(machines) { factory ->
            val ports = prototypeFluidPorts(factory)
            val input = blueprintMachineInputPort(factory)
            val output = blueprintMachineOutputPort(factory)
            assertAll(
                { assertContains(ports, input) },
                {
                    val feed = assertNotNull(input, "$factory has no port to feed it")
                    val flow =
                        blueprintMachineEdgeFlow(
                            factory,
                            feed,
                            blueprintMachineEdge(factory, feed),
                        )
                    assertNotEquals(PortFlow.OUTPUT, flow, "$factory's feed port is an output")
                },
                {
                    // a machine that gives fluid must have a drain port that the table lists
                    if (ports.any { it.flow != PortFlow.INPUT }) {
                        assertNotNull(output, "$factory gives fluid but has no output port")
                        assertContains(ports, output)
                    }
                },
            )
        }
}
