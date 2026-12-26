---
name: rename-rule
description: Use when a team wants one of its own Corral rules to have a new id, in one module's tests or in the rules module, with its frozen violations and exclusions moved to the new id.
argument-hint: "[old-id] [new-id]"
---

# Corral rename-rule

Give one of the team's own Corral rules a new id, and move everything keyed by the old one: its frozen
violations in every freeze store, and any `corral.exclude.<id>` line. The setup skill's program moves
them and proves the result; you find the rule, agree the new id with the person, and edit the sources.

A rule's id is its freeze-store key. Changing the id in the rule alone leaves the old key behind, and
the rule freezes again under the new id: the old debt is forgotten, and any violation added since is
absorbed. `rename-rule` moves the store entries and exclusions unchanged. `rename-check` proves that
the stores and settings changed by the rename only, that the whole test build is green with store
writes forbidden, and that every store holding the new id is read by a module that runs the rule.

Only a team's own rules are renamed: an id that does not start with `corral.`. Corral's own ids are
fixed by the rules jar.

Read the old id and the new id, each optional, from these arguments, in that order or in plain words:
$ARGUMENTS

## Running the program

- Run it with Java 17 or newer:
  `java <this skill's folder>/../setup/scripts/CorralSetup.java <command> <repo>`.
- Exit codes: 0 ok; 1 a check or build failed; 2 refused, with an `error:` line that says what is wrong
  and what to do; 3 `detect` must stop.
- `detect` runs the project's build, and `debt-check` and `rename-check` run every module's tests,
  which can take a long time. Let them finish; run them in the background if your shell has a time
  limit. Pass `--timeout <minutes>` only when the person wants builds cut off. Never run two commands
  at once. `rename-rule` runs no build.
- A command that runs a build prints `log: <path>`. Read that log when a line reports a failure.
- Name modules as `detect` prints them: Maven `core`, Gradle `:core`.
- When a command was interrupted, run it again. Run `clean` only when a line says so, then the command
  again.
- A line ending in `run: <commands>` names git commands that put files back as `HEAD` has them. Run
  them as printed, from any directory. Paths in `store:`, `moved:`, `excluded:` and `error:` lines are
  relative to the repository's top level (`git rev-parse --show-toplevel`), which is not `<repo>` when
  the build sits in a subdirectory. Run the git commands that take them from the top level.

## 1. Detect

Run `version`, then `detect`; `../setup/SKILL.md` step 1 (Detect) describes detect's output.

- On exit 3, report every `STOP:` line with what it says would let you continue, and end. Except:
  when both Maven and Gradle files exist, ask the person which build to use and pass `--build maven`
  or `--build gradle` to every command from then on; when a stop names an interrupted run's temporary
  files, run `clean`, then `detect` again.
- `mode: setup` means Corral is not set up. Tell the person to run the `setup` skill first, and end.
- A `NOTE:` line saying a module's Corral is older or newer than this plugin's: carry on.

The repository's Corral docs are at `https://github.com/MilczekT1/Corral/blob/v<version>/`, with the
oldest `corral=<version>` on the `module:` lines, or `https://github.com/MilczekT1/Corral/blob/main/`
for a `-SNAPSHOT`.

## 2. Clean start

Run `git status --porcelain` from the repository's top level. When it lists anything, untracked files
included, ask the person to commit or stash those changes first, and end. The rename's commit holds
nothing else.

Run `debt-check`. On a clean tree it runs every module's tests with store writes forbidden, as CI
does. Keep its `store: <module> <directory>` lines.

- On exit 2, report the `error:` line and end.
- On exit 1 the tree is red. Report each `failed:`, `not-run:` and `note:` line, say the fix comes
  first, in its own commit, and end. A rename never starts from a red tree: the proof in step 9 could
  not tell a failure the rename caused from one that was there before.

## 3. Find the rule

Take the old id from the arguments or the person's words; when neither gives one, ask for it. An id
that starts with `corral.` is a Corral rule: say Corral's ids cannot be renamed, and end.

Find the rule's `RuleDoc`: `git grep -n -F '"<old-id>"' -- '*.java' '*.kt'` from the top level, and
the `.id("<old-id>")` call among the hits, or the constant it passes.

- In a module's test sources: a **module rule**. Only that module runs it.
- In the main sources of the rules module (`rules-module=yes`): a **shared rule**. Every module that
  wires it runs it, and other repositories may too.
- In no source, while a `stored.rules` or `corral.properties` names it: this repository only runs a
  rule another repository defines. Say the rename belongs in the repository that defines the rule, and
  end.
- Nowhere: say so, and end.

