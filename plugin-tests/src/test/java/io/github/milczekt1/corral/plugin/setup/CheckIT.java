package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CheckIT {

    private static final String VERSION = System.getProperty("corral.version");
    private static final String EVERY_LINE_PASSED = "result: 0 failed, 0 unverified, 11 passed";
    private static final String STORE = "src/test/resources/archunit/frozen/stored.rules";
    private static final String RULES = "architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java";
    private static final String PRICE_CALCULATOR = "core/src/main/java/com/acme/core/PriceCalculator.java";
    private static final String RULES_IMPORT = "import com.tngtech.archunit.junit.ArchTests;\n";
    private static final String MARKER_LINE = FixtureRepo.markerLine();
    private static final String STORE_DIFF_STEP = """
                  - name: Check the build left the freeze stores unchanged
                    run: |
                      changed=$(git status --porcelain -- ':(glob)**/src/test/resources/archunit/frozen/**')
                      if [ -n "$changed" ]; then
                        echo "::error::The build changed the freeze store. Run the build locally and commit the store changes:"
                        echo "$changed"
                        exit 1
                      fi
            """;

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Path seeded(String fixture) {
        Path repo = FixtureRepo.copy(fixture);
        seed(repo);
        return repo;
    }

    private static Path seeded(String fixture, Consumer<Path> beforeSeed) {
        Path repo = FixtureRepo.copy(fixture);
        beforeSeed.accept(repo);
        FixtureRepo.commit(repo);
        seed(repo);
        return repo;
    }

    private static void seed(Path repo) {
        Result seed = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString());
        assertThat(seed.exitCode()).as(seed.output()).isZero();
        FixtureRepo.commit(repo);
    }

    private static Result check(Path repo) {
        Result result = SetupProgram.runProcess(repo, Map.of(), "check", repo.toString(), "--strict");
        assertThat(FixtureRepo.markedFiles(repo)).as(result.output()).isEmpty();
        assertThat(FixtureRepo.directoriesNamed(repo, "corralsetup")).as(result.output()).isEmpty();
        return result;
    }

    private static Result checkOnly(Path repo, String lines) {
        Result result = SetupProgram.runProcess(repo, Map.of(), "check", repo.toString(), "--only", lines);
        assertThat(FixtureRepo.markedFiles(repo)).as(result.output()).isEmpty();
        return result;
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

    private static void dropStoreEntry(Path repo, String module, String ruleId) {
        Path stored = repo.resolve(module).resolve(STORE);
        FixtureRepo.edit(stored, text -> text.lines().filter(line -> !line.startsWith(ruleId + "="))
                .collect(Collectors.joining("\n", "", "\n")));
        assertThat(FixtureRepo.read(stored)).doesNotContain(ruleId + "=");
    }

    private static void configureSurefire(Path repo, String module, String configuration) {
        FixtureRepo.edit(repo.resolve(module).resolve("pom.xml"), pom -> pom.replace("</project>", """
                  <build>
                    <plugins>
                      <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-surefire-plugin</artifactId>
                        <configuration>
                          %s
                        </configuration>
                      </plugin>
                    </plugins>
                  </build>
                </project>""".formatted(configuration)));
    }

    private static void ignoreTheSharedLoggingRules(Path repo) {
        FixtureRepo.edit(repo.resolve(RULES), source -> source
                .replace(RULES_IMPORT, "import com.tngtech.archunit.junit.ArchIgnore;\n" + RULES_IMPORT)
                .replace("    @ArchTest\n    public static final ArchTests logging",
                        "    @ArchIgnore\n    @ArchTest\n    public static final ArchTests logging"));
        assertThat(FixtureRepo.read(repo.resolve(RULES))).contains("@ArchIgnore\n");
    }

    /** Turns gradle-kts-per-module into the shared wiring that configure writes, selection Testing and Logging. */
    private static void shareTheRules(Path repo) {
        FixtureRepo.edit(repo.resolve("settings.gradle.kts"),
                settings -> settings.replace("include(\"core\", \"app\")", "include(\"architecture-rules\", \"core\", \"app\")"));
        FixtureRepo.write(repo.resolve("architecture-rules/build.gradle.kts"), """
                plugins {
                    `java-library`
                }

                repositories {
                    mavenLocal()
                    mavenCentral()
                }

                dependencies {
                    api("io.github.milczekt1:corral-rules:%s")
                }

                tasks.withType<JavaCompile>().configureEach {
                    options.release.set(17)
                }
                """.formatted(VERSION));
        FixtureRepo.write(repo.resolve(RULES), """
                package com.acme.architecture;

                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.junit.ArchTests;
                import io.github.milczekt1.corral.groups.LoggingRulesGroup;
                import io.github.milczekt1.corral.groups.TestingRulesGroup;

                public final class ArchitectureRules {

                    @ArchTest
                    public static final ArchTests testing = ArchTests.in(TestingRulesGroup.class);

                    @ArchTest
                    public static final ArchTests logging = ArchTests.in(LoggingRulesGroup.class);

                    private ArchitectureRules() {
                    }
                }
                """);
        for (String module : List.of("core", "app")) {
            Path build = repo.resolve(module).resolve("build.gradle.kts");
            FixtureRepo.edit(build, text -> text.replace("testImplementation(\"io.github.milczekt1:corral-rules:" + VERSION
                    + "\")", "testImplementation(project(\":architecture-rules\"))"));
            assertThat(FixtureRepo.read(build)).contains("project(\":architecture-rules\")").doesNotContain("corral-rules");
            FixtureRepo.write(repo.resolve(module).resolve("src/test/java/com/acme/" + module
                    + "/architecture/ArchitectureTest.java"), """
                    package com.acme.%s.architecture;

                    import com.acme.architecture.ArchitectureRules;
                    import com.tngtech.archunit.junit.AnalyzeClasses;
                    import com.tngtech.archunit.junit.ArchTest;
                    import com.tngtech.archunit.junit.ArchTests;
                    import io.github.milczekt1.corral.scope.CurrentModuleLocations;

                    @AnalyzeClasses(locations = CurrentModuleLocations.class)
                    class ArchitectureTest {

                        @ArchTest
                        static final ArchTests rules = ArchTests.in(ArchitectureRules.class);
                    }
                    """.formatted(module));
        }
    }

    private static void moveTheSurefireReports(Path repo) {
        FixtureRepo.edit(repo.resolve("pom.xml"), pom -> pom.replace("<version>3.6.0</version>", """
                <version>3.6.0</version>
                          <configuration>
                            <reportsDirectory>${project.build.directory}/unit-test-reports</reportsDirectory>
                          </configuration>"""));
        assertThat(FixtureRepo.read(repo.resolve("pom.xml"))).contains("/unit-test-reports</reportsDirectory>");
    }

    private static void wire(Path repo, String className, String field) {
        String simpleName = className.substring(className.lastIndexOf('.') + 1);
        FixtureRepo.edit(repo.resolve(RULES), source -> source
                .replace(RULES_IMPORT, RULES_IMPORT + "import " + className + ";\n")
                .replace("    private ArchitectureRules() {", "    @ArchTest\n    public static final ArchTests " + field
                        + " = ArchTests.in(" + simpleName + ".class);\n\n    private ArchitectureRules() {"));
        assertThat(FixtureRepo.read(repo.resolve(RULES))).contains(simpleName + ".class");
    }

    @Test
    void seededMavenRepositoryPassesEveryLine() {
        Path repo = seeded("maven-shared");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).as(result.output()).contains(EVERY_LINE_PASSED);
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void seededGradleRepositoryPassesEveryLine() {
        Path repo = seeded("gradle-kts-per-module");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).as(result.output()).contains(EVERY_LINE_PASSED);
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void missingStoreEntryFailsLine4() {
        Path repo = seeded("maven-shared");
        dropStoreEntry(repo, "core", "corral.logging.no-system-out");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[4] FAIL");
        assertThat(detailsOf(result, "[4]")).contains("core").contains("commit the store");
    }

    @Test
    void fixedDebtLeftInTheStoreFailsLine4() {
        Path repo = seeded("maven-shared");
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR),
                source -> source.replace("        System.out.println(\"pricing \" + net);\n", ""));
        assertThat(FixtureRepo.read(repo.resolve(PRICE_CALCULATOR))).doesNotContain("System.out");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[4] FAIL");
        assertThat(detailsOf(result, "[4]")).contains("commit the store");
    }

    @Test
    void testFailureIgnoreInThePomStillFailsLine4() {
        Path repo = seeded("maven-shared");
        configureSurefire(repo, "core", "<testFailureIgnore>true</testFailureIgnore>");
        dropStoreEntry(repo, "core", "corral.logging.no-system-out");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[4] FAIL");
    }

    @Test
    void skippedRulesFailLine5() {
        Path repo = seeded("maven-shared");
        ignoreTheSharedLoggingRules(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[5] FAIL");
        assertThat(detailsOf(result, "[5]")).contains("skipped");
    }

    @Test
    void tagFilterThatExcludesArchitectureTestsFailsLine5() {
        Path repo = seeded("maven-shared");
        configureSurefire(repo, "core", "<groups>fast</groups>");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[5] FAIL");
        assertThat(detailsOf(result, "[5]")).contains("core").contains("0 tests");
    }

    @Test
    void missingFailureDisplayFormatFailsLine6() {
        Path repo = seeded("maven-shared");
        FixtureRepo.edit(repo.resolve("app/src/test/resources/archunit.properties"), properties -> properties
                .replace("failureDisplayFormat=io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat\n", ""));
        assertThat(FixtureRepo.read(repo.resolve("app/src/test/resources/archunit.properties")))
                .doesNotContain("failureDisplayFormat");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[6] FAIL").contains("[2] FAIL");
    }

    @Test
    void canaryWithoutItsLibraryIsUnproven() {
        Path repo = seeded("maven-shared",
                fixture -> wire(fixture, "io.github.milczekt1.corral.groups.SpringRulesGroup", "spring"));

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[6] UNVERIFIED");
        assertThat(detailsOf(result, "[6]")).contains("SpringRulesGroup")
                .contains("missing org.springframework:spring-beans");
    }

    @Test
    void gradleCachesDoNotHideTests() {
        Path repo = seeded("gradle-kts-per-module");
        FixtureRepo.write(repo.resolve("gradle.properties"),
                "org.gradle.caching=true\norg.gradle.configuration-cache=true\n");

        Result first = check(repo);
        Result second = check(repo);

        assertThat(first.lines()).as(first.output()).contains(EVERY_LINE_PASSED);
        assertThat(second.lines()).as(second.output()).contains(EVERY_LINE_PASSED);
    }

    @Test
    void olderCorralSkipsTheVersionBoundLines() {
        Path repo = seeded("maven-shared", fixture -> {
            Path pom = fixture.resolve("architecture-rules/pom.xml");
            FixtureRepo.edit(pom, text -> text.replace("<version>" + VERSION + "</version>", "<version>0.6.1</version>"));
            assertThat(FixtureRepo.read(pom)).contains("<version>0.6.1</version>").doesNotContain(VERSION);
        });

        Result result = check(repo);

        assertThat(result.output()).contains("[3] UNVERIFIED").contains("[6] UNVERIFIED").contains("[4] PASS");
        assertThat(detailsOf(result, "[3]")).contains("upgrade first");
        assertThat(detailsOf(result, "[6]")).contains("upgrade first");
    }

    @Test
    void leftoverCanaryLeavesTheBuildLinesUnverified() {
        Path repo = seeded("maven-shared");
        Path leftover = repo.resolve("core/src/main/java/corralsetup/canary/CorralSetupCanaryLoggingRulesGroup.java");
        FixtureRepo.write(leftover, MARKER_LINE + "\npackage corralsetup.canary;\n\n"
                + "public final class CorralSetupCanaryLoggingRulesGroup {\n"
                + "    void run() {\n        System.out.println(\"x\");\n    }\n}\n");

        Result result = SetupProgram.runProcess(repo, Map.of(), "check", repo.toString());
        Result onlyLine4 = SetupProgram.runProcess(repo, Map.of(), "check", repo.toString(), "--only", "4");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[11] FAIL");
        for (String line : List.of("[4] UNVERIFIED", "[5] UNVERIFIED", "[6] UNVERIFIED")) {
            assertThat(result.lines()).as(result.output())
                    .anyMatch(text -> text.startsWith(line) && text.contains("run clean"));
        }
        assertThat(result.lines()).as(result.output()).anyMatch(text -> text.startsWith("result: "));
        assertThat(onlyLine4.output()).as(onlyLine4.output()).contains("[4] UNVERIFIED");
        assertThat(FixtureRepo.markedFiles(repo)).containsExactly(leftover);
    }

    @Test
    void brokenBuildLeavesLine5Unverified() {
        Path repo = seeded("maven-shared");
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source.replace(
                "    public BigDecimal withTax(BigDecimal net) {\n",
                "    public BigDecimal withTax(BigDecimal net) {\n        notDefinedAnywhere();\n"));
        assertThat(FixtureRepo.read(repo.resolve(PRICE_CALCULATOR))).contains("notDefinedAnywhere();");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[4] FAIL").contains("[5] UNVERIFIED");
        assertThat(detailsOf(result, "[5]")).contains("core").contains("see line 4");
    }

    @Test
    void missingStoreIsReportedWithoutTheSwitchThatUnlocksIt() {
        Path repo = FixtureRepo.copy("maven-shared");

        Result result = checkOnly(repo, "4");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[4] FAIL").doesNotContain("allowStoreCreation");
        assertThat(detailsOf(result, "[4]")).contains("core: no store: run seed").contains("app: no store: run seed");
    }

    @Test
    void architectureTestOutsideSurefireDefaultIncludesFailsLine5() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Path test = repo.resolve("core/src/test/java/com/acme/core/architecture/ArchitectureTest.java");
        FixtureRepo.write(test.resolveSibling("ArchitectureRulesCheck.java"),
                FixtureRepo.read(test).replace("class ArchitectureTest {", "class ArchitectureRulesCheck {"));
        Files.delete(test);

        Result result = checkOnly(repo, "5");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[5] FAIL");
        assertThat(detailsOf(result, "[5]")).contains("core com.acme.core.architecture.ArchitectureRulesCheck: ")
                .contains("Surefire's default includes would not run ArchitectureRulesCheck")
                .doesNotContain("app com.acme.app");
    }

    @Test
    void reportsDirectoryMovedByTheParentPomPassesEveryLine() {
        Path repo = seeded("maven-shared", CheckIT::moveTheSurefireReports);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).as(result.output()).contains(EVERY_LINE_PASSED);
        assertThat(repo.resolve("app/target/unit-test-reports/TEST-com.acme.app.architecture.ArchitectureTest.xml"))
                .isRegularFile();
    }

    @Test
    void ownSurefireIncludesLeaveLine5Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        configureSurefire(repo, "core", "<includes><include>**/*Test.java</include></includes>");

        Result result = checkOnly(repo, "5");

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.output()).contains("[5] UNVERIFIED");
        assertThat(detailsOf(result, "[5]")).contains("core com.acme.core.architecture.ArchitectureTest: ")
                .contains("the project configures its own Surefire includes/excludes; confirm they run ArchitectureTest")
                .doesNotContain("app com.acme.app");
    }

    @Test
    void surefire353FailsLine5WithTheCause() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("pom.xml"), pom -> pom.replace("<version>3.6.0</version>", "<version>3.5.3</version>"));
        assertThat(FixtureRepo.read(repo.resolve("pom.xml"))).contains("<version>3.5.3</version>");

        Result result = checkOnly(repo, "5");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[5] FAIL 2 architecture test(s) do not run every rule");
        assertThat(detailsOf(result, "[5]"))
                .contains("core com.acme.core.architecture.ArchitectureTest: 0 tests ran")
                .contains("app com.acme.app.architecture.ArchitectureTest: 0 tests ran")
                .contains("core: maven-surefire-plugin 3.5.3")
                .contains("app: maven-surefire-plugin 3.5.3")
                .contains("upgrade it to 3.5.4 or later");
    }

    @Test
    void singleModuleRootRepositoryPassesEveryLine() {
        Path repo = FixtureRepo.copy("maven-single");
        FixtureRepo.edit(repo.resolve("pom.xml"), pom -> pom.replace("  </dependencies>", """
                    <dependency>
                      <groupId>io.github.milczekt1</groupId>
                      <artifactId>corral-rules</artifactId>
                      <version>%s</version>
                      <scope>test</scope>
                    </dependency>
                  </dependencies>""".formatted(VERSION)));
        assertThat(FixtureRepo.read(repo.resolve("pom.xml"))).contains("<artifactId>corral-rules</artifactId>");
        Result configured = SetupProgram.run("configure", repo.toString(), "--select", "LoggingRulesGroup,TestingRulesGroup");
        assertThat(configured.exitCode()).as(configured.output()).isZero();
        assertThat(configured.lines()).contains("wrote: src/test/java/com/acme/shop/architecture/ArchitectureTest.java",
                "wrote: src/test/resources/archunit.properties");
        FixtureRepo.commit(repo);
        seed(repo);
        FixtureRepo.edit(repo.resolve(".github/workflows/build.yml"), workflow -> workflow + STORE_DIFF_STEP);
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).as(result.output()).contains(EVERY_LINE_PASSED);
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void gradleSharedWiringPassesEveryLine() {
        Path repo = seeded("gradle-kts-per-module", CheckIT::shareTheRules);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).as(result.output()).contains(EVERY_LINE_PASSED);
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void gradleSharedWiringMissingStoreEntryFailsLine4() {
        Path repo = seeded("gradle-kts-per-module", CheckIT::shareTheRules);
        dropStoreEntry(repo, "core", "corral.logging.no-system-out");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[4] FAIL");
        assertThat(detailsOf(result, "[4]")).contains(":core").contains("commit the store");
    }

    @Test
    void gradleSharedWiringSkippedRulesFailLine5() {
        Path repo = seeded("gradle-kts-per-module", CheckIT::shareTheRules);
        ignoreTheSharedLoggingRules(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("[5] FAIL");
        assertThat(detailsOf(result, "[5]")).contains("skipped");
    }
}
