# Belt lanes and fluid lanes

How a row's belts and pipes are shaped: the lane frame, mixed rows, import
trimming, fluid ports, lane shape and the feeders. Load this file when you change
`RowBeltPlacement`, `planRows`, `placeRows`, `RowFluidLane`, `FluidLanePlacer`, `FluidFeeder` or
`FluidOutputColumn`; the pipeline and the routing machinery are in `layout.md`.

## Map

- `blueprint/planning/row/FeedSides.kt` — the network split behind every feed side. A produced
  material is one network of its producer row plus every row that takes it, so its weight is
  `consumers + 1` (a 1:1 feed 2, one producer feeding two rows 3) and its order is the mean east
  extent of those rows; an import weighs 1, is keyed 0 and is always `EAST`, so imports reserve the
  west corridor. The networks sort by order and the prefix whose cumulative weight is closest to
  half the total runs `EAST` (fed from the west), the rest `WEST`; ties keep the smaller prefix. A
  producer has one output side, so every material gets one feed side for all its consumer belts and
  its own product exits on the opposite side. `RowTopology` builds the networks; `planRows` uses
  the feed side for inputs and the product side for outputs, and `packRowBelts` only pairs feeds
  from the same side (an import may pair across and makes the pair `EAST`).
- `blueprint/planning/row/RowBeltPlacement.kt` — assigns every `BeltGroup` to the fixed belt rows:
  a product faces its consumer, an input faces its producer, each side takes at most two rows, and
  an overflowing input shares a capacity-safe mixed belt on its preferred side before moving across.
  A row that needs at most two belts gives each side one row, so both take the **near** slot; the far
  rows only appear from three belts on. The target row's product takes the far south row when an
  input also sits south, so it stays the layout's southmost belt. A row without a producer/consumer
  row keeps the legacy rate-ranked layout.
- `blueprint/planning/row/RowPlanner.kt` — plans machine rows (`Row` = `PlannedRow` + `Area` +
  `RowLanes` + machines in `Row.kt`) and bands: `planRows(failures)` returns ordered rows and
  records capacity issues; it consumes `planner.units` (north to south) and `assignRowBelts`. The
  lane direction comes from `FeedSides`, so a producer placed after its consumer still has a
  defined outlet. `RowLanes` holds at most `MAX_ROW_BELTS` fixed `RowBelt` locations (y,
  `LaneLoad`, direction, io, side), including the product; a mixed input belt also carries its
  `BeltMerge` (column, above/below, feeder materials, lane direction) and `sideLoadsTurn`, decided
  while planning so placement and routing share it. `LaneLoad` (in `layout/entity`) is the belt's
  two lanes in its own left/right frame: both for a plain input, one material per lane for a mix,
  only the inserter lane for a product. A product belt therefore delivers at most one lane, so
  `blueprintPlan` bounds each output by producer lane capacity (`oneLaneCapacity()`, or the
  requested stack for a direct-output machine with `stacksOnBelt`) and shrinks the scale
  (`planning.md`). `beltFor`/`placeLanes` place the lane and T merge; the merge sits outside the
  lane-row pair, `FIRST_MACHINE_X - EAST_MERGE_OFFSET` for an east-fed lane and `row.right + 8`
  for a west-fed one. `planning/plan/BeltRows.kt` holds greedy packing (`packRowBelts`,
  `beltRowBudget`): capacity-safe inputs pair lowest rate first, one material per lane; an import
  anchors its pair east so it stays straight; two produced feeds from opposite directions stay
  separate; an over-capacity input pairs only for a single-recipe row that would otherwise drop a
  belt row (or product), accepting the smaller lane rate. `PlacedMachine` carries its own
  `production`; `producerRow(material)` scans rows for the one equal to
  `BlueprintPlan.producerOf(material)`. `MachineInserterPlacer` places machine-edge inserters and
  `BandInterfacePlacer` gap inserters.
