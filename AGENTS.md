# AGENTS.md

Factorio-Optimizer is a Kotlin Multiplatform (Gradle 9.9.3, Kotlin 2.4.21) app
optimizing Factorio factory layouts. Compiles to a React web app (JS) and a CLI
(JVM).

> Agent-loop discipline: attempt network requests without asking; only after a
> fetch exhausts the retry budget (see "Sandbox environment") stop and ask the
> user with proof — do not loop or route around it.

## Commands

| Command | Purpose |
| --- | --- |
| `./gradlew jvmTest` | kotlin-test suites (commonTest + jvmTest); filter with `--tests "*RecipeParserTest*"` |
| `./gradlew jvmTest -Pprofile` | `jvmTest` with a JDK Flight Recorder CPU profile attached; one merged recording in `build/profiles/jvmTest/`, opened in IntelliJ's JFR viewer, JMC or `jfr view hot-methods` |
| `./gradlew jvmTest -Pbenchmark` | Benchmark only: adds the minutes-long whole-material blueprint sweep to `jvmTest`; never run it to verify a change |
| `./gradlew check` | Formatting check + detekt + `jvmTest` + `jsBrowserTest` (headless Chrome); CI runs the same command plus `jsBrowserDistribution` |
| `./gradlew detekt` | Detekt static analysis (light, whole `src` tree); `check` runs the type-resolved `detektMainJvm`/`detektTestJvm` and the light JS-source-set tasks instead, and fails on any finding |
| `./gradlew spotlessApply` | Fix formatting (Spotless/ktfmt `kotlinlangStyle`) for `src/**` and the build scripts; run it as `./gradlew spotlessApply check` |
| `./gradlew run` | Run the CLI (`CliOptimizerKt`); takes a material plus settings (`--planet`, `--factory`, `--belt`, `--inserter`, `--full-belt`, `--intermediates`, …) or a pasted web-UI URL, and outputs via `--settings`/`--listing`/`--layout`/`--json`/`--blueprint`; `./gradlew buildFatJar` makes a runnable fat jar |
| `./gradlew devServer` / `stopDevServer` | Build the web UI, serve it on http://localhost:8080 with the JDK's `jwebserver` and open it in the browser; detached from Gradle so it holds no build lock |

## Knowledge (`knowledge/`)

- Start by reading `knowledge/index.md`, then only the files it points to for
  this work. Verify their claims against the current code, tests and Git state —
  notes go stale.
- Promote reusable, stable, verified findings into the `knowledge/` file that
  owns the area: `code.md` (map and package edges), `layout.md` or
  `lanes-fluids.md` (blueprint geometry), `planning.md`, `build.md`,
  `testing.md`, or `conventions.md` (how the work is done). A trap goes into
  that file's `## Traps` section; only a constraint no single owner file can
  carry goes into `decisions.md`. Put the reason for a value, order or shape in
  the KDoc it governs — the symbol, or the package KDoc when it spans a package.
- Before `/compact`, a handoff or a pause, run `/handoff` (or state the same
  points yourself). The compaction plugin uses the newest assistant reply's
  `## Handoff state` block as the summary, so that reply must be the last thing
  before `/compact` and must carry the verified state, decisions and next
  action. Without the block the plugin only steers the summarizer; the agent
  never compacts on its own.
- Writing or changing tests? Read `knowledge/testing.md` first.

## Testing

- Run Gradle only when the branch changes something the build consumes:
    - **application code / resources / build scripts** (`src/**`,
      `build.gradle.kts`, `buildSrc/**`, `gradle/**`, `settings.gradle.kts`) →
      iterate with `./gradlew jvmTest`, finish with
      `./gradlew spotlessApply check` (one invocation, one Gradle process);
    - **docs / knowledge only** (`*.md`, `knowledge/`, `AGENTS.md`) →
      **no Gradle** at all; Markdown is not a build input;
    - **agent tooling only** (`.opencode/**`) → **no Gradle**; syntax-check
      plugins with `node --check`.
  A branch that mixes both follows the code rule.
- **The benchmark sweep is never a verification step.** `-Pbenchmark` adds
  `BlueprintBenchmarkTest`, a minutes-long whole-material sweep over every
  surface; it benchmarks the pipeline and does not check a change. Verify with
  plain `./gradlew jvmTest` and finish with `./gradlew spotlessApply check` —
  both already exclude it. Pass `-Pbenchmark` only when the user asks for a
  benchmark run.
- Every behavior change or new logic gets tests **without being asked**; a
  missing test means the change is incomplete.
- The full rules — the `de.bjrke.test` assertion helpers, collection/emptiness
  checks, table-driven cases, source-set choice and the `jsTest` component-test
  harness — live in `knowledge/testing.md`. Read it before writing or changing
  tests.

## Sandbox environment (`sbx run opencode`)

- Outbound traffic goes through the Docker Sandboxes proxy on
  `gateway.docker.internal:3128`, a per-host policy. An unmatched host is
  **not** hard-blocked: it answers `HTTP/1.1 403 Forbidden`, `text/plain`, body
  `Approval required for <host>:<port>.`, hint `sbx policy approval ls`.
- Do **not** ask before fetching, and do not assume a host is blocked. Verify
  first and read the **body** — a real origin `403` lacks the
  `Approval required for …` text:
  `curl -sS -m 8 -D - -o /tmp/opencode/body -w '\n%{http_code}\n' <url>`.
- On that approval body — or once a fetch exhausts the retry budget — **stop and
  ask the user whether to approve or block the host**; no mirrors/proxies/
  alternate URLs. The ask must include the exact host/URL, the observed status,
  and the raw body verbatim (proof).
