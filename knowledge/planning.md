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
applying one bonus to a raw multi-material total. Evidence:
`parseProductivityExemptionsPerResult`, `productivityExemptionSizesTheLpFromTheExemptResult`,
`quantumProcessorHotFluoroketoneDoesNotReceiveProductivity`.

## Imports and extraction

A material a map-extraction recipe supplies on the surface is never imported: `Optimizer` drops
an exclusion naming it, the intermediate limit neither counts it nor drops its extraction recipe,
and the result view hides its checkbox. Extraction recipes enter a blueprint from outside like
imports (`buildable` skips them), so the plan keeps the drill/pump row instead of replacing it
with an infinity chest. The rule and its guardrail are in `decisions.md` (2026-11-12).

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
direct-output machine stacks its own product, so its lane uses the requested belt stack even with a
non-stacking inserter; any other product is stacked only by a stacking inserter, so the capacity
research level does not raise its lane. The rate is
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
the last part (27.20 s in the base game and 26.95 s in Space Age on the wiki) is ignored on purpose:
it is shorter than the crafting and only shrinks the launch rate. The silo's `surface_conditions`
gate the synthesised recipe, so a surface the silo cannot be built on (a space platform) imports its
parts. The parts go onto the silo's product belt, which in game only removes the silo's cargo, so a
player launching them can delete that belt.

The grouping, stone/solid-fuel and fluid-link rules and their guardrails are in
the KDoc of `DirectFeedModel` (`maxBandMachines`, `FeedNode.ingredients`) and
`game/prototype/RecipePolicy.kt`; the shared-product rule is in `decisions.md`
(2026-11-11).

## Machine choice

`MachineCatalog.findFactory` only considers selected machines that accept one of the recipe's
categories **and** have a fluid pipe for every fluid the recipe takes and every one it gives
(`fluidPortsFit`, read from `prototypeFluidPorts`). The lanes and the target drain are the only
fluid feed, so a machine with too few ports would ship an unfed port; its product is imported
instead, the same way a recipe no selected machine has the category for is imported. The port tile
assignment and its guardrail are in `decisions.md` (2026-10-27).

## Machine fuel

`MachineCatalog.fuelled` adds the fuel in `FactorySpec.fuel` to a recipe: the surface's
one burning fuel (`burnerFuel`) for the furnaces and the boiler, and `biochamberFuel` for the
biochamber.
The latter is a pseudo material with `prototypeName = "nutrients"`: the biochamber consumes
nutrients but bioflux is made in a biochamber too, so booking the fuel as real `nutrients`
would close a nutrients ↔ bioflux cycle. No recipe produces the pseudo material, so the LP
imports it; `OptimizationResult` and the listing show that demand, while display and the
blueprint use `Material.prototypeName`. The pseudo material has no fuel value of its own;
the real nutrients item supplies it, so one biochamber consumes `500 kW / 2 MJ = 0.25`
nutrients per second at its dump energy usage. `ParsedRecipe` creates the pseudo material eagerly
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
start at the west edge where the first side port is free. Evidence:
`chainedSteamMachinesShareOneWaterFeed`, `theDefaultSteamTargetBuildsTheBoiler`,
`steamComesFromTheSurfacesSteamMachine`, `spaceExcludesBurnerMachines`.

## Traps

- **A non-target unbarrel is planned but not laid out.** `DirectFeedContext.producers` keeps fluids
  out of the row graph and rows never pipe fluids to each other, so an unbarrel the optimizer picks
  for an imported fluid input stays in the plan and its listing while the blueprint keeps that
  fluid's marker. Only a fluid selected as the target is built, through the existing `targetRow`.
  Do not add a fluid link to the band search for it. Evidence:
  `crudeOilArrivesInBarrelsOnSpacePlatforms`, `aFluidTargetIsBuiltByUnbarrellingItsBarrel`.
- **An unbarrel recipe must not compete with a local supply.** The parser keeps only unbarrels for a
  fluid no kept recipe produces natively, and `Optimizer.compute` enables one only for a fluid the
  unbarrel-free plan imported. Adding every unbarrel to the recipe set unconditionally makes a
  local chain such as Gleba's biosulfur sulfur lose against an imported barrel chain once the
  intermediate limit cuts its own intermediates. Evidence: `glebaSulfurUsesBiosulfur`,
  `aProducibleFluidIsNotUnbarrelled`, `theLimitKeepsAnUnbarrelRecipe`.

