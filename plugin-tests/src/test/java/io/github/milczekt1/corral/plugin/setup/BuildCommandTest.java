package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BuildCommandTest {

    private static final String ARGUMENTS = "wrapper called with:";

    @Test
    void mavenBuildsSkipTheLintersBoundToTheirPhases() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path wrapper = repo.resolve("mvnw");
        FixtureRepo.write(wrapper, "#!/bin/sh\necho \"" + ARGUMENTS + " $*\"\n");
        assertThat(wrapper.toFile().setExecutable(true)).isTrue();

        Result result = SetupProgram.run("check", repo.toString(), "--only", "5");

        List<String> logs = result.lines().stream().filter(line -> line.startsWith("log: "))
                .map(line -> FixtureRepo.read(Path.of(line.substring("log: ".length())))).toList();
        assertThat(logs).as(result.output()).hasSize(2);
        assertThat(logs).allSatisfy(log -> assertThat(log).startsWith(ARGUMENTS));
        assertThat(logs).allSatisfy(log -> assertThat(log.strip().split(" ")).contains("-Dcheckstyle.skip",
                "-Dpmd.skip", "-Dspotbugs.skip", "-Dspotless.check.skip", "-Denforcer.skip"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "soon", "1.5"})
    void aTimeoutThatIsNotAPositiveWholeNumberOfMinutesIsRefused(String timeout) {
        Path repo = FixtureRepo.copy("maven-shared");

        Result result = SetupProgram.run("check", repo.toString(), "--only", "5", "--timeout", timeout);

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.lines()).as(result.output())
                .anyMatch(line -> line.startsWith("error:") && line.contains("--timeout"));
    }

    @Test
    void aBuildIsNotCutOffWhenNoTimeoutIsGiven() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path wrapper = repo.resolve("mvnw");
        FixtureRepo.write(wrapper, "#!/bin/sh\nsleep 3\necho finished\n");
        assertThat(wrapper.toFile().setExecutable(true)).isTrue();

        Result result = SetupProgram.run("check", repo.toString(), "--only", "5");

        assertThat(result.output()).doesNotContain("timed out");
    }

    @Test
    void aBuildFasterThanTheTimeoutIsAccepted() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path wrapper = repo.resolve("mvnw");
        FixtureRepo.write(wrapper, "#!/bin/sh\necho finished\n");
        assertThat(wrapper.toFile().setExecutable(true)).isTrue();

        Result result = SetupProgram.run("check", repo.toString(), "--only", "5", "--timeout", "1");

        assertThat(result.output()).doesNotContain("--timeout").doesNotContain("timed out");
        assertThat(result.lines()).anyMatch(line -> line.startsWith("log: "));
    }
}
