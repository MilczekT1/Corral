package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FilesCheckTest {

    private static final String FORMAT = "io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat";
    private static final String ARCHUNIT = "src/test/resources/archunit.properties";
    private static final String WORKFLOW = ".github/workflows/build.yml";
    private static final String RULES = "architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java";
    private static final String BUILD_STEP = "      - run: ./mvnw -B verify\n";

    private static Result check(Path repo, String lines) {
        return SetupProgram.run("check", repo.toString(), "--only", lines);
    }

    private static String detailsOf(Result result, String line) {
        StringBuilder details = new StringBuilder();
        boolean inside = false;
        for (String text : result.lines()) {
            if (text.startsWith("[")) {
                inside = text.startsWith(line);
            } else if (inside && text.startsWith("    ")) {
                details.append(text).append('\n');
            }
        }
        return details.toString();
    }

    private static String storeDiffStep(String workflow) {
        int start = workflow.indexOf("      - name: Check the build left");
        return workflow.substring(start);
    }

    private static void append(Path file, String text) {
        FixtureRepo.edit(file, content -> content + text);
    }

    private static void deleteTree(Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void afterStatePassesEveryStaticLine() {
        Result result = check(FixtureRepo.copy("maven-shared"), "1,2,3,7,8,9,10,11");

        assertThat(result.output()).doesNotContain("FAIL").doesNotContain("UNVERIFIED");
        assertThat(result.exitCode()).isZero();
        assertThat(result.lines()).last().isEqualTo("result: 0 failed, 0 unverified, 8 passed");
    }

    @Test
    void pinnedAllowStoreCreationFailsLine2() {
        Path repo = FixtureRepo.copy("maven-shared");
        append(repo.resolve("core").resolve(ARCHUNIT), "freeze.store.default.allowStoreCreation=true\n");

        Result result = check(repo, "2");

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[2] FAIL");
        assertThat(detailsOf(result, "[2]")).contains("core").contains("allowStoreCreation");
    }

    @Test
    void refreezeFailsLine2() {
        Path repo = FixtureRepo.copy("maven-shared");
        append(repo.resolve("app").resolve(ARCHUNIT), "freeze.refreeze=true\n");

        Result result = check(repo, "2");

        assertThat(result.output()).contains("[2] FAIL");
        assertThat(detailsOf(result, "[2]")).contains("app").contains("freeze.refreeze");
    }

    @Test
    void missingFailureDisplayFormatFailsLine2() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHUNIT),
                text -> text.replace("failureDisplayFormat=" + FORMAT + "\n", ""));

        Result result = check(repo, "2");

        assertThat(result.output()).contains("[2] FAIL");
        assertThat(detailsOf(result, "[2]")).contains("core").contains("failureDisplayFormat");
    }

    @Test
    void missingArchunitPropertiesFailsLine2() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Files.delete(repo.resolve("core").resolve(ARCHUNIT));

        Result result = check(repo, "2");

        assertThat(result.output()).contains("[2] FAIL");
        assertThat(detailsOf(result, "[2]")).contains("core").contains("archunit.properties");
    }

    @Test
    void unparseableArchunitPropertiesDoesNotAbortTheRun() {
        Path repo = FixtureRepo.copy("maven-shared");
        append(repo.resolve("core").resolve(ARCHUNIT), "bad=\\uZZZZ\n");

        Result result = check(repo, "2,10");

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[2] FAIL").contains("[10] UNVERIFIED");
        assertThat(result.lines()).last().asString().startsWith("result: ");
    }

    @Test
    void customStoreClassPassesLine2() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHUNIT),
                text -> text.replace("io.github.milczekt1.corral.store.EmptyOmittingViolationStore", "com.acme.OwnStore"));

        assertThat(check(repo, "2").output()).contains("[2] PASS");
    }

    @Test
    void colonSyntaxAndCrlfAreReadLikeProperties() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("app").resolve(ARCHUNIT),
                "freeze.store.default.path : src/test/resources/archunit/frozen\r\n"
                        + "failureDisplayFormat " + FORMAT + "\r\n"
                        + "freeze.store=io.github.milczekt1.corral.store.\\\r\n"
                        + "    EmptyOmittingViolationStore\r\n");

        assertThat(check(repo, "2").output()).contains("[2] PASS");
    }

    @Test
    void unknownCorralKeyFailsLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/src/test/resources/corral.properties"), "corral.typo=x\n");

        Result result = check(repo, "3");

        assertThat(result.output()).contains("[3] FAIL");
        assertThat(detailsOf(result, "[3]")).contains("corral.typo");
    }

    @Test
    void exclusionWithoutReasonFailsLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/src/test/resources/corral.properties"),
                "corral.exclude.corral.test.class-names-must-end-with-test-or-it=\n");

        Result result = check(repo, "3");

        assertThat(result.output()).contains("[3] FAIL");
        assertThat(detailsOf(result, "[3]")).contains("corral.exclude.");
    }

    @Test
    void prefixRuleWithoutPrefixFailsLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        wirePrefixRule(repo);

        Result result = check(repo, "3");

        assertThat(result.output()).contains("[3] FAIL");
        assertThat(detailsOf(result, "[3]")).contains("corral.property-prefix");
    }

    @Test
    void validPrefixPassesLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        wirePrefixRule(repo);
        for (String module : new String[] {"core", "app"}) {
            FixtureRepo.write(repo.resolve(module).resolve("src/test/resources/corral.properties"),
                    "corral.property-prefix=acme.shop\ncorral.base-package=com.acme\n");
        }

        assertThat(check(repo, "3").output()).contains("[3] PASS");
    }

    @Test
    void invalidPrefixFailsLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        wirePrefixRule(repo);
        FixtureRepo.write(repo.resolve("core/src/test/resources/corral.properties"), "corral.property-prefix=Acme\n");

        Result result = check(repo, "3");

        assertThat(result.output()).contains("[3] FAIL");
        assertThat(detailsOf(result, "[3]")).contains("core").contains("corral.property-prefix");
    }

    private static void wirePrefixRule(Path repo) {
        FixtureRepo.edit(repo.resolve(RULES), text -> text
                .replace("import io.github.milczekt1.corral.groups.JavaCorrectnessRulesGroup;",
                        "import io.github.milczekt1.corral.groups.JavaCorrectnessRulesGroup;\n"
                                + "import io.github.milczekt1.corral.rules.spring.configurationpropertiesmustuseprojectprefix."
                                + "ConfigurationPropertiesMustUseProjectPrefixRule;")
                .replace("    private ArchitectureRules",
                        "    @ArchTest\n    public static final ArchTests prefix = "
                                + "ArchTests.in(ConfigurationPropertiesMustUseProjectPrefixRule.class);\n\n"
                                + "    private ArchitectureRules"));
    }

    @Test
    void gitignoredStoreFailsLine7() {
        Path repo = FixtureRepo.copy("maven-shared");
        append(repo.resolve(".gitignore"), "**/archunit/frozen/\n");

        Result result = check(repo, "7");

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[7] FAIL");
    }

    @Test
    void noGitRepositoryLeavesLine7Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        deleteTree(repo.resolve(".git"));

        assertThat(check(repo, "7").output()).contains("[7] UNVERIFIED");
    }

    @Test
    void ignorePatternsFileFailsLine8() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/src/test/resources/archunit_ignore_patterns.txt"), "foo\n");

        Result result = check(repo, "8");

        assertThat(result.output()).contains("[8] FAIL");
        assertThat(detailsOf(result, "[8]")).contains("core/src/test/resources/archunit_ignore_patterns.txt");
    }

    @Test
    void missingStoreDiffStepFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(storeDiffStep(text), ""));

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @Test
    void storeDiffBeforeTheBuildFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> {
            String step = storeDiffStep(text);
            return text.replace(step, "").replace(BUILD_STEP, step + BUILD_STEP);
        });

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @ParameterizedTest
    @ValueSource(strings = {"./mvnw -B package -DskipTests", "./mvnw -B deploy -Dmaven.test.skip=true",
            "./gradlew build -x test", "./gradlew build --exclude-task test"})
    void buildStepThatSkipsTheTestsFailsLine10(String command) {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(BUILD_STEP, "      - run: " + command + "\n"));
        assertThat(FixtureRepo.read(repo.resolve(WORKFLOW))).contains(command).doesNotContain(BUILD_STEP);

        assertThat(check(repo, "10").output()).as(command).contains("[10] FAIL");
    }

    @Test
    void buildCommandInAStepNameFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW),
                text -> text.replace(BUILD_STEP, "      - name: ./mvnw -B verify\n        run: ./mvnw -B compile\n"));

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @Test
    void buildInARunBlockPassesLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW),
                text -> text.replace(BUILD_STEP, "      - name: Build\n        run: |\n          ./mvnw -B verify\n"));

        assertThat(check(repo, "10").output()).contains("[10] PASS");
    }

    @Test
    void storeDiffInAnotherJobFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> {
            String step = storeDiffStep(text);
            return text.replace(step, "") + "  guard:\n    runs-on: ubuntu-latest\n    steps:\n" + step;
        });

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @Test
    void mavenAllowStoreUpdateFalsePassesLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(storeDiffStep(text), "")
                .replace("./mvnw -B verify", "./mvnw -B verify -Darchunit.freeze.store.default.allowStoreUpdate=false"));

        assertThat(check(repo, "10").output()).contains("[10] PASS");
    }

    @Test
    void otherCiLeavesLine10Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        deleteTree(repo.resolve(".github"));
        FixtureRepo.write(repo.resolve("Jenkinsfile"), "pipeline {}\n");

        Result result = check(repo, "10");

        assertThat(result.output()).contains("[10] UNVERIFIED");
        assertThat(detailsOf(result, "[10]") + result.output()).contains("Jenkinsfile");
    }

    @Test
    void noCiLeavesLine10Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        deleteTree(repo.resolve(".github"));

        assertThat(check(repo, "10").output()).contains("[10] UNVERIFIED").contains("no CI found");
    }

    @Test
    void markedFileFailsLine11() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path leftover = repo.resolve("core/src/main/java/corralsetup/canary/X.java");
        FixtureRepo.write(leftover, markerLine() + "\npackage corralsetup.canary;\n");

        Result result = check(repo, "11");

        assertThat(result.output()).contains("[11] FAIL");
        assertThat(detailsOf(result, "[11]")).contains("core/src/main/java/corralsetup/canary/X.java");
    }

    private static String markerLine() {
        return "// corral-setup:" + "temporary. Setup deletes this file; delete it if you find it.";
    }
}
