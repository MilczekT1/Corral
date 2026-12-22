package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DebtReportIT {

    private static final String VERSION = System.getProperty("corral.version");
    private static final String SYSTEM_OUT = "corral.logging.no-system-out";

    private static Path repo;

    @BeforeAll
    static void seededRepo() {
        FixtureRepo.assertFreshCorralInstalled();
        repo = FixtureRepo.copy("maven-shared", VERSION);
        Result seeded = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString());
        assertThat(seeded.exitCode()).as(seeded.output()).isZero();
        FixtureRepo.commit(repo);
        FixtureRepo.directoriesNamed(repo, "surefire-reports").forEach(FixtureRepo::deleteTree);
        assertThat(FixtureRepo.directoriesNamed(repo, "surefire-reports")).isEmpty();
    }

    private static Result report(String... options) {
        String[] args = Stream.concat(Stream.of("debt-report", repo.toString()), Stream.of(options))
                .toArray(String[]::new);
        return SetupProgram.runProcess(repo, Map.of(), args);
    }

    private static List<String> debtLines(Result result) {
        return result.lines().stream().filter(line -> line.startsWith("debt: ")).toList();
    }

    @Test
    void listsEachRuleWithDebt() {
        Result result = report();

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(debtLines(result)).anyMatch(line -> line.startsWith("debt: " + SYSTEM_OUT + " "));
        assertThat(result.lines()).anyMatch(line -> line.matches("clean: \\d+ rules?"));
        assertThat(FixtureRepo.directoriesNamed(repo, "surefire-reports")).isEmpty();
    }

    @Test
    void narrowsToOneModule() {
        Result all = report();
        Result core = report("--module", "core");

        assertThat(core.exitCode()).as(core.output()).isZero();
        assertThat(debtLines(core)).isNotEmpty().allMatch(line -> line.contains("(core "));
        assertThat(debtLines(all)).anyMatch(line -> line.contains("app "));
    }

    @Test
    void listsOneRulesFiles() {
        Result result = report("--rule", SYSTEM_OUT);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).isNotEmpty().allMatch(line -> line.matches("file: \\S+ \\S+\\.java \\d+"));
    }

    @Test
    void refusesAnUnknownModule() {
        Result result = report("--module", "nope");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: unknown module 'nope'; modules: ").contains("core").contains("app");
    }

    private static Set<String> storedKeys() {
        Set<String> keys = new TreeSet<>();
        for (String store : List.of("core/archunit_store", "app/archunit_store")) {
            FixtureRepo.read(repo.resolve(store).resolve("stored.rules")).lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .forEach(line -> keys.add(line.substring(0, line.indexOf('=')).strip()));
        }
        return keys;
    }

    @Test
    void cleanCountsTheKeysWithNoViolationInAnyModule() {
        Result result = report();
        int clean = storedKeys().size() - debtLines(result).size();

        assertThat(clean).isPositive();
        assertThat(result.lines()).contains("clean: " + clean + (clean == 1 ? " rule" : " rules"));
    }

    @Test
    void refusesARuleWithNoDebtInTheScope() {
        Result all = report();
        String appOnly = debtLines(all).stream().filter(line -> line.matches(".*\\(app \\d+\\)$"))
                .map(line -> line.split(" ")[1]).findFirst().orElseThrow();

        Result result = report("--rule", appOnly, "--module", "core");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: ").contains(appOnly).contains("run debt-report");
    }
}
