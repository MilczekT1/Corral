package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class EnforceCommandsTest {

    private static final String RULE = "com.acme.architecture.NoCalculatorSuffixRule";

    private static Path repoWithRule() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(
                repo.resolve("architecture-rules/src/main/java/com/acme/architecture/NoCalculatorSuffixRule.java"),
                TeamRule.source("com.acme.architecture", "NoCalculatorSuffixRule", "acme.no-calculator-suffix",
                        "noClasses().should().haveSimpleNameEndingWith(\"Calculator\")"));
        FixtureRepo.commit(repo);
        return repo;
    }

    private static Result ruleDryRun(Path repo, String... options) {
        String[] args = new String[options.length + 2];
        args[0] = "rule-dry-run";
        args[1] = repo.toString();
        System.arraycopy(options, 0, args, 2, options.length);
        return SetupProgram.run(args);
    }

    private static void assertRefused(Result result, Path repo, String message) {
        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).startsWith("error: ").contains(message);
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void ruleDryRunNeedsARule() {
        Path repo = FixtureRepo.copy("maven-shared");

        assertRefused(ruleDryRun(repo), repo, "rule-dry-run needs --rule");
    }

    @Test
    void ruleDryRunRefusesAClassWithNoSource() {
        Path repo = FixtureRepo.copy("maven-shared");

        assertRefused(ruleDryRun(repo, "--rule", "com.acme.Nope"), repo,
                "is neither a source file in this repository nor a Corral catalog class");
    }

    @Test
    void ruleDryRunRefusesAnUnknownModule() {
        Path repo = repoWithRule();

        assertRefused(ruleDryRun(repo, "--rule", RULE, "--modules", "nope"), repo,
                "unknown module 'nope'; modules with code: core, app");
    }

    @Test
    void ruleDryRunRefusesTheRulesModule() {
        Path repo = repoWithRule();

        assertRefused(ruleDryRun(repo, "--rule", RULE, "--modules", "architecture-rules"), repo,
                "unknown module 'architecture-rules'");
    }

    @Test
    void ruleDryRunRefusesBesideALeftover() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.leftoverDryRunTest(repo, "core");

        Result result = ruleDryRun(repo, "--rule", RULE);

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("run clean");
    }
}
