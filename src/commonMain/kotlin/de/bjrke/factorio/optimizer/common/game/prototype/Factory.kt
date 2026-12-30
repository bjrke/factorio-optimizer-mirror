package de.bjrke.factorio.optimizer.common.game.prototype

import de.bjrke.factorio.optimizer.common.core.model.Dimension
import de.bjrke.factorio.optimizer.common.core.model.Direction

// AM1's only real limitation is fluids, expressed by omitting `crafting-with-fluid`. Assembling
// machines accept an unlimited number of ingredients, so no ingredient cap is modelled.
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
 * productivity bonus (eligible output is multiplied by `1 + productivity` without consuming more
 * ingredients; [Recipe.ignoredByProductivity] exempts part of a result). [preferred] marks the
 * Space Age speciality machines that should be used whenever they can run a recipe, even without a
 * bonus (the cryogenic plant). These values are curated fallbacks; the optimizer prefers the stats
 * derived from the prototype dump (see [MachineStats]).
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
     * furnaces and the boiler burn the surface's fuel; the biochamber consumes nutrients, which are
     * not a burning fuel. The burner mining drill also burns fuel, but it is an early-game machine
     * that feeds a furnace directly and is never laid out (a mining drill source is imported), so
     * its fuel stays out of the plan.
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
    /**
     * Whether a side fluid port can be fed through a touching machine of the same kind, so a row
     * only needs one external feed on its west end. The boiler's and heat exchanger's water boxes
     * pass water through their west/east ports. Such a machine is kept out of direct-feed bands:
     * its row must start at the row's west edge, where the first machine's side port is free.
     */
    val chainedFluid: Boolean = false,
    /**
     * Whether the blueprint entity carries a `recipe` setting. A boiler or heat exchanger converts
     * water by itself and has no recipe prototype; the spoiling pseudo machine becomes a chest.
     */
    val writesRecipe: Boolean = true,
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
    // the steam machines are a surface-aware mutually exclusive choice in FactoryConfig; the boiler
    // is the default where both fit, the heat exchanger where combustion is banned (space)
    BOILER(
        null,
        "boiler",
        setOf(Category.BOILING),
        FactorySpec(
            fuel = FactoryFuel.BURNING,
            needsPower = false,
            energyUsage = 1_800_000.0,
            size = Dimension(3, 2),
            placedDirection = Direction.SOUTH,
            chainedFluid = true,
            writesRecipe = false,
        ),
    ),
    HEAT_EXCHANGER(
        'h',
        "heat-exchanger",
        setOf(Category.HEATING),
        FactorySpec(
            needsPower = false,
            energyUsage = 10_000_000.0,
            size = Dimension(3, 2),
            placedDirection = Direction.SOUTH,
            chainedFluid = true,
            writesRecipe = false,
        ),
    ),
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
    // spoilage only exists in Space Age; the blueprint places a one-tile chest, not this pseudo
    // machine
    SPOILING(
        null,
        "spoilage",
        setOf(Category.SPOILING),
        FactorySpec(
            spaceAgeOnly = true,
            needsPower = false,
            size = Dimension(1, 1),
            writesRecipe = false,
        ),
    ),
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

    val chainedFluid: Boolean
        get() = spec.chainedFluid

    val writesRecipe: Boolean
        get() = spec.writesRecipe

    companion object {
        internal val factoriesByCode =
            Factory.entries.filter { it.code != null }.associateBy { it.code }
    }
}

/**
 * Whether the machine has a burner energy source. The burner mining drill burns fuel too, but its
 * fuel is deliberately not part of a plan, so [FactorySpec.fuel] alone does not identify it.
 */
private fun Factory.burnsFuel() = fuel == FactoryFuel.BURNING || this == Factory.BURNER_MINING_DRILL

/**
 * The machines that can be selected for a given mod set and surface. Without Space Age the DLC-only
 * machines are hidden. The rocket silo is available in both games: the base game's dump gives it
 * the space-science launch, Space Age's dump the rocket-part recipe.
 *
 * The boiler and the heat exchanger are a mutually exclusive steam-machine group. The surface
 * decides which of them can be picked: a burner cannot be placed on a space platform, while a heat
 * exchanger is not combustion. Vulcanus has no water and makes its steam from acid, so it offers
 * neither. The boiler is the default where both fit, the heat exchanger where only it fits.
 */
class FactoryConfig(val spaceAge: Boolean = true, val surface: Surface = Surface.NAUVIS) {

    val available =
        Factory.entries
            .filter {
                (!it.spaceAgeOnly || spaceAge) &&
                    // a space platform has no atmosphere, so every burner device is unavailable
                    (surface != Surface.SPACE || !it.burnsFuel()) &&
                    (it !in steamFactories || it in steamMachinesFor(surface))
            }
            .toSet()

    private val smelters = available.filter { it.categories == smelterCategories }.toSet()
    private val assemblers = available.filter { it.categories.contains(Category.CRAFTING) }.toSet()
    private val miners = available.filter { it in minerFactories }.toSet()
    private val steam = available.filter { it in steamFactories }.toSet()

    val alwaysEnabled = alwaysEnabledFactories intersect available

    private val tech = available - smelters - assemblers - miners - steam - alwaysEnabled

