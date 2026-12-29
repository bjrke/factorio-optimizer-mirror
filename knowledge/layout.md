# Blueprint layout

The ordered pipeline that turns a `BlueprintPlan` into a `Blueprint`, and the
grid, routing, compaction and printing machinery it runs. Load this file when you
change a layout stage, a route, compaction, poles or the blueprint output; belt
lanes and fluid lanes are in `lanes-fluids.md`.

## Pipeline

`blueprint/planning/blueprintPlan` (`BlueprintPlan.kt`) builds the plan from the
optimizer's `OptimizationResult`; `blueprint/RowLayout.kt` builds a `BlueprintPlan` plus a
`LogisticsCalculator` into a `LayoutResult` (`blueprint/LayoutResult.kt`), whose `blueprint()` is
a `Blueprint` (`blueprint/printing/model/Blueprint.kt`). `rowLayout(plan, logistics, beltEnd)` runs
the ordered passes — recipe rows, product-row reservation, import preparation, fluid lanes and
source markers, solid import deliveries, produced solid deliveries, the drain/feed lane link,
fluid drain markers, trim import prefixes, stretch underground runs, the shared drain output
column, compaction, the solid target output connector, poles (which place their wires) — and
returns a `LayoutResult`; its `blueprint()` carries the placed `LayoutEntity`s in insertion order
(list position + 1 is the `entity_number`) and the chest-connector wires from
`blueprint/printing/output/ChestWires.kt`. The order is load-bearing: fluid lanes go before solid
belts, solid imports before produced deliveries, the lane link after the other routes so it can go
around them, the import trim before the underground stretch, compaction before the poles.

