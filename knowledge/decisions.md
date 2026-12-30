# Decisions

Significant technical and process decisions and their rationale, newest first.

An entry here holds a constraint that **no single owner file can carry**: violating it would show
up somewhere other than the file that documents the rule. Everything else lives where it acts. The
mechanism and the reason for a value belong in the KDoc of the constant, function or class it
governs, because that is what the next editor reads; the workflow belongs in `conventions.md`, the
shape of the pipeline in `layout.md`, and the measurements, reported URLs and before/after
sizes in the KDoc of the choice they justify.

An entry states the constraint, one sentence of why and the guardrail that must survive, then
points at the owning symbol instead of restating it. No constant values, no layout dimensions, no
test-function names. Keep an entry under ~10 lines and prepend a new one. A change that supersedes
an entry rewrites or deletes it — never add a "supersedes" note.

## 2026-12-27 — Spoiling offers the two fastest sources per result

**Decision.** The surface recipe filter keeps only the two fastest spoiling recipes for each
spoiling result, and the intermediate limit neither drops a spoiling recipe nor its source nor
counts either. The LP then chooses between the remaining sources; on Gleba its biochamber-fuel
import objective picks jelly over yumako mash because one biochamber produces twice the spoilable
rate.

**Guardrail.** Keep the source chain out of the intermediate limit, or spoilage turns into an
imported mash or jelly while the spoiling row could build it locally. Keep the biochamber fuel
pseudo import; without it the LP's machine-count stage prefers the faster 180 s mash over jelly's
higher yield. Slower spoiling recipes include the nutrients→spoilage recipe whose cycle made
spoilage importable.

**See.** `game/prototype/SurfaceRecipes.kt`, `optimize/Optimizer.kt`,
`game/production/spoilageRecipes.kt`.

## 2026-12-27 — Spoiling is a filtered chest body

**Decision.** A synthetic spoiling recipe is built as a one-tile chest and participates in
direct-feed bands like any other production. `MachineBody` in `planning/plan` owns the physical
body facts (footprint, blueprint name, fluid ports and inserter filters) for both factory machines
and `SpoilingChestMachine`; planning and placement never branch on the pseudo factory.
`SpoilingPlan` sizes a chest from its inventory and its input/output interface capacities, using
direct inserter throughput for directly linked sides and belt-placing throughput otherwise.

**Guardrail.** Keep the spoiling chest's input and output inserters explicitly filtered: the input
accepts the source and an already-spoiled result, the output only the result. Re-read
`SpoilingLinks` after the band search so a direct side uses direct throughput without letting a
belt side exceed its placing rate. Never emit the pseudo `spoilage` entity or a chest `recipe`
field.

**See.** `blueprint/planning/plan/MachineBody.kt`, `blueprint/planning/SpoilingPlan.kt`,
`blueprint/planning/SpoilingLinks.kt`, `blueprint/planning/row/{RowPlacement,BandInterfacePlacer,MachineInserterPlacer}.kt`,
`blueprint/layout/entity/LayoutTransportEntities.kt`, `game/prototype/SpoilingChest.kt`.

## 2026-12-12 — The preview bakes static game art

**Decision.** The blueprint preview draws the game's own entity art, baked once by
`updateSprites` into `sprites/<entity>/<variant>.png` plus `catalog.json` and composed as
positioned images in the DOM. It vendors no third-party renderer and shows no animation or
zoom: the preview answers whether the layout looks right, not what it looks like running.
The bake reads this repo's own prototype dumps and the same Steam install, so the
frame metadata always matches the art.

**Guardrail.** The variant keys in `blueprint/preview` are the only contract between the bake
and the view: a new entity kind or art shape gets a bake entry; the preview draws no picture
without one, and the catalog-coverage test fails. Never hand-write a sprite, never guess at a
sheet at runtime, and never bake a `draw_as_shadow` layer into the entity's picture.

**See.** `blueprint/preview/SpriteVariant.kt`, `blueprint/preview/SpritePlacement.kt`,
`buildSrc/.../spriteResolver.kt`, `updateSprites`.

## 2026-12-06 — A fluid the surface cannot make arrives in barrels

**Decision.** A fluid cannot be sent between surfaces, so a plan never imports one directly: the
parser keeps the dump's unbarrel recipes only for fluids the surface cannot produce itself, and the
optimizer enables an unbarrel only for a fluid its unbarrel-free plan actually imported. The solid
barrel item is the interplanetary import; filling a barrel stays dropped.

