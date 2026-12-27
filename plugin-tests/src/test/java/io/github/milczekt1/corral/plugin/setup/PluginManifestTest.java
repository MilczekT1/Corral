package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class PluginManifestTest {

    private static final Path PLUGIN_JSON = Path.of("..", "plugins", "corral", ".claude-plugin", "plugin.json");
    private static final Path MARKETPLACE = Path.of("..", ".claude-plugin", "marketplace.json");
    private static final Path SETUP_SKILL = Path.of("..", "plugins", "corral", "skills", "setup", "SKILL.md");
    private static final Path ENFORCE_SKILL = Path.of("..", "plugins", "corral", "skills", "enforce", "SKILL.md");
    private static final Path UPGRADE_SKILL = Path.of("..", "plugins", "corral", "skills", "upgrade", "SKILL.md");
    private static final Path REDUCE_DEBT_SKILL =
            Path.of("..", "plugins", "corral", "skills", "reduce-debt", "SKILL.md");
    private static final Path RENAME_RULE_SKILL =
            Path.of("..", "plugins", "corral", "skills", "rename-rule", "SKILL.md");
    private static final Path AGENT = Path.of("..", "plugins", "corral", "agents", "review-rule.md");

    private static final String VERSION = System.getProperty("corral.version");

    @Test
    void pluginJsonVersionIsTheProjectVersion() throws IOException {
        Matcher version = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"")
                .matcher(Files.readString(PLUGIN_JSON));

        assertThat(version.find()).isTrue();
        assertThat(version.group(1)).isEqualTo(VERSION);
    }

    @Test
    void versionCommandPrintsTheVersionDocsUrlAndFirstEntry() {
        SetupProgram.Result result = SetupProgram.run("version");

        assertThat(result.exitCode()).isZero();
        assertThat(result.lines()).containsExactly("version: " + VERSION, "docs: " + expectedDocs(VERSION),
                "first-entry: LoggingRulesGroup");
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
        assertThat(Files.readString(SETUP_SKILL)).startsWith("---\nname: setup\ndescription: Use when ");
    }

    @Test
    void enforceSkillFrontmatterNamesTheSkill() throws IOException {
        assertThat(Files.readString(ENFORCE_SKILL)).startsWith("---\nname: enforce\ndescription: Use when ");
    }

    @Test
    void enforceSkillRunsSetupsProgram() throws IOException {
        String program = "../setup/scripts/CorralSetup.java";

        assertThat(Files.readString(ENFORCE_SKILL)).contains(program);
        assertThat(ENFORCE_SKILL.getParent().resolve(program).normalize()).isEqualTo(SetupProgram.SOURCE.normalize())
                .isRegularFile();
    }

    @Test
    void enforceSkillNamesTheReviewRuleAgentByAPathThatResolves() throws IOException {
        String agent = "../../agents/review-rule.md";

        assertThat(Files.readString(ENFORCE_SKILL)).contains(agent);
        assertThat(ENFORCE_SKILL.getParent().resolve(agent).normalize()).isEqualTo(AGENT.normalize())
                .isRegularFile();
    }

    @Test
    void enforceSkillUsesOnlyCommandsTheProgramHas() throws IOException {
        String skill = Files.readString(ENFORCE_SKILL);
        String usage = SetupProgram.run("frobnicate").output();

        for (String command : new String[] {"rule-dry-run", "prove", "--rule-id"}) {
            assertThat(skill).as("the skill names " + command).contains(command);
            assertThat(usage).as("the program's usage names " + command).contains(command);
        }
    }

    @Test
    void upgradeSkillFrontmatterNamesTheSkill() throws IOException {
        assertThat(Files.readString(UPGRADE_SKILL)).startsWith("---\nname: upgrade\ndescription: Use when ");
    }

    @Test
    void upgradeSkillRunsSetupsProgram() throws IOException {
        String program = "../setup/scripts/CorralSetup.java";

        assertThat(Files.readString(UPGRADE_SKILL)).contains(program);
        assertThat(UPGRADE_SKILL.getParent().resolve(program).normalize()).isEqualTo(SetupProgram.SOURCE.normalize())
                .isRegularFile();
    }

    @Test
    void upgradeSkillUsesOnlyCommandsTheProgramHas() throws IOException {
        String skill = Files.readString(UPGRADE_SKILL);
        String usage = SetupProgram.run("frobnicate").output();

        for (String command : new String[] {"upgrade-check", "upgrade "}) {
            assertThat(skill).as("the skill names " + command).contains(command);
            assertThat(usage).as("the program's usage names " + command).contains(command);
        }
    }

    @Test
    void reduceDebtSkillFrontmatterNamesTheSkill() throws IOException {
        assertThat(Files.readString(REDUCE_DEBT_SKILL)).startsWith("---\nname: reduce-debt\ndescription: Use when ");
    }

    @Test
    void reduceDebtSkillRunsSetupsProgram() throws IOException {
        String program = "../setup/scripts/CorralSetup.java";

        assertThat(Files.readString(REDUCE_DEBT_SKILL)).contains(program);
        assertThat(REDUCE_DEBT_SKILL.getParent().resolve(program).normalize())
                .isEqualTo(SetupProgram.SOURCE.normalize()).isRegularFile();
    }

    @Test
    void reduceDebtSkillUsesOnlyCommandsTheProgramHas() throws IOException {
        String skill = Files.readString(REDUCE_DEBT_SKILL);
        String usage = SetupProgram.run("frobnicate").output();

        for (String command : new String[] {"version", "detect", "debt-report", "debt-check", "debt-rename"}) {
            assertThat(skill).as("the skill names " + command).contains(command);
            assertThat(usage).as("the program's usage names " + command).contains(command);
        }
    }

    @Test
    void renameRuleSkillFrontmatterNamesTheSkill() throws IOException {
        assertThat(Files.readString(RENAME_RULE_SKILL)).startsWith("---\nname: rename-rule\ndescription: Use when ");
    }

    @Test
    void renameRuleSkillRunsSetupsProgram() throws IOException {
        String program = "../setup/scripts/CorralSetup.java";

        assertThat(Files.readString(RENAME_RULE_SKILL)).contains(program);
        assertThat(RENAME_RULE_SKILL.getParent().resolve(program).normalize())
                .isEqualTo(SetupProgram.SOURCE.normalize()).isRegularFile();
    }

    @Test
    void renameRuleSkillUsesOnlyCommandsTheProgramHas() throws IOException {
        String skill = Files.readString(RENAME_RULE_SKILL);
        String usage = SetupProgram.run("frobnicate").output();

        for (String command : new String[] {"version", "detect", "debt-check", "rename-rule", "rename-check"}) {
            assertThat(skill).as("the skill names " + command).contains(command);
            assertThat(usage).as("the program's usage names " + command).contains(command);
        }
    }

    @Test
    void agentFrontmatterNamesTheReviewRuleAgent() throws IOException {
        assertThat(Files.readString(AGENT)).startsWith("---\nname: review-rule\ndescription: ");
    }

    @Test
    void agentPinsNoModel() throws IOException {
        assertThat(frontmatter(AGENT)).doesNotContainPattern("(?m)^model:");
    }

    @Test
    void setupSkillNamesNoRemovedCommand() throws IOException {
        String skill = Files.readString(SETUP_SKILL);

        assertThat(skill).doesNotContainPattern("(?<!rule-)dry-run").doesNotContain("preselect");
    }

    @ParameterizedTest
    @MethodSource("instructionFiles")
    void stepReferencesIntoTheSetupSkillNameTheirHeading(Path file) throws IOException {
        String setup = Files.readString(SETUP_SKILL);
        Matcher reference = Pattern.compile("`\\.\\./setup/SKILL\\.md` steps? (\\d+)(?: \\(([^)]+)\\))?")
                .matcher(Files.readString(file));

        while (reference.find()) {
            assertThat(reference.group(2)).as(file + ": " + reference.group() + " names no heading").isNotNull();
            assertThat(setup).as(file + " refers to setup step " + reference.group(1) + " (" + reference.group(2) + ")")
                    .containsPattern("(?m)^## " + reference.group(1) + "\\. " + Pattern.quote(reference.group(2)) + "$");
        }
    }

    static Stream<Path> instructionFiles() {
        return Stream.of(SETUP_SKILL, ENFORCE_SKILL, UPGRADE_SKILL, REDUCE_DEBT_SKILL, RENAME_RULE_SKILL, AGENT);
    }

    @ParameterizedTest
    @MethodSource("instructionFiles")
    void instructionTextIsToolNeutral(Path file) throws IOException {
        assertThat(Files.readString(file))
                .doesNotContain("AskUserQuestion", "TodoWrite", "Bash tool", "Read tool", "Edit tool");
    }

    private static String frontmatter(Path file) throws IOException {
        String text = Files.readString(file);
        assertThat(text).startsWith("---\n");
        int end = text.indexOf("\n---\n", 4);
        assertThat(end).as("the line closing the frontmatter of " + file).isPositive();
        return text.substring(4, end + 1);
    }

    private static String expectedDocs(String version) {
        String base = "https://github.com/MilczekT1/Corral/blob/";
        return version.endsWith("-SNAPSHOT") ? base + "main/" : base + "v" + version + "/";
    }
}
