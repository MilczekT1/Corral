package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RenameCheckIT {

    private static final String SHARED_PACKAGE = "com.acme.architecture.naming";
    private static final String SHARED_RULE =
            "architecture-rules/src/main/java/com/acme/architecture/naming/NoImplSuffixRule.java";
    private static final String SHARED_RULES = "architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java";
    private static final String MODULE_RULE = "core/src/test/java/com/acme/core/architecture/NoImplSuffixRule.java";
    private static final String CORE_TEST = "core/src/test/java/com/acme/core/architecture/ArchitectureTest.java";
    private static final String APP_TEST = "app/src/test/java/com/acme/app/architecture/ArchitectureTest.java";
    private static final String DEFINITION = "noClasses().should().resideInAPackage(\"com.acme..\")";
    private static final String NAMING_FIELD =
            "\n    @ArchTest\n    static final ArchTests naming = ArchTests.in(NoImplSuffixRule.class);\n";

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Path mavenRepo(String definition) {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve(SHARED_RULE),
                TeamRule.source(SHARED_PACKAGE, "NoImplSuffixRule", "acme.a", definition));
        for (String test : new String[] {CORE_TEST, APP_TEST}) {
            FixtureRepo.edit(repo.resolve(test), text -> text
                    .replace("import com.tngtech.archunit.junit.AnalyzeClasses;",
                            "import " + SHARED_PACKAGE + ".NoImplSuffixRule;\nimport com.tngtech.archunit.junit.AnalyzeClasses;")
                    .replace("class ArchitectureTest {\n", "class ArchitectureTest {\n" + NAMING_FIELD));
        }
        return seeded(repo);
    }

    private static Path gradleRepo() {
        Path repo = FixtureRepo.copy("gradle-kts-per-module");
        FixtureRepo.write(repo.resolve(MODULE_RULE),
                TeamRule.source("com.acme.core.architecture", "NoImplSuffixRule", "acme.a", DEFINITION));
        FixtureRepo.edit(repo.resolve(CORE_TEST),
                text -> text.replace("class ArchitectureTest {\n", "class ArchitectureTest {\n" + NAMING_FIELD));
        return seeded(repo);
    }

    private static Path seeded(Path repo) {
        Result seeded = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString());
        assertThat(seeded.exitCode()).as(seeded.output()).isZero();
        FixtureRepo.commit(repo);
        return repo;
    }

    private static void rename(Path repo, String rule) {
        FixtureRepo.edit(repo.resolve(rule), text -> text.replace("\"acme.a\"", "\"acme.z\""));
        Result moved = SetupProgram.runProcess(repo, Map.of(), "rename-rule", repo.toString(), "--from", "acme.a",
                "--to", "acme.z");
        assertThat(moved.exitCode()).as(moved.output()).isZero();
    }

    private static void unwire(Path repo, String test) {
        FixtureRepo.edit(repo.resolve(test), text -> text.replace(NAMING_FIELD, ""));
    }

    private static Result check(Path repo) {
        String status = FixtureRepo.gitStatus(repo);
        Result result = SetupProgram.runProcess(repo, Map.of(), "rename-check", repo.toString(), "--from", "acme.a",
                "--to", "acme.z");
        assertThat(FixtureRepo.gitStatus(repo)).as("rename-check writes nothing").isEqualTo(status);
        return result;
    }

    private static void assertVerified(Result result, String... modules) {
        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("renamed: acme.a -> acme.z");
        for (String module : modules) {
            assertThat(result.lines()).contains("verified: " + module);
        }
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
    }

    private static void assertUnwired(Result result, String module, String store) {
        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains("failed: " + module + " " + store
                + " acme.z is in the freeze store but no rule runs it in this module");
    }

    @Test
    void mavenRenamedRuleIsVerified() {
        Path repo = mavenRepo(DEFINITION);
        rename(repo, SHARED_RULE);

        assertVerified(check(repo), "core", "app");
    }

    @Test
    void mavenRuleWiredByAFieldIsVerified() {
        Path repo = mavenRepo(DEFINITION);
        for (String test : new String[] {CORE_TEST, APP_TEST}) {
            FixtureRepo.edit(repo.resolve(test), text -> text.replace(NAMING_FIELD,
                    "\n    @ArchTest\n    static final com.tngtech.archunit.lang.ArchRule naming = NoImplSuffixRule.rule;\n"));
        }
        FixtureRepo.commit(repo);
        rename(repo, SHARED_RULE);

        assertVerified(check(repo), "core", "app");
    }

    @Test
    void gradleRenamedRuleIsVerified() {
        Path repo = gradleRepo();
        rename(repo, MODULE_RULE);

        assertVerified(check(repo), ":core", ":app");
    }

    @Test
    void mavenDroppedWiringFails() {
        Path repo = mavenRepo(DEFINITION);
        rename(repo, SHARED_RULE);
        unwire(repo, APP_TEST);

        assertUnwired(check(repo), "app", "app/archunit_store");
    }

    @Test
    void gradleDroppedWiringFails() {
        Path repo = gradleRepo();
        rename(repo, MODULE_RULE);
        unwire(repo, CORE_TEST);

        assertUnwired(check(repo), ":core", "core/archunit_store");
    }

    @Test
    void mavenDroppedArchitectureTestFails() throws IOException {
        Path repo = mavenRepo(DEFINITION);
        rename(repo, SHARED_RULE);
        Files.delete(repo.resolve(APP_TEST));

        assertUnwired(check(repo), "app", "app/archunit_store");
    }

    @Test
    void idInTheViolationTextFails() {
        Path repo = mavenRepo("noClasses().should().haveSimpleNameNotEndingWith(\"acme.a\")");
        rename(repo, SHARED_RULE);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("note: acme.z's violation text changed with the"
                + " rename") && line.contains(" restore --staged --worktree -- ") && line.contains("core/archunit_store"));
        assertThat(result.lines()).noneMatch(line -> line.startsWith("note: the store needed a write"));
    }

    @Test
    void signpostIsAllowed() {
        Path repo = mavenRepo(DEFINITION);
        rename(repo, SHARED_RULE);
        FixtureRepo.edit(repo.resolve(SHARED_RULES), text -> text
                .replace("import com.tngtech.archunit.junit.ArchTests;", """
                        import com.tngtech.archunit.junit.ArchTests;
                        import com.tngtech.archunit.lang.ArchRule;
                        import io.github.milczekt1.corral.DeprecatedRule;""")
                .replace("    private ArchitectureRules() {", """
                        @ArchTest
                        public static final ArchRule renamedNoImplSuffix =
                                DeprecatedRule.supersededBy("acme.a", "acme.z", "renamed to fit the team's naming");

                        private ArchitectureRules() {""".indent(4).stripTrailing()));

        assertVerified(check(repo), "core", "app");
    }
}