`blueprint/layout/validation` requires underground belt ends to connect through a same-material
belt or the previous run, splitter back faces to be fed, no belt circles, every claimed lane to
have a feeder, no loader above a tunnel span, and every fluid network to end at a source, machine
output or drain (`LayoutValidation*`); compaction rejects a corridor that would orphan an entrance
or exit. After power placement `rowLayout` also runs `validatePower` and
`LayoutValidationPorts` (every plan machine's fluid port holds a pipe). All failures append to one
`LayoutIssue` list. `LayoutResult.layoutDump()` is the one read-back (`LayoutDump`: placed
`LayoutEntity`s plus issues with the `Area` each blames); row-budget, target-output, route,
validation, port and power failures share it, so a pre-existing error that switches compaction off
is reported instead of silently shipping an uncompacted layout. `LayoutResult.issues` exposes the
same list to the web preview (red box and hover message); CLI `--layout` renders the dump and
`jvmTest` asserts on it through the `Layout` fixture in
`jvmTest/…/common/blueprint/printing/fixtures/BlueprintIntegrationFixtures.kt`. `rowLayout` and
`LayoutResult` stay `internal` with private accessors.

`blueprint/flow` is the derived read model over the finished entity list: `materialFlow` keeps
one node per covered transport tile and directed candidate edges with material, exact lane and
underground facts; invalid/foreign candidates stay visible to future validations. The web preview
filters and traces it for flow curves. Shared underground pairing (`findUndergroundOutput`/
`undergroundReach`) lives in `blueprint/layout/LayoutUnderground.kt`, below flow and validation.

The layout is a private mutable kernel plus stages: `LayoutPlacer(bounds, logistics)` is the one
surface a stage holds — tile queries, write primitives, entity vocabulary — so no stage reaches
the grid or keeps a second copy. Machine rows are plain data passed to the method that needs them
(`placeImports(rows)`, `prepareDeliveries(rows)`, `reserveSinkOutputRows(rows)`), so no stage holds
the row plan. `rowLayout` only builds and returns a `LayoutResult`. Belt-row and fluid-lane stages
are in `lanes-fluids.md`.

- `blueprint/layout/LayoutPlacer.kt` — the one editing surface over a layout and the private
  kernel behind it. `LayoutBoard` (with `TileGrid`, parallel dense arrays over the fixed `Area`
  indexed `x + y * width`, and `RowReservations`) holds entities, live extent, reserve/place/remove
  primitives and the tunnel index; it is `private`, so the placer is the only way to a tile.
  `reserveRow` makes a product row a wall for surface routes (a crossing tunnels under it). The
  rectangle is fixed: `planRows` plans machine rows without entities, `placerArea(rows)` sizes it
  from machine boxes plus `BOARD_MARGIN` (twice `WIDE_ROUTE_MARGIN`), and `placeRows` writes rows,
  inserters, band interfaces and lanes. A write outside the rectangle is a bug; the printed layout
  is the entity extent, never the margin. Prototype facts come from
  `game.prototype.LogisticsCalculator`. `LayoutPlacement.kt` places single-tile entities;
  `LayoutTunnels.kt` owns surface/underground ends and `tunnelPlan(material, from, to)`, the one
  calculation of a link's tiles, reused for fit checks; runs meet end to end (an output end may
  feed the next input directly). `Tunnels.kt` holds the dense `ByteArray` tunnel index (four
  axis/kind bits per tile) with placer `hasTunnel`/`markTunnel`/`markTunnels`/`clearTunnels` and
  `LayoutUnderground.kt` for lookup, reach and `rebuildTunnels`; marking takes a `pipe` boolean,
  never a prototype name. Each `UndergroundEntity` carries the `undergroundRange` its placement
  read from the selected belt prototype, so pairing, validation and flow use the dump instead of
  the entity name; pipes share `PIPE_UNDERGROUND_RANGE`. `LayoutPipes.kt` holds `canPlacePipes`
  (free tile, no adjacent pipe carrying another fluid — touching pipes merge) with
  `touchesForeign` and `Plumbing.joinsAt` (`PipeToGroundEntity.mouth`).
  `FluidSourcePlacement.kt` owns the marker block
  (`fluidSourceTiles`, `placeFluidSource`); a reserved tile is not a pipe yet, and
  `LayoutPlacer.pipeAllowed` (`FluidRouting.kt`) rejects reserved tiles. `reserve(…, approach =
  true)` marks the tile a solid feed's belt takes from for that feed's material without blocking
  its route; `reservedMaterialAt` reads it, and `BeltRouteRules` admits only that material.
- `blueprint/placing/route/LayoutRouter.kt` — belt/pipe profiles and routing entry points;
  `RouteProfile.kt` groups `RouteCosts`, `TunnelRules` and the `RouteRequest`;
  `RouteSearch.kt` owns the weighted A* frontier, `RouteNode` (tile as two ints, heading, straight
  run) and dense `RouteGrid` scores/predecessors. A bend costs more than a straight tile and a
  tunnel entry seven tiles (`RouteCosts.turnCost`/`tunnelEntryCost`), so routes run straight and
  round
  a belt row instead of tunneling; a long crossing still tunnels. The search region is placed tiles
  plus `ROUTE_MARGIN` (3) north/south/east and `ROUTE_WEST_BOUND` (the `IMPORT_FEED` column) west,
  floored at row 0 and clipped to the placer rectangle. A start outside it is rejected rather than
  widening the box. Every route starts on a free tile it owns (marker source, beside a lane tail,
  splitter exit) and may begin underground; an occupied start is recorded as a layout issue.
  `LayoutRouter` retries with `WIDE_ROUTE_MARGIN` only when the box has no route and records the
  retry in failures.
- `blueprint/placing/special/PathPlacer.kt` — `placePath` and tile roles for plain and underground
  runs, shared by belt and pipe routes. `pathConflicts` rejects a belt path that reuses a tile
  (nothing placed, caller re-routes); a pipe may revisit a tile (a junction). `directionBetween` is
  the compass helper on the model (`core/model/Tile.kt`).
