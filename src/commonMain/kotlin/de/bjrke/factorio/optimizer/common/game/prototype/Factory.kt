package de.bjrke.factorio.optimizer.common.game.prototype

import de.bjrke.factorio.optimizer.common.core.model.Dimension
import de.bjrke.factorio.optimizer.common.core.model.Direction

// AM1's only real limitation is fluids, expressed by omitting `crafting-with-fluid`. Since Factorio
// 0.17 every assembling machine accepts an unlimited number of ingredients (the old 2/4/6 slots
// were removed), so no ingredient cap is modelled.
private val assembler1Categories = setOf(Category.CRAFTING, Category.ADVANCED_CRAFTING)
private val assembler2Categories = assembler1Categories.plus(Category.CRAFTING_WITH_FLUID)
private val smelterCategories = setOf(Category.SMELTING)

/**
 * How a machine is fuelled. [BURNING] is the one combustible fuel [burnerFuel] supplies on the
 * machine's surface; [NUTRIENTS] is the biochamber's nutrient supply, which is not a burning fuel.
 */
enum class FactoryFuel {
    BURNING,
    NUTRIENTS,
}

/**
 * The curated stats and gating flags of a [Factory]. [productivity] is the machine's built-in
 * productivity bonus (its output is multiplied by `1 + productivity` without consuming more
 * ingredients). [preferred] marks the Space Age speciality machines that should be used whenever
 * they can run a recipe, even without a bonus (the cryogenic plant). These values are curated
 * fallbacks; the optimizer prefers the stats derived from the prototype dump (see [MachineStats]).
 *
 * [outputsDirectly] marks machines that place their product straight onto a belt (the mining drills
 * and the recycler): they need no output inserter. [stacksOnBelt] marks the subset that also builds
 * belt stacks (the big mining drill and the recycler); the other drills place single items.
 *
 * The flags live in a value object so the enum constant names what the machine *is* (its code,
 * identifier and categories) and the stats read as one coherent block. [size] and [placedDirection]
 * are the machine's prototype geometry the layout and its fluid ports read.
 */
data class FactorySpec(
    val speed: Double = 1.0,
    val productivity: Double = 0.0,
    val preferred: Boolean = false,
    val spaceAgeOnly: Boolean = false,
    val outputsDirectly: Boolean = false,
    val stacksOnBelt: Boolean = false,
    /**
     * The fuel the machine needs to run a recipe, so the optimizer adds it to its recipes. The
     * furnaces burn the surface's fuel; the biochamber consumes nutrients, which are not a burning
     * fuel. The burner mining drill also burns fuel, but it is an early-game machine that feeds a
     * furnace directly and is never laid out (a mining drill source is imported), so its fuel stays
     * out of the plan.
     */
    val fuel: FactoryFuel? = null,
    /**
     * Whether the machine draws power from the electric grid, so the layout has to cover it with a
     * pole. It is not the negation of [fuel]: the captive biter spawner and the burner mining drill
     * need no power but their fuel is not modelled, and the burner mining drill is never laid out.
     * Every fuelled machine is unpowered, which is why the two facts live side by side.
     */
    val needsPower: Boolean = true,
    /** Curated fallback for [MachineStats.energyUsage] when no dump was parsed. */
    val energyUsage: Double = 0.0,
    /**
     * The machine's footprint in tiles, from its prototype. It bounds the inserters that fit on one
     * edge and is the pivot for turning and mirroring the fluid port tiles outside it.
     */
    val size: Dimension = Dimension(3, 3),
    /**
     * The facing a row gives the machine: its fluid inputs then face one lane side and its fluid
     * results the other. The blueprint turns the entity to it, and [prototypeFluidPorts] rotates
     * the prototype's north-facing ports to it.
     */
    val placedDirection: Direction = Direction.NORTH,
)

/**
 * A machine that can run recipes. Some machines only exist with a certain mod active
 * ([spaceAgeOnly]), which [FactoryConfig] uses to gate what the user can pick.
 */