- **A chained steam machine must start its own row.** `Factory.chainedFluid` feeds the first
  machine's west side port with a source marker and lets every following machine take water through
  the touching east/west boxes. `DirectFeedModel` filters chained productions out of the band graph
  (and `FeedNode` yields no links for them), because a band could put another machine west of the
  boiler and block the port the marker needs. Evidence:
  `chainedSteamMachinesShareOneWaterFeed`, `aChainedSteamMachineIsNeverBanded`,
  `theDefaultSteamTargetBuildsTheBoiler`.
- **Recipe cycles are excluded by the optimizer, not by `buildable`.**
  `game/prototype/RecipePolicy.kt` lists `fish-breeding`, `nutrients-from-fish` and
  `kovarex-enrichment-process` in `unplannedRecipes` and discards them even when one produces the
  target, so a plan can never contain a cycle. `FeedNode.traverse()` keeps a
  visited-node set so a shared producer is expanded once; it does **not** filter the
  closing edge of a cycle (the edge is yielded before the visited check), so an unforeseen
  cycle would still reach `maximalGroups`.
  Evidence: `bannedRecipesAreNeverPlanned`, `nutrientsAreNotBredFromFish` and
  `uranium235IsBuiltByProcessingNotKovarex`. See `unplannedRecipes`
  (`RecipePolicy.kt`).
- **The biochamber's fuel is a pseudo import, not real nutrients.** Booking `nutrients`
  directly would close the nutrients ↔ bioflux cycle, because bioflux is also made in a
  biochamber. `biochamberFuel` is a distinct key that the LP imports; it must stay out of
  blueprint item names through `Material.prototypeName`. The import marker follows the same
  rule: `ParsedRecipe.produces` matches the pseudo key by its real prototype, so nutrients stay
  a local infinity-chest import on Gleba instead of becoming an interplanetary one. Evidence:
  `aBiochamberConsumesQuarterNutrientsPerSecond`,
  `glebaNutrientAndBiofluxPlansStayCycleFree`,
  `glebaNutrientPlansNameTheRealItemInTheBlueprint`,
  `producesMatchesAPseudoMaterialByItsRealPrototype`,
  `optimizerConstructionDoesNotGrowTheRegistry` and
  `anInternedPseudoMaterialIsStillNotAUrlTarget`. See `ParsedRecipe.biochamberFuel`
  and `MachineCatalog.fuelled`.
- **A cycle that contains the target must not make the target importable.** `importableMaterials`
  allows a cycle member to be imported so the LP stays feasible, but the target must be built when
  a recipe produces it. Otherwise the LP imports the target, `Optimizer` reports a `freeSource`
  recipe, and `blueprintPlan` says "no buildable factory". The intermediate limit changes the LP
  row order, which exposed this for `light-oil` on Fulgora. Evidence:
  `theLightOilChemicalPlantFeedsWaterFromTheNorthLane`. See `Optimizer.importableMaterials`.
- **A shared product stays the band's output.** `electronic-circuit` feeds the
  advanced circuit, the processing unit and the flying robot frame. Internalizing
  it into one of them leaves the other two with a placed but unfed input belt.
  `FeedCandidates.internalizesSharedOutput` rejects that growth, and
  `FeedLink.candidateScore` penalizes outside consumers and producer overfeed.
  Test the guard on the group **without** the candidate: once the candidate is in
  the group its producer counts as internal and the guard always returns false, so
  the swap path must pass `group.filterNot { it == weakest }`. Evidence:
  `theReportedUtilityScienceUrlsKeepCircuitAsABandOutput`,
  `aSharedProductCannotBeInternalizedWhileAnotherConsumerNeedsIt`. See
  `decisions.md` (2026-11-11).
- **A band must not need a belt for a material it produces.** The symptom is a row
  that belts a material its own machines make; `BandSearch.hasInBandBeltInput`
  rejects that finished window. Growth may pass through a partial arrangement
  (`arrange(..., requireComplete = false)`) so a later link can complete it; only
  the finished group is checked. Evidence: the reported chemical-science URL keeps
  cable entirely out of the band;
  `theReportedChemicalScienceUrlKeepsCableOutOfTheBand`,
  `aCircuitChainWithSharedConsumersBuildsTheTargetOnce`. See
  `BandSearch.hasInBandBeltInput`.
- **A recipe result is not automatically a source.** `plannedSources` must read
  `beltMaterials` plus the **consuming machine's** link, not the row's whole link
  set: a link only covers the machine it reaches, so a partially linked material
  still imports the rate of the machines that take it from a belt. An
  internal-only result is not produced for another row. `DeliveryPreparation`
  reports a sink with no producer row so a missing feed cannot stay silent.
  Evidence: `aMaterialOnlyLinkedInsideABandIsASourceForAnotherRow`,
  `aPartialLinkStillImportsTheMaterialItsOtherMachinesNeed`. See `decisions.md`
  (2026-11-06, 2026-11-11).
