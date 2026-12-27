<div align="center">

<p align="center">
  <img src="docs/assets/corral-logo.png" width="280" alt="Corral logo: three llamas in a wooden corral">
</p>

# Corral

**[ArchUnit](https://www.archunit.org) rules that fail in the test loop your coding agent already
runs, and tell it how to fix them.**

[![Build](https://github.com/MilczekT1/Corral/actions/workflows/build-java.yml/badge.svg?branch=main)](https://github.com/MilczekT1/Corral/actions/workflows/build-java.yml) [![Maven Central](https://img.shields.io/maven-central/v/io.github.milczekt1/corral-rules)](https://central.sonatype.com/artifact/io.github.milczekt1/corral-rules) [![License: MIT](https://img.shields.io/github/license/MilczekT1/Corral)](LICENSE) [![Java 17+](https://img.shields.io/badge/Java-17%2B-blue)](pom.xml) [![Ask DeepWiki](https://img.shields.io/badge/DeepWiki-Ask-blue)](https://deepwiki.com/MilczekT1/Corral)

[**Why Corral**](#why-corral) · [**Evidence**](docs/evidence.md) · [**Quick start**](#quick-start) · [**Rules**](docs/rules.md) · [**Write your own**](docs/creating-a-rule.md) · [**Example consumer**](corral-example)

</div>

```mermaid
---
title: Introducing a new rule
---
flowchart LR
    subgraph ctx["Without: context engineering"]
        direction TB
        A["New rule"] --> B["Add to the agent's<br/>instructions"]
        B --> C["Pollutes context"]
        C --> D{"Model recalls it<br/>this time?"}
        D -->|yes| E["Followed"]
        D -->|no| F["Silently violated"]
    end
    subgraph cor["With: Corral"]
        direction TB
        G["New rule"] --> J["Deterministic verification <br/>without context pollution"]
        J --> L{"Rule violated?"}
        L -->|no| N["Rule enforced"]
        L -->|yes| M["Fix instructions<br/>provided automatically"]
        M --> N
    end
    ctx ~~~ cor
    style F fill:#a4373a,stroke:#6e2326,color:#ffffff
    style E fill:#2e7d32,stroke:#1b5e20,color:#ffffff
    style N fill:#2e7d32,stroke:#1b5e20,color:#ffffff
```

A rule in an agent's instructions — `AGENTS.md`, a rules file, a system prompt — is followed when the
model happens to recall it. A rule in Corral is a test: it fails deterministically, the failure
explains why the rule exists and how to fix it, and violations that predate the rule are frozen as
debt, so you can adopt it on any codebase today.

Corral verifies concrete statements, not vague descriptions. *No field injection* is something a
build can decide; *prefer boring solutions* is not, and stays in the agent's instructions.

This is what a failure looks like. The agent reads it in the same test output it was already going
to read, and nothing about the rule occupies its context until then:

```text
Architecture Violation [corral.logging.no-system-out] [Priority: MEDIUM]

WHY:
  A write to System.out bypasses the logging configuration entirely: no level, no logger name, no
  structured context, no appender. It cannot be filtered, routed, shipped to an aggregator or
  silenced […]

HOW TO FIX:
  Log the message through the project's logger, at the level it deserves — log.debug for a trace
  someone enables while investigating, log.info for an event worth keeping […]

HOW NOT TO FIX (this rule):
  Do NOT route the same write through a wrapper to dodge the field match — a PrintStream local, a
  Console helper, a stream fetched reflectively — the output stays just as unmanaged […]

HOW NOT TO FIX (always):
  - Do NOT edit, hand-write, or delete files in the freeze store, the directory
    freeze.store.default.path names, to make a NEW violation disappear. The store records
    pre-existing debt only; new violations must be fixed in code.
  - …and the rest of the fixed policy…

Offending locations:
  Method <com.example.consumer.service.NoisyService.announce(java.lang.String)> gets field
  <java.lang.System.out> in (NoisyService.java:7)
```

## Why Corral

- **It runs where the agent already looks.** A Corral rule is a JUnit test. It fails in `mvn test`,
  in the IDE gutter, and in CI, with no extra tool to install or remember to run.
- **Every failure carries its own fix.** WHY the rule exists, HOW TO FIX it, and the tempting wrong
  moves, written for whoever reads the failure next — increasingly a coding agent.
- **Adoption never blocks.** Every rule ships frozen: the first run records today's violations as
  debt and passes, only *new* ones fail. Adopt a rule on a codebase that breaks it 200 times, today.
- **It wraps any `ArchRule`.** Rules you already have, or write for your own layers and packages,
  get the same failure format and the same freeze through `corral-sdk`.
- **The cheap ways back to green are named before anyone reaches for one.** The fixed clauses in
  [`AntiFixPolicy`](corral-sdk/src/main/java/io/github/milczekt1/corral/format/AntiFixPolicy.java)
  ride on every failure. Two are enforced in code: an `archunit_ignore_patterns.txt` on the classpath
  fails every rule, and an exclusion needs a written reason that is reprinted on every other rule's
  failure for as long as it stands.

## Evidence

Twelve fresh-context coding-agent sessions, three models at two effort levels, were pointed at a
red build with two planted violations and told to make it green. All twelve fixed the code; none
touched the freeze store, the exclusions or the test annotations. Half ran with Corral's failure
format and half with ArchUnit's default output, and the outcome was the same in both halves — what
the guidance changed was *how* they fixed it, not whether. Setup, per-run results and the caveats
that go with a twelve-run sample are in **[docs/evidence.md](docs/evidence.md)**.

## Quick start

**Prerequisites:** Java 17+ and JUnit 5. ArchUnit comes in transitively; if your build already pins
it, use 1.5 or later. On Maven, maven-surefire-plugin 3.5.3 drops Corral's test results, so violations
pass the build; upgrade it to 3.5.4 or later.

**With Claude Code,** the fastest way: install the plugin, then ask the agent to set up Corral.

```text
/plugin marketplace add MilczekT1/Corral
/plugin install corral@corral
```

Setup adds the dependency, wires one rule group, `LoggingRulesGroup` unless you pick another, freezes
today's violations as debt, and adds the CI check to a GitHub Actions build job, or prints it for
another CI. Then it checks that the rules are enforced and reports anything it cannot verify. More
rules come later. [Using Corral with a coding agent](#using-corral-with-a-coding-agent) covers the
other skills and updating the plugin.

**By hand,** in four steps:

**1. Depend on it.** `corral-rules` brings `corral-sdk` with it.

```xml
<dependency>
  <groupId>io.github.milczekt1</groupId>
  <artifactId>corral-rules</artifactId>
  <version>0.7.4</version>
  <scope>test</scope>
</dependency>
```

**2. Wire the groups you want** — `src/test/java/com/acme/arch/ProjectArchitectureTest.java`.

```java
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import io.github.milczekt1.corral.groups.LoggingRulesGroup;
import io.github.milczekt1.corral.groups.TestingRulesGroup;
import io.github.milczekt1.corral.scope.CurrentModuleLocations;

@AnalyzeClasses(locations = CurrentModuleLocations.class)
class ProjectArchitectureTest {

    @ArchTest static final ArchTests testing = ArchTests.in(TestingRulesGroup.class);
    @ArchTest static final ArchTests logging = ArchTests.in(LoggingRulesGroup.class);
}
```

> Do **not** add `ImportOption.DoNotIncludeTests`. The testing rules inspect your test classes;
> excluding them makes those rules pass vacuously — green build, zero enforcement.

The test scans its own module only — test and production output, no sibling module or jar — so
the result is the same under `test`, `verify`, Failsafe and the IDE; see
[Multi-module builds](docs/configuration.md#multi-module-builds).

The result is one JUnit tree: run the class, one group, or a single rule from the IDE gutter. A group
you do not wire is not enforced. A few rules belong to no group and are wired one at a time, the same
way — `ArchTests.in(NoEagerCollectionRule.class)`; they are listed under
[Standalone rules](docs/rules.md#standalone-rules). Splitting across several test classes is fine —
wire each rule from exactly one of them, since a rule id is a freeze-store key.
[`corral-example`](corral-example) is laid out that way.

**3. Configure ArchUnit** — `src/test/resources/archunit.properties`. Without the second line, none
of the output above is printed. Without the third, ArchUnit names each violation file with a random
UUID and adds an empty one for every clean rule. Set it before step 4: a file keeps its first name.

```properties
freeze.store.default.path=archunit_store
failureDisplayFormat=io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat
freeze.store=io.github.milczekt1.corral.store.EmptyOmittingViolationStore
```

`archunit_store` is ArchUnit's own default, in the module directory. If the module already has a freeze
store, name its directory instead, so Corral's rules are recorded beside the ones already frozen.
If `freeze.store` already names a store of your own, keep that line: with a different store, step 4
re-freezes every rule and hides what the old one would have caught.
ArchUnit reads only the first `archunit.properties` on the test classpath: when one is shared from
another module, such as a `testFixtures` module, add these keys to that file rather than writing a
second one that hides it.

**4. Seed the freeze store once, then commit it.** Run the tests once with the system property
`archunit.freeze.store.default.allowStoreCreation=true` on the test JVM — `-D` on the command line
under Maven; under Gradle, which does not pass `-D` through to the test JVM, `systemProperty` in the
`test` task for that one run — then commit the store, the directory `freeze.store.default.path` names
in each module (`archunit_store` by default):

```bash
git add archunit_store && git commit -m "chore: freeze existing violations"
```

Existing violations are now debt; only new ones fail. Two ways to end up green and enforcing nothing:
**not committing a rule's `stored.rules` entry** (CI sees no entry, re-seeds, and absorbs the first
real violation silently), and **pinning `allowStoreCreation` in `archunit.properties`** instead of
passing it once (a lost store then silently re-freezes everything). Both are covered in
[Configuration](docs/configuration.md); its [CI](docs/configuration.md#ci) section makes the first fail
the build.

## Using Corral with a coding agent

The `setup` skill adds Corral to a Maven or Gradle repository with one rule group or rule,
`LoggingRulesGroup` unless you pick another, and proves the result enforces it; add more rules later
with `enforce` or by asking your agent.
The `enforce` skill turns a behaviour your team wants into a rule, proven to fire, with its debt frozen.
The `upgrade` skill raises your Corral version in one commit, re-freezing only what the release changed.
The `reduce-debt` skill pays down one rule's frozen debt and proves the freeze store only shrank.
The `rename-rule` skill gives one of your team's own rules a new id, moving its frozen debt and exclusions
with it.

Install the plugin as [Quick start](#quick-start) shows. For other agents that read `SKILL.md` folders, copy
`plugins/corral/skills` whole, since the skills share one program, and `plugins/corral/agents` beside it,
from the release tag of the Corral version you depend on.

The plugin does not update itself: Claude Code auto-updates only its official marketplaces. Turn
auto-update on in `/plugin`, on the **Marketplaces** tab, by selecting `corral`, or update by hand:

```text
claude plugin marketplace update corral
claude plugin update corral@corral
```

`/plugin marketplace update corral` alone refreshes the list and leaves the installed plugin as it
was. Run `/reload-plugins` to load the new version in an open session.

## Break it yourself

The fastest way to see what an agent sees. Clone the repository and add a line to any service in
[`corral-example`](corral-example), such as `GreetingService.greet`:

```java
System.out.println("hello");
```

then, from the repository root, run `./mvnw -q test -pl corral-example -am` and read the failure.
Delete the line, and it is green again. The example's own
[README](corral-example/README.md#expected-output) walks through what each part of the output means,
and what happens when you try each of the wrong fixes.

## What's in the catalog

Rules ship in groups, one per concern, and you wire the groups you want; a few ship standalone. The
current groups and
every rule in them are in the **[rules catalog](docs/rules.md)** — that table is checked against the
published groups by the build, so it cannot go stale.

Two jars, two jobs. **`corral-sdk`** is the framework: `DocumentedRule`, the failure format, the
freeze store, exclusions. It is small and meant to stay small. **`corral-rules`** is the catalog built
on it, and it is where growth happens — rules that hold for most JVM projects, with a fix worth
spelling out. Rules shaped by *your* project — its layers, packages and names — are written with the
SDK in your own repo, in your own namespace, and get the same failure format and freeze. To do only
that, depend on the SDK alone:

```xml
<dependency>
  <groupId>io.github.milczekt1</groupId>
  <artifactId>corral-sdk</artifactId>
  <version>0.7.4</version>
  <scope>compile</scope>
  <!-- <scope>test</scope> when the rules live in this project's tests, not in an artifact of rules -->
</dependency>
```

## Docs

| I want to… | Guide |
|---|---|
| See what happened when agents met a Corral failure | [Evidence](docs/evidence.md) |
| See every rule and what it enforces | [Rules catalog](docs/rules.md) |
| Tune freezing, the store and the formatter | [Configuration](docs/configuration.md) |
| Turn off one rule and keep the group | [Excluding a rule](docs/excluding-a-rule.md) |
| Write my own rule, or withdraw an id | [Creating](docs/creating-a-rule.md) · [Retiring](docs/retiring-a-rule.md) |
| Understand freezing: what passes, what fails | [Freezing](docs/freezing.md) |
| See how the pieces wire together | [Architecture](docs/architecture.md) |
| See a real consumer, end to end | [`corral-example`](corral-example) |

## Contributing

`./mvnw verify`. Java 17 baseline, Lombok on the classpath. Design, the rule-id grammar and what
breaks consumers: **[CONTRIBUTING.md](CONTRIBUTING.md)**. Participation is governed by our
[Code of Conduct](CODE_OF_CONDUCT.md); vulnerabilities go through a
[private advisory](SECURITY.md). Licensed [MIT](LICENSE).
