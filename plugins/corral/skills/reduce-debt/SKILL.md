---
name: reduce-debt
description: Use when a team wants one Corral rule's frozen debt paid down, in one module or in all of them, with the freeze store proven to have only shrunk.
argument-hint: "[rule] [module] [cap]"
---

# Corral reduce-debt

Pay down one Corral rule's frozen debt, in one module or in all of them, and prove that the freeze
store only shrank. The setup skill's program reports the debt and proves the result; you plan the fix
with the person, change the code, and run the build that drops the solved violations from the store.

Debt shrinks only when the code changes. A store that lost violations any other way hides them: a
re-freeze, a hand-edited store, or a rule, wiring or setting that stopped seeing them. `debt-check`
refuses each of those, and proves the whole test build green with store writes forbidden, as CI runs
it. A paydown never starts from a red tree.

Read the rule key, module and cap, each optional, from these arguments, in that order or in plain
words: $ARGUMENTS

`corral.jakarta.no-javax-persistence core 20` is that rule, in `core` only, at most 20 violations. A
rule with no module means every module.

## Running the program

- Run it with Java 17 or newer:
  `java <this skill's folder>/../setup/scripts/CorralSetup.java <command> <repo>`.
- Exit codes: 0 ok; 1 a check or build failed; 2 refused, with an `error:` line that says what is wrong
  and what to do; 3 `detect` must stop.
- `detect` runs the project's build, and `debt-check` runs every module's tests, which can take a long
  time. Let them finish; run them in the background if your shell has a time limit. Pass
  `--timeout <minutes>` only when the person wants builds cut off. Never run two commands at once.
  `debt-report` and `debt-rename` run no tests.
- A command that runs a build prints `log: <path>`. Read that log when a line reports a failure.
- Name modules as `detect` prints them: Maven `core`, Gradle `:core`.
- When a command was interrupted, run it again. Run `clean` only when a line says so, then the command
  again.
- A line ending in `run: <commands>` names git commands that put files back as `HEAD` has them. Run
  them as printed, from any directory. Paths in `store:` and `error:` lines are relative to the
  repository's top level (`git rev-parse --show-toplevel`), which is not `<repo>` when the build sits in
  a subdirectory. Run the git commands that take them from the top level.

## 1. Detect

Run `version`, then `detect`; `../setup/SKILL.md` step 1 (Detect) describes detect's output.

- On exit 3, report every `STOP:` line with what it says would let you continue, and end. Except:
  when both Maven and Gradle files exist, ask the person which build to use and pass `--build maven`
  or `--build gradle` to every command from then on; when a stop names an interrupted run's temporary
  files, run `clean`, then `detect` again.
- `mode: setup` means Corral is not set up. Tell the person to run the `setup` skill first, and end.
- A `NOTE:` line saying a module's Corral is older or newer than this plugin's: carry on. This skill
  works to the repository's Corral version.

The repository's Corral version is `corral=<version>` on the `module:` lines, the oldest when they
differ. Its docs are at `https://github.com/MilczekT1/Corral/blob/v<version>/`, or
`https://github.com/MilczekT1/Corral/blob/main/` for a `-SNAPSHOT`. A Corral rule's fix guidance is its
entry in that `docs/rules.md` and its violation message. A team's own rule, whose key does not start
with `corral.`, carries its guidance in the `RuleDoc` in its source when it has one, otherwise in its
violation message.

## 2. Clean start

Run `git status --porcelain` from the repository's top level. When it lists anything, untracked files
included, ask the person to commit or stash those changes first, and end. The paydown's commit holds
nothing else.

Then run `git grep -n allowStoreUpdate -- '*archunit.properties'`. When a committed
`archunit.properties` sets `freeze.store.default.allowStoreUpdate=false`, the build in step 8 cannot
drop paid-off lines, so every fix would fail. Tell the person the paydown cannot run while that line
is committed: Corral's documented setup passes it on the CI build's command line instead. Then end.

## 3. Check

Run `debt-check`. On a clean tree it runs what CI runs: every module's test phase, all tests, the
team's own included, with store writes forbidden. It prints:

- `store: <module> <directory>`: each freeze store. Keep these lines;
- `verified: <module>`: the whole test build passed and left the store unchanged, so every test that
  reads this module's store found it matching the code;
- `log: <path>`.

On exit 2, report the `error:` line and end.

On exit 1 the tree is red. Report each line with what it means, say the fix comes first, in its own
commit, and end:

