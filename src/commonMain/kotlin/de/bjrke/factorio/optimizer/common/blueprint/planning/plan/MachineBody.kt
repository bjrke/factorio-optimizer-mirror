package de.bjrke.factorio.optimizer.common.blueprint.planning.plan

import de.bjrke.factorio.optimizer.common.core.model.Dimension
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FluidPort
import de.bjrke.factorio.optimizer.common.game.prototype.SpoilingChest
import de.bjrke.factorio.optimizer.common.game.prototype.prototypeFluidPorts
import de.bjrke.factorio.optimizer.common.model.FactoryProduction

/** The wire filters and the already-spoiled result an inserter serving one interface accepts. */
data class InserterFilter(
    val filters: Set<Material> = emptySet(),
    val spoilResult: Material? = null,
)

/**
 * The physical body a production is built as in the blueprint. A normal recipe is a factory
 * machine; a spoiling recipe is a one-tile chest that spoils its contents in place. Everything that
 * depends on the body rather than the recipe — footprint, blueprint entity name, fluid ports and
 * inserter filters — lives here, so the band search and row planner never special-case a factory.
 */
sealed interface MachineBody {
    /** The footprint of one placed body. */
    val size: Dimension

    /** Whether a power pole must cover this body. */
    val isPowered: Boolean

    /** Whether the blueprint entity carries a `recipe` field. */
    val writesRecipe: Boolean

    /** The name of the blueprint entity built for this body. */
    fun blueprintName(spoilingChest: SpoilingChest): String

    /** The fluid ports of this body at [direction], mirrored when requested. */
    fun fluidPorts(direction: Direction, mirror: Boolean): List<FluidPort>

    /** The filters for a belt inserter of [production] handling [materials] on [io]. */
    fun beltInserterFilter(
        production: FactoryProduction,
        io: Io,
        materials: Set<Material>,
    ): InserterFilter

    /**
     * The filters for a direct machine-to-machine inserter of [production] on one side of
     * [material]: [producer] is true for the body that hands the item out, false for the body that
     * takes it in.
     */
    fun linkInserterFilter(
        production: FactoryProduction,
        producer: Boolean,
        material: Material,
    ): InserterFilter
}

/** A regular recipe machine, built as its selected [factory]. */
data class FactoryMachine(val factory: Factory) : MachineBody {
    override val size: Dimension
        get() = factory.size

    override val isPowered: Boolean
        get() = factory.needsPower

    override val writesRecipe: Boolean
        get() = factory.writesRecipe

    override fun blueprintName(spoilingChest: SpoilingChest) = factory.identifier

    override fun fluidPorts(direction: Direction, mirror: Boolean) =
        prototypeFluidPorts(factory, direction, mirror)

    override fun beltInserterFilter(
        production: FactoryProduction,
        io: Io,
        materials: Set<Material>,
    ): InserterFilter =
        if (io == Io.OUTPUT && production.recipe.result.keys.count { !it.isFluid } > 1) {
            InserterFilter(filters = materials)
        } else {
            InserterFilter()
        }

    override fun linkInserterFilter(
        production: FactoryProduction,
        producer: Boolean,
        material: Material,
    ) = InserterFilter()
}

/**
 * A spoiling chest. It has no recipe in the game: it stores the source item until it spoils. Its
 * input inserter accepts both the source and an already-spoiled result, while its output inserter
 * accepts only the result so unspoiled items stay in the chest.
 */
data object SpoilingChestMachine : MachineBody {
    override val size = Dimension(1, 1)

    override val isPowered = false

    override val writesRecipe = false

    override fun blueprintName(spoilingChest: SpoilingChest) = spoilingChest.identifier

    override fun fluidPorts(direction: Direction, mirror: Boolean) = emptyList<FluidPort>()

    override fun beltInserterFilter(
        production: FactoryProduction,
        io: Io,
        materials: Set<Material>,
    ) = spoilingFilter(production, io)

    override fun linkInserterFilter(
        production: FactoryProduction,
        producer: Boolean,
        material: Material,
    ) = spoilingFilter(production, if (producer) Io.OUTPUT else Io.INPUT)

    private fun spoilingFilter(production: FactoryProduction, io: Io): InserterFilter {
        val source = production.recipe.ingredients.keys.single()
        val result = production.recipe.result.keys.single()
        return if (io == Io.INPUT) {
            InserterFilter(filters = setOf(source, result), spoilResult = result)
        } else {
            InserterFilter(filters = setOf(result))
        }
    }
}

private val factoryMachines = Factory.entries.associateWith(::FactoryMachine)

/** How [this] production is built in the blueprint. */
fun FactoryProduction.machineBody(): MachineBody =
    if (Category.SPOILING in recipe.categories) {
        SpoilingChestMachine
    } else {
        factoryMachines.getValue(factory)
    }
