# Testing

Where tests live, which fixtures to use and how the suites are structured. Load
this file before writing or changing tests; the test conventions are binding
whenever they apply.

## Test suites and fixtures

- Group test suites by scenario and keep shared fixtures in their own file. Split
  an over-long suite by scenario; when the resulting suites use **disjoint**
  fixtures, leave each suite's `private` helpers and values in place rather than
  forcing a shared file (`OptimizerTest` → `OptimizerTest` + `OptimizerSurfaceTest`).
  When they share helpers, export them instead: top-level `internal` values and
  functions in the fixtures package of the package they belong to
  (`common/fixtures/LogisticsFixtures.kt` holds `testLogistics`, `BeltCase` and
  `calculator`; `common/fixtures/LayoutFixtures.kt` builds a `LayoutPlacer` over a test-chosen
  rectangle and underground range; `common/fixtures/MaterialFixtures.kt` holds the shared materials;
  `jvmTest/…/blueprint/printing/fixtures/` holds the recipes, plans and layout assertions),
  or an abstract base
  class for helpers that capture per-test callbacks
  (`OptimizationResultTestBase`). A base class of a public test class must itself be
  public, or Kotlin reports "'public' subclass exposes its 'internal' supertype".
  Prove a split moved no test by diffing the sorted `fun <name>()` list before and
  after (`grep -oP 'fun \K[a-zA-Z]+(?=\()' | sort`); keep the suite's original name
  on one part.
  A fixtures file in the **same package** must live in a subpackage (e.g.
  `jvmTest/…/common/blueprint/printing/fixtures/`): an `internal` top-level fixture with the same
  name as another suite's `private` top-level value is a Kotlin `REDECLARATION`, and
  Kotlin does not allow star-importing an `object`. Import each fixture by name; the
  project's packages no longer use wildcards.
- **Fixtures are context-parameterized.** `GameCtxTestMixin` declares `gameCtx: GameContext`;
  `BaseGameCtxTest` implements it with one `GameContext(MaterialRegistry(TEST_FLUID_NAMES))`.
  Suites extend `BaseGameCtxTest`, or — when they already extend another base such as
  `ComponentTest` or `OptimizationResultTestBase` — delegate the interface with
  `GameCtxTestMixin by BaseGameCtxTest()`. `MaterialFixtures.kt` and `RecipeFixtures.kt` build
  every material and recipe in that registry as `GameCtxTestMixin` extension properties. Each
  suite instance's inherited `gameCtx` is its own universe (its `TEST_FLUID_NAMES` are the real
  fluids, and `TestFluidNamesTest` keeps that set equal to the dumps' real fluids); a suite that
  needs a different fluid set builds its own `GameContext(MaterialRegistry(setOf(...)))` for that
  scenario (`RecipeParserIsFluidTest.gameContext`) and uses that context's materials and recipes,
  and a suite that genuinely needs every material solid passes `emptySet()` explicitly — there is
  no implicit solids-only default. Never mix materials from two contexts: equality is reference
  equality, so equal names from different registries are unequal. `forActiveMods`/`forSurface` on
  the mixin build a dump-backed `ParsedRecipe` in the suite's registry; the result is not cached,
  only the immutable `PrototypeDump` is shared. The context must already know every fluid a kept
  recipe uses — the parse throws on a disagreement instead of routing a fluid as a solid.
- Recipe fixtures reach a production `FactoryProduction` through
  `Recipe.indexedForTest()` (`common/fixtures/RecipeIndexFixtures.kt`). Every recipe
  shares the sentinel `RecipeIndex(Int.MAX_VALUE)`, and `IndexedRecipe` compares slots
  only, so fixture productions of different recipes compare equal: never assert recipe
  identity through an `IndexedRecipe`, compare `recipe.recipe` instead. Tests never
  assert absolute slot numbers; `optimizationResult(vararg)` re-indexes its productions
  `0 until size`, and a suite that needs its own slots mints them explicitly.
- Prefer data that can be tested alone: `LayoutCompaction` already takes a
  `List<LayoutEntity>` and `LayoutRouter` only reads the placer, so neither needs a
  full `BlueprintPlan` to test.