**Guardrail.** Keep the first solve unbarrel-free and the enabling lazy, or a local chain loses to
an imported barrel chain. `produces` ignores an unbarrel recipe, the intermediate limit never drops
one or counts its fluid, and the fluid is non-excludable. A blueprint lays out an unbarrel only as
the selected target; a non-target fluid keeps its marker because rows do not pipe fluids.

**See.** `game/prototype/SurfaceRecipes.kt`, `optimize/Optimizer.kt`, `Recipe.isUnbarrel`.

## 2026-11-27 — The grid vocabulary stays a data class

**Decision.** `Coordinate`, `Dimension` and `Area` stay `data class`es. Packing them, or making them
value classes, is only worth revisiting once the `Coordinate`-keyed maps and sets are gone.

**Guardrail.** Measured on the whole `-Pbenchmark` sweep: packing `Coordinate` into one biased `Int`
(`@JvmInline value class`) is ~25 % slower, a multi-field `value class` behind
`-XXLanguage:+FullValueClasses` ~3 % slower with unchanged allocation, and both buy nothing the
layout needs. The hot paths hold boxed keys in the `Coordinate`-keyed collections, so a value class
adds boxing instead of removing an allocation. Re-measure both before reviving either.

**See.** `core/model/Tile.kt`.

## 2026-11-24 — A recipe gets a result-local index after the optimizer

**Decision.** Each `OptimizationResult` mints one dense `RecipeIndex` per production it
emits — the running recipes in LP order, then the displayed imports — and `IndexedRecipe`
mirrors `Recipe` and equals/hashes only by that slot, so every post-optimizer recipe
map/set hashes one int. `FactoryProduction` keeps structural equality, so its recipe hash
is the index and a belted copy with a different amount remains a distinct production.
There is no shared indexer: the slot order is the production order the map will become an
array in, and indexing by first use cannot supply it.

**Guardrail.** A recipe index is result-local: never compare or mix recipes from two
optimizer results, and let the optimizer mint slots from the production order. Two equal
`Recipe` values get two slots; the index is not a recipe identity across results.
`IndexedRecipe` must mirror every `Recipe` field; the index is identity, not a new recipe
dimension.

**See.** `model/IndexedRecipe.kt`, `model/OptimizationResult.kt`, `optimize/Optimizer.kt`,
`blueprint/planning/band/DirectFeed.kt`.

## 2026-11-23 — A material belongs to one registry

**Decision.** `Material` is interned per `MaterialRegistry`; its `index` is the registry slot and
its identity, `equals` is reference equality and `hashCode` is the index. `isFluid` is fixed at
creation from the registry's fluid names, and `ParsedRecipe.gameCtx` carries the universe the
recipes and policy materials share.

**Guardrail.** Never create a material outside its run's registry: two registries make equal names
unequal, and an index is only meaningful in its own universe. The constructor and `copy()` are
private and the factory needs the `MaterialCreation` opt-in, so a construction outside
`MaterialRegistry` is a compile error. Production parses the dump into a registry built from
`data.raw.fluid`; each test suite builds a `GameContext` per scenario. A registry handed to the
parser must already agree with the dump about which materials are fluids: a throwaway parse checks
that classification before the caller's registry changes, and a disagreement is rejected instead of
reclassified. Optimizers and entry points look up existing materials; `ParsedRecipe` owns pseudo
materials eagerly, so optimization and rejected inputs do not mutate the registry.

**See.** `core/model/Material.kt`, `game/context/{MaterialRegistry,GameContext}.kt`,
`game/prototype/Recipe.kt`, `game/production/recipeParser.kt`, `optimize/MachineCatalog.kt`.

## 2026-11-13 — An unproducible target is refused, not hidden from the picker

**Decision.** `ParsedRecipe.forSurface` keeps the dump-wide `materials` list, so the picker and a
pasted URL can name a material another surface produces. `blueprintPlan` refuses a target whose
`result.targetProduction.recipe` is the `Category.IMPORT` pseudo source, the web blueprint panel
renders nothing for any `Unavailable` result, and the CLI fails only a target that no recipe in the
dump produces.

**Guardrail.** Never lay out an import production: `DirectFeed.targetRow` would place
`Factory.NO_FACTORY` with the material as its recipe. Keep the `Unavailable` reason on the copy
button, and keep an imported *ingredient* a planned source — only the target production
decides availability.

