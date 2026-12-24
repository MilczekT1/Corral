---
name: setup
description: Use when adopting Corral in a Maven or Gradle repository, or when checking whether an existing Corral setup actually enforces its rules.
---

# Corral setup

Adopt Corral in a Maven or Gradle repository with one rule group or rule, and prove the result
enforces it. A bundled program does the work that has one right answer: detecting, writing the
configuration, seeding the freeze store and checking the result. You edit the build files, and you ask
the person for the decisions only they can make. More rules come later, once the team has seen Corral
work.

## Running the program

- Run it with Java 17 or newer: `java <this skill's folder>/scripts/CorralSetup.java <command> <repo>`.
- Run `version` first. It prints the Corral version to install, a `docs:` URL and the `first-entry:`
  setup wires unless the person picks another. Doc paths below are relative to that URL.
- Exit codes: 0 ok; 1 a check or build failed; 2 refused, with an `error:` line that says what is wrong
  and what to do; 3 setup must stop.
- `detect`, `seed` and `check` run the project's build, sometimes twice, and `configure` runs it up to
  test-compile; on a large project that can take a long time. Let them finish; run them in the background
  if your shell has a time limit. Pass `--timeout <minutes>` only when the person wants builds cut off.
  Never run two commands at once.
- A command that runs a build prints `log: <path>`. Read that log when a line reports a failure.
- When a command was interrupted, or a line says "run clean", run `clean`, then run the command again.
  It deletes setup's temporary files and their compiled classes. Until then `detect` stops, and
  `configure` and `seed` refuse.

## 1. Detect

Run `detect`. It prints one `module:` line per module, with `code=`, `tests=`, `rules-module=` (yes for
a module whose main code uses ArchUnit or Corral, such as a shared rules module, whatever other classes
it holds; setup gives such a module no architecture test of its own, so tell the person when one also
holds application code), `java=`, `junit-platform=`, `archunit=`, `corral=` and `base-package=`, then:

- `existing:` configuration, freeze stores and architecture tests already in the repository, among them:
  - `existing: <module> archunit.properties <path> own|inherited-from <module-or-artifact> keys=<keys>`: the
    one file ArchUnit reads for that module, the first on its test classpath. `inherited-from` means it comes
    from another module, such as a shared `testFixtures` module or a Maven `test-jar`, or from a jar;
  - `existing: <module> store-path <dir> configured|default`: the store the module's build reads and writes;
  - `existing: <module> freeze-store <dir> rules=<n> non-corral=<m>`: each directory in the module that holds
    a store, with how many of its rules are the team's own;
- `corral-tests:` the Corral architecture tests it found;
- `ci:` each CI file, and for GitHub Actions whether it runs the build and guards the store;
- `mode: setup` or `mode: audit`;
- `STOP:`, `UNCHECKED:` and `NOTE:` lines.

A module with `tests=yes junit-platform=no` stops setup. Corral's tests run only on the JUnit Platform,
and on Maven adding Corral moves the module's JUnit 4 or TestNG tests there, where they stop running
without failing the build. Its `STOP:` line names the engine that keeps them running.

## 2. Stop or audit

- On exit 3, report every `STOP:` line to the person, with what it says would let setup continue, and
  end. Do not work around a stop. Two exceptions: when both Maven and Gradle files exist, ask the person
  which build to use, and pass `--build maven` or `--build gradle` to every command from then on; when a
  stop says an interrupted run left setup's temporary files, run `clean`, then run `detect` again.
- Keep every `UNCHECKED:` line for the report. It does not stop setup.
- On `mode: audit`, Corral is already wired: do not run steps 3 to 7. Run `check` (step 8), report
  each line, offer fixes one at a time, then go to step 9.
- When a `NOTE:` line says a module's Corral is older than this plugin's, say an upgrade comes first,
  with the `upgrade` skill. When it says newer, say the plugin needs updating first, with the command
  the line names.

## 3. Add the dependency

Before you add it, run each module's tests and note how many ran, from the Surefire or Gradle reports.

Add `io.github.milczekt1:corral-rules` at the version `version` prints, at test scope in each module
with code. Declare it the way the build declares its other dependencies: a version property, a BOM or a
version catalog.

Give every module that a `NOTE:` line says has code and no tests the JUnit Platform test dependencies
the other modules use.

