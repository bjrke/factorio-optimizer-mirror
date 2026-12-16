package de.bjrke.factorio.optimizer.common.blueprint.layout.validation

import de.bjrke.factorio.optimizer.common.blueprint.layout.LayoutIssue
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction.EAST
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import kotlin.test.Test
import kotlin.test.assertEquals

class LayoutValidationPowerTest : BaseGameCtxTest() {

    private val inserter =
        InserterEntity(
            areaTile(0, 0),
            "fast-inserter",
            setOf(ironPlate),
            direction = EAST,
            long = false,
        )

    private fun pole(x: Int, neighbors: List<Int> = emptyList()) =
        PoleEntity(areaTile(x, 0), "medium-electric-pole", neighbors)

    @Test
    fun aPoweredEntityOutsideEverySupplyAreaIsReported() {
        val errors = mutableListOf<LayoutIssue>()

        validatePower(listOf(inserter, pole(5)), supplyRadius = 1, errors)

        assertEquals(
            listOf(
                LayoutIssue(
                    "fast-inserter at (0,0) has no power pole",
                    inserter.area,
                ),
            ),
            errors,
        )
    }

    @Test
    fun aPoleCoveringTheEntityIsAccepted() {
        val errors = mutableListOf<LayoutIssue>()

        validatePower(listOf(inserter, pole(1)), supplyRadius = 1, errors)

        assertEquals(emptyList(), errors)
    }

    @Test
    fun polesMustListTheirPartners() {
        val errors = mutableListOf<LayoutIssue>()
        val poles = listOf(pole(0), pole(3))

        validatePower(poles, supplyRadius = 0, errors)

        assertEquals(
            listOf(
                LayoutIssue("pole at (0,0) is not wired", poles[0].area),
                LayoutIssue("pole at (3,0) is not wired", poles[1].area),
            ),
            errors,
        )
    }

    @Test
    fun wiredPolesFormOneNetwork() {
        val errors = mutableListOf<LayoutIssue>()
        val poles = listOf(pole(0, listOf(2)), pole(3, listOf(1)))

        validatePower(poles, supplyRadius = 0, errors)

        assertEquals(emptyList(), errors)
    }

    @Test
    fun twoWiredGroupsAreReported() {
        val errors = mutableListOf<LayoutIssue>()
        val poles =
            listOf(
                pole(0, listOf(2)),
                pole(3, listOf(1)),
                pole(20, listOf(4)),
                pole(23, listOf(3)),
            )

        validatePower(poles, supplyRadius = 0, errors)

        assertEquals(
            listOf(
                LayoutIssue(
                    "power pole network at (20,0) is not wired to the rest",
                    Area(20, 0, 4, 1),
                ),
            ),
            errors,
        )
    }
}
