#!/usr/bin/env bash
# Must exit 0 on every path: a failing PreToolUse hook would block Claude's command.

input=$(cat)
case "$input" in
  *git*commit*) ;;
  *) exit 0 ;;
esac
command -v java >/dev/null 2>&1 || exit 0
printf '%s' "$input" | java "$(dirname "$0")/CommitCheck.java" || exit 0
