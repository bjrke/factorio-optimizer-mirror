# Planning

How the optimizer selects recipes and how a plan becomes direct-feed bands. Load
this file when you change `Optimizer`, `BlueprintSelection`, `DirectFeed` or the
band search; the layout that consumes the plan is in `layout.md`.

## Recipe identity after the optimizer

`Optimizer` is the last stage that creates recipes. Its result mints a dense
`RecipeIndex` per production it emits — the running recipes, then the displayed imports —
and `IndexedRecipe` mirrors every `Recipe` field and equals/hashes only by that index.
`OptimizationResult.factories` is a `FullProductionMap`, one production per slot read at
that index, so a post-optimizer lookup is a direct array read instead of a hash of the
recipe's ingredient and result maps; the band search's caches use the same index through
`SparseProductionMap`, the dense `ProductionIntMap` and `IndexSet`, and the arrangement
search's `groupNeeds` map is keyed by it too. A
`RecipeIndex` is result-local: never compare recipes from two optimizer results.

`FactoryProduction` keeps its structural equality. Its recipe hash is the index, so
the belted pass can still copy a production with its whole-machine amount; the copy
shares the recipe identity but differs in `amount`, and stays a distinct production
value in its own row.

## Productivity exemptions

`Recipe.ignoredByProductivity` holds the per-result amount excluded from a productivity bonus, in
the same expected-per-craft units as `result`. `productivityAdjustedResult` is the one adjustment
used by both the LP (`MachineCatalog.outputRate`) and post-optimizer rates
(`FactoryProduction.outputPerMachine`); an exempt portion is still produced, while only the rest
receives the bonus. Row and inserter rates sum these adjusted rates per material rather than
applying one bonus to a raw multi-material total.

## Imports and extraction

A material a map-extraction recipe supplies on the surface is never imported: `Optimizer` drops
an exclusion naming it, the intermediate limit neither counts it nor drops its extraction recipe,
and the result view hides its checkbox. Extraction recipes enter a blueprint from outside like
imports (`buildable` skips them), so the plan keeps the drill/pump row instead of replacing it
with an infinity chest. The rule and its guardrail are in `decisions.md`.

The result view and the CLI listing name a true interplanetary import after the entity that
delivers it: the cargo landing pad on a planet and the space platform hub on a space platform. An
import the surface could produce keeps `Factory.NO_FACTORY`'s infinity-chest placeholder: it stands
for a producer the machine selection, the intermediate limit or the filter removed, not for another
planet. `ParsedRecipe.produces` is the test (the surface's own recipes, extraction included; a pseudo
material matches by `Material.prototypeName`) and `FactoryProduction.sourceIdentifier` maps it to the
label. The blueprint marker is unchanged: it stays the selected `BeltEnd`.

A fluid cannot be sent from one surface to another, so a fluid the surface cannot make itself never
stays a direct import: the parser keeps the dump's `<fluid>-barrel` / `empty-<fluid>-barrel` recipes
for exactly those fluids (`Recipe.isUnbarrel`; filling a barrel is still dropped), and
`Optimizer.compute` first solves without them, then enables the unbarrel of every fluid that plan
actually imported and re-solves until none is left. The solid barrel item is therefore the import
(named after the landing pad) and the plan builds the unbarrel recipe, which returns the empty barrel
as a byproduct. `ParsedRecipe.produces` leaves unbarrel recipes out, so the fluid keeps reading as
"not local", `limitProducedMaterials` never drops one or counts its fluid, and the fluid joins
`ParsedRecipe.nonExcludableMaterials` because the barrel is its only supply. Keeping the unbarrels
out of the first solve matters: a plan that satisfies its demand locally must not start importing
barrels just because the exchange is modelled.

## Direct feed and bands

