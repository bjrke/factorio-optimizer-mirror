# AGENTS.md

> **For AI agents only.** Human developer documentation lives in `README.md`.

Factorio-Optimizer is a Kotlin Multiplatform (Gradle 9.9.4, Kotlin 2.5.0) app
optimizing Factorio factory layouts. Compiles to a React web app (JS) and a CLI
(JVM).

> Agent-loop discipline: attempt network requests without asking; only after a
> fetch exhausts the retry budget (see "Sandbox environment") stop and ask the
> user with proof — do not loop or route around it.

## Commands

| Command | Purpose |
| --- | --- |
| `./gradlew jvmTest` | kotlin-test suites; filter with `--tests "*RecipeParserTest*"` |
| `./gradlew jvmTest -Pprofile` | `jvmTest` with JFR CPU profile; see `knowledge/build.md` §Profiling |
| `./gradlew jvmTest -Pbenchmark` | Adds the benchmark sweep to `jvmTest`; never run it to verify a change |
| `./gradlew check` | Formatting + detekt + `jvmTest` + `jsBrowserTest`; CI runs this plus `jsBrowserDistribution` |
| `./gradlew detekt` | Detekt static analysis (light, whole `src` tree) |
| `./gradlew spotlessApply` | Fix formatting; run as `./gradlew spotlessApply check` |
| `./gradlew run` | Run the CLI; options are listed in `CliArgsParser.kt` |
| `./gradlew devServer` / `stopDevServer` | Serve web UI on :8080; see `knowledge/build.md` |

## Knowledge (`knowledge/`)

- Start by reading `knowledge/index.md`, then only the files it points to for
  this work. Verify claims against current code, tests and Git state — notes go stale.
- Promote reusable, stable, verified findings into the `knowledge/` file that owns
  the area; the lookup files stay and shrink in place. A local decision, invariant or
  symbol-specific trap belongs in the KDoc of the symbol or file it governs; only a
  constraint no single owner file can carry goes into `decisions.md`. Put the reason
  for a value, order or shape in the KDoc it governs.
- Before `/compact` or a pause, run `/handoff` (or state the same points). See
  `knowledge/index.md` §Compaction for details.
- Writing or changing tests? Read `knowledge/testing.md` first.

## Testing

- Run Gradle only when the branch changes something the build consumes:
  - **code / resources / build scripts** (`src/**`, `build.gradle.kts`, `buildSrc/**`,
    `gradle/**`, `settings.gradle.kts`) → iterate with `./gradlew jvmTest`, finish
    with `./gradlew spotlessApply check`;
  - **docs / knowledge only** (`*.md`, `knowledge/`, `AGENTS.md`) → **no Gradle**;
  - **agent tooling only** (`.opencode/**`) → **no Gradle**; syntax-check plugins
    with `node --check`.
- **The benchmark sweep is never a verification step.** Verify with plain
  `./gradlew jvmTest` and `./gradlew spotlessApply check`.
- Every behavior change gets tests **without being asked**. Work test-first
  (TDD): write the failing test before the production code, watch it fail for
  the expected reason, implement the smallest fix, then refactor under green.
  Full workflow: `knowledge/testing.md` §Test-first workflow. A change with no
  behavior difference (docs, knowledge, agent tooling) skips the test loop; the
  Gradle-run rule below still applies.

## Sandbox environment (`sbx run opencode`)

- Outbound traffic goes through the Docker Sandboxes proxy on
  `gateway.docker.internal:3128`, a per-host policy. An unmatched host answers
  `HTTP/1.1 403 Forbidden` with body `Approval required for <host>:<port>.`
- Do **not** ask before fetching. Verify first and read the **body** — a real
  origin `403` lacks the `Approval required for …` text:
  `curl -sS -m 8 -D - -o /tmp/opencode/body -w '\n%{http_code}\n' <url>`.
- On that approval body — or once a fetch exhausts the retry budget — **stop and
  ask the user** whether to approve or block the host; no mirrors/proxies.
  Include the exact host/URL, observed status, and raw body verbatim.
- Blocked (do not retry, do not ask): `bing.com`, `www.bing.com`.
- Approved for **reading documentation only**: `opencode.ai`. Never download
  binaries or scripts from that domain.
- Retry budget: at most **2 distinct URLs/approaches** per failing resource,
  then ask one direct question and wait.
- Not available in the sandbox (ask the user): the local Factorio install needed
  by `dumpPrototypes` / `updateImages`.

## Host Gradle locks

