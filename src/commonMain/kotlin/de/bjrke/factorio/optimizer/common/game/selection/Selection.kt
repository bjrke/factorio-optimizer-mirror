package de.bjrke.factorio.optimizer.common.game.selection

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.game.prototype.BeltTier
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.Surface

/**
 * The on/off flags living next to the factory codes in the single `selection` URL parameter: Space
 * Age and the use of the second belt lane. A flag is on exactly when its [code] appears in the
 * parameter.
 */
enum class SelectionFlag(val code: Char) {
    SPACE_AGE('S'),
    FULL_BELT('L'),

    /**
     * Present while Space Age is off when its single-machine choices have been captured, so
     * enabling it restores that set instead of seeding the defaults of a fresh base-game URL.
     */
    SPACE_AGE_CAPTURED('K');

    internal fun enabledIn(combinedSelection: String?) =
        combinedSelection != null && code in combinedSelection
}

/**
 * Whether a plan runs Space Age. An absent `selection` segment means the default, Space Age on; a
 * present segment turns it on only when it carries [SelectionFlag.SPACE_AGE], so the `-`
 * placeholder selects the base game. Both entry points read this one rule.
 */
fun spaceAgeIn(combinedSelection: String?) =
    combinedSelection == null || SelectionFlag.SPACE_AGE.enabledIn(combinedSelection)

fun fullBeltIn(combinedSelection: String?) = SelectionFlag.FULL_BELT.enabledIn(combinedSelection)

/** Whether the URL carries a captured Space Age selection, on or off. */
fun spaceAgeCapturedIn(combinedSelection: String?) =
    spaceAgeIn(combinedSelection) || SelectionFlag.SPACE_AGE_CAPTURED.enabledIn(combinedSelection)

/**
 * Placeholder for the `selection` URL segment when every choice is at its default. It is not a code
 * and decodes to the defaults; it only keeps the segment present so the route always matches.
 */
const val EMPTY_SELECTION = "-"

/**
 * The stored choices one `selection` URL segment carries, independent of what the active game
 * version and surface can use. Grouping them keeps [selectionString] and its callers from passing
 * the same argument tuple around; the numeric stack sizes stay separate URL segments.
 */
data class Selection(
    val factories: Set<Factory>,
    val spaceAge: Boolean,
    val surface: Surface,
    val fullBelt: Boolean,
    val belt: BeltTier?,
    val inserter: InserterTier?,
    val beltEnd: BeltEnd = BeltEnd.CONSTANT_COMBINATOR,
    val spaceAgeCaptured: Boolean = spaceAge,
)

/**
 * Decodes a stored selection from a `selection` parameter: choices are kept even when the current
 * game version or surface cannot use them, so toggling Space Age or changing planet restores them.
 */
fun selectionFromUrl(combinedSelection: String?): Selection {
    val spaceAge = spaceAgeIn(combinedSelection)
    return Selection(
        factories = FactoryConfig.decodeStored(combinedSelection, spaceAge),
        spaceAge = spaceAge,
        surface = surfaceFromUrl(combinedSelection) ?: Surface.NAUVIS,
        fullBelt = fullBeltIn(combinedSelection),
        belt = BeltTier.fromSelection(combinedSelection),
        inserter = InserterTier.fromSelection(combinedSelection),
        beltEnd = beltEndChoiceFromSelection(combinedSelection) ?: BeltEnd.CONSTANT_COMBINATOR,
        spaceAgeCaptured = spaceAgeCapturedIn(combinedSelection),
    )
}

/**
 * Encodes the stored [selection] into the single URL parameter. A captured Space Age selection
 * stays recoverable while Space Age is off through [SelectionFlag.SPACE_AGE_CAPTURED], unavailable
 * machines keep their codes, and sorting keeps the URL canonical. An all-defaults choice returns
 * the empty string; callers substitute [EMPTY_SELECTION] to keep the segment.
 */
fun selectionString(selection: Selection) = buildList {
    addAll(FactoryConfig.encodeStored(selection.factories).toList())
    if (selection.spaceAge) add(SelectionFlag.SPACE_AGE.code)
    else if (selection.spaceAgeCaptured) add(SelectionFlag.SPACE_AGE_CAPTURED.code)
    selection.surface.code?.let { add(it) }
    if (selection.fullBelt) add(SelectionFlag.FULL_BELT.code)
    selection.beltEnd.code?.let { add(it) }
    selection.belt?.code?.let { add(it) }
    selection.inserter?.code?.let { add(it) }
}
    .sorted()
    .joinToString("")
