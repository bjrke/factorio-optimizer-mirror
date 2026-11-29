# Todo

Delete an item's whole section as part of the change that implements it; this
file lists open work only.

- https://bjrke.gitlab.io/factorio-optimizer/#/2.4/bioflux/CFSbgmr/1/1/10/- doesn't contain yumako-mash because it has
  by products
- http://localhost:8080/#/45/lubricant/CFSXbmor/1/1/10/- drain pipe not east
- http://localhost:8080/#/45/electrolyte/CFSXbmor/1/1/10/- drain pipe not straight
- http://localhost:8080/#/0.5/quantum-processor/CFSabmr/1/1/10/- leaves `fluoroketone-hot`
  from the electromagnetic plant unplumbed (`aquiloBlueprints`, at `(45,139)`)
- http://localhost:8080/#/0.5/quantum-processor/CFSbmpr/1/1/10/- does the same on the space
  platform (`spaceBlueprints`, at `(45,91)`)
- final product back to the bottom row

## Feature findings — prompt-ready

Each block below is self-contained: copy one as the task prompt.

### Let direct-feed bands pair differently sized machines

Allow a direct-feed band to pair machines with different footprints.

`BandSearch.arrange` bails out with `footPrintsHaveDifferentSize`, and `RowPlacer.placeRow`
advances every machine by one shared `size`, so a 3×3 assembler cannot feed a 5×5 foundry
machine-to-machine and gets a belt row instead. The row geometry (machine width, band top,
machine-edge inserters, the near belt reach) must be derived per machine: advance `left` by each
machine's own width, size the row by the tallest machine, and use a long inserter for a belt that a
wider/taller machine cannot reach with a fast inserter.

The worked example is a splitter plan at 1.8/s: with the foundry enabled,
`http://localhost:8080/#/1.8/splitter/CFSXbmr/1/1/10/copper-plate,iron-plate`
puts iron gear wheels in a 3×3 assembler and transport belts/splitters in the 5×5 foundry, so the
gear-wheel → transport-belt link should be one interleaved band; without it,
`http://localhost:8080/#/1.8/splitter/CSXbmr/1/1/10/copper-plate,iron-plate`
keeps everything 3×3 and must keep behaving exactly as today. Keep the existing band bounds
(`GROUP_MAX_MACHINES`, `MAX_ROW_BELTS`, `MAX_COPIES`) and the rate model unchanged; only the
footprint assumption goes.

Add tests: a band-search unit case where a gear-wheel (3×3) link into a transport-belt (5×5)
production arranges into one band and a mixed-footprint band still fits the belt budget; the
splitter URL with the foundry where gear-wheel and transport-belt machines share one `PlannedRow`
with a link, no belt carries the gear wheel, `failures` is empty and `validateLayout` is clean; the
same URL without the foundry as an unchanged regression case; an inserter case where only a long
inserter reaches the near belt, with the lane load still correct.

## Performance findings — prompt-ready

Each block below is self-contained: copy one as the task prompt. Each is one
branch with its own re-profile.

Baseline: the 2026-11-29 `./gradlew jvmTest -Pbenchmark -Pprofile` run. The
`jvmTest` task took 153 s with JFR attached and 122 s without; the recording
spans 151 s and holds 11,580 main-thread CPU samples. It allocates ~237 GB
(4,910 young GCs, 8,444 pauses, 8.71 s total pause, P99 3.95 ms): hashing and
allocation still dominate, while every pause stays under 10 ms.
By the first stage frame: delivered-feed routing 6,833 samples (59%),
compaction 1,568 (14%), band search 1,512 (13%), validation 991 (9%),
everything else 676 (6%). **4,168 samples (36%) sit in the same
`HashMap`/`equals`/comparator frames** — `getNode` 2,627 (23%), `MinHeap`'s
comparator 662 (6%), `Intrinsics.areEqual` 596 (5%), `Coordinate.equals` 106
(1%), `resize` 95, `putVal` 82 — and 64% in the search logic, up from 38%; the
count fell from 11,286 samples (62%). The hash share is 3,478 of 6,833 routing
samples (51%, was 68%)
and 285 of 1,568 compaction samples (18%, was 75%), while band search is 110 of
1,512 (7%): the dense route and seam grids plus the band keying did their job.
The largest allocation sites are now `RouteGrid.<init>` (46,004 MB) and the
band `FeedWindow` (30,280 MB), then `LayoutBoard.isReserved` (17,950 MB). The
two runs exit 1 on the `quantum-processor` cases at the top; the sweep still runs
every case, so the timings and the profile are comparable.

Re-measure every block the same way:

```sh
./gradlew jvmTest -Pbenchmark                          # wall clock, compare against 122 s
./gradlew jvmTest -Pbenchmark -Pprofile                # fresh recording, 1 fork, deletes the dir; 153 s with JFR
F=$(ls -t build/profiles/jvmTest/*.jfr | head -1)
env -u JAVA_TOOL_OPTIONS jfr view --width 160 hot-methods "$F"
env -u JAVA_TOOL_OPTIONS jfr print --events jdk.ExecutionSample --stack-depth 40 --json "$F" > /tmp/opencode/samples.json
S=.opencode/skills/jfr-profiles/scripts/jfr-top.sh ; $S self -n 25 ; $S alloc -n 20
```

