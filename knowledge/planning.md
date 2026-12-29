# Planning

How the optimizer selects recipes and how a plan becomes direct-feed bands. Load
this file when you change `Optimizer`, `BlueprintSelection`, `DirectFeed` or the
band search; the layout that consumes the plan is in `layout.md`.

## Recipe identity after the optimizer

`Optimizer` is the last stage that creates recipes; its result mints a result-local dense
`RecipeIndex` per production (`IndexedRecipe`), and post-optimizer lookups read that slot
through `FullProductionMap`/`SparseProductionMap` instead of hashing `Recipe`.
`FactoryProduction` keeps structural equality, so a belted copy with another `amount`
shares the recipe identity but stays a distinct production in its own row. Never compare
recipes from two optimizer results. Guardrail: `decisions.md` 2026-11-24; the cache maps
and `groupNeeds` keying are in `IndexedRecipe`/`OptimizationResult` KDoc.

## Productivity exemptions

`Recipe.ignoredByProductivity` holds the per-result amount excluded from a productivity bonus, in
the same expected-per-craft units as `result`. `productivityAdjustedResult` is the one adjustment
used by both the LP (`MachineCatalog.outputRate`) and post-optimizer rates
(`FactoryProduction.outputPerMachine`); an exempt portion is still produced, while only the rest
receives the bonus. Row and inserter rates sum these adjusted rates per material rather than
applying one bonus to a raw multi-material total.

## Imports and extraction

A material a map-extraction recipe supplies is never imported: extraction recipes enter a
blueprint from outside like imports (`buildable` skips them), so the plan keeps the
drill/pump row instead of an infinity chest. The exclusion and intermediate-limit rules are
in `decisions.md` (2026-11-12, 2026-11-06).

Harvesting recipes can consume inputs: Gleba's agricultural tower spends one `yumako-seed` or
`jellynut-seed` per 50-fruit cycle, and the fruit processing recipe returns seeds at 2%, so the
loop balances without productivity and produces a surplus in a biochamber. Those two seed cycles
are intentional; other plan cycles still fail the optimizer's cycle guard (see
`OptimizerBiochamberFuelTest`).

The result view and CLI name a true interplanetary import after the entity that delivers
it — the cargo landing pad or space platform hub. An import the surface could produce keeps
`Factory.NO_FACTORY`'s infinity-chest placeholder: it stands for a producer the machine
selection, intermediate limit or filter removed. `ParsedRecipe.produces` is the test (the
surface's own recipes, extraction included; a pseudo material matches by
`Material.prototypeName`) and `FactoryProduction.sourceIdentifier` maps it to the label.
The blueprint marker stays the selected `BeltEnd`.

A fluid cannot cross surfaces, so the parser keeps `<fluid>-barrel` / `empty-<fluid>-barrel`
only for fluids the surface cannot make (`Recipe.isUnbarrel`; filling a barrel stays
dropped), and `Optimizer.compute` solves without them first, then enables the unbarrel of
each fluid the plan imported and re-solves until none is left. The solid barrel is the
import and the plan builds the unbarrel, returning the empty barrel as a byproduct.
`ParsedRecipe.produces` leaves unbarrels out, so the fluid keeps reading as "not local", the
intermediate limit never drops one or counts its fluid, and the fluid is non-excludable.
Guardrail: `decisions.md` 2026-12-06.

## Direct feed and bands

`blueprint/planning/band/DirectFeed.kt` (pure, commonMain) decides which recipes a plan builds as
a **direct-feed band**: a solid material whose producer and consumer share one interleaved row is
inserted machine to machine. `BlueprintPlan.rows` (`PlannedRow`/`PlannedLink`) is the single source
of truth: a band is a `PlannedRow` with non-empty `links`, each `machines` entry one
`FactoryProduction` per machine; a plain row repeats its one production and has no links.
`buildable` admits any number of solid results: each gets its own output belt, row packing enforces
`MAX_ROW_BELTS`, an unconsumed result is an output sink. A direct machine-to-machine inserter needs
no filter; an output belt takes one (layout side).

The search is a graph walk from the target. `DirectFeedModel.FeedNode` is one production (lazy
`ingredients`/`consumers`), `FeedLink` the edge `(producer, consumer, material)`, so a shared
production or product edge exists once; `FeedNode.traverse()` visits with a visited set.
`DirectFeedContext` owns the target, included productions, scale, logistics, per-material producer
index (`stone` excluded), lazy `nodeOf`, `consumerScope` and `BandPolicy`; `FeedLink.kt` holds
`candidateScore` and the ranking/canonical comparators. `FeedCandidates.kt` grows each group from
the best remaining seed, retries links, tries one bounded swap and merges groups that meet; a
production belongs to exactly one band. `BandSearch.kt` arranges a group into the shortest window
meeting plan rates (`groupNeeds` propagates needs upstream; `FeedWindow` distributes link demand
over built consumer machines with per-position/material capacity buckets; `arrange` keeps the best
plan and bounds `window`). The cycle/DFS and dense-array details are in the KDoc and tests.

