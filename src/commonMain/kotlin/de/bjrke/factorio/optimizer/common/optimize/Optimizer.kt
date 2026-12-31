package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.DEFAULT_INTERMEDIATE_LIMIT
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.FactoryConfig
import de.bjrke.factorio.optimizer.common.game.prototype.MAX_INTERMEDIATE_LIMIT
import de.bjrke.factorio.optimizer.common.game.prototype.MIN_INTERMEDIATE_LIMIT
import de.bjrke.factorio.optimizer.common.game.prototype.ParsedRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.factorio.optimizer.common.game.prototype.Subgroup
import de.bjrke.factorio.optimizer.common.game.prototype.extractsFromMap
import de.bjrke.factorio.optimizer.common.game.prototype.isUnbarrel
import de.bjrke.factorio.optimizer.common.game.prototype.unplannedRecipes
import de.bjrke.factorio.optimizer.common.model.FactoryProduction
import de.bjrke.factorio.optimizer.common.model.FullProductionMap
import de.bjrke.factorio.optimizer.common.model.IndexedRecipe
import de.bjrke.factorio.optimizer.common.model.OptimizationResult
import de.bjrke.factorio.optimizer.common.model.RecipeIndex

private const val EPSILON = 1e-7
private const val SLACK = 1e-6

/** Bounds the target result cache; each entry is a full production network. */
private const val TARGET_CACHE_SIZE = 64

/**
 * A flow below this is a numerical sliver, not a production: the result view renders it as `0.0`
 * and its amount field cannot be edited. The lexicographic solve's second stage may leave such a
 * sliver because imports are free there up to [SLACK], so both a recipe and an import are hidden
 * below it. The target's best producer is exempt.
 */
private const val DISPLAY_EPSILON = 1e-4

/**
 * Works out how many machines of each recipe are needed to produce one unit per second of a target.
 *
 * Instead of picking a single "cheapest" recipe per material, the production network is modelled as
 * a linear program: every recipe is a variable, every material a balance constraint (`production +
 * imports >= consumption + demand`) and the objective minimizes, in order, (1) imported materials,
 * (2) total machines. This lets several recipes serve the same material in parallel and credits the
 * byproducts of multi-output recipes, which is how e.g. Fulgora actually works: scrap recycling
 * yields gears, batteries and processing units, and all of them are recycled into the demanded
 * intermediates.
 *
 * [maxIntermediates] bounds how many produced materials besides the target the plan may build. The
 * least-used materials are kept, so a hub such as a plate becomes an import first. The target never
 * counts; an allowed recipe that produces it is kept, even in a cycle, or the LP would import the
 * target and the whole plan. Map-extraction supplies and fluids from unbarrel recipes do not count
 * either. The limit is a size heuristic, not a hard guarantee: a multi-output recipe can still
 * produce a material the limit would otherwise import.
 *
 * [excludedMaterials] are imported instead of built: every recipe that produces one is dropped
 * before the LP, so the plan neither calculates nor lays out its production. The target is never
 * excluded, a recipe that also produces the target keeps running, so an excluded material can still
 * appear as its byproduct, and a material a map-extraction recipe supplies is never excluded: it is
 * always taken from the map.
 */
