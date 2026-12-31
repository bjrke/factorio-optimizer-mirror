# Blueprint layout

The ordered pipeline that turns a `BlueprintPlan` into a `Blueprint`, and the grid, routing,
compaction and printing machinery it runs. Load this file when you change a layout stage, a route,
compaction, poles or the blueprint output; belt lanes and fluid lanes are in `lanes-fluids.md`.

## Map

- **Pipeline and read-back.** `blueprint/planning/blueprintPlan` builds the plan;
  `blueprint/RowLayout.kt` owns `rowLayout`, whose KDoc records the load-bearing pass order, the
  shared `LayoutIssue` list and the failure gates; `LayoutResult` owns `blueprint()`,
  `layoutDump()` and `issues`; `blueprint/printing/model/Blueprint.kt` owns the printed model.
  `blueprint/flow` is the candidate material-flow graph (`MaterialFlow`, `FlowGraph`,
  `ConveyorFlow`, `UndergroundFlow`, `PlumbingFlow`, `InserterFlow`); the web preview filters and
  traces it for its flow curves.
- **Layout kernel.** `blueprint/layout/LayoutPlacer.kt` is the one editing surface and hides the
  private `LayoutBoard`/`TileGrid`/`RowReservations` kernel; it owns the fixed rectangle, live
  extent, reservations, snapshots and bounds check. `LayoutPlacement.kt` places single-tile
  entities; `LayoutTunnels.kt` owns surface/underground ends and `tunnelPlan`; `Tunnels.kt` is the
  dense tunnel index; `LayoutUnderground.kt` owns pairing, reach and `rebuildTunnels`;
  `LayoutPipes.kt` owns `canPlacePipes`/`touchesForeign`/`Plumbing.joinsAt`;
  `FluidSourcePlacement.kt` owns fluid markers and links.
- **Routing.** `blueprint/placing/route/LayoutRouter.kt` owns the belt and pipe profiles and the
  compact/wide search boxes; `RouteProfile.kt` groups `RouteCosts`, `TunnelRules` and
  `RouteRequest`; `RouteSearch.kt` owns the weighted A* frontier, `RouteNode` and dense
  `RouteGrid`. `blueprint/placing/special/PathPlacer.kt` resolves tile roles and rejects belt-path
  revisits; `blueprint/placing/special/PowerPlacer.kt` covers powered entities, borrows a belt tile
  when no free tile is in reach, and wires poles; `PoleBridge.kt` bridges pole clusters over free
  tiles.
- **Compaction.** `blueprint/placing/compaction/UndergroundStretcher.kt` grows runs and drives
  `UndergroundMerger.kt` once per lane; `CompactionPass.kt` owns the alternating seam loop and
  `LayoutCompaction.kt` owns seam finding, corridor shifts and validation; `SeamGrid.kt` owns the
  flat run grid and search, `SeamSplices.kt` the belt splice rules, `UndergroundSpans.kt` the
  tunnel walls.
- **Rows and topology.** `blueprint/planning/row/RowTopology.kt` owns target-last order, producer
  branches and feed sides; `RowPlanner.kt` owns row geometry, `RowBelt`/`BeltMerge`, `productLoad`,
  `producedOutputLoads`, `sidePortGaps` and `planRows`; `RowPlacement.kt` writes rows;
  `MachineInserterPlacer.kt` and `BandInterfacePlacer` place inserters; `FeedSides.kt`,
  `RowBeltPlacement.kt` and `BeltRows.kt` are mapped in `lanes-fluids.md`.
- **Delivery and imports.** `blueprint/placing/routing/DeliveryRouter.kt` routes solid belts and
  places sink connectors; `DeliveryPreparation.kt` prepares sinks, approach tiles and sources;
  `SplitDeliveryRouter.kt` splits a produced trunk; `DeliveryNetworks.kt` remembers trunk tiles;
  `BeltRouteRules.kt` is the shared belt-tile predicate; `ImportTrimmer.kt` and
  `FluidFeedLinker.kt` share one import column; `FluidOutputColumn.kt` shares the east drain column;
  `blueprint/placing/special/BeltEndConnector.kt` places solid belt ends.
