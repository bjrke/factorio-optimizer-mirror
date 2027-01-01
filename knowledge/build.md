# Build and environment

The Gradle build, the web UI dev loop, generated game data, profiling and the JDK. Load this file
when a build/test task misbehaves, when running the web UI locally, when regenerating prototypes or
icons, or when profiling. Build-script and buildSrc KDoc/comments own the mechanisms and
troubleshooting rationale; this file is the entry map.

## Web UI dev loop

`./gradlew devServer` builds `build/dist/js/developmentExecutable` (one directory with `index.html`,
webpack bundle, `icons/`, `sprites/`, `prototypes/`) through
`jsBrowserDevelopmentExecutableDistribution` and serves it on http://localhost:8080 with the JDK's
own `jwebserver` (JDK 25 prerequisite, no extra tooling). The server starts detached so Gradle ends
and holds no lock; `-Pport=` moves it off 8080 and `./gradlew stopDevServer` stops every recorded
instance. Pid/log files live in `.gradle/dev-server/` per port; `stopDevServer` signals a process
only when pid, start time and command match, so a stale reused pid is never killed.

`devServer.kt` KDoc owns the details: every run opens the site (also when the port already
answers), waits for a new server's first answer before opening, and logs the URL when `xdg-open` is
absent. There is no live reload: rerun `devServer` or the distribution task and refresh. The static
server only reads the site one request at a time, so `build/` stays disposable: `./gradlew clean`
may delete it while the server runs (it answers 404 until the next distribution writes the site).

Do not start `jsBrowserDevelopmentRun` or any other `--continuous` build (`AGENTS.md`): it holds the
project lock for its whole lifetime. A running host Gradle build can lock `build/` or make
`./gradlew clean` fail; stop the loop and ask the user rather than retrying.

## Generated data — do not hand-edit

`./gradlew updateGameData` refreshes all generated game data in one invocation: both prototype
dumps, icons and preview sprites; the sprites run after the dumps they read.

- `src/commonMain/resources/prototypes/{base,space-age}.json` — sanitized `data.raw` dumps.
  `./gradlew dumpPrototypes` runs `factorio --dump-data` for base and base + Space Age (needs a
  Factorio Steam install), runs `sanitizePrototypes` (only the parser's categories/fields; see
  `sanitizePrototypeDump.kt`), and keeps the raw dumps in `build/prototype-dump/` so
  `./gradlew sanitizePrototypes` can regenerate resources without Factorio. `RecipeLoader` caches
  parsed results; UI/CLI use the base dump or the Space Age dump when Space Age is active.
- `src/commonMain/resources/prototypes/version.json` — the Factorio version the dumps came from,
  written from the dump logs by `sanitizePrototypes` (`gameVersion.kt`); never hand-edit. The
  blueprint envelope, footer and CLI settings read it.
- `src/jsMain/resources/icons/*.png` — 64x64 icons cropped from the 120x64 source sheets of a Linux
  Factorio Steam install. `./gradlew updateImages` copies and optimizes only icons whose top-left
  64x64 region changed beyond the threshold; needs `imagemagick optipng pngquant`. `updateImages.kt`
  KDoc owns the rules.
- `src/jsMain/resources/sprites/` — baked blueprint-preview art: one PNG per entity/variant plus
  `catalog.json` (`blueprint/preview`). `./gradlew updateSprites` composites it from the raw dumps
  and the same install's `data/` art (run `dumpPrototypes` first if the dumps are missing), then
  palettizes with `pngquant`/`optipng`; needs both. Warnings skip an unreadable entity/variant and
  the preview falls back to its icon; `SpriteCatalogCoverageTest` fails when the committed catalog
  misses an entity the layout emits. Never hand-edit PNGs or `catalog.json`; `spriteBake.kt`/
  `spriteResolver.kt` KDoc own the bake contract.

## Profiling

`./gradlew jvmTest -Pprofile` attaches JDK Flight Recorder
(`-XX:StartFlightRecording=…,settings=profile,dumponexit=true`,
`-XX:FlightRecorderOptions=stackdepth=1024`), forces `maxParallelForks = 1` so every test case lands
in one merged recording, deletes `build/profiles/jvmTest/` first and writes
`build/profiles/jvmTest/jvmTest-<pid>.jfr`; it never counts as up to date. `build.gradle.kts` owns
the recording/stack-depth details.

