# Build and environment

The Gradle build, generated game data, profiling and the JDK. Load this file when
a build or test task misbehaves, when regenerating prototypes or icons, or when
profiling.

## Web UI dev loop

Two ways to look at the UI locally, with different costs:

- `./gradlew jsBrowserDevelopmentRun --continuous` runs webpack-dev-server with live
  reload. It is a Gradle build that stays alive, so it holds the project lock for as
  long as it runs: every other build (`jvmTest`, `spotlessApply`, `clean`, the
  sandbox agent's builds) waits for it. Stop it before anything else builds.
- `./gradlew devServer` builds `build/dist/js/developmentExecutable` through
  `jsBrowserDevelopmentExecutableDistribution` — one directory holding `index.html`,
  the webpack bundle, `icons/` and `prototypes/` — and serves it on
  http://localhost:8080 with the JDK's own `jwebserver` (part of the JDK 25
  prerequisite, no extra tooling). The server process is started detached, so the
  build ends immediately and holds no lock while it serves; `-Pport=` moves it off
  8080, `./gradlew stopDevServer` stops every instance it started. Pid and request
  log per port live in `.gradle/dev-server/`, outside `build/`. Every run opens the
  site in the browser, also when the server is already up, and waits for the port to
  answer first so the first load is not a connection error; without `xdg-open` the
  task only logs the URL. A port that already answers is only reported and opened —
  the task does not start a second server and does not fail. There is no live reload:
  rerun `devServer` (or just the distribution task) and refresh.

The static server only reads the site, one request at a time, so `build/` stays
disposable: `./gradlew clean` deletes the directory while the server keeps running and
answers 404 until the next `devServer` writes it again. That is what makes it safe to
leave up while the sandbox agent runs its own builds — the reverse of the dev server,
which must not be running then.

## Generated data — do not hand-edit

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
- `src/jsMain/resources/icons/*.png` are 64x64 icons cropped from the 120x64
  source sheets of a Linux Factorio Steam install. `./gradlew updateImages` copies
  and optimizes only icons whose top-left 64x64 region changed by more than
  `imageChangedThreshold` (needs `imagemagick optipng pngquant`). Do not add icons
  by hand.

## Profiling

`./gradlew jvmTest -Pprofile` attaches JDK Flight Recorder
(`-XX:StartFlightRecording=…,settings=profile,dumponexit=true`,
`-XX:FlightRecorderOptions=stackdepth=1024`). It writes
`build/profiles/jvmTest/jvmTest-<pid>.jfr` and forces `maxParallelForks = 1`, so
every test case lands in one recording — that recording *is* the merge across
test cases. The property makes the task delete the directory before each run and
never counts as up to date, so a stale profile cannot be mistaken for a fresh one.

The report is CPU only: self time per method from `jdk.ExecutionSample`. The
recording also carries `jdk.ThreadPark`, `jdk.ThreadSleep` and monitor events
with stacks, so blocking time can be inspected without a re-run. One profiler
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
verification step. The 2026-11-29 baseline spans 151 s (153 s with JFR and
122 s without), 11,580 main-thread samples and ~237 GB of allocation:
routing 59%, compaction 14%, band search 13%, validation 9%, and 36% of samples
in hash/equals/comparator frames. The per-block numbers live in `todo.md`
§Performance findings; re-profile before comparing them, because the code moves
and the numbers are only a snapshot. Classify each sample by the first frame in a
stage package (`blueprint/planning/band`, `blueprint/placing/route` plus
`blueprint/placing/routing`, `blueprint/placing/compaction`,
`blueprint/layout/validation`) to get the split; `jfr print` defaults to five
frames, so pass `--stack-depth 40`.

## Prerequisites

- JDK 25 is required. `gradle.properties` sets
  `org.gradle.java.installations.auto-download=false`, so a local JDK 25 must
  exist or the build fails with a cryptic error (only the installed version
  string). CI image: `$CI_REGISTRY_IMAGE:latest`
  (`registry.gitlab.com/bjrke/factorio-optimizer:latest`), built from
  `ci/Dockerfile` on `gradle:9.8.1-jdk25` plus Google Chrome for `jsBrowserTest`.

## Related tooling

- `buildSrc/` — Gradle build logic (`dumpPrototypes`, `sanitizePrototypes`,
  `updateImages` are the `factorio` group tasks, `devServer`/`stopDevServer` the
  `application` ones; the task actions only call the helper).
- `.opencode/skills/` — the Factorio blueprint and optimizer skills.

## CI pipeline

`.gitlab-ci.yml` runs `gradle --no-daemon -PCI … check jsBrowserDistribution`
on every pipeline and caches `.gradle` as `GRADLE_USER_HOME`.