enum class Factory(
    val code: Char?,
    val identifier: String,
    val categories: Set<Category>,
    val spec: FactorySpec = FactorySpec(),
) {
    ASSEMBLING_MACHINE_1(
        '1',
        "assembling-machine-1",
        assembler1Categories,
        FactorySpec(speed = 0.5),
    ),
    ASSEMBLING_MACHINE_2(
        '2',
        "assembling-machine-2",
        assembler2Categories,
        FactorySpec(speed = 0.75),
    ),
    ASSEMBLING_MACHINE_3(
        null,
        "assembling-machine-3",
        assembler2Categories,
        FactorySpec(speed = 1.25),
    ),
    OIL_REFINERY(
        null,
        "oil-refinery",
        setOf(Category.OIL_PROCESSING),
        FactorySpec(size = Dimension(5, 5), placedDirection = Direction.SOUTH),
    ),
    CHEMICAL_PLANT(null, "chemical-plant", setOf(Category.CHEMISTRY)),
    CENTRIFUGE(null, "centrifuge", setOf(Category.CENTRIFUGING)),
    // the silo builds rocket parts in both games; only the base game gets a space-science launch
    ROCKET_SILO(
        null,
        "rocket-silo",
        setOf(Category.ROCKET_BUILDING),
        FactorySpec(size = Dimension(9, 9)),
    ),
    STONE_FURNACE(
        'f',
        "stone-furnace",
        smelterCategories,
        FactorySpec(
            fuel = FactoryFuel.BURNING,
            needsPower = false,
            energyUsage = 90_000.0,
            size = Dimension(2, 2),
        ),
    ),
    STEEL_FURNACE(
        's',
        "steel-furnace",
        smelterCategories,
        FactorySpec(
            speed = 2.0,
            fuel = FactoryFuel.BURNING,
            needsPower = false,
            energyUsage = 90_000.0,
            size = Dimension(2, 2),
        ),
    ),
    ELECTRIC_FURNACE(null, "electric-furnace", smelterCategories, FactorySpec(speed = 2.0)),
    BIOCHAMBER(
        'b',
        "biochamber",
        setOf(Category.ORGANIC),
        FactorySpec(
            speed = 2.0,
            productivity = 0.5,
            preferred = true,
            spaceAgeOnly = true,
            fuel = FactoryFuel.NUTRIENTS,
            needsPower = false,
            energyUsage = 500_000.0,
        ),
    ),
    FOUNDRY(
        'F',
        "foundry",
        setOf(Category.METALLURGY),
        FactorySpec(
            speed = 4.0,
            productivity = 0.5,
            preferred = true,
            spaceAgeOnly = true,
            size = Dimension(5, 5),
            placedDirection = Direction.SOUTH,
        ),
    ),
    CRYOGENIC_PLANT(
        'C',
        "cryogenic-plant",
        setOf(Category.CRYOGENICS),
        FactorySpec(
            speed = 2.0,
            preferred = true,
            spaceAgeOnly = true,
            size = Dimension(5, 5),
            placedDirection = Direction.SOUTH,
        ),
    ),
    ELECTROMAGNETIC_PLANT(
        'm',
        "electromagnetic-plant",
        setOf(Category.ELECTROMAGNETICS),
        FactorySpec(
            speed = 2.0,
            productivity = 0.5,
            preferred = true,
            spaceAgeOnly = true,
            size = Dimension(4, 4),
            placedDirection = Direction.EAST,
        ),
    ),
    CRUSHER(null, "crusher", setOf(Category.CRUSHING), FactorySpec(spaceAgeOnly = true)),
    ASTEROID_COLLECTOR(
        null,
        "asteroid-collector",
        setOf(Category.ASTEROID_COLLECTION),
        FactorySpec(spaceAgeOnly = true),
    ),
    RECYCLER(
        'r',
        "recycler",
        setOf(Category.RECYCLING),
        FactorySpec(
            spaceAgeOnly = true,
            outputsDirectly = true,
            stacksOnBelt = true,
            size = Dimension(4, 2),
        ),
    ),
    CAPTIVE_BITER_SPAWNER(
        null,
        "captive-biter-spawner",
        setOf(Category.CAPTIVE_SPAWNER_PROCESS),
        FactorySpec(spaceAgeOnly = true, needsPower = false),
    ),
    BURNER_MINING_DRILL(
        'B',
        "burner-mining-drill",
        setOf(Category.MINING_BASIC_SOLID),
        FactorySpec(speed = 0.25, outputsDirectly = true, needsPower = false),
    ),
    ELECTRIC_MINING_DRILL(
        'E',
        "electric-mining-drill",
        setOf(Category.MINING_BASIC_SOLID),
        FactorySpec(speed = 0.5, outputsDirectly = true),
    ),
    BIG_MINING_DRILL(
        null,
        "big-mining-drill",
        setOf(Category.MINING_BASIC_SOLID, Category.MINING_HARD_SOLID),
        FactorySpec(speed = 2.5, spaceAgeOnly = true, outputsDirectly = true, stacksOnBelt = true),
    ),
    PUMPJACK(null, "pumpjack", setOf(Category.MINING_FLUID), FactorySpec(speed = 1.0)),
    OFFSHORE_PUMP(
        null,
        "offshore-pump",
        setOf(Category.OFFSHORE_PUMPING),
        FactorySpec(speed = 1200.0),
    ),
    // speed is the number of trees a tower tends; one tree yields 50 fruit per 5 minute growth
    AGRICULTURAL_TOWER(
        null,
        "agricultural-tower",
        setOf(Category.HARVESTING),
        FactorySpec(speed = 48.0, spaceAgeOnly = true),
    ),
    SCIENCE_LAB(null, "lab", setOf(Category.SCIENCE_LAB)),
    // spoilage only exists in Space Age
    SPOILING(null, "spoilage", setOf(Category.SPOILING), FactorySpec(spaceAgeOnly = true)),
    NO_FACTORY(null, "infinity-chest", setOf(Category.IMPORT));

    val speed: Double
        get() = spec.speed

    val productivity: Double
        get() = spec.productivity

    val preferred: Boolean
        get() = spec.preferred

    val spaceAgeOnly: Boolean
        get() = spec.spaceAgeOnly

    val outputsDirectly: Boolean
        get() = spec.outputsDirectly

    val stacksOnBelt: Boolean
        get() = spec.stacksOnBelt

    val fuel: FactoryFuel?
        get() = spec.fuel

    val needsPower: Boolean
        get() = spec.needsPower

    val energyUsage: Double
        get() = spec.energyUsage

    val size: Dimension
        get() = spec.size

    val placedDirection: Direction
        get() = spec.placedDirection

    companion object {
        internal val factoriesByCode =
            Factory.entries.filter { it.code != null }.associateBy { it.code }
    }
}