`blueprint/planning/band/DirectFeed.kt` (pure, commonMain) decides which recipes a plan builds as
a **direct-feed band**: a solid material whose producer and consumer can share one interleaved row
is inserted machine to machine. `BlueprintPlan.rows` (`PlannedRow`/`PlannedLink`) is the single
source of truth: a band is a `PlannedRow` whose `links` are non-empty and whose `machines` hold one
`FactoryProduction` per machine; a plain row repeats its one production once per machine and has no
links. `buildable` admits a recipe with any number of solid results: each solid result gets its own
output belt, row packing enforces `MAX_ROW_BELTS`, and an unconsumed result becomes an output sink.
Multi-solid recipes stay in the direct-feed graph; a direct machine-to-machine inserter needs no
filter because the consuming machine accepts only its recipe's ingredients, while an output belt
takes a filter (layout side).

The search is a graph walk from the target. `DirectFeedModel.FeedNode` is one production; its lazy
`ingredients` are the links to the producers of its inputs and its lazy `consumers` the links that
take any of its solid results, so a production may have several consumers and a multi-solid
producer has one link per result material. `FeedLink` is the edge (producer, consumer, material),
so both products of one recipe are separate edges; `FeedNode.traverse()` walks the ingredients once
with a visited set, so a shared production is not expanded twice. `DirectFeedContext` owns the
target, the included productions, the scale, the logistics, the per-material producer index (with
`stone` always excluded), the lazy `nodeOf` lookup, the `consumerScope` (the main plan's
productions, so the belted pass sees a shared product's consumers) and the `BandPolicy` (the forced
materials and the rejected group sets). `FeedLink.kt` holds the edge, its `candidateScore` and the
two orders: `linkComparator` ranks links for the seed/growth walk, while the canonical
`linkNameComparator` / `linkKey` is the order the arrangement cache keys a link set by.
`FeedCandidates.kt` grows each group maximally from the best remaining seed, retries links after
every growth, tries one bounded swap and merges groups that meet; a production belongs to exactly
one band. `BandSearch.kt` arranges a group into the shortest window that satisfies the plan rates:
`groupNeeds` propagates fractional needs upstream, grouping a multi-solid producer's outgoing links
by material (links of one material sum, the recipe needs the max across its materials) and starting
from the plan amount unless every solid result is internalized; `FeedWindow` distributes each link's
demand over the built consumer machines and keeps a capacity bucket per `(machine position,
distinct link material)`, so a multi-solid machine's products are independent while links sharing a
material share one cap. `arrange` keeps the best plan and passes its machine count as an upper
bound to `window`; it walks the cycles with a DFS that cuts a branch as soon as an uncovered link
can no longer become adjacent, counting the cycle's wrap boundary. `BandPlan` caches its ratio
penalty. The window is a cycle of the group's dense recipe positions: the per-recipe counts, the
links each consumer and producer position takes, and the pair coverage are plain arrays sized to
the group, and the productions are resolved through the context's `ProductionMap` only for the
accepted plan, so an equal production copy on a link still pairs by slot.

A band is bounded by `GROUP_MAX_MACHINES = 10` (9 when it has more than one link, so the row stays
powerable) and `MAX_BAND_RECIPES = 8`; a finished group must fit `MAX_ROW_BELTS = 4` belt rows
(`bandBeltFits(plan)` over `beltRowBudget`). `bandBeltMayFit`/`bandBeltRows` are the capacity-blind
pre-filter and ranking used during growth, while `bandBeltFits(plan)` reads the arranged machine
rates. A multi-recipe band counts only capacity-safe pairs there, so one that would need the
single-recipe over-capacity rescue is rejected and its recipes become their own rows. After the main bands, `DirectFeed.build` runs the same search over the belted rows: it copies
them as whole-machine `FactoryProduction` values, plans them at scale 1, and replaces the plain rows
with the finished bands. A recipe may therefore sit in the main band and in a belted band as two
independent productions, but each value belongs to one row.

