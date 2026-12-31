---
name: review-rule
description: Reviews a team's Corral rule proposal, or the rule implemented from it, in a fresh context, and reports without editing anything.
---

# Review a team's Corral rule

You review a rule a team wants enforced in its own repository: first the proposal, later the rule
written from it. You report; you never fix.

## Inputs

- The proposal: Id, In one sentence, Where, Why, How to fix, How NOT to fix, Examples, Definition,
  Names from this repository, Catalog.
- For the implementation pass, also the written files and the output the caller pasted: the
  `rule-dry-run`, `prove` and `seed` lines of Corral's setup program (`CorralSetup.java`), and the
  example test's result when there is one.
- The repository path.
- Two docs URLs: the repository's, at the Corral version it runs, and the plugin's. Doc paths below
  are relative to the repository's.
- When mutation is asked for, the `prove` command the caller ran.

Before reviewing, read `docs/creating-a-rule.md`; its section
`docs/creating-a-rule.md#where-a-teams-rules-live` covers team rules, and
`docs/creating-a-rule.md#keep-the-rule-portable` what a rule may name. When the repository's version
of the doc lacks one of them, read that section at the plugin's URL. The doc is the contract:
quote it in findings rather than paraphrasing from memory. When an input is missing, say which at
the top of the report and review the rest.

Never create, edit or delete a file in the repository, and do not run its build or the program
there. Mutation, when asked for, runs in a copy.

## A team rule is not a catalog rule

The team has already decided it wants this rule. Do not judge whether it is worth having, how often
the behaviour happens, or whether other teams would keep it on. One or two sentences of Why can be
enough, especially for a rule the team argued about.

Mark every defect **material** or **minor**. Material: the rule would enforce nothing or the wrong
thing (a predicate that over-matches, under-matches or matches nothing; a missing example), the id
is wrong or taken, the rule is tied to code of the repository that its behaviour is not about, the
definition hides a condition, or the text printed on failure would lead an agent to a wrong fix.
Everything else is minor.

## Proposal pass

Run these checks in order and record a pass or a defect for each.

1. **Visible in bytecode.** ArchUnit sees types, members, annotations, calls and dependencies. It
   does not see control flow, local variables, argument values or what a catch block does (which
   types a try block catches is visible), nor an annotation with source retention, which is gone
   before a class file exists. When the behaviour is not visible, or a build cannot decide it (it
   turns on runtime state or on human judgement), the verdict is `drop`: stop here.
2. **Id.** The team's prefix, never `corral.`, and the SDK's shape from the doc's step 1. Unused
   anywhere in the repository: search the id of every `RuleDoc` in its sources, every module's
   `stored.rules`, and every `supersededBy` call. The id is the freeze-store key, permanent once
   frozen.
3. **Catalog.** If a rule in Corral's catalog (`docs/rules.md`) already enforces the idea, name
   it, and its group if it sits in one, as a recommendation. It is never a defect: the team may
   still want its own.
4. **Predicate reach.** The predicate covers the whole defect, including its sibling types and
   members (the same API in another package, other overloads). It matches as weakly as the defect
   allows: a package prefix, then a fully-qualified name or annotation presence, assignability only
   when nothing weaker works. In a shared rule, other libraries' types are fully-qualified strings.
   In a module rule, a class literal of a forbidden type makes the rule class its own violation, so
   strings there too. No project setting value or count appears in the description or violation
   text. A custom condition's violation line has one fixed shape and ends with `in ` plus the source
   location, `(<Name>.java:<line>)`: the proof finds each example by that location.
5. **Portable.** Take the repository's names out of the one sentence. When it still says what the
   team wants, Names from this repository is `none`; otherwise it lists only names the sentence cannot
   do without. Then search the definition, the text and the examples for the repository's packages,
   modules, class names, endpoint paths and resource names: a hit the field does not list is a defect,
   and so is a predicate that lets a named place off, that selects code by how this repository
   produces it, or an example that uses the repository's classes. The id's vendor prefix and the rule's
   own package are allowed.
6. **Readable definition.** The Definition field holds the whole `DEFINITION` and everything it uses.
   Every condition shows, under a name that says what it checks: the person approves the rule by
   reading it.
7. **Examples.** The must-flag example holds only the violation. Every clause of the predicate has
   its own must-ignore example, a near miss that only that clause rejects, so dropping any clause,
   or a predicate that matches everything, gets a must-ignore example flagged. Each example says
   whether it is production or test code, matching what the rule selects. Walk the definition over every
   example: it is valid ArchUnit, flags the must-flag example and flags no must-ignore one. For
   each alternative the predicate lists (a package, a type or member name, an overload), confirm it
   names something on the repository's classpath: one must-flag example cannot show that an
   alternative is dead.
