---
name: enforce
description: Use when a team wants a behaviour enforced in a repository that already runs Corral, by a rule of its own or by the Corral rule that already enforces it.
---

# Corral enforce

Turn a behaviour a team wants into a Corral rule proven to fire, wired where it belongs, with today's
violations frozen as debt; or wire the catalog rule that already enforces it; or stop, when ArchUnit
cannot see it. The setup skill's program does what has one right answer; you write the rule and its
wiring, and ask the person for the decisions only they can make, unless they already gave them.

## Running the program

- Run it with Java 17 or newer:
  `java <this skill's folder>/../setup/scripts/CorralSetup.java <command> <repo>`.
- Exit codes: 0 ok; 1 a check, proof or build failed; 2 refused, with an `error:` line that says what
  is wrong and what to do; 3 `detect` must stop.
- `detect`, `rule-dry-run`, `prove`, `seed` and `check` run the project's build, which can take a long
  time. Let them finish; run them in the background if your shell has a time limit. Pass
  `--timeout <minutes>` only when the person wants builds cut off. Never run two commands at once.
- A command that runs a build prints `log: <path>`. Read that log when a line reports a failure.
- Name modules as `detect` prints them: Maven `core`, Gradle `:core`. `--modules` takes a
  comma-separated list and defaults to every module with code.
- When a command was interrupted, or a line says "run clean", run `clean`, then the command again. It
  deletes the files the program planted and their compiled classes; until then the commands refuse.

## 1. Detect

Run `version`; its `docs:` line is the plugin's docs URL. Run `detect`;
`../setup/SKILL.md` step 1 (Detect) describes its output.

- On exit 3, report every `STOP:` line with what it says would let you continue, and end. Except:
  when both Maven and Gradle files exist, ask the person which build to use and pass `--build maven`
  or `--build gradle` to every command from then on; when a stop names an interrupted run's temporary
  files, run `clean`, then `detect` again.
- `mode: setup` means Corral is not set up. Tell the person to run the `setup` skill first, and end.
- A `NOTE:` line saying a module's Corral is older or newer than this plugin's: tell the person, and
  carry on. This skill works to the repository's Corral version.

Then note:

- **The repository's Corral version**, `corral=<version>` on the `module:` lines (the oldest, when
  they differ). Its docs are at `https://github.com/MilczekT1/Corral/blob/v<version>/`, or
  `https://github.com/MilczekT1/Corral/blob/main/` for a `-SNAPSHOT`. Read `docs/rules.md` and
  `docs/creating-a-rule.md` there; when that `docs/creating-a-rule.md` has no "Keep the rule portable"
  or no "Where a team's rules live" section, read the missing one at the plugin's docs URL. Doc paths
  below are relative to the repository's docs URL.
- **The rules module** (`rules-module=yes`), if any, and the other modules with code (`code=yes`).
- **The team's rule ids and prefix:** the id of every `RuleDoc.builder()` in the sources, and every id
  in a module's `stored.rules` that does not start with `corral.`.

## 2. Hear the idea

Ask the person for the behaviour, in their words, and, when several modules have code, where it
applies: one module, some, or all.
When it comes from a line in `CLAUDE.md`, `AGENTS.md` or another instructions file, keep that line for
the report.

## 3. Gate and catalog

ArchUnit reads bytecode. It sees types, members, annotations, calls, dependencies, and which types a
try block catches. It does not see control flow, local variables, argument values, what a catch block
does, or an annotation with source retention. When the idea turns on something it cannot see, or on
runtime state or human judgement, tell the person it cannot be checked from bytecode, so it stays in
the team's instructions, and end with nothing changed.

Then look in the repository's `docs/rules.md` for a catalog rule that already enforces the idea.
`catalog` prints one tab-separated line per group or standalone rule at the plugin's version: kind,
class, the group it sits in, experimental, rule ids, then setup's own fields, then retired ids. A rule
`catalog` lists that the repository's `docs/rules.md` lacks comes with the plugin's version. Such a
rule cannot be dry-run or wired at this version: name the version that brings it and carry on to a
team rule, unless the person stops to upgrade.

