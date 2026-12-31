# Testing

Where tests live, which fixtures to use and how the suites are structured. Load this file before
writing or changing tests; test conventions are binding when they apply. Local fixture details live
in the fixture KDoc, and shared assertion rules in `src/commonTest/.../de/bjrke/test/assertions.kt`.

## Test suites and fixtures

- Group test suites by scenario and keep shared fixtures in their own file. Split an over-long
  suite by scenario; when the resulting suites use **disjoint** fixtures, leave each suite's
  `private` helpers and values in place rather than forcing a shared file (`OptimizerTest` →
  `OptimizerTest` + `OptimizerSurfaceTest`). When they share helpers, export top-level `internal`
  values/functions in the fixtures package (`common/fixtures`: logistics, layout, material, recipe,
  optimizer, indexed-recipe fixtures; `jvmTest/.../blueprint/printing/fixtures`: recipes, plans,
  layout assertions and fluid-row helpers), or use an abstract base for helpers that capture
  per-test callbacks (`OptimizationResultTestBase`; a public test base must itself be public). Prove
  a split moved no test by diffing the sorted `fun <name>()` list before and after
  (`grep -oP 'fun \K[a-zA-Z]+(?=\()' | sort`); keep the suite's original name on one part.
- A fixtures file in the **same package** must live in a subpackage (e.g.
  `jvmTest/.../blueprint/printing/fixtures/`): an `internal` top-level fixture sharing a name with
  another suite's `private` top-level value is a Kotlin `REDECLARATION`, and Kotlin does not allow
  star-importing an `object`. Import each fixture by name; project packages use no wildcards.
- Fixtures are **context-parameterized**. `GameCtxTestMixin` supplies `gameCtx`;
  `BaseGameCtxTest` creates one `GameContext(MaterialRegistry(TEST_FLUID_NAMES))` per suite
  instance. Extend it, or delegate the interface with `GameCtxTestMixin by BaseGameCtxTest()` when
  a suite needs another base. Every material/recipe comes from that suite's registry; never mix
  materials from two contexts (equality is reference equality). `TEST_FLUID_NAMES` must stay equal
  to the dumps' real fluids (`TestFluidNamesTest`); a suite with another fluid set builds its own
  registry, and one needing every material solid passes `emptySet()` explicitly — there is no
  implicit solids-only default. `forActiveMods`/`forSurface` parse a fresh dump-backed recipe set
  in the suite's registry (only the immutable dump is shared); the context must know every fluid a
  kept recipe uses.
- Recipe fixtures reach a production through `Recipe.indexedForTest()`
  (`common/fixtures/RecipeIndexFixtures.kt`). Every recipe shares the fixture sentinel slot, and
  `IndexedRecipe` compares slots only, so fixture productions of different recipes compare equal:
  never assert recipe identity through an `IndexedRecipe`, compare `recipe.recipe` instead. Tests
  never assert absolute slot numbers; `optimizationResult(vararg)` re-indexes its productions
  `0 until size`, and a suite needing its own slots mints them explicitly.
- Prefer data that can be tested alone: `LayoutCompaction` takes a list of entities and
  `LayoutRouter` only reads the placer, so neither needs a full `BlueprintPlan`.
- Test-only code lives in the test source set, not in `commonMain`. Stage test accessors go in a
  `fixtures/` file built on a production entry point: layout suites read entities and failures
  through `LayoutResult.layoutDump()` (also the CLI `--layout` read-back) or the `Layout` fixture
  that wraps it. No production type widens visibility beyond `rowLayout` and `LayoutResult` being
  `internal` or keeps a wrapper only tests call; do not reintroduce top-level
  `fromPlaced`/`blueprintLayoutDump` wrappers or call `rowLayout` twice for one plan (it does not
  cache; build once and reuse the `LayoutResult`). A new layout fact is a property on `Layout`, not
  a second dump function.
- The fixture KDoc owns the current details: `BaseGameCtxTest`/`GameCtxTestMixin` (registry
  isolation), `Layout` (read-back and failure assertion), `assertions.kt` (collection, `assertAll`
  and table rules), `ReactTestingLibrary.kt`/`FakeTimers.kt` (component harness). Prefer those
  over restating old lists here.

## Test-first workflow

- Work test-first (TDD) for every behavior change: choose the source set (`commonTest`/`jvmTest`/
  `jsTest`/`buildSrc`), using the shared fixtures and assertion helpers.
- Run the new test alone (`./gradlew jvmTest --tests "*XTest*"`, or
  `./gradlew jsBrowserTest --tests "*XTest*"` for React) and confirm it fails because the behavior
  is missing. A compile error, missing fixture or already-passing test is not a red state; fix the
  test before touching production code.
- Implement the smallest production change that turns it green. No production code before its test
  exists.
