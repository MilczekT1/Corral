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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class RenameCheckIT {

    private static final String SHARED_PACKAGE = "com.acme.architecture.naming";
    private static final String SHARED_RULE =
            "architecture-rules/src/main/java/com/acme/architecture/naming/NoImplSuffixRule.java";
    private static final String SHARED_RULES = "architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java";
    private static final String MODULE_RULE = "core/src/test/java/com/acme/core/architecture/NoImplSuffixRule.java";
    private static final String CORE_TEST = "core/src/test/java/com/acme/core/architecture/ArchitectureTest.java";
    private static final String APP_TEST = "app/src/test/java/com/acme/app/architecture/ArchitectureTest.java";
    private static final String SHARED_NAMESAKE =
            "architecture-rules/src/main/java/com/acme/architecture/naming/NoSystemOutRule.java";
    private static final String CATALOG_NAMESAKE = "io.github.milczekt1.corral.rules.logging.nosystemout.NoSystemOutRule";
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
        return mavenRepo(definition, "NoImplSuffixRule");
    }

    private static Path mavenRepo(String definition, String ruleClass) {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("architecture-rules/src/main/java/com/acme/architecture/naming/" + ruleClass + ".java"),
                TeamRule.source(SHARED_PACKAGE, ruleClass, OLD_ID, definition));
        for (String test : new String[] {CORE_TEST, APP_TEST}) {
            FixtureRepo.edit(repo.resolve(test), text -> text
                    .replace("import com.tngtech.archunit.junit.AnalyzeClasses;",
                            "import " + SHARED_PACKAGE + "." + ruleClass + ";\nimport com.tngtech.archunit.junit.AnalyzeClasses;")
                    .replace("class ArchitectureTest {\n", "class ArchitectureTest {\n"
                            + NAMING_FIELD.replace("NoImplSuffixRule", ruleClass)));
        }
        return seeded(repo);
    }

    private static Path gradleRepo() {
        Path repo = FixtureRepo.copy("gradle-kts-per-module");
        FixtureRepo.write(repo.resolve(MODULE_RULE),
                TeamRule.source("com.acme.core.architecture", "NoImplSuffixRule", OLD_ID, DEFINITION));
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

    private static void rename(Path repo) {
        for (String file : List.of(MODULE_RULE, MODULE_RULE_TEST, SHARED_RULE, SHARED_NAMESAKE)) {
            if (Files.exists(repo.resolve(file))) {
                FixtureRepo.edit(repo.resolve(file), text -> text.replace("\"" + OLD_ID + "\"", "\"" + NEW_ID + "\""));
            }
        }
        Result moved = SetupProgram.runProcess(repo, Map.of(), "rename-rule", repo.toString(), "--from", OLD_ID,
                "--to", NEW_ID);
        assertThat(moved.exitCode()).as(moved.output()).isZero();
    }

    private static void unwire(Path repo, String test) {
        FixtureRepo.edit(repo.resolve(test), text -> text.replace(NAMING_FIELD, ""));
    }

    private static Result check(Path repo) {
        String status = FixtureRepo.gitStatus(repo);
        Result result = SetupProgram.runProcess(repo, Map.of(), "rename-check", repo.toString(), "--from", OLD_ID,
                "--to", NEW_ID);
        assertThat(FixtureRepo.gitStatus(repo)).as("rename-check writes nothing").isEqualTo(status);
        return result;
    }

    private static Path renamedEvalCase(String evalCase, UnaryOperator<Path> change) {
        Path repo = seeded(change.apply(FixtureRepo.copy(evalCase)));
        rename(repo);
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
        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("renamed: " + OLD_ID + " -> " + NEW_ID);
        for (String module : modules) {
            assertThat(result.lines()).contains("verified: " + module);
        }
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
    }

    private static void assertUnwired(Result result, String module, String store) {
        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains("failed: " + module + " " + store + " " + NEW_ID
                + " is in the freeze store but no test case of this module ran NoImplSuffixRule; wire the rule with"
                + " ArchTests.in(NoImplSuffixRule.class)");
    }

    @Test
    void mavenRenamedRuleIsVerified() {
        Path repo = mavenRepo(DEFINITION);
        rename(repo);

        assertVerified(check(repo), "core", "app");
    }

    @Test
    void mavenRuleWiredByAFieldFails() {
        Path repo = mavenRepo(DEFINITION);
        FixtureRepo.edit(repo.resolve(APP_TEST), text -> text.replace(NAMING_FIELD,
                "\n    @ArchTest\n    static final com.tngtech.archunit.lang.ArchRule naming = NoImplSuffixRule.rule;\n"));
        FixtureRepo.commit(repo);
        rename(repo);

        assertUnwired(check(repo), "app", "app/archunit_store");
    }

    @Test
    void mavenCatalogNamesakeDoesNotProveTheTeamRule() {
        Path repo = mavenRepo(DEFINITION, "NoSystemOutRule");
        rename(repo);
        FixtureRepo.edit(repo.resolve(APP_TEST), text -> text.replace("import " + SHARED_PACKAGE + ".NoSystemOutRule;",
                "import " + CATALOG_NAMESAKE + ";"));

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains("failed: app app/archunit_store " + NEW_ID + " is in the freeze store but no"
                + " test case of this module ran NoSystemOutRule; wire the rule with ArchTests.in(NoSystemOutRule.class)");
    }

    @Test
    void mavenSharedRuleOnlyReferencedFails() {
        Path repo = mavenRepo(DEFINITION);
        rename(repo);
        FixtureRepo.edit(repo.resolve(APP_TEST), text -> text.replace(NAMING_FIELD,
                "\n    static final String described = NoImplSuffixRule.rule.getDescription();\n"));

        assertUnwired(check(repo), "app", "app/archunit_store");
    }

    @Test
    @Tag("gradle")
    void gradleRenamedRuleIsVerified() {
        Path repo = gradleRepo();
        rename(repo);

        assertVerified(check(repo), ":core", ":app");
    }

    @Test
    void mavenModuleRuleIsVerified() {
        Path repo = renamedEvalCase("rename-module-rule", RenameCheckIT::junitFirst);

        assertVerified(check(repo), "core", "app");
    }

    @Test
    void mavenModuleRuleRunOnlyByItsOwnTestFails() {
        Path repo = renamedEvalCase("rename-module-rule", RenameCheckIT::junitFirst);
        unwire(repo, CORE_TEST);

        assertUnwired(check(repo), "core", "core/archunit_store");
    }

    @Test
    @Tag("gradle")
    void gradleSharedRuleWithAnExclusionIsVerified() {
        Path repo = renamedEvalCase("rename-shared-rule-with-exclusion", UnaryOperator.identity());

        assertVerified(check(repo), ":core", ":app");
        assertThat(FixtureRepo.read(repo.resolve("app/src/test/resources/corral.properties")))
                .contains("corral.exclude." + NEW_ID + "=").doesNotContain(OLD_ID);
    }

    @Test
    @Tag("gradle")
    void gradleSharedRuleDroppedWiringFails() {
        Path repo = renamedEvalCase("rename-shared-rule-with-exclusion", UnaryOperator.identity());
        FixtureRepo.edit(repo.resolve(CORE_TEST), text -> text
                .replace("import com.acme.architecture.ArchitectureRules;\n",
                        "import io.github.milczekt1.corral.groups.LoggingRulesGroup;\n")
                .replace("ArchTests rules = ArchTests.in(ArchitectureRules.class);",
                        "ArchTests logging = ArchTests.in(LoggingRulesGroup.class);"));

        assertUnwired(check(repo), ":core", "core/src/test/resources/archunit/frozen");
    }

    @Test
    void mavenDroppedWiringFails() {
        Path repo = mavenRepo(DEFINITION);
        rename(repo);
        unwire(repo, APP_TEST);

        assertUnwired(check(repo), "app", "app/archunit_store");
    }

    @Test
    @Tag("gradle")
    void gradleDroppedWiringFails() {
        Path repo = gradleRepo();
        rename(repo);
        unwire(repo, CORE_TEST);

        assertUnwired(check(repo), ":core", "core/archunit_store");
    }

    @Test
    void mavenDroppedArchitectureTestFails() throws IOException {
        Path repo = mavenRepo(DEFINITION);
        rename(repo);
        Files.delete(repo.resolve(APP_TEST));

        assertUnwired(check(repo), "app", "app/archunit_store");
    }

    @Test
    void idInTheViolationTextFails() {
        Path repo = mavenRepo("noClasses().should().haveSimpleNameNotEndingWith(\"" + OLD_ID + "\")");
        rename(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("note: " + NEW_ID + "'s violation text changed with the"
                + " rename") && line.contains(" restore --staged --worktree -- ") && line.contains("core/archunit_store"));
        assertThat(result.lines()).noneMatch(line -> line.startsWith("note: the store needed a write"));
    }

    @Test
    void signpostIsAllowed() {
        Path repo = mavenRepo(DEFINITION);
        rename(repo);
        FixtureRepo.edit(repo.resolve(SHARED_RULES), text -> text
                .replace("import com.tngtech.archunit.junit.ArchTests;", """
                        import com.tngtech.archunit.junit.ArchTests;
                        import com.tngtech.archunit.lang.ArchRule;
                        import io.github.milczekt1.corral.DeprecatedRule;""")
                .replace("    private ArchitectureRules() {", """
                        @ArchTest
                        public static final ArchRule renamedNoImplSuffix =
                                DeprecatedRule.supersededBy("%s", "%s", "renamed to fit the team's naming");

                        private ArchitectureRules() {""".formatted(OLD_ID, NEW_ID).indent(4).stripTrailing()));

        assertVerified(check(repo), "core", "app");
    }
}
