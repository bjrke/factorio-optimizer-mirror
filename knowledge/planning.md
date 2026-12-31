# Planning

How the optimizer selects recipes and how a plan becomes rows and direct-feed bands. Load this
file when you change `Optimizer`, `BlueprintSelection`, `DirectFeed` or the band search; the
layout that consumes the plan is in `layout.md`, and the cross-file constraints are in
`decisions.md`.

## Recipe identity and rates

`RecipeIndex`/`IndexedRecipe` and `OptimizationResult` KDoc own the result-local dense recipe
identity; `FactoryProduction` keeps full structural identity, so a belted copy with another
amount stays distinct. Never compare recipes from two optimizer results.

`Recipe.ignoredByProductivity` and `productivityAdjustedResult` own the productivity exemption.
The LP (`MachineCatalog.outputPerSecond`) and post-optimizer rates
(`FactoryProduction.outputPerMachine`) read the same adjustment; row and inserter rates sum these
per-material adjusted rates, never one bonus over a raw multi-material total.

## Imports, extraction and selection

`ParsedRecipe.produces` and `FactoryProduction.sourceIdentifier` own the difference between a
local import (a producer removed by selection, limit or filter) and a true interplanetary import
labelled after the landing pad or platform hub. `Category` owns the extraction/import split and
`buildable` owns which recipes may enter a blueprint; the intermediate limit and exclusions live in
`Optimizer` KDoc. A fluid the surface cannot make arrives in a barrel: `Recipe.isUnbarrel`,
`SurfaceRecipes` and `Optimizer.compute` own the lazy unbarrel loop, and rows never pipe fluids.

`RecipeGraph` and `unplannedRecipes` own the cycle guard. The intentional Gleba fruit-seed cycles
are game data documented in `resourceRecipes` (`harvestedFruit`).

## Direct feed and bands

The `blueprint/planning/band` package owns the search. Its KDoc carries the rules:

- `DirectFeed` — output rows, delivered `beltRates`, `bandOverflow`, one belted source per material
  and the belted rate formula.
- `DirectFeedModel`/`FeedLink` — production nodes, one edge per producer/consumer/material triple,
  stone/solid-fuel policies, scoring and link canonical order.
- `FeedCandidates` — maximal group growth, bounded swap, merge and the shared-product guardrail.
- `BandSearch`/`RecipeFilter` — arrangement search, cycle comparison, mixed electromagnetic
  plants, group needs and buildability.
- `BlueprintPlan`/`BlueprintSelection` — plan rows, product-lane capacity, shrink scale, imports
  from the placed rows and the target availability check.

`BlueprintPlan.rows` (`PlannedRow`/`PlannedLink`) is the single plan shape: `PlannedRow` owns the
row occurrence and internal inputs, `RowTopology` owns target-last order, and `RowPlanner`,
`rowBeltPacking` and `RowShapeSolver` own row geometry, mixed belts and band fit.

Synthetic recipes (rocket-silo launch cycles, steam conversions and spoiling recipes) are
documented in `customRecipes`, `MachineBody`/`SpoilingPlan` and `SurfaceRecipes` KDoc.

## Machine choice and fuel

`MachineCatalog.findFactory` owns category and fluid-port fit plus machine preference;
`MachineCatalog.fuelled`, `FactorySpec.fuel` and `ParsedRecipe.biochamberFuel` own fuel demand.
`Factory.chainedFluid`, `Surface.accepts` and `FactoryConfig` own the steam machines and their
surface gating.

## Traps

- **Recipe cycles are excluded by the optimizer, not by `buildable`.** `unplannedRecipes` removes
  them even when one produces the target; `FeedNode.traverse` only guards its walk, and
  `RecipeGraph.importableMaterials` applies the target exception after the removal.
- **A shared product cannot be internalized while another plan consumer needs it.**
  `FeedCandidates.internalizesSharedOutput`, `FeedLink.candidateScore` and
  `DirectFeedContext.consumerScope` keep it on the belt, including in the belted pass; a row's
  sources remain its exported belts plus the links that reach each consuming machine.
- **Plan imports come from the placed rows, not from `DirectFeedContext.included`.** `plannedSources`
  derives `BlueprintPlan.sources`, and the layout reads `sourceMaterials`; never recompute imports
  in the layout. The import rate is not reported because the laid-out rows already carry it.
- **Belt capacity is judged by delivered demand at the drawn scale, not by `rowOutputs`.** An
  underbuilt row does not shrink the plan; a product lane or a forced band over budget shrinks the
  whole plan, never one row.
- **One belt source per material.** A band's linked product is never belt output and a fully linked
  recipe gets no belted row, so its surplus cannot leave the row while the belted row covers every
  outside consumer.
- **A row is an occurrence, not a recipe index.** Structurally equal rows are separate,
  interchangeable occurrences; never add a row allocation index or collapse rows by `RecipeIndex`.
- **Direct feed keeps one node per production and one link per triple.** A path-local copy or parent
  edge would size a shared producer once per path; fluids are never links.