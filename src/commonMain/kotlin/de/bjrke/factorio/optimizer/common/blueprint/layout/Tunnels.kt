package de.bjrke.factorio.optimizer.common.blueprint.layout

/**
 * The underground runs passing under the placed tiles, stored densely over the board's fixed
 * rectangle. Two runs may share a tile when their axes differ, or when their underground kinds
 * differ, so a tile keeps one bit per axis and kind — only a matching pair clashes.
 *
 * Four bits per tile answer a route's clash check without hashing a tile, an axis and a prototype
 * name. The `pipe` kind is always `material.isFluid`, never a prototype name.
 */
internal class Tunnels(private val width: Int, private val height: Int) {
    private val flags = ByteArray(width * height)

    /** Whether a run of the given axis and kind already passes under ([x], [y]). */
    fun has(x: Int, y: Int, horizontal: Boolean, pipe: Boolean): Boolean {
        if (!contains(x, y)) return false
        return flags[x + y * width].toInt() and (1 shl bit(horizontal, pipe)) != 0
    }

    fun mark(x: Int, y: Int, horizontal: Boolean, pipe: Boolean) {
        check(contains(x, y)) { "underground run leaves the board at ($x, $y)" }
        val slot = x + y * width
        flags[slot] = (flags[slot].toInt() or (1 shl bit(horizontal, pipe))).toByte()
    }

    fun clear() = flags.fill(0)

    private fun contains(x: Int, y: Int) = x in 0 until width && y in 0 until height

    private fun bit(horizontal: Boolean, pipe: Boolean) =
        (if (horizontal) 0 else 1) + (if (pipe) 2 else 0)
}