## 4. The new id

Take the new id from the arguments, or ask the person. Check it as a new rule's id is checked:

- the team's prefix: the first segment of the team's other rule ids (every `RuleDoc` id in the
  sources, and every `stored.rules` key that does not start with `corral.`). When there is none, ask
  the person once. Never `corral.`;
- the shape in `docs/creating-a-rule.md` step 1 (Choose an id): lower-case segments of letters, digits
  and hyphens, joined by dots, at most 72 characters and 4 segments;
- used nowhere: `git grep -n -F '<new-id>'` finds no `RuleDoc`, `stored.rules` key, `corral.exclude`
  line or `DeprecatedRule.supersededBy` that holds it.

Confirm the old and the new id with the person once. Nothing is written before that.

## 5. Signpost

A module rule gets none.

For a shared rule, ask the person whether other repositories depend on the rules module. When none
do, it gets none.

When they do, their stores still hold the old id after they take the release with the rename, and
their build warns that no rule claims it. A signpost makes that warning name the new id:
`<old-id> (retired, replaced by <new-id>)`. Add it as a field of the class in the rules module that
those repositories wire, the class that holds this rule:

```java
@ArchTest
public static final ArchRule <name> = DeprecatedRule.supersededBy("<old-id>", "<new-id>", "<why>");
```

with `<why>` in the person's words, `<name>` saying what it is, such as `renamedNoImplSuffix`, and the
imports `com.tngtech.archunit.lang.ArchRule` and `io.github.milczekt1.corral.DeprecatedRule`. Never put
it in the rule's own class: `rename-check` refuses any change there beyond the id. When the other
repositories wire the rule's class directly, there is no such class: add no signpost, and tell the
person their builds will warn that `<old-id>` is unclaimed, without naming the new id.

## 6. Branch

When the current branch is the repository's default branch (what `origin/HEAD` names, or `main` or
`master` without a remote), create a new branch before changing anything, such as `rename-<new-id>`.

## 7. Edit the sources

- **The rule:** change the `"<old-id>"` string to `"<new-id>"` in the rule's source, and nothing else
  in that file, not even a longer string that mentions the old id, such as its why or how-to-fix text.
  `rename-check` compares the file with `HEAD` and refuses any other change. Keep each such string for
  the report.
- **Every other `"<old-id>"` string** in `.java` and `.kt` files, such as a test that asserts the id:
  change it to `"<new-id>"`. `rename-check` refuses any left, except the signpost.
- **Docs** that name the old id, such as a README or a decision record: update them. Never write
  `CLAUDE.md`, `AGENTS.md` or any other instructions file; keep the lines that name the old id for the
  report.
- **The class or package:** rename them only when the person asks, and never with a signpost: the
  other repositories wire the class by name, and their build would stop compiling. Rename with a file
  rename that changes only the class name, the package and the id, so git pairs the two files, and
  update the references to the class, such as the wiring's import.

Never edit a freeze store, `corral.properties` or `archunit.properties`: step 8 moves what they hold.
Never change what the rule matches or its violation message: that is a different change, with a
different proof.

## 8. Move

Run `rename-rule --from <old-id> --to <new-id>`. On exit 0 it prints:

- `moved: <module> <directory> <old-id> -> <new-id> (<n> violations)`: a store whose entry moved,
  with the directory alone when no module owns it;
- `excluded: <module> <path>`: a `corral.properties` whose `corral.exclude.<old-id>` line now names the
  new id, with its reason kept.

On exit 2 it wrote nothing, except after a `cannot finish the rename` line (below). For each `error:`
line:

- `<path> changed since HEAD; commit it first, or, if a rename-rule run stopped part-way, run:
  <commands>`: a store, a file in a store directory, or a `corral.properties` changed after step 2.
  There is one such line for each file. When an earlier `rename-rule` was interrupted, run the commands
  of every one of these lines, which also delete the files it left behind, then step 8 once. Otherwise
  report the lines and end;
- `--from and --to are both <id>; ...`, `--to: ...`, `<new-id> is already in the freeze store <path>`,
  `<new-id> is already excluded in <path>` or `<path>/<new-id> already exists`: the new id does not fit
  or is taken. Choose another
  with the person (step 4), change the sources to it (step 7), and run step 8 again;
- `<old-id> is in no freeze store and in no corral.exclude entry`: the rule has never run in this
  repository's build. Check step 3 found the right id; if it did, report this and end;
- `<path> writes <old-id> in a form rename-rule cannot rewrite; ...` or `<path> is ignored by git, ...`:
  report the line and end. Changing that file, or the ignore rule, is the person's own commit, before the
  rename;