`jfr print` defaults to five stack frames; at that depth every sample looks like
it sits in the test method and the stage split is invisible. Track the
hash/equals sample count (4,168) next to the stage totals.

### Make the layout board a dense grid

`LayoutBoard.grid` (`blueprint/layout/LayoutBoard.kt:71`) is
`mutableMapOf<Coordinate, Cell>()` and every query hashes a `Coordinate`
(`entityAt` `:98`, `isFree` `:100`, `isReserved` `:102`, `reservedMaterialAt`
`:122`). Those queries are now 2,249 self samples (19% of the run): `entityAt`
562, `isReserved` 380, `reservedMaterialAt` 203, `isFree` 182, plus
`RowReservations.isReserved` 922. `LayoutBoard.isReserved` allocates 17,950 MB
because the int overload still builds `Coordinate(x, y)` for the grid lookup
(`:107`); `Tunnels.has` adds 638 MB and `Tunnels$Key.equals` is 23 self samples.

Replace it with flat storage over the bounds the board already tracks
(`minX`/`endX`/`minY`/`endY`, updated in `place()` at `:126-133` and reset in
`replaceAll` at `:144-153`): index `(x - originX) + (y - originY) * width`, and
grow the origin to the west and north so `IMPORT_FEED` and negative tiles
survive. Prefer parallel arrays over one `Cell` object per tile (entity index
`IntArray` with `-1`, `BooleanArray reserved`, a reserved-material array and an
edge-fluid array). Keep the public queries and index the dense grid directly
from the int overload so the hot paths stop building `Coordinate`s, and fold
`Tunnels` into the same dense storage.

`RowReservations.sections` (`LayoutBoard.kt:163`) is a `Map<Int, Section>` read
as `sections[y]` at `:169` and `sections[coordinate.y]` at `:171-172`, for at
most a few dozen rows. Store an offset `Array<Section?>` over the reserved row
range, cleared on `clear()`.

Add tests: a board unit case that places entities across negative coordinates
and asserts `entityAt`/`isReserved`/`removeAt` after `replaceAll`; a
`RowReservations` case with negative and sparse rows; the full layout suite
(every golden URL and blueprint) unchanged.

### Reuse the band-search feed windows

Band search is 1,512 samples (13% of the run) with only 110 hash samples
because the recipe-index keying and interned materials landed, but its
allocation is now the second-largest project site: `FeedWindow.<init>`
(`blueprint/planning/band/BandSearch.kt:307`) is 30,280 MB (13% of the sweep)
for `demand`, `supply`,
`remaining`, `used` and `feeds` (`:309-328`), `InnerBandSearch.window` adds
3,986 MB and `FeedWindow.consume` 1,706 MB. `RecipeIndex.box-impl` adds 4,379 MB
from the generic `Map<RecipeIndex, _>` reads (`:123`, `:181-183`, `:320`).

Reuse one scratch `FeedWindow` per `BandCycleSearch`, resetting the arrays and
allocating only the `BandFeed` list a plan keeps, or memoize windows by the
cycle pattern; keep the recipe-index pairing, the rate model and the plan it
settles on byte-identical.
Index `needs` and the machine counts by `RecipeIndex.value` in a `DoubleArray`
and `IntArray` where the boxing remains. Keep the documented `GROUP_MAX_MACHINES`,
`MAX_ROW_BELTS` and `MAX_COPIES` bounds.

Add tests: a case where the same cycle pattern is asked for twice and the
memoized/reused window returns the same plan; a mixed input belt where two
equal-but-distinct `FactoryProduction` values appear in `group.needs`/`links`
and must still pair by recipe slot; the existing band, plan and golden layout
suites unchanged.

### Let an inserter carry more than one material

`InserterEntity.material` (`LayoutTransportEntities.kt:71`) is singular;
`MachineInserterPlacer`
(`src/commonMain/kotlin/de/bjrke/factorio/optimizer/common/blueprint/planning/row/MachineInserterPlacer.kt:102`)
labels the inserter with the biggest share of a mixed belt or a multi-solid-result
recipe, and `LayoutValidationInserter`
(`src/commonMain/kotlin/de/bjrke/factorio/optimizer/common/blueprint/layout/validation/LayoutValidationInserter.kt:45`
and `:61`) checks only that label. A second ingredient/result is invisible to
validation, and a missing one is never reported. A blueprint encodes no inserter
material
(`src/commonMain/kotlin/de/bjrke/factorio/optimizer/common/blueprint/printing/json/BlueprintEntityJson.kt`),
so this is model-only: give the inserter a material set, check the source/drop
carries every recipe material it moves, keep one label for messages.

Add tests: a mixed input belt where the recipe needs both lanes' materials but
the inserter is labelled with one; a multi-solid-result recipe whose output
inserter must move both results; a missing second material must report instead
of passing.
