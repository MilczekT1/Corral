package io.github.milczekt1.corral.plugin.setup;

import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.CORE_TEST;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.RULES;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.SELECTION;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.configure;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.configureShared;
import static io.github.milczekt1.corral.plugin.setup.ConfigureFixture.strippedCopy;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ConfigureTest {

    @Test
    void aRuleInsideAGroupNamesTheGroup() {
        Result result = configure(strippedCopy(), "--select", "corral.logging.no-system-out");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output())
                .contains("--select names corral.logging.no-system-out, a rule of LoggingRulesGroup; select the group");
    }

    @Test
    void aRuleInsideANestedGroupNamesTheInnermostGroup() {
        Result result = configure(strippedCopy(), "--select", "corral.test.no-junit4");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output())
                .contains("--select names corral.test.no-junit4, a rule of TestingJunitRulesGroup; select the group");
    }

    @Test
    void emptySelectionIsRefused() {
        Result result = configure(strippedCopy(), "--select", "");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("--select names nothing; leave it out to wire LoggingRulesGroup");
    }

    @Test
    void aStandaloneRuleIdSelectsItsRule() {
        Result result = configure(strippedCopy(), "--select", "corral.spring.configuration-properties-must-use-project-prefix");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("the selection needs corral.property-prefix");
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
    }

    @Test
    void existingArchitectureTestIsNotOverwritten() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Files.delete(repo.resolve(RULES));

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
    void absoluteStorePathIsRefused() {
        Result result = configureShared(strippedCopy(), "--store-path", "/var/store");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("--store-path takes a path relative to the module's test working"
                + " directory, not '/var/store'");
    }

    @Test
    void storePathUnderABuildDirectoryIsRefused() {
        for (String path : new String[] {"build/corral-setup-trial", "core=target/store", "out"}) {
            Result result = configureShared(strippedCopy(), "--store-path", path);

            assertThat(result.exitCode()).as(path).isEqualTo(2);
            assertThat(result.output()).as(path).contains("which builds and clean may delete");
        }
    }

    @Test
    void storePathForAModuleOutsideTheBuildIsRefused() {
        Result result = configureShared(strippedCopy(), "--store-path", "nosuch=archunit_store");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("'nosuch' is not a module of the build");
    }

    @Test
    void inheritedConfigTakesExtendOrShadow() {
        Result result = configureShared(strippedCopy(), "--inherited-config", "copy");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("--inherited-config takes extend or shadow, not 'copy'");
    }
}
