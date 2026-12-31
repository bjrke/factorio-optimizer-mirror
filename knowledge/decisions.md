# Decisions

Significant technical and process decisions and their rationale, newest first.

An entry here holds a constraint that **no single owner file can carry**: violating it would show
up somewhere other than the file that documents the rule. Everything else lives where it acts. The
mechanism and the reason for a value belong in the KDoc of the constant, function or class it
governs, because that is what the next editor reads; the workflow belongs in `conventions.md`, the
shape of the pipeline in `layout.md`, and the measurements, reported URLs and before/after
sizes in the KDoc of the choice they justify.

An entry states the constraint, one sentence of why and the guardrail that must survive, then
points at the owning symbol instead of restating it. No constant values, no layout dimensions, no
test-function names. Keep an entry under ~10 lines and prepend a new one. A change that supersedes
an entry rewrites or deletes it — never add a "supersedes" note.

No cross-file decision is recorded right now; every current rule lives in the KDoc of its owning
symbol.


