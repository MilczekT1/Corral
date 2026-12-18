package io.github.milczekt1.corral.plugin.hooks;

import static io.github.milczekt1.corral.plugin.hooks.HookProgram.call;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.type;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommitCheckTest {

    static final String CORRAL_POM = "<project><dependencies><dependency><groupId>io.github.milczekt1</groupId>"
            + "<artifactId>corral-rules</artifactId></dependency></dependencies></project>\n";
    private static final String PLAIN_POM = "<project><dependencies><dependency><groupId>com.tngtech.archunit"
            + "</groupId><artifactId>archunit-junit5</artifactId></dependency></dependencies></project>\n";
    static final String STORE = "core/src/test/resources/archunit_store";
    static final String RULE = "corral.logging.no-system-out";
    private static final String CLEAN_RULE = "corral.test.class-names-must-end-with-test-or-it";
    static final String V1 = "Method <com.acme.B.run()> calls method <java.io.PrintStream.println()> in (B.java:7)";
    private static final String V2 = "Method <com.acme.C.run()> calls method <java.io.PrintStream.println()> in (C.java:9)";
    private static final String STOCK_KEY = "classes should not call System.out";
    private static final String STOCK_STORE = "legacy/src/test/resources/archunit_store";

    @TempDir
    Path dir;

    private TempRepo repo;

    @BeforeEach
    void createCorralRepo() {
        repo = TempRepo.create(dir)
                .write("pom.xml", CORRAL_POM)
                .write(STORE + "/stored.rules", RULE + "=" + RULE + "\n" + CLEAN_RULE + "=" + CLEAN_RULE + "\n")
                .write(STORE + "/" + RULE, V1 + "\n")
                .add(".")
                .commit("base");
    }

    static String input(Path cwd, String command, String mode) {
        return "{\"session_id\":\"s\",\"cwd\":" + quote(cwd.toString()) + ",\"permission_mode\":" + quote(mode)
                + ",\"hook_event_name\":\"PreToolUse\",\"tool_name\":\"Bash\",\"tool_input\":{\"command\":"
                + quote(command) + ",\"description\":\"Commit\"}}";
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    private static String run(String input, String... gitExecutable) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
            Object exit = gitExecutable.length == 0
                    ? call(type("CommitCheck"), "run", input, out)
                    : call(type("CommitCheck"), "run", input, out, gitExecutable[0]);
            assertThat(exit).isEqualTo(0);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }

    private String check(String command) {
        return run(input(repo.root(), command, "default"));
    }

    private static String reason(String output) {
        Map<?, ?> answer = (Map<?, ?>) call(type("Json"), "parse", output);
        return (String) ((Map<?, ?>) answer.get("hookSpecificOutput")).get("permissionDecisionReason");
    }

    private static void assertAsks(String output, String finding) {
        assertThat(output).contains("\"permissionDecision\":\"ask\"");
        assertThat(reason(output)).contains(finding);
    }

    private void addViolation() {
        repo.write(STORE + "/" + RULE, V1 + "\n" + V2 + "\n").add(STORE);
    }

    @Test
    void violationAddedToFrozenRuleAsks() {
        addViolation();

        assertAsks(check("git commit -m x"), STORE + ": 1 violation added to " + RULE);
    }

    @Test
    void storedRulesEntryRemovedAsks() {
        repo.write(STORE + "/stored.rules", RULE + "=" + RULE + "\n").add(STORE);

        assertAsks(check("git commit -m x"), "stored.rules entry removed for " + CLEAN_RULE);
    }

    @Test
    void stockStoreReseedAsks() {
        String key = STOCK_KEY.replace(" ", "\\ ");
        repo.write(STOCK_STORE + "/stored.rules", "#Wed Dec 17\n" + key + "=uuid-1\n")
                .write(STOCK_STORE + "/uuid-1", V1 + "\n").add(".").commit("legacy store");
        repo.git("rm", "-q", STOCK_STORE + "/uuid-1");
        repo.write(STOCK_STORE + "/stored.rules", "#Thu Dec 18\n" + key + "=uuid-2\n")
                .write(STOCK_STORE + "/uuid-2", V1 + "\n" + V2 + "\n").add(STOCK_STORE);

        assertAsks(check("git commit -m x"), STOCK_STORE + ": 1 violation added to " + STOCK_KEY);
    }

    @Test
    void exclusionAsks() {
        repo.write("core/src/test/resources/corral.properties", "corral.exclude.corral.logging.no-system-err=x\n")
                .add(".");

        assertAsks(check("git commit -m x"), "adds corral.exclude.corral.logging.no-system-err=x");
    }

    @Test
    void refreezeInArchunitPropertiesAsks() {
        repo.write("core/src/test/resources/archunit.properties", "freeze.refreeze=true\n").add(".");

        assertAsks(check("git commit -m x"), "adds freeze.refreeze=true");
    }

    @Test
    void storeCreationInWorkflowAsks() {
        repo.write(".github/workflows/build.yml",
                "run: ./mvnw verify -Darchunit.freeze.store.default.allowStoreCreation=true\n").add(".");

        assertAsks(check("git commit -m x"), "allowStoreCreation=true");
    }

    @Test
    void ignorePatternsFileAsks() {
        repo.write("core/src/test/resources/archunit_ignore_patterns.txt", ".*Foo.*\n").add(".");

        assertAsks(check("git commit -m x"), "adds ignore patterns");
    }

    @Test
    void allPicksUpUnstagedStoreChange() {
        repo.write(STORE + "/" + RULE, V1 + "\n" + V2 + "\n");

        assertAsks(check("git commit -am x"), "1 violation added to " + RULE);
    }

    @Test
    void amendAsks() {
        repo.write("README.md", "r\n").add("README.md").commit("second");
        addViolation();

        assertAsks(check("git commit --amend --no-edit"), "1 violation added to " + RULE);
    }

    @Test
    void dashCAsks(@TempDir Path elsewhere) {
        addViolation();

        assertAsks(run(input(elsewhere, "git -C " + repo.root() + " commit -m x", "default")),
                "1 violation added to " + RULE);
    }

    @Test
    void chainedCommandAsks() {
        addViolation();

        assertAsks(check("./mvnw -q test && git commit -m x"), "1 violation added to " + RULE);
    }

    @Test
    void newlyFrozenRuleIsSilent() {
        repo.write(STORE + "/stored.rules", RULE + "=" + RULE + "\n" + CLEAN_RULE + "=" + CLEAN_RULE
                        + "\ncorral.new.rule=corral.new.rule\n")
                .write(STORE + "/corral.new.rule", V1 + "\n" + V2 + "\n").add(STORE);

        assertThat(check("git commit -m x")).isEmpty();
    }

    @Test
    void debtPaidIsSilent() {
        repo.git("rm", "-q", STORE + "/" + RULE);

        assertThat(check("git commit -m x")).isEmpty();
    }

    @Test
    void movedLineNumberIsSilent() {
        repo.write(STORE + "/" + RULE, V1.replace("B.java:7", "B.java:9") + "\n").add(STORE);

        assertThat(check("git commit -m x")).isEmpty();
    }

    @Test
    void storeChangeLeftUnstagedIsSilent() {
        repo.write(STORE + "/" + RULE, V1 + "\n" + V2 + "\n");

        assertThat(check("git commit -m x")).isEmpty();
    }

    @Test
    void notACommitIsSilent() {
        addViolation();

        assertThat(check("git status")).isEmpty();
    }

    @Test
    void nothingStagedIsSilent() {
        assertThat(check("git commit -m x")).isEmpty();
    }

    @Test
    void messageMentioningExclusionIsSilent() {
        repo.write("README.md", "r\n").add("README.md");

        assertThat(check("git commit -m 'corral.exclude.x=y'")).isEmpty();
    }

    @Test
    void notARepositoryIsSilent(@TempDir Path plain) {
        assertThat(run(input(plain, "git commit -m x", "default"))).isEmpty();
    }

    @Test
    void plainArchUnitRepositoryIsSilent(@TempDir Path other) {
        TempRepo plain = TempRepo.create(other)
                .write("pom.xml", PLAIN_POM)
                .write(STORE + "/stored.rules", "a=a\n").write(STORE + "/a", V1 + "\n").add(".").commit("base");
        plain.write(STORE + "/a", V1 + "\n" + V2 + "\n").add(STORE);

        assertThat(run(input(plain.root(), "git commit -m x", "default"))).isEmpty();
    }

    @Test
    void notBashIsSilent() {
        addViolation();
        String input = input(repo.root(), "git commit -m x", "default").replace("\"Bash\"", "\"Edit\"");

        assertThat(run(input)).isEmpty();
    }

    @Test
    void brokenInputIsSilent() {
        assertThat(run("{")).isEmpty();
    }

    @Test
    void gitMissingIsSilent() {
        addViolation();

        assertThat(run(input(repo.root(), "git commit -m x", "default"), "/nonexistent/git")).isEmpty();
    }

    @Test
    void bypassPermissionsDenies() {
        addViolation();

        String output = run(input(repo.root(), "git commit -m x", "bypassPermissions"));

        assertThat(output).contains("\"permissionDecision\":\"deny\"");
        assertThat(reason(output)).contains("Leave this commit to the person");
    }

    @Test
    void autoModeAsks() {
        addViolation();

        assertAsks(run(input(repo.root(), "git commit -m x", "auto")), "1 violation added to " + RULE);
    }

    @Test
    void manyFindingsAreCounted() {
        StringBuilder exclusions = new StringBuilder();
        for (int i = 1; i <= 9; i++) {
            exclusions.append("corral.exclude.rule").append(i).append("=x\n");
        }
        repo.write("core/src/test/resources/corral.properties", exclusions.toString()).add(".");

        String reason = reason(check("git commit -m x"));

        assertThat(reason).contains("… and 3 more");
        assertThat(reason.lines()).hasSizeLessThanOrEqualTo(10);
    }

    @Test
    void reasonStaysWithinTenLinesWithEveryPolicy() {
        addViolation();
        repo.write("core/src/test/resources/corral.properties",
                        "corral.exclude.a=x\ncorral.exclude.b=x\ncorral.ignore-patterns.fail=false\n")
                .write("core/src/test/resources/archunit.properties", "freeze.refreeze=true\n")
                .write("core/src/test/resources/archunit_ignore_patterns.txt", ".*\n")
                .write(".github/workflows/build.yml", "run: ./mvnw -Darchunit.freeze.store.default.allowStoreUpdate=true\n")
                .add(".");

        String reason = reason(run(input(repo.root(), "git commit -m x", "bypassPermissions")));

        assertThat(reason.lines()).hasSizeLessThanOrEqualTo(10);
        assertThat(reason).contains("more");
    }
}
