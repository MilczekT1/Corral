#!/usr/bin/env bash
# Exit 0 on every path: exit 2 from a PreToolUse hook blocks the command.

input=$(cat)
command_mentions_commit='"command"[[:space:]]*:[[:space:]]*"([^"\\]|\\.)*git([^"\\]|\\.)*commit'
[[ $input =~ $command_mentions_commit ]] || exit 0
command -v java >/dev/null 2>&1 || exit 0
printf '%s' "$input" | java "$(dirname "$0")/CommitCheck.java" || exit 0
