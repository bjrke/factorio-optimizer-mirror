# Todo

Delete an item's whole section as part of the change that implements it; this
file lists open work only.

- https://bjrke.gitlab.io/factorio-optimizer/#/2.4/bioflux/CFSbgmr/1/1/10/- doesn't contain yumako-mash because it has
  by products
- if one side of the larger machine doesn't use the belt, it can be moved closer (http://localhost:8080/#/3/advanced-circuit/CFSXbmr/1/1/10/-)
- red blink for errors

## Feature findings — prompt-ready

Each block below is self-contained: copy one as the task prompt.

### Let direct-feed bands pair differently sized machines

Allow a direct-feed band to pair machines with different footprints.

`BandSearch.arrange` bails out with `footPrintsHaveDifferentSize`, and `RowPlanner.planRow`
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

## Audit findings — prompt-ready

Each block below is self-contained: copy one as the task prompt. From the
2026-12-06 repository audit; the first three are correctness fixes and should go
first. The performance blocks reuse the baseline and re-measure commands above.

### Fix the two-material feed-link crash

`DirectFeedContext.feedLink`
(`src/commonMain/kotlin/de/bjrke/factorio/optimizer/common/blueprint/planning/band/DirectFeedModel.kt:296-305`)
infers the link material with
`consumer.recipe.ingredients.keys.intersect(producer.recipe.result.keys).single()`.
A producer that makes one solid and one fluid which the same consumer takes both
of has two shared materials, so `.single()` throws.

Reproduce with the Aquilo ice-platform chain:
`http://localhost:8080/#/1/ice-platform/Sa/1/1/10/-` (or
`./gradlew run --args="http://localhost:8080/#/1/ice-platform/Sa/1/1/10/- --blueprint"`).
`ammoniacal-solution-separation` makes ice and ammonia; `ice-platform` takes
both; the CLI exits 1 with
`IllegalArgumentException: Collection has more than one element` at
`DirectFeedModel.kt:302`, and the web preview falls into the error panel.

Pass the material into `feedLink` from every caller (`FeedNode.ingredients` at
`:170-177`, `FeedNode.consumers` at `:180-187`, `DirectFeed.linksBetween` at
`DirectFeed.kt:130-139`) and key the link cache by producer, consumer and
material. Keep the rest of the band search unchanged.

Add tests: the ice-platform URL plans and lays out without throwing; a synthetic
producer with a solid and a fluid result and a consumer that takes both links the
solid only; the existing band and plan suites unchanged.

### Refuse a target recipe with more than one solid result

`blueprintPlan`
(`src/commonMain/kotlin/de/bjrke/factorio/optimizer/common/blueprint/planning/BlueprintPlan.kt:64-75`)
only rejects `all-science-packs` and an `IMPORT` target; `buildable`
(`.../planning/band/RecipeFilter.kt:16-18`) rejects a recipe with more than one
non-fluid result, but the target production is seeded into
`DirectFeed.targetRow` (`DirectFeed.kt:244-248`) without that check.

A target with two solids gets one unfiltered output inserter per belt, and
inserters cannot separate items. Reproduce:
`./gradlew run --args="uranium-235 --layout"` draws 9 centrifuges with a U-235
belt and a U-238 belt and no inserter filter;
`./gradlew run --args="iron-plate --planet=fulgora --layout"` draws a recycler
with battery/copper/iron outputs, only some belted. Both are wrong factories.

Return `BlueprintPlanResult.Unavailable` when the target production's recipe has
more than one non-fluid result (the same rule as `buildable`), with a reason
naming the material. Do not reject the single-solid-plus-fluid targets
(ice/ammonia, steam) or extraction targets. A future filtered inserter model can
lift the restriction.

Add tests: `uranium-235` and `iron-plate` on Fulgora are `Unavailable`; `ice` on
Aquilo still plans; the existing target suites unchanged.

### Validate the web UI target against the material registry

`FactorioOptimizerProps`
(`src/jsMain/kotlin/de/bjrke/factorio/optimizer/js/index.kt:79`) interns the URL
target with `materialRegistry.Material(name)`; the CLI checks
`target !in parsedRecipes.materials` and prints `Unknown material`.
`MaterialRegistry.existing`
(`.../game/context/MaterialRegistry.kt:50-55`) is the lookup that never grows the
registry.

