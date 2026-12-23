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
  machine) and shrinks the scale rather than laying out an overfilled product belt
  (`planning.md`). `beltFor` and `placeLanes` place the lane and its T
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
  plant gives its fluid results through boxes on its west/east edge, where no lane row runs. Every
  second plant is turned 180° (`Direction.WEST`) **and mirrored**, which reverses its port x; a
  plant's east result box faces the next plant's west result box across the shared edge and the
  boxes connect directly, with no pipe between them. `FluidFeeder.placeDrains` must treat that as
  connected, not as `output port blocked`, and only the free east port at the row's end gets a sink
  marker. It works only for a same-recipe neighbour: the band search keeps several fluid-using
  plants out of a mixed band with another recipe or factory (`mixesElectromagneticPlants`), and a
  lone plant in a mixed band gets a reserved gap on each side (`sidePortGaps`). The electrolyte
  rows
  (`http://localhost:8080/#/24/electrolyte/FSXmor/1/1`,
  `http://localhost:8080/#/45/electrolyte/CFSXbmor/1/1/10/-`) and every quantum-processor row on
  Aquilo and space platforms are the cases. The rule only works when the machine has two result
  ports for the same fluid.
- **Every fluid drain leaves on the shared output column, and that column is the connector's.** The
  drain column is the mirror of the import column: one column east of the factory where the product
  belt's connector and every unreused drain's marker stand, so their blocks line up. The column scan
  starts at the board's last tile (`endX - 1`) and steps east until it is free on every drain row;
  only the drain rows matter, because the feed is a pipe end there, while the marker block starts at
  `feed + 1`, east of every placed entity by construction. A drain lane keeps its junction tail and
  starts its run east of it; a **side port starts the run on the port itself**, with the first
  pipe-to-ground end on the machine's pipe connection and its mouth toward the machine — exactly
  like a lane shaft's bottom end — so a belt beside the plant is buried under instead of
  overwritten. The fluid markers go in **before compaction** (their runs reach the column with the
  pipe tier's longest tunnels, and the markers are the eastmost, uncuttable tiles, so a seam can
  only move the column as a whole); the product connector goes in **after it**, because any seam
  west of a connector placed early drags it back over the routes — it finds the block from its own
  fluid markers (`drainColumnWest`) and starts on the block's west edge, so a shifted column and an
  entity east of it cannot move the connector, and the whole marker starts there whatever the
  connector's own width. `fluidMarkerWidth` is `1` for the
  cheat sink and `3` for the label and every real chest: a chest cannot carry a fluid, so a real
  chest still drains through the label block. Both drain designs start on that same tile, one
  column east of `feedColumn` and the first tile of the connector's strip, so their topLeft
  matches; a label sits on the block's middle tile (`feedColumn + 2`), a **cheat sink** is the
  single first tile (`feedColumn + 1`), so the product's loader takes the sink's column and the
  chest follows two tiles east of it — placing the connector at `endX - 3` left the loader two
  tiles west of the sink (the reported railgun-turret URL: `CFSXabmr` came out two columns narrower
  than `CFSabmr`). A drain whose fluid another lane on the row feeds back in keeps the west block
  + east link. A straight run whose surface ends are taken is **routed** from the outlet's free
  side to the column with the same start/route the lane link uses; the route's first tile is the
  outlet, so `placePath` places it as a plain pipe when it is free and the outlet's reservation
  keeps the route from reusing it. A free outlet that would touch another fluid is reported as
  `(output is blocked)` instead, and a one-tile straight run is a plain pipe too, so
  `placeFluidOutlet` applies the same check. A run that finds no way is reported as
  `(no pipe route)`; a plain port pipe that pushed the first end onto a belt is what reported
  `overlap at (37,47)` on `#/1/promethium-science-pack/CFSbmpr/1/1/10/-`. The reported lubricant
  URL drained its product at `(29,22)` beside the heavy-oil feed, and the electrolyte side port
  detoured `(64,21)→(64,23)→(63,23)` because the marker search only stepped rows. Evidence:
  `BlueprintFluidDrainLayoutTest`, `aFluidOutletSitsOnTheColumnTheSolidConnectorUses`,
  `aFluidOutletStretchesItsRunAcrossTheGap`, `theFluidDrainSharesTheProductConnectorColumn`,
  `theCheatDrainSharesTheProductLoadersColumn`, `theRealChestDrainSharesTheMarkerWestEdge`,
  `thePromethiumDrainBuriesUnderTheBeltBesideItsPlant`, `aOneTileOutletDoesNotMergeAForeignFluid`,
  `aBlockedStraightDrainRoutesAroundTheBelt`, `aBlockedSidePortDrainRoutesFromThePortItself`,
  `aForeignPipeBesideTheSidePortIsReportedInsteadOfMerged`.
