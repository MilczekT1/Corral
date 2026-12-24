package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.list;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BuildCommandTest {

    private static final String ARGUMENTS = "wrapper called with:";
    private static final String[] LINT_SKIPS = {"-Dcheckstyle.skip", "-Dpmd.skip", "-Dspotbugs.skip",
        "-Dspotless.check.skip", "-Denforcer.skip"};

    private static Path withEchoingWrapper(String fixture) {
        Path repo = FixtureRepo.copy(fixture);
        Path wrapper = repo.resolve("mvnw");
        FixtureRepo.write(wrapper, "#!/bin/sh\necho \"" + ARGUMENTS + " $*\"\n");
        assertThat(wrapper.toFile().setExecutable(true)).isTrue();
        return repo;
    }

    /** The arguments of each build the command ran, in the order of its {@code log:} lines. */
    private static List<List<String>> builds(Result result) {
        List<String> logs = result.lines().stream().filter(line -> line.startsWith("log: "))
                .map(line -> FixtureRepo.read(Path.of(line.substring("log: ".length())))).toList();
        assertThat(logs).as(result.output()).allSatisfy(log -> assertThat(log).startsWith(ARGUMENTS));
        return logs.stream().map(log -> List.of(log.strip().split(" "))).toList();
    }

    @Test
    void checkSkipsTheLintersOnlyInTheBuildThatCarriesTheCanaries() {
        Path repo = withEchoingWrapper("maven-shared");

        Result result = SetupProgram.run("check", repo.toString(), "--only", "6");

        List<List<String>> builds = builds(result);
        assertThat(builds).as(result.output()).hasSize(3);
        assertThat(builds.get(0)).as("classpath query").contains("test-compile").doesNotContain(LINT_SKIPS);
        assertThat(builds.get(1)).as("canary build").contains(LINT_SKIPS);
        assertThat(builds.get(2)).as("build without canaries").doesNotContain(LINT_SKIPS);
    }

    @Test
    void ruleDryRunSkipsTheLintersAndSeedRunsThem() {
        Path repo = withEchoingWrapper("maven-shared");

        Result ruleDryRun = SetupProgram.run("rule-dry-run", repo.toString(), "--rule",
                "io.github.milczekt1.corral.groups.LoggingRulesGroup");
        Result seed = SetupProgram.run("seed", repo.toString());

        List<List<String>> trialBuilds = builds(ruleDryRun);
        assertThat(trialBuilds).as(ruleDryRun.output()).isNotEmpty();
        assertThat(trialBuilds.get(trialBuilds.size() - 1)).contains(LINT_SKIPS);
        assertThat(builds(seed)).as(seed.output()).singleElement(list(String.class)).doesNotContain(LINT_SKIPS);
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