A band is bounded by `GROUP_MAX_MACHINES = 10` (9 with more than one link, so the row stays
powerable) and `MAX_BAND_RECIPES = 8`; a finished group must fit `MAX_ROW_BELTS = 4`
(`bandBeltFits` over `beltRowBudget`). `bandBeltMayFit`/`bandBeltRows` are the capacity-blind
pre-filter and ranking; `bandBeltFits(plan)` reads arranged rates and rejects a multi-recipe band
needing the single-recipe over-capacity rescue. After the main bands, `DirectFeed.build` runs the
same search over the belted rows as whole-machine copies at scale 1; a recipe may sit in a main
band and a belted band as independent productions, but each value belongs to one row.

A solid row's product belt carries **one lane** (`productLoad` in `RowPlanner.kt`).
`DirectFeed.beltRates` reports each solid output's required delivered rate — the target's external
rate plus consumers outside a direct link — and `blueprintPlan` shrinks the whole plan when that
exceeds the producer's lane capacity. A direct-output machine with `stacksOnBelt` uses the
requested stack even with a non-stacking inserter; other direct-output machines place single
items; an inserter-loaded product stacks only with a stacking inserter. A row that cannot reach
demand is underbuilt (`MAX_COPIES`), not over capacity. Before shrinking, a material with one
consumer is forced into a band (`maximalGroups` sorts `forcedMaterials` first); a forced link that
cannot arrange or fit is dropped, and one over `maxBandMachines` shrinks the plan
(`DirectFeed.bandOverflow`) instead of falling back to a belt from another baseline. A shared
product cannot be internalized (`FeedCandidates.internalizesSharedOutput`); `planLabel` reports the
covered share and copies reaching the requested rate.

`planRows` builds every row through one `planRow`: a plain row repeats its production with touching
machines; a row with links leaves a gap column after each linked machine and touches elsewhere.
`assignRowBelts` gives every belt group a side: product faces the consumer, input faces its
producer, and a full side pairs a capacity-safe input into a mixed lane before crossing. Only
belted productions feed belts and sinks, so a band's internal material never gets a belt and its
producer's surplus cannot leave the row; the belted row still covers every outside consumer.
`beltDemand` tracks external demand per result material and `belted` sizes a row by the max
per-machine requirement across solid results (less band surplus), not their sum. Every solid result
gets an output belt unless linked; fluid lanes still serve fluid ports even for a linked solid.
`plannedSources` covers a solid only when a row exports it (`beltMaterials`) or a link reaches the
consuming machine (`PlannedRow.internalInputs`); an internal-only result is not a source for
another row, a link reaching only some machines leaves the rest importing, and a sink with no
producer row is a layout failure. `internalInputs` also decides whether a link material still needs
an input lane. Unconsumed solid outputs become `BlueprintPlan.solidSinks` and get belt-end
connectors.

A band may pair machines of different `Factory.size`: `PlacedMachine` carries its own
`top`/`size`/`area`, the band is as tall as its tallest machine (`Row.bandHeight`), belt slots stay
the fixed edge rows, and a shorter machine slides inside. `RowShapeSolver` chooses offsets and belt
slots; a link needs the rows both bodies share minus the fluid-port rows either machine keeps free
on the facing edge. `failingBandGroups` and `RowPlanner.rowFits` re-plan a finished group through
the real row and split it only when it does not fit.

A rocket-silo plan is a launch cycle, not a part production capped: the launch recipe is
synthesised in `customRecipes.kt` and contains everything one launch consumes, so the target rate
is the launch rate. Base-game space science is the 100 parts' ingredients (ten each) plus a
satellite for 1000 packs; Space Age's `rocket-part` is the 50 parts one launch needs and replaces
the dump's one-part recipe. Recipe time is the part crafting time (`rocket_parts_required` x
`rocket-part`'s `energy_required`); the post-last-part launch interval is ignored on purpose.
`surface_conditions` gate the synthesised recipe, so a surface the silo cannot be built on (a space
platform) imports its parts. The parts go onto the silo's product belt, which in game only removes
the silo's cargo, so a player launching them can delete that belt.

The grouping, stone/solid-fuel and fluid-link rules and their guardrails are in
the KDoc of `DirectFeedModel` (`maxBandMachines`, `FeedNode.ingredients`) and
`game/prototype/RecipePolicy.kt`; the shared-product rule is in `decisions.md`.

## Machine choice