- **`MAX_BAND_RECIPES` is a recipe cap, not the window length.** `arrangeBest`
  must search count vectors to `maxBandMachines(links.size)`; using
  `MAX_BAND_RECIPES` there silently caps a multi-link band at eight machines.
  The growth pre-filter must likewise use the propagated `groupNeeds`, not
  `ceil(production.amount * scale)`: the plan count includes consumers a band
  internalizes and can reject a feasible group. The reported utility-science
  four-recipe chain sums to ten plan machines but nine propagated ones.
  Evidence: `theGrowthBudgetUsesPropagatedNeedsInsteadOfThePlanMachineCounts`.
  See `maxBandMachines` (`DirectFeedModel.kt`).
- **A belted row can be re-banded, but only as a copy.** `DirectFeed.beltedBands`
  copies the belted `FactoryProduction` with `amount = machines` and plans at
  scale 1; the copies must differ by `amount`, or `nodeCache` and the `assigned`
  set treat them as the main band's production. Evidence:
  `theReportedUtilityScienceUrlCompacts`. See `DirectFeedContext.beltedBands`.
- **A production belongs to exactly one band.** The seed loop only picks an
  unassigned link, but the pool keeps links that touch a production another seed
  already assigned, and `growGroup` could add one. The same
  flying-robot-frame/utility-science production then sat in two bands: the first
  band internalized battery/electric-engine/engine/pipe, the second imported
  them, and the reported utility-science plan imported battery,
  electric-engine-unit, LDS and processing-unit while building them. Skip a
  growth candidate whose productions include an assigned one outside the group.
  Evidence: `assertNoPlannedMaterialIsImported` on
  `theReportedUtilityScienceUrlCompacts`,
  `theReportedUtilityScienceUrlsKeepCircuitAsABandOutput`. See `FeedCandidates` (the
  `assigned` set).
- **A rejected seed must leave the pool, or the search never ends.** `swapInto` puts the weakest
  link back and can return the seed itself to the pool, while `maximalGroups`' failure path restores
  every link the failed group gathered; a seed that stays there arranges the same group again on the
  next pass. That is the Vulcanus rocket-silo band, whose pipe seed cannot pair the silo with the
  stone brick. Remove the seed on the failure path. Evidence:
  `theVulcanusRocketSiloBandsItsConcreteInsteadOfRetryingARejectedSeed`.
  See `maximalGroups` (`FeedCandidates.kt`).
- **The target production must be seeded into `DirectFeedContext.included`.** Deriving
  `included` only from the materials with a single buildable producer (`producers.values`)
  drops a target that is not in the per-material producer index, so the plan has no target row
  and `plannedSources` sees none of its consumers. Keep the seed separate from `buildable`:
  indexing the target in `producers` again can make a self-consuming target plan a second,
  belted row. `DirectFeed.belted` also skips the target production, so `targetRow` is the only
  owner of the target row even when another included recipe consumes it. Evidence:
  `theTargetStaysIncludedWhenItsMaterialHasTwoProducers`,
  `aTargetThatAnotherIncludedRecipeConsumesGetsOneRow`.
- **Belted machine counts must round with `MACHINE_COUNT_EPSILON`, not `FEED_EPSILON`.**
  `DirectFeed.belted` turns a plan rate into whole machines, so it needs the same `1e-6` slack as
  `plannedMachines`; the `1e-9` feed slack rounds a rate that is only floating-point noise above a
  whole number up to an extra machine. Evidence:
  `aBeltedProductionDoesNotRoundUpFloatingPointNoise`.
- **A whole-inserter count must not round up on floating-point noise.** The optimizer's machine
  amount can differ by one ULP between otherwise identical plans: the reported splitter URLs at
  1.8/s, `…/1.8/splitter/CFSXbmr/1/1/10/iron-plate` and
  `…/1.8/splitter/CFSXbmr/1/1/10/copper-ore,iron-plate`, drew 43 vs 42 fast inserters and
  different poles because `1/6 × 1.8 × 16` became `4.800000000000001`, so the count was
  `2.0000000000000004` and its ceiling added a third band inserter. `common/util/MathUtils.kt`
  holds `snapToWhole` and `epsilonCeil` (both use `EPSILON`), and the machine-edge
  `inserterPattern` reads `snapToWhole`d amounts. Evidence:
  `theReportedSplitterUrlsDrawTheSamePoles`, `snapToWholeIgnoresOnlyRoundingNoise`,
  `epsilonCeilRoundsUpButNotOnRoundingNoise`.
