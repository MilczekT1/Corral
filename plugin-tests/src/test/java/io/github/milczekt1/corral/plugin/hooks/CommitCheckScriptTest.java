package io.github.milczekt1.corral.plugin.hooks;

import static io.github.milczekt1.corral.plugin.hooks.CommitCheckTest.CORRAL_POM;
import static io.github.milczekt1.corral.plugin.hooks.CommitCheckTest.input;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.call;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.type;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommitCheckScriptTest {

    @TempDir
    Path dir;

    private TempRepo repo;

    @BeforeEach
    void createRepoWithAnExclusionStaged() {
        repo = TempRepo.create(dir.resolve("repo"))
                .write("pom.xml", CORRAL_POM).add(".").commit("base")
                .write("core/src/test/resources/corral.properties", "corral.exclude.corral.logging.no-system-err=x\n")
                .add(".");
    }

    /** A PATH holding only the tools the script needs, plus a {@code java} that records being started. */
    private Path toolsWithRecordingJava(Path marker) throws IOException {
        Path tools = Files.createDirectories(dir.resolve("tools"));
        for (String tool : List.of("bash", "cat", "dirname", "touch")) {
            Files.createSymbolicLink(tools.resolve(tool), which(tool));
        }
        Path java = tools.resolve("java");
        Files.writeString(java, "#!" + which("bash") + "\n" + which("touch") + " " + marker + "\n");
        assertThat(java.toFile().setExecutable(true)).isTrue();
        return tools;
    }

    private static Path which(String tool) {
        return Arrays.stream(System.getenv("PATH").split(File.pathSeparator))
                .map(entry -> Path.of(entry, tool))
                .filter(Files::isExecutable)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(tool + " not on the PATH"));
    }

    @Test
    void nonCommitInputExitsWithoutJava() throws IOException {
        Path marker = dir.resolve("java-started");
        Path tools = toolsWithRecordingJava(marker);

        HookProgram.Result result = HookProgram.runScript(repo.root(), Map.of("PATH", tools.toString()),
                input(repo.root(), "git status", "default"));

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout()).isEmpty();
        assertThat(marker).doesNotExist();
    }

    @Test
    void commitInputStartsJava() throws IOException {
        Path marker = dir.resolve("java-started");
        Path tools = toolsWithRecordingJava(marker);

        HookProgram.runScript(repo.root(), Map.of("PATH", tools.toString()), input(repo.root(), "git commit -m x", "default"));

        assertThat(marker).exists();
    }

    @Test
    void descriptionMentioningCommitsDoesNotStartJava() throws IOException {
        Path marker = dir.resolve("java-started");
        Path tools = toolsWithRecordingJava(marker);
        String input = input(repo.root(), "git log --oneline -5", "default").replace("\"Commit\"", "\"Show recent commits\"");

        HookProgram.runScript(repo.root(), Map.of("PATH", tools.toString()), input);

        assertThat(marker).doesNotExist();
    }

    @Test
    void cwdNamedGitDoesNotStartJava() throws IOException {
        Path marker = dir.resolve("java-started");
        Path tools = toolsWithRecordingJava(marker);

        HookProgram.runScript(repo.root(), Map.of("PATH", tools.toString()),
                input(dir.resolve("git-commit-tools"), "echo commit", "default"));

        assertThat(marker).doesNotExist();
    }

    @Test
    void scriptIsCheckedOutWithLfEverywhere() {
        String attributes = new TempRepo(Path.of("..").toAbsolutePath().normalize())
                .git("check-attr", "eol", "--", "plugins/corral/hooks/commit-check.sh");

        assertThat(attributes).contains("eol: lf");
    }

    @Test
    void hookCommandFailsOpenWhenTheScriptCannotRun() throws IOException {
        Path root = Files.createDirectories(dir.resolve("plugin/hooks")).getParent();
        String crlf = Files.readString(HookProgram.HOOKS.resolve("commit-check.sh")).replace("\n", "\r\n");
        Files.writeString(root.resolve("hooks/commit-check.sh"), crlf);
        Map<?, ?> config = (Map<?, ?>) call(type("Json"), "parse", Files.readString(HookProgram.HOOKS.resolve("hooks.json")));
        Map<?, ?> preToolUse = (Map<?, ?>) ((List<?>) ((Map<?, ?>) config.get("hooks")).get("PreToolUse")).get(0);
        String command = (String) ((Map<?, ?>) ((List<?>) preToolUse.get("hooks")).get(0)).get("command");

        HookProgram.Result result = HookProgram.runShell(repo.root(), Map.of("CLAUDE_PLUGIN_ROOT", root.toString()), command,
                input(repo.root(), "ls -la", "default"));

        assertThat(result.exitCode()).isZero();
    }

    @Test
    void missingJavaFailsOpen() throws IOException {
        Path tools = Files.createDirectories(dir.resolve("no-java"));
        for (String tool : List.of("bash", "cat", "dirname")) {
            Files.createSymbolicLink(tools.resolve(tool), which(tool));
        }

        HookProgram.Result result = HookProgram.runScript(repo.root(), Map.of("PATH", tools.toString()),
                input(repo.root(), "git commit -m x", "default"));

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout()).isEmpty();
    }

    @Test
    void commitWithFindingPrintsAsk() {
        String path = Path.of(System.getProperty("java.home"), "bin") + File.pathSeparator + System.getenv("PATH");

        HookProgram.Result result = HookProgram.runScript(repo.root(), Map.of("PATH", path),
                input(repo.root(), "git commit -m x", "default"));

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout()).contains("\"permissionDecision\":\"ask\"").contains("corral.exclude.");
    }

    @Test
    void hooksJsonRunsTheScript() throws IOException {
        Map<?, ?> config = (Map<?, ?>) call(type("Json"), "parse", Files.readString(HookProgram.HOOKS.resolve("hooks.json")));
        Map<?, ?> preToolUse = (Map<?, ?>) ((List<?>) ((Map<?, ?>) config.get("hooks")).get("PreToolUse")).get(0);
        Map<?, ?> hook = (Map<?, ?>) ((List<?>) preToolUse.get("hooks")).get(0);

        assertThat(preToolUse.get("matcher")).isEqualTo("Bash");
        assertThat(hook.get("type")).isEqualTo("command");
        assertThat((String) hook.get("command")).isEqualTo("bash \"${CLAUDE_PLUGIN_ROOT}/hooks/commit-check.sh\" || true");
        assertThat(hook.get("timeout")).isEqualTo(60.0);
    }
}