- **A feed side is a whole-material network decision, not a per-row half split.** The old
  `laneDirection` halved a row's produced inputs by their producer outlet, so the reported
  logistic-science layout fed its `transport-belt` + `electronic-circuit` lane from the west while
  both producers (the south foundry and the north circuit row) handed their products to the east:
  each trunk ran east and then reversed across the layout to the merge at `(7,20)`. `FeedSides`
  now weighs whole networks (`producer row + consumers`), orders them by the mean row extent and
  splits by cumulative weight, so imports reserve east and a heavier network can move the boundary.
  The product side is the opposite of the feed side; do not reintroduce a per-row outlet order.
  Evidence: `theReportedLogisticScienceOutputsFollowTheirFeedSide`, `FeedDirectionsTest`.
- **A westbound product belt fills the other lane.** `productLoad` picks the lane farther from the
  machines in the belt's own frame (`left = (side == NORTH) == (direction == EAST)`), so flipping
  the product side also flips the filled lane. Do not hard-code the north/south side to a lane.
- **A lane load is in the belt's own left/right frame, not the compass.** `LaneLoad.left` is
  north for an eastbound belt, south for a westbound one; `laneAt(direction, side)` is the one
  place that maps a neighbor side to a lane. A turn keeps the slots, so the merge tile's load is
  also the lane's load. A half product belt fills only the lane farther from its inserters
  (above the machines: the left lane; below them: the right lane); the other side is `null`.
- **The T merge must use the lane mapping, not just the material set.** Above the lane the merge
  tile faces south: the west feeder fills the right lane and the east feeder the left. Below the
  lane it faces north: west fills left, east fills right. The merge sits outside the pair of lane
  rows (far north above, near north below, near south above, far south below), at
  `row.left - 2` for east-fed mixes and `row.right + 8` for west-fed ones. Getting the side wrong
  looks valid to a material-only check but side-loads the wrong lane; `validateLayout` uses
  `LaneLoad.laneAt` and should report a foreign side-load.
- **A produced pair's west feeder follows the producer row order, not the rate.** `RowTopology`
  gives `RowPlanner` the north-to-south position of every material's producer row, and
  `packRowBelts` puts the **more northern** producer on the west feeder: its trunk comes down the
  open west corridor while the southern producer loops around the east side. This covers producers
  that straddle the consumer and producers on the same side. The lane direction then decides whether
  that is the straight or the turn feeder (eastbound: straight, westbound: turn), and `mergeInto`
  applies the same order to a spill-over pair. Imports and materials without a producer row keep the
  rate/import choice. Choosing by rate put iron plate on the east turn feeder in the reported
  production-science (`http://localhost:8080/#/1.0/production-science-pack/CFLSbmrv/1/1/50/-`),
  roboport (`http://localhost:8080/#/2.0/roboport/CFLSbmrv/1/1/50/-`) and speed-module-3
  (`http://localhost:8080/#/0.5/speed-module-3/CFLSbmrv/1/1/50/-`) layouts, and the router could not
  reach it (`iron-plate … (no route)`). The satellite layout
  (`http://localhost:8080/#/1.0/satellite/L/1/1/50/-`) is the same-side case: iron plate's producer
  row is north of the electronic-circuit row, so the circuit feed is straight and iron plate turns.
  Evidence: `aNorthernProducerTakesTheWestStraightFeeder`,
  `aMoreSouthernProducerTakesTheStraightFeeder`, `aWestboundPairKeepsTheNorthernProducerOnTheWestFeeder`,
  `theReportedProducedPairsRouteBothFeeds`, `theReportedSatelliteUrlUsesTheNearBeltsForItsProducedPair`.