- `blueprint/planning/row/FluidLane.kt` — the board-free lane shape: a junction pipe above every
  port, a horizontal pipe-to-ground run across every gap, and one vertical shaft per port ending
  one row inside the lane and on the port tile. `RowFluidLane.kt` assigns fluids to ports in
  `prototypeFluidPorts` order (inputs before outputs, each in recipe order); port tiles are
  machine-relative (`machine.top + port.tile.y`), so a machine the band slid down gets a longer
  shaft. A flow with one material but several ports uses the **west** port for an ingredient and
  the **east** for a result; the EMP's 180° turn plus mirror reverses its port x. It decides the
  side, lane row (two rows beyond the outermost belt; merge/turn are not part of the outline) and
  depth (one lane per fluid, each two rows further out). `FluidLanePlacer.kt` puts it on the board
  (source/label block and connection, horizontal runs, shaft ends, tunnel index), skipping a shaft
  with no room or beyond pipe underground reach so only that port is reported and the rest of the
  lane is built. Each run is planned once (`tunnelPlan`) and checked/placed from that list. A
  `LaneOutlet` puts a source/label block on the shared west column and hands an unreused drain's
  east junction to the **shared output column** (see trap below).
- `blueprint/planning/plan/ImportExtension.kt` — the shared import bookkeeping: the marker rows
  already claimed, the import feeds to trim, the pinned marker tiles and the
  pole/compaction west bounds. The feeds are also the source of truth for what an
  import owns; no separate tile index is kept. The `drainOutlets` are its east mirror: the lane
  tails and side ports whose marker waits for the shared output column.
- `blueprint/placing/plumbing/FluidFeeder.kt` — supplies every fluid. `placeImports()` lets
  `FluidLaneFeed.kt` place a lane for every fluid of every row that gets one (north and south) and
  records the port tiles reached. The lane is the only feed: a machine input/output a lane should
  serve and did not reach is reported (`(no fluid lane)`/`(no fluid port)` for inputs,
  `(no fluid lane)` for outputs; a port with no side has no lane to miss). The target's output is
  skipped because `placeDrains()` drains it through its lane or own marker; a side port has no
  lane. There is no routed input fallback. A lane carries one `(fluid, flow)` pair, so an
  input-and-output fluid gets a feed lane and a drain lane; `connectLanes()` joins the drain back
  after the other routes, starting on a free tile beside the drain tail (east first), so the first
  step may dive; the start heads away from the tail. Report the link only when no side is free or
  no route exists. `placeDrains()` closes every fluid output no lane reached with a marker that
  deletes the fluid: the target's output and a **byproduct** whose port is on a side edge. An
  **east** side port goes to `FluidOutputColumn.kt`, whose straight run starts on the port itself
  and whose blocked run routes to the shared output column; a west side port and a missed
  north/south port get a marker routed beside the machine, taking the port the table assigns the
  flow (not the first output port) and using the same A* path; a blocked output port is reported,
  while a source without a port table (offshore pump) is skipped. `LayoutValidationFluid` requires
  every same-material network to end at a source, machine output or drain;
  `LayoutValidationPorts` checks every plan machine port holds a pipe carrying the recipe's fluid.
- `blueprint/placing/plumbing/FluidOutputColumn.kt` — puts every unreused drain on the shared
  output column east of the factory and routes a blocked straight run; `FluidRouting.kt` holds the
  free-tile predicate and start-and-route helpers shared with `connectLanes`. A fluid route always
  starts on a free tile (marker source, or one tile east of a lane tail), so it may begin
  underground. The marker sits one tile west of the port and searches its row **outward from the
  port's edge** (`portEdge`: north for a north port, south for a south or side port). The pass runs
  after rows are placed. Side-port chaining and the full column contract are traps below.