**See.** `blueprint/planning/BlueprintPlan.kt`, `game/prototype/SurfaceRecipes.kt`,
`js/component/{MaterialSelector,BlueprintExport}.kt`, `jvm/CliOptimizer.kt`.

## 2026-11-13 — A product lane bounds the delivered rate, so the plan thins itself

**Decision.** A row's product belt fills one lane (`productLoad` in `RowPlanner.kt`), so `blueprintPlan`
compares each solid delivery (`DirectFeed.beltRates`: the target's requested rate plus its
non-linked consumers' demand) against the producer's one-lane capacity (`oneLaneCapacity()` for an
inserter-loaded belt, the requested stack only for a direct-output machine with `stacksOnBelt`). A
material with one consumer is forced into a direct-feed band first; the target and shared products
shrink the whole plan (`BlueprintPlan.scale`), and `planLabel` reports the covered share.

**Guardrail.** Check the rate the plan must deliver, not `rowOutputs`: whole-machine overproduction
is throttled by the belt, and a row that cannot make the demand is underbuilt, not over capacity.
Shrink the whole plan, never one row, or its consumers starve. A forced band over the machine
budget shrinks as well, so the same recipe pair keeps its baseline whether the band or its lane is
the limit. `plannedSources` sums whole machines and must not multiply by `scale` a second time.

**See.** `blueprint/planning/BlueprintPlan.kt`, `blueprint/planning/band/DirectFeed.kt`,
`blueprint/planning/BlueprintSelection.kt`, `blueprint/planning/row/RowPlanner.kt`.

## 2026-11-12 — Excluded materials are imported, never built

**Decision.** The optimizer takes `excludedMaterials`; every recipe producing one is dropped before
reachability and the LP, so the material becomes an import and the plan neither calculates nor lays
out its production. A material a map-extraction recipe supplies is never excluded: it is taken
from the map, so the exclusion is dropped and the result view hides its checkbox. The exclusions
travel in the URL's `excluded` segment and the CLI's `--exclude`, and the result view offers a
checkbox on every built row plus a checked one on the import row that replaces an excluded
material.

**Guardrail.** The target is never excluded, and a recipe that produces the target keeps running
even when it also produces an excluded material, so that material can still appear as a byproduct.
Excluding a material drops all its producers, not just the row that was clicked — except an
extraction recipe, which stays so the material is still taken from the map.

**See.** `optimize/Optimizer.kt`, `game/selection/ExcludedSelection.kt`,
`js/component/OptimizationResultPresenter.kt`.

## 2026-11-12 — The intermediate limit keeps the least-used materials

**Decision.** `Optimizer` takes a `maxIntermediates` limit and keeps the least-used crafted
materials from `ParsedRecipe.usage`; the rest become imports before the LP is solved. The usage
index is computed once per surface-filtered recipe set and cached on `ParsedRecipe`, and the limit
is part of the optimizer's configuration, so its result cache is per limit.

**Guardrail.** The target never counts toward the limit; when an allowed recipe produces it, it
must be built rather than imported, even if it sits in a cycle, or the LP imports the whole plan.
Recipes removed by `unplannedRecipes` stay removed, including when they produce the target. A
material a map-extraction recipe supplies does not count either, and its extraction recipe is never
dropped: extraction enters the blueprint from outside, so the limit must not turn an ore into an
import. The limit is a size heuristic, not a hard guarantee: a multi-output recipe can still
produce an excluded material as a byproduct.

**See.** `game/prototype/RecipeUsage.kt`, `optimize/Optimizer.kt`,
`blueprint/planning/band/RecipeFilter.kt`.

## 2026-11-11 — A band keeps a shared product on the belt

**Decision.** Growth may not internalize a product that leaves a band over a belt while another
plan consumer still needs it (`FeedCandidates.internalizesSharedOutput`); `candidateScore`
penalizes every outside consumer and producer overfeed, and `DirectFeedContext.consumerScope`
carries the main plan's productions into the belted pass.

**Guardrail.** Keep a shared material such as `electronic-circuit` as the band's output: swallowing
the cable/circuit pair into an advanced-circuit/processing-unit band strands the other consumers.
Never count an internal-only recipe result as produced — a row's sources are its `beltMaterials`
plus the links that reach the consuming machine (`PlannedRow.internalInputs`), so a partially
linked row still imports the material for its other machines.

**See.** `blueprint/planning/band/{FeedCandidates,FeedLink,DirectFeedModel}.kt`,
`blueprint/planning/BlueprintSelection.kt`.

## 2026-11-06 — Direct feed is a production-node graph with feed links

**Decision.** `FeedNode` is one production with lazy `ingredients`/`consumers` and `FeedLink` the
edge `(producer, consumer, material)` with per-machine rates, so a production and an edge exist
once however many paths reach them.

**Guardrail.** Keep exactly one node per production and one edge per triple. A `consumer: FeedLink?`
parent or a path-local copy expands and sizes a shared producer once per path. Fluids are never
links, and a multi-producer material stays out of the direct feed by an explicit policy — stone on
every surface, one solid-fuel recipe per surface — never by picking one of its links.

**See.** `blueprint/planning/band/{DirectFeedModel,FeedLink,DirectFeed,FeedCandidates}.kt`,
`game/prototype/RecipePolicy.kt`.

## 2026-11-06 — Sources follow the placed rows

**Decision.** `BlueprintPlan.sources` comes from `plannedSources(rows)` — the rows
actually placed — and a synthetic import is a `Category.IMPORT` recipe, so `buildable` decides from
the recipe rather than from the machine.

**Guardrail.** Never derive the imports from `DirectFeedContext.included`: it keeps productions the
planner drops, so the reported imports would disagree with the layout. Keep one definition —
`plannedSources` for the plan, `sourceMaterials` for `DeliveryPreparation`. Each row holds one entry
per whole machine; the import rate is not reported because the laid-out row belts already carry it.

**See.** `blueprint/planning/{BlueprintSelection,plan/BlueprintPlan}.kt`,
`blueprint/placing/routing/DeliveryPreparation.kt`.

## 2026-10-27 — The fluid port table and the lanes read one assignment

**Decision.** `prototypeFluidPorts` is the single assignment of a machine's fluids to port tiles:
inputs first in recipe order, then outputs. The table is curated as literal tiles in the
prototype's north-facing orientation, turned to the placed facing, and reflected for a mirrored
machine with `Factory.size` as the pivot. The lane side, the drain route, the reserved inserter
columns and the machine choice (`fluidPortsFit`) all read that assignment.

**Guardrail.** Never coordinate-sort the table, and never infer an input from an edge: a wrong box
shows up as one fluid that never arrives while the other works. A port is never fed by a second
fluid and never costs an input inserter; an ingredient whose assigned port is a side edge is
reported instead of rerouted. The turn and reflection move a port by tile index, so every machine
with a port table must stay square.

**See.** `game/prototype/MachineFluidPorts.kt` (`prototypeFluidPorts`, `fluidPortsFit`),
`blueprint/planning/plan/BlueprintMachine.kt` (`blueprintMachineEdge`),
`blueprint/planning/row/{RowFluidLane,FluidLane}.kt`,
`blueprint/placing/plumbing/{FluidLaneFeed,FluidFeeder}.kt`; the port geometry is in
`lanes-fluids.md`.

## 2026-10-24 — The row is the occurrence, not the recipe

**Decision.** A plan occurrence is a plain-data `PlannedRow`: `machines` left to right plus the
band `links`. Band membership and order are the `rows`/`machines` lists themselves, each machine a
bare `FactoryProduction`, and `BlueprintPlan` keeps no derived recipe list. Producer lookup scans
`plan.rows` and compares by value. A recipe's post-optimizer identity is its result-local
`RecipeIndex`; a production's identity stays its full value, so two belted occurrences of one recipe
with different amounts remain distinct.

**Guardrail.** Never add a row allocation index: structurally identical rows are separate
occurrences, must compare equal and stay interchangeable. The recipe index is not a row index; do
not use it to collapse two `PlannedRow`s into one.

**See.** `blueprint/planning/plan/BlueprintPlan.kt`, `blueprint/planning/row/{Row,RowTopology}.kt`,
`model/IndexedRecipe.kt`.

## 2026-10-18 — Belt-fed productions are sized by plan demand, one belt source per material

**Decision.** A belt-fed production is sized by the plan's own rate demand, not by whole consumer
machines (the `belted` KDoc holds the formula), and only when at least one consumer is not
direct-fed.

**Guardrail.** One belt source per material. A band's inserted link never counts as belt output and
a fully inserted recipe gets no belt row, so its surplus cannot leave the row; the belted row still
covers every outside consumer.

**See.** `blueprint/planning/band/DirectFeed.kt` (`belted`),
`blueprint/planning/row/RowPlanner.kt` (`rowShape`),
`blueprint/planning/plan/BlueprintPlan.kt` (`producerOf`).