- The user may leave Gradle running on the host: `./gradlew clean` fails, or
  `build/` is locked. Do not retry — **stop the loop** and ask the user to stop
  the host Gradle build/daemon.
- Never start `jsBrowserDevelopmentRun` or any `--continuous` build: it holds the
  project lock for its whole lifetime. For a UI check, use `./gradlew devServer`,
  then `./gradlew stopDevServer` (details in `knowledge/build.md`).

## Asking the user for help

- Whenever presenting **options or choices**, use the `question` tool — never a
  prose list the user would have to retype.
- A **question** (blocked/failing URL, missing resource, undecidable choice) is
  asked directly and the work stopped.
- **Never reject, postpone or call a layout/behavior problem out of scope
  without a reproducing URL and the observed failure.** Put the URL and observed failure first, and
  say when reproduction needs a local branch because the public site reflects `main`. Always print
  the URL complete — protocol, host and port, then the hash route
  (`http://localhost:8080/#/...`), never a bare `#/...`.
- A **host command** (must run outside the sandbox): write a short, reviewable
  script `tmp/<topic>.sh` that saves results beside itself. Keep scripts
  uncommitted and delete them when done.

## Prerequisites

- JDK 25 is required; a local JDK 25 installation must exist or the build fails with a cryptic
  error. Details: `knowledge/build.md`.

## Code layout

- `commonMain` holds shared logic; `jsMain` the React UI; `jvmMain` the CLI;
  `commonTest`/`jsTest`/`jvmTest` the tests. `commonMain` must stay
  platform-neutral. Full map: `knowledge/code.md`.
- Code shape and collection construction preferences: `knowledge/conventions.md`.

## Code comments

- Default is no comment: names, types and tests carry intent. A comment states
  why or warns — a reason, order, unit, game rule or external constraint — and
  never restates the code. KDoc is a one-line contract only where the signature
  doesn't say it.
- Treat comment cleanup as a naming and type refactor pass, not a deletion-only
  task: before deleting a narration comment, rename or extract, narrow or
  introduce the missing type, or pin the behavior with a test. Remove the
  comment only once the code carries the intent, and report the naming/type
  improvements alongside the removed comments. When asked to find places to
  improve comments, include obvious renames and type improvements, not only
  deletions. When editing a file, remove narration comments you pass; keep
  genuine why-comments. Details: `knowledge/conventions.md` §Comments.

## Git workflow

- Always branch off from `main` before making changes, and use a feature-branch name containing the
  author, e.g. `<author>/<topic>`.
- **MR budget.** One branch is one concern and one MR. Count net additions +
  deletions against the merge-base of `main`
  (`git diff --numstat $(git merge-base main HEAD) HEAD`), excluding generated
  prototypes/icons, lockfiles and Markdown. Target ≤300 changed lines and ≤10
  files; hard cap 600 lines or 20 files. Past the target, finish only the
  current concern and leave drive-by findings in `todo.md`. At the hard cap,
  commit, report what remains, and stop.
- **MR overflow.** If a task cannot fit the hard cap as one concern, split it
  into ordered slices and implement only the first. Prerequisite refactors with
  no behavior change come before behavior slices; each slice compiles, passes
  `./gradlew spotlessApply check`, and carries its own tests and knowledge
  update. If overflow appears mid-way, finish the current unit green within the
  cap or revert it to the last green commit. Record the remaining slices as
  self-contained entries in `todo.md` and report them in the handoff. One slice
  per branch off `main`; wait for the first MR to merge before starting the
  next slice — never stack branches. Ask before starting if a genuinely atomic
  change must exceed the cap.
- **Never push, and never set or change a branch's upstream.**
- **Never remove or overwrite the user's changes.** Preserve working-tree, staged,
  committed and documentation changes. If a needed change would edit or remove
  one, ask for allowance by tool.
- Commit after the work is done (no explicit request needed).
- Commit message rules: headline ≤50 chars, imperative, no trailing period; one
  blank line, then a short body wrapped at ≤72 chars per line. Use
  `git commit -F-` with a quoted heredoc. **Never amend, rebase or rewrite
  existing commits.** Squash only via `/squash` (see `knowledge/conventions.md`
  §Git for `/squash` mechanics).

## Generated data — do not hand-edit

- Do not hand-edit `src/commonMain/resources/prototypes/*.json` or
  `src/jsMain/resources/icons/*.png`. Regenerate with `./gradlew dumpPrototypes`
  / `./gradlew updateImages`; details: `knowledge/build.md`.
