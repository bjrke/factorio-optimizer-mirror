# Build and environment

The Gradle build, the web UI dev loop, generated game data, profiling and the JDK.
Load this file when a build or test task misbehaves, when running the web UI
locally, when regenerating prototypes or icons, or when profiling.

## Web UI dev loop

`./gradlew devServer` builds `build/dist/js/developmentExecutable` through
`jsBrowserDevelopmentExecutableDistribution` — one directory holding `index.html`,
the webpack bundle, `icons/`, `sprites/` and `prototypes/` — and serves it on
http://localhost:8080 with the JDK's own `jwebserver` (part of the JDK 25
prerequisite, no extra tooling). The server process is started detached, so the
build ends immediately and holds no lock while it serves; `-Pport=` moves it off
8080, `./gradlew stopDevServer` stops every instance it started. Pid and request
log per port live in `.gradle/dev-server/`, outside `build/`; the pid file also
records the process start time and command, and `stopDevServer` signals a process
only when both match, so a stale pid reused after a reboot is never killed. Every
run opens the site in the browser, also when the server is already up, and waits
for the port to answer first so the first load is not a connection error; without
`xdg-open` the task only logs the URL. A port that already answers is only
reported and opened — the task does not start a second server and does not fail.
There is no live reload: rerun `devServer` (or just the distribution task) and
refresh.

Do not start `jsBrowserDevelopmentRun` or any other `--continuous` build
(`AGENTS.md`): it is a Gradle build that stays alive and holds the project lock
for its whole lifetime, so every other build waits for it.

The static server only reads the site, one request at a time, so `build/` stays
disposable: `./gradlew clean` deletes the directory while the server keeps running and
answers 404 until the next `devServer` writes it again. That is what makes it safe to
leave up while the sandbox agent runs its own builds — the reverse of the continuous
dev server, which must not be running then.

## Generated data — do not hand-edit

`./gradlew updateGameData` refreshes all generated game data in one invocation: both prototype
dumps, icons and preview sprites. The sprites run after the dumps they read.

- `src/commonMain/resources/prototypes/{base,space-age}.json` are `data.raw`
  dumps from `factorio --dump-data` for the base game and base + Space Age DLC.
  Regenerate with `./gradlew dumpPrototypes` (needs a Factorio Steam install).
  Because the game resolves the whole data stage, the dump already contains every
  `data-updates.lua`/`data-final-fixes.lua` change; the sanitizer in
  `buildSrc/` keeps only the prototype categories and fields the parser reads
  (recipes, machines, belts and their underground reach, inserters, poles, pumps,
  fluids, labs, surface properties, ...). The raw dumps stay in
  `build/prototype-dump/`, so after changing the sanitizer `./gradlew
  sanitizePrototypes` regenerates the resources without Factorio. `RecipeLoader`
  (`game/production/`) caches parsed results; the UI and CLI use the base dump,
  or the Space Age dump when Space Age is active.
- `src/commonMain/resources/prototypes/version.json` records the Factorio
  version the dumps came from (`{"major":2,"minor":1,"patch":25}`). It is
  generated, never hand-edited: `sanitizePrototypes` writes it from
  `build/prototype-dump/{base,space-age}/factorio-current.log`, and
  `dumpPrototypes` runs that same sanitize step after dumping. The blueprint
  envelope, the footer and the CLI settings read it.
- `src/jsMain/resources/icons/*.png` are 64x64 icons cropped from the 120x64
  source sheets of a Linux Factorio Steam install. `./gradlew updateImages` copies
  and optimizes only icons whose top-left 64x64 region changed by more than
  `imageChangedThreshold` (needs `imagemagick optipng pngquant`). Do not add icons
  by hand.