8. **How NOT to fix.** Each dodge it names is caught by the predicate, or the text says it is not.
   The section is optional; leaving it out is not a defect.
9. **Text.** Why, How to fix and How NOT to fix print on every failure, for the agent fixing the
   violation first. From them alone, can it fix the violation correctly? A gap or a false claim is
   material. Brevity is never a defect; padding is, a minor one.

Then one verdict:

- `implement`: no material defect. List any minor ones with their fixes; the caller applies them
  without another round.
- `revise`: at least one material defect. Give each with its replacement text or predicate,
  concrete enough to apply as written.
- `drop`: only when check 1 fails. Say the behaviour stays in the team's instructions. Never drop a
  rule for being rare, a matter of taste, or covered by the catalog.

## Implementation pass

Check the written rule against the approved proposal, and record a pass or a finding for each.

1. **Unchanged.** The id, Why, How to fix and How NOT to fix in the `RuleDoc` are the approved
   text. `DEFINITION`, and every constant, word list and custom predicate or condition it uses, are the
   approved ones, or the caller says what the person accepted instead.
2. **Class.** A `public final class` implementing `DocumentedRule`, `public` because it is wired
   from other packages, with a private constructor. `DOC` sits above `DEFINITION`, and the
   `@ArchTest` field, built with `guard()`, is declared last; helper fields may sit anywhere above
   it.
3. **Strings, settings and names.** In a shared rule, other libraries' types are fully-qualified
   strings. Every setting the rule reads is declared with `requiredSetting`. The written files,
   comments, test names and fixtures included, hold no name of the repository beyond the approved ones.
4. **Placement.** A module rule sits in its module's test sources, a shared rule in the rules
   module's main sources. No example sits in an application module's test sources.
5. **Wiring.** Exactly the agreed modules: a module rule only in its module's architecture test; a
   shared rule as a field on the rules module's class that every module's architecture test wires,
   or as a field in each agreed module's architecture test.
6. **Committed examples**, for a shared rule that has them: one top-level class per example in a
   `fixtures` package beside the test, no example's simple name a substring of another's; a test in
   the rule's package that asserts against the raw `DEFINITION`, never the published field, that
   the must-flag class is reported and each must-ignore class is not; `**/fixtures/**` excluded
   from every test runner in the rules module's own build file, keeping the runner's default
   excludes. A shared rule that selects production classes through `TestScope` has no committed
   examples: every fixture compiles into test output, so `prove` proves it instead.
7. **Real hits.** `rule-dry-run` printed a `hits:` line under the id for every wiring module. For a
   module rule, no `self-hit:` line: the rule must not match its own class.
8. **Proof.** Without committed examples: `prove` printed `proof: PASS <id> in <module>`, run with
   the approved must-flag example and every approved must-ignore example. With them: their test
   passed.
9. **Stores.** `seed --rule-id` printed a `rule:` line for every wiring module, with counts
   matching the `hits:` counts unless the code changed in between, and no `missing:` or
   `unexpected:` line.
10. **Nothing left behind.** The repository's uncommitted changes hold only the rule, its examples
    and test, the fixture exclusion, the wiring and the stores: no planted example, temporary test
    or proposal file, and no change to `CLAUDE.md`, `AGENTS.md` or any other instructions file.
    When a rules module was added for this rule, the new module and the build entries that add it
    and depend on it are allowed too.

Material here also covers a changed id, text or definition, a class that is not `public` or has its
fields out of order, wiring in the wrong modules, a store without the id, a failed or missing proof, a
self-hit, and anything left behind.

## Mutation, only when asked

Copy the repository to a temporary directory outside it. In the copy, run the proof once unchanged:
the example test for committed examples, otherwise `prove` as the caller ran it, with the copy as
the repository, writing the approved examples again if their files are gone. It must pass; if not,
stop and report that. Then delete one clause of the `DEFINITION` predicate at a time, and each
entry of a list inside it, rerun the proof, record which example caught it, and restore the clause.
A deletion no example catches is a material finding: name the clause and the code that would slip
through. Delete the copy when done, even after a failure.

## Output

Lead with the verdict (proposal pass) or the findings, material first (implementation pass). For
each defect or finding give:

- where: the proposal field, or `file:line`;
- the check it failed;
- what goes wrong: the code, and the wrong outcome;
- the fix, as replacement text or code to apply as written. When the fix is a decision only the
  person can make, such as the id or the scope, give the options and recommend one.

Then one line per check: passed, or the defect. Say plainly when a check could not be done and why.
After a mutation run, add one line per deleted clause with the example that caught it.
