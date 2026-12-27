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
  accepts only its recipe's ingredients. A spoiling production instead places the plan's selected
  one-tile `SpoilingChest`; its input filter contains source and result, its output filter only the
  result, and `InserterEntity.spoilResult` records the already-spoiled input exception for
  validation. `LayoutValidationInserter` checks every material in an inserter's set against its
  source and drop, and every filter against the inserter's materials plus that explicit exception.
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
`infinity_settings`, and an inserter's `filters` array plus `use_filters: true` only when the
inserter has a filter. Each entry has
`{index, name, quality: "normal", comparator: "=", count: 1}`); together they are the only place
that knows the domain-to-wire mapping, and their `when`s list every `LayoutEntity` type so a new one
fails to compile.
An infinity pipe writes
`infinity_settings` only as a source; a sink is unfiltered and writes none, so
the game deletes whatever reaches it. Every item name the JSON writes comes from
`Material.prototypeName`, so a pseudo plan material is emitted as the real item it stands
for (the biochamber's pseudo nutrient fuel writes `nutrients`). See
`BeltEndConnector.kt` for the geometry and `## Traps` below for the wire and pole traps.

## Tests

The layout suites under `src/jvmTest/…/blueprint/printing` are grouped by
scenario (layout, import, fluid, band, belt end, spoiling, power, serialization).
`BlueprintLayoutSnapshotTest` hashes the serialized JSON of representative plans,
so any geometry, entity-order or wire-format change is deliberate.
Run `find src/jvmTest -name '*Blueprint*Test.kt'` for the current list instead of
trusting this paragraph. The `./gradlew check` gate is described in
`conventions.md`.

## Traps

- **Editors validate the blueprint envelope more strictly than the game.** The game imports a
  blueprint without `version`, but JSON schema editors require it, so
  `Blueprint.toJson()` always writes the packed rules version from
  `commonMain/resources/prototypes/version.json`. Do not drop it to shorten the string.
- **Do not expose the tile grid again.** `LayoutBoard` is private in `LayoutPlacer.kt`; the
  placer is the only way in. New stages take the placer, never a board or `TileGrid`.
  The tunnel index stores belt/pipe kind as a boolean; pass `material.isFluid`, never a
  prototype name, to `hasTunnel`/`markTunnel`.
- **Rollback must restore reservations, not just entities.** Failed trim, link, merge and
  compaction attempts use `LayoutPlacer.snapshot`/`restore`, which also restores approach
  materials and row reservations.
- **One failure skips the import trim and compaction.** Each gate reads `failures.isEmpty()`
  at its own point in the pipeline, not a snapshot frozen earlier. A failing layout keeps
  the coordinates its issues were found in.
- **A belt tile faces the tile it turns into, so a route must not judge its arrival
  direction.** A route only uses free tiles and its belt faces the next route tile.
  The reserved-feed approach check still reads the arrival direction — do not "fix" it
  without re-pinning the layouts. See `BeltRouteRules`.
- **The machine rows start at `FIRST_MACHINE_X`, not at the import feed column.** The
  corridor between holds import connectors, feed belts and mixed-lane merges.
  `ImportTrimmer` moves every connector west and removes the straight feed prefix.
  Tests that pin absolute tiles read the `internal` constants, not literals.
- **Every placed tile keeps a non-negative column and row.** `planRows` starts south of
  row 0; `RouteSearch` clamps its north bound at row zero; compaction only removes
  corridors inside the placed bounds.
- **Out-of-board queries look empty, so placement searches must clip before writing.**
  `entityAt` returns null outside the fixed rectangle and `isFree` is true there. Clip
  both axes and the complete entity footprint to `placer.bounds`.
- **A route must not need the wide search box.** `LayoutRouter.routeWide` retries with
  `WIDE_ROUTE_MARGIN` and still appends a failure. Recognize it by
  `route … needed the wide search box` (`LayoutRouter.kt`); fix by re-routing, not by widening the
  compact box. See `WIDE_ROUTE_MARGIN` (`RouteSearch.kt`).
- **The underground stretcher must not swallow a belt an inserter takes from or drops
  onto, and must not move an end it takes from.** `inserterTiles` protects pickup/drop
  positions and the run's own ends.
- **A pole can bury the last belt of the layout, so the stretcher runs again after power.**
  `PowerPlacer.tunnelBeltUnderPole` turns a plain belt into a one-tile underground run;
  `rowLayout` stretches once more after `PowerPlacer.place()`.
- **Compaction can orphan a tunnel entrance by removing its feeding turn.** Recognize it
  by a tunnel input whose back tile is empty, a foreign belt, or a belt not facing into
  the run. `validateLayout` rejects it. A post-stretch failure must rule out that seam
  and continue, not abort the pass. See `LayoutValidationUnderground.kt`.
- **Compaction can splice the product belt onto the output connector's column.**
  `placeTargetOutput` pulls the target's belt back to the tile before the connector
  column first.
- **A corner belt is removable when the belt behind it feeds it straight into a
  perpendicular same-material lane.** The perpendicular lane is never itself in the
  corridor, so the corner is always at the corridor's edge.
- **Underground pairing has one rule for placement, validation and flow.** Pipe ends
  allow adjacency; belt ends keep one buried tile and must match material and exact
  `LaneLoad`. Run growth checks the candidate new end for an existing same-axis tunnel.
- **A grown underground run must leave a belt or splitter of its own material beyond the
  tile it swallows.** Require a same-material full belt facing into the run (`continues`).
  A splitter counts for the run's **exit** only, never for a moved entrance.
- **A tunnel output behind a belt takes over its feed, so that belt is a splice.**
  A same-material output facing the same direction makes the belt redundant.
- **A belt between a tunnel output and the next run's input is a splice, and so is the
  last belt before a splitter** when a real feeder sits behind it.
- **Two max-reach runs that meet end to end cannot be merged by growing them, so the lane
  is re-laid once.** `UndergroundMerger` re-lays the whole chain as the fewest reach-sized
  runs. The merge must stay one decision per lane, before the stretch.
- **A buried entrance does not feed the tile it faces.** An underground input dives
  instead of feeding the tile ahead. An underground **output** does surface and pour
  onto the next tile. Only an input end is exempt from side-load checks.
- **A splitter only takes items on its back, and a belt that pours into a route tile
  closes a circle.** `SplitDeliveryRouter` needs a straight same-material feeder behind
  a splitter candidate (`fedStraight`). `validateBeltFlow` reports unfed splitters and
  belt circles. See `LayoutValidationFlow.kt`.
- **A split route's start tile never goes through `BeltRouteRules.allowed`.**
  `sideLoadedByForeign` checks the splitter's exit before a candidate is accepted.
  A branch may start straight into a tunnel.
- **A splitter takes items on both back tiles, so a foreign feeder on the second one
  merges.** A candidate rejects any foreign belt pouring into either splitter tile.
- **`Coordinate`'s hash must be injective over the supported 65,536-tile span.** The
  data-class default collides on grid diagonals. `Coordinate` uses `COORDINATE_PRIME`;
  see its KDoc in `Tile.kt` for the exact coordinate bounds. Walks that consume axes
  directly use `Area.forEachTile` and allocate no `Coordinate` per tile.
- **The nearest split points can all be walled off, so the split must be searched
  further.** `deliver` retries with remaining candidates when the first batch cannot
  route any split. See `SplitDeliveryRouter`.
- **A seam must not run along an underground run's span.** `parallelUndergroundSpans`
  treats a span the seam runs *along* as a wall. A run across the seam stays cuttable.
- **A `-1` sentinel in the seam grid is an offset, not a coordinate.** Arrays store
  `secondary - secondaryRange.first` because a secondary coordinate may itself be `-1`.
- **Compaction is all-or-nothing on the whole layout.** A single pre-existing error
  anywhere rejects every candidate. `rowLayout` appends `validateLayout` errors to
  failures so a silently disabled compaction is visible. Fix the error; do not relax
  the gate.
- **A belt route must stay a simple path; a revisit loses the belt already placed
  there.** `PathPlacer.pathConflicts` rejects any belt path that uses a tile twice.
  Pipes are exempt: a pipe tile is a junction.
- **A feed's approach tile is part of the feed.** `DeliveryPreparation` reserves the
  approach tile for the feed's material; `BeltRouteRules` admits it for that material
  only.
- **An underground run's far end must be matched by material, not by position.** Two
  runs can tunnel in the same column. Match material whenever you search along a run.
- **Power need is a factory fact (`needsPower`), not the negation of `burner`.**
  `FactorySpec.burner` only marks machines whose surface fuel the optimizer models.
  `FactorySpec.needsPower` records the grid connection for all machines.
- **`poleWestBound` keeps poles out of the import extension.** The bound must be skipped
  when `beltEnd.isChest` at every site (`DeliveryPreparation`, `ImportTrimmer`,
  `CompactionPass`).
- **A pole may have to take a belt tile.** `PowerPlacer` borrows a straight belt tile
  and rewrites its neighbors as a one-tile underground run. It may not take an
  inserter's pickup or drop tile, and two tiles on each side must run straight with
  the same load.
- **A pole bridge follows free tiles, not the straight line.** `PoleBridge` runs a
  best-first search over free tiles. Every step must stay within `wireReach`; a pole
  tile must be free, inside the placer's rectangle, east of `poleWestBound` and not an
  inserter end.
- **A real chest needs ground; a space platform allows the label and the infinity
  chest.** `BeltEnd.allowedOn(Surface.SPACE)` is false for real chests. The infinity
  chest is a cheat entity and may be built there. See `BeltEnd.allowedOn`.
- **A blueprint does not rebuild circuit wires — store them in `wires`.** The top-level
  `blueprint.wires` array lists `[entity, connector, entity, connector]` quadruples.
  `ChestWires.kt` derives them from the final placed entities; pole copper wires are
  stored per pole in `neighbours`.
- **A failing layout keeps its pre-trim, pre-compaction coordinates.** `rowLayout` skips
  trim and compaction once `failures` is non-empty. Translating issue areas is not
  equivalent: a corridor can straddle an area or delete the tile it names.
- **Scaled belt rates drive the strips, not the row topology.** `planRows` sizes with
  `BlueprintPlan.machineRate`, but `RowTopology` keeps whole-machine
  `rowInputs`/`rowOutputs` for ranking producers. Scaling them reorders rows and can
  split pole networks.
- **The target row stays southmost so a mirrored copy can share its product belt.**
  Every target branch sits above the target. `RowBeltPlacement` puts the target product
  on the far south row when an input also sits south; otherwise the near-south product
  is already southmost. `DeliveryRouter.placeTargetOutput` anchors on the southernmost
  target belt.
- **Flow curve width changes at tile boundaries, after tracing the whole route.**
  `beltWidthPaths` splits computed points at the tile boundary where both width runs
  share an endpoint.
- **A single-material perpendicular feed needs both turn and near-lane candidates.**
  `conveyorTargetLanes` keeps both candidates for a turn head, without adding a
  near-lane candidate for a mixed source.
