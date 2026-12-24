# Blueprint layout

The ordered pipeline that turns a `BlueprintPlan` into a `Blueprint`, and the
grid, routing, compaction and printing machinery it runs. Load this file when you
change a layout stage, a route, compaction, poles or the blueprint output; belt
lanes and fluid lanes are in `lanes-fluids.md`.

## Pipeline

`blueprint/planning/blueprintPlan` (`BlueprintPlan.kt`) builds the plan from the
optimizer's `OptimizationResult`; `blueprint/RowLayout.kt` builds a
`BlueprintPlan` plus a `LogisticsCalculator` into a `LayoutResult`
(`blueprint/LayoutResult.kt`), whose `blueprint()` is a
`Blueprint` (`blueprint/printing/model/Blueprint.kt`). `rowLayout(plan, logistics, beltEnd)`
runs the ordered passes — recipe rows, the product-row reservation, import preparation,
fluid lanes and source markers, solid import deliveries, produced solid deliveries,
the drain/feed lane link, the fluid drain markers, trim import prefixes, stretch underground runs,
the shared drain output column, compaction, the solid
target output connector, poles (which place their wires) — and returns a
`LayoutResult`; its `blueprint()` carries the placed `LayoutEntity`s in insertion order (the list
position plus one is the `entity_number`) and the chest-connector wires from
`blueprint/printing/output/ChestWires.kt`. The order is load-bearing: fluid lanes go
before solid belts, solid imports go before produced deliveries, the lane link
after the other routes so it can go around them, the import trim before the
underground stretch, compaction before the poles. `blueprint/layout/validation` also
requires every routed underground belt end to connect through a same-material
belt or the previous run (an output end may feed the next input directly), every
splitter to be fed on its back face, no belt to circle back into itself
(`LayoutValidationFlow.kt`), every lane claimed at a connection boundary to have
a feeder (`LayoutValidationLaneCoverage.kt`), no loader standing above a tunnel
span, and every fluid network to end at a source, a machine output or a drain
(`LayoutValidationFluid.kt`); compaction rejects a corridor that would leave an
entrance or exit orphaned (connector ends are recognized by their 2/4-tile partner
pattern). After power placement `rowLayout` also runs `validatePower` (every
powered entity in a pole supply area, every pole wired into one network), and
`LayoutValidationPorts.kt` checks that every fluid port of a plan machine holds a
pipe. Both append to the same `LayoutIssue` list.
`LayoutResult.layoutDump()` is the one read-back of a finished layout
(`LayoutDump`: placed `LayoutEntity`s plus `LayoutIssue`s, each a message with the `Area` it
blames); row-budget and target-output
failures, route failures, `validateLayout` errors and the finished layout's port/power errors share
that list, so a pre-existing error that switches compaction off is reported instead of silently
shipping an uncompacted layout. `LayoutResult.issues` exposes the same list to the web preview, which draws a red
box over every issue's area and shows the message on hover. The CLI's `--layout` renders the dump
and the `jvmTest` suites assert
on it through the `Layout` fixture in
`jvmTest/…/common/blueprint/printing/fixtures/BlueprintIntegrationFixtures.kt`, so `rowLayout`
and `LayoutResult` are `internal` and keep their accessors private.

`blueprint/flow` is the derived read model over the same finished entity list. `materialFlow`
keeps one node per covered transport tile and directed candidate edges with material, exact lane
and underground facts; invalid/foreign candidates remain visible to future validations instead of
being filtered out. The web preview filters and traces this graph for its flow curves. Shared
list-based underground pairing (`findUndergroundOutput`/`undergroundReach`) lives in
`blueprint/layout/LayoutUnderground.kt`, below flow and validation, so none of them imports the
other.

The layout is split into a small mutable kernel plus stages. The kernel is
private: `LayoutPlacer(bounds, logistics)` is the one surface a stage holds — the
tile queries, the write primitives and the entity vocabulary — so no stage can
reach the grid or keep a second copy of it. The machine rows are plain data
passed to the method that needs them (`placeImports(rows)`,
`prepareDeliveries(rows)`, `reserveTargetOutput(rows)`), so no stage holds the
row plan. The `rowLayout` function only builds and returns a `LayoutResult`. The belt-row
and fluid-lane stages are in `lanes-fluids.md`.

- `blueprint/layout/LayoutPlacer.kt` — the one editing surface over a layout and the private
  kernel behind it. The `LayoutBoard` in the same file (with `TileGrid`, parallel dense arrays over
  the fixed `Area`, indexed `x + y * width`, and `RowReservations`) holds the placed entities, the
  live extent, the reserve/place/remove primitives and the tunnel index; it is `private`, so the
  only way to a tile is the placer. The placer's `reserveRow` makes a product row a wall for
  surface routes (a crossing tunnels under it). The rectangle is fixed: the row stage plans the
  machine rows first (`planRows`, machines and their lane rows, no entities),
  `placerArea(rows)` sizes it from the machine boxes plus `BOARD_MARGIN` (twice
  `WIDE_ROUTE_MARGIN`), and `placeRows` writes the machines, inserters, band interfaces and
  lanes into it. A merge asks the placer whether its tile is free instead of keeping a set of
  planned coordinates. A write outside the rectangle is a bug, so no stage can silently pad the
  layout or move its origin; the printed layout is the entity extent, never the margin.
  The placer holds the prototype facts: every entity kind is named from
  `game.prototype.LogisticsCalculator` (belt/inserter tier, underground range,
  fluid temperatures). Single-tile entity placement lives in
  `LayoutPlacement.kt`; `LayoutTunnels.kt` owns the surface tile, the underground
  end and the tunnel, plus `tunnelPlan(material, from, to)` — the one calculation
  of a link's tiles (surface tiles and run ends, at the material's reach) — which
  `placeTunnelPlan` places and callers reuse for their fit checks, so a link is
  never computed twice.
  Runs meet end to end: an output end may feed the next run's input directly (pipes
  and belts alike), and the validator accepts that.
  The tunnel index is a dense `ByteArray` in `Tunnels.kt` (four axis/kind bits per tile);
  `hasTunnel`/`markTunnel`/`markTunnels`/`clearTunnels` are placer members, and
  `LayoutUnderground.kt` holds the run output lookup, the reach and `rebuildTunnels`. Marking and
  checking take a `pipe` boolean, never a prototype name. `LayoutPipes.kt` holds the
  one pipe-tile rule, `canPlacePipes` (the tile is free and no placed pipe beside
  it carries another fluid — touching pipes merge in Factorio), which the lane
  placer and the routed target-output feed share; `touchesForeign` is its neighbor test and
  `Plumbing.joinsAt` reads a pipe-to-ground end's single mouth
  (`PipeToGroundEntity.mouth`), so a pipe beside a foreign end's closed side does
  not count as a merge. `FluidSourcePlacement.kt` owns the fluid marker block
  (`fluidSourceTiles`, `placeFluidSource`) and its link; a tile merely
  *reserved* is not a pipe yet; the routed feed
  rejects any reserved tile itself (`LayoutPlacer.pipeAllowed` in
  `blueprint/placing/plumbing/FluidRouting.kt`). `reserve(…, approach =
  true)` marks the tile a solid feed's belt takes from (`feed - heading.step`) for that
  feed's material without blocking its own route; `reservedMaterialAt` reads it, and
  `BeltRouteRules` lets only that material use it.
