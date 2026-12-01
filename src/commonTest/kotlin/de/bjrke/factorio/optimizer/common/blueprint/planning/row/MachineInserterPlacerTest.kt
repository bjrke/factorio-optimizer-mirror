package de.bjrke.factorio.optimizer.common.blueprint.planning.row

import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals

/** One inserter-pattern case: how many near and far inserters, and the free edge columns. */
private data class InserterCase(
    val near: Int,
    val far: Int,
    val width: Int,
    val expected: List<Boolean>,
)

class MachineInserterPlacerTest {

    @Test
    fun theInserterPatternInterleavesTheLanesAndScalesThemToTheFreeColumns() =
        assertTableOf(
            InserterCase(2, 1, 4, listOf(false, true, false)),
            InserterCase(1, 2, 4, listOf(true, false, true)),
            InserterCase(2, 0, 3, listOf(false, false)),
            InserterCase(0, 2, 3, listOf(true, true)),
            InserterCase(0, 0, 3, emptyList()),
            InserterCase(3, 2, 3, listOf(false, true, false)),
            InserterCase(2, 2, 3, listOf(false, true, false)),
            InserterCase(1, 5, 3, listOf(true, false, true)),
            InserterCase(0, 5, 2, listOf(true, true)),
            InserterCase(5, 0, 2, listOf(false, false)),
            InserterCase(5, 5, 2, listOf(false, true)),
            InserterCase(5, 50, 2, listOf(true, false)),
            InserterCase(50, 5, 2, listOf(false, true)),
            InserterCase(2, 1, 1, listOf(false)),
            InserterCase(2, 1, 0, emptyList()),
        ) { case ->
            val amounts = mapOf(false to case.near.toDouble(), true to case.far.toDouble())
            val pattern = inserterPattern(amounts, case.width)
            assertEquals(case.expected, pattern.toList())
        }
}
