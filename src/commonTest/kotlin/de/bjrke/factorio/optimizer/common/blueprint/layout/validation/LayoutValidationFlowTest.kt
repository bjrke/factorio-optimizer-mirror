package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.Direction.NORTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.SOUTH
import de.bjrke.factorio.optimizer.common.core.model.Direction.WEST
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals

private const val BELT = "express-transport-belt"
private const val SPLITTER = "express-splitter"

/** One splitter case: the entities, the reported message and the area that message must blame. */
private data class SplitterCase(
    val entities: List<LayoutEntity>,
    val message: String,
    val area: Area,
)

class LayoutValidationFlowTest : BaseGameCtxTest() {

    private fun belt(
        x: Int,
        y: Int,
        direction: Direction = EAST,
        material: Material = ironOre,
    ) = BeltEntity(areaTile(x, y), BELT, material, direction)

    /** A splitter facing [direction]; its two tiles lie across that facing. */
    private fun splitter(x: Int, y: Int, direction: Direction) =
        SplitterEntity(
            if (direction == EAST || direction == WEST) Area(x, y, 1, 2) else Area(x, y, 2, 1),
            SPLITTER,
            ironOre,
            direction,
        )

    /**
     * The reported fusion-reactor layout had a circuit splitter sitting in front of a machine: the
     * trunk arrived along its facing, so its back — the only side a splitter takes items on — was
     * empty.
     */
    @Test
    fun aSplitterWithoutABeltOnItsBackIsReported() =
        assertTableOf(
            SplitterCase(
                listOf(splitter(2, 0, EAST), belt(3, 0)),
                "splitter at (2,0) has no input",
                Area(2, 0, 1, 2),
            ),
            SplitterCase(
                listOf(belt(2, 0, SOUTH), splitter(2, 1, EAST), belt(3, 1)),
                "splitter at (2,1) has no input",
                Area(2, 1, 1, 2),
            ),
        ) { case ->
            assertEquals(
                listOf(LayoutIssue(case.message, case.area)),
                validateLayout(case.entities),
            )
        }

    @Test
    fun aSplitterFedStraightFromBehindIsAccepted() {
        val entities: List<LayoutEntity> =
            listOf(belt(1, 0), splitter(2, 0, EAST), belt(3, 0), belt(3, 1))

        assertEquals(emptyList(), validateLayout(entities))
    }

    /** A dead end is not a circle: the two ends of a straight line are not connected. */
    @Test
    fun aBeltLineThatEndsIsNotACircle() {
        val line: List<LayoutEntity> =
            listOf(belt(0, 0), belt(1, 0), belt(2, 0, SOUTH), belt(2, 1, SOUTH))

        assertEquals(emptyList(), validateLayout(line))
    }

    /**
     * A branch off a circle is not on it: the report names one tile per circle, and the belt the
     * splitter's second output feeds must not be blamed for the loop it merely receives from.
     */
    @Test
    fun aBeltCircleIsReportedOnceAtItsFirstTile() {
        val circle: List<LayoutEntity> =
            listOf(
                splitter(1, 1, SOUTH),
                belt(1, 0, SOUTH),
                belt(0, 0),
                belt(0, 1, NORTH),
                belt(0, 2, NORTH),
                belt(1, 2, WEST),
                belt(2, 2, EAST),
            )

        assertEquals(
            listOf(
                LayoutIssue(
                    "iron-ore belt loops back at (0,0)",
                    Area(0, 0, 3, 3),
                ),
            ),
            validateLayout(circle),
        )
    }

    /**
     * A one-way path from a splitter's branch into a second circle is not itself a circle, and the
     * two circles must be reported separately instead of being merged across the path.
     */
    @Test
    fun twoCirclesJoinedByAOneWayPathAreReportedSeparately() {
        val circlesAndPath: List<LayoutEntity> =
            listOf(
                belt(-1, 0),
                splitter(0, 0, EAST),
                belt(1, 0),
                belt(2, 0, NORTH),
                belt(2, -1, WEST),
                belt(1, -1, WEST),
                belt(0, -1, WEST),
                belt(-1, -1, SOUTH),
                belt(1, 1),
                belt(2, 1),
                belt(3, 1),
                belt(4, 1),
                belt(5, 1, SOUTH),
                belt(5, 2, WEST),
                belt(4, 2, NORTH),
            )

        assertEquals(
            listOf(
                LayoutIssue("iron-ore belt loops back at (-1,-1)", Area(-1, -1, 4, 3)),
                LayoutIssue("iron-ore belt loops back at (4,1)", Area(4, 1, 2, 2)),
            ),
            validateLayout(circlesAndPath),
        )
    }
}