Two problems: each distinct unknown target grows the registry for the session,
and `nutrients-fuel` is interned with prototype name `nutrients-fuel`; the Gleba
biochamber then calls `biochamberFuel()`
(`.../game/prototype/RecipePolicy.kt:63-64`), which asks for `nutrients-fuel`
with prototype name `nutrients`, and the `require` at `MaterialRegistry.kt:36`
throws. URL: `http://localhost:8080/#/1/nutrients-fuel/Sg/1/1/10/-`; the CLI
rejects it with `Unknown material 'nutrients-fuel'`.

Use `existing(name) ?: error("Unknown material '$name'")`; the router's
`planFailurePanel` already renders `props.error.message`. Keep the default
`ALL_SCIENCE_PACKS` path unchanged.

Add tests: an unknown target renders the failure panel instead of an
import-only plan; the registry size does not change after opening an unknown
target; the default URL still plans.

### Reject invalid explicit CLI values

The CLI parser accepts an explicit value, then silently ignores or clamps it:
`resolveNormalizeTarget`
(`src/jvmMain/kotlin/de/bjrke/factorio/optimizer/jvm/CliArgsParser.kt:95-98`)
falls back to the URL/default when `validNormalizeTarget` returns null;
`--intermediates` (`:57-60`) uses the URL clamp; `--belt-stack` and
`--inserter-stack` (`:55-56`) are clamped later by `LogisticsConfig`;
`inserterTier` (`:127-131`) accepts `long-handed-inserter`/`burner-inserter` but
`resolve` (`CliOptimizer.kt:185-187`) filters them to the default; `--factory`
(`:134-137`) accepts a machine the surface cannot have and `resolve`
(`:177-182`) drops it.

Confirmed: `./gradlew run --args="iron-plate --normalize=0 --settings"` prints
`normalizeTarget: 1.0`; `--normalize=abc` prints the same;
`--intermediates=ten --inserter=long-handed-inserter --settings` prints
`intermediates: 10` and `inserter: fast-inserter`.

Reject an explicit invalid value with `unknownOption` in the parser (the URL
decoders keep their documented clamp), reject a non-selectable inserter, and
reject an explicit factory that is not in
`FactoryConfig(spaceAge, surface).available`. Leave the documented `--belt-end`
space fallback alone.

Add table tests for every rejected value and for the URL fallbacks that must stay
lenient.

### Report the machine cap in the blueprint label

`plannedMachines`
(`.../blueprint/planning/plan/BlueprintPlan.kt:36-37`) caps every row at
`MAX_COPIES = 9`, but `planLabel` (`:51-57`) only reports the belt-capacity
shrink (`effective / scale` in `BlueprintPlan.kt:135-142`). A request above 9
target machines silently under-delivers while the label and the result view say
the full rate.

Confirmed: `./gradlew run --args="advanced-circuit --normalize=5 --json"` has 9
advanced-circuit machines (entities 205-213) but `"label":"advanced-circuit"`;
the result view shows 2.0 × 5 = 10.0 machines, so the blueprint makes 4.5/s, not
5/s.

Compute the label share from the placed target machines over the requested
count, so the label says e.g.
`advanced-circuit (90%, place 2x for full rate)`. Keep the capacity-shrink label
and the `MAX_COPIES` bound unchanged.

Add tests: advanced-circuit at 5/s reports 90%/2x and places 9 machines; the
existing 4.5/s and shrunk-label cases unchanged.

### Sanitize both prototype dumps before writing either

`sanitizePrototypes`
(`buildSrc/src/main/kotlin/de/bjrke/factorio/optimizer/buildlogic/sanitizePrototypes.kt:11-25`)
sanitizes and overwrites each variant in place; `sanitizePrototypeDump`
(`sanitizePrototypeDump.kt:219-241`) writes the file, and `writeGameVersion`
(`gameVersion.kt:37-44`) runs only after both.

If the second variant's raw dump is unreadable, the first resource file is
already overwritten and the build throws; the working tree has a new `base.json`
with an old `space-age.json` and old `version.json`. The only consistency check
is after the damage.

Sanitize both variants into memory or a temp directory, then write both files
and `version.json` only after both parse. Add a test with a corrupt second dump
and assert neither output changed.

### Reuse the route and seam grid buffers

