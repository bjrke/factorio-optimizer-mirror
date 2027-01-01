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
  per-test callbacks (`OptimizationResultTestBase`; its KDoc owns the public-base rule). Prove a
  split moved no test by diffing the sorted `fun <name>()` list before and after
  (`grep -oP 'fun \K[a-zA-Z]+(?=\()' | sort`); keep the suite's original name on one part.
- A fixtures file in the **same package** must live in a subpackage (e.g.
  `jvmTest/.../blueprint/printing/fixtures/`): an `internal` top-level fixture sharing a name with
  another suite's `private` top-level value is a Kotlin `REDECLARATION`, and Kotlin does not allow
  star-importing an `object`. Import each fixture by name; project packages use no wildcards.
- Fixtures are context-parameterized: extend `BaseGameCtxTest` or delegate the interface with
  `GameCtxTestMixin by BaseGameCtxTest()`. `BaseGameCtxTest`, `GameCtxTestMixin` and
  `MaterialFixtures` KDoc own the registry isolation, fluid-set and `forActiveMods`/`forSurface`
  rules.
- Recipe fixtures reach a production through `Recipe.indexedForTest()`;
  `RecipeIndexFixtures` and `optimizationResult` KDoc own the sentinel-slot and recipe-identity
  rules.
- Prefer data that can be tested alone: `LayoutCompaction` takes a list of entities and
  `LayoutRouter` only reads the placer, so neither needs a full `BlueprintPlan`.
- Test-only code lives in the test source set, not in `commonMain`. Layout suites read entities and
  failures through `LayoutResult.layoutDump()` (also the CLI `--layout` read-back) or the `Layout`
  fixture that wraps it; `Layout` and `LayoutResult` KDoc own the lazy build, read-back and wrapper
  rules. No production type widens visibility for tests; a new layout fact is a property on
  `Layout`, not a second dump function.
- The fixture KDoc owns the current details: `BaseGameCtxTest`/`GameCtxTestMixin` (registry
  isolation), `Layout` (read-back and failure assertion), `assertions.kt` (collection, `assertAll`
  and table rules), `ReactTestingLibrary.kt`/`FakeTimers.kt` (component harness).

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
- `Layout` KDoc owns the fixture read-back and the requirement that every layout test asserts
  `failures` empty unless it pins failure reporting (e.g.
  `aRowThatCannotFitReportsTheMissingMaterials`).
- Use the shared material and recipe fixtures before defining a local recipe
  (`MaterialFixtures.kt`, `RecipeFixtures.kt` hold real game recipes with `data.raw` amounts and
  times). A synthetic recipe is fine for a contrived rate, a cycle no vanilla recipe has, or a
  minimal fluid-row geometry; say why in a comment (e.g. `twoFluidOutputPlan` KDoc).
- Shared `TOLERANCE` and the collection, `assertAll` and table assertion helpers live in
  `de.bjrke.test` (`assertions.kt`); its KDoc owns the precision, membership/emptiness/search,
  case-label and empty-list rules.
- **Build each real layout once and assert every invariant on it.** `BlueprintLayoutIntegrationTest`
  KDoc owns the `realBlueprintsAreValid` table rule; add invariants there instead of a second table
  over the same targets, and do not memoize `Layout` because suites may run in parallel.
- **A belt fed by several materials is only a merge when its own lanes cannot hold them.**
  `LayoutValidation` KDoc owns the lane comparison; `LayoutValidationTransportTest` pins both sides.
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
  KDoc owns the sweep, known failures and the web-UI URL in `SweepCase.toString()`. Run it only
  when a benchmark or curated sweep is the task; never to verify a change.
- Build logic (`buildSrc/**`) has its own plain `kotlin.test` suites; run them with
  `./gradlew -p buildSrc test`. `buildSrc/build.gradle.kts` owns the engine, root-invocation and
  task-wiring rules; never test agent tooling from the app suites (the build covers app and
  `buildSrc` tests only).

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
  captures the page timers and runs pending callbacks. Keep tests synchronous; see `ComponentTest`
  KDoc for the Promise/cleanup trap.
- npm test deps use `implementation(npm("<pkg>", "<version>"))` in `jsTest` (refresh lock with
  `./gradlew kotlinUpgradeYarnLock`), e.g. `./gradlew jsBrowserTest --tests "*MaterialSelectorTest*"`.

## Traps

- **`gradlew` tests run with the project root as the working directory**; tests that shell out can
  resolve repository files from `System.getProperty("user.dir")`. `commonTest` cannot walk the
  source tree: put file-reading tests in `jvmTest` and locate the root by walking up from the
  working directory (see `IconCoverageTest`); prefer a Gradle task for guarding the build itself.
- **A component suite that grows past Detekt's `LargeClass` belongs in a new suite by scenario, not
  under a suppression.** `BlueprintExportTest` was split into the icon/issues/panel suite and
  `BlueprintSpriteTest` (baked picture, box, rotation fallback, shadow pass). Same rule as an
  over-long non-component suite.
- **`matchRoutes` does not predict the live render's params.** Probing
  `createAppRouter(history).matchRoutes(path)` reported the catch-all with undefined params for a
  URL with an empty segment, while the rendered app (`memory history` + `RouterProvider`) settled
  on another route: empty segments make later values slide into earlier params or fall back to a
  shorter route. Test route parsing by rendering and reading `useParams`, waiting for the render to
  settle; an initial load can render two or three different param sets. (Verified 2026-12-22 with a
  throwaway jsBrowserTest probe.)