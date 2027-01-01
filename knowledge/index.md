# Agent knowledge index

Load this file first when starting or resuming work. Then load **only** the files
this work needs, and verify their claims against the current code, tests and Git
state — notes go stale.

| Load | When |
| --- | --- |
| `knowledge/code.md` | you need the module map, the package dependency table, or are moving a file |
| `knowledge/layout.md` | you change the blueprint pipeline, a route, compaction, poles, belt ends or the blueprint output |
| `knowledge/lanes-fluids.md` | you change belt lanes, mixed rows, import trimming, fluid ports or fluid lanes |
| `knowledge/planning.md` | you change the optimizer, selection, imports, direct feed or the band search |
| `knowledge/build.md` | a build or test task misbehaves, you run the web UI locally, or you regenerate game data or profile |
| `knowledge/testing.md` | before writing or changing tests: suites, fixtures, source sets, jsTest |
| `knowledge/conventions.md` | you write or restructure code, or need the Git and knowledge-promotion rules |

`AGENTS.md` at the repository root holds the rules that must apply to **every**
prompt (commands, sandbox policy, Git workflow, knowledge rules). Everything an
agent does not need on every turn lives here instead.

## Where a fact lives

Every fact has one home; other files cross-reference it instead of restating it. A local decision,
invariant or symbol-specific constraint lives in the KDoc of the symbol or file it governs. The
files below stay as lookup aids for behavior, workflows and the area map: move local text into
code and shorten the section rather than dropping the file. A constraint that spans symbols lives
in the KDoc of the entry point that enforces it; knowledge files never keep a `## Traps` section.
A superseded decision is rewritten or deleted where it lives, never kept as history.

- `code.md` — where the code lives and which package may import which.
- `layout.md` — the pipeline, the grid, routing, compaction and the output.
- `lanes-fluids.md` — how a row's belts and fluid lanes are shaped.
- `planning.md` — how the optimizer chooses recipes and builds bands.
- `build.md` — the Gradle build, the web UI dev loop, generated data, profiling
  and the JDK.
- `testing.md` — how tests are placed, built and asserted.
- `conventions.md` — how the work is done: code shape, Detekt rules, naming,
  refactors, Git.

Promote a finding to the file that owns it, then delete the duplicate. A decision
keeps the constraint and its rationale; the mechanism is the code. Build-environment symptoms
and their cures go in the troubleshooting section of `build.md`, not in a trap list.

## Compaction

OpenCode compacts the session automatically when the context fills
(`opencode.json`: `compaction.auto`). `.opencode/plugins/compaction.js` only steers
the summarizer to keep verified state, decisions and the next action, and to drop
transcripts. Run `/handoff` deliberately before a pause to promote reusable
findings into `knowledge/` and state the same points. A manual handoff must use
the exact heading `## Handoff state` in the newest assistant reply; run `/compact`
immediately after it, or the plugin falls back to the normal summarizer. There is
no agent-initiated compaction, no handoff file, no `knowledge/tasks/`, no task IDs
and no checkpoints:
`knowledge/` holds the durable record and the commit message holds the change
history.
