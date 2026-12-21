package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * A seeded maven-shared copy, with the test class naming rule wired, whose core test class {@code PricingChecks}
 * breaks that rule and calls Thread.sleep.
 */
final class PricingChecksFixture {

    static final String OLD_CLASS = "com.acme.core.PricingChecks";
    static final String NEW_CLASS = "com.acme.core.PricingChecksTest";
    static final String OLD_FILE = "core/src/test/java/com/acme/core/PricingChecks.java";
    static final String NEW_FILE = "core/src/test/java/com/acme/core/PricingChecksTest.java";
    static final String CORE_STORE = "core/archunit_store";
    static final String NO_THREAD_SLEEP = "corral.test.no-thread-sleep";
    static final String CLASS_NAMES = "corral.test.class-names-must-end-with-test-or-it";

    private PricingChecksFixture() {
    }

    static Path seeded() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java"),
                source -> source.replace("import io.github.milczekt1.corral.groups.TestingRulesGroup;\n",
                        "import io.github.milczekt1.corral.groups.TestingRulesGroup;\n"
                                + "import io.github.milczekt1.corral.rules.testing.testclassnamingconvention"
                                + ".TestClassNamingConventionRule;\n")
                        .replace("    private ArchitectureRules() {", "    @ArchTest\n"
                                + "    public static final ArchTests naming =\n"
                                + "            ArchTests.in(TestClassNamingConventionRule.class);\n"
                                + "\n    private ArchitectureRules() {"));
        FixtureRepo.write(repo.resolve(OLD_FILE), """
                package com.acme.core;

                import static org.junit.jupiter.api.Assertions.assertNotNull;

                import java.math.BigDecimal;
                import org.junit.jupiter.api.Test;

                class PricingChecks {

                    @Test
                    void addsTaxAfterAPause() throws InterruptedException {
                        Thread.sleep(1);
                        assertNotNull(new PriceCalculator().withTax(BigDecimal.ONE));
                    }
                }
                """);
        Result seeded = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString());
        assertThat(seeded.exitCode()).as(seeded.output()).isZero();
        FixtureRepo.commit(repo);
        return repo;
    }

    /** Renames the file and the class in it, leaving the new file untracked. */
    static void rename(Path repo) {
        try {
            Files.move(repo.resolve(OLD_FILE), repo.resolve(NEW_FILE));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        FixtureRepo.edit(repo.resolve(NEW_FILE),
                source -> source.replace("class PricingChecks {", "class PricingChecksTest {"));
    }

    static Result debtRename(Path repo) {
        return SetupProgram.runProcess(repo, Map.of(), "debt-rename", repo.toString());
    }
}