The report is CPU only: self time per method from `jdk.ExecutionSample`. The recording also carries
`jdk.ThreadPark` with stacks, so blocking time can be inspected without a re-run;
`jdk.ThreadSleep` and monitor contention are **not** recorded (the skill lists the event types).
There is no report generator or text artifact; open the `.jfr` in IntelliJ's JFR viewer
(`File | Open`), JDK Mission Control, or use JDK CLI:

```
jfr view --width 160 hot-methods build/profiles/jvmTest/jvmTest-<pid>.jfr
jfr summary build/profiles/jvmTest/jvmTest-<pid>.jfr
```

The recording starts at JVM launch and includes Gradle's test framework and class-loading work;
filter to `de.bjrke` in the viewer. For the agent workflow (filtering, allocation/exception views,
and `jfr print` stack depth), see `.opencode/skills/jfr-profiles/SKILL.md`.

`./gradlew jvmTest -Pbenchmark -Pprofile` profiles the opt-in `BlueprintBenchmarkTest` sweep. It
costs minutes and is a stress run, not a verification step; re-profile before and after a change.
Classify samples by the first frame in a stage package (`blueprint/planning/band`,
`blueprint/placing/route` + `blueprint/placing/routing`, `blueprint/placing/compaction`,
`blueprint/layout/validation`) for the split; `jfr print` defaults to five frames, so pass
`--stack-depth 40`.

## Prerequisites and CI

JDK 25 is required. `gradle.properties` sets `org.gradle.java.installations.auto-download=false`, so
a local JDK 25 must exist or the build fails with a cryptic error. CI image:
`registry.gitlab.com/bjrke/factorio-optimizer:latest`, built from `ci/Dockerfile` on
`gradle:9.9.4-jdk25` plus Google Chrome for `jsBrowserTest`.

`.gitlab-ci.yml` runs `gradle --no-daemon -PCI … check jsBrowserDistribution` on every pipeline
with `.gradle` as `GRADLE_USER_HOME`; its header comment is the authoritative description of the
cache layout, keys and configuration-cache keystore. `build.gradle.kts` owns the `-PCI` cache
opt-out, `BuildInfo` date/inputs, esbuild minification and in-process compile notes. A genuine
`cannot be reused because …` configuration-cache failure names the file; read that reason instead
of deleting the entry locally.

## Troubleshooting

| Symptom | Cure |
| --- | --- |
| `no cached configuration`, missing `cc-keystore`, `.gradle/caches/<version>/…`, Spotless `.git/HEAD` or glob fingerprint failures | Read the owning comment in `.gitlab-ci.yml` or `build.gradle.kts` (`spotless`, `target`); `cache: archive` is not a GitLab keyword and `cache:key:files` takes at most two files. |
| Cold or stale Gradle daemon reports `buildlogic.*` imports unresolved although `buildSrc.jar` has the classes | Stale script classpath: retry, rerun the task with `--rerun-tasks`, or clear `.gradle/<version>` plus `buildSrc/build`; do not edit `build.gradle.kts` over it. |
| `Could not close incremental caches` or `Failed to clean up output files` after deleting `buildSrc/build/kotlin` | A Kotlin compile daemon outlived the Gradle daemon: `./gradlew --stop`, `pkill -f '[K]otlinCompileDaemon'`, `rm -rf buildSrc/build`, then rerun. Never delete `buildSrc/build/kotlin` while that daemon is alive. |
| `Failed to clean up output files` or `Cannot access output property 'destinationDirectory'` on a virtiofs checkout, entries listed by `ls` as `d?????????` that `stat` rejects | Rename the shallowest ancestor that accepts a rename (`de` → `de_`, `META-INF` → `META-INF_`) to detach the phantom parent, then remove the tree. |
| Detekt `compiler errors found during analysis` for `expect`/`actual`, or `FileNotFoundException` after a package move | Analysis noise or stale index: see the comment above the `detekt` block in `build.gradle.kts`; stop the daemon and rerun rather than editing code. |

## Related tooling

- `buildSrc/` — Gradle build logic (`dumpPrototypes`, `sanitizePrototypes`, `updateImages` in the
  `factorio` group; `devServer`/`stopDevServer` in `application`; task actions call helpers).
- `.opencode/skills/` — Factorio blueprint, optimizer and JFR profiling skills.