- Refactor under green, then finish with `./gradlew spotlessApply check`.
- Bug fixes start with a test that reproduces the bug; a refactor with no behavior change keeps the
  existing suite green instead. Exceptions: docs/knowledge/agent-tooling changes and generated data
  (`prototypes/*.json`, icons) skip the test loop and are never hand-edited.

## Writing assertions and tests

- A behavior change needs tests in the matching source set (`commonMain`/`jsMain`/`jvmMain` →
  `commonTest`/`jsTest`/`jvmTest`); use `kotlin.test` plus the shared `de.bjrke.test` helpers.
- Every test that builds the `Layout` fixture (`Layout(...)` or `layoutFromUrl(...)`) asserts
  `assertEquals(emptyList(), layout.failures)` unless it pins failure reporting (e.g.
  `aRowThatCannotFitReportsTheMissingMaterials`). A layout can satisfy a geometry assertion while
  leaving a feed unrouted; the failures list is the cheap check. `Layout` KDoc records the
  read-back rules.
- Use the shared material and recipe fixtures before defining a local recipe
  (`MaterialFixtures.kt`, `RecipeFixtures.kt` hold real game recipes with `data.raw` amounts and
  times). A synthetic recipe is fine for a contrived rate, a cycle no vanilla recipe has, or a
  minimal fluid-row geometry; say why in a comment (e.g. `twoFluidOutputPlan` KDoc).
