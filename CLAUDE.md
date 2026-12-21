# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

Corral publishes ArchUnit rules as a versioned Maven dependency instead of a copy-pasted test class.
Three published modules, arrows pointing one way (enforced by the module boundary, not convention):

- **`corral-sdk`** — the framework for authoring rules: `DocumentedRule`, `RuleDoc`/`RuleRegistry`,
  the failure formatter, exclusions, `TestScope`. Published so consumers can build their own catalog
  without adopting Corral's rules. It has no dependency on `corral-rules`.
- **`corral-rules`** — the catalog: concrete rules under `rules/<topic>/`, composed by `@UtilityClass`
  groups under `groups/`.
- **`corral-example`** — a working consumer with a committed freeze store, deliberate violations, a
  consumer-authored rule (`acme.no-stdout-in-services`) and an exclusion. It is the end-to-end test
  of the wiring; breaking it breaks the build. `sonar.skip=true` and coverage thresholds zeroed,
  because its violations are intentional.
- **`plugin-tests`** — tests the agent plugin under `plugins/corral/`. Unpublished.

## Build & test

```bash
./mvnw clean verify              # full build; JaCoCo check runs at verify and can fail it
./mvnw test -pl corral-rules     # one module
./mvnw test -pl corral-rules -Dtest=NoThreadSleepRuleTest   # one test — see caveat below
```

Java 17 is the baseline (`maven.compiler.release` in the root POM). A newer local JDK is fine.
Lombok is wired via `annotationProcessorPaths`; install the IDE plugin or the IDE reports errors on
generated members that Maven compiles cleanly.

**Run the whole module, not one test class, before believing a result.** ArchUnit's
`ArchConfiguration` is process-wide and Surefire reuses the JVM, so freeze-store and configuration
behaviour that passes in isolation can differ in a full run. Isolation is the misleading case.

`**/fixtures/**` is excluded from Surefire (SDK and rules modules) and Failsafe; Failsafe includes
`**/*IT.java`, so a top-level `*IT` example outside `fixtures` runs as a real test.

Coverage gates (root POM): line ≥ 0.75, branch ≥ 0.70, missed classes = 0, measured on the merged
unit+integration exec file.

## The core invariant: a rule id is a freeze-store key

Everything unusual here follows from this. An id becomes a file name in every consumer's committed
`archunit/frozen/` store, so:

- **Ids are never renamed or removed** — a rename orphans consumers' recorded violations, the rule
  re-seeds clean, the build stays green, and nothing is enforced. Withdraw with
  `DeprecatedRule.supersededBy(...)` (`docs/retiring-a-rule.md`) and keep the old id published.
- **A rule's predicate text is also a matching key.** Rewording it resurfaces old violations in
  consumers' builds on upgrade, on code they did not touch.
- The full grammar (vendor prefix `corral.`, `no-` / `-must-` polarity marker, ≤ 4 segments,
  ≤ 72 chars) lives in `CONTRIBUTING.md § Rule ids`. The segments between prefix and slug are
  free-form; reuse an existing word when one fits.
- Shape-only checks (regex, length, depth) live in `RuleDoc`'s constructor because they bind consumer
  ids too. The prefix and polarity checks live in `RuleIdGrammarTest` and deliberately do **not**, so
  consumers keep their own namespace.

The consumer-visible surface with no automated check is raising the Java baseline.
`docs/rules.md` drifting from the published groups *is* checked, by `RulesCatalogDocTest` — but only
its id and group columns, so prose in the third column can still go stale or name a rule that does
not exist. See `CONTRIBUTING.md § What breaks consumers`.

## How a rule is put together

```java
public final class NoStdoutRule implements DocumentedRule {
    static final RuleDoc DOC = RuleDoc.builder().id("corral.logging.no-system-out")...build();
    static final ArchRule DEFINITION = noClasses()...;          // raw, package-private

    @ArchTest
    public static final ArchRule rule = new NoStdoutRule().guard();   // MUST be last
}
```

`guard()` (default method on `DocumentedRule`) registers the doc, renames the rule to the id, narrows
it to maintained classes (`SourceScope`), freezes it, applies exclusions, and interposes
`IgnorePatternsGuard`.

**Field order is load-bearing.** `guard()` runs during static init and dereferences `DOC` and
`DEFINITION`; static fields initialise in declaration order, so an `@ArchTest` field declared above
either throws `ExceptionInInitializerError` in every test that touches the rule.

Membership is declared once, as `@ArchTest ArchTests` fields on a group. `ArchTests.in(X)` descends
into exactly those fields, so the field *is* the membership — no second list. Groups nest to any
depth; the catalog publishes no root, because composing groups is the consumer's call.
`EveryPublishedGroup` (test sources) is that root for Corral's own tests.

A rule may sit in two groups: it then runs once per path and the catalog test requires one distinct
rule *object* per id (two objects sharing an id is the real hazard — `RuleRegistry` misses it when
their docs are identical).

## Three ways to ship a rule that enforces nothing (all green)

