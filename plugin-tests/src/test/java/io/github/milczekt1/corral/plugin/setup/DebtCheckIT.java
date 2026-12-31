package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class DebtCheckIT {

    private static final String PRICE_CALCULATOR = "core/src/main/java/com/acme/core/PriceCalculator.java";
    private static final String PRICING_CALL = "        System.out.println(\"pricing \" + net);\n";
    private static final String INVENTORY = "core/src/main/java/com/acme/core/Inventory.java";
    private static final String RECEIVING_CALL =
            "        System.out.println(\"receiving \" + quantity + \" of \" + sku);\n";
    private static final String CORE_STORE = "core/archunit_store";
    private static final String SYSTEM_OUT = "corral.logging.no-system-out";
    private static final String SUREFIRE_DROPPING_FIELD_RESULTS = "3.5.3";
    private static final String RESTORE = " restore --staged --worktree -- ";
    private static final String NOTE = "note: the store needed a write; run the build with store writes allowed. If that"
            + " adds a rule to stored.rules, commit that entry and its store file on their own first; otherwise run"
            + " debt-check again";
    private static final String RENAMED_CLASS_STORED =
            ": the freeze store still names a renamed class; run debt-rename, then the build";
    private static final String TEAM_RULE_KEY = "team.no-system-out";
    private static final String TEAM_RULE_TEST = "core/src/test/java/com/acme/core/TeamRulesTest.java";
    private static final String TEAM_RULE = """
            package com.acme.core;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import com.tngtech.archunit.library.freeze.FreezingArchRule;

            @AnalyzeClasses(packages = "com.acme.core")
            class TeamRulesTest {

                @ArchTest
                static final ArchRule noSystemOut = FreezingArchRule.freeze(
                        noClasses().should().accessField(System.class, "out").as("%s"));
            }
            """.formatted(TEAM_RULE_KEY);

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Path seededRepo(String fixture) {
        Path repo = FixtureRepo.copy(fixture);
        Result seeded = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString());
        assertThat(seeded.exitCode()).as(seeded.output()).isZero();
        FixtureRepo.commit(repo);
        return repo;
    }

    private static Result check(Path repo) {
        return SetupProgram.runProcess(repo, Map.of(), "debt-check", repo.toString());
    }

    private static void build(Path repo, String wrapper, String... args) {
        Result result = runBuild(repo, wrapper, args);
        assertThat(result.exitCode()).as(result.output()).isZero();
    }

    private static Result runBuild(Path repo, String wrapper, String... args) {
        List<String> command = new ArrayList<>(List.of(repo.resolve(wrapper).toString()));
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command).directory(repo.toFile()).redirectErrorStream(true).start();
            process.getOutputStream().close();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return new Result(process.waitFor(), command + "\n" + output);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void assertRefused(Result result, String label, String key, String path) {
        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).as(result.output()).anyMatch(line -> line.startsWith("error: " + label + " " + key
                + ": ") && line.contains(RESTORE) && line.contains("'" + path + "'"));
        assertThat(result.lines()).noneMatch(line -> line.startsWith("log:"));
    }

    @Test
    void aCleanGreenTreePasses() {
        Path repo = seededRepo("maven-shared");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("store: core " + CORE_STORE, "verified: core", "verified: app");
        assertThat(result.lines()).noneMatch(line -> line.startsWith("paid:"));
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void aCommittedNewViolationFails() {
        Path repo = seededRepo("maven-shared");
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source.replace(
                "        return net.add(", "        System.out.println(\"again \" + net);\n        return net.add("));
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("failed:") && line.contains(SYSTEM_OUT));
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
    }

    @Test
    void aFailingTestInAModuleWithItsOwnBuildDirectoryFails() {
        Path repo = seededRepo("maven-shared");
        FixtureRepo.edit(repo.resolve("architecture-rules/pom.xml"), pom -> pom.replace("  <dependencies>", """
                  <build>
                    <directory>out</directory>
                  </build>

                  <dependencies>
                    <dependency>
                      <groupId>org.junit.jupiter</groupId>
                      <artifactId>junit-jupiter</artifactId>
                      <scope>test</scope>
                    </dependency>
                """));
        FixtureRepo.write(repo.resolve("architecture-rules/src/test/java/com/acme/architecture/BrokenTest.java"), """
                package com.acme.architecture;

                import org.junit.jupiter.api.Assertions;
                import org.junit.jupiter.api.Test;

                class BrokenTest {

                    @Test
                    void fails() {
                        Assertions.fail("broken");
                    }
                }
                """);
        FixtureRepo.edit(repo.resolve(".gitignore"), ignored -> ignored + "out/\n");
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("failed: the build exited"));
    }

    @Test
    void aFixAfterTheBuildIsPaid() {
        Path repo = seededRepo("maven-shared");
        long seeded = FixtureRepo.read(repo.resolve(FixtureRepo.storeFile(repo, CORE_STORE, SYSTEM_OUT))).lines()
                .filter(line -> !line.isBlank()).count();
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source.replace(PRICING_CALL, ""));
        build(repo, "mvnw", "-q", "test");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("paid: core " + SYSTEM_OUT + " " + seeded + " -> " + (seeded - 1),
                "verified: core");
    }

    @Test
    void aFixWithoutTheBuildSaysToRunIt() {
        Path repo = seededRepo("maven-shared");
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source.replace(PRICING_CALL, ""));

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains(NOTE);
    }

    @Test
    void aLineAddedByHandIsRefused() {
        Path repo = seededRepo("maven-shared");
        String file = FixtureRepo.storeFile(repo, CORE_STORE, SYSTEM_OUT);
        FixtureRepo.edit(repo.resolve(file), violations -> violations + "Method <com.acme.core.PriceCalculator"
                + ".withTax(java.math.BigDecimal)> gets field <java.lang.System.out> in (PriceCalculator.java:42)\n");

        assertRefused(check(repo), "core", SYSTEM_OUT, file);
    }

    @Test
    void aRemovedKeyIsRefused() {
        Path repo = seededRepo("maven-shared");
        FixtureRepo.edit(repo.resolve(CORE_STORE).resolve("stored.rules"), text -> text.lines()
                .filter(line -> !line.startsWith(SYSTEM_OUT + "=")).reduce("", (all, line) -> all + line + "\n"));

        assertRefused(check(repo), "core", SYSTEM_OUT, CORE_STORE + "/stored.rules");
    }

    @Test
    void aDeletedStoreDirectoryIsRefused() {
        Path repo = seededRepo("maven-shared");
        String file = FixtureRepo.storeFile(repo, CORE_STORE, SYSTEM_OUT);
        FixtureRepo.deleteTree(repo.resolve(CORE_STORE));
        assertThat(repo.resolve(CORE_STORE)).doesNotExist();

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).as(result.output()).filteredOn(line -> line.startsWith("error: core"))
                .singleElement().satisfies(line -> assertThat(line)
                        .startsWith("error: core: the freeze store " + CORE_STORE + " was deleted since HEAD; run: ")
                        .contains(RESTORE, "'" + file + "'", "'" + CORE_STORE + "/stored.rules'"));
        assertThat(result.lines()).noneMatch(line -> line.startsWith("log:"));
    }

    @Test
    void aRefreezeOverANewViolationIsRefused() {
        Path repo = seededRepo("maven-shared");
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source.replace(
                "        return net.add(", "        System.out.println(\"again \" + net);\n        return net.add("));
        build(repo, "mvnw", "-q", "test", "-Darchunit.freeze.refreeze=true");

        assertRefused(check(repo), "core", SYSTEM_OUT, FixtureRepo.storeFile(repo, CORE_STORE, SYSTEM_OUT));
    }

    static Stream<Arguments> rulesAndSettings() {
        return Stream.of(
                Arguments.of("core/src/test/resources/archunit.properties", "freeze.refreeze=true\n"),
                Arguments.of("core/src/test/java/com/acme/core/architecture/ArchitectureTest.java", "// reworded\n"),
                Arguments.of(TEAM_RULE_TEST, TEAM_RULE));
    }

    @ParameterizedTest
    @MethodSource("rulesAndSettings")
    void aChangedSettingOrRuleIsRefused(String path, String appended) throws IOException {
        Path repo = seededRepo("maven-shared");
        Files.writeString(repo.resolve(path), appended, StandardOpenOption.CREATE, StandardOpenOption.APPEND);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).as(result.output())
                .anyMatch(line -> line.startsWith("error: " + path + " ") && line.contains("'" + path + "'"));
        assertThat(result.lines()).noneMatch(line -> line.startsWith("log:"));
    }

    @Test
    void aStoreOutsideEveryModuleIsCompared() {
        Path top = FixtureRepo.copy("maven-shared");
        Path shop = top.resolve("shop");
        FixtureRepo.moveInto(top, shop);
        FixtureRepo.edit(shop.resolve("core/src/test/resources/archunit.properties"), text -> text.replace(
                "freeze.store.default.path=archunit_store", "freeze.store.default.path=../../shared-store"));
        Result seeded = SetupProgram.runProcess(shop, Map.of(), "seed", shop.toString());
        assertThat(seeded.exitCode()).as(seeded.output()).isZero();
        FixtureRepo.commit(top);
        String file = FixtureRepo.storeFile(top, "shared-store", SYSTEM_OUT);
        FixtureRepo.edit(top.resolve(file), violations -> violations + "Method <com.acme.core.PriceCalculator"
                + ".withTax(java.math.BigDecimal)> gets field <java.lang.System.out> in (PriceCalculator.java:42)\n");

        assertRefused(check(shop), "shared-store", SYSTEM_OUT, file);
    }

    @Test
    @Tag("gradle")
    void aBuildThatWritesTheStoreFails() {
        Path repo = seededRepo("gradle-kts-per-module");
        FixtureRepo.edit(repo.resolve("core/build.gradle.kts"), script -> script.replace("    useJUnitPlatform()\n",
                "    useJUnitPlatform()\n"
                        + "    systemProperty(\"archunit.freeze.store.default.allowStoreUpdate\", \"true\")\n"));
        FixtureRepo.commit(repo);
        FixtureRepo.edit(repo.resolve(INVENTORY), source -> source.replace(RECEIVING_CALL, ""));

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).as(result.output()).anyMatch(line -> line.startsWith(
                "failed: :core the build wrote to the freeze store " + CORE_STORE + "; run: ")
                && line.contains(RESTORE));
    }

    @Test
    @Tag("gradle")
    void aBuildThatDeletesTheStoreFails() {
        Path repo = seededRepo("gradle-kts-per-module");
        FixtureRepo.edit(repo.resolve("core/build.gradle.kts"), script -> script.replace("    useJUnitPlatform()\n",
                "    useJUnitPlatform()\n    doLast { project.delete(\"archunit_store\") }\n"));
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).as(result.output()).anyMatch(line -> line.startsWith(
                "failed: :core the build wrote to the freeze store " + CORE_STORE + "; run: ")
                && line.contains(RESTORE));
    }

    @Test
    void aStoreOwningModuleOnTheSurefireThatDropsFieldResultsFails() {
        Path repo = seededRepo("maven-shared");
        FixtureRepo.edit(repo.resolve("pom.xml"), pom -> pom.replace("<version>3.6.0</version>",
                "<version>" + SUREFIRE_DROPPING_FIELD_RESULTS + "</version>"));
        FixtureRepo.deleteTree(repo.resolve("app/src/test/java/com/acme/app/architecture"));
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).as(result.output())
                .contains("failed: app maven-surefire-plugin " + SUREFIRE_DROPPING_FIELD_RESULTS
                        + " drops Corral's test results; use another version");
    }

    private static Path teamRuleFrozen() {
        Path repo = seededRepo("gradle-kts-per-module");
        FixtureRepo.write(repo.resolve(TEAM_RULE_TEST), TEAM_RULE);
        build(repo, "gradlew", "--console=plain", "test");
        FixtureRepo.commit(repo);
        return repo;
    }

    @Test
    @Tag("gradle")
    void aTeamsOwnFrozenTestRunsWithStoreWritesForbidden() {
        Path repo = teamRuleFrozen();
        FixtureRepo.edit(repo.resolve(INVENTORY), source -> source.replace(RECEIVING_CALL, ""));

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).as(result.output()).anyMatch(line -> line.startsWith(
                "failed: :core com.acme.core.TeamRulesTest")
                && line.contains("Updating frozen violations is disabled"));
        assertThat(result.lines()).contains(NOTE);
        assertThat(FixtureRepo.gitStatus(repo).lines()).containsExactly(" M " + INVENTORY);
    }

    @Test
    @Tag("gradle")
    void aTeamsOwnFrozenTestIsVerified() {
        Path repo = teamRuleFrozen();
        String file = FixtureRepo.storeFile(repo, CORE_STORE, TEAM_RULE_KEY);
        assertThat(FixtureRepo.read(repo.resolve(file))).contains("com.acme.core.Inventory");
        FixtureRepo.write(repo.resolve(file), "");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("failed: :core com.acme.core.TeamRulesTest"));
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
    }

    @Test
    void aMovedLineIsAccepted() {
        Path repo = PricingChecksFixture.seeded();
        PricingChecksFixture.rename(repo);
        Result renamed = PricingChecksFixture.debtRename(repo);
        assertThat(renamed.exitCode()).as(renamed.output()).isZero();
        build(repo, "mvnw", "-q", "test");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("paid: core " + PricingChecksFixture.CLASS_NAMES + " 1 -> 0",
                "moved: core " + PricingChecksFixture.NO_THREAD_SLEEP + " 1", "verified: core");
    }

    @Test
    void aRenameWithoutDebtRenameOrTheBuildSaysToRunBoth() {
        Path repo = PricingChecksFixture.seeded();
        PricingChecksFixture.rename(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).as(result.output()).contains(
                "error: core " + PricingChecksFixture.NO_THREAD_SLEEP + RENAMED_CLASS_STORED,
                "error: core " + PricingChecksFixture.CLASS_NAMES + RENAMED_CLASS_STORED);
        assertThat(result.lines()).noneMatch(line -> line.strip().endsWith("run:"));
    }

    @Test
    void withoutDebtRenameTheMovedLineFailsTheBuild() {
        Path repo = PricingChecksFixture.seeded();
        PricingChecksFixture.rename(repo);

        Result built = runBuild(repo, "mvnw", "-q", "test");

        assertThat(built.exitCode()).as(built.output()).isNotZero();
        assertThat(built.output()).contains(PricingChecksFixture.NO_THREAD_SLEEP, PricingChecksFixture.NEW_CLASS);
        Result result = check(repo);
        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).as(result.output()).anyMatch(line -> line.startsWith("failed: core ")
                && line.contains(PricingChecksFixture.NO_THREAD_SLEEP));
    }
}
