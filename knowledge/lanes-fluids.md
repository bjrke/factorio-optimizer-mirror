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
- `blueprint/planning/row/RowPlanner.kt` — plans the machine rows (`Row` = `PlannedRow` +
  `Area` + `RowLanes` + machines, declared in `Row.kt`) and the bands: `planRows(failures)`
  returns the ordered rows and records capacity issues in the caller's list, and the lane
  direction. It consumes
  `planner.units` (already north to south) and `assignRowBelts`; the lane direction comes from
  `FeedSides`, which gives every material network one feed side for its whole layout, so a
  producer placed after its consumer still has a defined outlet. `RowLanes` holds at most
  `MAX_ROW_BELTS` fixed belt locations as `RowBelt` values (y, `LaneLoad`, direction,
  io and side), including the product; a mixed input belt also carries its `BeltMerge`
  (merge column, above/below, the two feeder materials and the lane direction) and the
  `sideLoadsTurn` decision, made while planning so placement and routing share it.
  `LaneLoad` (in `layout/entity`) is the belt's two lanes in its own left/right
  frame: both lanes for a plain input, one material per lane for a mix, and only the
  inserter lane for a product. A product belt therefore delivers at most one lane, so
  `blueprintPlan` bounds each output by its producer's lane capacity (the selected
  inserter's `oneLaneCapacity()`, or the requested belt stack for a direct-output
  machine with `stacksOnBelt`) and shrinks the scale rather than laying out an
  overfilled product belt (`planning.md`). `beltFor` and `placeLanes` place the lane and its T
  merge; the merge sits outside the pair of lane rows (far north above, near north
  below, near south above, far south below), at `FIRST_MACHINE_X - EAST_MERGE_OFFSET`
  (three columns west of the row, so its turn clears a fluid lane on the turn row)
  for an east-fed lane and `row.right + 8` for a west-fed one. `planning/plan/BeltRows.kt` holds the
  greedy packing (`packRowBelts`, `beltRowBudget`): every capacity-safe input pairs, lowest rate
  first, one material per lane. An import anchors its pair to east so it stays straight; two
  produced feeds from opposite directions stay separate. An over-capacity input only pairs for a
  single-recipe row that would otherwise drop a belt row (or its product), and then accepts the
  smaller lane rate. A `PlacedMachine`
  carries its own `production`; `producerRow(material)` scans the planned rows for the row whose
  `plannedRow` equals `BlueprintPlan.producerOf(material)`.
  `MachineInserterPlacer` places the machine-edge inserters and
  `BandInterfacePlacer` the gap inserters.
- `blueprint/planning/row/FluidLane.kt` — the board-free lane shape: a plain junction pipe above
  every port, a horizontal pipe-to-ground run across every gap (a pair of adjacent
  ends in the two-tile gap between touching machines) and one vertical shaft per
  port, whose ends sit one row inside the lane and on the port tile.
  `blueprint/planning/row/RowFluidLane.kt` assigns the recipe's fluids to the machine ports in
  `prototypeFluidPorts` order — inputs before outputs, each in recipe order. A port tile is
  machine-relative (`machine.top + port.tile.y`), so a machine the band slid down gets a longer
  shaft to the lane. A flow
  with one material but several ports uses the **west** port for an ingredient and
  the **east** port for a result, so ingredients enter from the west and results
  chain east; the EMP's alternate 180° turn plus mirror reverses its port x. It
  decides which side that puts a lane on, the lane row (two rows beyond the row's
  outermost belt; a mixed belt's merge and turn are not part of the outline, the
  merge offset keeps them west of the lane head) and its depth: a side places one
  lane per fluid, each two rows further out than the last.
  `blueprint/planning/row/FluidLanePlacer.kt` puts it on the board: the source or label block and its
  connection run, the horizontal runs, the shaft ends and the tunnel index, skipping a shaft that
  finds no room or is longer than the pipe's underground reach, so only that port is reported as
  missing its lane and the rest of the lane is still built. It plans each run once
  (`tunnelPlan`) and checks exactly the tiles that plan claims, so a run longer
  than the pipe reach (a band whose fluid port is far from its lane head) is
  checked and placed from the same list. A `LaneOutlet` decides where the marker sits: a source or
  label block ends at the shared west column, while an unreused drain (the plan target, a byproduct)
  hands its east junction to the **shared output column** the product belt's connector uses (see the
  trap below).
- `blueprint/planning/plan/ImportExtension.kt` — the shared import bookkeeping: the marker rows
  already claimed, the import feeds to trim, the pinned marker tiles and the
  pole/compaction west bounds. The feeds are also the source of truth for what an
  import owns; no separate tile index is kept. The `drainOutlets` are its east mirror: the lane
  tails and side ports whose marker waits for the shared output column.
