package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ConfigureTest {

    private static final String SELECTION = "TestingRulesGroup,LoggingRulesGroup,JavaCorrectnessRulesGroup";
    private static final String AFTER = "src/test/resources/fixtures/after/maven-shared/";
    private static final String RULES = "architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java";
    private static final String CORE_TEST = "core/src/test/java/com/acme/core/architecture/ArchitectureTest.java";
    private static final String APP_TEST = "app/src/test/java/com/acme/app/architecture/ArchitectureTest.java";
    private static final String CORE_PROPERTIES = "core/src/test/resources/archunit.properties";
    private static final String APP_PROPERTIES = "app/src/test/resources/archunit.properties";
    private static final List<String> GENERATED = List.of(RULES, CORE_TEST, APP_TEST, CORE_PROPERTIES, APP_PROPERTIES);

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

    private static Path strippedCopy() {
        Path repo = FixtureRepo.copy("maven-shared");
        for (String file : GENERATED) {
            delete(repo.resolve(file));
        }
        return repo;
    }

    private static void delete(Path file) {
        try {
            Files.delete(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Result configure(Path repo, String... options) {
        String[] args = new String[options.length + 2];
        args[0] = "configure";
        args[1] = repo.toString();
        System.arraycopy(options, 0, args, 2, options.length);
        return SetupProgram.run(args);
    }

    private static Result configureShared(Path repo) {
        return configure(repo, "--select", SELECTION, "--shared", "architecture-rules");
    }

    private static Result configurePerModule(Path repo) {
        return configure(repo, "--select", SELECTION);
    }

    private static void wirePrefixRule(Path repo, String... extra) {
        String[] options = new String[extra.length + 4];
        options[0] = "--select";
        options[1] = "ConfigurationPropertiesMustUseProjectPrefixRule";
        options[2] = "--shared";
        options[3] = "architecture-rules";
        System.arraycopy(extra, 0, options, 4, extra.length);
        Result result = configure(repo, options);
        assertThat(result.exitCode()).as(result.output()).isZero();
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

        Result result = configurePerModule(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(repo.resolve(CORE_TEST))).isEqualTo(PER_MODULE_CORE);
        assertThat(FixtureRepo.read(repo.resolve(APP_TEST)))
                .isEqualTo(PER_MODULE_CORE.replace("com.acme.core.", "com.acme.app."));
        assertThat(repo.resolve(RULES)).doesNotExist();
    }

    @Test
    void configuredRepositoryPassesTheStaticLines() {
        for (boolean shared : new boolean[] {true, false}) {
            Path repo = strippedCopy();
            Result configured = shared ? configureShared(repo) : configurePerModule(repo);
            assertThat(configured.exitCode()).as(configured.output()).isZero();

            Result result = SetupProgram.run("check", repo.toString(), "--only", "1,2,3,9");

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
                + "freeze.store.default.path=src/test/resources/archunit/frozen\r\n"
                + "failureDisplayFormat=io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat\r\n");
        assertThat(result.lines()).contains(
                "removed: " + CORE_PROPERTIES + " freeze.store.default.allowStoreCreation",
                "updated: " + CORE_PROPERTIES + " (freeze.store.default.path, failureDisplayFormat)");
    }

    @Test
    void continuationLinesAreRemovedWithTheirKey() {
        Path repo = strippedCopy();
        Path file = repo.resolve(CORE_PROPERTIES);
        FixtureRepo.write(file, "! keep\nfreeze.refreeze \\\n    =true\nfreeze.store.default.path=\\\n  src/x\nlast=1");

        Result result = configureShared(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(FixtureRepo.read(file)).isEqualTo("! keep\nfreeze.store.default.path=\\\n  src/x\nlast=1\n"
                + "failureDisplayFormat=io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat\n"
                + "freeze.store=io.github.milczekt1.corral.store.EmptyOmittingViolationStore\n");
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
        assertThat(FixtureRepo.read(file)).isEqualTo(
                "failureDisplayFormat=io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat\n"
                        + "freeze.store.default.path=x\nfreeze.store=com.acme.Store\n");
        assertThat(result.lines()).contains("updated: " + APP_PROPERTIES + " (failureDisplayFormat)");
    }

    @Test
    void prefixRuleWritesCorralProperties() {
        Path repo = strippedCopy();
        FixtureRepo.write(repo.resolve("core/src/test/resources/corral.properties"), "corral.base-package=com.acme\n");

        wirePrefixRule(repo, "--property-prefix", "acme");

        assertThat(FixtureRepo.read(repo.resolve("core/src/test/resources/corral.properties")))
                .isEqualTo("corral.base-package=com.acme\ncorral.property-prefix=acme\n");
        assertThat(FixtureRepo.read(repo.resolve("app/src/test/resources/corral.properties")))
                .isEqualTo("corral.property-prefix=acme\n");
        assertThat(FixtureRepo.read(repo.resolve(RULES))).contains("ArchTests.in(ConfigurationPropertiesMustUseProjectPrefixRule.class)")
                .contains("public static final ArchTests configurationPropertiesMustUseProjectPrefix");
    }

    @Test
    void unknownSelectionIsRefused() {
        Result result = configure(strippedCopy(), "--select", "NoSuchRule");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("NoSuchRule");
    }

    @Test
    void testingWithASubGroupIsRefused() {
        Result result = configure(strippedCopy(), "--select", "TestingRulesGroup,TestingJunitRulesGroup");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("TestingRulesGroup").contains("TestingJunitRulesGroup");
    }

    @Test
    void prefixRuleWithoutPrefixIsRefused() {
        Path repo = strippedCopy();

        Result result = configure(repo, "--select", "ConfigurationPropertiesMustUseProjectPrefixRule");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("--property-prefix");
        assertThat(repo.resolve(CORE_TEST)).doesNotExist();
    }

    @Test
    void invalidPrefixIsRefused() {
        Result result = configure(strippedCopy(), "--select", "ConfigurationPropertiesMustUseProjectPrefixRule",
                "--property-prefix", "Acme");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("Acme");
    }

    @Test
    void moduleWithoutBasePackageNeedsPackageOption() {
        Path repo = strippedCopy();
        FixtureRepo.write(repo.resolve("core/src/main/java/org/other/Other.java"),
                "package org.other;\n\nclass Other {\n}\n");

        Result refused = configureShared(repo);

        assertThat(refused.exitCode()).isEqualTo(2);
        assertThat(refused.output()).contains("core").contains("--package");

        Result accepted = configure(repo, "--select", SELECTION, "--shared", "architecture-rules",
                "--package", "core=com.acme.core");

        assertThat(accepted.exitCode()).as(accepted.output()).isZero();
        assertThat(FixtureRepo.read(repo.resolve(CORE_TEST))).startsWith("package com.acme.core.architecture;");
    }

    @Test
    void existingArchitectureTestIsNotOverwritten() {
        Path repo = FixtureRepo.copy("maven-shared");
        delete(repo.resolve(RULES));

        Result result = configureShared(repo);

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains(CORE_TEST);
    }

    @Test
    void existingArchitectureRulesAreNotOverwritten() {
        Path repo = strippedCopy();
        FixtureRepo.write(repo.resolve(RULES), "package com.acme.architecture;\n");

        Result result = configureShared(repo);

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains(RULES);
        assertThat(repo.resolve(CORE_TEST)).doesNotExist();
    }

    @Test
    void sharedModuleMustBeInTheBuild() {
        Result result = configure(strippedCopy(), "--select", SELECTION, "--shared", "nosuch");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("nosuch");
    }

    @Test
    void leftoverFromAnInterruptedRunIsRefused() {
        Path repo = strippedCopy();
        FixtureRepo.leftoverDryRunTest(repo, "core");

        Result result = configureShared(repo);

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).startsWith("error: ")
                .contains("core/src/test/java/corralsetup/dryrun/CorralSetupDryRunTest.java").contains("run clean");
        assertThat(repo.resolve(CORE_TEST)).doesNotExist();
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
}
