# Code map

Where the code lives and how the packages may depend on each other. Load this file when you need
the module map, the package edges, or are moving a file. Local behavior decisions belong in the
KDoc of the owning symbol; this file points at it.

## Project

Factorio-Optimizer is a Kotlin Multiplatform app (Gradle, Kotlin) that computes layout-optimizing
Factorio blueprints. It compiles to a React web app (JS) and a CLI (JVM) from one shared core.

## Source layout

- `src/commonMain` — shared logic, one package per domain, one-way from the vocabulary up to the
  artifact:
  - `core/model` — grid vocabulary: `Tile.kt` (`Coordinate`, `Area`, `Dimension`, `Direction`,
    `Io`), `TileGeometry.kt` (distance/compass helpers), `Material.kt` (interned material,
    registry slot, fluid flag), `IconLayer.kt`. A leaf: no project imports.
  - `util` — dependency-free helpers: `MinHeap`, `connectedComponents`, `ArrayDeque.drain`,
    `MathUtils`.
  - `game/context` — per-run registries: `MaterialRegistry` and `GameContext`; sits above
    `core.model` and below the rulebook.
  - `game/prototype` — the Factorio rulebook: `Recipe.kt` (`ParsedRecipe`, `Recipe`, `Subgroup`),
    `Factory.kt` (`Factory`, `FactorySpec`, `FactoryConfig`), `Category`, `Logistics`,
    `LogisticsCalculator`, `SpoilingChest`, `MachineFluidPorts`, `Surface`, `SurfaceRecipes`,
    `RecipeUsage` (intermediate-limit constants), `RecipePolicy` (`unplannedRecipes`, fuel and
    nutrient lookups).
  - `game/selection` — URL/CLI codecs: `Selection`, `BeltEndSelection`, `SurfaceSelection`,
    `ExcludedSelection`; only entry points and tests see it (the layout never sees a URL). Stored
    choices and their effective fallbacks are owned by `Selection`/`FactoryConfig` KDoc.
  - `game/production` — prototype dump loading: `recipeParser.kt` orchestrates it; `RecipeLoader`
    caches parsed sets per game/surface and parses caller-owned universes; `prototypeDump.kt` is the
    shared decoded dump; `RecipePrototype`, `JsonFields`, `resourceRecipes`, `customRecipes`,
    `spoilageRecipes`, `utils`, `prototypeStats`. Synthetic recipe rules live in their KDoc.
  - `optimize` — the optimizer: `Optimizer`, `RecipeGraph`, `MachineCatalog`, `LinearProgram`. It
    returns an `OptimizationResult` and never loads the dump or builds a blueprint; its limits,
    exclusions and fuel model live in `Optimizer`/`MachineCatalog` KDoc.
  - `model` — shared result models: `OptimizationResult`, `FactoryProduction`, `IndexedRecipe`,
    `ProductionMap` (dense/sparse caches), `factoryProductionComparator`. A leaf above the rulebook;
    identity/equality rules live in `IndexedRecipe`/`FactoryProduction` KDoc.
  - `blueprint` — everything that plans, lays out and prints a blueprint; `optimize` stays out of
    it.
    - `blueprint/layout` — layout kernel: `LayoutPlacer` (the one editing surface; private
      `LayoutBoard`/`TileGrid`/`RowReservations` kernel), `LayoutPlacement`, `LayoutTunnels`,
      `LayoutUnderground`, `Tunnels`, `LayoutIndex`, `BeltEnd`, `PowerPole`, `LayoutIssue`,
      `LayoutPipes`, `FluidSourcePlacement`; `entity/` holds the entity hierarchy and `validation/`
      the invariant checks.
    - `blueprint/planning` — plan reduction at the stage root (`blueprintPlan`, `plannedSources`,
      `BlueprintSelection`, `BandFitValidation`, `SpoilingPlan`); `plan/` is the shared plan
      vocabulary and budget (`BlueprintPlan`, `Planned*`, `MachineBody`, `ImportExtension`, row
      belt packing); `row/` is the row planner and topology (`RowPlanner`, `RowTopology`,
      `RowPlacement`, `RowBeltPlacement`, `FeedSides`, `RowShapeSolver`, belt reach, fluid lanes
      and inserter/interface placers); `band/` is the direct-feed band search, feed candidates,
      links, capacity shrink and recipe filter.
    - `blueprint/placing` — `route/` (weighted A* and route profiles/grid/search), `routing/`
      (implicit delivery, imports, split delivery, belt route rules, mixed turns), `plumbing/`
      (fluid feeder, lanes, drain output column, routing helpers), `special/` (path, power,
      pole bridge, material search, belt-end connector) and `compaction/` (compaction pass,
      seam grid, splices, underground spans/stretcher/merger).
    - `blueprint/printing` — `model` (`Blueprint`/`BlueprintWire`), `json` (wire encoders),
      `output` (`BlueprintString`, `FactorioUrl`, `ChestWires`), `inspection` (ASCII board/legend
      and dump). `rowLayout` and `LayoutResult` live at the `blueprint` root; see `layout.md`.
    - `blueprint/flow` — candidate material topology over finished entities (`MaterialFlow`,
      `FlowGraph`, `ConveyorFlow`, `UndergroundFlow`, `PlumbingFlow`, `InserterFlow`); the web
      preview filters and traces it.
    - `blueprint/preview` — preview data: variant keys shared by bake and view (`SpriteVariant`),
      neighbor lookup, placement fallback, catalog parser, placement boxes.
  - plus the dumped `prototypes/` resources.
