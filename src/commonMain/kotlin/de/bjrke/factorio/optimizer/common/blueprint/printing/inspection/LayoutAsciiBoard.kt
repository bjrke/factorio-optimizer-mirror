package de.bjrke.factorio.optimizer.common.blueprint.printing.inspection

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestLikeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Plumbing
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.TransportEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.boundingBox

/** Codes for the materials on belts and in pipes; cycled if a blueprint ever uses more. */
private const val MATERIAL_CODES = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"

/** Columns per ruler digit in the layout header. */
private const val RULER_STEP = 10

/** The size line and the ruler-columned tile grid of a layout, ready to be printed. */
internal class AsciiBoard(val header: String, val grid: String)

/** Draws the tiles of [entities] below a size line and an x ruler, so a failure can be located. */
internal fun asciiBoard(entities: List<LayoutEntity>): AsciiBoard {
    val box = entities.map { it.area }.boundingBox() ?: throw NoSuchElementException()

    val minX = box.x
    val minY = box.y
    val maxX = box.endX - 1
    val maxY = box.endY - 1
    val width = box.width
    val height = box.height

    val codes = AsciiCodes(entities)
    val grid = Array(height) { CharArray(width) { ' ' } }
    for (entity in entities) {
        for ((x, y) in entity.area) grid[y - minY][x - minX] = codes.of(entity)
    }

    val labelWidth = maxY.toString().length
    val prefix = " ".repeat(labelWidth + 1)
    val drawn = buildString {
        append(prefix)
        for (x in minX..maxX) append(
            if (x % RULER_STEP == 0) (x / RULER_STEP) % RULER_STEP else ' ',
        )
        append('\n')
        for (row in 0 until height) {
            append((minY + row).toString().padStart(labelWidth))
            append(' ')
            append(grid[row])
            append('\n')
        }
    }
    return AsciiBoard("layout ${width}x$height\n", drawn)
}

/**
 * The character for every entity: machines count up in digits, belts show their material's code,
 * and inserters and loaders point the way their material goes.
 *
 * `of` groups the entity kinds first (`ChestLikeEntity`, `Plumbing`) and switches over the group in
 * its own function: an exhaustive `when` over every entity kind directly reached Detekt's
 * CyclomaticComplexMethod limit, and grouping keeps the dispatch exhaustive for new kinds.
 */
private class AsciiCodes(entities: List<LayoutEntity>) {
    private val listedMaterials = materials(entities)
    private val materialCodes =
        listedMaterials.withIndex().associate { (index, material) ->
            material to MATERIAL_CODES[index % MATERIAL_CODES.length]
        }

    private val listedRecipes =
        entities.filterIsInstance<MachineEntity>().map { it.recipe }.distinct()
    private val recipeCodes =
        listedRecipes.withIndex().associate { (index, recipe) -> recipe to '1' + index }

    /** The materials in code order, i.e. the order the legend lists them. */
    fun materials(): List<Material> = listedMaterials

    fun materialCode(material: Material): Char = materialCodes.getValue(material)

    /** The recipes in code order, i.e. the order the legend lists their machines. */
    fun recipes(): List<String> = listedRecipes

    fun recipeCode(recipe: String): Char = recipeCodes.getValue(recipe)

    fun of(entity: LayoutEntity): Char =
        when (entity) {
            is MachineEntity -> recipeCodes.getValue(entity.recipe)
            is InserterEntity -> arrow(entity.direction)
            is BeltEntity ->
                if (entity.load.isMixed) '~' else materialCodes.getValue(entity.material)
            is UndergroundBeltEntity -> if (entity.io == Io.INPUT) '(' else ')'
            is SplitterEntity -> '='
            is LoaderEntity -> arrow(entity.direction)
            is ChestLikeEntity -> chestCode(entity)
            is MarkerEntity -> 'C'
            is Plumbing -> plumbingCode(entity)
            is PoleEntity -> '+'
        }

    /** Chests and the infinity chest, one letter each. */
    private fun chestCode(chest: ChestLikeEntity): Char =
        when (chest) {
            is InfinityChestEntity -> '#'
            is ChestEntity -> chestGlyph(chest.name)
        }

    /** Pipes, pipe-to-ground ends and the infinity pipe, one letter each. */
    private fun plumbingCode(plumbing: Plumbing): Char =
        when (plumbing) {
            is PipeEntity -> '-'
            is InfinityPipeEntity -> '*'
            is PipeToGroundEntity -> 'o'
        }
}

/** The materials a layout moves, in name order: the order the legend codes follow. */
private fun materials(entities: List<LayoutEntity>) = buildSet {
    for (entity in entities) {
        when (entity) {
            is TransportEntity -> addAll(entity.materials)
            is MarkerEntity -> add(entity.signal.material)
            else -> {}
        }
    }
}
    .sortedBy { it.name }

/** Direction arrows for inserters and loaders, which point their material instead of naming it. */
private fun arrow(direction: Direction) =
    when (direction) {
        Direction.NORTH -> '^'
        Direction.SOUTH -> 'v'
        Direction.EAST -> '>'
        Direction.WEST -> '<'
    }

/** The glyph of a chest marker, one letter per chest type. */
private fun chestGlyph(name: String) =
    when {
        name.startsWith("buffer") -> 'B'
        name.startsWith("storage") -> 'S'
        name.startsWith("wooden") -> 'W'
        else -> 'T'
    }

/**
 * The legend that decodes the board's codes: the built recipes, the materials, the signals of the
 * constant combinators, the two infinity entities and the chest types, each in code order.
 */
internal fun asciiLegend(entities: List<LayoutEntity>): String {
    val codes = AsciiCodes(entities)
    val machines = entities.filterIsInstance<MachineEntity>()
    val legend = StringBuilder()
    for (recipe in codes.recipes()) {
        val machine = machines.first { it.recipe == recipe }
        legend.append("  ${codes.recipeCode(recipe)} = ${machine.name}: $recipe\n")
    }
    for (material in codes.materials()) {
        legend.append("  ${codes.materialCode(material)} = ${material.prototypeName}\n")
    }
    if (entities.any { it is BeltEntity && it.load.isMixed }) {
        legend.append("  ~ = mixed belt\n")
    }
    return legend
        .append(markerLegend(entities))
        .append(infinityLegend(entities))
        .append(chestLegend(entities))
        .toString()
}

/** One line per signal a constant combinator carries. */
private fun markerLegend(entities: List<LayoutEntity>): String =
    entities
        .asSequence()
        .filterIsInstance<MarkerEntity>()
        .map { it.signal.material }
        .distinct()
        .sortedBy { it.name }
        .joinToString("") { "  C = constant-combinator: ${it.prototypeName}\n" }

/** The fixed infinity entity codes, listed when the layout holds one of them. */
private fun infinityLegend(entities: List<LayoutEntity>): String = buildString {
    if (entities.any { it is InfinityChestEntity }) append("  # = infinity-chest\n")
    if (entities.any { it is InfinityPipeEntity }) append("  * = infinity-pipe\n")
}

/** One line per chest type, under the letter [chestGlyph] gives it. */
private fun chestLegend(entities: List<LayoutEntity>): String =
    entities
        .asSequence()
        .filterIsInstance<ChestEntity>()
        .map { it.name }
        .distinct()
        .sorted()
        .joinToString("") { "  ${chestGlyph(it)} = $it\n" }