class Optimizer(
    private val parsedRecipe: ParsedRecipe,
    factories: Set<Factory> = FactoryConfig(surface = parsedRecipe.surface).defaults,
    maxIntermediates: Int = DEFAULT_INTERMEDIATE_LIMIT,
    excludedMaterials: Set<Material> = emptySet(),
) {
    /**
     * The most recently used target results, oldest first. The cache belongs to this configured
     * Optimizer, so it is per recipe set, machine selection, intermediate limit and exclusions.
     */
    private val cache = LinkedHashMap<Material, OptimizationResult>()
    private val machine = MachineCatalog(parsedRecipe, factories)

    /**
     * The requested exclusions minus the materials an exclusion cannot replace: extracting a
     * material is free and a barrel is the only way a fluid the surface cannot make arrives, so
     * excluding either would only import something the plan already has.
     */
    private val excludedMaterials = excludedMaterials - parsedRecipe.nonExcludableMaterials

    /**
     * How many produced materials besides the target the plan may build. The least-used materials
     * are kept, so a hub such as a plate becomes an import first. The target never counts; an
     * allowed recipe that produces it is kept. Map-extraction supplies do not count either.
     */
    private val maxIntermediates =
        maxIntermediates.coerceIn(MIN_INTERMEDIATE_LIMIT, MAX_INTERMEDIATE_LIMIT)

    /**
     * One solid-fuel recipe per surface: light oil elsewhere, heavy oil on Fulgora and ammonia on
     * Aquilo. Planning the alternatives lets the LP split solid fuel across producers, which leaves
     * the blueprint with more than one belt source for the same material. The cycle recipes are
     * excluded here too, so they are never selected, not even for their own target.
     */
    private val unplannedRecipes = unplannedRecipes(parsedRecipe.surface)

    /** Recipes that run on this surface with one of the selected machines, fuelled where needed. */
    private val enabledRecipes: List<Recipe> =
        parsedRecipe.recipes
            .filter { it.name !in unplannedRecipes && machine.findFactory(it) != null }
            .map(machine::fuelled)

    /**
     * Materials a recycling recipe yields. Crafting them would model production that does not
     * happen: on Fulgora they are recovered by recycling, so a forward recipe for e.g. iron-plate
     * or copper-cable is not allowed. Empty on surfaces without a recycler.
     */
    private val recyclingSupplied: Set<Material> =
        enabledRecipes
            .filter { Category.RECYCLING in it.categories }
            .flatMapTo(mutableSetOf()) { it.result.keys }

    private val allowedRecipes: List<Recipe> = enabledRecipes.filter { recipe ->
        Category.RECYCLING in recipe.categories ||
            recipe.result.keys.none { it in recyclingSupplied }
    }

    /**
     * Drops the recipes of the most-used produced materials until at most [maxIntermediates]
     * remain. The target is always kept. A material used by many recipes is a hub (plates) and
     * becomes an import first; the least-used materials near the target are built. A material a
     * map-extraction recipe supplies does not count and its extraction recipe is never dropped: it
     * enters from outside the blueprint, so a low limit must not turn an ore into an import.
     *
     * An unbarrel recipe is kept for the same reason: its fluid cannot be shipped, so dropping it
     * would turn the fluid into an import the player cannot deliver. Its fluid therefore does not
     * count toward the limit either.
     *
     * A spoiling recipe and the source it rots are kept and do not count either: spoiling is a
     * natural process, and dropping its source would turn spoilage into an imported mash or jelly
     * even though the spoiling row can build it locally.
     */
    private fun limitProducedMaterials(
        target: Material,
        materials: Set<Material>,
        recipes: List<Recipe>,
    ): List<Recipe> {
        val producedByRecipe = mutableSetOf<Material>()
        val supplied = buildSet {
            for (recipe in recipes) {
                producedByRecipe += recipe.result.keys
                if (
                    recipe.extractsFromMap ||
                        recipe.isUnbarrel ||
                        Category.SPOILING in recipe.categories
                ) {
                    addAll(recipe.result.keys)
                }
                if (Category.SPOILING in recipe.categories) addAll(recipe.ingredients.keys)
            }
        }
        val produced =
            materials.filterTo(mutableSetOf()) { material ->
                material != target && material !in supplied && material in producedByRecipe
            }
        if (produced.size <= maxIntermediates) return recipes
        val kept =
            parsedRecipe.usage.order
                .asSequence()
                .filter { it in produced }
                .take(maxIntermediates)
                .toSet()
        return recipes.filter { recipe ->
            recipe.extractsFromMap ||
                recipe.isUnbarrel ||
                recipe.result.keys.any { it == target || it in kept || it in supplied }
        }
    }

    /**
     * Computes the machine counts for [target]. The material balance is a linear program solved in
     * two lexicographic stages so the result is the true optimum and not just any vertex: first
     * minimize imports, then total machines (which also removes the zero-cost cycling recipes the
     * simplex would otherwise leave in the basis).
     *
     * A fluid the surface cannot make has to arrive in barrels: the plan first solves without the
     * unbarrel recipes, and every imported barrellable fluid it finds enables its unbarrel recipe
     * for the next solve. Only a fluid the plan actually imports is unbarrelled, so a plan that
     * satisfies its demand locally keeps its recipes. Keeping the first solve unbarrel-free and the
     * enabling lazy is the guardrail: enabling the unbarrels up front would let an imported barrel
     * chain beat a local chain. The loop ends because each pass adds a recipe and there are
     * finitely many.
     */
    private fun compute(target: Material): OptimizationResult {
        // an excluded material is imported: drop its producers, but keep a recipe that produces the
        // target even when it also produces the excluded material, so the target is always built
        val excluded = excludedMaterials - target
        val allowed =
            if (excluded.isEmpty()) allowedRecipes
            else
                allowedRecipes.filter { recipe ->
                    target in recipe.result.keys || recipe.result.keys.none { it in excluded }
                }
        val unbarrels = allowed.filter { it.isUnbarrel }
        val enabledUnbarrels = mutableSetOf<Recipe>()
        var result = plan(target, allowed - unbarrels)
        while (true) {
            val next =
                result.factories.values
                    .filter { Category.IMPORT in it.recipe.categories && it.material.isFluid }
                    .mapNotNull { production ->
                        unbarrels.firstOrNull { production.material in it.result.keys }
                    }
                    .filter { it !in enabledUnbarrels }
            if (next.isEmpty()) return result
            enabledUnbarrels += next
            result =
                plan(
                    target,
                    allowed.filter { !it.isUnbarrel || it in enabledUnbarrels },
                )
        }
    }

    /** The optimal plan for [target] over exactly [allowed] recipes. */
    private fun plan(target: Material, allowed: List<Recipe>): OptimizationResult {
        val allowedGraph = RecipeGraph(allowed)
        val reachable = allowedGraph.reachableFrom(target)
        val recipes = allowedGraph.recipesProducing(reachable)
        val limitedRecipes = limitProducedMaterials(target, reachable, recipes)
        val limitedGraph = RecipeGraph(limitedRecipes)
        val reachableMaterials = limitedGraph.reachableFrom(target)
        val materials = reachableMaterials.toList()
        val finalRecipes = limitedGraph.recipesProducing(reachableMaterials)

        // An import is only allowed for materials no recipe produces (and for recipe cycles that
        // have no base input): a producible material must be built, because importing a finished
        // composite is always "cheaper" in raw units and would otherwise import the whole target.
        val importMaterials = RecipeGraph(finalRecipes).importableMaterials(target, materials)
        val solution = solve(target, materials, finalRecipes, importMaterials)

        val factories =
            factoryProductions(
                finalRecipes,
                importMaterials,
                solution,
                reachableMaterials,
                target,
            )

        // the target's best producer is emitted even below the epsilon, so a miss here is a solver
        // bug
        val targetProduction =
            factories.values.filter { it.material == target }.maxByOrNull { it.amount }
                ?: error("the solver emitted no production for ${target.name}")

        return OptimizationResult(
            targetProduction = targetProduction,
            factories = factories,
        )
    }

    /**
     * Solves the material balance as a linear program minimizing, in order, imported materials and
     * total machines. If neither the raw solve nor its unit-normalized retry finds an optimum, the
     * error reports both solver statuses so a modeling failure stays distinct from a numerical one.
     *
     * Each objective is a separate program: the next stage constrains the previous one to its
     * optimum (plus [SLACK]) and minimizes the next. This lexicographic optimum removes the
     * zero-cost cycling recipes the simplex would otherwise leave in the basis, and is numerically
     * more robust than weighting the objectives together.
     */
    private fun solve(
        target: Material,
        materials: List<Material>,
        recipes: List<Recipe>,
        importMaterials: List<Material>,
    ): DoubleArray {
        val recipeVariables = recipes.size
        val variables = recipeVariables + importMaterials.size

        val demandRows =
            Array(materials.size) { row ->
                val material = materials[row]
                DoubleArray(variables) { column ->
                    if (column < recipeVariables) {
                        val recipe = recipes[column]
                        val production =
                            recipe.result[material]?.let {
                                machine.outputPerSecond(material, recipe)
                            } ?: 0.0
                        val consumption =
                            recipe.ingredients[material]?.let {
                                machine.inputPerSecond(it, recipe)
                            } ?: 0.0
                        consumption - production
                    } else if (importMaterials[column - recipeVariables] == material) {
                        -1.0
                    } else {
                        0.0
                    }
                }
            }
        val demandBounds =
            DoubleArray(materials.size) { if (materials[it] == target) -1.0 else 0.0 }

        val importRow = DoubleArray(variables) { if (it >= recipeVariables) 1.0 else 0.0 }
        val machineRow = DoubleArray(variables) { if (it < recipeVariables) 1.0 else 0.0 }

        fun stage(
            extraRows: List<DoubleArray>,
            extraBounds: List<Double>,
            cost: DoubleArray,
            normalizeRows: Boolean,
        ): LinearProgramResult =
            LinearProgram(
                    (demandRows.toList() + extraRows).toTypedArray<DoubleArray>(),
                    (demandBounds.toList() + extraBounds).toDoubleArray(),
                    cost,
                    normalizeRows,
                )
                .minimize()

        fun twoStage(normalizeRows: Boolean): LinearProgramResult {
            val imports = stage(emptyList(), emptyList(), importRow, normalizeRows)
            if (imports !is LinearProgramResult.Optimal) return imports
            return stage(
                listOf(importRow),
                listOf(imports.value + SLACK),
                machineRow,
                normalizeRows,
            )
        }

        // a badly scaled matrix can make the simplex report a bounded, feasible program as
        // unbounded; the rows' scale spread (uranium processing next to a boiler's 2000 steam) is
        // inherent, so retry the unit-normalized copy. The raw solve runs first to keep the vertex
        // choice of every plan that already works.
        return optimalSolution(target, twoStage(normalizeRows = false)) {
            twoStage(normalizeRows = true)
        }
    }

    /**
     * Builds the per-production machine counts from the LP solution: one entry per running recipe,
     * then one per displayed import.
     *
     * The slot is the entry's position in the emitted list, not the recipe's LP column, so it stays
     * dense for the [FullProductionMap] this returns: recipes come in [finalRecipes] order, then
     * the imports. There is no shared indexer: the slot order is the production order the map
     * becomes an array in, and indexing by first use cannot supply it. The target's best producer
     * is reported even below [DISPLAY_EPSILON], so planning always sees what makes the target;
     * other recipes that merely also yield it stay suppressed.
     */
    private fun factoryProductions(
        finalRecipes: List<Recipe>,
        importMaterials: List<Material>,
        solution: DoubleArray,
        materials: Set<Material>,
        target: Material,
    ) = buildList {
        val consumption = consumptionOf(finalRecipes, solution)
        val recipeVariables = finalRecipes.size
        val depth = DepthIndex(effectiveProducersOf(finalRecipes, solution))
        val targetRecipe =
            finalRecipes
                .withIndex()
                .filter { (_, recipe) -> target in recipe.result.keys }
                .maxByOrNull { (index, _) -> solution[index] }
                ?.value

        fun add(material: Material, recipe: Recipe, factory: Factory, amount: Double) {
            add(
                FactoryProduction(
                    material = material,
                    recipe = IndexedRecipe.of(RecipeIndex(size), recipe),
                    factory = factory,
                    amount = amount,
                    level = depth.of(material),
                    speed = machine.speedOfFactory(factory),
                    productivity = machine.productivityOfFactory(factory),
                ),
            )
        }

        finalRecipes.forEachIndexed { index, recipe ->
            val amount = solution[index]
            if (amount <= DISPLAY_EPSILON && recipe != targetRecipe) return@forEachIndexed
            val material = representativeOf(recipe, materials, target, consumption)
            add(material, recipe, machine.findFactory(recipe) ?: Factory.NO_FACTORY, amount)
        }
        importMaterials.forEachIndexed { index, material ->
            val imported = solution[recipeVariables + index]
            // the import optimization allows a small slack; only show a meaningful import
            if (imported <= DISPLAY_EPSILON && material != target) return@forEachIndexed
            add(material, freeSource(material), Factory.NO_FACTORY, imported)
        }
    }
        .toTypedArray()
        .let { FullProductionMap(it) }

    /** Total consumption per material in the LP solution, used to label multi-output recipes. */
    private fun consumptionOf(recipes: List<Recipe>, solution: DoubleArray) = buildMap {
        recipes.forEachIndexed { index, recipe ->
            val amount = solution[index]
            if (amount <= EPSILON) return@forEachIndexed
            recipe.ingredients.forEach { (material, quantity) ->
                this[material] =
                    (this[material] ?: 0.0) + machine.inputPerSecond(quantity, recipe) * amount
            }
        }
    }

    /** The producer that actually runs for each material, used for the display depth. */
    private fun effectiveProducersOf(
        recipes: List<Recipe>,
        solution: DoubleArray,
    ): Map<Material, Recipe> = buildMap {
        recipes.forEachIndexed { index, recipe ->
            if (solution[index] <= EPSILON) return@forEachIndexed
            recipe.result.keys.forEach { result -> if (result !in this) this[result] = recipe }
        }
    }

    /**
     * The material a multi-output recipe is labelled with: the target, else its most-consumed
     * output.
     */
    private fun representativeOf(
        recipe: Recipe,
        materials: Set<Material>,
        target: Material,
        consumption: Map<Material, Double>,
    ) =
        recipe.result.keys
            .filter { it in materials }
            .let { outputs ->
                if (target in outputs) target
                else
                    outputs.maxWithOrNull(compareBy({ consumption[it] ?: 0.0 }, { it.name }))
                        ?: recipe.result.keys.first()
            }

    operator fun get(target: Material): OptimizationResult {
        cache.remove(target)?.let { hit ->
            cache[target] = hit
            return hit
        }
        return compute(target).also { result ->
            if (cache.size == TARGET_CACHE_SIZE) cache.remove(cache.keys.first())
            cache[target] = result
        }
    }
}

