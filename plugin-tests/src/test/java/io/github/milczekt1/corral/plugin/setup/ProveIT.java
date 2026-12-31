package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProveIT {

    private static final String ID = "acme.no-calculator-suffix";
    private static final String RULE = "com.acme.architecture.NoCalculatorSuffixRule";

    @TempDir
    Path examples;

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Path repoWith(String id, String definition) {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(
                repo.resolve("architecture-rules/src/main/java/com/acme/architecture/NoCalculatorSuffixRule.java"),
                TeamRule.source("com.acme.architecture", "NoCalculatorSuffixRule", id, definition));
        FixtureRepo.commit(repo);
        return repo;
    }

    private Path example(String simpleName, String packageName) {
        Path file = examples.resolve(simpleName + ".java");
        FixtureRepo.write(file, "package " + packageName + ";\n\nclass " + simpleName + " {\n\n    int value() {\n"
                + "        return 1;\n    }\n}\n");
        return file;
    }

    private Result prove(Path repo) {
        Path flag = example("TaxCalculator", "com.acme.core");
        Path ignore = example("CalculatorRegistry", "com.acme.core");
        return run(repo, "--rule", RULE, "--id", ID, "--module", "core", "--flag", "main:" + flag, "--ignore",
                "main:" + ignore);
    }

    private static Result run(Path repo, String... options) {
        String[] arguments = new String[options.length + 2];
        arguments[0] = "prove";
        arguments[1] = repo.toString();
        System.arraycopy(options, 0, arguments, 2, options.length);
        Result result = SetupProgram.runProcess(repo, Map.of(), arguments);
        assertThat(FixtureRepo.markedFiles(repo)).as(result.output()).isEmpty();
        assertThat(FixtureRepo.gitStatus(repo)).as(result.output()).isEmpty();
        return result;
    }

    @Test
    void aRuleThatFlagsTheExampleAndIgnoresTheNearMissPasses() {
        Path repo = repoWith(ID, "noClasses().should().haveSimpleNameEndingWith(\"Calculator\")");

        Result result = prove(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("proof: PASS acme.no-calculator-suffix in core");
        assertThat(result.lines()).anyMatch(line -> line.startsWith("flagged: TaxCalculator.java "));
    }

    @Test
    void aRuleThatMissesTheMustFlagExampleFails() {
        Path repo = repoWith(ID, "noClasses().should().haveSimpleNameStartingWith(\"Price\")");

        Result result = prove(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains("proof: FAIL acme.no-calculator-suffix in core",
                "reason: TaxCalculator.java (must flag) was not reported under acme.no-calculator-suffix");
    }

    @Test
    void aRuleThatFlagsTheMustIgnoreExampleFails() {
        Path repo = repoWith(ID, "noClasses().should().haveSimpleNameContaining(\"Calculator\")");

        Result result = prove(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines())
                .anyMatch(line -> line.startsWith("reason: CalculatorRegistry.java (must ignore) was reported: "));
    }

    @Test
    void aRuleThatMatchesNothingFails() {
        Path repo = repoWith(ID, "noClasses().should().haveSimpleNameEndingWith(\"Calculatr\")");

        Result result = prove(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains(
                "reason: TaxCalculator.java (must flag) was not reported under acme.no-calculator-suffix");
    }

    @Test
    void aRuleRecordedUnderAnotherIdFails() {
        Path repo = repoWith("acme.other-id", "noClasses().should().haveSimpleNameEndingWith(\"Calculator\")");

        Result result = prove(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains(
                "reason: no store entry for acme.no-calculator-suffix; recorded: acme.other-id");
    }

    @Test
    @Tag("gradle")
    void aModuleRuleProvesTestExamplesOnGradle() {
        Path repo = FixtureRepo.copy("gradle-kts-per-module");
        FixtureRepo.write(repo.resolve("core/src/test/java/com/acme/core/rules/NoHelperSuffixRule.java"),
                TeamRule.source("com.acme.core.rules", "NoHelperSuffixRule", "acme.no-helper-suffix",
                        "noClasses().should().haveSimpleNameEndingWith(\"Helper\")"));
        FixtureRepo.commit(repo);
        Path flag = example("InventoryHelper", "com.acme.core");
        Path ignore = example("HelperRegistry", "com.acme.core");

        Result result = run(repo, "--rule", "com.acme.core.rules.NoHelperSuffixRule", "--id", "acme.no-helper-suffix",
                "--module", ":core", "--flag", "test:" + flag, "--ignore", "test:" + ignore);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("proof: PASS acme.no-helper-suffix in :core");
    }
}
