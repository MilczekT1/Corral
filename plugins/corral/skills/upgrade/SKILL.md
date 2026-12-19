---
name: upgrade
description: Use when raising a repository's Corral version, so new, reworded and retired rules reach the freeze store in one honest commit.
---

# Corral upgrade

Raise a repository's Corral version to this plugin's in one commit: the version change, the freeze
store, and the edits the release requires. The setup skill's program proves the tree green with store
writes forbidden before the bump, so every store difference after the bump comes from the release. It
then re-freezes, keeps only what the release changed, and proves the store again. You bump the
version, make the edits the release notes require, and commit.

A re-freeze over a tree not proven green turns new violations into frozen debt. Never re-freeze any
other way than `upgrade`: not with `freeze.refreeze=true`, not with `allowStoreUpdate` or
`allowStoreCreation` set to `true`, not by deleting or editing a store file. Upgrade never continues
from a red tree.

## Running the program

- Run it with Java 17 or newer:
  `java <this skill's folder>/../setup/scripts/CorralSetup.java <command> <repo>`.
- Exit codes: 0 ok; 1 a check or build failed; 2 refused, with an `error:` line that says what is wrong
  and what to do; 3 `detect` must stop.
- `detect`, `upgrade-check` and `upgrade` run the project's build, `upgrade` twice, which can take a
  long time. Let them finish; run them in the background if your shell has a time limit. Pass
  `--timeout <minutes>` only when the person wants builds cut off. Never run two commands at once.
- A command that runs a build prints `log: <path>`, one per build. Read that log when a line reports a
  failure.
- When a command was interrupted, run it again. Run `clean` only when a line says so, then the command
  again. `clean` deletes the files the program planted and `upgrade-check`'s proof, so `upgrade-check`
  runs again before `upgrade`, as step 6 says.
- Paths in `store:`, `changed:` and `error:` lines are relative to the repository's top level
  (`git rev-parse --show-toplevel`), which is not `<repo>` when the build sits in a subdirectory. Run
  the git commands that take them from the top level.

## 1. Detect

Run `version`. Its `version:` line is the Corral version you upgrade to, and its `docs:` line the
plugin's docs URL. Work to those docs, never to the repository's old version's; doc paths below are
relative to that URL.

Run `detect`; `../setup/SKILL.md` step 1 describes its output.

- On exit 3, report every `STOP:` line with what it says would let you continue, and end. Except:
  when both Maven and Gradle files exist, ask the person which build to use and pass `--build maven`
  or `--build gradle` to every command from then on; when a stop names an interrupted run's temporary
  files, run `clean`, then `detect` again.
- `mode: setup` means Corral is not set up. Tell the person to run the `setup` skill first, and end.
- A `NOTE:` line saying a module's Corral is older than this plugin's names what this skill upgrades.
  One saying it is newer: tell the person the plugin needs updating first, with the command the line
  names, and end.

Keep the `corral-tests:` lines: they name the groups each module wires.

## 2. Check

Run `upgrade-check`. It runs the Corral architecture tests on the current commit with store writes
forbidden, the check CI makes, and prints:

- `from: <version>`: the oldest Corral version below this plugin's, the one you upgrade from;
- `module: <module> <version>`: each module's Corral version, only when the modules differ;
- `to: <version>`: this plugin's version;
- `store: <module> <directory>`: the freeze store each module reads;
- `verified: <module>`: its store matches its code exactly;
- `log: <path>`.

On exit 0 it records that the current commit was proven green; `upgrade` runs only on that commit.

On exit 2, report the `error:` line and end. It refuses:

- a working tree with any change, untracked files included (`commit or stash your changes first`):
  they are the person's, so leave them. When the line goes on to say the freeze store changed, pass on
  the command it names: it puts back a store an interrupted `upgrade` left half re-frozen;
- a repository with no Corral architecture test: run the setup skill first;
- a module on a Corral newer than this plugin's: the line names the command that updates the plugin;
- a repository with no module below this plugin's version (`already on Corral <version>`): nothing to
  upgrade, or the bump is already committed. This skill runs before the bump, on the person's own
  branch;
- a directory outside git: upgrade needs one.

On exit 1 the tree is red. Report each line with what it means, say the fix comes first, in its own
commit, and that this skill then runs again, and end:

- `failed: <module> <test>: <message>` naming a rule's violation: a new violation in the code;
- a failure saying `Updating frozen violations is disabled`: the store needed a write. Either it holds
  paid-off debt, a violation the code no longer has, or a wired rule has no line in `stored.rules`
  because its entry was never committed. Do not follow the message's advice to enable store updates:
  that is the re-freeze this skill exists to prevent;
