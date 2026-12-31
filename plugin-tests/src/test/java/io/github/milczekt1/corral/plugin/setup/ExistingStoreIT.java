package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class ExistingStoreIT {

    private static final String VERSION = System.getProperty("corral.version");
    private static final String SELECTION = "LoggingRulesGroup,TestingRulesGroup";
    private static final String SHARED = "testing/src/testFixtures/resources/archunit.properties";
    private static final String SHARED_TEXT = "freeze.store.default.path=src/test/resources/archunit_store\n"
            + "freeze.store.default.allowStoreCreation=false\n";
    private static final String CORRAL_KEYS =
            "failureDisplayFormat=io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat\n"
                    + "freeze.store=io.github.milczekt1.corral.store.EmptyOmittingViolationStore\n";
    private static final String CORE_STORE = "core/src/test/resources/archunit_store";
    private static final String TEAM_FILE = "5d0c4e2a-7b1f-4c3e-9a8d-2f6e1b0c9d47";
    private static final String TEAM_RULE = "no classes should access classes that have simple name 'Legacy'";
    private static final String TEAM_LINE =
            "no\\ classes\\ should\\ access\\ classes\\ that\\ have\\ simple\\ name\\ 'Legacy'=" + TEAM_FILE;
    private static final String STORE_DIFF_STEP = """
                  - name: Check the build left the freeze stores unchanged
                    run: |
                      changed=$(git status --porcelain -- ':(glob)**/src/test/resources/archunit_store/**')
                      if [ -n "$changed" ]; then
                        echo "::error::The build changed the freeze store."
                        exit 1
                      fi
            """;

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Path sharedFixturesWithCorral() {
        Path repo = FixtureRepo.copy("gradle-shared-fixtures");
        for (String module : List.of("core", "app")) {
            FixtureRepo.edit(repo.resolve(module).resolve("build.gradle.kts"), text -> text.replace(
                    "    testImplementation(testFixtures(project(\":testing\")))\n",
                    "    testImplementation(testFixtures(project(\":testing\")))\n"
                            + "    testImplementation(\"io.github.milczekt1:corral-rules:" + VERSION + "\")\n"));
            assertThat(FixtureRepo.read(repo.resolve(module).resolve("build.gradle.kts"))).contains("corral-rules");
        }
        FixtureRepo.commit(repo);
        return repo;
    }

    private static Result program(Path repo, String command, String... options) {
        List<String> args = new ArrayList<>(List.of(command, repo.toString()));
        args.addAll(List.of(options));
        return SetupProgram.runProcess(repo, Map.of(), args.toArray(String[]::new));
    }

    private static void succeeds(Result result) {
        assertThat(result.exitCode()).as(result.output()).isZero();
    }

    @Test
    @Tag("gradle")
    void detectReportsTheSharedFileAndTheTeamStore() {
        Result result = program(FixtureRepo.copy("gradle-shared-fixtures"), "detect");

        succeeds(result);
        assertThat(result.lines()).contains(
                "existing: :core archunit.properties " + SHARED + " inherited-from :testing"
                        + " keys=freeze.store.default.allowStoreCreation,freeze.store.default.path",
                "existing: :core store-path " + CORE_STORE + " configured",
                "existing: :core freeze-store " + CORE_STORE + " rules=1 non-corral=1",
                "existing: :app store-path app/src/test/resources/archunit_store configured");
    }

    @Test
    @Tag("gradle")
    void configureAsksWhatToDoWithTheSharedFile() {
        Path repo = sharedFixturesWithCorral();

        Result result = program(repo, "configure", "--select", SELECTION);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).contains("error: :core reads " + SHARED + " from :testing; pass --inherited-config"
                + " extend to add Corral's keys to that file, or --inherited-config shadow to write"
                + " core/src/test/resources/archunit.properties, which hides it");
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    @Tag("gradle")
    void extendingTheSharedFileKeepsTheTeamStoreAndPassesEveryLine() throws IOException {
        Path repo = sharedFixturesWithCorral();
        String violations = FixtureRepo.read(repo.resolve(CORE_STORE).resolve(TEAM_FILE));

        Result configured = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend");
        FixtureRepo.commit(repo);
        Result seeded = program(repo, "seed");
        FixtureRepo.commit(repo);
        FixtureRepo.edit(repo.resolve(".github/workflows/build.yml"), workflow -> workflow + STORE_DIFF_STEP);
        FixtureRepo.commit(repo);
        Result checked = program(repo, "check", "--strict");

        succeeds(configured);
        assertThat(configured.lines()).contains("updated: " + SHARED + " (failureDisplayFormat, freeze.store)");
        assertThat(FixtureRepo.read(repo.resolve(SHARED))).isEqualTo(SHARED_TEXT + CORRAL_KEYS);
        assertThat(repo.resolve("core/src/test/resources/archunit.properties")).doesNotExist();
        succeeds(seeded);
        assertThat(seeded.lines()).contains("frozen: :app corral.logging.no-system-out=1",
                "rewritten: :core " + CORE_STORE + "/stored.rules (sorted by rule, date header dropped)");
        assertThat(seeded.output()).doesNotContain("refrozen:");
        assertThat(Files.readAllLines(repo.resolve(CORE_STORE).resolve("stored.rules"))).contains(TEAM_LINE);
        assertThat(FixtureRepo.read(repo.resolve(CORE_STORE).resolve(TEAM_FILE))).isEqualTo(violations);
        succeeds(checked);
        assertThat(checked.lines()).contains("result: 0 failed, 0 unverified, 13 passed");
    }

    @Test
    @Tag("gradle")
    void shadowingWritesAFilePerModuleThatKeepsTheTeamKeys() {
        Path repo = sharedFixturesWithCorral();

        Result configured = program(repo, "configure", "--select", SELECTION, "--inherited-config", "shadow");
        Result checked = program(repo, "check", "--only", "2,12,13");

        succeeds(configured);
        assertThat(configured.lines()).contains("wrote: core/src/test/resources/archunit.properties",
                "shadows: :core " + SHARED, "shadows: :app " + SHARED);
        assertThat(FixtureRepo.read(repo.resolve("core/src/test/resources/archunit.properties")))
                .isEqualTo(SHARED_TEXT + CORRAL_KEYS);
        assertThat(FixtureRepo.read(repo.resolve(SHARED))).isEqualTo(SHARED_TEXT);
        succeeds(checked);
    }

    @Test
    @Tag("gradle")
    void anOwnFileThatAlreadyHidesTheSharedOneIsReportedAsShadowing() {
        Path repo = sharedFixturesWithCorral();
        FixtureRepo.write(repo.resolve("core/src/test/resources/archunit.properties"), SHARED_TEXT);
        FixtureRepo.commit(repo);

        Result configured = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend");

        succeeds(configured);
        assertThat(configured.lines()).contains(
                "updated: core/src/test/resources/archunit.properties (failureDisplayFormat, freeze.store)",
                "updated: " + SHARED + " (failureDisplayFormat, freeze.store)",
                "shadows: :core " + SHARED);
        assertThat(configured.output()).doesNotContain("shadows: :app");
    }

    @Test
    @Tag("gradle")
    void seedReportsTheViolationFileOfARuleWithNoViolationsLeft() throws IOException {
        Path repo = sharedFixturesWithCorral();
        succeeds(program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend"));
        succeeds(program(repo, "seed"));
        String appStore = "app/src/test/resources/archunit_store";
        String noSystemOut = Files.readAllLines(repo.resolve(appStore).resolve("stored.rules")).stream()
                .filter(line -> line.startsWith("corral.logging.no-system-out=")).findFirst().orElseThrow()
                .substring("corral.logging.no-system-out=".length());
        FixtureRepo.edit(repo.resolve("app/src/main/java/com/acme/app/Checkout.java"),
                text -> text.replace("System.out.println(\"paid\");", ""));
        FixtureRepo.commit(repo);

        Result seeded = program(repo, "seed");

        succeeds(seeded);
        assertThat(seeded.lines()).contains("deleted: :app " + appStore + "/" + noSystemOut + " (no violations)");
        assertThat(repo.resolve(appStore).resolve(noSystemOut)).doesNotExist();
    }

    @Test
    @Tag("gradle")
    void shadowRefusesAStorePathOtherThanTheSharedOne() {
        Path repo = sharedFixturesWithCorral();

        Result result = program(repo, "configure", "--select", SELECTION, "--inherited-config", "shadow",
                "--store-path", "archunit_store");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).contains("error: :core: a shadow copy keeps the store path " + SHARED
                + " names, src/test/resources/archunit_store; to change it, pass --inherited-config extend with"
                + " --store-path");
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    @Tag("gradle")
    void movingTheSharedStorePathMovesTheTeamStore() {
        Path repo = sharedFixturesWithCorral();

        Result configured = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend",
                "--store-path", "archunit_store");
        Result checked = program(repo, "check", "--only", "2,12");

        succeeds(configured);
        assertThat(configured.lines()).contains("moved: :core " + CORE_STORE + " -> core/archunit_store");
        assertThat(FixtureRepo.read(repo.resolve(SHARED))).startsWith("freeze.store.default.path=archunit_store\n");
        assertThat(repo.resolve("core/archunit_store").resolve(TEAM_FILE)).isRegularFile();
        succeeds(checked);
    }

    @Test
    @Tag("gradle")
    void perModuleFilesWithAnotherStorePathFailLines12And13AndSeedReportsTheReFreeze() {
        Path repo = sharedFixturesWithCorral();
        succeeds(program(repo, "configure", "--select", SELECTION, "--inherited-config", "shadow"));
        for (String module : List.of("core", "app")) {
            FixtureRepo.write(repo.resolve(module).resolve("src/test/resources/archunit.properties"),
                    "freeze.store.default.path=src/test/resources/archunit/frozen\n" + CORRAL_KEYS);
        }
        FixtureRepo.write(repo.resolve("core/src/test/java/com/acme/core/architecture/ArchitectureTest.java"), """
                package com.acme.core.architecture;

                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.junit.ArchTests;
                import com.tngtech.archunit.lang.ArchRule;
                import com.tngtech.archunit.library.freeze.FreezingArchRule;
                import io.github.milczekt1.corral.groups.LoggingRulesGroup;
                import io.github.milczekt1.corral.groups.TestingRulesGroup;
                import io.github.milczekt1.corral.scope.CurrentModuleLocations;

                @AnalyzeClasses(locations = CurrentModuleLocations.class)
                class ArchitectureTest {

                    @ArchTest
                    static final ArchTests logging = ArchTests.in(LoggingRulesGroup.class);

                    @ArchTest
                    static final ArchTests testing = ArchTests.in(TestingRulesGroup.class);

                    @ArchTest
                    static final ArchRule legacy = FreezingArchRule.freeze(
                            noClasses().should().accessClassesThat().haveSimpleName("Legacy"));
                }
                """);
        FixtureRepo.commit(repo);

        Result seeded = program(repo, "seed");
        Result checked = program(repo, "check", "--only", "12,13");

        assertThat(seeded.exitCode()).as(seeded.output()).isEqualTo(1);
        assertThat(seeded.lines()).contains("refrozen: :core " + TEAM_RULE + "=1 (already recorded in " + CORE_STORE + ")");
        assertThat(checked.exitCode()).as(checked.output()).isEqualTo(1);
        assertThat(checked.output()).contains("[12] FAIL").contains("[13] FAIL")
                .contains(":core: " + CORE_STORE + " holds a freeze store (1 rules) that the build does not read")
                .contains(":core: core/src/test/resources/archunit.properties hides " + SHARED + " and does not carry"
                        + " over freeze.store.default.allowStoreCreation, freeze.store.default.path (different value)");
    }

    @Test
    @Tag("gradle")
    void storePathThatResolvesOutsideTheModuleIsRefused() {
        Path repo = sharedFixturesWithCorral();
        FixtureRepo.write(repo.resolve("app/src/test/resources/archunit_store/stored.rules"), "app.rule=app-uuid\n");
        FixtureRepo.write(repo.resolve("app/src/test/resources/archunit_store/app-uuid"), "a violation\n");
        for (String module : List.of("core", "app")) {
            FixtureRepo.edit(repo.resolve(module).resolve("build.gradle.kts"),
                    text -> text + "\ntasks.test {\n    workingDir = rootProject.projectDir\n}\n");
        }
        FixtureRepo.commit(repo);

        Result result = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend",
                "--store-path", "merged");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).contains("error: --store-path merged resolves to merged against :app's test working"
                + " directory ., outside the module or in a build output, nested module or checkout, where seed and"
                + " check do not look for stores");
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    @Tag("gradle")
    void storePathThatReusesAStoreAboveTheWorkingDirectoryIsAccepted() {
        Path repo = sharedFixturesWithCorral();
        for (String module : List.of("core", "app")) {
            FixtureRepo.edit(repo.resolve(module).resolve("build.gradle.kts"),
                    text -> text + "\ntasks.test {\n    workingDir = file(\"sandbox\")\n}\n");
        }
        FixtureRepo.commit(repo);
        String reuse = "../src/test/resources/archunit_store";

        Result asked = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend");
        Result outside = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend",
                "--store-path", "../../" + reuse);
        Result reused = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend",
                "--store-path", "detour/../" + reuse);

        assertThat(asked.lines()).contains("error: :core already has a freeze store at " + reuse + " (1 rules); pass"
                + " --store-path " + reuse + " to reuse it, or --store-path archunit_store to move it");
        assertThat(outside.exitCode()).as(outside.output()).isEqualTo(2);
        assertThat(outside.output()).contains("error: --store-path ../../" + reuse + " resolves to");
        succeeds(reused);
        assertThat(reused.output()).doesNotContain("moved:");
        assertThat(FixtureRepo.read(repo.resolve(SHARED))).startsWith("freeze.store.default.path=" + reuse + "\n");
    }

    @Test
    @Tag("gradle")
    void storePathInTheBuildOutputOrThroughALinkOutOfTheModuleIsRefused() throws IOException {
        Path repo = sharedFixturesWithCorral();
        FixtureRepo.edit(repo.resolve("core/build.gradle.kts"),
                text -> text + "\nlayout.buildDirectory.set(file(\"out-custom\"))\n");
        FixtureRepo.edit(repo.resolve(".gitignore"), text -> text + "out-custom/\n");
        Files.createDirectories(repo.resolve("elsewhere"));
        Files.createSymbolicLink(repo.resolve("core/store-location"), Path.of("../elsewhere"));
        FixtureRepo.commit(repo);

        Result inOutput = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend",
                "--store-path", ":core=out-custom/team-store");
        Result throughLink = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend",
                "--store-path", ":core=store-location/team-store");

        assertThat(inOutput.exitCode()).as(inOutput.output()).isEqualTo(2);
        assertThat(inOutput.output()).contains("error: --store-path out-custom/team-store resolves to"
                + " core/out-custom/team-store");
        assertThat(throughLink.exitCode()).as(throughLink.output()).isEqualTo(2);
        assertThat(throughLink.output()).contains("error: --store-path store-location/team-store resolves to"
                + " core/store-location/team-store");
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
        assertThat(repo.resolve(CORE_STORE).resolve(TEAM_FILE)).isRegularFile();
    }

    @Test
    @Tag("gradle")
    void aFileTheBuildLeavesOutOfTheTestResourcesIsNotRead() {
        Path repo = FixtureRepo.copy("gradle-shared-fixtures");
        FixtureRepo.write(repo.resolve("core/src/test/resources/archunit.properties"), "freeze.store.default.path=x\n");
        FixtureRepo.edit(repo.resolve("core/build.gradle.kts"),
                text -> text + "\ntasks.processTestResources {\n    exclude(\"archunit.properties\")\n}\n");
        FixtureRepo.commit(repo);

        Result result = program(repo, "detect");

        succeeds(result);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("existing: :core archunit.properties " + SHARED
                + " inherited-from :testing"));
    }

    @Test
    void mavenModuleWithItsOwnBuildDirectoryIsAnswered() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core/pom.xml"), pom -> pom.replace("</project>",
                "  <build>\n    <directory>${project.basedir}/out</directory>\n  </build>\n</project>"));
        FixtureRepo.commit(repo);

        Result result = program(repo, "detect");

        succeeds(result);
        assertThat(result.lines()).contains("existing: core archunit.properties core/src/test/resources/archunit.properties"
                + " own keys=failureDisplayFormat,freeze.store,freeze.store.default.path");
    }

    @Test
    void detectListsAStoreOutsideTheModule() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core/src/test/resources/archunit.properties"), text -> text.replace(
                "freeze.store.default.path=archunit_store", "freeze.store.default.path=../shared-store"));
        FixtureRepo.write(repo.resolve("shared-store/stored.rules"), "corral.logging.no-system-out=x\n");
        FixtureRepo.commit(repo);

        Result result = program(repo, "detect");

        succeeds(result);
        assertThat(result.lines()).contains("existing: core store-path shared-store configured",
                "existing: core freeze-store shared-store rules=1 non-corral=0");
    }

    @Test
    void mavenTestJarSharesItsArchunitProperties() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core/pom.xml"), pom -> pom.replace("</project>", """
                  <build>
                    <plugins>
                      <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-jar-plugin</artifactId>
                        <executions>
                          <execution>
                            <goals>
                              <goal>test-jar</goal>
                            </goals>
                          </execution>
                        </executions>
                      </plugin>
                    </plugins>
                  </build>
                </project>"""));
        FixtureRepo.edit(repo.resolve("app/pom.xml"), pom -> pom.replace("  </dependencies>", """
                    <dependency>
                      <groupId>com.acme</groupId>
                      <artifactId>core</artifactId>
                      <version>${project.version}</version>
                      <type>test-jar</type>
                      <scope>test</scope>
                    </dependency>
                  </dependencies>"""));
        Files.delete(repo.resolve("app/src/test/resources/archunit.properties"));
        FixtureRepo.commit(repo);

        Result detected = program(repo, "detect");
        Result checked = program(repo, "check", "--only", "2,13");

        succeeds(detected);
        assertThat(detected.lines()).contains("existing: app archunit.properties core/src/test/resources/archunit.properties"
                + " inherited-from core keys=failureDisplayFormat,freeze.store,freeze.store.default.path");
        succeeds(checked);
    }

    @Test
    @Tag("gradle")
    void aFailedWritePutsBackEveryStoreAndFile() throws IOException {
        Path repo = sharedFixturesWithCorral();
        FixtureRepo.write(repo.resolve("core/src/test/java/com/acme/core/architecture"), "a file where configure needs"
                + " a package directory\n");
        FixtureRepo.commit(repo);

        Result result = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend",
                "--store-path", "archunit_store");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: cannot write core/src/test/java/com/acme/core/architecture/"
                + "ArchitectureTest.java", "configure put back every store and file it changed");
        assertThat(repo.resolve("app/src/test/java/com/acme/app/architecture/ArchitectureTest.java")).doesNotExist();
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
        assertThat(repo.resolve(CORE_STORE).resolve(TEAM_FILE)).isRegularFile();
    }

    @Test
    @Tag("gradle")
    void shadowingAFileTheBuildLeavesOutIsRefused() {
        Path repo = sharedFixturesWithCorral();
        FixtureRepo.write(repo.resolve("core/src/test/resources/archunit.properties"), "freeze.store.default.path=x\n");
        FixtureRepo.edit(repo.resolve("core/build.gradle.kts"),
                text -> text + "\ntasks.processTestResources {\n    exclude(\"archunit.properties\")\n}\n");
        FixtureRepo.commit(repo);

        Result result = program(repo, "configure", "--select", SELECTION, "--inherited-config", "shadow");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: :core: core/src/test/resources/archunit.properties exists, but"
                + " the test run does not read it; it reads " + SHARED);
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    @Tag("gradle")
    void aStoreCopyInACustomBuildDirectoryIsNotASecondStore() {
        Path repo = sharedFixturesWithCorral();
        FixtureRepo.edit(repo.resolve("core/build.gradle.kts"),
                text -> text + "\nlayout.buildDirectory.set(file(\"out-custom\"))\n");
        FixtureRepo.edit(repo.resolve(".gitignore"), text -> text + "out-custom/\n");
        FixtureRepo.commit(repo);

        Result configured = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend");
        Result checked = program(repo, "check", "--only", "12");

        succeeds(configured);
        assertThat(repo.resolve("core/out-custom/resources/test/archunit_store/stored.rules")).isRegularFile();
        succeeds(checked);
    }

    private static Path storesIn(String coreStorePath, String populated) {
        Path repo = ConfigureFixture.strippedCopy();
        FixtureRepo.write(repo.resolve("core/src/test/resources/archunit.properties"),
                "freeze.store.default.path=" + coreStorePath + "\n");
        FixtureRepo.write(repo.resolve("app/src/test/resources/archunit.properties"),
                "freeze.store.default.path=archunit_store\n");
        FixtureRepo.write(repo.resolve(populated).resolve("stored.rules"), "corral.logging.no-system-out=x\n");
        FixtureRepo.commit(repo);
        return repo;
    }

    @Test
    void aStoreOutsideTheModuleKeepsItsPath() {
        Path repo = storesIn("../shared-store", "shared-store");

        Result result = ConfigureFixture.configureShared(repo, "--store-path", "core=archunit_store");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: core reads the freeze store at shared-store (1 rules), which lies"
                + " outside the module, so configure cannot move it; leave out --store-path for core to keep it");
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void aStoreAnotherModuleReadsKeepsItsPath() {
        Path repo = storesIn("../app/archunit_store", "app/archunit_store");

        Result result = ConfigureFixture.configureShared(repo, "--store-path", "app=moved");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: app reads the freeze store at app/archunit_store (1 rules), which"
                + " another module reads too, so configure cannot move it");
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
        assertThat(repo.resolve("app/archunit_store/stored.rules")).isRegularFile();
    }

    @Test
    void mavenStorePathsResolveAgainstSurefiresWorkingDirectory() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core/pom.xml"), pom -> pom.replace("</project>", """
                  <build>
                    <plugins>
                      <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-surefire-plugin</artifactId>
                        <configuration>
                          <workingDirectory>${project.basedir}/sandbox</workingDirectory>
                        </configuration>
                      </plugin>
                    </plugins>
                  </build>
                </project>"""));
        FixtureRepo.edit(repo.resolve("app/pom.xml"), pom -> pom.replace("</project>", """
                  <build>
                    <plugins>
                      <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-surefire-plugin</artifactId>
                        <executions>
                          <execution>
                            <id>default-test</id>
                            <configuration>
                              <workingDirectory>${project.basedir}/forked</workingDirectory>
                            </configuration>
                          </execution>
                        </executions>
                      </plugin>
                    </plugins>
                  </build>
                </project>"""));
        FixtureRepo.commit(repo);

        Result detected = program(repo, "detect");

        succeeds(detected);
        assertThat(detected.lines()).contains("existing: core store-path core/sandbox/archunit_store configured",
                "existing: app store-path app/forked/archunit_store configured");
    }

    @Test
    @Tag("gradle")
    void aStoreHoldingAFileConfigureWritesIsNotMoved() throws IOException {
        Path repo = sharedFixturesWithCorral();
        try (Stream<Path> files = Files.list(repo.resolve(CORE_STORE))) {
            for (Path file : files.toList()) {
                Files.delete(file);
            }
        }
        FixtureRepo.write(repo.resolve("testing/src/testFixtures/resources/archunit.properties"),
                "freeze.store.default.path=src/test/resources\nfreeze.store.default.allowStoreCreation=false\n");
        FixtureRepo.write(repo.resolve("core/src/test/resources/stored.rules"), TEAM_LINE + "\n");
        FixtureRepo.write(repo.resolve("core/src/test/resources/archunit.properties"),
                "freeze.store.default.path=src/test/resources\n");
        FixtureRepo.commit(repo);

        Result result = program(repo, "configure", "--select", SELECTION, "--inherited-config", "extend",
                "--store-path", ":core=archunit_store");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: :core cannot move its store from core/src/test/resources: it holds"
                + " core/src/test/resources/archunit.properties, which configure writes; move the store by hand");
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }
}