Run each module's tests again. Every module's own test count must be unchanged; when one dropped,
report it to the person and end.

Run `detect` again. Every module with code must show `corral=<version>` and `archunit=` 1.5 or later.

## 4. Choose the first entry

Corral starts with one entry, a rule group or a standalone rule, so the team sees it work before it
adds more. Never show the catalog as a list.

- When the person already named a group or a standalone rule, use it without asking.
- Otherwise name the `first-entry:` that `version` printed and what its rules forbid, from
  `docs/rules.md`, and ask: start with it, or name another rule or group from that page.
- A rule that sits in a group is wired only through its group. When the person names one, tell them the
  group `docs/rules.md` puts it in and how many rules that group has, and ask: that group, or another
  entry. `configure` refuses a grouped rule's id and names the smallest group that holds it.
- Before you pass an entry other than the `first-entry:`, find its line in `catalog`: when its
  experimental field is `yes`, tell the person the entry is experimental, so its rules are not yet
  settled, and ask whether to keep it.
- One entry applies to every module.
- If `ConfigurationPropertiesMustUseProjectPrefixRule` is chosen, ask for the property prefix. Give the
  Kubernetes caveat in one sentence: no Service in the namespace may be named after the prefix, or start
  with it followed by `-`. Link `docs/configuration.md#corralproperties`. Never guess the prefix.
- Ask where each module's freeze store lives, from its `store-path` and `freeze-store` lines:
  - A store that has rules: propose reusing its path (recommended), so Corral's rules are recorded beside
    the team's, or moving it to `archunit_store`. Say how many of its rules are the team's own.
  - No store, `store-path ... configured`: keep the path the team's file names; pass it, or no `--store-path`.
  - No store, `store-path ... default`: propose `archunit_store`, ArchUnit's own default, in the module
    directory.
  - More than one store in a module: show them; configure refuses until one is left.
- When a module's `archunit.properties` is `inherited-from` another module, ask:
  - **Extend the shared file (recommended).** Corral's keys go into that file, and no module gets a file of
    its own.
  - **Shadow it.** Each module gets its own file with a copy of the shared file's keys and its store path.
    Say plainly that each copy hides the shared file: later changes to the shared file no longer reach
    those modules.

## 5. Configure

Run `configure`, adding `--select <Name>` only when the person chose an entry other than the
`first-entry:`. `<Name>` is the entry's class name, such as `SecurityRulesGroup`, or a standalone rule's
id. Add:

- `--property-prefix <prefix>` when the prefix rule is chosen;
- `--store-path <path>` for every module, or `--store-path <module>=<path>` for one, with the store path the
  person chose. It is relative to the module's test working directory, normally the module directory, and
  configure refuses one that resolves outside the module or into a build directory. A path other than an
  existing store's moves that store there; when a move or a write fails, configure puts back every store and
  file it changed. A shadow copy keeps the shared file's path: to move a store whose path a shared file names, extend
  that file instead;
- `--inherited-config extend|shadow`, or `--inherited-config <module>=extend|shadow`, when a module's
  `archunit.properties` is inherited.

`--package <module>=<package>` takes the module exactly as `detect` prints it: Maven `core`, Gradle
`:core`.

`configure` runs the build up to test-compile to find the file each module reads. On exit 2, read every
`error:` line. When one says the project does not build, run `detect` for the errors and make the project
build first. When one asks for `--package <module>=<package>`, ask the person for the package and run
`configure` again. When one says a module already has a freeze store, or reads an inherited
`archunit.properties`, ask the person as in step 4 and pass `--store-path` or `--inherited-config`. When
one says configure cannot move a store, keep it as the error says: for a store outside the module, leave
that module out of `--store-path`, giving only the modules to move `--store-path <module>=<path>`; for
one another module reads, pass the `--store-path` it names. Or tell the person to move it by hand. When
one refuses to overwrite a file, or says a module's own `archunit.properties` exists but the test run
does not read it, show the person the file and ask.

It keeps a store-write switch set to `false`, such as `freeze.store.default.allowStoreCreation=false`, and
removes one set to anything else. Keep the `wrote:`, `updated:`, `removed:`, `shadows:` and `moved:` lines
for the report.

