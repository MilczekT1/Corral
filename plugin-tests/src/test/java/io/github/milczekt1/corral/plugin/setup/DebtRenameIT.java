package io.github.milczekt1.corral.plugin.setup;

import static io.github.milczekt1.corral.plugin.setup.PricingChecksFixture.CORE_STORE;
import static io.github.milczekt1.corral.plugin.setup.PricingChecksFixture.NEW_CLASS;
import static io.github.milczekt1.corral.plugin.setup.PricingChecksFixture.NEW_FILE;
import static io.github.milczekt1.corral.plugin.setup.PricingChecksFixture.NO_THREAD_SLEEP;
import static io.github.milczekt1.corral.plugin.setup.PricingChecksFixture.OLD_CLASS;
import static io.github.milczekt1.corral.plugin.setup.PricingChecksFixture.OLD_FILE;
import static io.github.milczekt1.corral.plugin.setup.PricingChecksFixture.debtRename;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DebtRenameIT {

    private static final String SYSTEM_OUT = "corral.logging.no-system-out";
    private static final String RENAMED = "renamed: " + OLD_CLASS + " -> " + NEW_CLASS;

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Map<String, String> storeFiles(Path repo) {
        Map<String, String> files = new TreeMap<>();
        try (Stream<Path> entries = Files.list(repo.resolve(CORE_STORE))) {
            entries.forEach(file -> files.put(file.getFileName().toString(), FixtureRepo.read(file)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files;
    }

    @Test
    void carriesAnotherRulesLineToTheNewName() {
        Path repo = PricingChecksFixture.seeded();
        PricingChecksFixture.rename(repo);

        Result result = debtRename(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains(RENAMED, "moved: core " + NO_THREAD_SLEEP + " 1");
        assertThat(FixtureRepo.read(repo.resolve(FixtureRepo.storeFile(repo, CORE_STORE, NO_THREAD_SLEEP))))
                .contains("<" + NEW_CLASS + ".", "(PricingChecksTest.java:")
                .doesNotContain(OLD_CLASS + ".", "(PricingChecks.java:");
        assertThat(FixtureRepo.gitStatus(repo).lines()).allMatch(line -> line.startsWith(" M " + CORE_STORE + "/")
                || line.equals(" D " + OLD_FILE) || line.equals("?? " + NEW_FILE));
    }

    @Test
    void aSecondRunChangesNothing() {
        Path repo = PricingChecksFixture.seeded();
        PricingChecksFixture.rename(repo);
        Result first = debtRename(repo);
        assertThat(first.exitCode()).as(first.output()).isZero();
        Map<String, String> renamed = storeFiles(repo);

        Result second = debtRename(repo);

        assertThat(second.exitCode()).as(second.output()).isZero();
        assertThat(second.lines()).containsExactly(RENAMED);
        assertThat(storeFiles(repo)).isEqualTo(renamed);
    }

    @Test
    void noRenamePrintsNone() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core/src/main/java/com/acme/core/PriceCalculator.java"),
                source -> source + "\n");
        FixtureRepo.write(repo.resolve("core/src/main/java/com/acme/core/Discount.java"),
                "package com.acme.core;\n\nclass Discount {\n}\n");
        String status = FixtureRepo.gitStatus(repo);

        Result result = debtRename(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).containsExactly("renamed: none");
        assertThat(FixtureRepo.gitStatus(repo)).isEqualTo(status);
    }

    @Test
    void keepsCrlfEndings() {
        Path repo = PricingChecksFixture.seeded();
        Path file = repo.resolve(FixtureRepo.storeFile(repo, CORE_STORE, NO_THREAD_SLEEP));
        FixtureRepo.edit(file, text -> String.join("\r\n", text.split("\n")) + "\r\n");
        PricingChecksFixture.rename(repo);

        Result result = debtRename(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        String stored = FixtureRepo.read(file);
        assertThat(stored).contains("(PricingChecksTest.java:").endsWith("\r\n");
        assertThat(stored.replace("\r\n", "")).doesNotContain("\n", "\r");
    }

    @Test
    void carriesARenameIntoAStoreOutsideEveryModule() throws IOException {
        Path top = FixtureRepo.copy("maven-shared");
        Path shop = top.resolve("shop");
        FixtureRepo.moveInto(top, shop);
        FixtureRepo.edit(shop.resolve("core/src/test/resources/archunit.properties"), text -> text.replace(
                "freeze.store.default.path=archunit_store", "freeze.store.default.path=../../shared-store"));
        Result seeded = SetupProgram.runProcess(shop, Map.of(), "seed", shop.toString());
        assertThat(seeded.exitCode()).as(seeded.output()).isZero();
        FixtureRepo.commit(top);
        Path calculator = shop.resolve("core/src/main/java/com/acme/core/PriceCalculator.java");
        FixtureRepo.edit(Files.move(calculator, calculator.resolveSibling("Pricing.java")),
                source -> source.replace("class PriceCalculator ", "class Pricing "));

        Result result = debtRename(shop);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("renamed: com.acme.core.PriceCalculator -> com.acme.core.Pricing")
                .anyMatch(line -> line.startsWith("moved: shared-store " + SYSTEM_OUT + " "));
        assertThat(FixtureRepo.read(top.resolve(FixtureRepo.storeFile(top, "shared-store", SYSTEM_OUT))))
                .contains("<com.acme.core.Pricing.", "(Pricing.java:").doesNotContain("PriceCalculator");
    }
}
