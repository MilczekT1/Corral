package io.github.milczekt1.corral.plugin.setup;

import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.AFTER;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.APP_PROPERTIES;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.APP_TEST;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.CORE_PROPERTIES;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.CORE_TEST;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.GENERATED;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.RULES;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.SELECTION;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.configure;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.configureShared;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.strippedCopy;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ConfigureIT {

    private static final String FORMAT_LINE =
            "failureDisplayFormat=io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat\n";
    private static final String STORE_LINE = "freeze.store=io.github.milczekt1.corral.store.EmptyOmittingViolationStore\n";
    private static final String TEAM_STORE = "core/src/test/resources/archunit_store";

    private static final String PER_MODULE_CORE = """
            package com.acme.core.architecture;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.junit.ArchTests;
            import io.github.milczekt1.corral.groups.JavaCorrectnessRulesGroup;
            import io.github.milczekt1.corral.groups.LoggingRulesGroup;
            import io.github.milczekt1.corral.groups.TestingRulesGroup;
            import io.github.milczekt1.corral.scope.CurrentModuleLocations;

            @AnalyzeClasses(locations = CurrentModuleLocations.class)
            class ArchitectureTest {

                @ArchTest
                static final ArchTests testing = ArchTests.in(TestingRulesGroup.class);

                @ArchTest
                static final ArchTests logging = ArchTests.in(LoggingRulesGroup.class);

                @ArchTest
                static final ArchTests javaCorrectness = ArchTests.in(JavaCorrectnessRulesGroup.class);
            }
            """;

    private static final String PER_MODULE_CORE_FIRST_ENTRY = """
            package com.acme.core.architecture;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.junit.ArchTests;
            import io.github.milczekt1.corral.groups.LoggingRulesGroup;
            import io.github.milczekt1.corral.scope.CurrentModuleLocations;

            @AnalyzeClasses(locations = CurrentModuleLocations.class)
            class ArchitectureTest {

                @ArchTest
                static final ArchTests logging = ArchTests.in(LoggingRulesGroup.class);
            }
            """;

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static void teamStore(Path repo, String dir) {
        FixtureRepo.write(repo.resolve(dir).resolve("stored.rules"), "#\n#Thu Dec 10 13:49:33 CET 2026\n"
                + "no\\ classes\\ should\\ access\\ classes\\ that\\ have\\ simple\\ name\\ 'Legacy'=team-uuid\n");
        FixtureRepo.write(repo.resolve(dir).resolve("team-uuid"), "a violation\n");
    }

    @Test
    void sharedWiringReproducesTheAfterState() {
        Path repo = strippedCopy();

        Result result = configureShared(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        for (String file : GENERATED) {
            assertThat(FixtureRepo.read(repo.resolve(file))).as(file).isEqualTo(FixtureRepo.read(Path.of(AFTER + file)));
        }
        assertThat(result.lines()).contains("wrote: " + RULES, "wrote: " + CORE_TEST, "wrote: " + CORE_PROPERTIES);
    }

    @Test
    void perModuleWiringListsTheSelectionInEveryModule() {
        Path repo = strippedCopy();

        Result result = configure(repo, "--select", SELECTION);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(repo.resolve(CORE_TEST))).isEqualTo(PER_MODULE_CORE);
        assertThat(FixtureRepo.read(repo.resolve(APP_TEST)))
                .isEqualTo(PER_MODULE_CORE.replace("com.acme.core.", "com.acme.app."));
        assertThat(repo.resolve(RULES)).doesNotExist();
    }

    @Test
    void withoutSelectEveryModuleWiresTheFirstEntry() {
        Path repo = strippedCopy();

        Result result = configure(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(repo.resolve(CORE_TEST))).isEqualTo(PER_MODULE_CORE_FIRST_ENTRY);
        assertThat(FixtureRepo.read(repo.resolve(APP_TEST)))
                .isEqualTo(PER_MODULE_CORE_FIRST_ENTRY.replace("com.acme.core.", "com.acme.app."));
        assertThat(repo.resolve(RULES)).doesNotExist();
    }

    @Test
    void entryWhoseLibraryNoModuleHasIsRefusedBeforeAnythingIsWritten() {
        Path repo = strippedCopy();

        Result result = configure(repo, "--select", "SpringRulesGroup");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: SpringRulesGroup cannot be proven here: its check plants code "
                + "that uses org.springframework:spring-beans, which no module's build has; select another entry");
        assertThat(repo.resolve(CORE_TEST)).doesNotExist();
        assertThat(repo.resolve(CORE_PROPERTIES)).doesNotExist();
    }

    @Test
    void configuredRepositoryPassesTheLinesWithoutTheArchitectureTests() {
        for (boolean shared : new boolean[] {true, false}) {
            Path repo = strippedCopy();
            Result configured = shared ? configureShared(repo) : configure(repo, "--select", SELECTION);
            assertThat(configured.exitCode()).as(configured.output()).isZero();

            Result result = SetupProgram.run("check", repo.toString(), "--only", "1,2,3,9,12,13");

            assertThat(result.exitCode()).as(result.output()).isZero();
        }
    }

    @Test
    void existingPropertiesAreMergedNotReplaced() {
        Path repo = strippedCopy();
        Path file = repo.resolve(CORE_PROPERTIES);
        FixtureRepo.write(file, "# ours\r\nfreeze.store : com.acme.OwnStore\r\n"
                + "freeze.store.default.allowStoreCreation=true\r\ncustom.key=1\r\n");

        Result result = configureShared(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(file)).isEqualTo("# ours\r\nfreeze.store : com.acme.OwnStore\r\ncustom.key=1\r\n"
                + "freeze.store.default.path=archunit_store\r\n"
                + "failureDisplayFormat=io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat\r\n");
        assertThat(result.lines()).contains(
                "removed: " + CORE_PROPERTIES + " freeze.store.default.allowStoreCreation",
                "updated: " + CORE_PROPERTIES + " (freeze.store.default.path, failureDisplayFormat)");
    }

    @Test
    void storeWriteSwitchSetToFalseIsKept() {
        Path repo = strippedCopy();
        Path file = repo.resolve(CORE_PROPERTIES);
        FixtureRepo.write(file, "freeze.store.default.allowStoreCreation=false\n");

        Result result = configureShared(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(file)).isEqualTo("freeze.store.default.allowStoreCreation=false\n"
                + "freeze.store.default.path=archunit_store\n" + FORMAT_LINE + STORE_LINE);
        assertThat(result.output()).doesNotContain("removed:");
    }

    @Test
    void continuationLinesAreRemovedWithTheirKey() {
        Path repo = strippedCopy();
        Path file = repo.resolve(CORE_PROPERTIES);
        FixtureRepo.write(file, "! keep\nfreeze.refreeze \\\n    =true\nfreeze.store.default.path=\\\n  src/x\nlast=1");

        Result result = configureShared(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(file)).isEqualTo("! keep\nfreeze.store.default.path=\\\n  src/x\nlast=1\n"
                + FORMAT_LINE + STORE_LINE);
        assertThat(result.lines()).contains("removed: " + CORE_PROPERTIES + " freeze.refreeze");
    }

    @Test
    void differentFailureDisplayFormatIsReplaced() {
        Path repo = strippedCopy();
        Path file = repo.resolve(APP_PROPERTIES);
        FixtureRepo.write(file, "failureDisplayFormat  com.acme.Own\nfreeze.store.default.path=x\n"
                + "freeze.store=com.acme.Store\n");

        Result result = configureShared(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(file)).isEqualTo(FORMAT_LINE + "freeze.store.default.path=x\nfreeze.store=com.acme.Store\n");
        assertThat(result.lines()).contains("updated: " + APP_PROPERTIES + " (failureDisplayFormat)");
    }

    @Test
    void refusalNamesOnlyTheLibraryNoModuleHas() {
        Path repo = strippedCopy();
        FixtureRepo.edit(repo.resolve("core/pom.xml"), pom -> pom.replace("  </dependencies>", """
                    <dependency>
                      <groupId>org.springframework</groupId>
                      <artifactId>spring-context</artifactId>
                      <version>7.0.8</version>
                    </dependency>
                  </dependencies>"""));

        Result result = configure(repo, "--select", "NoTransactionalInControllerRule");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: NoTransactionalInControllerRule cannot be proven here: its check "
                + "plants code that uses org.springframework:spring-tx, which no module's build has; select another entry");
    }

    @Test
    void prefixRuleWritesCorralProperties() {
        Path repo = strippedCopy();
        FixtureRepo.edit(repo.resolve("core/pom.xml"), pom -> pom.replace("  </dependencies>", """
                    <dependency>
                      <groupId>org.springframework.boot</groupId>
                      <artifactId>spring-boot</artifactId>
                      <version>4.2.0</version>
                    </dependency>
                  </dependencies>"""));
        FixtureRepo.write(repo.resolve("core/src/test/resources/corral.properties"), "corral.base-package=com.acme\n");

        Result result = configure(repo, "--select", "ConfigurationPropertiesMustUseProjectPrefixRule", "--shared",
                "architecture-rules", "--property-prefix", "acme");

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(repo.resolve("core/src/test/resources/corral.properties")))
                .isEqualTo("corral.base-package=com.acme\ncorral.property-prefix=acme\n");
        assertThat(FixtureRepo.read(repo.resolve("app/src/test/resources/corral.properties")))
                .isEqualTo("corral.property-prefix=acme\n");
        assertThat(FixtureRepo.read(repo.resolve(RULES))).contains("ArchTests.in(ConfigurationPropertiesMustUseProjectPrefixRule.class)")
                .contains("public static final ArchTests configurationPropertiesMustUseProjectPrefix");
    }

    @Test
    void packageOptionGivesAModuleItsBasePackage() {
        Path repo = strippedCopy();
        FixtureRepo.write(repo.resolve("core/src/main/java/org/other/Other.java"),
                "package org.other;\n\nclass Other {\n}\n");

        Result accepted = configureShared(repo, "--package", "core=com.acme.core");

        assertThat(accepted.exitCode()).as(accepted.output()).isZero();
        assertThat(FixtureRepo.read(repo.resolve(CORE_TEST))).startsWith("package com.acme.core.architecture;");
    }

    @Test
    void propertiesFileThatIsNotUtf8IsRefusedRatherThanRewritten() throws IOException {
        Path repo = strippedCopy();
        Path file = repo.resolve(CORE_PROPERTIES);
        byte[] latin1 = "# Prüfung\ncustom.key=1\n".getBytes(StandardCharsets.ISO_8859_1);
        Files.write(file, latin1);

        Result result = configureShared(repo);

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains(CORE_PROPERTIES).contains("UTF-8");
        assertThat(Files.readAllBytes(file)).isEqualTo(latin1);
    }

    @Test
    void storeAtArchUnitsDefaultIsNotReusedWithoutAChoice() {
        Path repo = strippedCopy();
        teamStore(repo, "core/archunit_store");

        Result refused = configureShared(repo);

        assertThat(refused.exitCode()).isEqualTo(2);
        assertThat(refused.output()).contains("error: core already has a freeze store at archunit_store (1 rules);"
                + " pass --store-path archunit_store to reuse it, or --store-path <path> to move it");
        assertThat(repo.resolve(CORE_TEST)).doesNotExist();

        Result reused = configureShared(repo, "--store-path", "archunit_store");

        assertThat(reused.exitCode()).as(reused.output()).isZero();
        assertThat(FixtureRepo.read(repo.resolve(CORE_PROPERTIES))).startsWith("freeze.store.default.path=archunit_store\n");
        assertThat(repo.resolve("core/archunit_store/team-uuid")).isRegularFile();
        assertThat(reused.output()).doesNotContain("moved:");
    }

    @Test
    void storeANamedPathHoldsIsReused() {
        Path repo = strippedCopy();
        teamStore(repo, TEAM_STORE);
        FixtureRepo.write(repo.resolve(CORE_PROPERTIES), "freeze.store.default.path=src/test/resources/archunit_store\n");

        Result result = configureShared(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(repo.resolve(CORE_PROPERTIES)))
                .startsWith("freeze.store.default.path=src/test/resources/archunit_store\n");
        assertThat(repo.resolve(TEAM_STORE).resolve("team-uuid")).isRegularFile();
    }

    @Test
    void storePathMovesTheStore() {
        Path repo = strippedCopy();
        teamStore(repo, TEAM_STORE);

        Result refused = configureShared(repo);
        Result moved = configureShared(repo, "--store-path", "core=archunit_store");

        assertThat(refused.output()).contains("error: core already has a freeze store at src/test/resources/archunit_store"
                + " (1 rules); pass --store-path src/test/resources/archunit_store to reuse it, or --store-path"
                + " archunit_store to move it");
        assertThat(moved.exitCode()).as(moved.output()).isZero();
        assertThat(moved.lines()).contains("moved: core " + TEAM_STORE + " -> core/archunit_store");
        assertThat(repo.resolve("core/archunit_store/team-uuid")).isRegularFile();
        assertThat(repo.resolve(TEAM_STORE)).doesNotExist();
    }

    @Test
    void storeIsNotMovedOntoAnotherStore() {
        Path repo = strippedCopy();
        teamStore(repo, TEAM_STORE);
        FixtureRepo.write(repo.resolve("core/archunit_store/stored.rules"), "");

        Result result = configureShared(repo, "--store-path", "core=archunit_store");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("core cannot move its store to core/archunit_store: it already holds a"
                + " stored.rules");
        assertThat(repo.resolve(TEAM_STORE).resolve("team-uuid")).isRegularFile();
        assertThat(repo.resolve(CORE_TEST)).doesNotExist();
    }

    @Test
    void storePathForOneModuleLeavesTheOthersAtTheDefault() {
        Path repo = strippedCopy();

        Result result = configureShared(repo, "--store-path", "core=build-store");

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(repo.resolve(CORE_PROPERTIES))).startsWith("freeze.store.default.path=build-store\n");
        assertThat(FixtureRepo.read(repo.resolve(APP_PROPERTIES))).startsWith("freeze.store.default.path=archunit_store\n");
    }
}
