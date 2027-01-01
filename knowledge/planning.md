# Planning

How the optimizer selects recipes and how a plan becomes rows and direct-feed bands. Load this
file when you change `Optimizer`, `BlueprintSelection`, `DirectFeed` or the band search; the
layout that consumes the plan is in `layout.md`, and the owning symbols' KDoc carries each rule.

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