- `blueprint/placing/routing/ImportTrimmer.kt` — moves every import marker to one common column and
  removes the straight belt prefix (`lastStraightEastColumn`). Only a straight run decides the column; a
  mixed feed that turns before its merge stays inline. `westmostBlockingColumn` derives import ownership
  from feeds: connector labels west of `IMPORT_FEED`, a fluid feed's source block, and an eastward
  belt on an `importFeeds` row carrying that material; everything else is foreign (underground
  entries count as entities, blocking a tunnel's other rows). The shared column is the feed tile
  just east of the marker strip — the anchor `BeltEndConnector.placeSolidConnector` takes — so the
  strip occupies `column - width until column` and is capped at `westmostBlockingColumn`; with no tile east of
  `IMPORT_FEED` the trim falls back to the inline marker. Every import marker ends one tile before
  `IMPORT_FEED`, so its size only changes how far west it reaches. A **fluid** source block sits on
  that column before routing, sharing the solid marker's east edge; `FluidFeedLinker.kt` moves it
  when the solid connector column changed, then joins its lane head with a pipe-to-ground run along
  the lane row (`FluidFeed` in `ImportExtension.kt`). The block keeps three tiles to its lane head,
  so block end and run ends touch and no surface pipe stands in the row; the column search never
  steps west of `IMPORT_FEED`. Without solid imports the column is the shared fluid marker column.
  Marker, link and head are pinned so compaction shifts them as one group. The link is not
  pre-checked for room: it is placed, rejected by `validateLayout` and rolled back, keeping the
  previous marker and link.

## Traps

- **A side result port connects to the turned neighbour, not to a pipe.** The electromagnetic
  plant's east result box faces the next plant's west result box across the shared edge; the boxes
  connect directly. `FluidFeeder.placeDrains` treats that as connected. Works only for a
  same-recipe neighbour; a lone plant in a mixed band gets reserved gaps (`sidePortGaps`).
- **Every unreused fluid drain leaves on the shared output column, and that column is the
  connector's.** Fluid markers go in **before compaction**; the product connector goes in **after
  it**. A drain whose fluid another lane on the same row feeds back in keeps the west block and
  links back to that feed. A side port starts its run on the port itself. `fluidMarkerWidth` is 1
  for the cheat sink, 3 for labels and real chests. A blocked straight run is routed to the column.
- **A feed side is a whole-material network decision, not a per-row half split.** `FeedSides`
  weighs whole networks (producer row + consumers). The product side is the opposite of the feed
  side; do not reintroduce a per-row outlet order.
- **A westbound product belt fills the other lane.** `productLoad` picks the lane farther from
  the machines in the belt's own frame. Do not hard-code north/south to a lane.
- **A lane load is in the belt's own left/right frame, not the compass.** `laneAt(direction, side)`
  is the one place that maps a neighbor side to a lane. A turn keeps the slots.
- **The T merge must use the lane mapping, not just the material set.** The merge sits outside
  the pair of lane rows. Getting the side wrong side-loads the wrong lane; `validateLayout` uses
  `LaneLoad.laneAt`.
- **A produced pair's west feeder follows the producer row order, not the rate.**
  `packRowBelts` puts the more northern producer on the west feeder. The lane direction decides
  whether that is the straight or turn feeder.
- **A row with at most two belts only uses its near rows.** Far rows are for rows needing three
  or more belts.
- **A produced turn feeder on an outer lane feeds the merge from its open side; only an import
  or an inner lane U-turns.** `RowBelt.sideLoadsTurn` records the decision. The merge tile stays
  the straight belt fed from both sides.
- **A mixed feed that turns before its merge must not set the import column.** `ImportTrimmer`
  returns `null` from `lastStraightEastColumn` for it.
- **The trimmed import marker strip must stay left of every foreign entity.** The shared column
  is capped at `westmostBlockingColumn`. Only the straight prefix counts as import-owned. Underground
  entries count as entities.
- **The target product row is a routing wall from the placed output belt east, but the
  connector itself must not exist while the other feeds route.** The connector is placed after
  compaction, then the product belt is routed last.
- **A produced output keeps its half load through its route and consumer handoff.** The planner
  caps each solid product at one lane. `validateLaneCoverage` reports a connected tile that
  claims a lane no compatible feed supplies. The stretcher never swallows a mixed or half belt.
- **Where belts meet perpendicular, compare the receiving lane, not the material set.**
  A side-load into a belt fed from behind needs a single-material source in the target's near
  lane. A mixed source never side-loads.
- **The budget is rows, not materials.** `packRowBelts` pairs only as many inputs as needed.
  `bandBeltFits(plan)` reads arranged machine rates. A row that needs more pairs than its inputs
  can form reports a failure. See `packRowBelts` (`BeltRows.kt`) and `failingBandGroups`
  (`BandFitValidation.kt`).
- **A machine's port table is authored north-facing, in recipe-assignment order.**
  `prototypeFluidPorts` is curated as literal tiles, then turned and reflected. The resolved
  order is load-bearing: inputs first, then outputs. Do not re-sort. Non-square port machines
  (boiler, heat exchanger) are placed north or south only. See `decisions.md`.
- **Never merge a row's fluid lanes by material alone.** Keep one lane per `(material, flow)`;
  `FluidFeeder.connectLanes` joins the drain to the feed.
- **Fluid validation compares materials, not just occupied tiles.** `validateFluidPorts` requires
  the plumbing on a port to carry the recipe's fluid. `validateFluidNetworks` joins only mutual
  links between equal materials.
- **A pipe-to-ground's blueprint `direction` is the side its surface pipe attaches on, not the
  run's travel direction.** The wire direction flips only the input end (`Io.INPUT`). The internal
  convention is "store both ends with the run's travel direction". Check the encoded JSON
  (`--json`: `0` N, `4` E, `8` S, `12` W).
- **An adjacent link is a pair of pipe-to-ground ends, not a plain pipe.** `tunnelPlan` makes a
  zero-length link a single surface tile and a distance-1 link a one-step run; only a plain pipe
  joins on every side. A run-end guard checks its mouth side, never its closed sides.
- **There is no free row between the input belts and the machines.** The lane belongs two rows
  beyond the outermost belt, with a junction pipe above every port joined by horizontal
  pipe-to-ground runs. Do not replace those runs with surface pipes.
- **A fluid lane may use a mixed belt's turn row because the U-turn feeder enters head-on.**
  `DeliveryPreparation.sinksOf` feeds the U-turn tile from the row beyond the turn. Two mixed
  belts whose turns face each other cannot both enter head-on.
- **A burner furnace's fuel belt fills the inserter row and leaves the small pole no tile.**
  `packRowBelts` pairs every capacity-safe input; an import anchors its pair east.
- **Two produced feeds from opposite directions must not share a belt.** An import may pair
  across directions; two produced feeds may not.
- **A wide band forces belt crossings, and a multi-link band longer than nine machines can leave
  inserters outside pole coverage.** `GROUP_MAX_MACHINES = 10` is a pair's ceiling;
  `MULTI_LINK_MAX_MACHINES = 9` for multi-link bands. A belt that crosses another can only
  tunnel. See `LayoutRouter.beltProfile`.
- **One imported fluid can span more than one pipe network.** `FluidLaneFeed` lays a lane per
  row, each with its own inline source. Do not assert that one fluid is one network.
- **A row has four solid belt locations, so a fifth solid lane only fits as a mixed belt.**
  At most `MAX_ROW_BELTS`. A row needing more pairs than its inputs can form is reported.
  See `packRowBelts` (`BeltRows.kt`).
- **A fluid marker is placed on the shared import column *before* routing; the trim only moves
  it east.** `FluidLaneFeed` puts every fluid source block on `IMPORT_FEED - 1`. A link longer
  than the pipe's reach splits on free tiles. `FluidFeedLinker` moves a block only east.
- **A reserved fluid port must not cost an input inserter.** `MachineInserterPlacer` spreads
  the short/long pattern over free columns and falls back to the machine's last column.
- **A long-handed inserter reaches two tiles in both directions.** It picks up and places items
  two tiles from its own tile. `LayoutValidationInserter.checkDrop` uses the same `reach` as
  `checkSource`.
- **`InserterTier.entries` is not the picker.** Burner and long-handed inserters are
  `selectable = false`; `LogisticsConfig.availableInserters` is the only list the UI, URL
  decoder and `--inserter=` may use.