- `src/jsMain` — React web UI (kotlin-wrappers: `react`, TanStack router, `emotion-react`); entry
  `js/index.kt`; `component/` holds components; `common/game/production/loadRecipe.kt` pulls dumps
  via `@JsModule`; webpack config is in `webpack.config.d/`. `BlueprintExport` draws baked sprites,
  `SpriteAssets` imports `catalog.json`, and `SpriteCatalogCoverageTest` guards catalog coverage.
  Component/tooltip conventions are in `Icon.kt` and `BlueprintExport.kt` KDoc.
- `src/jvmMain` — CLI: `jvm/CliOptimizer.kt`, argument parsing (`CliArgsParser`, `CliOptionValues`,
  `CliArguments`, `CliUsageException`), classpath recipe loader; strict option rules are in
  `parseArgs` KDoc.
- `src/commonTest` — shared kotlin-test suites run by both `jvmTest` and `jsBrowserTest`; must
  stay platform-neutral and follow the package it tests. Shared fixtures live under
  `common/fixtures`; layout/printing fixtures under `blueprint/printing/fixtures`. Test placement
  and assertion rules are in `testing.md` and the fixture/assertion KDoc.
- `src/jvmTest` / `src/jsTest` — platform-specific tests (build-output/source-tree suites, CLI
  integration, React component tests).

`commonMain` compiles to both targets: platform differences belong in target-specific
`loadRecipe.kt`/`index.kt` files (the `loadRecipe.kt` files are `expect`/`actual` pairs).
Package size budgets are in `conventions.md`; count top-level `.kt` files per directory.

## Package dependencies

Each package imports the others by name (no project wildcards; see `config/detekt/detekt.yml` for
the allowed wildcard exceptions), and a symbol no other package needs is `internal`: the compiler
rejects a cross-package use. **No test checks these edges**; keep the table deliberate and never
widen a row to make an existing edge legal. Arrows point from the vocabulary up to the assembly
root:

```
core.model < game.context < game.prototype < game.production
core.model, util, game.prototype < model < optimize < blueprint
blueprint.layout, blueprint.layout.entity, core.model < blueprint.flow
blueprint.flow < blueprint.layout.validation, blueprint.preview, the JS entry point
blueprint.layout < blueprint.placing.route, blueprint.planning.plan
blueprint.layout, blueprint.planning.plan < blueprint.planning.row,
  blueprint.placing.compaction
blueprint.planning.row < blueprint.placing.plumbing, blueprint.placing.routing
blueprint.layout.entity < blueprint.printing.model <
  blueprint.printing.{json, output, inspection}
(pulling all of the above together) < blueprint
```

`blueprint.printing.model` is the planned-blueprint leaf the encoders share; `blueprint` is the
assembly root. Only entry points and tests import `blueprint` itself (`rowLayout`, `LayoutResult`).
Optimizer results are reached through `model`; planning and `optimize` never import each other.