`MachineCatalog.findFactory` only considers selected machines that accept one of the recipe's
categories **and** have a fluid pipe for every fluid the recipe takes and every one it gives
(`fluidPortsFit`, read from `prototypeFluidPorts`). The lanes and the target drain are the only
fluid feed, so a machine with too few ports would ship an unfed port; its product is imported
instead, the same way a recipe no selected machine has the category for is imported. The port tile
assignment and its guardrail are in `decisions.md`.

## Spoiling chests

`spoilageRecipes.kt` creates the synthetic one-source/one-result recipes, `RecipeFilter` admits
them, and `SpoilingPlan.kt` re-sizes every spoiling production before row planning. A production's
physical body comes from `MachineBody`: ordinary recipes use `FactoryMachine`, spoiling recipes a
one-tile `SpoilingChestMachine`, which owns footprint, blueprint entity name, fluid ports (none)
and inserter filters, so neither the band graph nor the row planner special-cases
`Factory.SPOILING`. A chest is an ordinary direct-feed node: the jellynut-processing → spoiling
chest → burnt-spoilage chain bands like any other solid chain, with input inserters accepting
source plus already-spoiled result and output only the result.

`SpoilingChest` inventory slots and `Logistics.itemStackSizes` bound the equivalent speed; direct
sides use `inserterThroughput`, belt sides `placingThroughput`. `BlueprintPlan` settles the feed,
reads `SpoilingLinks` from placed rows and re-sizes until modes settle (`MAX_SPOILING_MODE_STEPS`).
`BeltEnd.spoilingChest` selects wooden only for `WOODEN_CHEST` and steel otherwise; the web UI, CLI
and layout fixture pass it into `blueprintPlan`. The chest has no `recipe` field and the pseudo
`spoilage` entity is never emitted.

Recipe selection and intermediate-limit guardrails are in `decisions.md` 2026-12-27.

## Machine fuel

`MachineCatalog.fuelled` adds the fuel in `FactorySpec.fuel` to a recipe: the surface's
one burning fuel (`burnerFuel`) for the furnaces and the boiler, and `biochamberFuel` for the
biochamber.
The latter is a pseudo material with `prototypeName = "nutrients"`: the biochamber consumes
nutrients but bioflux is made in a biochamber too, so booking the fuel as real `nutrients`
would close a nutrients ↔ bioflux cycle. No recipe produces the pseudo material, so the LP
imports it; `OptimizationResult` and the listing show that demand, while display and the
blueprint use `Material.prototypeName`. The pseudo material has no fuel value of its own;
the real nutrients item supplies it. `ParsedRecipe` creates the pseudo material eagerly
for its universe, while `burnerFuel` and `nutrients` are non-mutating lookups, so constructing an
`Optimizer` does not grow the registry. The pseudo material stays out of `ParsedRecipe.materials`;
web and CLI target validation checks that list rather than accepting every interned name.

## Steam machines

Steam has no prototype recipe. `customRecipes.kt` synthesises two conversions: `steam-boiling`
(6 water -> 60 steam/s, category `BOILING`) and `steam-heating` (10.3 water -> 103 steam/s,
category `HEATING`). `Surface.accepts` keeps boiling on the four water planets and heating there
and in space; Vulcanus makes steam from `acid-neutralisation`, and a space platform cannot place a
burner.

`Factory.BOILER` and `Factory.HEAT_EXCHANGER` are a mutually exclusive, surface-aware steam-machine
group in `FactoryConfig`: the boiler is the default where both fit, the heat exchanger where only it
fits (space). `FactoryConfig` takes the surface because the available machines, the group default
and the burner ban all depend on it; the web UI, CLI, `Optimizer`'s default and the `Layout` fixture
pass it. A space platform also hides every burner machine, not only the boiler. The heat
exchanger's heat supply is not modelled: no heat pipe or reactor is placed, and the blueprint
leaves the heat hookup to the player like power generation. Neither machine writes a `recipe` key
(their prototypes have none), see `Factory.writesRecipe`.

Both machines are 3x2 and placed south: water enters through the west/east side boxes and the steam
leaves on the south edge. A `chainedFluid` machine passes water through a touching neighbour, so
only the first machine of a row gets a source marker; the following ones are validated as fed by
the touching pair. The flag also keeps the machine out of direct-feed bands, because the row must
start at the west edge where the first side port is free.

## Traps

- **The optimizer keeps only a small LRU of target results.** Each cached result is a full
  production network, so do not key an unbounded map by target; recent targets hit the cache and
  the oldest is evicted. See `Optimizer.cache` and `TARGET_CACHE_SIZE`.
- **A non-target unbarrel is planned but not laid out.** Rows never pipe fluids to each other,
  so an unbarrel for an imported fluid input stays in the plan while the blueprint keeps the
  fluid's marker. Only a fluid selected as the target is built. Do not add a fluid link to the
  band search.