When a rule fits, offer it, or its group when it sits in one; a grouped rule is never wired alone.

- **Its group, or a group that includes it, is already wired** in the modules from step 2 (the
  `corral-tests:` classes show it): the rule runs there unless the module's `corral.properties` has a
  `corral.exclude.<id>` line. If it has, show the person its reason, and before they decide, say:
  when that module's `stored.rules` already holds the id, violations added while the exclusion stood
  fail the build once it goes; `seed` will not freeze them. Removing it is the person's call, and
  counts as taking the rule. If there is no such line, say the idea is already enforced, and end.
- **Otherwise** run `rule-dry-run --rule <class> --modules <modules>` with the class from `catalog`,
  and show the hits for every rule it brings, read as in step 8.

If the person takes it, wire it unless it is wired already (step 10), update the stores with plain
`seed`, without `--rule-id` (step 11), `check` (step 13), report (step 14), and end. If not, carry
on; the proposal's Catalog field says why.

## 4. Place it

- **One module, or a single-module repository: a module rule.** It lives in that module's test
  sources, only that module's architecture test wires it, and it has no committed examples.
- **Several modules, or all: a shared rule**, in the rules module's main sources.
- **Several modules and no rules module:** offer to add one that holds only the new rule, named
  `architecture-rules` unless the person picks another name, with `corral-rules` at the repository's
  version and a test-scope dependency on it in each wiring module only; or the person narrows the rule
  to one module. Never copy one rule class into several modules.
  - **Maven:** a new module with `corral-rules` at compile scope, registered in the parent's
    `<modules>`. It is never deployed or published: set `maven.deploy.skip=true`, and skip every
    publishing plugin the parent applies, such as `skipPublishing` for `central-publishing-maven-plugin`
    or `skipNexusStagingDeployMojo` for `nexus-staging-maven-plugin`.
  - **Gradle:** a new `java-library` project with `api("io.github.milczekt1:corral-rules:<version>")`
    and `include(...)` in the settings file, and `testImplementation(project(":<name>"))` in each wiring
    module. Do not publish it; exclude it from any publishing the build applies to every project.

## 5. Propose and review

Draft the proposal in the conversation, never in a file in the repository:

| Field | Content |
|---|---|
| Id | `<vendor>.<slug>`, permanent once frozen |
| In one sentence | what the rule forbids or requires |
| Where | module rule in `<module>`, or shared rule wired by every module or by `<modules>` |
| Why | one to three sentences; the cost of the behaviour |
| How to fix | what to do instead |
| How NOT to fix | optional; the tempting dodges, each marked if the predicate does not catch it |
| Examples | Java: one must-flag class holding only the violation, and one must-ignore class per predicate clause, holding the near miss only that clause rejects |
| Definition | Java: the whole `DEFINITION`, with every constant, word list and custom predicate or condition it uses, violation messages included |
| Names from this repository | `none` for a portable rule; for a repository-specific one, each name the rule uses and the words of the behaviour that need it |
| Catalog | the catalog rule considered and why it does not fit, or none found |

- **Id:** the vendor is the team's prefix from step 1; when there is none, ask the person once. Never
  `corral.`. The id appears nowhere in the repository yet.
- **Why, How to fix and How NOT to fix** print on every failure, for the agent fixing it. Short is fine.
- **Examples:** each a whole Java file with its package and one top-level type, marked production
  (`main`) or test (`test`) code to match what the rule selects, named like no class in the module and
  not inside another example's name. A second top-level type's compiled class stays behind after the
  proof and can be frozen as debt. Dropping any predicate clause, or a predicate matching everything,
  must get a must-ignore example flagged.
- **Definition:** one condition per line, each under a name that says what it checks, so the person can
  approve the rule by reading it. Other libraries' types are fully-qualified strings, and a module rule
  names other types as fully-qualified strings too, so it does not match its own class. A custom
  violation line has one fixed shape and ends with `in ` plus `getSourceCodeLocation()`, or the proof
  cannot find the example.
- **Names from this repository:** `docs/creating-a-rule.md#keep-the-rule-portable` tells a portable rule
  from a repository-specific one and says what each may name. A name the person used only to illustrate
  the idea stays out. The id's vendor prefix and the rule's own package are no such names.