    /** Mutually exclusive choices; rendered as icon options, exactly one stays selected. */
    val groups: List<List<Factory>> =
        listOf(assemblers, smelters, miners, steam).filter { it.isNotEmpty() }.map { it.sorted() }

    private val groupDefaults =
        (setOf(
            Factory.ASSEMBLING_MACHINE_3,
            Factory.ELECTRIC_FURNACE,
            if (spaceAge) Factory.BIG_MINING_DRILL else Factory.ELECTRIC_MINING_DRILL,
        ) intersect available) + listOfNotNull(steamDefault(surface)?.takeIf { it in available })

    val defaults = groupDefaults + alwaysEnabled + tech

    /** Independently toggled machines; rendered as icon options. */
    val singles =
        (available - alwaysEnabled).filter { factory -> groups.none { factory in it } }.sorted()

    fun add(current: Set<Factory>, factory: Factory) = remove(current, factory) + factory

    fun remove(current: Set<Factory>, factory: Factory) =
        (canonicalGroupOf(factory)?.let { current - it } ?: (current - factory)) + alwaysEnabled

    /**
     * Applies a click on [factory] to a stored selection, toggling singles and replacing groups.
     */
    fun toggle(current: Set<Factory>, factory: Factory) =
        if (factory in singles && factory in current) remove(current, factory)
        else add(current, factory)

    /** Adds the independently toggled machines that are on by default for this config. */
    fun addDefaultSingles(current: Set<Factory>) = current + singles.filter { it in defaults }

    /**
     * The machines this config can actually run, resolved from a stored selection: an unavailable
     * group choice falls back to this config's group default (big mining drill to electric, boiler
     * to heat exchanger in space), and unavailable independent machines are left out. Hidden stored
     * choices stay in the selection for when they become available again.
     */
    fun resolveStored(factories: Set<Factory>): Set<Factory> {
        val resolvedGroups = groups.map { group ->
            group.sorted().firstOrNull { it in factories } ?: group.first { it in defaults }
        }
        val resolved =
            factories.filter { canonicalGroupOf(it) == null && it in available } +
                resolvedGroups +
                alwaysEnabled
        return resolved.toSet()
    }

    /**
     * Decodes the `selection` URL parameter without filtering by this config. An absent parameter
     * means the Space Age default set and an empty or code-less one the base-game group defaults; a
     * present parameter restores the Space Age singles whose codes appear.
     */
    fun fromUrl(selection: String?) = resolveStored(decodeStored(selection, spaceAge))

    companion object {
        private val steamFactories = setOf(Factory.BOILER, Factory.HEAT_EXCHANGER)
        private val minerFactories =
            setOf(
                Factory.BURNER_MINING_DRILL,
                Factory.ELECTRIC_MINING_DRILL,
                Factory.BIG_MINING_DRILL,
            )
        private val smelterGroup =
            Factory.entries.filter { it.categories == smelterCategories }.toSet()
        private val assemblerGroup =
            Factory.entries.filter { it.categories.contains(Category.CRAFTING) }.toSet()
        private val canonicalGroups =
            setOf(smelterGroup, assemblerGroup, minerFactories, steamFactories)
        private val canonicalGroupDefaults =
            setOf(
                Factory.ASSEMBLING_MACHINE_3,
                Factory.ELECTRIC_FURNACE,
                Factory.BIG_MINING_DRILL,
                Factory.BOILER,
            )

        private fun canonicalGroupOf(factory: Factory) = canonicalGroups.firstOrNull {
            factory in it
        }

        /** The stored selection a default URL represents for [spaceAge]. */
        fun storedDefaults(spaceAge: Boolean) =
            canonicalGroupDefaults +
                if (spaceAge) FactoryConfig(true, Surface.NAUVIS).singles else emptySet()

        /**
         * Decodes a stored selection from a `selection` parameter. Absent or empty parameters carry
         * the defaults, otherwise group choices start at the canonical Space Age defaults and
         * independently toggled machines are present only through their codes.
         */
        fun decodeStored(selection: String?, spaceAge: Boolean): Set<Factory> {
            if (selection.isNullOrEmpty()) return storedDefaults(spaceAge)
            return selection
                .mapNotNull { Factory.factoriesByCode[it] }
                .fold(canonicalGroupDefaults) { current, factory ->
                    val group = canonicalGroupOf(factory)
                    if (group == null) current + factory else (current - group) + factory
                }
        }

        /** Encodes a stored selection; codes are emitted regardless of the current config. */
        fun encodeStored(factories: Set<Factory>) =
            (factories - canonicalGroupDefaults).mapNotNull { it.code }.sorted().joinToString("")

        /**
         * The steam machines [surface] can place: no burner in space, no steam machines on
         * Vulcanus.
         */
        private fun steamMachinesFor(surface: Surface) =
            when (surface) {
                Surface.VULCANUS -> emptySet()
                Surface.SPACE -> setOf(Factory.HEAT_EXCHANGER)
                else -> steamFactories
            }

        /** The default of the steam group on [surface]. */
        private fun steamDefault(surface: Surface) =
            when (surface) {
                Surface.VULCANUS -> null
                Surface.SPACE -> Factory.HEAT_EXCHANGER
                else -> Factory.BOILER
            }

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