- Test-only code lives in the test source set, not in `commonMain`. A stage's test
  accessors go in a `fixtures/` file built on a production entry point: the layout
  suites read entities and failures back through `LayoutResult.layoutDump()` (the
  CLI's `--layout` also uses it) or through the `Layout` fixture that wraps both
  read-backs. No production type widens its visibility beyond `rowLayout` and
  `LayoutResult` being `internal` or keeps a wrapper only tests call. Do not
  reintroduce top-level `fromPlaced`/`blueprintLayoutDump` wrappers, and do not
  call `rowLayout` twice for one plan (it does not cache; build it once and pass
  the `LayoutResult`); a new layout fact is a property
  on the `Layout` fixture, not a second dump function.

## Testing

- A behavior change needs tests in the matching source set
  (`commonMain`/`jsMain`/`jvmMain` → `commonTest`/`jsTest`/`jvmTest`);
  `AGENTS.md` states the rule. Use `kotlin.test`.
- Every test that builds the blueprint `Layout` fixture (`Layout(...)` or
  `layoutFromUrl(...)`) asserts `assertEquals(emptyList(), layout.failures)` in
  that test. A layout can still satisfy a geometry assertion while leaving a feed
  unrouted; the failures list is the cheap check. Only a test that pins failure
  reporting (e.g. `aRowThatCannotFitReportsTheMissingMaterials`) asserts failures
  are non-empty.
- Use the shared material and recipe fixtures before defining a local recipe:
  `common/fixtures/MaterialFixtures.kt` and `common/fixtures/RecipeFixtures.kt`
  hold real game recipes (`ironPlateSmeltingRecipe`, `copperCableRecipe`,
  `electricEngineUnitRecipe`, …) with the `data.raw` amounts and times. A synthetic
  recipe is fine for a contrived rate, a cycle no vanilla recipe has, or a minimal
  fluid-row geometry; say why in a comment. `blueprint/printing/fixtures/FluidRowFixtures.kt`
  keeps `water-boil` as that geometry double: a real fluid-to-solid recipe adds
  inputs and rates that move the exact lane tiles the characterization suites pin.
- Floating-point `assertEquals` uses the shared `TOLERANCE` (`1e-9`) from
  `de.bjrke.test`, not a per-assert literal. Keep a coarser local delta only when
  the expectation is deliberately rounded or measured: display/UI pixels, a value
  already rounded to three decimals, or the URL round-trip's 12-digit precision.
- Multiple independent assertions MUST use the `de.bjrke.test` helpers —
  `assertAll`, and `assertTable`/`assertTableOf` for table-driven cases.
  Descriptive names stating expected behavior (e.g.
  `vulcanusSteelUsesLavaNotChestOre`).
- Never express a collection check with `assertTrue`; it hides the failing values:
  - membership → `assertContains(collection, element, message)` (works for
    `Iterable`, `Map` keys, arrays, sequences, strings and ranges). For strings the
    message is the fourth parameter, so pass it by name:
    `assertContains(text, part, message = text)`.
  - absence → `assertContainsNot(collection, element, message)` from
    `de.bjrke.test` (`kotlin.test` has no `assertNotContains`).
  - emptiness → `assertEquals(emptyList(), actual)`, `emptySet()`/`emptyMap()`,
    `assertEquals("", string)`, `assertContentEquals(emptyArray(), array)`, or
    `assertEquals(emptyList(), sequence.toList())`. Never `assertTrue(actual.isEmpty())`.
  - existence → `assertNotNull(collection.firstOrNull { predicate }, message)`.
  - `none` → `assertEquals(emptyList(), collection.filter { predicate }, message)`.
  - `all` → `assertEquals(emptyList(), collection.filterNot { predicate }, message)`.
    The equality form prints the elements that broke the rule, while `assertTrue`
    printed only `false`. `assertNotNull` prints no collection, so keep the
    collection in the message where it identifies the case (`inserters.toString()`,
    `names.toString()`).
- `assertTrue`/`assertFalse` are only for genuine predicates (comparisons, flags,
  scalar domain rules such as `components <= 1`); a search over a collection
  (`any`/`none`/`all`) is not one. Use `assertIs`, `assertNotNull`, `assertNull`,
  `assertEquals` when they express the check.
- `assertAll` is only for independent assertions about one subject. Repeated
  assertions over cases MUST use `assertTable`/`assertTableOf` with the case as the
  element (`String`, `Pair`, `Triple`, local data class). `assertTable` labels each
  failure with `case: <value>`, so no manual counting is needed; do not collect case
  lambdas in `assertAll`.
- `assertAll` and `assertTable`/`assertTableOf` reject empty input. Loop-based suites
  derived from dumps or filtered production tables need their own per-group non-empty
  checks; broken or empty data is a failure, not a skipped test. The same guard is
  required before an `all`/`none` assertion whose source can be empty.
- Do not append the actual value's `.toString()` to a message; equality assertions
  already print it. Keep only messages that add context.
- **Build each real layout once and assert every invariant on it.** A layout costs
  about 200 ms while its invariants are cheap, so `realBlueprintsAreValid` in
  `BlueprintLayoutIntegrationTest` builds one layout per target and runs the overlap,
  inserter, tunnel, splitter, merge, stretch and belt-source checks on it. Add an
  invariant to that table instead of a new table over the same targets. A memoized
  `Layout` fixture is not the answer: a shared cache is not safe once suites run in
  parallel.
- **A belt fed by several materials is only a merge when its own lanes cannot hold
  them.** The validation's ahead/side-load checks compare the `LaneLoad` of every
  belt tile against the material it receives: a planned mixed input belt joins two
  single-material lanes on purpose, while a merge into an occupied lane is reported.
  `LayoutValidationTransportTest` pins both sides.
- `commonTest` runs on JVM **and** JS: keep it platform-neutral; target specifics
  go in `src/jvmTest` / `src/jsTest`.
- The Gradle-run rule is in `AGENTS.md` §Testing. `./gradlew check` runs
  `spotlessCheck`, Detekt, `jvmTest` and `jsBrowserTest` (headless Chrome), so
  iterate with `./gradlew jvmTest` and finish with `./gradlew spotlessApply check`
  — one invocation, one Gradle process.
- **The whole-material sweep is a benchmark, not a verification step.**
  `BlueprintBenchmarkTest` (`jvmTest`) runs a
  curated material list per surface and game mode (`baseGameBlueprints`, `nauvisBlueprints`,
  `vulcanusBlueprints`, `glebaBlueprints`, `fulgoraBlueprints`, `aquiloBlueprints`,
  `spaceBlueprints`) at three normalize targets. The lists are a subset, not every producible
  material: a material the surface cannot produce (an import) is curated out instead of
  skipped, and working chains are left out to keep the run short. It costs minutes, so
  plain `jvmTest` excludes it; `-Pbenchmark` re-adds it (`check -Pbenchmark` therefore runs
  it too), and `--tests "*BlueprintBenchmarkTest.vulcanusBlueprints"` narrows it
  (`--tests` drops the exclude). It measures the whole pipeline across the curated
  layouts; it is **not** the gate for a change and must never be run to verify one — the
  ordinary `jvmTest`/`check` suites are. Run it only when a benchmark or a curated sweep
  is the task. A listed case must plan more than one recipe and fails with the planner's
  `Unavailable` reason (the assertion prints it) when it stops building. `SweepCase.toString()`
  is the web-UI URL that rebuilds the case at the sweep's fixed settings — default factories,
  both belt lanes (`L`), the fast belt and inserter, the constant-combinator marker, intermediate
  limit 50 and no exclusions — so every `assertTable` failure opens with
  `case: http://localhost:8080/#/…` and can be checked in the browser. That surface's
  `knownFailures` subtracts the combinations that do not pass today — a layout that still
  reports failures, or a single-recipe plan whose chain the planner does not build yet
  (Fulgora's recycler rows) — so the same material stays covered in every other
  combination.
- **A suite that is too heavy for the JS browser belongs in `jvmTest`.** `commonTest`
  runs on both JVM and JS, so a suite there costs a Chrome execution in
  `jsBrowserTest` on every pipeline. The heavy layout and blueprint suites
  (`BlueprintLayout*`, `BlueprintFluid*`, `BlueprintImportTest`,
  `BlueprintBeltEndTest`, `BlueprintLayoutSnapshotTest`, `blueprint/planning/band/`,
  the ascii and blueprint-string/output suites, and the `planning` row/lane suites
  `FluidLaneTest`, `RowGeometryTest`, `RowPlannerTest` and
  `blueprint/placing/routing/DeliveryPreparationTest`) therefore
  live in `src/jvmTest`; the light `BlueprintJsonTest` beside its `json` encoder
  stays in `commonTest`. Check a suite's source set before moving it rather than
  trusting this list. The light kernel and unit suites still run in `commonTest`
  (`MachineInserterPlacerTest`, `LayoutCompactionTest`, `LayoutPipesTest`,
  `LayoutEntityTest`, `MaterialSearchTest`, plus the model, prototype, production and
  optimizer suites) and appear in `jsBrowserTest` too. Move a suite to `jvmTest` rather than
  filtering it out in CI — the Kotlin/JS runner cannot express a multi-suite exclude,
  and a filter hides the same cost from local runs too.
  `common/fixtures` stays in `commonTest` because the `jsTest`
  `OptimizationResult*` suites read it. `blueprint/printing/fixtures` moved to `jvmTest` with
  the layout suites that are its only readers; a helper needed by both source sets
  belongs in `common/fixtures`. Moved `jvmTest` suites may still import
  `common/fixtures` (`testLogistics`, `production`, the `MaterialFixtures`
  materials): the JVM test compilation sees the `commonTest` source set as a friend
  module, so both `internal` and public declarations keep compiling — verified by
  moving the suites and rerunning `compileTestKotlinJvm`.
- Build logic (`buildSrc/**`) has its own `kotlin.test` suites (`SpriteResolverTest`,
  `SpriteRendererTest`). The root `check` drives buildSrc only through `:classes`/`:jar`,
  so it runs them through `buildSrcTest`, a nested `-p buildSrc test` invocation of the
  current Gradle distribution's `bin/gradle`. Run the same suites directly with
  `./gradlew -p buildSrc test`. The task is a plain `Exec` with fixed arguments, so it is
  configuration-cache safe; it has no outputs, so every `check` runs it, and its reports
  land in `buildSrc/build/reports/tests/test/` and `buildSrc/build/test-results/test/`.
  Such tests are plain `kotlin.test` — the `de.bjrke.test` helpers are app-only.
  `tasks.test { useJUnitPlatform() }` makes `kotlin("test")` resolve to
  `kotlin-test-junit5`, which already brings `junit-jupiter-engine`; never declare the
  engine explicitly.
- **Never test agent tooling from the app suites.** `AGENTS.md` §Testing defines
  what the build covers; `./gradlew check` covers the app and `buildSrc` tests, not
  agent tooling.

## Component tests (jsTest)

- React components are tested in `src/jsTest` with
  [React Testing Library](https://testing-library.com/docs/react-testing-library/intro/),
  running in the real headless-Chrome karma browser used by `jsBrowserTest`.
- Facade + `ComponentTest` base live in
  `src/jsTest/kotlin/de/bjrke/test/ReactTestingLibrary.kt`: `render(...)`, `screen`,
  `fireEvent`, `within(...)`, `changeTo(...)` / `key(...)`, per-test
  `IS_REACT_ACT_ENVIRONMENT` setup + RTL `cleanup()`. Extend `ComponentTest`.
- Inner component `FC`s are `internal` so tests render them via
  `component.create { ... }`, not the `url...` wrappers (which drag in
  router/recipe context).
- Debounced UI work is fired, not slept on: `withFakeTimers { render(...);
  fireEvent.change(...); runPending() }` from `de.bjrke.test`
  (`src/jsTest/kotlin/de/bjrke/test/FakeTimers.kt`) captures `setTimeout`/
  `clearTimeout` and runs the pending callbacks, so a test asserts the report
  without waiting and without a Promise (see the async trap below).
- npm test deps: `implementation(npm("<pkg>", "<version>"))` in `jsTest`, refresh
  with `./gradlew kotlinUpgradeYarnLock`; run
  `./gradlew jsBrowserTest --tests "*MaterialSelectorTest*"`.

## Traps

- **A `@Test` that returns a Promise is cleaned up before the Promise resolves.**
  Kotlin's `@AfterTest` runs in a `finally` block as soon as the test function
  returns, so `ComponentTest.cleanupRenderedComponents()` (and RTL's
  auto-cleanup) unmounts a component rendered in the body while the Promise's
  `.then` still runs: the assertions then see no DOM, a ref is `null`, and a
  `setTimeout`/`delay` started in an effect or handler never reaches its
  callback. Keep component tests synchronous and fire debounced work with
  `withFakeTimers`; only a test that needs a real async boundary renders inside
  the Promise (see `TextEditHistoryTest`).
- **`gradlew` tests run with the project root as the working directory.** Tests
  that shell out can resolve repository files relative to
  `System.getProperty("user.dir")`.
- **`commonTest` cannot walk the source tree.** A test that reads files runs only
  on JVM: put it in `jvmTest` and locate the root by walking up from
  `System.getProperty("user.dir")` (same as `IconCoverageTest`). Prefer a Gradle
  task over such a test for anything that guards the build itself.
- **The root build never runs `buildSrc/src/test` by itself.** It drives buildSrc
  only through `:classes`/`:jar`, so `check` wires the tests through the explicit
  nested build `buildSrcTest` (`bin/gradle --no-daemon -p buildSrc test`). Do not
  make `jar` depend on `test`: `tasks.named("jar") { dependsOn(tasks.test) }` fails
  with a circular dependency (`test → testClasses → compileTestKotlin → jar`), and
  a root `GradleBuild` task fails with "build name 'buildSrc' … reserved name".
  See §Testing above.
- **A one-line collection assertion becomes a multi-line block and can push a
  test method over `LongMethod` (60).** Converting `assertTrue(x.any { ... })` to
  `assertNotNull(x.firstOrNull { ... })`, or `assertTrue(x.none { ... })` to
  `assertEquals(emptyList(), x.filter { ... })`, adds lines. The assertion cleanup
  grew `aSharedInputSplitsOnItsBeltNotAtTheProducer` from 59 to 65 source lines,
  and `detektTestJvm` failed with `[LongMethod]` although the method passed on
  `main`. Recognize it by a test file touched only by assertion rewrites suddenly
  failing `check`. Build repeated rows up front (`val row1 = ...; rows =
  listOf(row1, row2)`) or move plan construction into a fixture before adding the
  assertion blocks — do not suppress the rule.
- **A component suite that grows past Detekt's `LargeClass` belongs in a new
  suite by scenario, not under a suppression.** Adding four sprite tests to
  `BlueprintExportTest` pushed it over the limit; the split into the icon/issues/
  panel suite and `BlueprintSpriteTest` (baked picture, box, rotation fallback,
  shadow pass) keeps each one focused. Same rule as an over-long non-component
  suite (§Test suites and fixtures).
- **A jsTest that renders baked sprites must give its fake catalog URLs that
  exist in the test bundle.** The sprites directory holds only the committed art,
  and the test bundle serves jsMain resources; pointing a fake `SpriteRef` at
  `../icons/<name>.png` keeps karma from logging a 404 for a picture the bake has
  not produced. Real sprites are covered by the JVM-side render and the
  `updateSprites` fixtures, not by asserting generated files in `jsTest`.
- **`matchRoutes` does not predict the live render's params.** Probing
  `createAppRouter(history).matchRoutes(path)` reported the catch-all with every
  param `undefined` for `/4.5/processing-unit//1/1/10/`, while the rendered app
  (memory history + `RouterProvider`) passed through several matches — catch-all,
  then a route with `selection="1"` — before settling: empty segments make later
  values slide into earlier params or fall back to a shorter route, and no probed
  URL ever yielded a literally empty `selection` param. Test route parsing by
  rendering and reading `useParams`, and wait for the render to settle; an initial
  load can render two or three different param sets. (Verified 2026-12-22 with a
  throwaway jsBrowserTest probe; the probe is not committed.)