/**
 * Keeps the raw optimum without a retry; otherwise tries the lazy normalized solve and reports both
 * statuses if neither attempt is optimal.
 */
private fun optimalSolution(
    target: Material,
    raw: LinearProgramResult,
    normalized: () -> LinearProgramResult,
): DoubleArray {
    if (raw is LinearProgramResult.Optimal) return raw.solution
    val retry = normalized()
    if (retry is LinearProgramResult.Optimal) return retry.solution
    val status = if (raw == retry) "$raw" else "raw: $raw, normalized: $retry"
    error("no feasible production plan for ${target.name}: $status")
}

/**
 * A pseudo recipe representing an imported material (the old "chest" source). Its [Category.IMPORT]
 * category keeps it out of the blueprint's buildable rows, so the blueprint imports the material
 * instead of trying to place a machine for it.
 */
private fun freeSource(material: Material) =
    Recipe(
        name = material.name,
        ingredients = emptyMap(),
        result = mapOf(material to 1.0),
        time = 1.0,
        subgroup = Subgroup(),
        categories = setOf(Category.IMPORT),
    )

/** Memoized display depth in the byproduct-aware production graph, safe on cycles. */
private class DepthIndex(private val producer: Map<Material, Recipe>) {
    private val depths = mutableMapOf<Material, Int>()
    private val path = mutableSetOf<Material>()

    fun of(material: Material): Int = depths[material] ?: enter(material)

    private fun enter(material: Material): Int {
        if (!path.add(material)) return 0
        val value =
            producer[material]?.let { recipe ->
                1 + (recipe.ingredients.keys.maxOfOrNull(::of) ?: 0)
            } ?: 1
        path.remove(material)
        depths[material] = value
        return value
    }
}