- `blueprint/placing/route/LayoutRouter.kt` — the belt/pipe profiles and the routing entry points;
  `blueprint/placing/route/RouteProfile.kt` groups the costs (`RouteCosts`) and tunnel rules (`TunnelRules`) with
  the `RouteRequest`, and `blueprint/placing/route/RouteSearch.kt` owns the weighted A* frontier and node
  expansion; a `RouteNode` keeps the tile as two ints plus the heading and remaining straight run,
  and `RouteGrid` stores the search's scores and predecessors densely over its fixed box, so a node
  lookup is index arithmetic rather than a hash. The belt profile prices a bend above a straight tile and a tunnel entry at seven tiles
  (`RouteCosts.turnCost`/`tunnelEntry`), so a route runs straight and rounds a belt row instead of
  tunneling under it; a long crossing still tunnels. The search region is everything placed plus
  `ROUTE_MARGIN` (3) tiles on the north, south and east side and the fixed `ROUTE_WEST_BOUND` on the
  west — the import feed column (`IMPORT_FEED` in `blueprint/layout/LayoutPlacer.kt`), which bounds
  belts and pipes alike; the north bound is floored at row 0, so even the wide retry never places a
  route above the top row. The east and south bounds are clipped at the placer's fixed rectangle, so
  a route can never leave it even after the live extent has grown. A start outside that region is
  rejected rather than allowed to widen the box: it means the caller handed over a tile the layout
  never placed. Every route starts on a
  free tile it owns — the fluid path at a marker source, a free tile beside a lane tail, the
  splitter branch at the exit — so it may begin with an underground run; an occupied start is
  rejected and recorded as a layout issue, not routed. `LayoutRouter` retries
  with `WIDE_ROUTE_MARGIN` only when that box has no route, and records the retry in the layout's
  failures.
- `blueprint/placing/special/PathPlacer.kt` — `placePath` and the tile roles for plain and
  underground runs; shared by belt and pipe routes. `placePath` rejects a belt path that uses one
  tile twice (`pathConflicts`, the tiles are returned and nothing is placed) and lets the caller
  re-route; a pipe may revisit a tile, which is a junction. It is the shared
  helper `routing` reaches (the `special` edge in the package dependency table).
  `directionBetween` is the compass helper on the model (`core/model/Tile.kt`).
- `blueprint/placing/compaction/UndergroundStretcher.kt` — grows underground runs along their own
  straight surface run; its `RunGrowth` owns one run's budget, swallow rule and
  end sharing. It first calls `UndergroundMerger` (`UndergroundMerger.kt`) on the whole straight lane,
  which re-lays the tunneled span of one material/direction as the fewest runs that keep every
  foreign tile buried and surfaces the rest, across plain belts/pipes between the runs too. The
  merge is one decision per lane and every merged run is at its reach, so the following stretch
  cannot undo it; the merge is skipped when compaction is skipped (`rowLayout` passes
  `merge = canOptimize`). `RunGrowth` never swallows a machine port or a belt tile an inserter takes
  from or drops onto, so a run cannot strand a row inserter or a pipe off its machine, and an end
  the inserter or port already takes from stays put instead of moving away from it. The
  ports are re-derived from the settled board (the plain pipes that touch a machine),
  not kept as coordinates, so a corridor shift cannot leave a stale tile; it grows only where a
  same-material full belt (or, at an exit, a splitter) still faces into the run past the swallowed
  tile, so a moved entrance or exit keeps its feeder or lane.
- `blueprint/planning/row/RowTopology.kt` — the target-last row topology. It builds the
  producer graph from each row's external solid inputs (`rowInputs` minus
  `fullyInternalInputs`) and `BlueprintPlan.producerOf`, roots it at the target, keeps every branch
  contiguous and puts all of them north of the target, largest branch nearest it. The target is
  always the southmost row and its product always exits south; rows disconnected from the target go
  above it too. That shape lets a vertically mirrored copy meet the original product row at the
  layout's southern edge. It owns the `RowUnit(index, row, side)` order, the preferred input and
  output sides and the topology-aware test; its `FeedSides` gives every material one feed side and
  the product side opposite it (`lanes-fluids.md`). Graph nodes are plan-row positions, so
  structurally equal rows stay distinct occurrences.