- `src/jsMain/resources/sprites/` holds the blueprint preview's baked entity art:
  one PNG per entity and variant plus `catalog.json` with the variant keys and
  center-relative boxes (`blueprint/preview`). `./gradlew updateSprites`
  composites it from the raw dumps in `build/prototype-dump/` and the entity art
  of the same Steam install (`__base__`/`__space-age__` paths under its `data/`),
  then palettises the PNGs with `pngquant`/`optipng` (needs both, like the icons);
  run `./gradlew dumpPrototypes` first when the dumps are missing. 2.1.25 resolves
  64 entities into 237 variants (382 PNGs) of about 8 MB in a couple of minutes,
  because a machine with direction art bakes all four facings and their mirrors.
  An entity or variant the bake cannot read is warned about and skipped; the
  preview draws no picture for a missing placement, and `SpriteCatalogCoverageTest`
  fails when the committed catalog does not cover every entity the layout emits.
  Do not hand-edit the PNGs or `catalog.json`.

## Profiling

`./gradlew jvmTest -Pprofile` attaches JDK Flight Recorder
(`-XX:StartFlightRecording=…,settings=profile,dumponexit=true`,
`-XX:FlightRecorderOptions=stackdepth=1024`). It writes
`build/profiles/jvmTest/jvmTest-<pid>.jfr` and forces `maxParallelForks = 1`, so
every test case lands in one recording — that recording *is* the merge across
test cases. The property makes the task delete the directory before each run and
never counts as up to date, so a stale profile cannot be mistaken for a fresh one.

The report is CPU only: self time per method from `jdk.ExecutionSample`. The
recording also carries `jdk.ThreadPark` with stacks, so blocking time can be
inspected without a re-run; `jdk.ThreadSleep` and monitor contention are **not**
recorded (the skill lists the event types that are). One profiler
only: a second sampler or a generated report is not added, and a wall-clock
question is answered from this recording.

There is no report generator and no text artifact: the JDK's own tooling reads
the recording. Open the `.jfr` in IntelliJ's JFR viewer (`File | Open`), JDK
Mission Control, or use the JDK CLI:

```
jfr view --width 160 hot-methods build/profiles/jvmTest/jvmTest-<pid>.jfr
jfr summary build/profiles/jvmTest/jvmTest-<pid>.jfr
```

Filter to `de.bjrke` in the viewer: the recording starts at JVM launch and
includes Gradle's test framework and regex/class-loading work. For the agent
workflow (filtering to `de.bjrke`, allocation/exception views), see
`.opencode/skills/jfr-profiles/SKILL.md`.

### Whole-material benchmark

`./gradlew jvmTest -Pbenchmark -Pprofile` profiles the opt-in
`BlueprintBenchmarkTest` sweep. It costs minutes and is a stress run, not a
verification step. Re-profile before and after a change; old numbers are only a
snapshot because the code moves. Classify each sample by the first
frame in a stage package (`blueprint/planning/band`, `blueprint/placing/route`
plus `blueprint/placing/routing`, `blueprint/placing/compaction`,
`blueprint/layout/validation`) to get the split; `jfr print` defaults to five
frames, so pass `--stack-depth 40`.

## Prerequisites

- JDK 25 is required. `gradle.properties` sets
  `org.gradle.java.installations.auto-download=false`, so a local JDK 25 must
  exist or the build fails with a cryptic error (only the installed version
  string). CI image: `$CI_REGISTRY_IMAGE:latest`
  (`registry.gitlab.com/bjrke/factorio-optimizer:latest`), built from
  `ci/Dockerfile` on `gradle:9.9.4-jdk25` plus Google Chrome for `jsBrowserTest`.

## Related tooling

- `buildSrc/` — Gradle build logic (`dumpPrototypes`, `sanitizePrototypes`,
  `updateImages` are the `factorio` group tasks, `devServer`/`stopDevServer` the
  `application` ones; the task actions only call the helper).
- `.opencode/skills/` — the Factorio blueprint, optimizer and JFR profiling
  skills.

## CI

`.gitlab-ci.yml` runs `gradle --no-daemon -PCI … check jsBrowserDistribution`
on every pipeline — incremental compilation off and the Kotlin compiler
in-process, so only the one build's own work runs — with `.gradle` as
`GRADLE_USER_HOME`. Its header comment is the authoritative description of the
cache layout, the configuration-cache keystore and the `-PCI` build-cache
opt-out; the traps below record the failures that layout causes when it drifts.

