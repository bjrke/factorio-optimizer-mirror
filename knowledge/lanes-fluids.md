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
  neighbour's matching output port as a direct connection. `FluidPortMachine`/`connectsToNeighborPort`
  own the touching-port match that both the feeder and `LayoutValidationPorts` call, so a port-rule
  change is made once. `FluidOutputColumn` puts every unreused
  drain on the shared east column and routes blocked runs; `FluidRouting` holds the shared
  free-tile/start helpers.
- `blueprint/placing/routing/ImportTrimmer.kt`, `FluidFeedLinker.kt`, `DeliveryPreparation.kt` —
  `ImportTrimmer` moves solid connectors and fluid blocks to one west column (only the straight
  prefix counts; the column is capped by foreign entities and lane heads);
  `FluidFeedLinker` moves fluid blocks with it and joins each to its lane head by a validated
  pipe-to-ground run; `DeliveryPreparation` reserves sinks, approach tiles and sources and builds
  the import and produced deliveries, pinning mixed merges and U-turn feeds.