- `not-run: <module> <class> (<reason>)`: the architecture test did not run, or skipped tests;
- any other `failed:` line, such as a build that failed or a module whose Corral version the build did
  not report: read the log.

## 3. Branch

When the current branch is the repository's default branch (what `origin/HEAD` names, or `main` or
`master` without a remote), create a new branch at the current commit before changing anything, such
as `upgrade-corral`. A new branch keeps the commit `upgrade-check` proved. Never commit on the default
branch.

## 4. Read the release notes

Read the notes of every Corral release after `from:` up to `to:`, at
`https://github.com/MilczekT1/Corral/releases/tag/v<version>`. The releases are listed at
`https://github.com/MilczekT1/Corral/releases`. A `-SNAPSHOT` `to:` has no notes: tell the person, and
read the releases before it.
When a release's notes cannot be read, tell the person which, and carry on: `upgrade` refuses or fails,
and puts the store back, when the release needed an edit you did not make.

Note from each release:

- **Breaking Changes**, each with its upgrade notes: the edits step 5 makes;
- **Deprecations**: retired rule ids, whose store entries `upgrade` removes;
- **new rules** in the groups the `corral-tests:` lines wire: `upgrade` seeds them;
- **settings changes**: each `corral.*` key added, renamed or removed, and any other change to a
  setting, such as a new default.

## 5. Bump

Change the version of every Corral artifact, `corral-rules` and `corral-sdk`, from its old version to
`to:` wherever the build declares it: the dependency, a Maven property, a Gradle version catalog,
`gradle.properties`. Change nothing else in a build file, and no other dependency.

Then make what the upgrade notes require, and nothing more. `upgrade` checks every changed line
against the commit it proved:

| File | A changed line may only |
|---|---|
| build file (`pom.xml`, `*.gradle`, `*.gradle.kts`, `gradle.properties`, a version catalog under `gradle/`) | swap the old Corral version for the new one |
| `*.java`, `*.kt` | add or remove an `import`, static or not, from `io.github.milczekt1.corral.` or `com.tngtech.archunit.` |
| `archunit.properties` | swap one `io.github.milczekt1.corral.` class name for another in a value |
| `corral.properties` | add or remove a `corral.*` key, except `corral.exclude.*`, `corral.ignore-patterns.fail` and `corral.generated-sources` |

No other file may change, and no file may be added or deleted. A renamed key is the old key removed
and the new one added, with its value.

- When a new key needs a value the repository does not settle, ask the person; `docs/configuration.md`
  describes the key. When no answer can come, put back every file you changed and end, naming the key.
- A settings change that is not a `corral.*` key added or removed, such as a changed value or default,
  is not made: keep it for the report, with a question to the person about it.
- When the notes need more than the table accepts, such as an SDK API change in a team's rule or a
  build change beyond the version, tell the person the release must be applied by hand per its notes,
  put back every file you changed (`git restore -- <file>`), and end.

## 6. Re-freeze

Run `upgrade`. It refuses unless `upgrade-check` proved the current commit and every changed line
passes the table in step 5. Then it re-freezes the Corral architecture tests on the new version, puts
back the file of every rule whose violations did not change, line numbers aside, deletes the entries of
retired ids, and runs the tests again with store writes forbidden. It prints:

- `from:` and `to:`, as in step 2;
- `changed: <path>`: each file the bump and your edits changed;
- `store: <module> <directory> (<n> rules)`;
- `refrozen: <module> <id> <before> -> <after>`: the release changed the rule's violation text or what
  it catches, so its debt was frozen again; the counts are its violations before and after. A higher
  count means the rule now catches more, on code that passed before the bump;
- `seeded: <module> <id>=<count>`: a rule new to the store, with its debt frozen;
- `removed: <module> <id> (retired)`: a retired id; its `stored.rules` line and file were deleted;
- `unwired: <module> <id> (now in <entry>)`: a rule the store holds that the module's wiring no longer
  reaches at this version, because the release moved it. `<entry>` is the catalog entry that now holds
  it, or `no catalog entry`. Its store entry stays as it was, and the rule is no longer enforced in that
  module;
- `unchanged: <module> <n> rules`: rules whose files were put back byte for byte;
- `verified: <module>`: the new store matches the code with store writes forbidden;
- `note: <module> ArchUnit <old> -> <new>; ...`: the bump also changed ArchUnit's version, and frozen
  rules outside the Corral architecture tests, such as the team's own ArchUnit tests, were neither run
  nor re-frozen. Keep the line for the report;
