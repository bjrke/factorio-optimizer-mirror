# Todo

Delete an item's whole section as part of the change that implements it; this
file lists open work only.

- if one side of the larger machine doesn't use the belt, it can be moved closer (http://localhost:8080/#/3/advanced-circuit/CFSXbmr/1/1/10/-)
- red blink for errors

from the flow graph
- more arrows

## Performance findings — prompt-ready

Each block below is self-contained: copy one as the task prompt. Re-profile
with `./gradlew jvmTest -Pbenchmark -Pprofile` before and after; see
`knowledge/build.md` §Profiling for the commands.

### Reuse the band-search feed windows

`FeedWindow` in `blueprint/planning/band/BandSearch.kt` allocates several
arrays per arrangement attempt. Reuse one scratch `FeedWindow` per
`BandCycleSearch`, resetting the arrays and allocating only the `BandFeed`
list a plan keeps, or memoize windows by the cycle pattern; keep the
recipe-index pairing, the rate model and the plan it settles on byte-identical.
Index `needs` and the machine counts by `RecipeIndex.value` in a `DoubleArray`
and `IntArray` where the boxing remains. Keep the documented `GROUP_MAX_MACHINES`,
`MAX_ROW_BELTS` and `MAX_COPIES` bounds.

Add tests: a case where the same cycle pattern is asked for twice and the
memoized/reused window returns the same plan; a mixed input belt where two
equal-but-distinct `FactoryProduction` values appear in `group.needs`/`links`
and must still pair by recipe slot; the existing band, plan and golden layout
suites unchanged.

### Reuse the route and seam grid buffers

`RouteGrid` (`blueprint/placing/route/RouteGrid.kt`) allocates two full-box
`IntArray`s per route; `SeamGrid` (`blueprint/placing/compaction/SeamGrid.kt`)
allocates six full-board arrays per seam attempt. Allocate the grids once per
`LayoutRouter`/`nextCompaction` and reset only the touched slots, or clip the
route box to the from/to bounding box plus margin.

Add tests: a short route in a large layout produces the same route as today; a
compaction seam in a large layout produces the same layout; the existing
route/compaction suites unchanged.