- `blueprint/placing/compaction/UndergroundStretcher.kt` — grows underground runs along their
  straight surface run; `RunGrowth` owns a run's budget, swallow rule and end sharing. It first
  calls `UndergroundMerger` (`UndergroundMerger.kt`), which re-lays a straight lane's tunneled span
  as the fewest runs keeping every foreign tile buried (across plain belts/pipes too); one decision
  per lane, skipped when compaction is skipped (`merge = canOptimize`). `RunGrowth` never swallows a
  machine port or an inserter's pickup/drop belt tile, keeps an end the inserter or port already
  takes from, re-derives ports from the settled board (not coordinates), and grows only where a
  same-material full belt (or an exit splitter) faces into the run past the swallowed tile.
- `blueprint/planning/row/RowTopology.kt` — the target-last row topology. It builds the producer
  graph from each row's external solid inputs (`rowInputs` minus `fullyInternalInputs`) and
  `BlueprintPlan.producerOf`, roots it at the target, keeps every branch contiguous and north of the
  target, largest branch nearest. The target is always southmost with its product exiting south;
  disconnected rows go above it too, so a vertically mirrored copy meets the original product row
  at the southern edge. It owns the `RowUnit(index, row, side)` order, preferred input/output
  sides and the topology-aware test; `FeedSides` gives every material one feed side and the product
  side opposite (`lanes-fluids.md`). Graph nodes are plan-row positions, so equal rows stay distinct
  occurrences.