Then **check the names**: search the sentence, the definition, the failure text and the examples for the
repository's packages, modules, class names, endpoint paths and resource names. Where and Catalog are
left out: they name modules and rules on purpose. Replace every hit that Names from this repository does
not list, and walk the definition over the examples again, since a new name can change the verdict.

Then give a fresh reviewer the plugin's `agents/review-rule.md`
(`<this skill's folder>/../../agents/review-rule.md`) as its instructions: as an agent if your tool
runs agents, otherwise as a new session. If neither is possible, re-read only the proposal and that
file, and review it yourself. Give it the proposal, the repository path, the repository's docs URL and
the plugin's docs URL. Wait for its verdict before going on; never start the next step while a review
is still running. Its verdict:

- `implement`: apply any minor fixes and go to step 6.
- `revise`: apply the fixes and review again with a fresh reviewer, up to three rounds. After the
  third `revise`, stop and give the person the proposal and the open findings.
- `drop`: tell the person it cannot be checked from bytecode, as in step 3, and end.

## 6. Approval

The person approves the rule by reading its definition, so the message that asks for approval holds, in
this order:

1. The id and the rule in one sentence.
2. The Definition field, whole, in a `java` block, copied and not summarised.
3. What a name in it checks beyond what it says, what the rule misses, and what it can flag wrongly.
4. Names from this repository.
5. Where, Why, How to fix, How NOT to fix, the examples and the Catalog field.
6. The question: approve, or change what?

A proposal the person does not approve goes back to step 5. When the person gave the approval in
advance, send items 1 to 5 all the same, before step 7.

For a shared rule, ask too whether to commit its examples, and propose yes. Do not offer it for a rule
that selects production classes through `TestScope`: every fixture compiles into test output, so the
rule could never flag its committed must-flag example. Tell the person so, and that `prove` (step 9)
proves the rule instead.

## 7. Write it, unwired

Follow `docs/creating-a-rule.md` steps 1 to 3 and `docs/creating-a-rule.md#where-a-teams-rules-live`.
In the place step 4 chose, use the package of the team's existing rules; when there are none, a module
rule goes beside its module's architecture test, a shared rule beside the rules module's class, or, in a
rules module with no class yet, in the package the wiring modules' architecture tests share up to
`.architecture`, or, when they share none, a package the person names. Create the rules module now if
step 4 added one.

- A `public final class` implementing `DocumentedRule`, with a private constructor: `DOC`, then
  `DEFINITION`, then the `@ArchTest` field built with `guard()`, last. The id, the text and the
  definition as approved.
- Types named as strings, and violation lines shaped, as step 5 says of the Definition field.
- Comments, test names and fixtures included, no name of the repository beyond those approved: check the
  names in the written files as in step 5.

A shared rule with committed examples also gets, in the rules module's test sources, one top-level
class per example in a `fixtures` package beside the rule's test, and that test, in the rule's
package, asserting against the raw `DEFINITION`, never the published field, that a failure detail
contains `(<Name>.java:` for the must-flag class and for no must-ignore class. The first time the
module gets fixtures, exclude `**/fixtures/**` from its test runner in its own build file, as the doc
shows. When it lacks them, give it the JUnit Platform test dependencies, and on Gradle
`useJUnitPlatform()` on its test task, as the other modules have. Run its tests: they pass, and the
new test is among those that ran.

## 8. Real hits

Run `rule-dry-run --rule <class> --modules <wiring modules>`, with the rule's fully-qualified class
name. It wires the rule for one test run against a throwaway store, removes the wiring, and prints:

- `hits: <module> <id>=<n>`: the debt wiring it would freeze there;
- `hit: <module> <id> <violation>`: the first 10 per module and id;
- `self-hit: <module> <id> <violation>`: a hit in the rule class's own file, counted in `hits:`;
- `failed: <module> <reason>`: the trial test failed;
- `no-store: <module> (<reason>)`: the module produced no trial store.