- **A row with at most two belts only uses its near rows.** The near belt is always the easier one to
  reach, so `topologyPlacements` gives each side one group and `solveRowShape(nearOnly = true)` offers
  no far slot. Two groups that both prefer the same side therefore split into the near north and the
  near south row instead of near + far on one side; far rows are for rows needing three or more
  belts. The satellite layout needs this: its radar row pairs iron plate with electronic circuits and
  the mixed lane's merge then sits between the belt and the machines, not on the crowded south edge
  where the circuit trunk could not route. Evidence:
  `theReportedSatelliteUrlUsesTheNearBeltsForItsProducedPair`.
- **A produced turn feeder on an outer lane feeds the merge from its open side; only an import or
  an inner lane U-turns.** The reported chemical-science URL paired an iron import with a produced
  plastic feed: the import anchored the lane east, so plastic became the turn feeder and the
  U-turn added a turn tile and a west-facing approach. `planRows` records the decision on
  `RowBelt.sideLoadsTurn` (an outer row and a produced turn material); `placeRows` leaves both
  tiles out and `DeliveryPreparation` routes the trunk to the turn column on the merge row,
  facing the merge, both reading that one field.
  The merge tile stays the **straight belt fed from both sides**: one feeder fills each lane, and
  its turn into the lane keeps the slots. Do not feed the lane directly with the turn trunk: a
  full belt side-loads only one lane, backs up, and the two materials fight for the same lane.
  The reported sulfur/engine-unit merge at `(8,36)` is the same shape and needs the same
  north-to-west feed.
  An import keeps the U-turn because its marker route is west of the row; an inner row keeps it
  because the lane blocks the direct approach. Evidence:
  `theReportedChemicalScienceUrlSideLoadsItsProducedTurnFeed`, `BeltMergeTest`.
- **A mixed feed that turns before its merge must not set the import column.** `ImportTrimmer`
  returns `null` from `lastStraightEast` for it, and only the straight feeds choose the common
  column. Treating the old `start.x - 1` fallback as a real end drags every marker west and the
  layout looks untrimmed.
- **The trimmed import marker strip must stay left of every foreign entity.**
  `ImportTrimmer.blockedColumns` returns the westmost entity that its feeds do not explain, and the
  shared column — the feed tile east of the strip — is capped at `blocked`, so the strip
  (`column - width until column`) leaves no foreign entity west of or level with the markers. Only
  the straight prefix counts: an eastward belt on an import feed's row carrying that
  feed's material is import-owned, while a turn, another material or another row is not. An
  underground entry is an entity too, which catches a perpendicular tunnel whose span has no
  entity on the import row; `hasTunnelUnder` is gone. If the cap falls below `IMPORT_FEED + 1`,
  fall back to the inline marker. Without the cap a marker moved onto a
  tunnel span leaves a loader above the run (the reported utility-science URL's copper-cable
  tunnel under the coal import). Evidence: `ImportTrimmerTest`,
  `theReportedUtilityScienceUrlKeepsTheProductRowClear`,
  `realCheatBlueprintsAreValid` (`assertNoLoaderOverTunnel`).
- **The target product row is a routing wall from the placed output belt east, but the
  connector itself must not exist while the other feeds route.** `reserveTargetOutput` only
  calls `LayoutPlacer.reserveRow`, so a produced feed may still go around the row's west side
  but must tunnel to cross it. The connector is placed after compaction — at `board.maxX + 1`, or
  on the shared output column a fluid drain set — then the product belt is routed last (with the
  half-lane load) and may tunnel under a crossing belt. Placing the connector before routing
  widens the route-search area and pushes a feed like the utility-science LDS belt east of the
  marker; placing it before compaction instead drags it over that LDS belt, because a seam west of
  it moves the connector but not the belt. Leaving a belt east of the finished connector is
  reported in `failures`. Evidence: `theReportedUtilityScienceUrlKeepsTheProductRowClear`.