| package | may use | may not reach |
| --- | --- | --- |
| `core.model` | nothing | every project package |
| `util` | nothing | every project package |
| `game.context` | `core.model` | `game.prototype`, `game.production`, `model`, `optimize`, `blueprint` |
| `game.prototype` | `core.model`, `game.context` | `game.production`, `model`, `optimize`, `blueprint` |
| `game.production` | `core.model`, `game.context`, `game.prototype`, `util` | `model`, `optimize`, `blueprint` |
| `game.selection` | `blueprint.layout`, `core.model`, `game.context`, `game.prototype` | `optimize`, `model`, the dump loader |
| `model` | `core.model`, `game.prototype` | everything above |
| `optimize` | `core.model`, `game.prototype`, `model`, `util` | `game.production`, `game.selection`, `blueprint` |
| `blueprint` | `blueprint.layout`, `blueprint.layout.entity`, `blueprint.layout.validation`, `blueprint.planning.{plan,row}`, `blueprint.printing.{model,output,inspection}`, placing stages, `core.model`, `game.prototype`, `model` | `blueprint.printing.json`, `optimize` |
| `blueprint.layout` | `blueprint.layout.entity`, `core.model`, `game.prototype` | `optimize`, `blueprint`, stages above |
| `blueprint.layout.entity` | `core.model`, `game.prototype` | everything else |
| `blueprint.layout.validation` | `blueprint.layout`, `blueprint.layout.entity`, `blueprint.flow`, `core.model`, `game.prototype`, `util` | `blueprint` and above |
| `blueprint.flow` | `blueprint.layout`, `blueprint.layout.entity`, `core.model` | validation, preview, printing, placing, planning, `blueprint`, `optimize` |
| `blueprint.preview` | `blueprint.flow`, `blueprint.layout.entity`, `core.model` | validation, printing, placing, planning, `blueprint`, `optimize` |
| `blueprint.planning` | `blueprint.planning.{band,plan,row}`, `core.model`, `game.production`, `game.prototype`, `model`, `util` | `layout`, placing/printing stages |
| `blueprint.planning.plan` | `core.model`, `game.prototype`, `model` | `layout`, `blueprint` |
| `blueprint.planning.row` | `blueprint.layout`, `blueprint.layout.entity`, `blueprint.placing.route`, `blueprint.planning.plan`, `core.model`, `game.prototype`, `model`, `util` | `routing`, `blueprint` |
| `blueprint.planning.band` | `blueprint.planning`, `blueprint.planning.plan`, `core.model`, `game.prototype`, `model`, `util` | the layout |
| `blueprint.placing.route` | `blueprint.layout`, `core.model`, `util` | `routing`, `blueprint` |
| `blueprint.placing.routing` | `blueprint.layout`, `blueprint.layout.entity`, `blueprint.layout.validation`, `blueprint.placing.plumbing`, `blueprint.placing.route`, `blueprint.placing.special`, `blueprint.planning.{plan,row}`, `core.model` | `compaction`, `blueprint` |
| `blueprint.placing.plumbing` | `blueprint.layout`, `blueprint.layout.entity`, `blueprint.placing.route`, `blueprint.placing.special`, `blueprint.planning.{plan,row}`, `core.model`, `game.prototype` | `routing`, `blueprint` |
| `blueprint.placing.special` | `blueprint.layout`, `blueprint.layout.entity`, `core.model`, `game.prototype`, `util` | `routing`, `blueprint` |
| `blueprint.placing.compaction` | `blueprint.layout`, `blueprint.layout.entity`, `blueprint.layout.validation`, `blueprint.planning.plan`, `core.model` | `routing`, `blueprint` |
| `blueprint.printing.model` | `blueprint.layout.entity` | everything above |
| `blueprint.printing.json` | `blueprint.layout.entity`, `blueprint.printing.model`, `core.model`, `game.production` | **nothing may import it** (leaf writer) |
| `blueprint.printing.inspection` | `blueprint.layout`, `blueprint.layout.entity`, `core.model` | `blueprint` and above |
| `blueprint.printing.output` | `blueprint.layout.entity`, `blueprint.printing.model`, `core.model`, `game.production` | `blueprint`, `blueprint.printing.json` |

A nested package is its own unit: it may use its parent, and the parent may not use the child
unless its row says so. Resolve a package that is both a directory and a symbol prefix
(`layout`/`layout.entity`) from its full dotted name, so an edge to `…layout.entity.X` belongs to
`layout.entity`.

When the compiler rejects a symbol, the edge is missing from the table: add a package or a
dependency row deliberately.

## Traps

- **Edges stay intentional and reviewable.** The compiler (`internal`) and review enforce them;
  `ForbiddenImport` cannot express per-package edges (see `config/detekt/detekt.yml`). If an edge
  checker is ever automated, it belongs at the Gradle/build level and must read the build output,
  not a source scan; prove it by injecting the violation it should reject. Classycle, Konture and
  bespoke scanners were evaluated and rejected (wrong Java assumptions, mislabeled
  local/private/library types).
- **A moved symbol needs an explicit import at every use site.** After `git mv` and changing the
  package, let the compiler list the missing imports and fix only those, one symbol at a time;
  never rebuild an import block from a name-based scan. Move `expect`/`actual` pairs together and
  create their source-set directories too. The compiler is the arbiter: run
  `./gradlew compileKotlinJvm compileTestKotlinJvm` after every move.