# Corral plugin

This plugin helps an agent adopt Corral's ArchUnit rules in a Maven or Gradle repository and then prove
that the setup enforces them. Its `setup` skill drives a single-file Java program, `CorralSetup.java`,
which inspects the repository, writes the architecture tests and configuration, and checks the result.
Its `enforce` skill drives the same program to turn a team's idea into a rule of its own, proven to fire
and wired with its debt frozen, and has each proposal and rule checked by the `review-rule` agent.

How to install the plugin and run the skills is described in the plugin section of the
[root README](../../README.md).

The plugin's version is the Corral version: `plugin.json`, `CorralSetup.VERSION` and the Maven
version always carry the same number.