- `log: <path>`, one per build.

On exit 0 the stores hold only what the release changed, and the proof is used up.

On exit 2, fix what each `error:` line names and run `upgrade` again:

- `<store>: the freeze store changed since HEAD; if an upgrade was interrupted, run: <command>`: an
  interrupted `upgrade` left the store half re-frozen. `upgrade` checks this before anything else. Run
  that command as printed, from any directory, then `upgrade` again. Never keep or commit that store.
- `run upgrade-check first; upgrade runs only on the commit it proved`: the commit changed, or `clean`
  deleted the proof. Set the bump and edits aside with `git stash push -m corral-upgrade` and run
  `upgrade-check` (step 2). Whatever it returns, bring them back first: `git stash pop stash@{<n>}`, with
  `<n>` from the first `corral-upgrade` line of `git stash list`, the newest, never a bare
  `git stash pop`. When the pop conflicts, stop: do not drop or retry the stash, and resolve nothing.
  Tell the person the pop conflicted, in which files (`git diff --name-only --diff-filter=U`), and that
  the bump and edits are still in the stash entry `corral-upgrade`, and end. Once they are back, on any
  exit but 0, report and end as step 2 says. On exit 0, read `from:` and `to:` again: when they changed,
  read the release notes for the new range (step 4); when the current branch is now the default branch,
  do step 3. Then run `upgrade` again, which checks the edits against the new proof.
- `<path>: <reason>`: a change the table in step 5 does not accept: a file added or deleted, a build
  file changing more than the Corral version, a source file changing more than Corral and ArchUnit
  imports, `archunit.properties` or `corral.properties` changing more than their rows allow, or any
  other file changed. Undo it. When the release needs it, it must be applied by hand, as step 5 says.
- `upgrade-check proved the <build> build in <directory>, not ...`: run `upgrade` with the `<repo>`
  and `--build` that `upgrade-check` ran with.
- `<module> resolves Corral <version>, not <to>; bump it too`: a declaration the bump missed. The store
  is back as it was.
- `cannot put back the freeze store <directory>: ...`: the store is left half re-frozen. Run `upgrade`
  again: it names the command that puts the store back, as the first line above says.
- Any other `error:` line: report it and end.

On exit 1, the store is back as it was before `upgrade`, and the proof is kept. The `failed:` and
`not-run:` lines come from the re-freeze or from the run that verifies it. When they come from your
edits, such as a compile error on a moved class or a `corral.*` key Corral rejects, fix them within
step 5's table and run `upgrade` again. Otherwise report the failures and end without committing.

When the person asked for the changes left uncommitted, go to step 8 now.

## 7. Commit

Before committing, when `upgrade` printed a `refrozen:` or `removed:` line, tell the person that the
plugin's commit check will ask about it: the commit adds violations to rules the store already holds,
or removes `stored.rules` lines. This is expected; it is what the upgrade did on purpose.

From the repository's top level, stage every path the `changed:` lines name and each `store:`
directory, whole, and commit them in one commit. Use the repository's message convention when its log
shows one, otherwise `Upgrade Corral to <to>`.

- When the commit check refuses the commit, as it does in bypassPermissions mode where it cannot ask,
  or the person declines, leave the files staged and tell the person to commit them. Never commit
  another way, or split the commit.
- Never push.

## 8. Report

Tell the person:

- the version change, `from:` to `to:`, and each module's when they differed;
- per module, the `refrozen:`, `seeded:` and `removed:` lines and the `unchanged:` count; for a
  `refrozen:` count that rose, that the rule now catches more;
- each `unwired:` line as lost enforcement: the rule no longer runs in that module, and `<entry>` now
  holds it. Wiring that entry is a separate change, with the setup or enforce skill;
- the files changed, from the `changed:` lines;
- each `note:` line;
- each settings change from the release notes that was not made, with a question about it, and
  anything else the upgrade notes ask of the person;
- the release notes that could not be read, or that a `-SNAPSHOT` has none;
- the commit; or the staged files to commit; or, when the changes stay uncommitted, the paths to
  `git add` from the repository's top level: the `changed:` paths and each `store:` directory, whole.

## Never

- Re-freeze any other way than `upgrade`, or hand-edit a store.
- Continue from a red tree, or fix the code or the store as part of the upgrade.
- End with the bump or the edits in a stash the person was not told about, or drop that stash.
- Change anything but the Corral version and the lines step 5's table accepts.
- Write to `CLAUDE.md`, `AGENTS.md` or any instructions file.
- Weaken the team's build, test or lint configuration to make a check pass.
- Commit on the default branch, or push.