- **Validation.** `blueprint/layout/validation/LayoutValidation.kt` runs the absolute checks
  (`Transport`, `Underground`, `Inserter`, `LaneCoverage`, `Flow`, `Fluid`, `Loader`);
  `blueprint/LayoutValidationPorts.kt` and `validatePower` check the finished layout.

## Belt ends and printing

`blueprint/layout/BeltEnd.kt` owns the end vocabulary, surface allowance and
`fluidMarkerWidth`; `BeltEndConnector` owns the width and anchor geometry. `blueprint/printing` owns
the wire format: `BlueprintJson.kt` writes the envelope and top-level `wires`;
`BlueprintEntityJson.kt` and `BlueprintSettingsJson.kt` are the only domain-to-wire mapping, and
their exhaustive `when`s make a new entity type fail to compile. `ChestWires.kt` derives
`blueprint.wires` from placed entities, while pole wires live in each pole's `neighbours`.

## Tests

The layout suites under `src/jvmTest/…/blueprint/printing` are grouped by scenario (layout, import,
fluid, band, belt end, spoiling, power, serialization). `BlueprintLayoutSnapshotTest` hashes the
serialized JSON of representative plans, so any geometry, entity-order or wire-format change is
deliberate. Run `find src/jvmTest -name '*Blueprint*Test.kt'` for the current list; the
`./gradlew check` gate is in `conventions.md`.

## Traps

- **The pipeline order and failure gates are one contract.** `rowLayout` KDoc holds the order, the
  single issue list and the rule that each gate reads `failures.isEmpty()` at its own point; never
  freeze an earlier snapshot, and never translate issue areas after a skipped trim or compaction.
- **Do not expose the tile grid again.** `LayoutBoard` is private; new stages take the placer.
  Out-of-board queries look empty, so placement searches clip both axes and the full footprint to
  `LayoutPlacer.bounds` before writing.
- **Rollback restores reservations, not just entities.** Failed trim, link, merge and compaction
  attempts use `LayoutPlacer.snapshot`/`restore`; `replaceAll` drops tile reservations by design.
- **Underground pairing, validation and flow share one rule.** Match the far end by material and
  direction, never position (two runs may share a column); the reach comes from the entity, never
  its name; the tunnel index kind is `material.isFluid`.
- **A route belt faces the tile it turns into.** `BeltRouteRules` does not judge arrival direction,
  except the reserved-feed approach check that must stay pinned; a route must stay a simple path
  (`PathPlacer`), because a revisit drops the belt a tunnel exit emptied onto.
- **A tunnel landing beside the goal must head into it.** `RouteSearch.tunnelTargetAllowed` enforces
  the landing heading when `minLandingStraightTiles > 0`.
- **Compaction validates all-or-nothing over the whole layout.** A pre-existing error rejects every
  candidate; `rowLayout` appends `validateLayout` errors so a silently disabled compaction is
  visible. A seam runs along an underground span as a wall, and a post-stretch failure rules out
  that seam rather than aborting the pass.
- **Power is a factory fact, not the negation of fuel.** `FactorySpec.needsPower` decides coverage;
  a pole may borrow a belt tile (rewriting it as a one-tile tunnel) but never an inserter end, and
  the stretcher runs once more after poles. `PoleBridge` follows free tiles, never a straight line.
- **A chest marker is powered.** `poleWestBound` is skipped when `beltEnd.isChest`; a blueprint
  stores its wires explicitly in `wires` and pole `neighbours`, since the game does not rebuild
  them.
- **Scaled belt rates drive strips, not topology.** `RowTopology` ranks producers with whole-machine
  rates; the target stays southmost so a mirrored copy can share its product belt.
- **Target connector and fluid drain share one output column.** Drains go in before compaction, the
  connector after; `placeTargetOutput` keeps the connector clear of every inserter end on its row.
- **Perpendicular belt flow compares the receiving lane.** A single-material perpendicular feed
  emits both the preserved and near-lane candidates for a turn head; a mixed source never
  side-loads. See `ConveyorFlow` and `takesPerpendicular`.