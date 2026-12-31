---
description: Turn a rule idea into a Corral-shaped rule proposal, written as a local file for review before /issue-proposal opens it on GitHub
argument-hint: <description of the rule you want proposed>
---

The user's rule idea: **$ARGUMENTS**

If that is empty, ask for the idea in one sentence and stop until they answer.

Your job is to turn it into a proposal that matches `.github/ISSUE_TEMPLATE/rule_proposal.yml`,
written to a local file for review. **This command never opens the issue** — the user does that
with `/issue-proposal` once they are happy with the file.

## 1 · Read the authorities before writing anything

Do not work from memory or from this file's summary of the rules — read them:

- `CONTRIBUTING.md` § *Is a rule catalog-worthy?* and § *Rule ids* — the gate and the id grammar.
- `corral-rules/src/test/java/io/github/milczekt1/corral/groups/RuleIdGrammarTest.java` — the
  enforced part of the grammar: the `corral` prefix and the polarity marker.
- `docs/creating-a-rule.md` § *Targeting a library you don't depend on* — how a predicate may name
  another library's types.
- Closed `rule proposal` issues (`gh issue list --label "rule proposal" --state closed --limit 200`)
  — ideas already turned down; do not re-propose one.
- One neighbouring proposal in the same concern (an issue, or a `corral.*.md` draft in the project
  root), as the tone and depth reference.

## 2 · Four gates, in this order — a rejection here is a useful answer

Say which gate a rejected idea failed, and offer the nearest thing that would pass.

**Gate A — is the id already taken?** Search all four places; ids are never reused:
```bash
ls corral.*.md
gh issue list --label "rule proposal" --state all --limit 200
grep -rn 'RuleDoc.builder' corral-rules*/src/main/java --include='*.java' -A2 | grep '\.id('
grep -rn 'supersededBy' corral-rules*/src/main/java --include='*.java' -B2 -A2
```
(Quote the `--include` glob: zsh expands it otherwise and grep never runs. `RETIRED_IDS` is
populated at runtime by `supersededBy` calls, so grepping those calls is how you read it statically.)

Gate A is about the id only. **Every rule is designed as if no other rule exists.** A shipped or
proposed rule with a similar or overlapping predicate does not make this one less relevant, is not
a reason to narrow, merge or reject it, and must not shape its predicate, its examples
or its placement. Judge the idea on its own merits against Gates B and C.

**Gate B — can ArchUnit see it in bytecode?** ArchUnit reads the class file. It cannot see catch
blocks, control flow, local variables, or the *values* of string arguments. A predicate that
compiles, runs and matches nothing is worse than no rule: under freezing it records zero violations
and the build stays green forever. If the idea needs any of those, reject it; do not write it up.

**Gate C — is it catalog-worthy?** Every criterion in `CONTRIBUTING.md` § *Is a rule
catalog-worthy?*, read from that file, not from this summary. Judge each honestly. One bites:

- **Stable.** A predicate's rendered text is a matching key in every consumer's freeze store, so a
  rule whose wording will need revising resurfaces old violations on upgrade, in code nobody
  touched. Configuration living inside predicate text (a package root, a word list) fails this
  gate — that is why the classic layer rules were rejected.

A convention some teams reasonably reject still passes: it ships standalone, outside any group, so
a team that rejects it simply does not wire it. A rule that encodes one team's preference is not a
rejection of the idea, only of *where it goes*: say so, and point at `corral-sdk` and the consumer's
own namespace (`acme.no-stdout-in-services` in `corral-example`).

**Gate D — is it worth adding?** Questions 1–3 and 5 of `.claude/commands/review-rule-proposal.md`
step 3 (happens, costs something, kept on, not already deprecated), read from that file. An obvious
fix is not a reason to reject: the rule's value is catching the violation, not explaining the fix.
Ask question 1 again once step 4 has settled the predicate: a narrowing that leaves out the common
case can turn a pass into a rejection.

## 3 · Derive the id, and treat it as permanent

An id becomes a file name in every consumer's committed freeze store and **is never renamed** — a
rename orphans their recorded violations and the rule silently re-seeds clean. Getting it right here
is the single highest-value part of this command.

- Shape: `corral.<concern>.<slug>`, or `corral.<concern>.<library>.<slug>`.
- Segments 2 and 3 are free-form. Reuse a segment-2 word a shipped id already uses when one fits
  (`java<N>` for an API that exists only from JDK release N); when none does, name the new word and
  say why no existing one fits.
- A library segment names the library whose *correct use* the rule asserts — not one the predicate
  merely detects.
- The slug carries a polarity marker: it starts with `no-`, or contains `-must-` read as
  `<subject>-must-<predicate>`.
- Caps enforced by `RuleDoc`: matches `^[a-z0-9]++(?:\.[a-z0-9-]++)++$`, ≤ 72 chars, ≤ 4 segments.

Check the derived id against every constraint above and state that you did.

## 4 · Settle the predicate's reach — now, not after release

The predicate's rendered text is a freeze-store key too, so widening it after release resurfaces
old violations in every consumer's build. Decide what it matches before writing anything:

- **Cover the whole defect.** When the idea lists concrete types, find their roots, then the
  subtypes of each root in *other* packages: every one the predicate would miss is a dodge
  (`java.sql.Timestamp` extends `java.util.Date`). Ban a whole package only if the rationale holds
  for every type in it. Otherwise the predicate flags sound code and fails "objectively checkable".
- **Look for sibling types with the same defect** that the idea did not name (`TimeZone` next to
  `Date`/`Calendar`). Add them now or state why not; each one added later rewords the predicate.
- **Then match as weakly as the defect allows**, in the order `docs/creating-a-rule.md` gives:
  package prefix, then fully-qualified name or annotation presence, then assignability.
- **JDK types as class literals; every other library's types as fully-qualified strings.** A class
  literal of a library type kills the rule class on a consumer without that library, and
  assignability to an absent type is silently false. A name prefix over-matches
  (`java.text.DateFormat` also matches `DateFormatSymbols`): put each near-miss type into the
  must-ignore examples. A misspelled string matches nothing, so **Examples** names the real types
  the fixture is built from.
- **Keep it portable** (`docs/creating-a-rule.md § Keep the rule portable`). A catalog rule is always
  portable: when the idea came from one repository, none of its names reach the predicate, the text or
  the examples.
- **One fixed shape per violation line.** Only the line number in `(File.java:N)` may vary between
  runs; the rest of a frozen line is compared as text. A violation's text holds only what
  identifies it — no optional clause, count, sibling member or hash-ordered list — or an edit
  elsewhere in the file resurfaces it in every consumer's build. When the sketch needs a custom
  `ArchCondition`, write its message out.
- **Say where the rule stops.** If a reader could think a neighbouring layer is banned too (a
  `TIMESTAMP` column, an annotation, a config key), say in How to fix that it is not.
- **Verify every spec or version claim** in How to fix against the spec itself ("JDBC 4.2 maps X",
  "JPA 2.2+ supports Y"). An agent acts on that text as fact.

## 5 · Write the local file

Write to `<id>.md` in the project root. It is a local review copy: never stage or commit it. If the
file already exists, stop and ask — it is someone's draft. Sections in exactly this order (the first five map 1:1 onto the issue form; the last two are
for whoever implements it):

```markdown
# <id>

|  |  |
|---|---|
| **Rule id** | `<id>` |
| **Proposed group** | `<Topic>RulesGroup` (exists / new), or standalone |
| **Module** | `corral-rules`; for a version-bound rule, say whether its fixtures need `WORKAROUND` stand-ins (`CONTRIBUTING.md § Version-bound rules`) |
| **Rule class** | `rules/<topic>/<rulepackage>/<Name>Rule.java` |
| **Effort** | S / M / L |

**In one sentence:** <what the rule forbids or requires, and why it costs something>

## Why this matters
## Example violation
## How to fix a violation
## How NOT to fix it
## Legitimate exceptions
## Catalog criteria
## Predicate sketch
## Examples
```

Effort scale:

| Effort | |
|---|---|
| **S** | one predicate from ArchUnit's fluent API; fixtures from types already on the test classpath |
| **M** | several clauses, a custom `ArchCondition`, or a new test-scope dependency |
| **L** | cross-class analysis, a version-bound rule needing `WORKAROUND` stand-ins, or a fact only a prototype can settle |

What the sections must get right:

- **Why this matters** names the concrete cost (a bug, a security hole, an outage, a failed
  upgrade) and how often the violation turns up in ordinary code.
- **Example violation** is Java in a fenced block, and it must contain *both* a `// must flag` case
  and a `// must ignore` case — the nearby code the rule must leave alone. Without the second, an
  `alwaysTrue()` predicate would satisfy the proposal. Snippets are illustrative, not compilable
  fixtures; imports and scaffolding are omitted.
- **How NOT to fix it** names the tempting dodges, because this text is printed on every failure and
  is increasingly read by an agent that acts on it as fact. If a dodge you name is one the sketched
  predicate would *not* actually catch, say so in the same sentence. A rule over test code passes
  vacuously for a consumer importing with `ImportOption.DoNotIncludeTests`; name that dodge.
- **Why, How to fix and How NOT to fix serve an agent first, a human second.** Give an agent
  everything it needs to fix the violation correctly: the cause, the replacement, the dodges to
  avoid. Then make it quick for a human to read: plain words, short sentences, a short paragraph or
  a few bullets per section. Cut what neither reader needs; never cut what the agent needs.
- **No section names, relies on or defers to another rule** — not by id, not as "covered
  elsewhere", not as an overlap note. A consumer may wire this rule alone, so its text must stand
  alone.
- **Nothing names a local or gitignored file** — not a draft, not a directory, not a file in one.
  The body becomes a public issue, and its readers cannot see local files.
- **Catalog criteria** are one `- [x]` line per checkbox in the issue template's `criteria` field,
  each with the reason it holds for *this* rule — not a restatement of the criterion.

## 6 · Hand it over for review

Show the path, the derived id and the one-sentence summary. Name anything you had to invent because
the idea did not specify it, anything you judged borderline at a gate, and what step 4 widened or
narrowed relative to the idea as given.

Then stop. Opening the issue is the user's call: `/review-rule-proposal <id>` reviews the file, and
`/issue-proposal <id>` opens the issue and deletes the local file. Do not open it yourself.