- **A produced output keeps its half load through its route and consumer handoff.** The planner caps
  each solid product at one lane. `RowPlanner` copies the actual outlet load onto plain produced
  inputs and records it for turn/approach tiles; `DeliveryPreparation` and `DeliveryRouter` carry it
  through `placePath`, and `BeltEndConnector` gives it to output tunnels. Imports remain full.
  `validateLaneCoverage` reports a connected conveyor tile that claims a lane no compatible
  straight, perpendicular, underground, loader or inserter feed supplies. A single-material
  perpendicular feeder may supply the target's near lane. Isolated entities and connector starts
  have no boundary to check; splitters keep their existing internal-distribution checks.
  `LaneLoad.takesStraightFrom` remains a compatibility check and may allow a fuller single-material
  target; the coverage check requires that target's extra lane to have its own feeder. `feedsInto`
  applies the same compatibility rule at tunnel ends and requires mixed targets to match lane for
  lane. `placePath` forwards the load to surface belts and `placeEnd`, so corners and tunnels stay
  half. Underground ends and splitters carry a `LaneLoad` too, so mixed belts keep their frame. The
  stretcher still swallows only a full plain belt or a straight pipe and never grows an entrance
  into a splitter: it never swallows a mixed or half belt, and compaction never splices a mixed belt
  into a tunnel. Evidence: `theReportedProcessingUnitUrlKeepsCopperPlateOnOneLane`,
  `aHalfBeltDoesNotFeedAnUnfedFullBeltLaneStraight`, `aSecondLaneMayBeFedFromTheSide`,
  `everyProductStartsOnItsOwnOutputBeltWithItsLoad`,
  `aProducedRouteKeepsItsHalfLoadThroughACorner`, `aHalfLoadSurvivesAnUndergroundRun`,
  `aSplitOffAHalfTrunkKeepsTheHalfLoad`, `aMixedBeltRunsThroughAMixedTunnel`,
  `aFullBeltDoesNotFeedAHalfTunnel`, `aHalfBeltDoesNotFeedAMixedBeltStraight`.
- **Where belts meet perpendicular, compare the receiving lane, not the material set.**
  `sameMaterialsAs` ignores lane order and accepts a mixed source wherever the target has the same
  materials. A lane head that is not fed from behind turns the run and keeps the source's lane
  frame (`takesStraightFrom`), so a mixed source may turn into the T-merge head or a tunnel exit;
  a side-load into a belt fed from behind needs a single-material source in the target's near lane
  (`LaneLoad.laneAt`). `takesPerpendicular` applies both and `SeamGrid` uses the frame rule for a
  corner. A mixed source never side-loads, and `BeltRouteRules` counts it as foreign even when it
  carries the routed material. Evidence: `aMixedCornerWithSwappedLanesIsNotDropped`,
  `aMixedBeltTurnWithSwappedLanesIsAForeignSideLoad`, `aMixedBeltTurnsOffAMixedTunnel`.
- **The budget is rows, not materials.** `packRowBelts` pairs only as many inputs as are needed,
  prefers the ones whose rate fits a lane, and never pairs a fluid or an output; `bandBeltFits(plan)`
  must read the arranged machine rates, not a raw material count. A row that still needs
  more disjoint pairs than its inputs can form reports a failure; silently dropping a belt leaves a
  machine unfed. The band search only counts lanes, so `failingBandGroups` re-packs the finished
  rows with `rowBeltPacking` and rejects a band whose produced feeds land on opposite sides; that
  band becomes its own rows. Evidence:
  `aSixInputRowMixesThreeInputPairs`, `producedInputsPairOnBothFeedSides`,
  `anOverCapacityInputPairsBeforeTheRowLosesABelt`, `aBandWithOppositeProducedFeedsIsRejected`,
  `aRowThatCannotFitReportsTheMissingMaterials`, `wideLayoutIsStable`. See `packRowBelts`
  (`BeltRows.kt`) and `failingBandGroups` (`BandFitValidation.kt`).
