package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginManifestTest {

    private static final Path PLUGIN_JSON = Path.of("..", "plugins", "corral", ".claude-plugin", "plugin.json");
    private static final Path MARKETPLACE = Path.of("..", ".claude-plugin", "marketplace.json");
    private static final Path SKILL = Path.of("..", "plugins", "corral", "skills", "setup", "SKILL.md");

    private static final String VERSION = System.getProperty("corral.version");

    @Test
    void pluginJsonVersionIsTheProjectVersion() throws IOException {
        Matcher version = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"")
                .matcher(Files.readString(PLUGIN_JSON));

        assertThat(version.find()).isTrue();
        assertThat(version.group(1)).isEqualTo(VERSION);
    }

    @Test
    void versionCommandPrintsTheVersionAndDocsUrl() {
        SetupProgram.Result result = SetupProgram.run("version");

        assertThat(result.exitCode()).isZero();
        assertThat(result.lines()).containsExactly("version: " + VERSION, "docs: " + expectedDocs(VERSION));
    }

    @Test
    void programLaunchesAsASingleSourceFile(@TempDir Path workDir) {
        SetupProgram.Result result = SetupProgram.runProcess(workDir, Map.of(), "version");

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).startsWith("version: ");
    }

    @Test
    void unknownCommandPrintsUsageAndExitsWith2() {
        SetupProgram.Result result = SetupProgram.run("frobnicate");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("usage:");
    }

    @Test
    void marketplaceEntryPinsAPluginTagWhenPresent() throws IOException {
        assumeTrue(Files.exists(MARKETPLACE));

        String marketplace = Files.readString(MARKETPLACE);

        assertThat(marketplace)
                .contains("git-subdir", "plugins/corral", "https://github.com/MilczekT1/Corral.git")
                .containsPattern("\"ref\"\\s*:\\s*\"plugin-v\\d+\\.\\d+\\.\\d+\"")
                .doesNotContain("./plugins/corral");
    }

    @Test
    void skillFrontmatterNamesTheSetupSkill() throws IOException {
        assertThat(Files.readString(SKILL)).startsWith("---\nname: setup\ndescription: Use when ");
    }

    @Test
    void skillTextIsToolNeutral() throws IOException {
        assertThat(Files.readString(SKILL))
                .doesNotContain("AskUserQuestion", "TodoWrite", "Bash tool", "Read tool", "Edit tool");
    }

    private static String expectedDocs(String version) {
        String base = "https://github.com/MilczekT1/Corral/blob/";
        return version.endsWith("-SNAPSHOT") ? base + "main/" : base + "v" + version + "/";
    }
}
