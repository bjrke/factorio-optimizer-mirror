# Decisions

Significant technical and process decisions and their rationale, newest first.

An entry here holds a constraint that **no single owner file can carry**: violating it would show
up somewhere other than the file that documents the rule. Everything else lives where it acts. The
mechanism and the reason for a value belong in the KDoc of the constant, function or class it
governs, because that is what the next editor reads; the workflow belongs in `conventions.md`, the
shape of the pipeline in `layout.md`, and the measurements, reported URLs and before/after
sizes in the KDoc of the choice they justify.

An entry states the constraint, one sentence of why and the guardrail that must survive, then
points at the owning symbol instead of restating it. No constant values, no layout dimensions, no
test-function names. Keep an entry under ~10 lines and prepend a new one. A change that supersedes
an entry rewrites or deletes it — never add a "supersedes" note.

## 2026-12-12 — The preview bakes static game art

**Decision.** The blueprint preview draws the game's own entity art, baked once by
`updateSprites` into `sprites/<entity>/<variant>.png` plus `catalog.json` and composed as
positioned images in the DOM. It vendors no third-party renderer and shows no animation or
zoom: the preview answers whether the layout looks right, not what it looks like running.
The bake reads this repo's own prototype dumps and the same Steam install, so the
frame metadata always matches the art.

**Guardrail.** The variant keys in `blueprint/preview` are the only contract between the bake
and the view: a new entity kind or art shape gets a bake entry; the preview draws no picture
without one, and the catalog-coverage test fails. Never hand-write a sprite, never guess at a
sheet at runtime, and never bake a `draw_as_shadow` layer into the entity's picture.

**See.** `blueprint/preview/SpriteVariant.kt`, `blueprint/preview/SpritePlacement.kt`,
`buildSrc/.../spriteResolver.kt`, `updateSprites`.

## 2026-11-13 — An unproducible target is refused, not hidden from the picker

**Decision.** `ParsedRecipe.forSurface` keeps the dump-wide `materials` list, so the picker and a
pasted URL can name a material another surface produces. `blueprintPlan` refuses a target whose
`result.targetProduction.recipe` is the `Category.IMPORT` pseudo source, the web blueprint panel
renders nothing for any `Unavailable` result, and the CLI fails only a target that no recipe in the
dump produces.

**Guardrail.** Never lay out an import production: `DirectFeed.targetRow` would place
`Factory.NO_FACTORY` with the material as its recipe. Keep the `Unavailable` reason on the copy
button, and keep an imported *ingredient* a planned source — only the target production
decides availability.

**See.** `blueprint/planning/BlueprintPlan.kt`, `game/prototype/SurfaceRecipes.kt`,
`js/component/{MaterialSelector,BlueprintExport}.kt`, `jvm/CliOptimizer.kt`.

## 2026-10-27 — The fluid port table and the lanes read one assignment

**Decision.** `prototypeFluidPorts` is the single assignment of a machine's fluids to port tiles:
inputs first in recipe order, then outputs. The table is curated as literal tiles in the
prototype's north-facing orientation, turned to the placed facing, and reflected for a mirrored
machine with `Factory.size` as the pivot. The lane side, the drain route, the reserved inserter
columns and the machine choice (`fluidPortsFit`) all read that assignment.

**Guardrail.** Never coordinate-sort the table, and never infer an input from an edge: a wrong box
shows up as one fluid that never arrives while the other works. A port is never fed by a second
fluid and never costs an input inserter; an ingredient whose assigned port is a side edge is
reported instead of rerouted. The turn and reflection move a port by tile index, so every machine
with a port table must stay square.

**See.** `game/prototype/MachineFluidPorts.kt` (`prototypeFluidPorts`, `fluidPortsFit`),
`blueprint/planning/plan/BlueprintMachine.kt` (`blueprintMachineEdge`),
`blueprint/planning/row/{RowFluidLane,FluidLane}.kt`,
`blueprint/placing/plumbing/{FluidLaneFeed,FluidFeeder}.kt`; the port geometry is in
`lanes-fluids.md`.