- **A machine's port table is authored north-facing, in recipe-assignment order.**
  The sanitized dump has no `pipe_connections`/`fluid_boxes`; `prototypeFluidPorts` is curated
  from the Wube prototypes as literal tiles in the prototype's north-facing orientation, then
  turned to `blueprintMachineDirection` and reflected when the blueprint mirrors the machine.
  `Factory.size` is only the pivot for that turn and reflection. The resolved order is
  load-bearing: inputs first in the recipe's fluid order, then outputs, and a turn keeps it.
  Do not re-sort the table, and do not infer an input from "north/west": the cryogenic plant,
  foundry and oil refinery take on the north edge and give on the south edge (180° placement), and
  the electromagnetic plant's input boxes face north/south (90° clockwise). A pipe on the wrong box
  shows up as a fluid that never arrives while the machine's other fluid works. With one material on
  several ports the west port is the ingredient and the east port the result, so an ingredient and a
  result never share an edge; a machine whose only input port is the west one has no lane and is
  **reported** instead of fed — that restriction is deliberate. A quarter turn moves a port by tile
  index around `Factory.size`, so it assumes a square footprint. The boiler and heat exchanger are
  non-square port machines, so they are placed north or south only (the 180° turn is valid for a
  rectangle), pinned by `everyNonSquarePortMachineIsPlacedNorthOrSouth`; both are placed south, with
  water on the west/east side boxes and steam on the south lane. Their west water port has no lane:
  `Factory.chainedFluid` lets the feed place one source marker on the first machine's west port and
  treats the following machines as fed through the touching east/west boxes. Evidence: the four
  reported URLs in `BlueprintFluidPortLayoutTest`, `chainedSteamMachinesShareOneWaterFeed`. See
  `decisions.md` (2026-10-27).
- **Never merge a row's fluid lanes by material alone.** A fluid can be both an
  input and an output of the same machine (vanilla `coal-liquefaction` takes and
  gives heavy oil), and the input and output ports usually sit on opposite edges.
  The old `RowFluidLane.fluids` took its candidates from `row.machines.first()`
  and returned a material once per occurrence in `inputMaterials +
  outputMaterials`, while `assignedPort` preferred the input port. A both-way
  fluid therefore got two lanes over the *same* input port (the second shaft
  could not fit and was silently skipped) and its output port was never drained;
  a band row got no lane at all (the `interfaces` guard returned early), and a
  row whose first machine takes no fluid missed a later machine's fluid. Keep one
  lane per `(material, flow)` and let `FluidFeeder.connectLanes` join the drain
  to the feed on the row's east side. Evidence:
  `aFluidThatIsBothInputAndOutputJoinsItsTwoLanes` in
  `BlueprintFluidLaneLinkTest`, and `heavy-oil --planet=vulcanus` in the CLI.
- **Fluid validation compares materials, not just occupied tiles.** `validateFluidPorts` requires
  the plumbing on a port to carry the recipe's fluid; a wrong-fluid pipe remains an error even when
  a touching neighbour could connect directly. `validateFluidNetworks` joins only mutual links
  between equal materials and registers a machine output as a source for the fluid on its port, so
  adjacent fluids cannot lend each other a source. Evidence: `aPipeCarryingAnotherFluidDoesNotFillAPort`,
  `adjacentFluidsDoNotShareASource`, `aMachineOutputDoesNotSourceAnotherFluid`.
- **A pipe-to-ground's blueprint `direction` is the side its surface pipe attaches
  on, not the run's travel direction.** `LayoutEntity.facingDirection` returns
  `PipeToGroundEntity.mouth`, and the entity JSON writer (`BlueprintEntityJson.kt`)
  and the preview both use it; the wire direction therefore flips **only the input end**
  (`Io.INPUT`) and leaves the output end as stored. The internal convention is
  "store both ends with the run's travel direction". A shaft that dives from a lane
  above a machine therefore stores its **lane-side end as `INPUT`** and its
  port-side end as `OUTPUT`, both with `Direction.SOUTH`; the writer then emits N at
  the lane end and S at the port. Assigning the io the other way round (output at
  the lane, input at the port) serializes **both ends 180° off**, which the user saw
  in game as "tunnel ends are N/S but both turned around". Check the direction in
  the encoded JSON (`--json`: `0` N, `4` E, `8` S, `12` W), not only the internal
  `Io`.
- **There is no free row between the input belts and the machines.** An AM3 row has
  the inserter row on `factoryTop - 1` and its input belts on `factoryTop - 2` and
  `factoryTop - 3`, so a fluid lane placed there would displace a belt — the user
  rejected exactly that twice. The lane belongs **two rows beyond the outermost
  belt** (`min belt - 2`, `max belt + 2`), with the tunnel's lane-side end in the
  single row between (`- 1`/`+ 1`). The lane row has a **junction pipe above every
  port**, joined across each gap by a horizontal pipe-to-ground run (a pair of
  adjacent ends in the two-tile gap between touching machines). Do not replace
  those runs with surface pipes: the surface line walls the row off, while the run
  is what the player walks across. A lane derived from the near belt instead of the
  outermost belt lands **on the far belt row**, `board.isFree` fails on the belt
  tiles, so the lane finds no room and its port is reported as a missing lane
  (evidence: `lubricant` lane planned at `y=95` over belts on `y=95/97`, then
  `no fluid lane`).
