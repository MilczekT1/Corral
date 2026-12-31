package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class RuleDryRunIT {

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Result ruleDryRun(Path repo, String... options) {
        String[] arguments = new String[options.length + 2];
        arguments[0] = "rule-dry-run";
        arguments[1] = repo.toString();
        System.arraycopy(options, 0, arguments, 2, options.length);
        Result result = SetupProgram.runProcess(repo, Map.of(), arguments);
        assertThat(FixtureRepo.markedFiles(repo)).as(result.output()).isEmpty();
        assertThat(FixtureRepo.gitStatus(repo)).as(result.output()).isEmpty();
        return result;
    }

    @Test
    void sharedRuleHitsEachWiringModuleAndLeavesTheRealStoreAlone() {
        Path repo = FixtureRepo.copy("maven-shared");
        SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString());
        FixtureRepo.write(
                repo.resolve("architecture-rules/src/main/java/com/acme/architecture/NoCalculatorSuffixRule.java"),
                TeamRule.source("com.acme.architecture", "NoCalculatorSuffixRule", "acme.no-calculator-suffix",
                        "noClasses().should().haveSimpleNameEndingWith(\"Calculator\")"));
        FixtureRepo.commit(repo);

        Result result = ruleDryRun(repo, "--rule", "com.acme.architecture.NoCalculatorSuffixRule", "--modules",
                "core,app");

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("hits: core acme.no-calculator-suffix=1",
                "hits: app acme.no-calculator-suffix=0");
        assertThat(result.lines()).anyMatch(line -> line.startsWith("hit: core acme.no-calculator-suffix ")
                && line.contains("com.acme.core.PriceCalculator") && line.contains("(PriceCalculator.java:"));
        assertThat(FixtureRepo.read(repo.resolve("core/archunit_store/stored.rules")))
                .doesNotContain("acme.no-calculator-suffix");
    }

    @Test
    void moduleRuleThatMatchesItsOwnClassReportsASelfHit() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/src/test/java/com/acme/core/rules/NoRuleSuffixRule.java"),
                TeamRule.source("com.acme.core.rules", "NoRuleSuffixRule", "acme.no-rule-suffix",
                        "noClasses().should().haveSimpleNameEndingWith(\"Rule\")"));
        FixtureRepo.commit(repo);

        Result result = ruleDryRun(repo, "--rule", "com.acme.core.rules.NoRuleSuffixRule", "--modules", "core");

        assertThat(result.lines()).anyMatch(line -> line.startsWith("self-hit: core acme.no-rule-suffix ")
                && line.contains("(NoRuleSuffixRule.java:"));
    }

    @Test
    void catalogGroupHitsEveryRuleItBrings() {
        Path repo = FixtureRepo.copy("maven-shared");

        Result result = ruleDryRun(repo, "--rule", "io.github.milczekt1.corral.groups.LoggingRulesGroup", "--modules",
                "core");

        assertThat(result.lines()).contains("hits: core corral.logging.no-system-out=1",
                "hits: core corral.logging.no-system-err=0", "hits: core corral.logging.no-print-stack-trace=0");
        assertThat(result.output()).doesNotContain("self-hit:");
    }

    @Test
    @Tag("gradle")
    void moduleRuleRunsOnGradle() {
        Path repo = FixtureRepo.copy("gradle-kts-per-module");
        FixtureRepo.write(repo.resolve("core/src/test/java/com/acme/core/rules/NoInventorySuffixRule.java"),
                TeamRule.source("com.acme.core.rules", "NoInventorySuffixRule", "acme.no-inventory-suffix",
                        "noClasses().should().haveSimpleNameEndingWith(\"Inventory\")"));
        FixtureRepo.commit(repo);

        Result result = ruleDryRun(repo, "--rule", "com.acme.core.rules.NoInventorySuffixRule", "--modules", ":core");

        assertThat(result.lines()).contains("hits: :core acme.no-inventory-suffix=1");
    }
}