- **`BuildInfo.date` is the commit timestamp** (`CI_COMMIT_TIMESTAMP`, falling
  back to `git show -s --format=%cI`), not the wall-clock build time: it is
  stable per commit, which is what keeps `generateBuildInfo` up to date locally
  and the configuration cache valid.
- **Nothing that changes per pipeline may be read while configuring.**
  `generateBuildInfo` declares date/commit/branch as a `MapProperty` input read
  only when the copy runs; a configuration-time `System.getenv`, `Instant.now()`
  or `expand`, or any file collection *resolved* while configuring, discards the
  entry every commit or freezes a stale value (see Traps for the Spotless cases).
  Substituted values are escaped as Kotlin string literals
  (`substituteKotlinStringValues` in `buildSrc`), so a Git ref containing `"`,
  `\` or `$` cannot break the generated `BuildInfo.kt`.
- **The production bundle is minified by esbuild** (`esbuild-loader` via
  `webpack.config.d/02-esbuild-minify.js`), not webpack's Terser default; the
  dev bundle stays unminified either way. Development builds and `jsBrowserTest`
  do not load that config path.
- **CI compiles in-process.** A pipeline is a single build, so a Kotlin daemon's
  start-up is never amortized; locally the daemon is reused and its separate JVM
  keeps metaspace pressure off the Gradle daemon.

## Traps

- **kotlin-wrappers 2026.12.5 needs Kotlin 2.5, the `plugin.js-plain-objects` plugin and
  explicit CSSOM imports.** The BOM switched CSS enum values from companion members to
  top-level extension properties on the type's companion (`Position.Companion.absolute`,
  `Display.Companion.inlineBlock`, ...), moved `rgb`/`rotate`/`scalex` to
  `web.cssom.functions`, and `none` to `web.cssom.constants`; each used value needs its own
  import, otherwise Kotlin reports `Unresolved reference 'absolute'`. Also declare npm
  packages with `npm(...)` directly: `implementation(npm(...))` is deprecated in 2.5.
  Wrapper types such as `react.ErrorInfo`, `react.RefObject` and the CSSOM types carry
  `kotlinx.js.JsPlainObject` from `org.jetbrains.kotlin:kotlin-js-plain-objects`
  (declared in `jsMain`). Do not mark own React props interfaces with it: their supertype
  `react.Props` is not a plain object, and the plugin rejects a `JsPlainObject` extending a
  non-plain interface (`JS_PLAIN_OBJECT_CAN_EXTEND_ONLY_OTHER_JS_PLAIN_OBJECTS`). Interfaces
  with methods, like the RTL `RenderResult`/`Screen`/`FireEvent` facades, cannot be plain
  objects either; fixed-shape RTL option helpers use `@JsPlainObject`. Tests call
  `web.cssom.getComputedStyle` directly and compare its typed `CSSStyleDeclaration` fields
  (px lengths, `Color`, `Display`, `Visibility`, ...). The `rgb(...)` and `matrix(...)`
  constructors serialize modern/minified syntax (`rgb(r g b)`, no spaces after commas), so
  `de.bjrke.test.normalizedColor`/`normalizedTransform` apply them to a throwaway element to
  get the legacy computed-style serialization before comparing.
- **Pass tool arguments as argv lists, never through `sh -c`.** `updateImages` and
  `updateSprites` run `mogrify`, `chmod`, `pngquant` and `optipng` through
  `runTool`; a filename containing `'` breaks shell quoting and can inject shell
  syntax.
- **An underground belt's or loader's `structure.direction_out` frame is authored
  facing into the tunnel, and the frame carries its own shadow.** Turning that
  layer a half turn moves the hood behind the exit but drags the shadow to the
  wrong side; flip it north–south (`SpriteLayer.flipY` in `spriteResolver.kt`) so
  the hood faces back toward the entrance while the shadow stays on the
  south-east side. The game itself resolves this by picking the opposite-facing
  column of the sheet.
- **`draw_as_shadow` layers must bake into a separate image, not the entity's
  picture.** The preview draws every shadow before every body because a shadow
  belongs under the neighbouring entity it falls on too; and it never turns a
  shadow with its picture, because a shadow falls to the same side whatever way
  the entity faces. `SpriteEntry` and `SpritePlacement` document both rules.