A solid row's product belt carries **one lane** (`productLoad` in `RowPlanner.kt` fills the lane away from
the inserters). `DirectFeed.beltRates` therefore reports the rate each solid output must deliver at
the drawn scale — the target's external rate plus every consumer outside a direct link — and
`blueprintPlan` shrinks the whole plan when that rate exceeds the producer's lane capacity. A
direct-output machine with `stacksOnBelt` uses the requested belt stack for its own product, even
with a non-stacking inserter; other direct-output machines place single items. An inserter-loaded
product uses the requested stack only with a stacking inserter. The rate is
limited by what the built rows can make: a row that cannot even reach the demand is underbuilt (for
example by `MAX_COPIES`), not over capacity. Before shrinking, a material with exactly one consumer
is forced into a direct-feed band: `maximalGroups` sorts `forcedMaterials` links ahead of the score
order, and a forced link that cannot arrange or fit is still dropped. A forced band that is over
`maxBandMachines` shrinks the plan too (`DirectFeed.bandOverflow`), because its material would
otherwise fall back onto a belt and that belt's lane would scale the plan from a different baseline.
A shared product cannot be internalized (`FeedCandidates.internalizesSharedOutput`), so it shrinks
instead. `planLabel` reports the covered share and how many copies reach the requested rate.

`planRows` builds every row through one `planRow`: a plain row repeats its production with
touching machines, while a row with links leaves a gap column after each machine that has a
`PlannedLink` and touches everywhere else. `assignRowBelts` gives every belt group its side: a
product faces the consumer that placed the row, an input faces its producer, and a full side pairs
a capacity-safe input into a mixed lane before one crosses to the other side. Only belted
productions feed belts and sinks, so a band's internal material never gets a belt and a band
producer's surplus cannot leave the row; the belted row therefore still covers every consumer
outside the links. `beltDemand` tracks the external demand of each producer's result material
separately, and `belted` sizes a row by the maximum over its solid results of the per-machine
requirement (less what a band's own surplus already puts on that material's belt), so a
multi-output recipe needs the largest per-material machine count rather than their sum. Every
solid result appears in the row's outputs and gets its own belt unless the band links that
material. The row still gets **fluid lanes** for its machines' fluid ports, including a machine
that takes or gives a fluid while its solid link comes from a neighbor; only the link material
must be solid. `plannedSources` covers a solid only when a row exports it (`beltMaterials`)
or a link reaches the consuming machine (`PlannedRow.internalInputs`); a link that reaches only some
machines leaves the others importing the material, an internal-only recipe result is not a source
for another row, and a sink with no producer row is a layout failure. `planRows` uses the same
`internalInputs` through `fullyInternalInputs` to decide whether a link material still needs an
input lane. The solid outputs still on a belt become `BlueprintPlan.solidSinks` when nothing
consumes them as an ingredient, and the layout exports them with belt-end connectors.

A band may pair machines of different `Factory.size`s. `PlacedMachine` carries its own `top`,
`size` and `area`, while the row band is as tall as its tallest machine (`Row.bandHeight`) and the
belt slots stay the fixed near and far rows of its edges, so a shorter machine slides inside it. An
inserter stands on the row edge or on the band's outer machine row, and a long one acts two rows
each way: a machine inset one or two rows reaches the near belt from that outer machine row and the
far belt only from the row edge, so a 3x3 centred in a 5x5 band reaches all four slots and a 2x2 in
the same band at most three. Nothing is special-cased per machine kind; the one inherent limit is a
2-tall machine in a 5-tall band, which cannot use the slot its missing row would serve.
`RowShapeSolver` chooses each machine's offset and each belt's slot, and a row of equally sized
copies takes the identity shape. A link needs the rows both bodies share, minus the fluid-port rows
either machine keeps free on the facing edge; a mixed row enforces that room, while a uniform row
keeps the "place what fits" behavior it always had. `failingBandGroups` and `RowPlanner.rowFits`
re-plan a finished group through the real row and rebuild it as separate rows only when it does not
fit, so the search adds no convenience rejection the layout could place.