- **Stone and solid fuel must stay out of the multi-producer direct feed.** `FeedNode.ingredients`
  links every in-plan producer, so a solid with two producers is direct-fed from whichever link
  the walk sees first; `maximalGroups` drops the others. `DirectFeedContext.producers` excludes
  `stone` on every surface, and `Optimizer` plans one solid-fuel recipe per surface: light oil
  elsewhere, heavy oil on Fulgora and ammonia on Aquilo. Evidence:
  `vulcanusStoneIsImported`, `rocketFuelUsesTheLightOilSolidFuelRecipe`,
  `solidFuelUsesTheSurfaceRecipe` and `aquiloSolidFuelUsesAmmonia`. See
  `DirectFeedContext.producers` and `RecipePolicy.kt`.
- **A fluid-using electromagnetic plant may not share a band with another factory or recipe.**
  The plant's fluid boxes sit on its side edges, where no lane row runs; only the same recipe
  chained through the alternate 180° turn and mirror can connect them. `mixesElectromagneticPlants`
  (`BandSearch.kt`) rejects a group when any electromagnetic plant uses a fluid (input or output)
  and the group also has another factory or more than one plant recipe; the machine count comes from
  `groupNeeds`, so one recipe with several machines counts as several plants. A fluid-free plant
  never uses the boxes and may mix freely. A lone plant may share a band with another factory;
  `planRows` then reserves a gap column on each side that has a neighbour (`sidePortGaps`). Evidence:
  `theReportedQuantumProcessorLayoutsPlumbEveryPlant`,
  `aBandDoesNotMixFluidUsingElectromagneticRecipes`,
  `theFluidPlantPolicyCountsMachinesAndOtherFactories`, `aLonePlantReservesBothSideColumns`.
  The old "multi-output recipe drains only through horizontal ports" limitation is gone.
- **Phase one of `LinearProgram` is numerically sensitive.** The `d < -EPS` test on
  the most negative right-hand side is not interchangeable with `d >= 0.0`: the
  zero test pivots in tiny-negative rows, and the optimizer then reports
  "no producer for …"/empty plans while every small `LinearProgramTest` case still
  passes. Keep the `-EPS` form when touching `makeFeasible`, and check the optimizer
  suites (`OptimizerMachineTest`, the blueprint integration suites), not just the LP
  unit test.
- **A recipe below the display epsilon is not a production.** The lexicographic solve's second
  stage may overshoot the import optimum by `SLACK` (1e-6), and imports are free in the machine
  stage, so a heavy-oil cycle can ride the slack at a millionth of a machine. `factoryProductions`
  filtered those rows at `EPSILON` (1e-7), so they reached the result view, where `superRound`
  showed `0.0` and the amount field could not edit a zero. Filter non-target rows at the shared
  `DISPLAY_EPSILON` (1e-4); the target's best producer stays exempt because an extremely fast
  target is legitimately below it. Evidence: `aRecipeBelowTheDisplayEpsilonIsNotListed` for
  `http://localhost:8080/#/1/lubricant/CFSbghmr/1/1/50/-`.
- **A badly scaled row needs unit normalization, and only as a retry.**
  `LinearProgram` compares reduced costs against an absolute `EPSILON`, so a matrix
  whose rows span orders of magnitude — `uranium-processing` yields 5.8e-4
  uranium-235/s per machine next to a boiler's 2000 steam — can report a feasible,
  bounded program as `Unbounded`. `Optimizer.solve` therefore retries the whole
  two-stage solve with `normalizeRows = true`, which divides each row by its largest
  entry. The raw solve runs first because normalizing changes the pivot path and
  which of several equally optimal vertices a tie resolves to: an always-on
  normalization flipped Gleba's spoilage source from jellynut to yumako. Keep each
  `LinearProgramResult` through both stages and the retry: casting to `Optimal?` erases the
  distinction between `Infeasible` and `Unbounded`. If both attempts fail, the error names their
  statuses. Evidence: `OptimizerUraniumTest` plans `atomic-bomb` and `nuclear-fuel` at
  `MAX_INTERMEDIATE_LIMIT`; `anInfeasiblePlanReportsTheSolverStatus` pins the failure message.
