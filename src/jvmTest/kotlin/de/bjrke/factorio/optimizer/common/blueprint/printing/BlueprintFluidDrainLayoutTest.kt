package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.Layout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.electrolyte
import de.bjrke.factorio.optimizer.common.fixtures.fluoroketoneHot
import de.bjrke.factorio.optimizer.common.fixtures.lubricant
import de.bjrke.factorio.optimizer.common.fixtures.quantumProcessor
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Where a fluid drain leaves the row. It joins the shared output column on the east, the same
 * column the product belt's connector uses, for a cheat sink and for a label alike.
 */
class BlueprintFluidDrainLayoutTest : BaseGameCtxTest() {

    @Test
    fun theDrainLaneLeavesAtTheSharedOutputColumn() =
        assertTableOf(
            "http://localhost:8080/#/45/lubricant/CFSXbmor/1/1/10/-",
            "http://localhost:8080/#/45/lubricant/CFSbmr/1/1/10/-",
        ) { url ->
            val layout = layoutFromUrl(url)
            val marker = drainMarker(layout, lubricant)
            val junctions =
                layout.entities.filterIsInstance<PipeEntity>().filter {
                    it.material == lubricant
                }
            val head = junctions.minBy { it.area.x }.area.topLeft
            val tail = junctions.maxBy { it.area.x }.area.topLeft

            assertAll(
                { assertEquals(emptyList(), layout.failures) },
                { assertEquals(emptyList(), validateLayout(layout.entities)) },
                // the drain leaves east of its lane, on the same row, and ends at the column
                { assertTrue(marker.area.x > tail.x) },
                { assertEquals(tail.y, marker.area.y) },
                // no product pipe stands in the west import marker column any more
                {
                    assertEquals(
                        emptyList(),
                        layout.entities.filterIsInstance<Plumbing>().filter {
                            it.material == lubricant && it.area.x < head.x
                        },
                        "the product still stands in the west marker column",
                    )
                },
            )
        }

    @Test
    fun theSidePortDrainLeavesStraightEast() =
        assertTableOf(
            "http://localhost:8080/#/45/electrolyte/CFSXbmor/1/1/10/-",
            "http://localhost:8080/#/6/electrolyte/FSXmor/1/1",
        ) { url ->
            val layout = layoutFromUrl(url)
            val marker = drainMarker(layout, electrolyte)
            val drain =
                layout.entities.filterIsInstance<Plumbing>().filter {
                    it.material == electrolyte
                }
            val machines = layout.entities.filterIsInstance<MachineEntity>()

            assertAll(
                { assertEquals(emptyList(), layout.failures) },
                { assertEquals(emptyList(), validateLayout(layout.entities)) },
                // the whole drain stays on the port's row: no pipe detours around the machine
                {
                    assertEquals(
                        emptyList(),
                        drain.filter { it.area.y != marker.area.y },
                        "the drain leaves the port's row",
                    )
                },
                // and it leaves east of the machines
                { assertTrue(marker.area.x > machines.maxOf { it.area.endX }) },
            )
        }