- Floating-point `assertEquals` uses the shared `TOLERANCE` (`1e-9`) from `de.bjrke.test`, not a
  per-assert literal. A coarser local delta is only for a deliberately rounded/measured value
  (display pixels, a three-decimal value, the URL round-trip's 12-digit precision).
- Use the assertion helpers instead of `assertTrue` over collections: membership →
  `assertContains(collection, element, message)` (strings keep the message as the fourth named
  parameter), absence → `assertContainsNot` (`kotlin.test` has no not-contains), emptiness →
  `assertEquals(emptyList(), actual)` / `emptySet()` / `emptyMap()` / `assertEquals("", string)` /
  `assertContentEquals` / `sequence.toList()`, existence → `assertNotNull(firstOrNull, message)`,
  `none`/`all` → equality on the filtered list. The equality form prints the failing elements;
  `assertTrue` prints only `false`. `assertTrue`/`assertFalse` are only for genuine predicates
  (comparisons, flags, scalar rules such as `components <= 1`). Use
  `assertIs`/`assertNotNull`/`assertNull`/`assertEquals` where they express the check.
- `assertAll` is only for independent assertions about one subject and rejects empty input. Repeated
  assertions over cases use `assertTable`/`assertTableOf` with the case as the element (`String`,
  `Pair`, `Triple`, local data class); `assertTable` labels each failure `case: <value>`. Do not
  collect case lambdas in `assertAll`. Loop-based suites derived from dumps or filtered production
  tables need their own per-group non-empty checks, including before an `all`/`none` assertion whose
  source can be empty. Do not append the actual value's `.toString()` to a message; equality
  assertions already print it — keep only context.
- **Build each real layout once and assert every invariant on it.** `realBlueprintsAreValid` in
  `BlueprintLayoutIntegrationTest` builds one layout per target and runs the overlap, inserter,
  tunnel, splitter, merge, stretch and belt-source checks; add a new invariant to that table
  instead of a new table over the same targets (the test KDoc owns the rule). A memoized `Layout`
  fixture is not the answer because suites may run in parallel.
- **A belt fed by several materials is only a merge when its own lanes cannot hold them.** The
  validation compares each belt tile's `LaneLoad` against the material it receives: a planned
  mixed input belt joining two single-material lanes is valid, a merge into an occupied lane is
  reported (`LayoutValidation` KDoc; `LayoutValidationTransportTest` pins both sides).
- `commonTest` runs on JVM **and** JS: keep it platform-neutral; target specifics go in `src/jvmTest`
  / `src/jsTest`. Heavy layout and blueprint suites belong in `jvmTest`; light kernel and unit
  suites stay in `commonTest`. Check a suite's source set rather than trusting a list. Move a
  suite to `jvmTest` rather than filtering it out in CI (Kotlin/JS cannot express a multi-suite
  exclude). `common/fixtures` stays in `commonTest` because `jsTest` reads it; moved `jvmTest`
  suites may still import it as a friend module.
- Iterate with `./gradlew jvmTest` and finish with `./gradlew spotlessApply check` (Spotless,
  Detekt, `jvmTest`, `jsBrowserTest` in headless Chrome) — one invocation, one Gradle process. The
  Gradle-run rule is in `AGENTS.md` §Testing.
- **The whole-material sweep is a benchmark, not a verification step.** `BlueprintBenchmarkTest`
  (`jvmTest`) runs a curated material list per surface and game mode at three normalize targets;
  plain `jvmTest` excludes it and `-Pbenchmark` re-adds it. Its KDoc owns the sweep, known failures
  and the web-UI URL in `SweepCase.toString()`. Run it only when a benchmark or curated sweep is
  the task; never to verify a change.
- Build logic (`buildSrc/**`) has its own plain `kotlin.test` suites (`SpriteResolverTest`,
  `SpriteRendererTest`, etc.); app-only `de.bjrke.test` helpers are unavailable there. The root
  `check` drives them through the nested `buildSrcTest` task; run them directly with
  `./gradlew -p buildSrc test`. `buildSrc/build.gradle.kts` owns the task/engine and
  root-invocation rationale; reports land in `buildSrc/build/reports/tests/test/` and
  `buildSrc/build/test-results/test/`. Never test agent tooling from the app suites: the build
  covers app and `buildSrc` tests only.

## Component tests (jsTest)

- React components are tested in `src/jsTest` with
  [React Testing Library](https://testing-library.com/docs/react-testing-library/intro/) in the
  real headless-Chrome karma browser used by `jsBrowserTest`.
- The RTL facade and `ComponentTest` live in `src/jsTest/.../de/bjrke/test/ReactTestingLibrary.kt`:
  `render(...)`, `screen`, `fireEvent`, `within(...)`, `changeTo(...)`, `key(...)`, per-test
  `IS_REACT_ACT_ENVIRONMENT` setup and RTL `cleanup()`. Extend `ComponentTest`. CSS checks call
  `web.cssom.getComputedStyle` directly and compare typed `CSSStyleDeclaration` fields;
  `normalizedColor`/`normalizedTransform` in `CssValues.kt` produce the legacy serialization
  computed styles return.
- Inner component `FC`s are `internal` so tests render them via `component.create { ... }`, not
  `url...` wrappers (which drag in router/recipe context).
- Debounced UI work is fired, not slept on: `withFakeTimers` from `de.bjrke.test` (`FakeTimers.kt`)
  captures the page timers and runs pending callbacks (`render`, `fireEvent.change`, `runPending`).
  Keep tests synchronous; see `ComponentTest` KDoc for the Promise/cleanup trap.
- npm test deps use `implementation(npm("<pkg>", "<version>"))` in `jsTest` (refresh lock with
  `./gradlew kotlinUpgradeYarnLock`), e.g. `./gradlew jsBrowserTest --tests "*MaterialSelectorTest*"`.

## Traps

- **A `@Test` that returns a Promise is cleaned up before the Promise resolves.** Kotlin's
  `@AfterTest` runs in a `finally` as soon as the test function returns, so `ComponentTest`
  unmounts the component while `.then` still runs and assertions see no DOM. Keep component tests
  synchronous; render inside the Promise only for a real async boundary (`TextEditHistoryTest`).
- **`gradlew` tests run with the project root as the working directory**; tests that shell out can
  resolve repository files from `System.getProperty("user.dir")`. `commonTest` cannot walk the
  source tree: put file-reading tests in `jvmTest` and locate the root by walking up from the
  working directory (see `IconCoverageTest`); prefer a Gradle task for guarding the build itself.
- **A one-line collection assertion becomes a multi-line block and can push a test method over
  `LongMethod` (60).** Converting `assertTrue(x.any { ... })` or `assertTrue(x.none { ... })` can
  add lines; build repeated rows up front or move plan construction into a fixture instead of
  suppressing the rule (assertion KDoc records the example).
- **A component suite that grows past Detekt's `LargeClass` belongs in a new suite by scenario, not
  under a suppression.** `BlueprintExportTest` was split into the icon/issues/panel suite and
  `BlueprintSpriteTest` (baked picture, box, rotation fallback, shadow pass). Same rule as an
  over-long non-component suite.
- **A jsTest that renders baked sprites must give its fake catalog URLs that exist in the test
  bundle.** Point fake `SpriteRef`s at `../icons/<name>.png` so karma does not log 404s; real
  sprites are covered by the JVM-side render/updateSprites fixtures and `SpriteCatalogCoverageTest`,
  not by asserting generated files in `jsTest` (see `BlueprintSpriteTest`).
- **The root build never runs `buildSrc/src/test` by itself.** Do not make `jar` depend on `test`
  (circular `test → testClasses → compileTestKotlin → jar`) and do not use a root `GradleBuild`
  task (`buildSrc` is a reserved build name); keep the nested `buildSrcTest` Exec task documented in
  `build.gradle.kts`.
- **`matchRoutes` does not predict the live render's params.** Probing
  `createAppRouter(history).matchRoutes(path)` reported the catch-all with undefined params for a
  URL with an empty segment, while the rendered app (`memory history` + `RouterProvider`) settled
  on another route: empty segments make later values slide into earlier params or fall back to a
  shorter route. Test route parsing by rendering and reading `useParams`, waiting for the render to
  settle; an initial load can render two or three different param sets. (Verified 2026-12-22 with a
  throwaway jsBrowserTest probe.)