/**
 * The machines that can be selected for a given mod set. Without Space Age the DLC-only machines
 * are hidden. The rocket silo is available in both games: the base game's dump gives it the
 * space-science launch, Space Age's dump the rocket-part recipe.
 */
class FactoryConfig(val spaceAge: Boolean = true) {

    val available = Factory.entries.filter { !it.spaceAgeOnly || spaceAge }.toSet()

    private val smelters = available.filter { it.categories == smelterCategories }.toSet()
    private val assemblers = available.filter { it.categories.contains(Category.CRAFTING) }.toSet()
    private val miners = available.filter { it in minerFactories }.toSet()

    val alwaysEnabled = alwaysEnabledFactories intersect available

    private val tech = available - smelters - assemblers - miners - alwaysEnabled

    /** Mutually exclusive choices; rendered as icon options, exactly one stays selected. */
    val groups: List<List<Factory>> =
        listOf(assemblers, smelters, miners).filter { it.isNotEmpty() }.map { it.sorted() }

    private val groupDefaults =
        setOf(
            Factory.ASSEMBLING_MACHINE_3,
            Factory.ELECTRIC_FURNACE,
            if (spaceAge) Factory.BIG_MINING_DRILL else Factory.ELECTRIC_MINING_DRILL,
        ) intersect available

    val defaults = groupDefaults + alwaysEnabled + tech

    /** Independently toggled machines; rendered as icon options. */
    val singles =
        (available - alwaysEnabled).filter { factory -> groups.none { factory in it } }.sorted()

    fun add(current: Set<Factory>, factory: Factory) = remove(current, factory) + factory

    fun remove(current: Set<Factory>, factory: Factory) =
        when (factory) {
            in smelters -> current - smelters
            in assemblers -> current - assemblers
            in miners -> current - miners
            else -> current - factory
        } + alwaysEnabled

    /**
     * Decodes the `selection` URL parameter. An absent or empty parameter means the full default
     * set, including the machines toggled on by default (biochamber, foundry, ...). A present
     * parameter omits the default of every group and turns off every independently toggled machine
     * whose code is missing.
     */
    fun fromUrl(selection: String?): Set<Factory> {
        if (selection.isNullOrEmpty()) return defaults
        val decoded =
            selection.mapNotNull { Factory.factoriesByCode[it] }.filter { it in available }
        var result = decoded.fold(alwaysEnabled, ::add)
        for (group in groups) {
            if (group.none { it in result }) {
                result = add(result, group.first { it in defaults })
            }
        }
        return result
    }

    /**
     * Encodes the machines for the `selection` URL parameter. The default of every group (and every
     * machine without a code) is left out; [fromUrl] restores it.
     */
    fun toUrlParam(factories: Set<Factory>) =
        (factories - groupDefaults).mapNotNull { it.code }.sorted().joinToString("")

    companion object {
        private val minerFactories =
            setOf(
                Factory.BURNER_MINING_DRILL,
                Factory.ELECTRIC_MINING_DRILL,
                Factory.BIG_MINING_DRILL,
            )
        private val alwaysEnabledFactories =
            setOf(
                Factory.NO_FACTORY,
                Factory.PUMPJACK,
                Factory.OFFSHORE_PUMP,
                Factory.SPOILING,
                Factory.OIL_REFINERY,
                Factory.CHEMICAL_PLANT,
                Factory.CRUSHER,
                Factory.ASTEROID_COLLECTOR,
                Factory.CENTRIFUGE,
                Factory.CAPTIVE_BITER_SPAWNER,
                Factory.AGRICULTURAL_TOWER,
                Factory.ROCKET_SILO,
                Factory.SCIENCE_LAB,
            )
    }
}
