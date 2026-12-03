package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LaneLoad
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The splitter-output rule: a straight tunnel with the splitter's own load is fed, nothing else.
 */
class LayoutValidationSplitterTunnelTest : BaseGameCtxTest() {

    private val splitter = SplitterEntity(Area(0, 0, 1, 2), "splitter", ironPlate, EAST)

    private fun belt(
        x: Int,
        y: Int,
        material: Material = ironPlate,
        direction: Direction = EAST,
        load: LaneLoad = LaneLoad.full(material),
    ) = BeltEntity(areaTile(x, y), "transport-belt", material, direction, load)

    private fun tunnel(
        x: Int,
        y: Int,
        material: Material = ironPlate,
        direction: Direction = EAST,
        io: Io,
        load: LaneLoad = LaneLoad.full(material),
    ) =
        UndergroundBeltEntity(
            areaTile(x, y),
            "underground-belt",
            material,
            direction,
            io,
            load,
        )

    @Test
    fun aSplitterMayFeedATunnelStraightOn() {
        val errors =
            validateLayout(
                listOf(
                    belt(-1, 0),
                    splitter,
                    tunnel(1, 0, io = Io.INPUT),
                    tunnel(3, 0, io = Io.OUTPUT),
                    belt(4, 0),
                ),
            )

        assertEquals(emptyList(), errors)
    }

    @Test
    fun aSplitterMayFeedATunnelThatKeepsItsMixedLoad() {
        val mixed = LaneLoad.mixed(left = ironPlate, right = copperPlate)
        val splitter = SplitterEntity(Area(0, 0, 1, 2), "splitter", ironPlate, EAST, mixed)
        val errors =
            validateLayout(
                listOf(
                    belt(-1, 0, load = mixed),
                    splitter,
                    tunnel(1, 0, io = Io.INPUT, load = mixed),
                    tunnel(3, 0, io = Io.OUTPUT, load = mixed),
                    belt(4, 0, load = mixed),
                ),
            )

        assertEquals(emptyList(), errors)
    }

    @Test
    fun aSplitterDoesNotFeedATurnedOrForeignTunnel() =
        assertTableOf(
            "turned" to
                listOf(belt(-1, 0), splitter, tunnel(1, 0, direction = SOUTH, io = Io.INPUT)) +
                    listOf(tunnel(1, 2, direction = SOUTH, io = Io.OUTPUT)) +
                    listOf(belt(1, 3, direction = SOUTH)),
            "foreign" to
                listOf(
                    belt(-1, 0),
                    splitter,
                    tunnel(1, 0, material = copperPlate, io = Io.INPUT),
                    tunnel(3, 0, material = copperPlate, io = Io.OUTPUT),
                    belt(4, 0, material = copperPlate),
                ),
            "swapped lanes" to
                listOf(
                    belt(-1, 0, load = LaneLoad.mixed(left = ironPlate, right = copperPlate)),
                    SplitterEntity(
                        Area(0, 0, 1, 2),
                        "splitter",
                        ironPlate,
                        EAST,
                        LaneLoad.mixed(left = ironPlate, right = copperPlate),
                    ),
                    tunnel(
                        1,
                        0,
                        io = Io.INPUT,
                        load = LaneLoad.mixed(left = copperPlate, right = ironPlate),
                    ),
                    tunnel(
                        3,
                        0,
                        io = Io.OUTPUT,
                        load = LaneLoad.mixed(left = copperPlate, right = ironPlate),
                    ),
                    belt(4, 0, load = LaneLoad.mixed(left = copperPlate, right = ironPlate)),
                ),
        ) { (label, entities) ->
            val errors = validateLayout(entities)
            assertNotNull(
                errors.firstOrNull { "is not fed straight" in it.message },
                "$label: ${errors.joinToString { it.message }}",
            )
        }
}
