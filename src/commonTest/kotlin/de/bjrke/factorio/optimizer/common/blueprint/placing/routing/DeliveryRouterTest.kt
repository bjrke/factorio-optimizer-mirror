package de.bjrke.factorio.optimizer.common.blueprint.placing.routing

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.placeBelt
import de.bjrke.factorio.optimizer.common.blueprint.placing.route.LayoutRouter
import de.bjrke.factorio.optimizer.common.blueprint.placing.special.BeltEndConnector
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.ImportExtension
import de.bjrke.factorio.optimizer.common.core.model.Coordinate
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.testPlacer
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

class DeliveryRouterTest : BaseGameCtxTest() {

    @Test
    fun aProducedRouteKeepsItsHalfLoadThroughACorner() {
        val half = LaneLoad.half(ironPlate, left = false)
        val placer = testPlacer()
        placer.placeBelt(Coordinate(29, 0), half, EAST)
        val failures = mutableListOf<LayoutIssue>()
        val plan =
            BlueprintPlan(
                target = ironPlate,
                rows = emptyList(),
                sources = emptyList(),
                label = "produced route",
            )
        val router =
            DeliveryRouter(
                placer,
                plan,
                LayoutRouter(placer, failures),
                BeltEndConnector(placer, BeltEnd.CONSTANT_COMBINATOR),
                ImportExtension(),
                failures,
            )
        val delivery =
            Delivery(
                material = ironPlate,
                start = Coordinate(30, 0),
                direction = EAST,
                sink = Sink(Coordinate(32, 2), Coordinate(32, 1), SOUTH),
                load = half,
            )

        router.routeProduced(listOf(delivery))

        val belts = placer.placed.filterIsInstance<BeltEntity>()
        assertAll(
            { assertEquals(emptyList(), failures) },
            { assertEquals(setOf(EAST, SOUTH), belts.map { it.direction }.toSet()) },
            { assertEquals(setOf(half), belts.map { it.load }.toSet()) },
        )
    }
}