- `blueprint/placing/plumbing/FluidFeeder.kt` — supplies every fluid. `placeImports()` lets
  `blueprint/placing/plumbing/FluidLaneFeed.kt` place a lane for every fluid of every row that gets
  one (north and south side) and records the port tiles those lanes reach. The lane is the only
  feed: a machine input or output a lane was meant to serve and did not reach is reported, with
  `(no fluid lane)` / `(no fluid port)` for an input and `(no fluid lane)` for an output; a port
  the table gives no side has no lane to miss either, so an input without one is reported as a
  missing lane too. The plan target's output is skipped there, because `placeDrains()` drains it
  through its lane or its own marker; a side port has no lane at all. There is no routed input
  fallback. A lane carries one
  `(fluid, flow)` pair, so a fluid that is both an input and an output
  gets a feed lane and a drain lane; `connectLanes()` joins the drain back into the feed after the
  other routes. It starts on a free tile beside the drain tail, east first and then the far side,
  so the first step may already dive; the start heads away from the tail, so a diving entrance
  keeps its mouth on the tail's side. Only when no side is free, or no route exists, is the link
  reported.
  `placeDrains()` closes every fluid output no lane reached with a marker that deletes the fluid, so
  the machine's output tank never fills: the plan target's output, and a **byproduct** whose port
  is on a side edge, where no lane row can reach it. An **east** side port is handed to
  `blueprint/placing/plumbing/FluidOutputColumn.kt`, whose straight run starts on the port itself
  (so a belt beside the plant is buried under) and whose blocked run is routed to the shared
  output column; a west side port, and a north/south port the lane missed, still gets a marker
  routed beside the machine, because an eastward run from a west port starts on the machine's own
  tile. That route takes the port the table assigns the flow (not the machine's first output
  port, which may give the other result) and uses the same A* path;
  a blocked output port is reported instead of left as a stub, while a source such as the offshore
  pump has no port table and is skipped. The finished layout is validated again:
  `LayoutValidationFluid.kt` requires every same-material network to end at a source, a machine
  output or a drain, and `LayoutValidationPorts.kt` checks that every fluid port of a plan machine
  holds a pipe carrying the recipe's fluid, with the port tile as the issue's area.
- `blueprint/placing/plumbing/FluidOutputColumn.kt` — puts every unreused drain on the shared
  output column east of the factory and routes a drain whose straight run is blocked;
  `FluidRouting.kt` holds the free-tile predicate and the start-and-route helpers it shares
  with `connectLanes`. A fluid route always starts on a free tile — a marker source, or one tile
  east of a lane tail — so it may begin with an underground run. The marker sits one tile west of
  the port and searches its row **outward from the port's edge** (`portEdge`: north for a north
  port, south for a south or side port), so it moves away from the row instead of across it. The
  pass runs after the rows are placed (`placeRows`), so the belts and inserters a shaft buries itself under
  already stand. The electromagnetic side-port chaining and the full column contract are traps
  below.
- `blueprint/placing/routing/ImportTrimmer.kt` — moves every import marker to one common column and
  removes the straight belt prefix in front of it (`lastStraightEast`). Only a
  straight run decides the column; a mixed feed that turns before its merge stays
  inline instead of dragging every marker west. `blockedColumns` derives import ownership from the
  feeds: connector labels lie west of `IMPORT_FEED`, a fluid feed owns its source block, and an
  eastward belt on a row of `importFeeds` carrying that feed's material is the straight prefix.
  Everything else is foreign; underground entries count as entities, so a tunnel is blocked by the
  entries on its other rows even though its span has no entity. The shared column is the feed tile
  just east of the marker strip — the anchor `BeltEndConnector.placeSolidConnector` takes — so the
  strip occupies `column - width until column` and the column is capped at `blocked`, keeping every
  foreign tile right of the strip; when the cap leaves no tile east of `IMPORT_FEED`, the trim falls
  back to the inline marker. Every import marker ends one tile before `IMPORT_FEED` in
  `blueprint/layout/LayoutPlacer.kt`, so its size only changes how far west
  it reaches and every marker design routes the same feed belt. A **fluid** source block is placed
  on that same column before routing, sharing the solid marker's east edge because a fluid marker
  is a label; `blueprint/placing/routing/FluidFeedLinker.kt` moves it when the solid connector
  column changed, then joins its lane head with a pipe-to-ground run
  along the lane row (`FluidFeed` in `blueprint/planning/plan/ImportExtension.kt`). The block keeps
  three tiles to its lane head, so the block's own end and the run's two ends touch and no surface
  pipe stands in the row; the column search never steps west of `IMPORT_FEED`, so a block with
  nothing better left stands there uncompacted.
  Without solid imports the column is the shared fluid marker column, so the
  stacked lane markers still share one column. The marker, link and head are
  pinned so compaction shifts them as one group. The link is not pre-checked for
  room: the lane row was laid before any route ran, so a link that would overlap a
  placed tile or touch a foreign fluid is placed, rejected by `validateLayout` and
  rolled back, keeping the previous marker and link.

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
  returns `null` from `lastStraightEast` for it.
- **The trimmed import marker strip must stay left of every foreign entity.** The shared column
  is capped at `blockedColumns`. Only the straight prefix counts as import-owned. Underground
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