- **A fluid lane may use a mixed belt's turn row because the U-turn feeder enters head-on.**
  A mixed lane's merge sits one row outside the belt and its turn tile two rows outside, at the
  row's west/east edge; the lane row is read from the belts alone (`RowFluidLane.laneRow`), so the
  outermost mixed belt's lane can land on its turn row. A produced turn feeder on an outer lane
  feeds the merge from the side instead, so it never occupies the turn row; the head-on rule
  below only governs the remaining U-turns. `DeliveryPreparation.sinksOf` feeds the U-turn tile from the
  row **beyond** the turn (its facing row), not from the tile on the lane row
  beside it: that side tile is where `FluidLaneFeed`'s pipe-to-ground link surfaces, and a link
  end there would leave the feeder without a tile to stand on. Two mixed belts whose turns face
  each other over one gap (the six-input, three-pair row) cannot both enter head-on, so the duplicate
  head-on tile is rejected and both keep the side feed on the turn row. A factory one or two tiles
  high would park each head-on feeder on the *other* turn tile instead; no plan builds such a row
  today (only the 2x2 steel furnace and recycler are that flat, and a row of either takes at most one
  mixed pair), and one would surface as a `foreign side-load into …` validation failure rather than
  lose the feed quietly. `FluidLaneFeed` puts every fluid source block on the shared import marker
  column and steps it west only until every block and link fits. Evidence:
  `aMixedBeltTurnRowKeepsTheLaneHeadClear`,
  `aMixedBeltTurnRowKeepsItsFluidLaneConnected`,
  `aSixInputRowMixesThreeInputPairs`,
  `theReportedUtilityScienceUrlCompacts`.
- **A burner furnace's fuel belt fills the inserter row and leaves the small pole no tile.** A
  stone furnace row with coal and ore on two belt rows packs both machine columns with inserters
  (a short one for the near belt, a long one for the far belt). A small pole then has no free tile
  in its 5x5 supply area, so the reported copper-plate URL shipped 14 unpowered input inserters.
  Merging fuel and ore onto one belt (one material per lane) leaves a single short inserter and a
  free column for the pole. `packRowBelts` now pairs every capacity-safe input, and an import
  anchors its pair east so it stays straight. Evidence:
  `theReportedCopperPlateUrlPowersEveryInserter`,
  `anEarlyStoneFurnaceSharesTheOreBeltWithItsFuel`.
- **Two produced feeds from opposite directions must not share a belt.** An import anchors a pair
  to east and stays straight, so it may pair across directions; two produced feeds may not,
  because one would have to cross the row to reach a merge at the other end. A cross-direction
  produced pair moved a utility-science feed and its turn onto the acid lane's row, leaving
  `sulfuric-acid … (no pipe route)`; `packRowBelts` now leaves those two on separate belts.
  Evidence: `realBlueprintsAreValid` for `utility-science-pack`.
- **A wide band forces belt crossings, and a multi-link band longer than nine machines can leave
  inserters outside pole coverage.** `GROUP_MAX_MACHINES = 10`
  (`blueprint/planning/band/DirectFeedModel.kt`) is a pair's ceiling; a band with more than one link
  stays at `MULTI_LINK_MAX_MACHINES = 9` so its row remains powerable. Rows above a band then have
  to reach past it, and a belt that crosses
  another belt can only tunnel. Evidence: the reported `advanced-circuit` URL's
  copper-cable feed tunnels where its cable row joins a band
  (`advancedCircuitUrlRoutesEveryFeed` locks that in). Since plastic is
  planned, its extra row also forces the electronic-circuit feed to tunnel; on a plan
  without that row the lane tail beside the machines blocks the straight column and
  the router turns east one column and comes back on the surface. Line breaking a band
  too wide is a deferred follow-up, not a bug in the router. See
  `LayoutRouter.beltProfile` for the route costs.
