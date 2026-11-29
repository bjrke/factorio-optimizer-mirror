package de.bjrke.factorio.optimizer.common.blueprint.printing

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ConveyorEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.TransportEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.validation.validateLayout
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.assertNoLoaderOverTunnel
import de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures.layoutFromUrl
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.utilitySciencePack
import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** The product row is a routing wall, and a trimmed import marker stays off tunnel spans. */
class BlueprintProductRowTest : BaseGameCtxTest() {

    /**
     * The target product row is a routing wall from the output belt east: no foreign belt may run
     * on it, no belt may run east of the output loader, and no loader may sit above a tunnel span.
     */
    @Test
    fun theReportedUtilityScienceUrlKeepsTheProductRowClear() {
        val layout =
            layoutFromUrl(
                "http://localhost:8080/#/0.178571428571/utility-science-pack/FSXbr/1/1",
            )
        val target = utilitySciencePack
        val belts = layout.entities.filterIsInstance<BeltEntity>()
        val productRow = belts.filter { it.material == target }.maxOf { it.area.y }
        val productEnd =
            belts.filter { it.material == target && it.area.y == productRow }.maxOf { it.area.x }
        val foreignOnRow = belts.filter {
            it.area.y == productRow && it.area.x > productEnd && it.material != target
        }
        val outputLoader =
            layout.entities.filterIsInstance<LoaderEntity>().filter {
                it.material == target
            }
        val eastOfLoader =
            layout.entities.filterIsInstance<ConveyorEntity>().filter { conveyor ->
                outputLoader.any { it.area.x <= conveyor.area.x } && conveyor.material != target
            }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertNotNull(outputLoader.firstOrNull(), "no target output loader") },
            { assertEquals(emptyList(), foreignOnRow, "a foreign belt runs on the product row") },
            { assertEquals(emptyList(), eastOfLoader, "a belt runs east of the output loader") },
            { assertNoLoaderOverTunnel(layout) },
        )
    }

    /**
     * The target takes three inputs, so its row sits at `MAX_ROW_BELTS` once the product belt is
     * counted. The product belt must keep its place there instead of being the row's dropped belt.
     */
    @Test
    fun theReportedExoskeletonUrlKeepsItsProductBelt() {
        val layout = layoutFromUrl("http://localhost:8080/#/1.0/exoskeleton-equipment/-/1/1/10")
        val target = Material("exoskeleton-equipment")
        val productBelts =
            layout.entities.filterIsInstance<TransportEntity>().filter { it.material == target }

        assertAll(
            { assertEquals(emptyList(), layout.failures) },
            { assertEquals(emptyList(), validateLayout(layout.entities)) },
            { assertNotNull(productBelts.firstOrNull(), "no exoskeleton-equipment product belt") },
        )
    }
}