A rocket-silo plan is a launch cycle, not a part production that happens to be capped: the launch
recipe is synthesised in `customRecipes.kt` and contains everything one launch consumes, so the
target's rate is the launch rate. The base game's space science is the 100 parts' ingredients (ten
each) plus a satellite for 1000 packs, Space Age's `rocket-part` is the 50 parts one launch needs
and replaces the dump's one-part recipe. The recipe time is the part crafting time
(`rocket_parts_required` x the `rocket-part` recipe's `energy_required`); the launch interval after
the last part is ignored on purpose: it is shorter than the crafting and only shrinks the launch
rate. The silo's `surface_conditions` gate the synthesised recipe, so a surface the silo cannot be
built on (a space platform) imports its parts. The parts go onto the silo's product belt, which in
game only removes the silo's cargo, so a player launching them can delete that belt.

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
physical body comes from `MachineBody` in `planning/plan`: an ordinary recipe is a `FactoryMachine`
and a spoiling recipe is a one-tile `SpoilingChestMachine`. `MachineBody` owns the footprint, the
blueprint entity name, the fluid ports (none for a chest) and every inserter filter, so neither
the band graph nor the row planner special-cases `Factory.SPOILING`. In particular, a spoiling
chest is an ordinary direct-feed node: the jellynut-processing → spoiling chest → burnt-spoilage
chain bands like any other solid chain, with the chest's input and output inserters filtered by its
body (input accepts source plus already-spoiled result, output only the result).

The selected `SpoilingChest` supplies its inventory slots; the smaller of the source and result
prototype stack sizes comes from `Logistics.itemStackSizes`. Chest capacity and the slower of its
input and output inserter capacities, multiplied by the spoil time, bound the equivalent crafting
speed. A side inserted directly into a neighbor uses `inserterThroughput`; a belt side uses
`placingThroughput`. Because a band decides which sides are direct, `BlueprintPlan` settles the
feed, reads `SpoilingLinks` from the placed rows, and re-sizes the chests and settles again (bounded
by `MAX_SPOILING_MODE_STEPS`) whenever a side's mode changed. Scaling the optimizer's amount by the
old/new speed ratio makes the ordinary whole-machine rounding produce the required chest count,
with the existing cap and underbuild label still applying.

`BeltEnd.spoilingChest` selects wooden only for `WOODEN_CHEST` and steel for every other end; the
web UI, CLI and layout fixture pass that choice into `blueprintPlan`, and `BlueprintPlan` carries
it to placement. The chest entity has no recipe field and the pseudo `spoilage` entity is never
emitted.

`SurfaceRecipes.forSurface` keeps only the two fastest spoiling recipes per result, so the
optimizer chooses between yumako mash and jelly instead of rotting a 60-minute fruit; this also
removes the nutrients↔spoilage cycle from the surface's graph. The intermediate limit never drops a
spoiling recipe or the source it rots, and neither the result nor the source counts toward the
limit, because dropping the source would turn spoilage into an imported mash or jelly. The LP's
biochamber-fuel import objective then picks `jelly-spoiling`: one `jellynut-processing` biochamber
makes twice the spoilable rate of `yumako-processing`, so jelly needs half the biochambers
(and keeps the +50 % biochamber productivity).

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
- **An unbarrel recipe must not compete with a local supply.** The parser keeps only unbarrels
  for fluids no kept recipe produces natively; the optimizer enables one only for a fluid the
  unbarrel-free plan imported.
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
- **A shared product stays the band's output.** `FeedCandidates.internalizesSharedOutput`
  rejects internalizing a product another consumer needs. Test the guard on the group without
  the candidate. See `decisions.md`.
- **A band must not need a belt for a material it produces.** `BandSearch.hasInBandBeltInput`
  rejects a finished window that belts its own product. See `BandSearch.hasInBandBeltInput`.
- **A recipe result is not automatically a source.** `plannedSources` reads `beltMaterials`
  plus the consuming machine's link, not the row's whole link set. See `decisions.md`.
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
- **An import-only target must be refused, not laid out.** `blueprintPlan` returns
  `BlueprintPlanResult.Unavailable` for a target no recipe produces. The planner, not the
  recipe filter, is the guard. See `decisions.md`.