`RouteGrid` (`.../blueprint/placing/route/RouteGrid.kt:19-21`) allocates two
full-box `IntArray`s per route; `RouteSearch` (`RouteSearch.kt:89-96`) builds
the box from the whole live layout. `SeamGrid`
(`.../blueprint/placing/compaction/SeamGrid.kt:113-115`) and `SeamSearch`
(`:172-174`) allocate six full-board arrays per seam attempt, up to 8 attempts
per orientation per compaction pass (`LayoutCompaction.kt:73-82`).

The 2026-11-29 benchmark attributes 46,004 MB to `RouteGrid.<init>`, 30,280 MB
to the band `FeedWindow`, and 14% of samples to compaction; every short delivery
pays for the whole board.

Allocate the grids once per `LayoutRouter`/`nextCompaction` and reset only the
touched slots, or clip the route box to the from/to bounding box plus margin.
Re-measure with `./gradlew jvmTest -Pbenchmark -Pprofile` and compare against the
122 s/153 s baseline.

Add tests: a short route in a large layout produces the same route as today; a
compaction seam in a large layout produces the same layout; the existing
route/compaction suites unchanged.

### Cache the factory choice per recipe in MachineCatalog

`Optimizer.solve` (`.../optimize/Optimizer.kt:309-327`) calls
`machine.outputRate`/`inputRate` for every material×recipe cell; each call runs
`MachineCatalog.findFactory` (`.../optimize/MachineCatalog.kt:72-92`), which
iterates the selected factories and checks `fluidPortsFit`, and
`speedOf`/`productivityOf` (`:90-92`, `:118-125`) repeat the lookup.

Cache the chosen factory per recipe name in `MachineCatalog` (the parsed set has
unique names) and use it in `findFactory`/`speedOf`/`productivityOf`. Keep the
machine choice, rates and LP result byte-identical.

Add tests: the existing optimizer suites unchanged; a recipe whose factory
choice is queried twice returns the same factory.

### Test the chest marker wires

`chestWires` (`.../blueprint/printing/output/ChestWires.kt:14-33`) is the only
code that adds the inserter→chest circuit wires for a chest belt end, and it has
no test. The output marker's two inserters must both be wired, or the chest's
circuit condition reads 0 and the marker stalls.

I verified the current buffer-chest output with
`./gradlew run --args="iron-plate --belt-end=buffer-chest --json"`: the wires
are `[[27,1,29,1],[28,1,29,1]]` and the chest is entity 29.

Add a test with `BeltEnd.BUFFER_CHEST` that asserts two wires to the output
chest, none to the input chest, and that every wired inserter has a circuit
condition. Keep the connector placement unchanged.

### Delete the dead layout state and helper

`LayoutBoard.minX` (`.../blueprint/layout/LayoutPlacer.kt:160-168`) is written
in `place` (`:195`) and reset in `clear` (`:224`) but never read; `LayoutPlacer`'s
KDoc (`:60-62`) links a `[minX]` that does not exist. `removeTunnelPlan`
(`.../blueprint/layout/LayoutTunnels.kt:189-192`) is never called.

Delete `minX` and its assignments, delete `removeTunnelPlan`, and fix the KDoc.
About 8 lines.

### Route a two-segment pasted URL

The web router (`src/jsMain/kotlin/de/bjrke/factorio/optimizer/js/index.kt:198-249`)
has 7-, 6- and 5-segment routes plus a catch-all; the CLI's `parseFactorioUrl`
(`.../blueprint/printing/output/FactorioUrl.kt:31-47`) accepts 2 segments, and
`aTruncatedUrlDefaultsToSpaceAge` covers `#/4.5/advanced-circuit`.

`http://localhost:8080/#/4.5/advanced-circuit` hits the catch-all and renders
the default all-science-packs plan; touching a control rewrites the URL to the
default and loses the target.

Add the 2-segment route (the component already defaults the missing
selection/stacks) or make the catch-all show a "URL not understood" panel
instead of the default plan. Add a jsTest that the short URL shows
advanced-circuit at 4.5.

### Keep the benchmark green on quantum-processor

`BlueprintBenchmarkTest` lists `quantum-processor` on Aquilo and space
(`:388-429`) but its `knownFailures` (`:434-451`) only holds Fulgora cases. The
todo baseline says the two runs exit 1 on the quantum-processor cases.

Add the failing quantum-processor cases to `knownFailures` with a comment, or
fix the layout; keep `./gradlew jvmTest -Pbenchmark` green so the next regression
is visible.
