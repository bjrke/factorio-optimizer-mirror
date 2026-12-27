package de.bjrke.factorio.optimizer.common.game.prototype

/** A chest used as a spoiling machine, with its prototype name and inventory slots. */
enum class SpoilingChest(val identifier: String, val slots: Int) {
    WOODEN("wooden-chest", 16),
    STEEL("steel-chest", 48),
}
