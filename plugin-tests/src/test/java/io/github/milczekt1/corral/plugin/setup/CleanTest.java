package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class CleanTest {

    private static final String DRY_RUN_TEST = "core/src/test/java/corralsetup/dryrun/CorralSetupDryRunTest.java";
    private static final String CANARY = "core/src/main/java/corralsetup/canary/CorralSetupCanaryLoggingRulesGroup.java";
    private static final String UNMARKED = "core/src/main/java/corralsetup/canary/Kept.java";
    private static final String STALE_CLASSES = "core/target/test-classes/corralsetup";

    @Test
    void cleanDeletesMarkedFilesOnly() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve(DRY_RUN_TEST), markerLine() + "\npackage corralsetup.dryrun;\n");
        FixtureRepo.write(repo.resolve(CANARY), markerLine() + "\npackage corralsetup.canary;\n");
        FixtureRepo.write(repo.resolve(UNMARKED), "package corralsetup.canary;\n\nclass Kept {\n}\n");

        Result result = SetupProgram.run("clean", repo.toString());

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).containsExactly("deleted: " + CANARY, "deleted: " + DRY_RUN_TEST);
        assertThat(repo.resolve(DRY_RUN_TEST)).doesNotExist();
        assertThat(repo.resolve(CANARY)).doesNotExist();
        assertThat(repo.resolve(UNMARKED)).exists();
        assertThat(repo.resolve("core/src/test/java/corralsetup")).doesNotExist();
    }

    @Test
    void cleanDeletesTheCompiledClassesOfMarkedFiles() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve(DRY_RUN_TEST), markerLine() + "\npackage corralsetup.dryrun;\n");
        FixtureRepo.write(repo.resolve(STALE_CLASSES + "/dryrun/CorralSetupDryRunTest.class"), "stale");
        FixtureRepo.write(repo.resolve(STALE_CLASSES + "/dryrun/CorralSetupDryRunTest$1.class"), "stale");

        Result result = SetupProgram.run("clean", repo.toString());

        assertThat(result.lines()).containsExactly("deleted: " + DRY_RUN_TEST);
        assertThat(repo.resolve(STALE_CLASSES)).doesNotExist();
    }

    @Test
    void aFileQuotingTheMarkerBelowItsFirstLineIsKept() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path quoting = repo.resolve("core/src/test/java/com/acme/core/MarkerQuote.java");
        FixtureRepo.write(quoting, "package com.acme.core;\n\nclass MarkerQuote {\n    // " + markerLine() + "\n}\n");

        Result clean = SetupProgram.run("clean", repo.toString());
        Result line11 = SetupProgram.run("check", repo.toString(), "--only", "11");

        assertThat(clean.lines()).isEmpty();
        assertThat(quoting).exists();
        assertThat(line11.output()).contains("[11] PASS");
    }

    @Test
    void cleanDeletesAPlantedExampleInATeamPackage() {
        Path repo = FixtureRepo.copy("maven-shared");
        String example = "core/src/main/java/com/acme/core/api/TaxCalculator.java";
        FixtureRepo.write(repo.resolve(example),
                markerLine() + "\npackage com.acme.core.api;\n\nclass TaxCalculator {\n}\n");
        FixtureRepo.write(repo.resolve("core/target/classes/com/acme/core/api/TaxCalculator.class"), "stale");

        Result result = SetupProgram.run("clean", repo.toString());

        assertThat(result.lines()).containsExactly("deleted: " + example);
        assertThat(repo.resolve("core/src/main/java/com/acme/core/api")).doesNotExist();
        assertThat(repo.resolve("core/src/main/java/com/acme/core/PriceCalculator.java")).exists();
        assertThat(repo.resolve("core/target/classes/com/acme/core/api")).doesNotExist();
    }

    @Test
    void cleanDeletesTheThrowawayStoresOfAnInterruptedRun() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/target/corral-setup-trial/stored.rules"), "");
        FixtureRepo.write(repo.resolve("app/build/corral-setup-dry-run/stored.rules"), "");
        FixtureRepo.write(repo.resolve("core/target/archunit/stored.rules"), "");

        Result result = SetupProgram.run("clean", repo.toString());

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).containsExactly("deleted: app/build/corral-setup-dry-run",
                "deleted: core/target/corral-setup-trial");
        assertThat(repo.resolve("core/target/corral-setup-trial")).doesNotExist();
        assertThat(repo.resolve("app/build/corral-setup-dry-run")).doesNotExist();
        assertThat(repo.resolve("core/target/archunit/stored.rules")).exists();
    }

    private static String markerLine() {
        return FixtureRepo.markerLine();
    }
}