- `failed: <module> <test>: <message>` naming a rule's violation: a violation in the code that the store
  does not hold;
- a failure saying `Updating frozen violations is disabled`, followed by the
  `note: the store needed a write; ...` line. Either it holds paid-off debt, a violation the code no
  longer has, or a wired rule has no line in `stored.rules` because its entry was never committed; the
  note says what the person does in each case. Do not follow ArchUnit's advice to enable store updates
  in a settings file;
- `failed: <module> the build wrote to the freeze store <path>; run: <commands>`: a build file turns
  store writes on for the tests, so the check could not forbid them, and the store needed a write: it
  holds paid-off debt, or a wired rule has no line in `stored.rules`. Run the commands first, to leave
  the tree as you found it;
- `not-run: <module> <class> (<reason>)`: the architecture test did not run, or skipped tests;
- any other `failed:` line, such as a team's test or the build itself: read the log.

## 4. Report

With a rule from the arguments, go straight to `debt-report --rule <key>` below. When it is refused,
say so, and fall back to the full report. When `--module` names no module, the `error:` line lists
the ones that exist: tell the person, and run `debt-report` without it.

Otherwise run `debt-report`, with `--module <name>` when the person named a module. It reads the
stores and prints, fewest files first, then fewest violations:

- `debt: <key> <n> in <f> file|files (<module> <n>, ...)`: a rule's violations and the files they sit
  in, with each module's count;
- `clean: <n> rule|rules`: the rules with no debt;
- `debt: none`: nothing is frozen. Tell the person, and end.

Show the lines to the person, who picks one rule and the scope: one module, or all.

Run `debt-report --rule <key>`, with `--module <name>` for a one-module scope. It prints
`file: <module> <path> <n>`: each file that holds the rule's violations, with how many. `<path>` is
the package path and file name, such as `com/acme/core/Inventory.java`, not a repository path.

## 5. Plan

Read the rule's guidance (step 1) and the site of every violation in the scope. The violations are the
lines of the rule's file in each `store:` directory, the file its key names in `stored.rules`. Read the
store; never edit it.

Sort each violation into one of:

- **fix**: a change the rule's guidance describes, needing no decision from the person. Renaming or
  moving a class is a fix: its other debt moves with it (step 7);
- **redesign**: the fix needs a decision the person should make, such as a new abstraction, moved
  responsibilities or a changed public API;
- **would move `<rule>`'s debt**: the fix renames a method or changes its signature, and another rule's
  debt names that method;
- **legitimate exception**: the rule's docs name it as one to keep frozen.

Show the plan as counts and files, per module, with a one-line reason for each violation left frozen:
redesign, would move `<rule>`'s debt, legitimate exception, or over the cap. The person confirms it
once, or sets a cap in violations; a cap from the arguments applies from the start. With every module
in scope, the person may still narrow it to one.

Under a cap, take whole files: all of a file's fixes, or none, and only while the total stays within
the cap. A file left out stays frozen, over the cap. When no file fits, say so and ask for a larger cap.

When the plan fixes nothing, report it as step 10 does, and end.

## 6. Branch

When the current branch is the repository's default branch (what `origin/HEAD` names, or `main` or
`master` without a remote), create a new branch before changing anything, such as `reduce-debt`.

## 7. Fix

Change the code the plan covers, and nothing else, following the rule's guidance. A build file may
change when a fix needs it, such as a new dependency.

Rename or move a class with a file rename that keeps its contents recognisable, so git pairs the two
files. Then run `debt-rename`. It carries every store line that names the old class to the new name,
and prints:

- `renamed: <old> -> <new>`: each class rename git found;
- `moved: <module> <key> <n>`: the violations it carried, per rule;
- `renamed: none`: git found no rename.

When a class you renamed is on no `renamed:` line, git did not pair the files: change less in the
renamed file, and run `debt-rename` again. A second run changes nothing more.

On exit 2, the `error:` line names renames one paydown cannot carry: a class renamed to another renamed
class's old name, or one class name renamed two ways. Undo one of those renames, leave that file's
violations frozen as a redesign, and run `debt-rename` again.

A fix changes the code a rule sees, never which code it sees. Never edit:

- the freeze store by hand;
- a rule class, the architecture test wiring, or any other `.java` or `.kt` file that refers to
  `com.tngtech.archunit.` or `io.github.milczekt1.corral.`, by an import or a full name;