- **`-PCI` keeps the build clean.** `build.gradle.kts` reads the `CI` project
  property and calls `outputs.cacheIf { false }` on every task, so no compile,
  test, detekt or Spotless result is ever restored from an earlier commit; the
  build cache only serves `buildSrc` (a separate build, unaffected by that
  block). `.gradle/9.8.1` (the task history behind up-to-date checks) is
  deliberately not cached for the same reason.
- **`buildSrc/build` and `buildSrc/.gradle` are cached as a unit.** Rebuilding
  buildSrc invalidates the configuration cache entry even when the resulting jar
  is byte-identical, and a pipeline checkout has neither directory; without both
  restored, the configuration cache would be discarded on every pipeline. This
  is the only build output CI restores, and it is build logic, not the product.
- **The configuration cache is persisted** in `.gradle/configuration-cache` and
  is reused across commits, so nothing that changes per pipeline may be read
  while configuring: `generateBuildInfo` declares date/commit/branch as a
  `MapProperty` input fed by `providers.environmentVariable`/`providers.exec`,
  which is only read when the copy runs. A configuration-time `System.getenv`,
  `Instant.now()` or `expand` discards the entry every commit or freezes a stale
  value, and so does any file collection *resolved* while configuring, even when
  it is "only" a task input — the Spotless `target` globs were such a collection
  until 2026-11-16 (see Traps). Spotless's default line-ending policy read the
  whole `.git` directory, detached CI `HEAD` included, until 2026-11-17; the
  `spotless { lineEndings = LineEnding.UNIX }` line removed that (see Traps).
- **The entry is encrypted, and the key has to be cached with it.** Gradle 9.8
  encrypts each entry with a random key it generates into
  `.gradle/caches/9.8.1/cc-keystore` (`Encryption key source: default Gradle
  keystore (pkcs12)` at `--info`), and a hash of that key is part of the
  configuration cache key. Without the keystore every pipeline generates a new
  key, looks under a key nothing was stored under and logs `no cached
  configuration is available`, so `.gradle/configuration-cache` alone is dead
  weight. The generated state the entry fingerprints lives beside it and has to
  be restored too: `.gradle/caches/9.8.1/kotlin-dsl` (the instrumented Kotlin DSL
  script classes) and `.gradle/caches/9.8.1/dependencies-accessors` (the version
  catalog accessor classes), each rejected as `file '…/classes' has been
  removed` when missing. Verified on 9.8.1 with a `GRADLE_USER_HOME` pruned to
  `cache.paths`, a restored `.gradle/configuration-cache` and `check
  jsBrowserDistribution --dry-run`: no keystore → `no cached configuration is
  available`, keystore only → the `kotlin-dsl` reason, keystore and `kotlin-dsl`
  → the `dependencies-accessors` reason, all three → `Reusing configuration
  cache.` Nothing else under `caches/9.8.1` is fingerprinted:
  `generated-gradle-jars`, `file-hashes` and `fileContent` were absent in the
  reusing run. A *different* `GRADLE_USER_HOME` path is a
  fingerprint input of its own (`cannot be reused because Gradle user home
  directory has changed`), which is why it stays `$CI_PROJECT_DIR/.gradle`.
- **`BuildInfo.date` is the commit timestamp** (`CI_COMMIT_TIMESTAMP`, falling
  back to `git show -s --format=%cI`), not the wall-clock build time: it is
  stable per commit, which is what keeps `generateBuildInfo` up to date locally
  and the configuration cache valid.
- **`build/js/node_modules` is cached as part of the zip cache.** GitLab's cache
  archive, including the fastzip path the shared runners use, stores and
  restores symlinks, so the restored Yarn install keeps its `.bin` links and
  only needs validating; no `cache:archive` keyword is needed or accepted (see
  Traps).
- **The cache key uses `gradle/libs.versions.toml` and `.gitlab-ci.yml`.** The
  second is there because its `cache.paths` *are* the archive layout: a layout
  change must start a fresh key, or a pipeline still running an older path list
  overwrites the archive without the directories it does not know. `ci/Dockerfile`
  had to leave the key because `cache:key:files` takes at most two entries (see
  Traps): the Gradle version it pins is named by the `.gradle/caches/9.8.1/…`
  path in the same file, and any other toolchain change requires a manual image
  build, i.e. a deliberate act with a visible pipeline. A key file that does not
  exist is silently ignored, so a path must stay in sync with the real location.
  The price of keying on the CI file is one cold cache per CI-config change.
- **Only the `test` job caches anything.** `pages` and `docker-image` never run
  Gradle; with a global `cache:` block they still restored and re-uploaded the
  ~22k-file archive on every pipeline (15 s+ of runner time each) and could
  propagate whatever layout they restored.
- **Node comes from the cache, not from the image.** The Kotlin/JS plugin
  downloads its Node distribution into `.gradle/nodejs` (202 MiB, one directory
  per version plus a `.hash` file). A pipeline checkout has neither, so without
  the cache entry every pipeline fetched and unpacked it again; caching the
  directory and its hash keeps `kotlinNodeJsSetup` up to date. The version is
  defined in exactly one place — the plugin's default for the pinned Kotlin
  release — which is why the CI image deliberately carries no Node.