- `cannot finish the rename: ...; run: <commands>`: a write failed after others succeeded. Run the
  commands, which put back what it wrote, report the error, and end.

## 9. Prove

Run `rename-check --from <old-id> --to <new-id>`. It writes nothing. On exit 0 it prints the
`store:` lines, `renamed: <old-id> -> <new-id>`, `verified: <module>` for each module whose tests
passed with the store unchanged, and `log:`.

On exit 2 it ran no build. For each `error:` line:

- `<old-id> is still in the freeze store <path>; run rename-rule first`, or `<old-id> is still excluded
  in <path>; run rename-rule first`: run step 8, then step 9 again;
- `rename-rule's move is half done; run: <commands>, then rename-rule`: run the commands, then step 8
  and step 9 again;
- `<old-id> is still the id of a RuleDoc in <path>`, `<old-id> is still named in <path>; ...` or
  `no RuleDoc in the sources has the id <new-id>`: step 7 missed a change. Make it, and run step 9
  again;
- `<path>: the rule's source changed beyond its id; run: <commands>`: run the commands, which put the
  rule's file back as `HEAD` has it, then make step 7's change to it again, the id alone, and run step
  9 again;
- `<path>: HEAD's version has no RuleDoc with the id <old-id>; ...`: that file held another rule in
  `HEAD`. A rename changes the id of the rule that had the old one: put that rule's file back, and
  change only its id (step 7);
- `<path>: the rule's source is new since HEAD; ...`: git did not pair a renamed class with its old
  file. Put the old file back with `git restore -- <old path>`, delete the new one, and rename again
  changing less (step 7);
- `<module>: the freeze store changed beyond renaming ...; run: <commands>` or `<path> changed beyond
  renaming corral.exclude.<old-id>; run: <commands>`: something other than `rename-rule` changed it.
  Run the commands, then step 8 and step 9 again;
- any other `error:` line: report it and end.

On exit 1:

- `failed: <module> <directory> <new-id> is in the freeze store but no test case of this module ran
  <rule class>; ...`: the module's tests no longer run the rule, though its store holds it, or run it
  through a plain field that no test case names. Wire it as the line says,
  `ArchTests.in(<rule class>.class)`, in the module's architecture test or in a class that wires, and
  run step 9 again. When the rule's class has no `@ArchTest` field, `ArchTests.in` runs nothing, and
  adding one changes the rule's file beyond its id: report it and end, since adding the field is a
  commit of its own, before the rename;
- `note: <new-id>'s violation text changed with the rename, ...`: the rule's violation message holds
  its own id, so its frozen violations no longer match. Report it, undo the rename as the note says,
  and end: renaming this rule needs its message changed first, in its own commit;
- `failed: <module> the build wrote to the freeze store <path>; run: <commands>, then rename-rule`: a
  build file turns store writes on for the tests, and the store needed a write. Run the commands,
  report it, and end;
- `not-run: <module> <class> (<reason>)`: the architecture test did not run, or skipped tests;
- any other `failed:` line: read the log. When step 7 caused it, such as a test still asserting the old
  id, fix that and run step 9 again; otherwise report it and end.

## 10. Report

Tell the person:

- each `moved:`, `excluded:` and `verified:` line;
- the paths to `git add` from the repository's top level: the changed sources, each `store:` directory
  whole, and each `corral.properties` on an `excluded:` line;
- any line of `CLAUDE.md`, `AGENTS.md` or another instructions file that names the old id, left
  unchanged;
- each string in the rule's source that still names the old id (step 7), left as `rename-check`
  requires; the person can change it in a commit of its own after this one;
- with a signpost: the other repositories' builds will warn
  `<old-id> (retired, replaced by <new-id>)` until they move their own store entries.

Leave everything uncommitted. Suggest one commit with the repository's message convention when its log
shows one, otherwise `Rename rule <old-id> to <new-id>`. Say that the plugin's commit check will ask
about the `stored.rules` entry removed for the old id, and about each moved exclusion, which it counts
as an added `corral.exclude` line; that is expected. Do not push.

## Never

- Edit a freeze store, `corral.properties` or `archunit.properties` by hand, or re-freeze: never set
  `freeze.refreeze`, `allowStoreUpdate` or `allowStoreCreation`, in a file or on a command line.
- Change what the rule matches, its violation message, or anything else in its file but the id.
- Rename a Corral rule, or a rule this repository only runs.
- Rename the rule's class or package when a signpost is added.
- Start from uncommitted changes or a red tree.
- Write to `CLAUDE.md`, `AGENTS.md` or any instructions file.
- Commit or push.