    /**
     * The fluid drain shares the column with the product connector: a quantum-processor plan builds
     * the product on a belt and drains the plant's hot fluoroketone, and both markers line up.
     */
    @Test
    fun theFluidDrainSharesTheProductConnectorColumn() {
        val layout = layoutFromUrl("http://localhost:8080/#/0.5/quantum-processor/CFSabmr/1/1/10/-")
        val product =
            assertNotNull(
                layout.entities.filterIsInstance<MarkerEntity>().firstOrNull {
                    it.signal.material == quantumProcessor
                },
                "no product connector",
            )
        val drain = drainMarker(layout, fluoroketoneHot)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(product.area.x, drain.area.x) },
        )
    }

    /**
     * A cheat sink is a single tile where the product's loader takes the belt, so the loader shares
     * the sink's column instead of standing two tiles west of it; the chest follows east of both.
     */
    @Test
    fun theCheatDrainSharesTheProductLoadersColumn() {
        val layout =
            layoutFromUrl("http://localhost:8080/#/0.5/quantum-processor/CFSXabmr/1/1/10/-")
        // the product connector is the eastmost loader; every other one is an import in the west
        val loader =
            assertNotNull(
                layout.entities.filterIsInstance<LoaderEntity>().maxByOrNull { it.area.x },
                "no product loader",
            )
        val drain = drainMarker(layout, fluoroketoneHot)

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(drain.area.x, loader.area.x) },
        )
    }

    /**
     * A real chest connector is five tiles wide, but the whole marker still starts on the drain
     * marker's west edge; the marker is the connector, not the chest tile in its middle.
     */
    @Test
    fun theRealChestDrainSharesTheMarkerWestEdge() {
        val layout =
            layoutFromUrl("http://localhost:8080/#/0.5/quantum-processor/CFSHabmr/1/1/10/-")
        val drain = drainMarker(layout, fluoroketoneHot)
        val chest =
            assertNotNull(
                layout.entities.filterIsInstance<ChestEntity>().singleOrNull {
                    it.name == "buffer-chest" && it.circuitConditionEnabled == false
                },
                "no product chest",
            )

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            // the three-tile drain block and the five-tile connector start on the same column
            { assertEquals(drain.area.x - 1, chest.area.x - 2) },
        )
    }

    /**
     * The Aquilo cryogenic plan's product belt runs east into the drain column, and compaction
     * splices its last tile onto the connector's column. The output pass pulls that tile back, so
     * the belt feeds the connector's tunnel from the tile before it instead of sharing its tile.
     */
    @Test
    fun theProductBeltIsPulledBackFromTheConnectorColumn() {
        val layout =
            layoutFromUrl(
                "http://localhost:8080/#/0.5/cryogenic-science-pack/CFSabmr/1/1/10/-",
            )
        val connector =
            assertNotNull(
                layout.entities.filterIsInstance<MarkerEntity>().firstOrNull {
                    it.signal.material.name == "cryogenic-science-pack"
                },
                "no product connector",
            )
        val entrance = connector.area.x - 1
        val onEntrance =
            layout.entities.filterIsInstance<BeltEntity>().filter {
                it.area.y == connector.area.y && it.area.x >= entrance
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(emptyList(), onEntrance, "a belt stands on the connector's tunnel") },
            { assertEquals(connector.area.x, drainMarker(layout, fluoroketoneHot).area.x) },
        )
    }

    /**
     * Compaction can pull the shared drain column west of the factory's last column. A solid
     * by-product connector on that column must still stand east of every output inserter, or its
     * strip replaces the belt tile the inserter drops onto with a marker.
     */
    @Test
    fun aByproductConnectorStaysEastOfItsOutputInserter() {
        val layout = layoutFromUrl("http://localhost:8080/#/1.0/sulfuric-acid/CFLSbgmr/1/1/50/-")
        val seedConnector =
            assertNotNull(
                layout.entities.filterIsInstance<MarkerEntity>().firstOrNull {
                    it.signal.material == Material("jellynut-seed")
                },
                "no jellynut-seed connector",
            )
        val machines = layout.entities.filterIsInstance<MachineEntity>()

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            {
                assertTrue(
                    seedConnector.area.x >= machines.maxOf { it.area.endX },
                    "the by-product connector sits inside the factory columns",
                )
            },
        )
    }

    /**
     * The promethium plant's drain port stands beside a vertical belt trunk. The run starts on the
     * port itself and buries under the belt; starting on the tile east of a port pipe would put a
     * pipe-to-ground end on the belt and report an overlap at (37, 47).
     */
    @Test
    fun thePromethiumDrainBuriesUnderTheBeltBesideItsPlant() {
        val layout =
            layoutFromUrl("http://localhost:8080/#/1/promethium-science-pack/CFSbmpr/1/1/10/-")

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
        )
    }
}

/**
 * The marker a drain ends in: an unfiltered infinity pipe for a cheat sink, or the fluid label for
 * a real marker.
 */
private fun drainMarker(layout: Layout, material: Material): LayoutEntity =
    assertNotNull(
        layout.entities.firstOrNull { entity ->
            when (entity) {
                is InfinityPipeEntity -> entity.material == material && entity.settings == null
                is MarkerEntity -> entity.signal.fluid && entity.signal.material == material
                else -> false
            }
        },
        "no drain marker for ${material.name}",
    )