- **The production bundle is minified by esbuild** (`esbuild-loader` via
  `webpack.config.d/02-esbuild-minify.js`), not webpack's Terser default; the
  dev bundle stays unminified either way. Development builds and `jsBrowserTest`
  do not load that config path.
- **CI cannot choose the image pull policy.** The instance's shared runners
  allow only `always`, and a job-level `pull_policy: if-not-present` fails the
  job before it starts with `invalid pull policy … not one of the
  allowed_pull_policies ([always])`. The image is therefore pulled once per
  pipeline even though it only changes with `ci/Dockerfile`.
- CI compiles in-process
  (`-Pkotlin.compiler.execution.strategy=in-process` in `.gitlab-ci.yml`): a
  pipeline is a single build, so a Kotlin daemon's start-up is never amortized,
  while locally the daemon is reused and its separate JVM keeps metaspace
  pressure off the Gradle daemon.

## Traps

- **`cache: archive` is not a GitLab CI keyword.** Adding `archive: tar` under
  `cache` fails config validation with `cache config contains unknown keys:
  archive`, which GitLab shows on the pipeline page before any job starts. The
  only cache keywords are `key`, `paths`, `untracked`, `when`, `policy`,
  `unprotect` and `fallback_keys`; the archive is a zip and already keeps
  symlinks. Verified on 2026-11-13 against the GitLab CI reference (`ci/yaml`).
- **`cache:key:files` takes at most two files.** A third entry fails the pipeline
  before any job starts with `jobs:test:cache:key:files config has too many items
  (maximum is 2)` - seen on 2026-11-14 with the version catalog, `ci/Dockerfile`
  and `.gitlab-ci.yml`. Key on the two files that must invalidate the archive and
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
     the configuration cache key. That was the reason the configuration cache
     never worked in CI between 2026-11-13 (when it was first persisted) and
     2026-11-15, although the entry was archived every time.
  2. The restored archive came from a pipeline whose `cache.paths` did not include
     `.gradle/configuration-cache` at all — seen on 2026-11-13 at `ece7aa74` after
     the entry had been written an hour earlier. Keeping `.gitlab-ci.yml` in
     `key.files` separates those layouts.
  A genuine fingerprint change says `configuration cache cannot be reused because
  …` and names the file, environment variable or user home; read that reason
  instead of guessing. Never "fix" this by deleting the entry locally.
- **`an input to unknown location has changed` is a file collection resolved while
  configuring, and a Spotless `target("src/**/*.kt")` glob is the one in this
  build.** Measured 2026-11-16 on 9.8.1 with
  `check jsBrowserDistribution --configuration-cache --dry-run`: with
  `target("src/**/*.kt", "buildSrc/**/*.kt")` an edit of a `.kt` file, a new `.kt`
  file under `src/` — even `src/commonMain/resources/Foo.kt`, outside every source
  set — or a new `.kt` under `buildSrc/` discarded the entry, while a new `.txt`
  file, `LICENSE`, `knowledge/**`, `config/detekt/detekt.yml` and
  `buildSrc/templates/**` (non-Kotlin) did not. The reason is a
  `ConfigurationCacheFingerprint$WorkInputs` fingerprint written by
  `fileCollectionObserved` (`ConfigurationCacheFingerprintChecker` in
  `gradle-configuration-cache-9.8.1.jar`, template `an input to %s has changed`;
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
  line-ending policy, not the git providers in `build.gradle.kts`.** Measured
  2026-11-17 on 9.8.1. `SpotlessExtension.lineEndings` defaults to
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
  '…/dependencies-accessors/<hash>/classes' has been removed` — seen on
  2026-11-15 at `51374e37` once `08210b61` had cached the keystore. Add the named
  directory to `cache.paths` instead of deleting the entry.
- **`detektMainJvm`/`detektTestJvm` report "compiler errors found during analysis"
  although the code compiles.** Verified on 2026-10-24 at `395323f`, both with and
  without working-tree changes: both tasks print `There were 3 compiler errors
  found during analysis. This affects accuracy of reporting.` while `check` (and
  `compileKotlinJvm`) succeed, and no error names a file. detekt analyzes
  `commonMain` and `jvmMain` as one fragment, which is a known detekt limitation
  (issue #9602). Treat it as analysis-only noise unless the count changes or a
  finding looks wrong; prove a real compile failure with `./gradlew jvmTest`, not
  with this line.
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
  so `devServer` captures the paths it needs as locals. Verified on Gradle 9.8.1.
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
  `TestFilter` exposes only the configured patterns. Verified on Gradle 9.8.1: the filter
  is read in `DefaultTestExecuter.execute`, after the `doFirst` actions.
