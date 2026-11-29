package de.bjrke.factorio.optimizer.common.blueprint.layout

import de.bjrke.factorio.optimizer.common.game.prototype.Surface

/**
 * How a solid belt is terminated: the plain constant-combinator label (the default), an infinity
 * chest (a cheat test source/sink) or one of the chest markers that actually move items.
 *
 * The chest markers that move items need ground, so a space platform only allows the
 * constant-combinator label and the infinity chest, which is a cheat entity without that
 * restriction; every other surface offers all of them.
 */
enum class BeltEnd(val code: Char?, val identifier: String) {
    CONSTANT_COMBINATOR(null, "constant-combinator"),
    INFINITY_CHEST('X', "infinity-chest"),
    BUFFER_CHEST('H', "buffer-chest"),
    STORAGE_CHEST('G', "storage-chest"),
    WOODEN_CHEST('W', "wooden-chest"),
    STEEL_CHEST('D', "steel-chest");

    /** Whether this marker may be built on [surface]; every real chest marker needs ground. */
    fun allowedOn(surface: Surface) =
        this == CONSTANT_COMBINATOR || this == INFINITY_CHEST || surface != Surface.SPACE

    /** Whether this is a chest marker (rather than the plain constant-combinator label). */
    val isChest: Boolean
        get() = this != CONSTANT_COMBINATOR

    companion object {
        /** The code table; the URL decoders in `prototype.selection` read it. */
        internal val byCode = entries.filter { it.code != null }.associateBy { it.code }
    }
}
