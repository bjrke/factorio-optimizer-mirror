#!/usr/bin/env bash
# Starts the /squash operation: validates the worktree, prints the former HEAD
# and base before mutating, resets to origin/main, and stages the branch's net
# changes with a squash merge. Any failure after the first mutation restores
# the former HEAD; a failed restore exits nonzero and prints the recovery hash.
set -u

mutated=0
former=""

fail() {
  printf 'SQUASH: FAIL (%s)\n' "$1"
  shift
  for line in "$@"; do
    printf '%s\n' "$line"
  done
  restore_failed=0
  if [ -n "$former" ]; then
    if [ "$mutated" = 1 ]; then
      if git reset --hard "$former" >/dev/null 2>&1; then
        printf 'Former HEAD: %s (restored)\n' "$former"
      else
        printf 'Former HEAD: %s (restore failed)\n' "$former"
        printf 'Recover with: git reset --hard %s\n' "$former"
        restore_failed=1
      fi
    else
      printf 'Former HEAD: %s\n' "$former"
    fi
  fi
  exit "$restore_failed"
}

git rev-parse --is-inside-work-tree >/dev/null 2>&1 || fail "not inside a Git worktree"

branch=$(git symbolic-ref --short -q HEAD 2>/dev/null || true)
former=$(git rev-parse --verify -q HEAD 2>/dev/null || true)
base=$(git rev-parse --verify -q origin/main 2>/dev/null || true)
unstaged=$(git diff --name-only 2>/dev/null || true)
staged=$(git diff --cached --name-only 2>/dev/null || true)

[ -n "$branch" ] || fail "detached HEAD"
[ "$branch" != "main" ] || fail "refusing to squash main"
[ -n "$base" ] || fail "origin/main not found"
[ -n "$former" ] || fail "HEAD has no commits"
[ -z "$unstaged" ] || fail "unstaged changes" "Unstaged:" "$unstaged"
[ -z "$staged" ] || fail "staged changes" "Staged:" "$staged"

printf 'Squashing %s onto origin/main\n' "$branch"
printf 'Former HEAD: %s\n' "$former"
printf 'Base: %s\n' "$base"

mutated=1
if ! git reset --hard "$base" >/dev/null; then
  fail "reset to origin/main failed"
fi
if ! git merge --squash "$former" >/dev/null; then
  fail "squash merge failed"
fi
if git diff --cached --quiet; then
  fail "nothing to squash"
fi

printf 'SQUASH: OK\n'
printf 'Former HEAD: %s\n' "$former"
printf 'Base: origin/main\n'