- An approved host passes silently, so allowed hosts are not tracked. A blocked
  host returns the *same* `Approval required for <host>:<port>.` body as a
  merely-pending one, so the Blocked list below is the only authoritative
  signal: a listed host must never be retried or re-asked.
    - Blocked (do not retry, do not ask): `bing.com`, `www.bing.com`.
    - Approved for **reading documentation only**: `opencode.ai`. Hard rule:
      never download binaries or scripts from that domain — only read its docs
      pages.
- Retry budget: at most **2 distinct URLs/approaches per failing resource**,
  then ask one direct question naming the URL(s) and wait; do not route around
  it.
- Not available in the sandbox (don't search — ask the user): the local Factorio
  install needed by `dumpPrototypes` / `updateImages`. Prefer built-in knowledge
  and this repo's own files; no speculative `webfetch`.

## Host Gradle locks

- The user may leave Gradle running on the host: `./gradlew clean` fails, or
  `build/` is locked. Do not retry — **stop the loop** and ask the user to stop
  the host Gradle build/daemon.
- Never start `jsBrowserDevelopmentRun` or any `--continuous` build: it stays
  alive and holds the project lock for its whole lifetime, so it blocks every
  other build. For a UI check, build and serve with `./gradlew devServer`, then
  `./gradlew stopDevServer` (details in `knowledge/build.md`).

## Asking the user for help

- Whenever presenting **options or choices**, use the `question` tool — never a
  prose list the user would have to retype. This applies to every decision, not
  just ones that seem worth the tool.
- A **question** (blocked/failing URL, missing resource, undecidable choice) is
  asked directly and the work stopped — never turned into a script. For a
  blocked/failing URL, name the host, paste the `curl` proof (status + raw
  body), and ask whether to approve or block it.
- **Never reject, postpone or call a layout/behavior problem out of scope
  without a reproducing URL and the observed failure.** Put the URL and the
  failing coordinates or message first, and say when it needs the local branch
  because the public site reflects `main`; the user checks the URL before
  accepting the conclusion. Always print the URL complete — protocol, host and
  port, then the hash route (`http://localhost:8080/#/...`), never a bare
  `#/...`.
- A **host command** (must run outside the sandbox): never paste it into chat;
  write a short, reviewable, Ubuntu-compatible script `tmp/<topic>.sh` that
  saves results beside itself. `tmp/` is intentionally not gitignored: keep
  scripts uncommitted and delete them when done.

## Prerequisites

- JDK 25 is required; a local install must exist or the build fails with a
  cryptic error (just the installed version string). Details and the CI image
  are in `knowledge/build.md`.

## Code layout

- `commonMain` holds shared logic; `jsMain` the React UI; `jvmMain` the CLI;
  `commonTest`/`jsTest`/`jvmTest` the tests. `commonMain` must stay
  platform-neutral. Full map: `knowledge/code.md`.
- Prefer read-only collection construction: `map`/`flatMap` plus
  `toList`/`toSet`/`toMap` for transformations, and
  `buildMap`/`buildSet`/`buildList` for incremental construction. Avoid
  `mutableMapOf`/`mutableSetOf`/`mutableListOf`/`HashMap` unless the collection
  is mutated after construction. Start with `asSequence()` when the intermediate
  collection would be expensive.

## Git workflow

- Before making changes, ensure you are on a feature branch: if on `main` (or
  not already a feature branch), branch off from `main` first.
- Branch names contain the author, e.g. `<author>/<topic>`.
- **Never push, and never set or change a branch's upstream.** Pushing is the
  user's responsibility; an agent that pushes can bind a feature branch to
  `origin/main`.
- **Never remove or overwrite the user's changes.** The working-tree, staged,
  committed and documentation changes the user made in this session are the
  user's work: preserve them. If a needed change would edit or remove one — say
  a superseded note that has to be adjusted — ask for allowance by tool instead
  of guessing. Everything may be superseded later, so this protects the user's
  last edit, not a permanent claim on the file.
- Commit after the work is done (no explicit request needed).
- Every commit message — written by hand or generated by `/squash` — follows the
  same rules: a headline of at most 50 characters, imperative, American English,
  no trailing period, no `!<MR>` suffix; one blank line, then a short body that
  explains why. **No body line may exceed 72 characters:** wrap at a word
  boundary at or before column 72, never by shortening the text. Keep it to the
  essentials: no novel-length recap, no file-by-file or symbol-by-symbol
  walkthrough, no repetition of `knowledge/` or documentation, and no claims
  about tests or checks the diff does not show. The diff carries the what; the
  KDoc carries the why.
- **Never shorten, paraphrase or retype a body to fit the line limit.** Wrap the
  text that belongs there; when correcting a message, preserve its wording
  exactly and change only the line breaks.
- **Write and review the message before committing.** For a direct commit, use
  only `git commit -F-` with a quoted heredoc (`<<'EOF'`). Put the headline, one
  blank line, and body lines wrapped at word boundaries directly in the heredoc;
  review those exact lines against the limits above before running the command.
- **Never amend, rebase or otherwise rewrite an existing commit.** History
  changes are the user's decision and happen only when they ask, normally via
  `/squash`. If a commit message is wrong, report it; do not fix it by rewriting
  history.
- **Squash only via `/squash`** (`.opencode/plugins/squash.js`, a plugin command
  that runs with no agent turn); never do the git steps by hand. If asked to
  squash, tell the user to run `/squash`.

## Generated data — do not hand-edit

- Do not hand-edit `src/commonMain/resources/prototypes/*.json` or
  `src/jsMain/resources/icons/*.png`. Regenerate them with
  `./gradlew dumpPrototypes` / `./gradlew updateImages`; details and caveats are
  in `knowledge/build.md`.
