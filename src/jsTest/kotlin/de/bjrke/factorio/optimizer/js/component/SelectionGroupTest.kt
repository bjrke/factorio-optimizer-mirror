package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlanResult
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.copperOre
import de.bjrke.factorio.optimizer.common.fixtures.ironOre
import de.bjrke.factorio.optimizer.common.fixtures.testLogisticsConfig
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.ComponentTest
import de.bjrke.test.assertAll
import de.bjrke.test.normalizedColor
import de.bjrke.test.render
import kotlin.test.Test
import kotlin.test.assertEquals
import react.create
import web.cssom.Display
import web.cssom.FlexWrap
import web.cssom.LineStyle
import web.cssom.flex
import web.cssom.functions.rgb
import web.cssom.getComputedStyle
import web.cssom.nowrap
import web.cssom.px
import web.cssom.solid
import web.dom.Element

/**
 * The selection controls are grouped into rows. A line may break between groups, never inside one,
 * so every group is a `nowrap` flex row and neighboring groups are separate siblings.
 */
class SelectionGroupTest : ComponentTest(), GameCtxTestMixin by BaseGameCtxTest() {

    private val factoryConfig = FactoryConfig(spaceAge = true)

    private fun renderFactorySelector() =
        render(
            factorySelector.create {
                config = factoryConfig
                selectedFactories = factoryConfig.defaults
                selectFactory = {}
            },
        )

    private fun renderPlanetSelector() =
        render(
            planetSelector.create {
                selectedSurface = Surface.NAUVIS
                availableSurfaces = Surface.entries
                enabled = true
                selectSurface = {}
            },
        )

    private fun renderLogisticsSelector() =
        render(
            logisticsSelector.create {
                config = testLogisticsConfig
                surface = Surface.NAUVIS
                selectedBelt = testLogisticsConfig.defaultBelt
                selectedInserter = testLogisticsConfig.defaultInserter
                beltLanes = 1
                beltStack = testLogisticsConfig.beltStackMin(testLogisticsConfig.defaultInserter)
                inserterStack = 1
                beltEnd = BeltEnd.CONSTANT_COMBINATOR
                selectBelt = {}
                selectInserter = {}
                selectBeltLanes = {}
                selectBeltStack = {}
                selectInserterStack = {}
                selectBeltEnd = {}
            },
        )

    private fun renderMaterialSelector() =
        render(
            materialSelector.create {
                material = ironOre
                availableMaterials = listOf(ironOre, copperOre)
                changeMaterial = {}
            },
        )

    private fun renderIntermediateLimit() =
        render(
            intermediateLimitInput.create {
                value = 10
                change = {}
            },
        )

    private fun renderSpaceAgeToggle() =
        render(
            spaceAgeToggle.create {
                enabled = true
                toggle = {}
            },
        )

    private fun renderCopyButton() =
        render(
            blueprintCopyButton.create {
                outcome = BlueprintPlanResult.Unavailable("unavailable")
                blueprint = null
            },
        )

    private fun groups(container: Element): List<Element> {
        // every top-level element a selector renders is one group row
        return (0 until container.children.length).map { container.children.item(it) as Element }
    }

    private fun rows(groups: List<Element>) = groups.map {
        getComputedStyle(it).display to getComputedStyle(it).flexWrap
    }

    private fun allGroups() =
        listOf(
                renderFactorySelector(),
                renderPlanetSelector(),
                renderLogisticsSelector(),
                renderMaterialSelector(),
                renderIntermediateLimit(),
                renderSpaceAgeToggle(),
                renderCopyButton(),
            )
            .flatMap { groups(it.container) }

    private fun assertNeighborsAreSiblings(groups: List<Element>) =
        assertEquals(
            emptyList(),
            groups.zipWithNext().filterNot { (left, right) -> left.nextElementSibling === right },
        )

    @Test
    fun everySelectionGroupIsOneNowrapRow() {
        val groups = allGroups()

        assertEquals(List(groups.size) { Display.flex to FlexWrap.nowrap }, rows(groups))
    }

    @Test
    fun everySelectionGroupIsBoxedWithAThinBorder() {
        val groups = allGroups()

        assertEquals(
            List(groups.size) {
                Triple(LineStyle.solid, 1.px, normalizedColor(rgb(120, 120, 120)))
            },
            groups.map {
                Triple(
                    getComputedStyle(it).borderTopStyle,
                    getComputedStyle(it).borderTopWidth,
                    getComputedStyle(it).borderTopColor,
                )
            },
        )
    }

    @Test
    fun singleControlsCarryTheIconOptionsInnerSpacing() {
        val controls =
            listOf(renderMaterialSelector().container, renderIntermediateLimit().container).map {
                (it.children.item(0) as Element).children.item(0) as Element
            }

        assertEquals(
            List(controls.size) { listOf(0.px, 0.px, 2.px, 2.px) },
            controls.map {
                listOf(
                    getComputedStyle(it).marginTop,
                    getComputedStyle(it).marginLeft,
                    getComputedStyle(it).paddingTop,
                    getComputedStyle(it).paddingLeft,
                )
            },
        )
    }

    @Test
    fun neighboringGroupsAreSeparateSiblings() {
        val factoryGroups = groups(renderFactorySelector().container)
        val logisticsGroups = groups(renderLogisticsSelector().container)

        assertAll(
            { assertNeighborsAreSiblings(factoryGroups) },
            { assertNeighborsAreSiblings(logisticsGroups) },
        )
    }

    @Test
    fun eachLogicalGroupGetsItsOwnContainer() {
        val factories = groups(renderFactorySelector().container)

        assertAll(
            {
                // one row per exclusive group plus one row for the independently toggled machines
                assertEquals(
                    factoryConfig.groups.map { it.size } + factoryConfig.singles.size,
                    factories.map { it.querySelectorAll("input").length },
                )
            },
            {
                // the surface radios stay together in one row
                assertEquals(
                    listOf(Surface.entries.size),
                    groups(renderPlanetSelector().container).map {
                        it.querySelectorAll("input").length
                    },
                )
            },
            {
                // the belt, the inserter and the belt end each get their own row
                assertEquals(3, groups(renderLogisticsSelector().container).size)
            },
            // a single control is still a group of one
            { assertEquals(1, groups(renderMaterialSelector().container).size) },
            { assertEquals(1, groups(renderIntermediateLimit().container).size) },
            { assertEquals(1, groups(renderSpaceAgeToggle().container).size) },
            { assertEquals(1, groups(renderCopyButton().container).size) },
        )
    }
}