A `note: setup cannot prove <Entry> fires here` line means the entry is wired, but setup proves an entry
by planting code that uses the libraries the line names, and no module has them. The entry's rules may
still apply, as Jackson 3 or `javax.persistence` code can; `check` line 6 will report the entry
unverified. Tell the person, and go on.

## 6. Seed

Run `seed`. It runs the architecture tests once with store creation allowed and prints a
`store: <module> <directory> (<n> rules)` line per module, then a `frozen: <module> <rule>=<count>` line
for each entry it added with debt or changed, Corral's and the team's alike; a team rule is named by its
id or its description.

It exits 1 on any of these lines. Fix the cause and run `seed` again.

- `failed: <reason>`: the build or an architecture test failed;
- `missing: <module> <id>`: a wired rule has no entry in the store;
- `not-run: <module> <class> (<reason>)`: the test did not run, or skipped tests;
- `no-test: <module>`: a module with code has no Corral architecture test;
- `no-store: <module> (<reason>)`: the module has no store;
- `refrozen: <module> <rule>=<count> (already recorded in <directory>)`: the rule's debt was recorded again
  in a new store while another store of the module still holds it, so that store is no longer read. Tell
  the person; never delete either store to make it pass.

A reused store shows a one-time diff, which goes into the report and does not fail the run:

- `rewritten: <module> <file>`: Corral's store rewrote `stored.rules` sorted by rule, without the date
  header;
- `deleted: <module> <file>`: a violation file whose rule has no violations left, or that went with its
  whole store;
- `unscanned: <module> <directory>`: a store outside the module or under a build directory, which seed
  could not see before the run, so its `frozen:` lines list every entry with debt, not only new ones.

Never put `allowStoreCreation` in a file.

## 7. CI guard

- Add the step from `docs/configuration.md#failing-on-a-changed-store-instead` to the GitHub Actions
  job that runs the build (`ci: github-actions <file> build=yes`), after the step that runs the tests.
  A step that skips them, with `-DskipTests`, `-Dmaven.test.skip=true` or `-x test`, does not count.
- Build the pathspec from each module's store path, `':(top,glob)**/<path>/**'` for each distinct path, in
  place of the one in the step; for a store outside its module, `':(top,literal)<path from the repository
  root>'`. A failing check line 10 prints them. Change nothing else in the step: line 10
  confirms only that shape, and reports any other as unverified.
- For any other CI, or none, print the snippet for the person.

## 8. Check

Run `check`. It prints `[n] PASS|FAIL|UNVERIFIED <summary>` for each of its 13 checks, details
indented below, one `log:` line per build, then `result:`.

- Fix each failing line and run `check` again. `--only <n,...>` reruns selected lines. A line that
  still fails after one fix goes into the report with its details.
- Never weaken the team's build, test or lint configuration to make a line pass.
- Report an unverified line as unverified, never as passed.
- When line 4 says the store does not match the code, report it with the test it names: the person
  runs the build locally and commits the store.
- Line 12 fails when a module holds a store its build does not read, and line 13 when a module's own
  `archunit.properties` hides an inherited one without carrying over its keys. Report both to the person;
  never move or delete a store, or edit a shared file, without the person.

## 9. Report

Tell the person:

- the files changed;
- the debt frozen per rule, from the `frozen:` lines of `seed`, and every `refrozen:`, `rewritten:` and
  `deleted:` line;
- the store each module reuses, each store `moved:` to a new path, and each file `shadows:` names;
- the documents, such as a README or a CI file, that name a store path that changed: search the
  repository for the old path;
- every unchecked and unverified item;
- the paths to `git add`: the files you and `configure` changed, each `store:` directory from `seed`,
  whole, and the old path of each moved store;
- both consequences from `docs/configuration.md#ci`: a dependency bump that adds rules, and a fix for
  recorded debt, each need a local build and a store commit;
- that Corral runs one entry for now, and more come later: by asking for a behaviour with the `enforce`
  skill, or by wiring a rule or group from `docs/rules.md` in each module's architecture test, running
  the build locally, and committing the store with the change.

Nothing is committed.

## Never

- Write to `CLAUDE.md`, `AGENTS.md` or any instructions file.
- Set `corral.ignore-patterns.fail=false`.
- Hand-edit the store.
- Move or delete a team's freeze store, or hide its `archunit.properties`, without the person's choice.
- Weaken the team's build, test or lint configuration to make a check pass.
- Commit.