- `archunit.properties`, `corral.properties` or `archunit_ignore_patterns.txt`;
- any setting that turns store writes on, or makes the build skip or redirect tests or the store.
  `debt-check` refuses no build-file change.

Never move or rename code to where the rule does not look: a module whose `corral.exclude.*` excludes
it, a `corral.generated-sources` directory, a package or source set the architecture test does not
import, or a name an ignore pattern matches. `debt-check` cannot see such a move.

## 8. Build

Run the project's full build, every module with its tests, such as `mvn verify` or `gradle build`,
through the repository's wrapper when it has one. Pass no freeze setting: store writes are allowed by
default, and the build drops each solved violation from the store. It must pass, the team's own tests
included.

When a fix breaks a test, correct the fix, or undo it and leave its file's violations frozen as a
redesign: keeping that test green needs a decision from the person. To undo a fix, put its file back
as `HEAD` has it (`git restore -- <file>`; for a renamed class, also delete the new file). The build
already dropped that file's violations, so put each `store:` directory back too
(`git restore -- <directory>`, from the top level), then build again.

Whenever store files were put back as `HEAD` has them, run `debt-rename` again before the build; with
no rename it changes nothing.

## 9. Prove

Run `debt-check`. It refuses a changed rule or setting, compares every store with `HEAD`, and then
runs every module's tests with store writes forbidden. On exit 0 it prints the `store:`, `verified:`
and `log:` lines, and:

- `paid: <module> <key> <before> -> <after>`: a rule whose violations went down, with the counts;
- `moved: <module> <key> <n>`: violations a class rename carried to the new name.

On exit 2, an `error:` line that names a file or a store key the paydown may not change ends with
`run: <commands>`. Run them as printed: they undo it. For each line:

- `<path> changed since HEAD; a paydown changes no rule or setting`: make the fix without that file
  (step 7), and run steps 8 and 9 again;
- `<module> <key>: ...` saying a violation or the key was added to the freeze store, or the key was
  removed from it: a re-freeze or a hand edit did it, or `debt-rename` carried lines for a rename git
  no longer pairs (step 7). Undo the cause, and run steps 8 and 9 again;
- `<module> <key>: the freeze store still names a renamed class; ...`: run `debt-rename` (step 7),
  then steps 8 and 9 again;
- `<module>: the freeze store <path> was deleted since HEAD; run: <commands>`: run the commands to put
  it back, and run steps 8 and 9 again;
- `<class> was renamed to both <class> and <class>; ...`: undo one of those renames as step 7 says,
  then steps 8 and 9 again;
- any other `error:` line: report it and end.

On exit 1, fix what failed or undo the fix that caused it (step 8), and run steps 8 and 9 again:

- `failed: <module> <test>: <message>` naming a rule's violation: a violation the store does not hold,
  new in your change, or on a renamed class whose lines `debt-rename` did not carry. For a renamed
  class the build already dropped the old lines: put each `store:` directory back as `HEAD` has it,
  run `debt-rename`, then step 8;
- `note: the store needed a write; ...`: the build of step 8 did not run after the last change;
- `failed: <module> the build wrote to the freeze store <path>; run: <commands>`: a build file turns
  store writes on for the tests. Run the commands as printed. When your change to a build file did it,
  undo that change;
- `not-run: <module> <class> (<reason>)`: the architecture test did not run, or skipped tests;
- any other `failed:` line: read the log.

## 10. Report

Tell the person:

- each `paid:` and `moved:` line;
- every violation left frozen, with its reason;
- the files changed, and the paths to `git add` from the repository's top level: those files and each
  `store:` directory, whole.

Leave everything uncommitted. Suggest one commit of code and store together, with the repository's
message convention when its log shows one, otherwise `Reduce <rule> debt`, with `in <module>` for a
one-module scope. Say that the plugin's commit check lets paid-off debt through without asking, and
asks about the lines a class rename moved, which it counts as added; that is expected. Do not push.

## Never

- Edit the store by hand, or re-freeze: never set `freeze.refreeze`, `allowStoreUpdate` or
  `allowStoreCreation`, in a file or on a command line.
- Change what a rule sees instead of the code: a rule, the wiring, `archunit.properties`,
  `corral.properties`, `archunit_ignore_patterns.txt`, or a build setting that skips or redirects tests
  or the store.
- Start from uncommitted changes or a red tree.
- Leave a file half-fixed because of a cap.
- Weaken the team's build, test or lint configuration to make a check pass.
- Write to `CLAUDE.md`, `AGENTS.md` or any instructions file.
- Commit or push.