- **A non-stacking inserter leaves its belt unstacked.** `LogisticsCalculator.beltStack` is the
  requested research level, but `inserterBeltStack` and `oneLaneCapacity()` use it only when the
  selected inserter has `stacksOnBelt`; a fast or bulk inserter places single items. A direct-output
  producer (the big mining drill or recycler) stacks its own product, so `BlueprintPlan` gives only
  that producer's lane the requested stack. Do not apply the raw `beltStack` to a belt an inserter
  loads, or the plan and the listing disagree (`bothSidesOnlyStackWithAStackingInserter`,
  `aNonStackingInserterCannotUseTheBeltStackForItsProductLane`).
- **A row's belts carry the plan's share of each production, not every copy's full rate.**
  A band repeats a production to balance its links, and the plan may be shrunk below the
  requested rate. `BlueprintPlan.machineRate` spreads `amount * scale` over every placed copy;
  `rowInputs`/`rowOutputs` multiply each rate by it. Sizing for each copy at full rate made the
  Nauvis `assembling-machine-3` band need five solid belt rows and drop its product, although
  the plan's speed and steel rates are far below a lane. The scaled rates feed the final band
  check; `failingBandGroups` re-packs the finished rows with their real feed directions and a
  rejected band is rebuilt as its own rows. Do not scale `RowTopology`'s rates: that reorders
  rows and can separate the pole networks (see `layout.md`). Evidence:
  `theReportedAssemblingMachine3BandMergesSpeedAndSteel`,
  `aRepeatedBandMachineRunsAtThePlanShareOfItsRate`,
  `aBandWithOppositeProducedFeedsIsRejected`.
- **A product belt carries one lane, and its capacity is judged by demand.** A row's
  `productLoad` fills only the lane away from its inserters, so the product belt can
  deliver one lane's capacity (the selected inserter's `oneLaneCapacity()`, or the
  requested stack for a direct-output producer). `blueprintPlan` compares the **demand** (`beltRates`:
  target rate plus non-linked consumer rate), not `rowOutputs`: an overproducing machine
  is throttled by its belt, so whole-machine output above the lane is not a failure.
  A row that cannot even make the demand is underbuilt (for example by `MAX_COPIES`),
  not over capacity. When a delivery is over, force a single-consumer link first; a
  shared product or the target shrinks the whole plan instead of thinning one row.
  Evidence: `aSolidTargetShrinksToTheProductLane`,
  `aSingleMachineOverOneLaneDoesNotShrinkBelowItsDemand`,
  `anOverCapacityIntermediateIsDirectFedInsteadOfShrinking`.
- **A source rate is already the whole-machine rate.** `plannedSources` sums one entry
  per built machine, so it must not multiply by the plan scale again; a shrunk plan
  would otherwise report its imports twice over. Evidence:
  `aSolidTargetShrinksToTheProductLane` (its copper plate source).
- **A forced band that outgrows the machine budget shrinks the plan, it does not belt
  its input.** `maximalGroups` starts a forced link as its own seed and only grows with
  links that fit, so a forced pair is unbanded by the budget exactly when its propagated
  need exceeds `maxBandMachines(1)`. Letting the material fall back onto a belt makes
  that belt's lane shrink the plan from a different baseline: the reported
  electronic-circuit URL at 36/s drew 1 cable+circuit pair where 30/s drew 2, because the
  6+6 band no longer fit and belted 72/s of cable over a 7.5/s lane. `DirectFeed.bandOverflow`
  reports the ratio and `blueprintPlan` shrinks by it before it checks any lane. Evidence:
  `aBandOverTheMachineBudgetShrinksInsteadOfBeltingItsInput`,
  `theSameCircuitBandIsDrawnForOneMoreRequestedCopy`.
- **An import-only target must be refused, not laid out.** The optimizer models a target no
  recipe produces as a `Category.IMPORT` pseudo source. `blueprintPlan` must return
  `BlueprintPlanResult.Unavailable` for it: the target production is seeded into
  `DirectFeedContext.included`, so `DirectFeed.targetRow` would place `Factory.NO_FACTORY`
  ("infinity-chest") with the material as its recipe — a `Planned` blueprint with no
  `infinity_settings` and no error. `forSurface` deliberately keeps the dump-wide `materials`
  list, so the picker or a pasted URL may name a material the surface cannot make; the
  planner, not the recipe filter, is the guard. Evidence: `anImportTargetIsUnavailable`,
  `anImportedIngredientDoesNotMakeTheTargetUnavailable`, `anUnavailablePlanRendersNoPanel`.
  See `decisions.md` (2026-11-13).
