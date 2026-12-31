# Corral plugin

This plugin helps an agent adopt Corral's ArchUnit rules in a Maven or Gradle repository and then prove
that the setup enforces them. Its `setup` skill drives a single-file Java program, `CorralSetup.java`,
which inspects the repository, writes the architecture tests and configuration, and checks the result.
Setup wires one rule group, `LoggingRulesGroup` unless the person picks another rule or group, so the
team sees Corral work first; more rules come later through `enforce` or the team's own agent.
Its `enforce` skill drives the same program to turn a team's idea into a rule of its own, proven to fire
and wired with its debt frozen, and has each proposal and rule checked by the `review-rule` agent. The
person approves a rule by its `DEFINITION`, shown whole, and a rule names nothing of the repository
unless the behaviour itself is about it, so it can be copied to the next one.

Its `upgrade` skill raises a repository's Corral version to the plugin's in one commit. The program
first proves the clean tree green with freeze-store writes forbidden. After the version bump, and only
the Corral and ArchUnit import, class-name and `corral.*` key edits the release's upgrade notes
require, it re-freezes the Corral architecture tests, keeps only the rule files the release changed,
deletes the entries of retired rule ids, reports each rule the release moved out of the team's
wiring, and proves the store again. When the commit holds re-frozen rules or removed entries, the
commit check below asks about it; that is expected.

Its `reduce-debt` skill pays down one rule's frozen debt, in one module or in all of them. The program
lists each rule's debt, fewest files first, and the person confirms a plan, with a reason for every
violation left frozen, before any code changes. After the fix and a local build, the program proves
that the store only lost violations, or moved them along with a renamed class, that no Corral setting
file, Corral architecture test, or Java or Kotlin file referring to ArchUnit or Corral changed, and that
the tests of every module's standard test phase pass with freeze-store writes forbidden. Tests bound to
a later phase, such as Maven Failsafe's integration tests, are not part of that proof. The
code and store changes are left uncommitted, for one commit. When it holds lines a renamed class
moved, the commit check below asks about them; that is expected.

Its `rename-rule` skill gives one of the team's own rules a new id, in one module's tests or in the
rules module. The person confirms the new id, the agent changes it in the sources, and the program
moves the rule's frozen violations and `corral.exclude` lines to the new id, unchanged. It then proves
that the stores and settings changed by the rename only, that the rule's source changed only in its id,
and that the tests of every module's standard test phase pass with freeze-store writes forbidden, with
the new id run in every module whose store holds it. When other repositories depend on the rules
module, the skill also leaves a `DeprecatedRule.supersededBy` signpost, so their builds name the new
id. The changes are left uncommitted, for one commit; the commit check below asks about the removed
store entry and any moved exclusion, and that is expected.

How to install the plugin and run the skills is described in the plugin section of the
[root README](../../README.md).

The plugin's version is the Corral version: `plugin.json`, `CorralSetup.VERSION` and the Maven
version always carry the same number.

## Hooks

The plugin's commit check runs before every Bash command Claude runs. When the command holds a
`git commit` in a repository whose build depends on Corral, it reads what that commit would record and
asks you before it goes ahead if the commit:

- adds violations to a rule the freeze store already holds;
- removes a rule's line from `stored.rules`;
- adds or extends `archunit_ignore_patterns.txt`;
- sets `freeze.refreeze`, `allowStoreCreation` or `allowStoreUpdate` to `true`, or
  `corral.ignore-patterns.fail` to `false`;
- adds a `corral.exclude.<rule-id>` line.

A newly frozen rule, paid-off debt and violations whose line numbers only moved pass without a prompt.
In bypassPermissions mode, where no prompt can appear, the commit is refused and Claude is told to leave
it to you.

Only Claude's own `git commit` is checked. Your own commits are not, and neither is work Claude throws
away before committing, such as a violation planted to prove a rule fires.

The check is skipped, and the commit goes ahead, when Windows has no Git Bash, `java` is not on the
`PATH`, the check takes longer than 60 seconds, or the commit is made some other way. The CI step that
fails when the build changes the freeze store still applies.
