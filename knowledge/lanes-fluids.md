# Belt lanes and fluid lanes

How a row's belts and pipes are shaped: the lane frame, mixed rows, import
trimming, fluid ports, lane shape and the feeders. Load this file when you change
`RowBeltPlacement`, `planRows`, `placeRows`, `RowFluidLane`, `FluidLanePlacer`,
`FluidFeeder` or `FluidOutputColumn`; the pipeline and the routing machinery are in
`layout.md`.

## Map

- `blueprint/planning/row/FeedSides.kt` — `FeedSides` owns the network split behind every feed
  side: one network per produced material (`consumers + 1`, ordered by mean row east extent), an
  import weighs 1 and stays `EAST`, and `splitFeedDirections` picks the closest-to-half prefix.
  `RowTopology` builds the networks; `planRows` reads the directions; `packRowBelts` pairs feeds only
  from the same side (an import may pair across and anchors the pair `EAST`).
- `blueprint/planning/row/RowBeltPlacement.kt` — `assignRowBelts` owns the topology-aware side and
  slot placement: a product faces its consumer, an input its producer, each side holds two rows, a
  row needing at most two belts gives each side one **near** slot, and a spill-over input shares a
  belt on its preferred side before moving across. `RowRates.producerOrder` carries the producer row
  order the pair feeder uses.
- `blueprint/planning/row/RowPlanner.kt` and `Row.kt` — `RowPlanner.planRows` plans rows and bands;
  `RowBelt`/`RowLanes` carry the fixed belt locations and `LaneLoad`; `BeltMerge` owns the T merge
  geometry and lane mapping, `sideLoadsTurn` the produced outer-lane side feed; `productLoad`
  chooses the product belt's lane in its own frame; `producedOutputLoads` propagates that half load
  to produced inputs; `sidePortGaps` reserves gaps around a lone electromagnetic plant;
  `MachineInserterPlacer` places machine-edge inserters over the free columns and
  `BandInterfacePlacer` gap inserters.
- `blueprint/planning/plan/BeltRows.kt` — `BeltRowBudget`/`packRowBelts` own capacity-safe paired
  packing, import-anchored east pairs, over-capacity rescue only for single-recipe rows,
  same-material direction rules and `oneLaneCapacity`.
- `blueprint/planning/row/FluidLane.kt` and `RowFluidLane.kt` — `FluidLane` owns the board-free lane
  shape (junctions, horizontal pipe-to-ground runs and vertical shafts) and run direction;
  `RowFluidLane` owns port assignment in recipe order, the one-port-many-fluids choice, lane side,
  `laneRow` (beyond the belts, including the mixed-belt turn row) and depth. `FluidLanePlacer`
  places the planned lane, its outlet and its shafts, reporting a port it had to leave out.
- `blueprint/planning/plan/ImportExtension.kt` — shared import/drain bookkeeping: marker rows, feeds
  to trim, drain outlets, pinned tiles, `fluidMarkerEast`, `poleWestBound` and
  `compactionWestBound`. `FluidFeeder` supplies every fluid through lanes only (no routed input
  fallback), drains unreached outputs, joins a drain lane back to a feed lane and keeps a touching
  neighbour's matching output port as a direct connection. `FluidOutputColumn` puts every unreused
  drain on the shared east column and routes blocked runs; `FluidRouting` holds the shared
  free-tile/start helpers.
- `blueprint/placing/routing/ImportTrimmer.kt`, `FluidFeedLinker.kt`, `DeliveryPreparation.kt` —
  `ImportTrimmer` moves solid connectors and fluid blocks to one west column (only the straight
  prefix counts; the column is capped by foreign entities and lane heads);
  `FluidFeedLinker` moves fluid blocks with it and joins each to its lane head by a validated
  pipe-to-ground run; `DeliveryPreparation` reserves sinks, approach tiles and sources and builds
  the import and produced deliveries, pinning mixed merges and U-turn feeds.

## Traps

- **A feed side is a whole-material network decision, not a per-row half split.** The product side
  is the opposite of the feed side; do not reintroduce a per-row outlet order.
- **A lane load lives in the belt's own left/right frame, not the compass.** `LaneLoad.laneAt` is
  the one mapping; a turn keeps the slots, and a perpendicular meeting compares the receiving lane
  rather than the material set.
- **A produced output keeps its half load through its route and consumer handoff.** The planner caps
  each solid product at one lane; `validateLaneCoverage` reports a connected tile that claims a lane
  no compatible feed supplies, and the stretcher never swallows a mixed or half belt.
- **Never merge a row's fluid lanes by material alone.** Keep one lane per `(material, flow)`;
  `FluidFeeder.connectLanes` joins a drain to its feed. Fluid validation compares materials, not
  only occupied tiles.
- **Every unreused fluid drain leaves on the shared output column, and that column is the
  connector's.** Fluid markers go in before compaction, the product connector after it;
  `BeltEnd.fluidMarkerWidth` is the one marker width.
- **The import trim only moves markers east of `IMPORT_FEED`, and only the straight prefix is
  import-owned.** A mixed feed that turns before its merge stays inline; every marker strip stays
  left of every foreign entity and underground entry.
- **A pipe-to-ground's stored direction is the run's travel direction; the blueprint writes its
  mouth.** Only an input end flips on the wire. Adjacent ends are a run, not a plain pipe, and only a
  plain pipe joins on every side.
- **The budget is belt rows, not materials.** A row needing more pairs than its inputs can form is
  reported; a wide band forces crossings, and a multi-link band longer than nine machines can leave
  inserters outside pole coverage (`DirectFeedModel`).