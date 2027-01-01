# Conventions

How work is done here: code shape, quality gates, naming, refactors and Git. Load this when you
write or restructure code; test workflows are in `testing.md`, area facts in the other knowledge
files, and the package map in `code.md`.

## Code shape and quality gates

- `./gradlew check` runs Detekt, Spotless, `jvmTest` and `jsBrowserTest`. Task wiring and the rules
  in `config/detekt/detekt.yml` document their own rationale; there are **no committed Detekt
  baselines**, so every finding fails `check`. Fix a finding by extracting a named responsibility;
  only suppress a proven false positive, with a written reason. A constructor parameter read only
  by a property initializer stays a plain parameter (`private val` would make it an unread field,
  which `UnusedPrivateProperty` fails on).
- `TooManyFunctions` allows 11 functions per file/class; split helpers by responsibility into
  separate files or classes instead of collecting a dozen writers in one.
- Keep files small by responsibility. `LargeClass` caps a class at 500; there is no per-file line
  budget. Package boundaries are the other half: a package is a domain with a stated surface.
  Cross-package references use explicit imports of the names used; edges are in `code.md` and are
  enforced by the compiler (`internal`) and review, not a test. A new package or edge means adding
  or changing a row deliberately — never widen one to silence a failure. A package that outgrows
  10 files is cut along responsibilities (15 is the ceiling); review keeps that budget.
- Model a compass side as `Direction`; add a dedicated enum only when it narrows the domain
  (`LineSide` keeps a lane to two sides and makes its `when` exhaustive) or carries semantics
  `Direction` cannot express (`PortFlow`, `BeltEnd`). A 1:1 rename adds a translation at every
  caller.
- Split by responsibility, not by line count. `LayoutPlacer` owns the tile surface and its private
  grid kernel, `LayoutRouter` the A*, `UndergroundStretcher` the run growth, and `rowLayout` the
  ordered pipeline. Stages take the placer or plain data instead of sharing a second copy of state;
  stage order and shared-state rules are in `RowLayout`/`ImportExtension` KDoc.
- Prefer read-only collection construction: `map`/`flatMap` plus `toList`/`toSet`/`toMap` for
  transformations, and `buildMap`/`buildSet`/`buildList` for incremental construction. Avoid
  `mutableMapOf`/`mutableSetOf`/`mutableListOf`/`HashMap` unless the collection is mutated after
  construction. Start with `asSequence()` when the intermediate collection would be expensive.
- A top-level `internal` declaration can collide with a file-private one of the same name in the
  same package (see `EPSILON` KDoc); rename or share instead of redeclaring.

## Spelling and naming

- Code, KDoc and commit messages use **American English**: `neighbor`, `color`, `center`,
  `behavior`, `serialize`. Keep serialized game field names as the game spells them: the blueprint
  JSON key stays `neighbours`, while Kotlin stays American (`PoleEntity.neighbors`,
  `neighborsJson()`). British spellings in untouched code (`labelled`) are not churned; new
  identifiers and prose are American.
- A `GameContext` parameter is always named `gameCtx`, never `context`; the type still reads
  `GameContext`.

## Behavior-preserving refactors

- Before splitting a layout stage, pin its output with `BlueprintLayoutSnapshotTest`; its KDoc owns
  the hash contract and the clean-worktree comparison that proves a split neutral. Run the same
  suite at the pre-change commit in a separate worktree and compare signatures; remove the worktree
  when done.
- Keep the ordered pipeline explicit: no stage interface, no DI container. A stage owns its state
  and exposes it to later stages; shared mutable state stays in the one holder documented by
  `ImportExtension`, not in a copied value or a `var` on `LayoutResult`.
- After `git mv` and changing a package, let the compiler list the missing imports and fix only
  those, one symbol at a time; never rebuild an import block from a name-based scan. Move
  `expect`/`actual` pairs together and create their source-set directories too. The compiler is
  the arbiter: run `./gradlew compileKotlinJvm compileTestKotlinJvm` after every move.

## Git

- Commit message rules are in `AGENTS.md` §Git workflow.
- `/squash` is a plugin command (`.opencode/plugins/squash.js`), not a prompt. It resets to
  `origin/main`, stages the branch's net changes, writes the commit message from the staged diff
  via a child session, and posts the result. Every git call runs in the session's directory. The
  result is one commit containing only the branch's changes. It prints the former HEAD and base
  before the reset, and a failed restore exits nonzero with the `git reset --hard` recovery hash on
  screen. If asked to squash, tell the user to run `/squash`.
- `spotlessApply` after staging leaves the reformat unstaged. Run it before `git add`; if the
  reformat was staged already, report it and let the user amend.

## Comments

- Default is no comment: names, types and tests carry intent. Comment cleanup is a naming and type
  refactor pass, not deletion-only. For every narration comment removed, apply the ladder:
  1. rename an ambiguous method, variable, field or parameter so its name states the missing fact,
     or extract a named function or predicate;
  2. narrow or introduce the missing type: name constants; replace a bare boolean flag with an
     enum/value type when the flag's meaning is not obvious; replace a raw identifier string,
     unit-free number, coordinate-frame offset or multi-value tuple with a named type;
  3. pin the behavior with a test when the name/type change relies on it;
  4. delete the comment only once the code carries the intent.
  A comment-removal slice that only deletes comments while leaving opaque names, primitive flags,
  unit-free numbers or stringly typed domain values untouched is incomplete. Report both removed
  comments and the renames or type changes.
- Examples: a `step: Coordinate` that must be a unit direction becomes `Direction`; a boolean whose
  name does not say what it selects becomes an enum; a tuple return with named parts becomes a
  small data class; a unit (`ticks`, `tiles`, `itemsPerSecond`) belongs in the name or type.
- A comment states **why** or warns: the reason for a value, order, shape or unit, a game rule, an
  external constraint, or what breaks if someone "fixes" it. Semantic order a type cannot express
  is a valid why-comment. A comment never restates the code, repeats a name, or keeps a changelog;
  delete commented-out code. KDoc is a one-line contract only where the signature does not already
  say it; the reason for a constant, function or class belongs in its KDoc. When editing a file,
  remove narration comments you pass using the ladder and keep genuine why-comments. Do not add a
  knowledge file for something a test or an existing owner file can hold.

## Knowledge promotion

- Promote a finding into `knowledge/` only when it is reusable, stable and verified, and only
  when it is cross-file, a workflow, or a lookup map; the knowledge files remain lookup aids and
  are shortened in place, never dropped. Put a local decision, invariant, value reason or
  constraint in the KDoc of the symbol that enforces it; a constraint that spans symbols goes in
  the KDoc of the entry point both share. Never add a `## Traps` section or trap list to a
  knowledge file: a knowledge section states behavior, workflow or lookup facts.
- Put the finding in the file that owns the area: a map fact in `code.md`, layout behavior in
  `layout.md` or `lanes-fluids.md`, planning in `planning.md`, a build fact in `build.md`, a test
  fact in `testing.md`, or a way of working here. Cite the evidence (file path, test name,
  command) where practical.
- Mark uncertain items as hypotheses until verified; cite the evidence (file path, test name,
  command) where practical.
- Prefer updating the existing authoritative file over adding a new one; check for duplication and
  contradictions first; remove guidance that is demonstrably outdated.
- Keep `knowledge/index.md` and every lookup file short — navigation aids that help decide what to
  load, not require loading everything.
