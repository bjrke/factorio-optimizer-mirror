package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.coal
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.electronicCircuit
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * The reported chemical-science issue: the plastic trunk was a producer-consumer belt, but the
 * import-anchored mixed lane made it the U-turn feeder, so it turned west into the merge after the
 * necessary corner into the lane. The advanced circuit row is now a band: it inserts its plastic
 * and copper cable, so the mixed lane above carries the coal its plastic machines burn and the
 * circuits the row still takes from a belt. The produced circuit trunk turns down and side-loads
 * the merge from the east, while coal feeds it straight from the west, so the merge stays the
 * straight belt fed from both sides and turns into the lane.
 */
class BlueprintLayoutMergeTest : BaseGameCtxTest() {

    @Test
    fun theReportedChemicalScienceUrlSideLoadsItsProducedTurnFeed() {
        val layout = layoutFromUrl("http://localhost:8080/#/1/chemical-science-pack/CFSbmr/1/1/10/")
        val belts = layout.entities.filterIsInstance<BeltEntity>()
        val machines = layout.entities.filterIsInstance<MachineEntity>()
        val circuitTop = machines.filter { it.recipe == "advanced-circuit" }.minOf { it.area.y }
        // the far north input lane of the circuit row
        val laneY = circuitTop - 3
        val lane =
            assertNotNull(
                belts.firstOrNull { it.area.y == laneY && it.load.isMixed },
                "no mixed lane above the circuit row",
            )
        val merge =
            assertNotNull(
                belts.firstOrNull { it.area.y == laneY - 1 && it.load.isMixed },
                "no mixed merge above the lane",
            )
        val straight =
            assertNotNull(
                belts.firstOrNull {
                    it.area.topLeft == Coordinate(merge.area.x - 1, merge.area.y)
                },
                "no straight feeder west of the merge",
            )
        val turn =
            assertNotNull(
                belts.firstOrNull {
                    it.area.topLeft == Coordinate(merge.area.x + 1, merge.area.y)
                },
                "no turn feeder east of the merge",
            )

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(setOf(coal, electronicCircuit), lane.load.materials) },
            { assertEquals(lane.load.materials, merge.load.materials) },
            { assertEquals(coal, straight.material) },
            { assertEquals(EAST, straight.direction) },
            { assertEquals(electronicCircuit, turn.material) },
            { assertEquals(WEST, turn.direction) },
            { assertEquals(SOUTH, merge.direction) },
            { assertEquals(EAST, lane.direction) },
        )
    }

    /**
     * The same two-sided merge above the chemical-science row: sulfur enters from the west and the
     * produced engine-unit trunk from the east on its producer's half load, so neither belt has to
     * side-load the lane directly.
     */
    @Test
    fun theReportedChemicalScienceUrlFeedsItsUpperMergeFromBothSides() {
        val layout = layoutFromUrl("http://localhost:8080/#/1/chemical-science-pack/CFSbmr/1/1/10/")
        val belts = layout.entities.filterIsInstance<BeltEntity>()
        val machines = layout.entities.filterIsInstance<MachineEntity>()
        val chemTop = machines.filter { it.recipe == "chemical-science-pack" }.minOf { it.area.y }
        val lane =
            assertNotNull(
                belts.filter { it.area.y < chemTop && it.load.isMixed }.maxByOrNull { it.area.y },
                "no mixed lane above the chemical-science row",
            )
        val merge =
            assertNotNull(
                belts.firstOrNull {
                    it.area.y == lane.area.y - 1 && it.load.isMixed
                },
                "no mixed merge above the lane",
            )
        val feed =
            assertNotNull(
                belts.firstOrNull {
                    it.area.topLeft == Coordinate(merge.area.x + 1, merge.area.y) &&
                        !it.load.isMixed
                },
                "the turn feeder does not reach the merge",
            )
        val straight =
            assertNotNull(
                belts.firstOrNull {
                    it.area.topLeft == Coordinate(merge.area.x - 1, merge.area.y)
                },
                "the straight feeder does not reach the merge",
            )

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertEquals(WEST, feed.direction) },
            { assertFalse(feed.load.isFull, "the produced turn feeder must stay half") },
            { assertEquals(EAST, straight.direction) },
            { assertEquals(lane.load.materials, merge.load.materials) },
        )
    }

    /**
     * The reported production-science, roboport and speed-module-3 layouts all paired iron plate
     * (producer north of the row) with copper cable (producer south). The rate chose the southern
     * material as the straight feeder, so iron plate had to reach the east turn feeder through a
     * loop the router could not find. The northern producer now takes the west feeder.
     */
    @Test
    fun theReportedProducedPairsRouteBothFeeds() =
        assertTableOf(
            "http://localhost:8080/#/1.0/production-science-pack/CFLSbmrv/1/1/50/-",
            "http://localhost:8080/#/2.0/roboport/CFLSbmrv/1/1/50/-",
            "http://localhost:8080/#/0.5/speed-module-3/CFLSbmrv/1/1/50/-",
        ) { url ->
            val layout = layoutFromUrl(url)
            assertAll(
                { assertEquals(emptyList(), layout.failures) },
                { assertEquals(emptyList(), validateLayout(layout.entities)) },
            )
        }

    /**
     * The reported satellite layout pairs iron plate with electronic circuits under the radar row.
     * Both producers sit south of the row; the rate put iron plate on the straight feeder and the
     * circuit feed on the boxed-in turn tile. The more northern iron producer now takes the west
     * feeder, and the two-belt row keeps both belts on the near rows, so the circuit merge sits
     * between the north belt and the machines instead of on the crowded south edge.
     */
    @Test
    fun theReportedSatelliteUrlUsesTheNearBeltsForItsProducedPair() {
        val layout = layoutFromUrl("http://localhost:8080/#/1.0/satellite/L/1/1/50/-")
        val belts = layout.entities.filterIsInstance<BeltEntity>()
        val radars =
            layout.entities.filterIsInstance<MachineEntity>().filter { it.recipe == "radar" }
        val radarTop = radars.minOf { it.area.y }
        val radarBottom = radars.maxOf { it.area.endY } - 1
        val nearRows = radarTop - 4..radarBottom + 4
        val mixed =
            assertNotNull(
                belts.firstOrNull { it.load.isMixed && it.area.y in nearRows },
                "no mixed belt beside the radar row",
            )
        val product =
            assertNotNull(
                belts.firstOrNull { it.material == Material("radar") && it.area.y in nearRows },
                "no radar product belt",
            )

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            {
                assertEquals(
                    radarTop - 2,
                    mixed.area.y,
                    "the produced pair is not on the near north row",
                )
            },
            {
                assertEquals(
                    radarBottom + 2,
                    product.area.y,
                    "the product is not on the near south row",
                )
            },
        )
    }

    @Test
    fun theReportedProducedPairPutsItsNorthernProducerOnTheWestFeeder() {
        val layout = layoutFromUrl("http://localhost:8080/#/2.0/roboport/CFLSbmrv/1/1/50/-")
        val belts = layout.entities.filterIsInstance<BeltEntity>()
        val at = belts.associateBy { it.area.topLeft }
        val merge =
            assertNotNull(
                belts.firstOrNull { belt ->
                    belt.load.isMixed &&
                        at[Coordinate(belt.area.x - 1, belt.area.y)]?.material == ironPlate &&
                        at[Coordinate(belt.area.x + 1, belt.area.y)]?.material == copperCable
                },
                "no iron/copper mixed merge",
            )
        val straight = assertNotNull(at[Coordinate(merge.area.x - 1, merge.area.y)])
        val turn = assertNotNull(at[Coordinate(merge.area.x + 1, merge.area.y)])

        assertAll(
            { assertEquals(EAST, straight.direction) },
            { assertEquals(WEST, turn.direction) },
            { assertEquals(setOf(ironPlate, copperCable), merge.load.materials) },
        )
    }
}
