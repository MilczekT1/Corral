# Corral plugin

This plugin helps an agent adopt Corral's ArchUnit rules in a Maven or Gradle repository and then prove
that the setup enforces them. Its `setup` skill drives a single-file Java program, `CorralSetup.java`,
which inspects the repository, writes the architecture tests and configuration, and checks the result.

How to install the plugin and run the skill is described in the plugin section of the
[root README](../../README.md).

The plugin's version is the Corral version: `plugin.json`, `CorralSetup.VERSION` and the Maven
version always carry the same number.