It exits 1 on a `failed:` or `no-store:` line: fix the cause from the log and run it again. A wiring
module with no `hits:` line for the id did not run the rule under that id: check the id and `guard()`.

For a team rule, show the person the definition again, whole, in a `java` block copied from the written
files: `DEFINITION` with every constant, word list and custom predicate or condition it uses. Say what
changed since they approved it, or that nothing did. Under it, or on its own for a catalog rule, show
the counts and the hits. A `self-hit:` line, or a hit the person calls wrong, sends
the proposal back to step 5. Wire nothing until the person accepts the hits.

## 9. Prove

For a module rule, or a shared rule without committed examples. Write the approved examples to a new
temporary directory outside the repository, and run, with one `--ignore` per must-ignore example and,
for a shared rule, any wiring module:

`prove --rule <class> --id <id> --module <module> --flag main|test:<file> --ignore main|test:<file>`

It plants the examples, runs the rule, removes them, and prints `proof: PASS <id> in <module>` and
`flagged: <Name>.java <violation>` (exit 0), or `proof: FAIL <id> in <module>` with a `reason:` line
per problem and up to 10 `recorded:` lines (exit 1). On exit 2, read the `error:` line; rename an
example named like a class of the module. A FAIL goes back to step 5 when the proposal is wrong, to
step 7 when the rule does not do what it says. Delete the temporary directory.

## 10. Wire it

- **A shared rule for every module**, when every architecture test wires the rules module's class: a
  field on that class, `@ArchTest public static final ArchTests <name> = ArchTests.in(<Rule>.class);`.
- **Otherwise**, and for a module rule, the field
  `@ArchTest static final ArchTests <name> = ArchTests.in(<Rule>.class);` in each wiring module's
  architecture test.

## 11. Update the stores

Before the first `seed`, copy each wiring module's store directory, whole, to a new temporary
directory outside the repository. Then:

- **A catalog rule or group:** run plain `seed`, never with `--rule-id` or `--modules`. Modules the
  person did not name may already wire the rule, and `--rule-id` reports them as `unexpected:`.
  `seed`'s own `missing:` lines cover every catalog id the modules wire.
- **A team rule:** run `seed --rule-id <id> --modules <wiring modules>`. Besides the lines of
  `../setup/SKILL.md` step 6 (Seed), it prints:
  - `rule: <module> <id>=<n>`: the wiring module's store holds the id, with `n` violations frozen;
  - `missing: <module> <id>`: a wiring module's store lacks it, after `no-store:` when it has no
    store;
  - `unexpected: <module> <id>`: a module outside the list holds it.

  The `rule:` counts match step 8's `hits:` unless the code changed in between.

Fix the cause of every `missing:`, `unexpected:` or failure line and run `seed` again before going on.

## 12. Implementation review

This step always runs, even when the proposal review found nothing. Review as in step 5, with a fresh
reviewer, adding the written files, the output of `rule-dry-run`,
`prove` and `seed`, and the example test's result when there is one. Fix each material finding and
rerun the steps the fix affects. When a fix changes the id or what the rule matches, remove the
wiring, replace each wiring module's store directory with its copy from step 11, and go back to step
8; step 10 wires it again. Mutation runs only when the person asks; then also give the reviewer the
`prove` command you ran.

## 13. Check

Run `check` and read it as in `../setup/SKILL.md` step 8 (Check).

## 14. Report

Tell the person:

- the files changed;
- the debt frozen per module: a team rule's `rule:` lines, or the `frozen:` lines of a catalog rule's
  ids;
- for a team rule, the proof: the `proof:` line, or the example test's result;
- the paths to `git add`: the rule, the fixtures and their test, any build-file change, the wiring,
  and each wiring module's store directory from the `store:` lines, whole;
- the instructions-file line from step 2 that can go now, if there is one; removing it is the
  person's call.

Delete the store copies from step 11. Nothing is committed.

## Never

- Write to `CLAUDE.md`, `AGENTS.md` or any instructions file.
- Leave throwaway files or the proposal in the repository.
- Hand-edit a store.
- Wire a draft before the person accepts its hits.
- Put examples in an application module.
- Weaken the team's build, test or lint configuration to make a check pass.
- Commit.
