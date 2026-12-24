package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FirstEntryTest {

    private static final String FIRST_ENTRY = "first-entry: ";

    @Test
    void firstEntryIsAGroupThatNeedsNoSettingAndNoLibrary() {
        String name = SetupProgram.run("version").lines().stream().filter(line -> line.startsWith(FIRST_ENTRY))
                .map(line -> line.substring(FIRST_ENTRY.length())).findFirst().orElseThrow();

        String[] fields = SetupProgram.run("catalog").lines().stream().map(line -> line.split("\t", -1))
                .filter(line -> line[1].endsWith("." + name)).findFirst().orElseThrow();

        assertThat(fields[0]).as("kind").isEqualTo("group");
        assertThat(fields[3]).as("experimental").isEqualTo("no");
        assertThat(fields[5]).as("required settings").isEqualTo("-");
        assertThat(fields[8]).as("canary libraries").isEqualTo("-");
    }
}