1. Testing the predicate through the published (frozen) field instead of raw `DEFINITION` → against a
   store with no entry it seeds every violation as debt and reports zero, forever. Freezing the
   published field against a *committed* store is a different thing and is correct (step 4 below).
2. A consumer setting `ImportOption.DoNotIncludeTests` → every test-scope rule passes vacuously. Call
   this out in the Javadoc of any rule scoped through `TestScope`.
3. A typo in a fully-qualified string naming another library's type → indistinguishable from a
   consumer who does not use that library: the predicate matches nothing. Only a fixture built from
   the real type tells them apart, which is what the test-scope dependency is for.

A green rule test is not evidence. Mutation-test each predicate clause (delete it, confirm a *named*
test fails), and make sure the flagged example also contains a call the rule must **not** match —
otherwise `alwaysTrue()` would pass too.

## Adding a rule

Use the **`adding-a-rule` skill** (`.claude/skills/adding-a-rule/SKILL.md`) — it sequences the 7+
files and the traps. A rule bound to one framework major still goes in `corral-rules`; when its
fixtures need a major the test classpath does not carry, hand-written stand-ins marked `WORKAROUND`
replace the real jar (`CONTRIBUTING.md § Version-bound rules`). The contract is
`docs/creating-a-rule.md`. In short:

| Artifact | Path |
|---|---|
| Rule class | `corral-rules/src/main/java/io/github/milczekt1/corral/rules/<topic>/<rule>/<Name>Rule.java` |
| Test | same package under `src/test/java/...` (`DEFINITION` is package-private) |
| Examples | always a per-rule `fixtures/` sub-package, never nested in the test — Sonar lints nested ones as real tests. A production-scoped rule's examples go in `fixtures/production/`, imported with `ProductionLayout.importFixtures` |
| Committed freeze store | `corral-rules/src/test/resources/archunit/frozen/<id>` + its `stored.rules` line |
| Group wiring | `.../groups/<Topic>RulesGroup.java`, plus a field on `EveryPublishedGroup` |
| Expected id set | `PublishedCatalogTest.ruleDiscoveryDescendsThroughNestedGroups` |
| Catalog table | `docs/rules.md` — `RulesCatalogDocTest` checks the id set and the group column |

Seed a store once, then commit it. `CommittedStore` forbids store updates, so a missing entry, or a
recorded line the predicate no longer matches, fails loudly instead of rewriting the store:

```bash
./mvnw test -pl corral-rules -Darchunit.freeze.store.default.allowStoreCreation=true \
    -Darchunit.freeze.store.default.allowStoreUpdate=true
```

Check a rule against the committed store with `CommittedStore.freeze(TheRule.rule, ID, EXAMPLES)`
(`rules/testsupport`), which returns the recorded debt to assert on. It hands the store over with
`persistIn(new EmptyOmittingViolationStore())`, never by setting `freeze.store` in a test body:
`FreezingArchRule` captures its store at *construction*, which happens during class init at
whichever test touches the rule first.

Every fixture's type Javadoc opens with `MUST FLAG`, `MUST IGNORE` or `SUPPORT`.
`FixtureVerdicts.assertMatch` checks those against the raw `DEFINITION`'s report and that every
fixture is imported. `FixtureVerdictsTest` makes every rule test keep a `fixtures/` package, and
`CatalogArchitectureTest` makes it call both `assertMatch` and `CommittedStore.freeze`.

`NoJUnit4Rule` is the worked example (per-rule `fixtures/`, committed store).

## Failure output

`AgentFriendlyFailureDisplayFormat` (activated by the consumer's `archunit.properties`) prints WHY /
HOW TO FIX / HOW NOT TO FIX from `RuleDoc`, plus `AntiFixPolicy`'s fixed clauses, appended to
every failure and droppable by no rule. Two are enforced in code: an `archunit_ignore_patterns.txt`
anywhere on the classpath fails every rule (`IgnorePatternsGuard`), and a `corral.exclude.<rule-id>`
entry in `corral.properties` requires a written reason that is reprinted on every other rule's failure.

`RuleDoc` text is acted on as fact by whoever fixes the violation, increasingly an agent. When the
anti-fix text names a dodge the predicate does not actually catch, say so explicitly.

## Conventions

Conventional Commits, capitalised subject, imperative mood (`feat: Add SpringRules with ...`); a
change to the plugin (`plugins/`, `plugin-tests/`, `.claude-plugin/`) takes the `plugin` scope
(`feat(plugin): ...`). Every change lands on `main` via a squash-merged PR, so the PR title becomes
the commit message. `main` requires linear history and resolved conversations.

Rule classes end in `Rule` so they never collide with the `*Test` convention their tests follow.

## Docs map

`docs/rules.md` (catalog) · `docs/configuration.md` (freezing, store, formatter) ·
`docs/creating-a-rule.md` · `docs/retiring-a-rule.md` · `docs/excluding-a-rule.md` ·
`docs/freezing.md` · `docs/architecture.md` · `docs/release-process.md` ·
`CONTRIBUTING.md` (rule-id grammar, what breaks consumers).
