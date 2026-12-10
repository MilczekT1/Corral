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

    private static String markerLine() {
        return "// corral-setup:" + "temporary. Setup deletes this file; delete it if you find it.";
    }
}
