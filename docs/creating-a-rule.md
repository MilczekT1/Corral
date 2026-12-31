# Creating a rule

Rules are an **SDK** feature. Depend on `corral-sdk` and you can build a catalog for your own
company in exactly the way Corral builds its own — you do not have to adopt Corral's rules, or any
of them.

This guide is the contract. Corral's catalog is just one instance of it; the extra steps that apply
only there are at the bottom.

> Working with a coding agent? The Corral plugin's `enforce` skill walks these steps for a team's rule: see [Using Corral with a coding agent](../README.md#using-corral-with-a-coding-agent).

## 1. Choose an id

`<vendor>.<whatever-you-like>` — pick a vendor segment you own (`acme`, `corral`, …) so your ids can
never collide with a catalog you also consume.

The SDK enforces **shape only**: the id pattern, ≤ 72 characters, ≤ 4 dot-separated segments. It
deliberately does not police your vocabulary — that is yours to decide. Corral's own taxonomy is a
test in `corral-rules`, not a rule in the SDK.

The id is the freeze-store key, so treat it as permanent: see [retiring a
rule](retiring-a-rule.md).

## 2. Write the rule class

A `final class implements DocumentedRule` with a private constructor. **Field order is
load-bearing:**

```java
static final RuleDoc DOC = RuleDoc.builder().id("acme.no-stdout-in-services")...build();
static final ArchRule DEFINITION = noClasses()...;      // raw, package-private

@ArchTest
public static final ArchRule rule = new NoStdoutInServicesRule().guard();   // last
```

`guard()` registers the doc, renames the rule to the id, checks only maintained classes (see
[Generated code](configuration.md#generated-code)), freezes it, and applies exclusions. A rule about
generated classes therefore checks nothing through `guard()`. It runs
at class init and dereferences `DOC` and `DEFINITION`, so an `@ArchTest` field declared above either
fails class initialisation.

**`DEFINITION` reads as the whole rule.** One condition per line, each under a name that says what it
checks, with ArchUnit's own predicates before custom ones. Whoever approves the rule reads this, so a
condition hidden in a helper with a vaguer name is one nobody agreed to.

### Keep the rule portable

A rule outlives the code it was written next to. Classes are renamed, endpoints are deleted, and a good
rule is copied to the next repository. Take the repository's own names out of the sentence that states
the behaviour. If the sentence still says what you want, the rule is **portable**: it can be copied to
another repository unchanged.

- **Name nothing of the repository** beyond the id's vendor segment and the rule's own package: no class,
  package, module, path, file or resource of it, in the predicate, a word list, the `RuleDoc`, a comment,
  a test name or an example. When the named code goes, its clause matches nothing and the build stays
  green.
- **Select code by what it is, not by how this repository produces it.** Use an annotation, a type or a
  modifier that any project of that kind has. A rule about HTTP endpoints selects `@RestController`
  classes and gives the same verdict whether a controller is written by hand or implements a generated
  interface.
- **Name no place the rule lets off.** The rule checks that package, class or path like any other, and
  what it finds there is frozen as debt, where the store shows it. What a predicate can leave out is a
  kind of code, told by an annotation, a type or a modifier.
- **Take a project fact from a setting**, as [below](#reading-a-project-setting).
- **Take examples from a neutral domain** the repository does not have, such as projects, boards and
  cards. Each example uses only types declared beside it and the library the rule is about; one that
  uses the repository's classes stops compiling when they go.

If the sentence no longer says what you want, the rule is **repository-specific**, such as "nothing in
`com.acme.shop.api` depends on `com.acme.shop.db`". It names what that sentence names and nothing else
of the repository; the rest of the list still applies.

### Targeting a library you don't depend on

Most rules are about somebody else's annotation — `@Entity`, `@Disabled`, `@MockBean`. Name it as a
**fully-qualified string**, never a class literal, and take no dependency on the library:

```java
static final String DISABLED = "org.junit.jupiter.api.Disabled";
```

Consumers not inheriting the dependency is the smaller reason. The larger one is that a class
literal does not degrade — it is resolved when the field initialises, and `guard()` runs during
class init:

```text
StringOnly: initialised OK
Holder:     java.lang.NoClassDefFoundError caused by ClassNotFoundException: Missing
```

The *holder class* fails to load, not the field. On a consumer without the library, a class literal
therefore kills the rule class, which kills the `ArchTests` field naming it, which kills that whole
node of their tree. A string cannot do that, and `static final String` is a compile-time constant,
so it is inlined at every use site and the rule class need not initialise at all. An
`<optional>true</optional>` dependency is not a middle ground: it puts the type back on the compile
path and defers the failure to the machine without the jar.

**Match as weakly as the defect allows.** In descending order of robustness:

| Matching on | Needs the type to resolve? |
|---|---|
| package prefix — `dependOnClassesThat().resideInAPackage("javax.persistence..")` | no — reads a recorded name |
| fully-qualified name, annotation presence | no, provided the annotation survives to bytecode |
| assignability, meta-annotations | **yes** |

`dependOnClassesThat` already reaches annotations, superclasses, field and parameter types and
method calls, so one package check usually replaces a list. Assignability is the one to avoid:
ArchUnit resolves unimported types from the classpath (`resolveMissingDependenciesFromClassPath`,
on by default), and when the type is absent you get a stub with no hierarchy, so the check silently
returns false.

**Check the annotation survives compilation.** `@Retention(SOURCE)` annotations — every Lombok one —
are gone before a class file exists. Target what the tool *generated* instead.

**Get the set complete on day one.** The strings land in the rule description, which is the
freeze-store key, so adding one later resurfaces every consumer's recorded violations.

**Then add the library at `test` scope and build the fixture from the real types.** This is what
makes the whole approach safe rather than merely compiling: a typo in the string and a consumer who
does not use the library are otherwise indistinguishable — the rule matches nothing, the build is
green, and nothing is enforced, permanently. A real-typed fixture turns a typo into a failing test.
`corral-rules` carries `junit:junit`, `spring-test` and `mockito-core` on exactly these terms.

If even a test-scope dependency is unwanted, the fixture only has to be as faithful as the matching
is strong: against a package or name check, a stub declared under the real package is byte-identical
evidence (`javax.*` and `jakarta.*` are legal to declare; only `java.*` is sealed by the
classloader). Against assignability, only the real artifact will do. For a rule bound to a framework
major `corral-rules` does not carry, stubs are the sanctioned workaround — see
[CONTRIBUTING.md § Version-bound rules](../CONTRIBUTING.md#version-bound-rules).

### Reading a project setting

When the only thing that differs between consumers is a project fact, such as the base package, read
it from the consumer's `corral.properties` instead of hard-coding it:

```java
static final RuleDoc DOC = RuleDoc.builder()
        .id("acme.no-field-injection-in-services")
        .requiredSetting(CorralSettings.BASE_PACKAGE)
        ...
        .build();

static final ArchRule DEFINITION = noClasses()
        .that(BasePackage.resideIn(DOC, "..service.."))
        ...;
```

`corral-example`'s `ServicesMustLiveInServicePackageRule` is a worked example.

- **Declare every key you read** with `requiredSetting`. `guard()` fails the rule when a declared key
  is missing, even if the rule matches nothing and would never read the value. Reading a key you did
  not declare through `CorralSettings.setting(DOC, key)` fails the rule, naming the
  `.requiredSetting(...)` line to add. `DOC` must sit above `DEFINITION`, or `DEFINITION` reads
  `null`.
- **Never put the value in a description or a violation message.** Both are freeze-store matching
  keys: a consumer who changes the setting would see every frozen violation resurface as new.
  `BasePackage.resideIn` describes itself as "the configured base package" for this reason.
- **The failure prints it for you.** Every declared key and its value appear under
  `SETTINGS USED BY THIS RULE` on the rule's failure, outside the stored text, so HOW TO FIX can name
  the key without repeating its value. Do not declare a key whose value must stay out of build logs.
- **Values are read when the rule runs, not when its class loads.** Use the supplier from
  `CorralSettings.setting` inside a predicate or condition; calling `get()` in a static initialiser
  turns a missing key into an `ExceptionInInitializerError`.
- **A rule declaring `corral.base-package` fails when no imported class resides in it.** `guard()`
  checks this inside the freeze, because a wrong but well-formed package otherwise passes the rule
  and records its debt as resolved.

## 3. Examples and test

Cover **both** directions against the raw `DEFINITION` — the published field is frozen, so it would
seed and pass (see the traps below). Both directions is two *things*, not necessarily two classes.

Where the verdict is about a **call**, one example carries both: a method that sleeps, plus a call on
the same owner that is not a sleep. Write a second, deliberately-ignored class only when one example
cannot hold both — a rule whose verdict is about the **class** (its name, its fields) needs one,
because the first example is already a violation.

Whatever shape you pick, an over-broad predicate has to fail. A single example with a single matching
call cannot manage that: every predicate that matches too much still finds exactly that one call, and
passes.

Put the test in the **rule's own package**: `DEFINITION` is package-private, and a test anywhere
else cannot reach it without widening what the rule publishes.

The examples must not run as tests, and must not be *analysed* as tests. Those are two different
exclusions, and a nested class only escapes the first.

**Put every example in a `fixtures/` package beside the rule's test**, one top-level class each —
plain code and annotated code alike, never a `static` nested class in the test. A static analyser
reads a nested class in a test file as a test of that file, so it flags the deliberate violation
under test and asks you to delete it. Corral excludes `**/fixtures/**` from Surefire, from Failsafe
and from Sonar (`sonar.test.exclusions`); nothing excludes a nested class from analysis.
`NoJUnit4Rule` and `NoDisabledWithoutReasonRule` are that shape. Give example methods real bodies;
an empty method is a smell wherever it sits.

Never name a top-level example `*IT` outside `fixtures` — Failsafe *includes*
`**/*IT.java`, so it runs as a real integration test.

## 4. Freeze the examples into a committed store

Testing the predicate is half of it. The finding also has to reach the freeze store, under the
rule's id, in the format your consumers will read — so freeze the **published** field against a
store you commit, and assert on the files:

```java
ArchConfiguration.get().setProperty("freeze.store.default.path", "src/test/resources/archunit/frozen");
try {
    ArchRule frozen = assertInstanceOf(FreezingArchRule.class, TheRule.rule, "...")
            .persistIn(new EmptyOmittingViolationStore());
    frozen.check(EXAMPLES);
    // then read stored.rules and the <id> file back off disk and assert on them
} finally {
    ArchConfiguration.get().reset();
}
```

A committed store turns the rule's output into a reviewed artefact: reword or widen the predicate
and the extra findings **fail** the build rather than quietly joining the accepted set. It is also
why this is not the "tested the frozen field" trap below — that trap is a store with no entry for
the rule, which seeds and passes; a committed store compares.

Two things to know, both learned the hard way:

- **Hand the store over with `persistIn`, do not name it in `freeze.store`.** `FreezingArchRule`
  captures its store when the rule object is *constructed*, and the published field is constructed
  during class initialisation — at whichever test touches the rule first. Setting `freeze.store` in
  a test body races class loading: green alone, stock store in a full run. Only the *path* belongs
  on the process-wide `ArchConfiguration`, reset in a `finally`.
- **Only line numbers in `(File.java:N)` do not matter.** ArchUnit's default `ViolationLineMatcher`
  compares stored lines verbatim except for digits between `:` and `)` and digits right after a `$`
  (`Outer$1`, `lambda$run$0`). Print locations through `getSourceCodeLocation()`; `at line N` or
  `File.java:N` is compared as text, so moving code rewords the line. For the same reason a
  violation's text holds one fixed shape and only what identifies it — no optional clause, count,
  sibling member or hash-ordered list — so editing the file around it does not resurface it.
  Every line ends with `in ` plus that location; `FixtureVerdicts.assertMatch` fails one that does not.

## 5. Wire it into a group

A group is a `@UtilityClass` holding `@ArchTest ArchTests` fields. `ArchTests.in(X)` descends into
exactly those fields, so **the field is the membership** — a rule class nobody points at is never
run.

A group is adopted whole, so every rule in one runs for everybody who wires it. A rule that is sound
but that a team can reasonably decline can stand alone instead, in no group at all: consumers then
name the rule class themselves, `ArchTests.in(TheRule.class)`, which is the same field a group would
have declared. Nothing else about the rule changes — it freezes, excludes and reports identically.

## 6. Prove it actually checks something

A green rule test is not evidence. Four checks, roughly in order of how often they catch something:

- **Delete each clause of the predicate and watch a *named* test fail.** Not the suite — a specific
  test. A clause no test reacts to could be anything. This is the highest-yield check by a distance,
  because the flagged example passes either way, so nothing about a green run distinguishes a
  precise predicate from a reckless one.
- **Run the whole suite, not one test class.** ArchUnit's `ArchConfiguration` is process-wide and
  test runners reuse the JVM, so a rule that behaves in isolation can pick up another test's
  configuration in a full run. Isolation is the misleading case, not the honest one.
- **Read every test name back against what it asserts.** A name that claims more than its assertion
  does is worse than no test: it marks the gap as covered.
- **Read `RuleDoc` back against the predicate.** `why`, `howToFix` and `howNotToFix` render into the
  failure output and are acted on as fact — by people, and increasingly by agents. Where the
  anti-fix text names a dodge the predicate does not catch, say so: name where the rule's sight
  ends, and that what lies past it is still wrong but unenforced.

One shaping decision makes all four easier: **one id, one mistake**. An id is a freeze-store key, so
two problems sharing one can never be adopted, frozen or retired separately — and a predicate
covering both is harder to pin clause by clause than two predicates covering one each.

## ⚠️ Three ways to ship a rule that enforces nothing

| Mistake | Why it's silent |
|---|---|
| A **typo in a fully-qualified string**, or a library the consumer does not use | Both look identical: the predicate matches nothing. Only a fixture built from the real type tells them apart |
| Testing the **predicate** through the published field instead of `DEFINITION` | The published field is frozen. Against a store with no entry for the rule it seeds on first run and passes; the test proves nothing. Freezing it against a *committed* store, as in step 4, is a different thing and is fine |
| Consumers setting `ImportOption.DoNotIncludeTests` | Every test-scope rule passes vacuously |

Each gives you a green build and zero enforcement.

## Where a team's rules live

A team's rule goes in one of two places. Steps 1 to 3 and 5 apply to both, and step 4's committed example store is optional. Unlike step 3, a team rule keeps its must-flag and must-ignore code in separate files, one example per file: the test below and the plugin's `prove` command both judge an example by its file name. For a module rule, the examples are throwaway code: plant them once to prove the rule flags what it should and ignores the near misses, then remove them. Nothing is committed.

**A module rule** governs one module. Its class lives in that module's test sources, and only that module's architecture test wires it. `CurrentModuleLocations` scans that module's own output, so nothing else is checked. It has no committed examples. The class is scanned with the module's tests, so a predicate that matches the rule class itself records the rule as its own debt. A class literal of a forbidden type is the usual cause: name the types as strings.

**A shared rule** lives in the main sources of the rules module, a module whose main code uses ArchUnit or Corral; the plugin's `enforce` skill adds one, `architecture-rules` by default, the first time a team rule is shared. Every module that wires it gets a store entry, like any new rule. Its examples are test classes in a `fixtures` package beside its test, checked by a plain JUnit test against `DEFINITION`. Nothing scans the rules module, so the examples are never flagged.

```java
@Test
void flagsTheViolationAndIgnoresTheCleanClass() {
    JavaClasses classes = new ClassFileImporter()
            .importClasses(MustFlagExample.class, MustIgnoreExample.class);

    EvaluationResult result = NoStdoutInServicesRule.DEFINITION.evaluate(classes);

    List<String> details = result.getFailureReport().getDetails();
    assertTrue(details.stream().anyMatch(line -> line.contains("(MustFlagExample.java:")));
    assertTrue(details.stream().noneMatch(line -> line.contains("(MustIgnoreExample.java:")));
}
```

**Never put examples in an application module's test sources.** Its architecture test scans its own test output, so the deliberate violations fail it or freeze as debt.

**A shared rule that selects production classes through `TestScope` cannot have committed examples.** Every fixture compiles into test output. Prove it in a wiring module with planted code.

**Keep the fixtures out of the test run**, in the rules module's own build file and never a parent POM. In Maven, set this on both `maven-surefire-plugin` and `maven-failsafe-plugin`:

```xml
<configuration>
  <excludes>
    <exclude>**/fixtures/**</exclude>
    <exclude>**/*$*</exclude>
  </excludes>
</configuration>
```

Setting `<excludes>` replaces the plugins' default, `**/*$*`, hence the second line. In Gradle:

```kotlin
tasks.test {
    exclude("**/fixtures/**")
}
```

## In Corral's own catalog

Contributing a rule *here* adds these project-specific steps:

| | |
|---|---|
| One rule, one package | `rules/<topic>/<rule>/` in main sources, mirrored in test sources by the rule's test, plus a `fixtures/` sub-package when the examples are annotation-shaped — so everything about a rule is one directory name. `NoThreadSleepRule` and `NoJUnit4Rule` are the worked examples |
| A verdict on every fixture | Each fixture's type Javadoc opens with `MUST FLAG`, `MUST IGNORE` or `SUPPORT` (not an example), and the test calls `FixtureVerdicts.assertMatch` to check them against the report. A production-scoped rule's examples go in `fixtures/production/`, imported with `ProductionLayout.importFixtures` |
| The id follows Corral's grammar | `corral.<concern>.<slug>` — see [Rule ids](../CONTRIBUTING.md#rule-ids). Pinned by `RuleIdGrammarTest` |
| Commit the freeze store | `corral-rules/src/test/resources/archunit/frozen/<id>`, checked through `testsupport.CommittedStore.freeze`, which returns the recorded debt to assert on. Seed it once with `./mvnw test -pl corral-rules -Darchunit.freeze.store.default.allowStoreCreation=true -Darchunit.freeze.store.default.allowStoreUpdate=true`, then commit. The helper otherwise forbids store updates, so a missing entry or a stale recorded line fails loudly |
| Extend `PublishedCatalogTest.ruleDiscoveryDescendsThroughNestedGroups` | Grouped rules only — it asserts `EveryPublishedGroup`'s ids exactly, so an id change shows as a diff in review, and a standalone id listed there can never be yielded |
| Add a row to the [rules catalog](rules.md) | `RulesCatalogDocTest` checks the id set and the second column — the group, or the wiring line for a rule that ships outside one. The prose column is not checked |
| List it on a root in test sources | `EveryPublishedGroup` for a grouped rule, `EveryStandaloneRule` for one that ships without a group. That root is what the grammar, doc and id-uniqueness tests walk |

And the bar is higher: broadly applicable, objectively checkable, stable — see
[Is a rule catalog-worthy?](../CONTRIBUTING.md#is-a-rule-catalog-worthy). A rule encoding one team's
preference belongs in that team's own catalog, which is what this SDK is for.
