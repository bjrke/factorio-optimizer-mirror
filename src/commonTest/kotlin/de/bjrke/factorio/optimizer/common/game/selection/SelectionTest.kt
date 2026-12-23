package de.bjrke.factorio.optimizer.common.game.selection

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.game.prototype.BeltTier
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.test.assertAll
import de.bjrke.test.assertContainsNot
import de.bjrke.test.assertTable
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelectionTest {

    /** Every code that can occur in the single `selection` URL parameter. */
    private val allCodes =
        Factory.entries.mapNotNull { it.code } +
            Surface.entries.mapNotNull { it.code } +
            BeltTier.entries.mapNotNull { it.code } +
            InserterTier.entries.mapNotNull { it.code } +
            SelectionFlag.entries.map { it.code } +
            BeltEnd.entries.mapNotNull { it.code }

    private val belt = BeltTier.FAST_TRANSPORT_BELT
    private val inserter = InserterTier.FAST_INSERTER

    private fun defaultSelection(spaceAge: Boolean, surface: Surface = Surface.NAUVIS) =
        selectionString(
            Selection(
                FactoryConfig(spaceAge, surface).defaults,
                spaceAge,
                surface,
                fullBelt = false,
                belt,
                inserter,
            ),
        )

    @Test
    fun everySelectionCodeIsUnique() {
        val duplicates = allCodes.groupingBy { it }.eachCount().filterValues { it > 1 }.keys

        assertEquals(emptySet(), duplicates, "duplicate selection codes")
    }

    @Test
    fun defaultBaseGameSelectionIsEmpty() = assertEquals("", defaultSelection(spaceAge = false))

    @Test
    fun theEmptyPlaceholderDecodesToTheBaseGameDefaults() =
        assertAll(
            { assertFalse(SelectionFlag.SPACE_AGE.enabledIn(EMPTY_SELECTION)) },
            {
                assertEquals(
                    FactoryConfig(false).defaults,
                    FactoryConfig(false).fromUrl(EMPTY_SELECTION),
                )
            },
            { assertNull(surfaceFromUrl(EMPTY_SELECTION)) },
            { assertNull(BeltTier.fromSelection(EMPTY_SELECTION)) },
            { assertNull(InserterTier.fromSelection(EMPTY_SELECTION)) },
        )

    @Test
    fun factorySelectionRoundTrip() =
        assertTable(listOf(false, true)) { spaceAge ->
            val config = FactoryConfig(spaceAge)

            assertEquals(config.defaults, config.fromUrl(defaultSelection(spaceAge)), "$spaceAge")
        }

    @Test
    fun aSurfaceDefaultFactoryIsOmittedAndRestored() {
        val config = FactoryConfig(spaceAge = true, surface = Surface.SPACE)
        val selection = defaultSelection(spaceAge = true, surface = Surface.SPACE)

        assertAll(
            { assertContainsNot(selection, "h") },
            { assertEquals(config.defaults, config.fromUrl(selection)) },
        )
    }

    @Test
    fun defaultSpaceAgeSelectionKeepsTheDefaultOnMachines() {
        val selection = defaultSelection(spaceAge = true)

        assertAll(
            { assertTrue(SelectionFlag.SPACE_AGE.enabledIn(selection)) },
            {
                assertEquals(
                    emptyList(),
                    FactoryConfig(true)
                        .singles
                        .mapNotNull { it.code }
                        .filterNot { it in selection },
                    "the default-on machines keep their code: $selection",
                )
            },
        )
    }

    @Test
    fun nonDefaultChoicesAreEncodedAndDecodeBack() {
        val selection =
            selectionString(
                Selection(
                    FactoryConfig(false).defaults,
                    spaceAge = false,
                    Surface.VULCANUS,
                    fullBelt = true,
                    BeltTier.EXPRESS_TRANSPORT_BELT,
                    InserterTier.BULK_INSERTER,
                ),
            )

        assertAll(
            { assertEquals("Levy", selection) },
            { assertEquals(Surface.VULCANUS, surfaceFromUrl(selection)) },
            { assertTrue(SelectionFlag.FULL_BELT.enabledIn(selection)) },
            { assertEquals(BeltTier.EXPRESS_TRANSPORT_BELT, BeltTier.fromSelection(selection)) },
            { assertEquals(InserterTier.BULK_INSERTER, InserterTier.fromSelection(selection)) },
        )
    }

    @Test
    fun flagsAreOffWhenTheirCodeIsAbsent() =
        assertTableOf(
            "S" to true,
            "abcSL" to true,
            "L" to false,
            null to false,
        ) { (selection, expected) ->
            assertEquals(expected, SelectionFlag.SPACE_AGE.enabledIn(selection))
        }

    @Test
    fun anAbsentSelectionMeansSpaceAge() =
        assertTableOf(
            null to true,
            "S" to true,
            EMPTY_SELECTION to false,
            "" to false,
        ) { (selection, expected) ->
            assertEquals(expected, spaceAgeIn(selection))
        }

    @Test
    fun theCliBeltEndValueIsExact() =
        assertAll(
            { assertEquals(BeltEnd.STEEL_CHEST, beltEndFromIdentifier("steel-chest")) },
            { assertEquals(BeltEnd.STEEL_CHEST, beltEndFromIdentifier("D")) },
            { assertNull(beltEndFromIdentifier("Debug")) },
        )

    private fun beltEndSelection(spaceAge: Boolean, surface: Surface, beltEnd: BeltEnd) =
        selectionString(
            Selection(
                FactoryConfig(spaceAge).defaults,
                spaceAge,
                surface,
                fullBelt = false,
                belt,
                inserter,
                beltEnd = beltEnd,
            ),
        )

    @Test
    fun theBeltEndSelectionRoundTrips() =
        assertTable(BeltEnd.entries) { beltEnd ->
            val selection = beltEndSelection(spaceAge = true, Surface.NAUVIS, beltEnd)

            assertEquals(beltEnd, beltEndFromSelection(selection, Surface.NAUVIS))
        }

    @Test
    fun aGroundChestMarkerFallsBackToTheLabelInSpace() =
        assertTable(BeltEnd.entries.filter { it.isChest && it != BeltEnd.INFINITY_CHEST }) { beltEnd
            ->
            val selection = beltEndSelection(spaceAge = true, Surface.SPACE, beltEnd)

            assertEquals(
                BeltEnd.CONSTANT_COMBINATOR,
                beltEndFromSelection(selection, Surface.SPACE),
            )
        }

    @Test
    fun theInfinityChestIsAllowedOnASpacePlatform() =
        assertAll(
            { assertEquals(BeltEnd.INFINITY_CHEST, beltEndFromSelection("X", Surface.SPACE)) },
            { assertEquals(BeltEnd.INFINITY_CHEST, beltEndFromSelection("X", Surface.NAUVIS)) },
            {
                assertEquals(
                    BeltEnd.CONSTANT_COMBINATOR,
                    beltEndFromSelection("G", Surface.SPACE),
                )
            },
        )

    @Test
    fun theOldCheatCodeStillSelectsTheInfinityChest() =
        assertEquals(BeltEnd.INFINITY_CHEST, beltEndFromSelection("X", Surface.NAUVIS))
}
