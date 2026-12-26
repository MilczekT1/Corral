package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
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
    private static final String MODULE_RULE_TEST =
            "core/src/test/java/com/acme/core/architecture/NoImplSuffixRuleTest.java";
    private static final String OLD_ID = "acme.no-impl-suffix";
    private static final String NEW_ID = "acme.naming.no-impl-suffix";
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
        return check(repo, "acme.a", "acme.z");
    }

    private static Result check(Path repo, String from, String to) {
        String status = FixtureRepo.gitStatus(repo);
        Result result = SetupProgram.runProcess(repo, Map.of(), "rename-check", repo.toString(), "--from", from,
                "--to", to);
        assertThat(FixtureRepo.gitStatus(repo)).as("rename-check writes nothing").isEqualTo(status);
        return result;
    }

    /** An eval case's repository, seeded, with every "acme.no-impl-suffix" in its sources renamed and the store moved. */
    private static Path renamedTeamRule(String evalCase, UnaryOperator<Path> change) {
        Path repo = seeded(change.apply(FixtureRepo.copy(evalCase)));
        for (String file : List.of(MODULE_RULE, MODULE_RULE_TEST, SHARED_RULE)) {
            if (Files.exists(repo.resolve(file))) {
                FixtureRepo.edit(repo.resolve(file), text -> text.replace("\"" + OLD_ID + "\"", "\"" + NEW_ID + "\""));
            }
        }
        Result moved = SetupProgram.runProcess(repo, Map.of(), "rename-rule", repo.toString(), "--from", OLD_ID,
                "--to", NEW_ID);
        assertThat(moved.exitCode()).as(moved.output()).isZero();
        return repo;
    }

    private static Path junitFirst(Path repo) {
        String rules = """
                    <dependency>
                      <groupId>com.acme</groupId>
                      <artifactId>architecture-rules</artifactId>
                      <version>${project.version}</version>
                      <scope>test</scope>
                    </dependency>
                """;
        FixtureRepo.edit(repo.resolve("core/pom.xml"), pom -> pom.replace(rules, "")
                .replace("    </dependency>\n  </dependencies>", "    </dependency>\n" + rules + "  </dependencies>"));
        assertThat(FixtureRepo.read(repo.resolve("core/pom.xml"))).contains("junit-jupiter</artifactId>\n"
                + "      <scope>test</scope>\n    </dependency>\n    <dependency>\n      <groupId>com.acme");
        return repo;
    }

    private static void assertVerified(Result result, String... modules) {
        assertRenamed(result, "acme.a", "acme.z", modules);
    }

    private static void assertRenamed(Result result, String from, String to, String... modules) {
        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("renamed: " + from + " -> " + to);
        for (String module : modules) {
            assertThat(result.lines()).contains("verified: " + module);
        }
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
    }

    private static void assertUnwired(Result result, String module, String store) {
        assertUnwired(result, module, store, "acme.z");
    }

    private static void assertUnwired(Result result, String module, String store, String id) {
        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains("failed: " + module + " " + store + " " + id
                + " is in the freeze store but no rule runs it in this module");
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
    void mavenModuleRuleIsVerified() {
        Path repo = renamedTeamRule("rename-module-rule", RenameCheckIT::junitFirst);

        assertRenamed(check(repo, OLD_ID, NEW_ID), OLD_ID, NEW_ID, "core", "app");
    }

    @Test
    void mavenModuleRuleRunOnlyByItsOwnTestFails() {
        Path repo = renamedTeamRule("rename-module-rule", RenameCheckIT::junitFirst);
        unwire(repo, CORE_TEST);

        assertUnwired(check(repo, OLD_ID, NEW_ID), "core", "core/archunit_store", NEW_ID);
    }

    @Test
    void gradleSharedRuleWithAnExclusionIsVerified() {
        Path repo = renamedTeamRule("rename-shared-rule-with-exclusion", UnaryOperator.identity());

        assertRenamed(check(repo, OLD_ID, NEW_ID), OLD_ID, NEW_ID, ":core", ":app");
        assertThat(FixtureRepo.read(repo.resolve("app/src/test/resources/corral.properties")))
                .contains("corral.exclude." + NEW_ID + "=").doesNotContain(OLD_ID);
    }

    @Test
    void gradleSharedRuleDroppedWiringFails() {
        Path repo = renamedTeamRule("rename-shared-rule-with-exclusion", UnaryOperator.identity());
        FixtureRepo.edit(repo.resolve(CORE_TEST), text -> text
                .replace("import com.acme.architecture.ArchitectureRules;\n",
                        "import io.github.milczekt1.corral.groups.LoggingRulesGroup;\n")
                .replace("ArchTests rules = ArchTests.in(ArchitectureRules.class);",
                        "ArchTests logging = ArchTests.in(LoggingRulesGroup.class);"));

        assertUnwired(check(repo, OLD_ID, NEW_ID), ":core", "core/src/test/resources/archunit/frozen", NEW_ID);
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