- **A chained steam machine must start its own row.** `DirectFeedModel` filters chained
  productions out of the band graph because a band could block the west side port the marker
  needs.
- **Recipe cycles are excluded by the optimizer, not by `buildable`.** `RecipePolicy.kt` lists
  cyclic recipes in `unplannedRecipes`, including when one produces the target. `FeedNode.traverse()`
  keeps a visited set but does not filter the closing edge of a cycle. See `unplannedRecipes`
  (`RecipePolicy.kt`).
- **The biochamber's fuel is a pseudo import, not real nutrients.** `biochamberFuel` is a
  distinct key that the LP imports; it stays out of blueprint item names through
  `Material.prototypeName`. See `ParsedRecipe.biochamberFuel` and `MachineCatalog.fuelled`.
- **A target with an allowed producer must not become importable because of a cycle.** The target
  exception in `RecipeGraph.importableMaterials` applies after `unplannedRecipes` removes cyclic
  recipes. See `RecipeGraph.importableMaterials`.
- **A band must not need a belt for a material it produces.** `BandSearch.hasInBandBeltInput`
  rejects a finished window that belts its own product. See `BandSearch.hasInBandBeltInput`.
- **`MAX_BAND_RECIPES` is a recipe cap, not the window length.** `arrangeBest` searches count
  vectors to `maxBandMachines(links.size)`. The growth pre-filter uses propagated `groupNeeds`.
  See `maxBandMachines` (`DirectFeedModel.kt`).
- **A belted row can be re-banded, but only as a copy.** `DirectFeed.beltedBands` copies with
  `amount = machines`; the copies must differ by `amount`. See `DirectFeedContext.beltedBands`.
- **A production belongs to exactly one band.** Skip a growth candidate whose productions
  include an assigned one outside the group. See `FeedCandidates` (the `assigned` set).
- **A rejected seed must leave the pool, or the search never ends.** Remove the seed on the
  failure path. See `maximalGroups` (`FeedCandidates.kt`).
- **The target production must be seeded into `DirectFeedContext.included`.** Keep the seed
  separate from `buildable`; `targetRow` is the only owner of the target row.
- **Belted machine counts must round with `MACHINE_COUNT_EPSILON`, not `FEED_EPSILON`.** The
  belted pass needs the same slack as `plannedMachines`.
- **A whole-inserter count must not round up on floating-point noise.** `MathUtils.kt` holds
  `snapToWhole` and `epsilonCeil`; the machine-edge `inserterPattern` reads `snapToWhole`d amounts.
- **Stone and solid fuel must stay out of the multi-producer direct feed.**
  `DirectFeedContext.producers` excludes `stone`; the optimizer plans one solid-fuel recipe per
  surface. See `DirectFeedContext.producers` and `RecipePolicy.kt`.
- **Multiple fluid-using electromagnetic plants need one recipe and no other factory.**
  `mixesElectromagneticPlants` (`BandSearch.kt`) rejects those groups. A lone plant may share a band
  with reserved gap columns (`sidePortGaps`); fluid-free plants may mix freely.
- **Phase one of `LinearProgram` is numerically sensitive.** Keep the `d < -EPS` form in
  `makeFeasible`; the zero test pivots in tiny-negative rows.
- **A recipe below the display epsilon is not a production.** Filter non-target rows at
  `DISPLAY_EPSILON`; the target's best producer stays exempt.
- **A badly scaled row needs unit normalization, and only as a retry.** `Optimizer.solve`
  retries with `normalizeRows = true`. The raw solve runs first because normalizing changes
  the pivot path. Keep each `LinearProgramResult` through both stages and the retry.
- **A non-stacking inserter leaves its belt unstacked.** `inserterBeltStack` and
  `oneLaneCapacity()` use the requested stack only when the inserter has `stacksOnBelt`.
  A direct-output producer stacks its own product only when its factory has `stacksOnBelt`
  (the big mining drill or recycler).
- **A row's belts carry the plan's share of each production, not every copy's full rate.**
  `BlueprintPlan.machineRate` spreads `amount * scale` over every placed copy. Do not scale
  `RowTopology`'s rates: that reorders rows and can separate pole networks (see `layout.md`).
- **A product belt carries one lane, and its capacity is judged by demand.** `blueprintPlan`
  compares demand (`beltRates`), not `rowOutputs`. A row that cannot make the demand is
  underbuilt, not over capacity.
- **A source rate is already the whole-machine rate.** `plannedSources` sums one entry per
  built machine; do not multiply by the plan scale again.
- **A forced band that outgrows the machine budget shrinks the plan, it does not belt its
  input.** `DirectFeed.bandOverflow` reports the ratio and `blueprintPlan` shrinks by it.