- **One imported fluid can span more than one pipe network.** `FluidLaneFeed` lays a lane
  per row and each lane gets its own inline source, so a plan that feeds the same fluid to
  two distant rows (the `utility-science-pack` plan's battery row and its processing-unit
  band both take sulfuric acid) has two disconnected networks. Both are fed; do not assert
  that one fluid is one network. `fluidNetworkProblems` instead requires every network to
  reach a source. Evidence: `realBlueprintsHaveValidPlumbingAndConnectedNetworks`
  (`utility-science-pack`).
- **A row has four solid belt locations, so a fifth solid lane only fits as a mixed belt.**
  `rowShape` in `RowPlanner.kt` ranks inputs and outputs together and zips them onto two top
  and two bottom locations (near/far each), at most `MAX_ROW_BELTS`; every input
  belt is end-fed by `DeliveryPreparation.sinkOf`, so the old below-row
  side-load into the row's product columns is gone. A row that needs more pairs
  than its inputs can form is reported (`row needs N solid belt rows`), and a
  missing target product belt is reported too (`<target> has no output belt on its
  row`); a plain recipe such as `flying-robot-frame` (four solid inputs plus a
  product) fits through one mixed belt. Recognize a genuine routing failure by
  `foreign side-load into …` while the row still has a free input lane, not by
  compaction rejecting every corridor. See `packRowBelts` (`BeltRows.kt`).
- **A fluid marker is placed on the shared import column *before* routing; the trim only moves it
  east.** `FluidLaneFeed` puts every fluid source block end on `IMPORT_FEED - 1` unconditionally
  (the label on `IMPORT_FEED - 2`, the solid label's column), with no near-lane fallback. The
  connection run then leaves the west corridor as one buried span. Placing the block beside the
  lane head instead surfaces its two ends right on a mixed belt's turn tile, so a produced feeder
  whose merge needs that tile cannot route at all; the failed layout then skips the trim and the
  fluid marker never joins the solid column (the reported
  `#/2.0/rocket-fuel/CFLSbgmr/1/1/50/-`). A link longer than the pipe's reach splits on two free
  tiles (`tunnelPlan(..., freeSplit = true)`), so it never surfaces on a belt standing on the lane
  row. `FluidFeedLinker` moves a block only east with the solids; the trim is all-or-nothing, so a
  block that cannot follow keeps every marker on the untrimmed shared column. Its **surfaced ends**
  still matter: the U-turn feed takes the tile on the row beyond the turn (see above); the
  processing-unit gas lane is the case that used to be dropped and reported
  `petroleum-gas … (no pipe route)`. Evidence: `aMixedBeltTurnRowKeepsItsFluidLaneConnected`,
  `theReportedRocketFuelUrlSharesOneMarkerColumn`.
- **A reserved fluid port must not cost an input inserter.**
  `MachineInserterPlacer` spreads the short/long pattern over the free columns and
  falls back to the machine's last column (normally kept for a pole) when the port
  takes one. The old bug laid the pattern over `0 until width - 1` minus the top
  port columns, then zipped it; an AM3 has exactly three edge columns and the port
  took the middle one, so the long inserter to the far belt fell off the end. The
  symptom is a fluid row whose far input belt is never unloaded although its near
  belt is; the ASCII shows one `^` per machine instead of two, and the blueprint
  JSON has a `fast-inserter` but no `long-handed-inserter` on that row.
- **A long-handed inserter reaches two tiles in both directions.** It picks up
  *and places* items two tiles from its own tile, not one tile behind like a short
  inserter ([Factorio wiki](https://wiki.factorio.com/Long-handed_inserter)).
  `LayoutValidationInserter.checkDrop` therefore uses the same `reach` as
  `checkSource`, and an output belt on the far row (`factoryBottom + 3`) is valid.
  Do not "fix" a far output to the near row or validate its drop at
  `tile - direction.step`.
- **`InserterTier.entries` is not the picker.** The burner and long-handed
  inserters are kept for the dump and the row layout's far-lane inserter but are
  `selectable = false`, so `LogisticsConfig.availableInserters` is the only list the
  UI, the URL decoder and `--inserter=` may use. Their codes still decode and then
  clamp to the default tier.
