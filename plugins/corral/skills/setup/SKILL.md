---
name: setup
description: Use when adopting Corral in a Maven or Gradle repository, or when checking whether an existing Corral setup actually enforces its rules.
---

# Corral setup

Adopt Corral in a Maven or Gradle repository and prove the result enforces its rules. A bundled
program does the work that has one right answer: detecting, writing the configuration, seeding the
freeze store and checking the result. You edit the build files, and you ask the person for the
decisions only they can make.

## Running the program

- Run it with Java 17 or newer: `java <this skill's folder>/scripts/CorralSetup.java <command> <repo>`.
- Run `version` first. It prints the Corral version to install and a `docs:` URL. Doc paths below are
  relative to that URL.
- Exit codes: 0 ok; 1 a check or build failed; 2 refused, with an `error:` line naming what to pass;
  3 setup must stop.
- A command that runs a build prints `log: <path>`. Read that log when a line reports a failure.

## 1. Detect

Run `detect`. It prints one `module:` line per module (`code=`, `tests=`, `java=`, `archunit=`,
`corral=`, `base-package=`), then:

- `existing:` configuration, freeze stores and architecture tests already in the repository;
- `corral-tests:` the Corral architecture tests it found;
- `ci:` each CI file, and for GitHub Actions whether it runs the build and guards the store;
- `mode: setup` or `mode: audit`;
- `STOP:`, `UNCHECKED:` and `NOTE:` lines.

## 2. Stop or audit

- On exit 3, report every `STOP:` line to the person, with what it says would let setup continue, and
  end. Do not work around a stop. The one exception: when both Maven and Gradle files exist, ask the
  person which build to use, and pass `--build maven` or `--build gradle` to every command from then on.
- Keep every `UNCHECKED:` line for the report. It does not stop setup.
- On `mode: audit`, Corral is already wired. Run `check`, report each line, and offer fixes one at a
  time.
- When a module's `corral=` version is older than the version `version` prints, say an upgrade comes
  first.

## 3. Choose the wiring

Skip this step unless more than one module has code (`code=yes`). Ask the person:

- **A shared rules module (recommended).** A new module, named `architecture-rules` unless the person
  picks another name, holds one class that wires the chosen rules. Every other module with code gets a
  one-line architecture test that wires that class.
- **Per-module lists.** Each module's architecture test lists the rules itself.

Say why the shared module is recommended: with per-module lists, a module that misses a group is
silently unchecked.

## 4. Add the dependency

Add `io.github.milczekt1:corral-rules` at the version `version` prints. Declare it the way the build
declares its other dependencies: a version property, a BOM or a version catalog.

- **Per-module lists, or a single module:** test scope in each module with code.
- **Shared module, Maven:** a new module with `corral-rules` at compile scope and
  `maven.deploy.skip=true`, registered in the parent's `<modules>`, plus a test-scope dependency on it
  in every other module with code.
- **Shared module, Gradle:** a new `java-library` project with
  `api("io.github.milczekt1:corral-rules:<version>")`, `include(...)` in the settings file, and
  `testImplementation(project(":<name>"))` in every other module with code. Do not publish it; exclude
  it from any publishing the build applies to every project.

Give every module named in a `NOTE:` line the JUnit Platform test dependencies the other modules use.

Run `detect` again. Every module with code must show `corral=<version>` and `archunit=` 1.5 or later.

## 5. Dry run

Run `dry-run`. It wires every top-level group and standalone rule for one test run against a
throwaway store, removes the wiring, and prints one line per catalog entry:

`group|standalone <Name> [experimental] [in <Group>] preselected|not-preselected violations=<count>`

- `violations=<n> (<module>=<n> ...)`: the debt seeding would freeze.
- `violations=unknown (needs <key>)`: the rule needs a setting before it can run.
- `violations=unknown (failed: ...)`: the rule failed in the dry run.
- `violations=unknown (no store: <modules>)`: those modules produced no store. A
  `no-store: <module> (<reason>)` line says why, and the command exits 1. Fix the reason and run
  `dry-run` again.
- `failed: <reason>`: the build exited non-zero, timed out after 60 minutes, or could not start. Read
  the log.

## 6. Ask the person

- Show every dry-run line as a list, with `preselected` entries ticked, `experimental` ones labelled,
  and the counts. Say that standalone rules ship outside groups so teams can decline them.
- One choice applies to every module. A module that needs a different set is edited afterwards.
- A group marked `in <Group>` cannot be chosen together with that group.
- If `ConfigurationPropertiesMustUseProjectPrefixRule` is chosen, ask for the property prefix. Give the
  Kubernetes caveat in one sentence: no Service in the namespace may be named after the prefix, or start
  with it followed by `-`. Link `docs/configuration.md#corralproperties`. Never guess the prefix.

## 7. Configure

Run `configure --select <Name,...>` with the chosen names, plus:

- `--shared <module>` for the shared rules module, named exactly as `detect` prints it: Maven
  `architecture-rules`, Gradle `:architecture-rules`;
- `--property-prefix <prefix>` when the prefix rule is chosen.

On exit 2, the `error:` line names what to pass. When it asks for `--package <module>=<package>` or
`--shared-package <package>`, ask the person for the package and run `configure` again. When it
refuses to overwrite a file, show the person the file and ask.

Keep the `wrote:`, `updated:` and `removed:` lines for the report.

## 8. Seed

Run `seed`. It runs the architecture tests once with store creation allowed and prints a
`store: <module> <path> (<n> rules)` line per module and a `frozen: <module> <rule-id>=<count>` line
per rule with debt.

It exits 1 on any of these lines. Fix the cause and run `seed` again.

- `failed: <reason>`: the build or an architecture test failed;
- `missing: <module> <id>`: a wired rule has no entry in the store;
- `not-run: <module> <class> (<reason>)`: the test did not run, or skipped tests;
- `no-test: <module>`: a module with code has no Corral architecture test;
- `no-store: <module> (<reason>)`: the module has no store.

Never put `allowStoreCreation` in a file.

## 9. CI guard

- Add the step from `docs/configuration.md#failing-on-a-changed-store-instead` after the test step of
  the GitHub Actions job that runs the build (`ci: github-actions <file> build=yes`).
- Replace the pathspec when a module's `freeze.store.default.path` differs from the one in the step.
- For any other CI, or none, print the snippet for the person.

## 10. Check

Run `check`. It prints `[n] PASS|FAIL|UNVERIFIED <summary>` for each of its 11 checks, details
indented below, one `log:` line per build, then `result:`.

- Fix every failing line and run `check` again until no line fails. `--only <n,...>` reruns selected
  lines.
- Report an unverified line as unverified, never as passed.
- When line 4 says the store does not match the code, report it with the test it names: the person
  runs the build locally and commits the store.
- If a run was interrupted, or a line says "run clean", run `clean`. It deletes setup's temporary files
  and their compiled classes.

## 11. Report

Tell the person:

- the files changed;
- the debt frozen per rule, from the `frozen:` lines of `seed`;
- every unchecked and unverified item;
- the paths to `git add`;
- both consequences from `docs/configuration.md#ci`: a dependency bump that adds rules, and a fix for
  recorded debt, each need a local build and a store commit.

Nothing is committed.

## Never

- Write to `CLAUDE.md`, `AGENTS.md` or any instructions file.
- Set `corral.ignore-patterns.fail=false`.
- Hand-edit the store.
- Commit.