- **The preview's view is sized from the sprites, not the entity footprints.**
  Game art overhangs its tile — a belt's curve, a pole's long shadow, the
  electromagnetic plant's shadow reaching two tiles east — and the foreignObject
  clips anything past the view. Union `SpritePlacement.bounds(area)` into the
  box before rounding to whole tiles, or the art ends in a straight cut at the
  edge. `TileBox` documents the geometry.
- **Pictures are painted from the plan's top to its bottom.** The layout's entity
  list is placement order, which has nothing to do with depth. Sorting by the
  entity centre's y (the blueprint's `position`) draws a southern neighbour over
  a northern one's overhang, the way the game does; shadows still come before
  every body.
- **A machine turns only where its prototype's art has direction frames.** The
  assemblers, furnaces, cryogenic plant, foundry body and electromagnetic plant
  are drawn as authored for every facing; the game selects another frame only
  where the dump has `animation.<direction>` (chemical plant, oil refinery,
  drills, crusher, recycler) or direction-keyed connection stubs (the foundry's
  `north_animation`/…). Turning a single-frame machine shows it upside down, so
  the bake writes `default` for those and the view must not rotate it.
- **`working_visualisations` carry body art, not only lights.** `always_draw`
  entries hold the cryogenic plant's glass, the electromagnetic plant's main
  column and the foundry's pipe connections, and some machines keep a split
  animation (`filenames`/`lines_per_file`) beside the main one. Skipping them
  leaves transparent holes in the machine; baking a recipe-tinted mask untinted
  paints it wrong, so drop the masks and keep the other tinted overlays (an oil
  refinery's fluid pipes) drawn untinted.
- **`cache: archive` is not a GitLab CI keyword.** Adding `archive: tar` under
  `cache` fails config validation with `cache config contains unknown keys:
  archive`, which GitLab shows on the pipeline page before any job starts. The
  only cache keywords are `key`, `paths`, `untracked`, `when`, `policy`,
  `unprotect` and `fallback_keys`; the archive is a zip and already keeps
  symlinks. Verified against the GitLab CI reference (`ci/yaml`).
- **`cache:key:files` takes at most two files.** A third entry fails the pipeline
  before any job starts with `jobs:test:cache:key:files config has too many items
  (maximum is 2)`. Key on the two files that must invalidate the archive and
  let the rest ride along: the Gradle version in the image is already named by the
  `.gradle/caches/<version>/…` cache path. A hand-typed `cache:key:prefix` would
  reintroduce the duplication the key files exist to avoid.
- **`Calculating task graph as no cached configuration is available for tasks: …
  check jsBrowserDistribution` means the computed configuration cache key has no
  entry, which is almost always a *key* change, not a missing or invalid entry.**
  The build closes with `Configuration cache entry stored` instead of `Reusing
  configuration cache.`/`Configuration cache entry reused`, and the archive it
  restored can be perfectly fine. Causes, in the order seen:
  1. `.gradle/caches/<version>/cc-keystore` is not in `cache.paths` (or was
     deleted), so the job encrypts with a fresh key and hashes that new key into
     the configuration cache key.
  2. The restored archive came from a pipeline whose `cache.paths` did not include
     `.gradle/configuration-cache` at all. Keeping `.gitlab-ci.yml` in
     `key.files` separates those layouts.
  A genuine fingerprint change says `configuration cache cannot be reused because
  …` and names the file, environment variable or user home; read that reason
  instead of guessing. Never "fix" this by deleting the entry locally.
- **`an input to unknown location has changed` is a file collection resolved while
  configuring, and a Spotless `target("src/**/*.kt")` glob is the one in this
  build.** Measured with
  `check jsBrowserDistribution --configuration-cache --dry-run`: with
  `target("src/**/*.kt", "buildSrc/**/*.kt")` an edit of a `.kt` file, a new `.kt`
  file under `src/` — even `src/commonMain/resources/Foo.kt`, outside every source
  set — or a new `.kt` under `buildSrc/` discarded the entry, while a new `.txt`
  file, `LICENSE`, `knowledge/**`, `config/detekt/detekt.yml` and
  `buildSrc/templates/**` (non-Kotlin) did not. The reason is a
  `ConfigurationCacheFingerprint$WorkInputs` fingerprint written by
  `fileCollectionObserved` (`ConfigurationCacheFingerprintChecker` in
  `gradle-configuration-cache-9.9.4.jar`, template `an input to %s has changed`;
  `%s` is `PropertyTrace.Unknown`). An added non-Kotlin file under the same
  `buildSrc/templates/` directory did *not* discard it, so the trigger is the
  glob, not a buildSrc rebuild. `target(String)` builds
  `project.fileTree(projectDir).include(pattern)`, which is resolved against the
  project directory while configuring, so the entry carries the Kotlin source
  content. `target(layout.projectDirectory.dir("src").asFileTree.matching {
  include("**/*.kt") }, …)` covers the same files without the fingerprint: the
  entry then survived content edits, new source files and files outside the
  source sets, and `spotlessCheck` still failed for unformatted Kotlin in `src/`
  and `buildSrc/src/` while skipping `buildSrc/build/`.
- **`cannot be reused because file '.git/HEAD' has changed` is Spotless's
  line-ending policy, not the git providers in `build.gradle.kts`.**
  `SpotlessExtension.lineEndings` defaults to
  `GIT_ATTRIBUTES_FAST_ALLSAME`, and `FormatExtension` hands each `SpotlessTask`
  a `project.provider { … }` that builds the policy; the configuration cache has
  to evaluate that provider at *store* time, so JGit opens the repository during
  configuration and `.git/HEAD`, `.git/config`, `commondir`, `objects`, `refs`,
  the system/user `gitconfig`, the PATH search for `git` and one `.gitattributes`
  path per target file all land in `buildfingerprint.bin`. A local branch keeps
  `ref: refs/heads/<branch>` there, which is commit-invariant, but a GitLab
  checkout is detached and stores the commit SHA, so every pipeline rejected the
  entry while everything else matched. `providers.exec { git … }` is *not* the
  cause: a probe project with only that pattern still reuses after a commit.
  `spotless { lineEndings = LineEnding.UNIX }` drops every `.git` fingerprint and
  the entry survives `git checkout --detach`; the policy object simply no longer
  reads git. `GIT_ATTRIBUTES` is rejected by the plugin, and
  `org.gradle.configuration-cache.inputs.unsafe.ignore.file-system-checks` does
  not help — it covers existence/directory checks, not a content read
  (`.git`, `.git/HEAD`, `**/.git/**` and absolute paths were all tried). Read a
  fingerprint directly by storing once with
  `-Dorg.gradle.internal.configuration-cache.encryption=false` and grepping the
  entry: `strings .gradle/configuration-cache/<entry>/buildfingerprint.bin |
  grep '\.git/'`.
- **A `cannot be reused` reason naming a file under
  `.gradle/caches/<version>/` is missing restored state, not a real change.** The
  entry fingerprints the instrumented Kotlin DSL script classes and the version
  catalog accessors, and one pipeline each reported
  `file '…/kotlin-dsl/scripts/…/instrumented/classes' has been removed` and `file
  '…/dependencies-accessors/<hash>/classes' has been removed`. Add the named
  directory to `cache.paths` instead of deleting the entry.
- **`detektMainJvm`/`detektTestJvm` report "compiler errors found during analysis"
  although the code compiles.** Both with and
  without working-tree changes: both tasks print `There were 3 compiler errors
  found during analysis. This affects accuracy of reporting.` while `check` (and
  `compileKotlinJvm`) succeed, and no error names a file. Each `expect`/`actual`
  pair contributes three of these errors (the pair plus the two
  "same module"/"no corresponding declaration" messages it triggers), so the
  count grew from 3 to 6 when `loadGameVersionDump` joined `loadPrototypeDump`.
  detekt analyzes `commonMain` and `jvmMain` as one fragment, which is a known
  detekt limitation (issue #9602). Treat it as analysis-only noise unless a
  message names something other than an `expect`/`actual` pair or a finding looks
  wrong; prove a real compile failure with `./gradlew jvmTest`, not with this line.
- **A package move can crash `detektTestJvm` with a stale-analysis-index
  `FileNotFoundException`.** After moving `Blueprint` to `blueprint/printing/model`, the
  typed task failed resolving a class from
  `build/libs/factorio-optimizer-jvm-1.0.jar` even though the jar already contained
  only the new path; `--rerun-tasks` did not help, `./gradlew --stop` plus a rerun
  did. Recognize it by a `FileNotFoundException` for a jar entry that no longer
  exists — restart the daemon instead of editing code.
- **A `Copy` filter lambda cannot be used with the configuration cache.** A
  `filter { line -> … }` that reaches a build-script `val` closes over the script
  object, and `--configuration-cache-problems=fail` fails the build with
  `cannot serialize Gradle script object references`. `generateBuildInfo` therefore
  filters with a named `ReplaceValues` transformer that reads a `MapProperty`
  (`inputs.property("values", buildInfo)`), which is Configuration Cache-safe and
  keeps the substitution at execution time. Any task action has the same constraint,
  so `devServer` captures the paths it needs as locals.
- **A cold or stale Gradle daemon can fail build-script compilation with
  `Unresolved reference 'de'`.** After the daemon was stopped, `./gradlew` reported
  the `de.bjrke.factorio.optimizer.buildlogic.*` imports in `build.gradle.kts` as
  unresolved even though `buildSrc/build/libs/buildSrc.jar` contained the classes.
  It is a stale script classpath, not a code error: retry, or rerun the underlying
  task with `--rerun-tasks`; clearing `.gradle/<version>` plus `buildSrc/build`
  rebuilds `buildSrc` and succeeds. Do not edit `build.gradle.kts` over it.
- **Never delete `buildSrc/build/kotlin` while a Kotlin daemon from an earlier run
  is still alive.** A Kotlin compile daemon outlives the Gradle daemon that started
  it (seen: one from 20:02 still writing at 21:13, hours after `--stop`). Removing
  the cache directory underneath it makes the *next* builds fail with
  `Could not close incremental caches … NoSuchFileException` or `Can't write logical
  size … caches-jvm/inputs` / `Failed to clean up output files`, i.e. directories
  vanishing mid-write. Cure, in order: `./gradlew --stop`,
  `pkill -f '[K]otlinCompileDaemon'`, `rm -rf buildSrc/build`, then run again.
- **Host-share phantoms recur and block every build.** On the virtiofs checkout an
  interrupted Gradle run leaves entries that `stat` rejects while `ls` lists them
  as `d?????????`; renaming their *immediate* parent fails too, so detach at the
  shallowest ancestor that accepts the rename (`de` → `de_`, `META-INF` →
  `META-INF_`), then remove the tree. Recognize it by `Failed to clean up output
  files` or `Cannot access output property 'destinationDirectory'`.
- **A JFR recording is per forked JVM and needs an existing output directory.**
  `-XX:StartFlightRecording=filename=…/jvmTest-%p.jfr` expands `%p` to the PID but
  does not create `…/profiles/jvmTest`, so the `-Pprofile` branch of `jvmTest`
  creates it in `doFirst` (and deletes it first, or old PIDs would mix into a
  "merged" run).
  JFR also truncates stacks at 64 frames by default;
  `-XX:FlightRecorderOptions=stackdepth=1024` is required for deep Kotlin call
  chains, and `jfr view`/JMC show the caller chain only from the stored depth.
  See §Profiling above.
- **A build-script test exclude still applies when the run is narrowed with `--tests`.**
  Gradle ANDs `filter { excludeTestsMatching(…) }` with the command-line includes, so a
  class excluded for `jvmTest` matches nothing even when `--tests` names it. `jvmTest`
  therefore clears its exclude patterns in a `doFirst` once the task knows its `--tests`
  patterns; reading them needs
  `org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter`, because the public
  `TestFilter` exposes only the configured patterns. The filter
  is read in `DefaultTestExecuter.execute`, after the `doFirst` actions.