- `blueprint/planning/row/RowPlanner.kt` — delegates to `RowTopology`, exposes the `RowUnit` order,
  side queries and `feedDirection`/`productDirection`, and owns `planRows` plus pure row geometry
  (`FixedBeltLocation`, `placerArea`, row constants). A row is a band as tall as its tallest
  machine, each `PlacedMachine` on its own row; `RowBelt.slot` picks one of the two fixed belt rows
  beside the band. `MachineInserterPlacer` places machine-edge inserters with the set of belt
  materials they move; an output belt inserter of a multi-solid recipe gets a filter for its belt's
  material, single-solid recipes leave it empty so blueprints stay unchanged. Each solid result is
  its own output belt group with the material in its connector label. `BandInterfacePlacer` places
  link inserters on the free rows between bodies (one material each, no filter: the receiving
  machine accepts only its recipe's ingredients). A spoiling production places the selected
  one-tile `SpoilingChest`; input filter source + result, output filter result only;
  `InserterEntity.spoilResult` records the already-spoiled exception for validation.
  `LayoutValidationInserter` checks materials against source/drop and filters against the inserter's
  materials plus that exception.
- `blueprint/placing/compaction/CompactionPass.kt` — the seam-compaction loop: re-stretches
  underground runs after each corridor and shifts import pins and bounds. A candidate that fails
  only after the stretch is ruled out by its seam path; the loop tries the next corridor. Import
  markers, links and lane head are pinned (`ImportExtension.pinnedImportTiles`, passed as `pinned`),
  so compaction moves them as one column. Only a vertical corridor gets pins and moves them plus
  `poleWestBound`; a horizontal corridor shifts rows and must never touch the pole's x bound. One
  `LayoutIndex` serves both orientations; the axis alternates after every applied corridor,
  falling back when the preferred one has none.
- `blueprint/placing/compaction/LayoutCompaction.kt` — seam compaction over `LayoutIndex`;
  `SeamGrid.kt` owns the removable-run grid and `SeamSearch`; `SeamSplices.kt` holds the belt splice
  rule (`beltCuttable`: both sides continue the cut, it is a corner, a same-material tunnel output
  takes over a feed, or the last belt before a splitter/input when the belt behind feeds);
  `CorridorShift` cuts one corridor and moves the far side; `shrinks` compares `layoutExtent`, never
  a second grid. `UndergroundSpans.kt` walls off a tunnel span when the seam runs along it.
- `blueprint/placing/special/PowerPlacer.kt` — pole coverage and wire neighbors over final geometry.
  `PowerPole.forSelection` picks none in space, small pole for an early-game assembling machine 1 on
  Nauvis, medium otherwise. A burner machine is unpowered (`MachineEntity.isPowered` follows
  `Factory.needsPower`), so a furnace or biochamber row gets poles only for inserters. With no free
  tile in reach it buries a belt under the pole; `PoleBridge.kt` bridges clusters farther apart than
  one wire reach over free tiles. `rowLayout` stretches underground runs once more after this pass.
- `blueprint/placing/special/BeltEndConnector.kt` — label, infinity-chest and chest belt ends, their
  connector width/offset, and chest circuit wires.
- `blueprint/placing/routing/DeliveryRouter.kt` — routes solid imports first, produced deliveries
  afterwards, and places an output connector for every solid sink (`BlueprintPlan.solidSinks`: the
  solid target plus every unconsumed solid belt material, each row's output belt if several rows
  export the same by-product; a sink without a product belt is reported). `reserveSinkOutputRows`
  reserves each sink's product row east of its placed belt before any route, and a drain lane
  reserves its row east of the tail, so feeds go around a row's west side but tunnel to cross.
  `placeTargetOutput` runs after compaction, joins the fluid drain column found from the block's
  own markers (`drainColumnWest`), and routes each sink belt last with its half lane, all connectors
  sharing one output column; it first pulls the sink belt out of that column because compaction may
  splice its last tile there. A belt still east of the connector is a failure.
  `FluidOutputColumn.kt` runs after routes and before compaction, putting every fluid drain marker
  on one shared column starting at the layout's last tile, free on every drain row, and routing a
  blocked drain. `DeliveryPreparation` reserves sinks and sources (imports first) and each sink's
  approach tile; a mixed input belt contributes two sinks (straight feeder and turn feeder; a
  produced outer-lane feeder feeds the merge from its open side, an import or inner lane U-turns and
  enters head-on from beyond) and pins the U-turn group. Every import marker ends one tile before
  `IMPORT_FEED` (10 tiles west of `FIRST_MACHINE_X`) and reaches west by its own size; a belt route
  may not use a tile west of that feed column. A delivery is re-searched with tiles blocked when its
  path reuses a belt tile. `SplitDeliveryRouter` inserts branch splitters, `DeliveryNetworks`
  remembers produced trunks, `BeltRouteRules` is the shared belt-tile predicate (never side-loads a
  mixed or half-lane belt, keeps foreign belts off another feed's approach tile).
  `FluidFeedLinker.kt` links a trimmed fluid marker to its lane head.
- `rowLayout` keeps the ordered pipeline and returns one `LayoutResult`, whose `blueprint()` and
  `layoutDump()` read the same entity list; `planRows`/`placeRows`, `ImportExtension`, `FluidFeeder`,
  `FluidOutputColumn`, `ImportTrimmer` and `CompactionPass` own the rest.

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
  `LaneLoad`. The reach comes from the entity (`UndergroundEntity.undergroundRange`), never
  from parsing its name. Run growth checks the candidate new end for an existing same-axis tunnel.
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
- **A row reservation is a wall for surface routes, not a feed approach.**
  `facesReservedFeed` reads tile feed reservations only (`rowWalls = false`), so a
  foreign route may face a reserved product row to tunnel under it; `routable` still
  rejects the row's tiles for surface steps.
- **A tunnel landing beside the goal must head into it.** With `minLandingStraightTiles > 0`,
  any other heading carries the route away and forces it to loop back over the landing
  tile, which `PathPlacer.pathConflicts` rejects; retrying then blocks the only approach
  tile beside the goal. `RouteSearch.tunnelTargetAllowed` enforces the heading.
- **A solid sink connector must clear every inserter end on its row.** Compaction can
  pull the shared drain column back into the factory's last column; `placeTargetOutput`
  pushes the connector strip east of the sink rows' inserter endpoints so their drop
  belts are not replaced by the marker.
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