- `blueprint/planning/row/RowPlanner.kt` — delegates to `RowTopology`, exposes the `RowUnit` order,
  the side queries and `feedDirection`/`productDirection`, and owns `planRows` plus the pure row
  geometry (`FixedBeltLocation`, `placerArea`, the row constants). A row is a band as tall as its
  tallest machine, with every `PlacedMachine` on its own row inside it; `RowBelt.slot` says which of
  the two fixed rows beside the band a belt takes, `MachineInserterPlacer` stands a machine's
  inserters on the row it reaches and gives each the set of belt materials the recipe moves there;
  an output belt inserter of a recipe with more than one solid result also gets an inserter filter
  for its belt's material, while single-solid recipes leave the filter empty so blueprints stay
  unchanged. Each solid result is its own output belt group and its belt-end connector label names
  the material. `BandInterfacePlacer` puts a link's inserters on the free rows between the two bodies
  (one material each, as do the belt-end connector's) and adds no filter: the receiving machine
  accepts only its recipe's ingredients. `LayoutValidationInserter` checks every material in an
  inserter's set against its source and drop, and every filter against the inserter's materials.
- `blueprint/placing/compaction/CompactionPass.kt` — the seam-compaction loop; it re-stretches the
  underground runs after each corridor and shifts the import pins and bounds. A
  candidate that fails only after the stretch is ruled out by its seam path and the
  loop tries the next corridor instead of aborting. The solid and fluid import
  markers, their links and the lane head are pinned
  (`ImportExtension.pinnedImportTiles`, passed to `nextCompaction` as `pinned`),
  so compaction moves them as one column. Only a vertical corridor gets pins, and only
  it moves the pins and `poleWestBound`: a horizontal corridor shifts rows, so its y
  shift must never touch the pole's x bound. The pass builds one `LayoutIndex` for both
  orientations and alternates the axis after every applied corridor, falling back to the
  other when the preferred one has none.
- `blueprint/placing/compaction/LayoutCompaction.kt` — seam compaction over a `LayoutIndex`;
  `SeamGrid.kt` owns the removable-run grid and its `SeamSearch` dynamic program; `SeamSplices.kt`
  holds the belt splice rule (`beltCuttable`): both sides of the cut continue it, it is a corner, or
  a same-material tunnel output behind it takes over a feed into a belt, splitter or the next run's
  input, and the last belt before a splitter or an input is a splice when the belt behind it feeds;
  `CorridorShift` (in `LayoutCompaction.kt`) cuts one corridor and moves the far side; `shrinks`
  compares the candidate's `layoutExtent`, never a second tile grid. `UndergroundSpans.kt` walls off
  a tunnel's span when the seam runs along it, so both ends stay on the same side.
- `blueprint/placing/special/PowerPlacer.kt` — pole coverage and pole-wire neighbours over the
  final geometry. The pole comes from `PowerPole.forSelection`: none in space, the small pole for
  an early-game assembling machine 1 on Nauvis, the medium pole otherwise. A burner machine is
  unpowered (`MachineEntity.isPowered` follows `Factory.needsPower`), so a furnace or biochamber
  row gets poles only for its inserters. When no free tile is in reach it buries a belt under the
  pole (see the trap below); when two pole clusters are farther apart than one wire reach,
  `blueprint/placing/special/PoleBridge.kt` bridges them over free tiles (see the trap below);
  `rowLayout` stretches the underground runs once more after this pass.
- `blueprint/placing/special/BeltEndConnector.kt` — the label, infinity-chest and chest belt ends,
  their connector width/offset, and the chest circuit wires.
- `blueprint/placing/routing/DeliveryRouter.kt` — routes the solid imports first and the produced
  deliveries afterwards, and places an output connector for every solid sink
  (`BlueprintPlan.solidSinks`: the solid target plus every unconsumed solid belt material, each
  row's output belt if several rows export the same by-product; reporting a sink without a product
  belt instead of silently skipping it); `reserveTargetOutput` reserves each sink's product row from the placed
  belt east before any route, and a drain lane reserves its row east of the tail when its outlet
  is recorded, so a feed may go around a row's west side but must tunnel to cross it.
  `placeTargetOutput` runs after compaction, joins the fluid drain column found from the block's
  own markers (`drainColumnWest`; the cheat sink's own tile is the product loader's column, and
  without a drain the connector is the eastmost entity, with multi-sink plans leaving a landing
  tile east of the layout), and routes each sink belt last with its half lane (a crossing belt is
  tunneled under), all connectors sharing one output column so they never shift each other east
  incrementally. It first pulls the sink belt back out of the connector's column, because
  compaction may splice its last tile there. A belt still east of the finished connector is a
  failure; `blueprint/placing/plumbing/FluidOutputColumn.kt` runs after
  the routes and before compaction, putting every fluid drain marker on one shared column that starts at the layout's
  last tile and is free on every drain row, and routing a drain whose straight run is blocked;
  `DeliveryPreparation` reserves the sinks and sources (imports first) and each sink's approach
  tile for its material; a mixed input belt contributes two sinks (its straight feeder and its
  turn feeder: a produced feeder on an outer lane feeds the merge from its open side, while an
  import or an inner lane U-turns and enters the turn head-on from beyond it) and pins
  the U-turn group. Every import marker ends one tile before `IMPORT_FEED` in
  `blueprint/layout/LayoutPlacer.kt` (10 tiles west of `FIRST_MACHINE_X`, the first machine column)
  and reaches west by its own size, so the marker design only changes the west extent and the belt
  always starts on the same feed column. A belt route may not use a tile west of that feed column,
  so a route never enters a marker. A delivery is re-searched with the tiles blocked when its path uses a
  belt tile twice. `SplitDeliveryRouter` inserts the branch splitters,
  `DeliveryNetworks` remembers the produced trunks and `BeltRouteRules` is the
  belt-tile predicate shared by both routes; it never side-loads a mixed or
  half-lane belt and keeps foreign belts off another feed's approach tile.
  `blueprint/placing/routing/FluidFeedLinker.kt` links a trimmed
  fluid marker to its lane head.
- `rowLayout` keeps the ordered pipeline and returns one `LayoutResult`, whose `blueprint()` and
  `layoutDump()` read the same entity list; the
  `planRows`/`placeRows`, `ImportExtension`, `FluidFeeder`, `FluidOutputColumn`, `ImportTrimmer` and
  `CompactionPass` stages own the rest.

`common/util/Graph.kt` holds `connectedComponents`, used by pole wiring and the layout
test fixtures instead of a per-suite breadth-first walk. `common/util/MathUtils.kt`
holds the generic `countVectors` and `greatestCommonDivisor` the band search uses,
plus `snapToWhole`/`epsilonCeil` for whole inserter counts.

## Belt ends and printing

A solid belt's end is a `BeltEnd` (`blueprint/layout/BeltEnd.kt`): the constant-combinator
label (default), the infinity chest, or a chest the inserters feed
(`buffer`/`storage`/`wooden`/`steel`). `placeSolidConnector` places it, anchored on
the tile east of its strip (`right`), so `BeltEndConnector.width` and that one
anchor keep the routing corridors, the trimmer and the fluid marker aligned; a
fluid belt always keeps the combinator/pipe label. `blueprint/printing/json/BlueprintJson.kt` writes the
blueprint envelope (`version`, `label`, `icons`, `entities`, top-level `wires`). The icon strip holds up to
four entries: the target (a `fluid` signal when it is a fluid), the factory that builds it, and
the placed belt and inserter; a fluid-only plan therefore omits unused logistics;
`blueprint/printing/json/BlueprintEntityJson.kt` writes each placed `LayoutEntity` directly
(position, `direction`, `recipe`, `type`, `neighbours` and `control_behavior`), and
`BlueprintSettingsJson.kt` writes its settings (`request_filters`, `bar`, `mirror`,
`infinity_settings`, and an inserter's `filters` array of
`{index, name, quality: "normal"}` entries only when the inserter has a filter); together they are
the only place that knows the domain-to-wire mapping, and their `when`s list every `LayoutEntity`
type so a new one fails to compile.
An infinity pipe writes
`infinity_settings` only as a source; a sink is unfiltered and writes none, so
the game deletes whatever reaches it. Every item name the JSON writes comes from
`Material.prototypeName`, so a pseudo plan material is emitted as the real item it stands
for (the biochamber's pseudo nutrient fuel writes `nutrients`). See
`BeltEndConnector.kt` for the geometry and `## Traps` below for the wire and pole traps.

## Tests

The layout suites under `src/jvmTest/…/blueprint/printing` are grouped by
scenario (layout, import, fluid, band, belt end, power, serialization);
`LaneLoadTest`, `BeltRowsTest`, `BeltRowLimitTest` and the
`aSixInputRowMixesThreeInputPairs` / `producedInputsPairOnBothFeedSides` cases pin
the mixed-belt budget and merge; `BlueprintLayoutSnapshotTest` hashes the
serialized JSON of representative plans, including `wideLayoutIsStable`'s
six-input row, so any geometry, entity-order or wire-format change is deliberate.
Run `find src/jvmTest -name '*Blueprint*Test.kt'` for the current list instead of
trusting this paragraph. The `./gradlew check` gate is described in
`conventions.md`.

## Traps

- **Editors validate the blueprint envelope more strictly than the game.** The game imports a
  blueprint without `version`, but the JSON schemas editors use require it, so
  `Blueprint.toJson()` always writes the packed rules version from
  `commonMain/resources/prototypes/version.json` (generated from the dump logs). Do not drop it
  to shorten the string.
- **Do not expose the tile grid again.** `LayoutBoard` is private in `LayoutPlacer.kt`, and the
  placer is the only way in: new stages take the placer, never a board, a `TileGrid` or a second
  grid copy. The placer also owns the prototype facts — the selected belt/inserter, its underground
  range and fluid temperatures from `LogisticsCalculator` — so a placement helper takes the placer,
  not a board-level config value. The tunnel index stores the belt/pipe kind as a boolean; pass
  `material.isFluid`, never a prototype name, to `hasTunnel`/`markTunnel`.
- **Rollback must restore reservations, not just entities.** `LayoutPlacer.replaceAll` intentionally
  drops per-tile reservations when compaction applies shifted entities. Failed trim, link, merge and
  compaction attempts use `LayoutPlacer.snapshot`/`restore`, which also restores approach materials
  and row reservations; otherwise later routes can cross tiles reserved by `prepareDeliveries`.
  Evidence: `aFailedTrimRestoresTileReservations`,
  `restoringASnapshotRestoresTileAndRowReservations`.
- **One failure skips the import trim and compaction.** `rowLayout` keeps a failing layout in the
  coordinates its issues were found in, because the trim and the compaction move the tiles the issue
  areas name. Each gate (`importTrimmer.trim`, both `UndergroundStretcher.stretchAll` merges,
  `compactionPass.compact`) reads `failures.isEmpty()` at its own point in the pipeline, not a
  snapshot frozen earlier: `outputColumn.place()` and `placeTargetOutput()` can append failures
  after an earlier gate passed, and a frozen `canOptimize` would let compaction move the tiles a
  just-recorded issue names. A report-only fluid failure (a missing lane, a blocked fluid output)
  therefore ships an untrimmed, uncompacted blueprint even though the rest of the layout is fine;
  the 24/min electrolyte row is the current case.
- **A belt tile faces the tile it turns into, so a route must not judge its arrival
  direction.** `BeltRouteRules` used to reject a tile that would side-load a foreign
  belt in the direction it arrived from; at a corner that is not the belt's facing, so
  the reported logistic-science circuit feed jogged two tiles (and turned twice) at the
  row edge before its feed, because a belt of the next row sat under the arrival
  direction. A route only uses free tiles and its belt faces the next route tile, so
  that side-load check never fires correctly; it is gone (keep
  `aCornerMayTurnOverAForeignBeltItDoesNotFeed`). The reserved-feed approach check in
  the same class still reads the arrival direction: the advanced-circuit layout needs
  it to tunnel its circuit feed, so do not "fix" it without re-pinning that layout.
  See `BeltRouteRules`.
- **The machine rows start at `FIRST_MACHINE_X` (32), not at the import feed column.** They sit ten
  columns east of `IMPORT_FEED` (22); that corridor holds the import connectors, their feed belts
  and a mixed lane's merge, so it must hold the widest connector (five tiles for a chest), the
  merge column at `FIRST_MACHINE_X - EAST_MERGE_OFFSET` and that merge's approach tile, which puts
  its floor at eight. `ImportTrimmer` moves every connector to the furthest west column that still
  has a straight east feed and removes the straight feed prefix, so the finished layout begins at
  the connector, not here. Tests that pin absolute tiles read the `internal` constants, not a
  literal. Every import marker ends one tile before `IMPORT_FEED` and reaches west by its own size,
  so a marker design changes only the west extent of the blueprint; the routed belt starts on the
  same feed column and has the same length for every design. Because `RouteSearch` never steps west
  of `IMPORT_FEED`, a generic routing test places its tiles from that column on.
- **Every placed tile keeps a non-negative column and row.** `planRows` starts
  `NORTH_MARGIN` rows south, so the north lanes, the fluid lanes and the route margin stay on
  non-negative rows instead of at `-3`; `RouteSearch` clamps its north bound at row zero for the
  same reason, and compaction only removes corridors inside the placed bounds, so it preserves the
  origin. `FIRST_MACHINE_X` (32) keeps the machine rows east of the import corridor, so the
  markers, their five-tile chest reach included, stay east of column zero. The placer's fixed
  rectangle starts at the origin, so a tile with a negative column or row is outside it and a write
  there is rejected; a unit test that needs negative coordinates declares its own `Area` around
  them. `assertNonNegativeOrigin` runs on the real plans, the cheat plans and every chest marker
  design in the integration tables, and `LayoutOriginTest` covers the fixture plans.
- **Out-of-board queries look empty, so placement searches must clip before writing.** `entityAt`
  returns null outside the fixed rectangle and `isFree` is therefore true there; an unclipped
  marker, column or pole search can select a tile whose reserve/place then throws. Clip both axes
  and the complete entity footprint to `placer.bounds`, and record a `LayoutIssue` when no candidate
  fits (power uses the final `validatePower`). Evidence:
  `aMarkerSearchAtTheBoardEdgeReportsInsteadOfThrowing`,
  `anOutputColumnSearchAtTheBoardEdgeReportsInsteadOfThrowing` and
  `aPoleSearchAtTheBoardEdgeReportsInsteadOfThrowing`.
- **A route must not need the wide search box.** `RouteSearch` searches north, south and east only
  `ROUTE_MARGIN` (3) tiles past everything placed — one ring lane for the route and one for its turn.
  `LayoutRouter.routeWide` retries with `WIDE_ROUTE_MARGIN` (24) and still appends
  `route … needed the wide search box` to `failures`, so a layout that depends on the room fails every
  suite that asserts `failures` empty. Recognize it by that message; fix it by re-routing, not by
  widening the compact box without re-pinning the layouts. See `WIDE_ROUTE_MARGIN`
  (`RouteSearch.kt`).
- **The underground stretcher must not swallow a belt an inserter takes from or drops
  onto, and must not move an end it takes from.** Only fluid ports were protected, so a run could
  grow under the last lane tiles of a row and leave an inserter facing nothing; `inserterTiles` now
  protects the one- or two-tile pickup/drop positions. The same set guards the run's own ends: an
  underground input or output an inserter picks from is a valid source, so growing that end away
  would leave the pickup on the empty tunnel span. Evidence: `utility-science-pack`'s
  low-density-structure row after the electric-engine band split
  (`UndergroundStretcherTest`, `realBlueprintsAreValid`), and the oil-refinery row whose
  pole-buried run moved an input out from under its inserter.
- **A pole can bury the last belt of the layout, so the stretcher runs again after power.** When no
  free tile is in reach, `PowerPlacer.tunnelBeltUnderPole` turns a plain belt into a one-tile
  underground run under the pole. That happens after compaction's last stretch, so `rowLayout`
  stretches once more after `PowerPlacer.place()`. Without it the reported express-splitter layout
  left `output (38,26) can still grow forward`. Evidence: `realBlueprintsAreValid`.
- **Compaction can orphan a tunnel entrance by removing its feeding turn.** A
  horizontal corridor removes a plain belt in one column but not the next (the
  tunnel end is a wall), so the entrance slides onto the row of a belt that used to
  feed it sideways; the layout still has zero feed failures and the old "back tile
  is occupied" check passes. Recognize it by a tunnel input whose back tile is
  empty, a foreign belt, or a belt not facing into the run — and by a route that was
  valid before compaction. Evidence: the reported uranium-rounds URL had
  `(38,42) EAST -> (39,42) SOUTH -> (39,43) INPUT SOUTH` before compaction and
  `(38,17) EAST | (39,17) INPUT SOUTH` after it. `validateLayout` now rejects it. A
  post-stretch failure must also rule out that seam and continue, not abort the pass:
  the `0.3` uranium variant kept a 13-tile straight piercing belt until the retry was
  added. See `LayoutValidationUnderground.kt`.
- **Compaction can splice the product belt onto the output connector's column.** A vertical seam
  may cut the product belt's last tile and move the drain column west until the belt occupies the
  connector's tunnel tile; the connector is placed after compaction, so no `validateLayout` run
  sees the collision and the finished blueprint reports `overlap`. `placeTargetOutput` pulls the
  target's belt back to the tile before the connector column first. Evidence:
  `theProductBeltIsPulledBackFromTheConnectorColumn` and the Aquilo cryogenic-science-pack
  benchmark sweep (`75,17`).
- **A corner belt is removable when the belt behind it feeds it straight into a
  perpendicular same-material lane.** The splice rule only accepted a belt with the
  same direction and material on both sides, so the last belt of a feeder before its
  turn blocked the corridor that would have pulled its lane up a row. Dropping the
  corner and shifting the lane up leaves the feeder side-loading the lane, which
  `validateLayout` accepts as a same-material turn. The perpendicular lane is never
  itself in the corridor (it is not removable), so the corner is always at the
  corridor's far or near edge and the shift lands the lane next to the feeder.
  Evidence: `aCornerBeltIsDroppedAndItsFeederSideLoadsTheLane`,
  `theReportedLogisticScienceUrlCompacts`.
- **Underground pairing has one rule for placement, validation and flow.** `pairedUndergroundOutput`
  allows adjacent pipe ends, but belt ends keep one buried tile and must match material and exact
  `LaneLoad`; the stretcher and merger inherit the placer's lookup. Run growth checks the candidate
  new end, not the current one, for an existing same-axis tunnel of the same kind. Evidence:
  `adjacentPipeEndsPairInPlacementAndValidation`,
  `undergroundEndsWithDifferentLaneLoadsDoNotPair`,
  `aRunDoesNotGrowOntoAnExistingTunnelSpan`.
- **A grown underground run must leave a belt or splitter of its own material beyond the tile it
  swallows.** `UndergroundStretcher.RunGrowth` grows a run by swallowing plain same-material belts,
  so a moved entrance is fed by the belt past the swallowed one and a moved exit pours into the lane
  past it. Checking only that *something* stands there is not enough: the reported rocket-silo layout
  let a copper-cable run swallow the corner belt of its split branch, and the entrance slid onto a
  tile whose east neighbor was a concrete belt, so `validateLayout` reported the entrance as unfed
  and compaction stayed off. Require a same-material full belt facing into the run (`continues`); a
  foreign belt, or no belt at all, stops the growth. A splitter facing into the run counts for the
  run's **exit** only (its back takes the moved exit's load). It must not feed a moved entrance:
  the splitter's output would then feed one side of a tunnel end directly, which
  `assertSplittersOnlyFeedSurface` rejects. Evidence: `aRunDoesNotMoveItsEntranceOntoAForeignFeed`,
  `aRunDoesNotGrowItsExitIntoAForeignLane`, `aRunGrowsItsExitIntoASplitter`,
  `realBlueprintsAreValid` (the processing-unit splitter), `theReportedRocketSiloUrlCompacts`.
- **A tunnel output behind a belt takes over its feed, so that belt is a splice.** `beltCuttable`
  used to require a plain belt on both sides, which left the reported stacked logistic-science
  layout's iron-plate belt at `(24,32)` in place: its north neighbor is a splitter and its south
  neighbor is the tunnel output at `(24,33)`, so neither the straight nor the corner rule applied and
  the row never compacted (64 rows). A same-material output facing the same direction lands on the
  removed belt's tile and pours into the same straight consumer — a splitter included — so the belt
  is redundant. The stretcher and the seam are complementary: `continues` also accepts the splitter,
  so a run can grow its exit onto the belt's tile first (freeing the row below); the seam still works
  when the run is at its reach. Evidence:
  `aBeltBeforeATunnelOutputIsDroppedWhenTheOutputFeedsItsSplitter`,
  `aTunnelOutputOnlyReplacesABeltOfItsOwnMaterial`,
  `theReportedStackedLogisticScienceUrlCompactsItsTunnelExitRow`.
- **A belt between a tunnel output and the next run's input is a splice, and so is the last belt
  before a splitter.** The satellite layout kept its row 69 because the battery and LDS lanes are
  `output → belt → input`: the output can feed the next entrance directly, which `validateLayout`
  already accepts, but `beltCuttable` only took a plain belt or a splitter ahead. Dropping the belt
  also makes the entrance land directly under the exit. Separately, a plain feeder behind the last
  belt before a splitter can feed that splitter on its back after the shift, so that belt is
  redundant too; the rule needed a real feeder behind (no `null`), because a belt with nothing behind
  it was never feeding the splitter. Evidence:
  `aBeltBetweenATunnelOutputAndTheNextInputIsDropped`,
  `aNextRunInputMustCarryTheTunnelOutputsMaterial`,
  `aBeltBeforeASplitterIsDroppedWhenItsFeederContinues`.
- **Two max-reach runs that meet end to end cannot be merged by growing them, so the lane is
  re-laid once.** The splice above left the original satellite battery/LDS lanes as
  `output 66 → input 67` with both runs at the fast belt's reach (7). The stretcher has no budget
  left, and a corridor cannot remove the end tiles, so rows 66/67 stayed. `UndergroundMerger` now
  re-lays the whole chain: it keeps every tile a foreign entity stands on strictly inside a run,
  places the fewest reach-sized runs centred on them, and surfaces the free outer tiles. The
  original satellite lane became one run `63→70` per column plus surface belts at 59–62 and 71–74;
  the freed rows 66/67 then compacted away (92→90 rows) and the four ends per column became two.
  The merge must stay one decision per lane, before the stretch: doing it per run, after stretching,
  makes the two steps undo each other. Evidence: `UndergroundMergerTest`.
- **A buried entrance does not feed the tile it faces.** `validateMaterials`
  treated every conveyor as feeding the tile ahead, so an underground belt input
  looked like it side-loaded a belt standing above its tunnel span. In the reported
  fusion-reactor URL the entrance at `(67,82)` "side-loaded" the plastic belt at
  `(68,82)`; the game keeps them independent. Do not re-add the entrance to
  `checkAhead`, and skip it in the side-load neighbor loop: it dives instead of
  feeding the tile it faces. The router needs the same rule:
  `BeltRouteRules.sideLoaded` casts any `ConveyorEntity`, which includes
  `UndergroundBeltEntity` (`BeltLikeEntity`), so a buried LDS entrance below the
  product connector's feed tile refused the whole product route
  (`utility-science-pack … to … (no route)`) although the tile was free. An
  underground **output** does surface and pour onto the next tile, so only an
  input end is exempt. Evidence: `aBuriedEntranceDoesNotFeedTheBeltAboveItsRun`,
  `aBuriedEntranceDoesNotBlockARouteOverItsRun`,
  `theReportedUtilityScienceUrlKeepsTheProductRowClear`,
  `theReportedFusionReactorUrlCompacts`.
- **A splitter only takes items on its back, and a belt that pours into a route
  tile closes a circle.** The reported fusion-reactor layout inserted a circuit
  splitter on the tile where the trunk turned, so the trunk fed its side and the
  branch started with no input; its plastic trunk also descended one tile beside
  the LDS lane's dead end, absorbed that lane, and the lane ran back around the
  splitter into the trunk. `SplitDeliveryRouter` now needs a straight same-material
  feeder behind a splitter candidate (`fedStraight`), and
  `BeltRouteRules.sideLoaded` rejects any belt pouring into a route tile, not only
  a foreign one. `validateBeltFlow` (`LayoutValidationFlow.kt`) reports `splitter
  at … has no input` and `<material> belt loops back at …`; the circle report
  names one tile per circle and ignores a belt merely downstream of it. Evidence:
  `aSplitterWithoutABeltOnItsBackIsReported`,
  `aBeltCircleIsReportedOnceAtItsFirstTile`,
  `theReportedFusionReactorUrlCompacts`. See `LayoutValidationFlow.kt`.
- **A split route's start tile never goes through `BeltRouteRules.allowed`.** The route search only
  judges tiles it expands to; `SplitDeliveryRouter` starts the branch on the splitter's exit, so a
  foreign belt already pouring into that tile was missed and the branch side-loaded it. The reported
  stacked logistic-science layout hit this at `(37,24)`: a splitter's output fed a belt the mixed
  lane also poured into. `sideLoadedByForeign` now checks the exit (and the splitter's own tiles are
  ignored) before a candidate is accepted. A branch may start straight into a tunnel: the splitter
  feeds the exit straight on, and the test invariant only rejects a turned input. Evidence:
  `realBlueprintsAreValid` (processing-unit), `aBeltMayStartWithATunnelWhenTheTileAheadIsBlocked`,
  `aSplitterMayFeedATunnelStraightOn`.
- **A splitter takes items on both back tiles, so a foreign feeder on the second one merges.**
  `SplitDeliveryRouter.splitCandidates` only checked the trunk's back tile (`fedStraight`) and the
  candidate's side and exit tiles, never the splitter's other input tile. The reported
  express-splitter layout (both belt lanes, full production graph) put a splitter on the
  electronic-circuit trunk with the copper-plate belt feeding its second input at `(59,116)`, so
  `validateLayout` reported `copper-plate runs into electronic-circuit` and compaction stayed off.
  A candidate now rejects any foreign belt pouring into either splitter tile. Evidence:
  `theReportedExpressSplitterUrlKeepsForeignBeltsOffItsSplitters`, `realBlueprintsAreValid`.
- **`Coordinate`'s generated hash collided on grid diagonals.** The data-class hash
  `31 * x + y` gives `(x, y)` and `(x + 1, y - 31)` the same value, so the grid-keyed
  maps grew long chains and treeified. `Coordinate` now hashes with a prime
  multiplier that is injective over a 65536-tile blueprint. A walk that consumes the
  axes directly (`LayoutIndex`'s fill, `CorridorShift.sideOf`) uses
  `Area.forEachTile` and allocates no `Coordinate` per tile; a walk that keys a map
  by tile keeps the iterator, because it has to build the coordinate anyway.
  `BlueprintBenchmarkTest` ran at 120.0 s against 124.4 s unchanged, three
  interleaved runs each. Evidence: `theGeneratedDiagonalCollisionIsGone`,
  `distinctCoordinatesHashDistinctly`, `forEachTileVisitsTheTilesInIteratorOrder`.
- **The nearest split points can all be walled off, so the split must be searched further.** `deliver`
  routes only the `SPLIT_CANDIDATES` (12) nearest candidates, because a belt is normally split beside
  its sink. A row that takes a produced material from the *other* side of the trunk puts its lane
  between the trunk and the sink: the Vulcanus rocket-silo's rate-scaled lanes pair its inputs into
  mixed belts, the rows between the pipe trunk and the silo walled off every one of the nearest
  twelve split points, and the feed was reported `pipe to … (no split)`. The failed layout then
  skipped compaction and drew 275 rows instead of 128. `deliver` retries with the remaining
  candidates when the first batch cannot route any split. Evidence:
  `theVulcanusRocketSiloSplitsThePipeFurtherDownItsBelt`. See `SplitDeliveryRouter`.
- **A seam must not run along an underground run's span.** `SeamSearch` prices only the one tile
  the seam passes through per column, not the `width` tiles the corridor removes, so a winding
  seam that dips past a tunnel output can look cheaper than the straight one. The reported
  express-splitter layout slipped under the plastic-bar exit at `(65,71)`, cut the span
  `(59..64,71)`, and moved the entrance at `(58,71)` but not the exit; `validateLayout` reported
  `unpaired plastic-bar underground`, and the rejected seam's own tiles then blocked the straight
  row-63 corridor, leaving the six empty rows in place. `parallelUndergroundSpans` now treats a
  span the seam runs *along* as a wall, so the seam must stay above or below the run and both ends
  move together. A run across the seam stays cuttable: shortening a tunnel still pairs.
  Evidence: `aSeamDoesNotCutThroughAParallelUndergroundSpan`,
  `theReportedExpressSplitterUrlCompactsItsEmptyBand`.
- **A `-1` sentinel in the seam grid is an offset, not a coordinate.** `SeamGrid`'s run ends and
  `SeamSearch`'s tables use `-1` for "not removable"/"unreachable", but a secondary coordinate may
  itself be `-1`, so the arrays store `secondary - secondaryRange.first`. An absolute `-1` looked
  like a missing run and hid a whole edge column. Evidence:
  `aRunThatStartsAtNegativeOneIsNotTheNoRunSentinel`.
- **Compaction is all-or-nothing on the whole layout.** `CompactionPass` accepts a
  corridor only when `validateLayout(candidate).isEmpty()`; a single pre-existing
  error anywhere rejects every candidate and the pass returns after its first
  iteration, leaving the layout uncompacted. The two reported URLs had exactly that:
  the fusion plan's false entrance side-load and the utility plan's dangling pipe
  left them at 78x184 and 72x131. `rowLayout` now appends `validateLayout` errors to
  the layout's failures, so a silently disabled compaction is visible instead of
  looking like "the layout is just big". Fix the pre-existing error; do not relax
  the gate to an error-count or error-kind comparison. Evidence:
  `theReportedFusionReactorUrlCompacts`, `theReportedUtilityScienceUrlCompacts`.
- **A belt route must stay a simple path; a revisit loses the belt already placed there.** A
  pipe route landed at `(55,124)`, was forced one surface tile west, then reversed onto the
  landing to dive east; a belt route looped four tiles around a 2×2 block to get from a westward
  tunnel landing back into a southbound lane. `PathPlacer.roles` keys one entity per tile, so the
  second use overwrote the first run's belt, leaving either an entrance without a feeder or an
  exit that empties onto the next entrance. `RouteSearch` refuses the direct reverse onto the
  landing, `PathPlacer.pathConflicts` rejects any belt path that uses a tile twice (nothing is
  placed), and `DeliveryRouter` re-searches with those tiles blocked. Pipes are exempt: a pipe tile
  is a junction. Evidence: `aPipeRouteDoesNotDoubleBackOntoItsLanding`,
  `aBeltPathThatRevisitsATileIsRejected`, `theReportedRocketSiloUrlCompacts`. See
  `PathPlacer.pathConflicts`.
- **A feed's approach tile is part of the feed.** A sink reserves its feed tile, but its belt
  takes its items from the tile behind (`feed - heading.step`); when a produced trunk already
  ran south on that tile, the copper-cable lane could never be fed (`copper-cable to … (no
  route)`). `DeliveryPreparation` reserves the approach tile for the feed's material,
  `BeltRouteRules` admits it for that material only and refuses a foreign belt that would pour
  into it. Evidence: `aForeignRouteMayNotTakeTheApproachTileOfAFeed`,
  `theReportedRocketSiloUrlCompacts`. See `BeltRouteRules`.
- **An underground run's far end must be matched by material, not by position.**
  Two runs can tunnel in the same column, so a test that looks for "the next
  underground belt in this direction" finds a *foreign* one and reports a phantom
  violation. `realBlueprintsAreValid` did exactly that for
  `advanced-circuit` ("input (38,22) can still grow back") after the band reshaped
  the layout; the layout's own `undergroundOutputOf` compares the material, and the
  test now does too. Match material whenever you search along a run.
- **Power need is a factory fact (`needsPower`), not the negation of `burner`.** `FactorySpec.burner`
  only marks the machines whose *surface* fuel the optimizer models (stone and steel furnace), so
  the biochamber, the captive biter spawner and the burner mining drill are burners without that
  flag. Deriving `MachineEntity.isPowered` from `burner` would keep powering a biochamber row, and
  hard-coding it true powers every machine body. `FactorySpec.needsPower` records the grid
  connection for all of them; their inserters still need poles. Evidence: `aBurnerMachineNeedsNoPole`,
  `anElectricMachineIsCovered`, `aBurnerMachineRowStillPowersItsInserter`,
  `glebaBiochambersDoNotNeedPower`.
- **`poleWestBound` keeps poles out of the import extension.** The pole pass
  (`bestPoleSpot`, `freeNear`) places a pole only at `x >= poleWestBound`, which
  `importSource`, `ImportTrimmer.trim()` and the compaction shift raise to the feed tile
  east of the import connector. A chest marker's inserters sit *inside* that zone, so the
  bound must be skipped when `beltEnd.isChest` at **every** site
  (`DeliveryPreparation`, `ImportTrimmer`, `CompactionPass`) or
  `assertPolesCoverAndConnect` fails for the connector inserters.
- **A pole may have to take a belt tile.** A band can pack three belt rows and an inserter on
  every machine column, leaving no free tile in a pole's supply square; `PowerPlacer` then borrows
  a straight belt tile and rewrites its two neighbors as a one-tile underground run, so the
  inserters stay powered and the lane keeps its load. It may not take an inserter's pickup or drop
  tile, and the belts on both sides must run straight with the same load. Evidence:
  `aFullyPackedInserterRowTunnelsTheBeltUnderItsPole`.
- **A pole bridge follows free tiles, not the straight line.** The old bridge sampled the line
  between the two closest poles within one tile; in the reported Vulcanus heat-exchanger layout two
  5x5 foundries filled every sampled tile and its 3x3 neighborhood, so `placeBridgeSteps` placed
  nothing and `connectPoles` returned with the east cluster separate (`power pole network at
  (52,38) is not wired to the rest`). `PoleBridge` now starts at the larger cluster and runs a
  best-first search over free tiles ordered by the squared Euclidean distance to the nearest target
  pole, expanding every free tile in reach so a dead end backtracks. Every step and the final
  connection must stay within `wireReach`; a pole tile must be free, inside the placer's rectangle,
  east of `poleWestBound` and not an inserter end. Evidence:
  `theReportedHeatExchangerUrlConnectsOnePoleNetwork`,
  `aBridgeDetoursWhenTheStraightLineIsWalledOff`.
- **A real chest needs ground; a space platform allows the label and the infinity chest.**
  `BeltEnd.allowedOn(Surface.SPACE)` is false for the buffer, storage, wooden and steel chests,
  because their inserters need ground. The infinity chest is a cheat entity and may be built
  there, so the UI keeps it selectable and both entry points (`BeltEnd.fromSelection`, the CLI)
  only clamp a real chest code to `constant-combinator`. See `BeltEnd.allowedOn`.
- **A blueprint does not rebuild circuit wires — store them in `wires`.** The
  top-level `blueprint.wires` array lists `[entity, connector, entity, connector]`
  quadruples; the game draws nothing from proximity. A chest-connector inserter
  needs it: its `circuit_condition` (e.g. `electronic-circuit < 200`) reads the
  chest's contents, which only works with a wire from the inserter to the chest
  (connector `1` on both ends). `blueprint/printing/output/ChestWires.kt` derives them from
  the final placed entities and `Blueprint.toJson()` emits the array; pole copper
  wires are the same idea, stored per pole in `neighbours`. Verified by generating
  and decoding a `buffer-chest` layout: `wires: [[29,1,31,1],[30,1,31,1]]`.
- **A failing layout keeps its pre-trim, pre-compaction coordinates.** A `LayoutIssue` stores the
  `Area` it was found on, so the preview can paint it over the final blueprint. `ImportTrimmer`
  moves the import markers and removes their prefix, and each `CompactionPass` seam shifts only
  the tiles beyond its corridor, so the recorded area would no longer name the same machines or
  belt. `rowLayout` therefore skips both passes once `failures` is non-empty; only already-failing
  layouts stay uncompacted. Translating the areas is not equivalent: a corridor can straddle an
  area or delete the tile it names. Evidence:
  `aRowThatCannotFitReportsTheMissingMaterials` checks that the row issue still contains its
  machine and that the import markers are still at the untrimmed column;
  `aDrainFailureAppendedAfterTheTrimGateIsVisibleToTheCompactionGate` pins the state the
  compaction gate reads after `outputColumn.place()` appends a failure.
- **Scaled belt rates drive the strips, not the row topology.** `planRows`/`rowBeltPacking`
  size a row with `BlueprintPlan.machineRate`, but `RowTopology` must keep the whole-machine
  `rowInputs`/`rowOutputs`: scaling them changed the producer order and side, moved the
  logistic-science transport-belt row between branches and left an 11-tile gap that split the
  poles into two networks. Use the scaled rates for capacity and mixing, and the unscaled ones
  for ranking producers. Evidence: `realBlueprintsPowerEveryMachine`
  (`logistic-science-pack`).
- **The target row stays southmost so a mirrored copy can share its product belt.** Every
  target branch sits above the target, and the target material always exits south, even when
  another row consumes it. Do not reintroduce the target-centred branch distribution: it puts the
  product row in the middle and breaks the adjacency a vertically mirrored layout needs.
  `RowBeltPlacement` puts the target product on the far south row when an input also sits south,
  and `DeliveryRouter.placeTargetOutput` anchors on the southernmost target belt, not the eastmost
  one, so a consumed target's north feed lane cannot take the output connector. Evidence:
  `theTargetSitsBelowEveryProducerBranch`, `aConsumedTargetStillExportsSouth`,
  `aConsumedTargetKeepsItsProductRowAtTheBottom`,
  `theReportedUtilityScienceUrlPutsTheTargetProductSouth`.
- **Flow curve width changes at tile boundaries, after tracing the whole route.** Computing one
  `bold` value for a maximal route makes a mixed merge flatten its full feed; splitting the route
  before computing corners disconnects them. `beltWidthPaths` therefore splits the computed points
  at the tile boundary, where both width runs share an endpoint. Evidence:
  `aFullFeedStaysBoldBeforeAMixedBelt`, `aFullToMixedCornerKeepsItsCurveAtTheTileBoundary`, and
  `http://localhost:8080/#/1/logistic-science-pack/CFSbmr/1/1/10/-` at `(28,26)` → `(29,26)`.
- **A single-material perpendicular feed needs both turn and near-lane candidates.** The preserved
  turn lane can carry a foreign material while the target's near lane carries the feed; emitting
  only the former leaves the preview with no compatible edge. `conveyorTargetLanes` keeps both
  candidates for a turn head, without adding a near-lane candidate for a mixed source. Evidence:
  `perpendicularFeedKeepsTheTurnCandidateAndAddsTheNearLane` and the logistic-science URL above,
  whose iron-gear feed connects `(30,26)` → `(29,26)`.
