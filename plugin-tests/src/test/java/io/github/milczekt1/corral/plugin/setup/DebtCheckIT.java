package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class DebtCheckIT {

    private static final String PRICE_CALCULATOR = "core/src/main/java/com/acme/core/PriceCalculator.java";
    private static final String PRICING_CALL = "        System.out.println(\"pricing \" + net);\n";
    private static final String CORE_STORE = "core/archunit_store";
    private static final String SYSTEM_OUT = "corral.logging.no-system-out";
    private static final String RESTORE = " restore --staged --worktree -- ";
    private static final String NOTE = "note: solved violations are still stored; run the build with store writes"
            + " allowed, then debt-check again";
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
        List<String> command = new ArrayList<>(List.of(repo.resolve(wrapper).toString()));
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command).directory(repo.toFile()).redirectErrorStream(true).start();
            process.getOutputStream().close();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(process.waitFor()).as(command + "\n" + output).isZero();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String storeFile(Path repo, String key) {
        Properties index = new Properties();
        try {
            index.load(new StringReader(FixtureRepo.read(repo.resolve(CORE_STORE).resolve("stored.rules"))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String file = index.getProperty(key);
        assertThat(file).as(key + " in " + CORE_STORE + "/stored.rules").isNotNull();
        return CORE_STORE + "/" + file.strip();
    }

    private static void assertRefused(Result result, String key, String path) {
        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).as(result.output()).anyMatch(line -> line.startsWith("error: core " + key + ": ")
                && line.contains(RESTORE) && line.contains("'" + path + "'"));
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
    void aFixAfterTheBuildIsPaid() {
        Path repo = seededRepo("maven-shared");
        long seeded = FixtureRepo.read(repo.resolve(storeFile(repo, SYSTEM_OUT))).lines()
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
        String file = storeFile(repo, SYSTEM_OUT);
        FixtureRepo.edit(repo.resolve(file), violations -> violations + "Method <com.acme.core.PriceCalculator"
                + ".withTax(java.math.BigDecimal)> gets field <java.lang.System.out> in (PriceCalculator.java:42)\n");

        assertRefused(check(repo), SYSTEM_OUT, file);
    }

    @Test
    void aRemovedKeyIsRefused() {
        Path repo = seededRepo("maven-shared");
        FixtureRepo.edit(repo.resolve(CORE_STORE).resolve("stored.rules"), text -> text.lines()
                .filter(line -> !line.startsWith(SYSTEM_OUT + "=")).reduce("", (all, line) -> all + line + "\n"));

        assertRefused(check(repo), SYSTEM_OUT, CORE_STORE + "/stored.rules");
    }

    @Test
    void aDeletedStoreDirectoryIsRefused() throws IOException {
        Path repo = seededRepo("maven-shared");
        String file = storeFile(repo, SYSTEM_OUT);
        try (Stream<Path> paths = Files.walk(repo.resolve(CORE_STORE))) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }

        Result result = check(repo);

        assertRefused(result, SYSTEM_OUT, file);
        assertRefused(result, SYSTEM_OUT, CORE_STORE + "/stored.rules");
    }

    @Test
    void aRefreezeOverANewViolationIsRefused() {
        Path repo = seededRepo("maven-shared");
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source.replace(
                "        return net.add(", "        System.out.println(\"again \" + net);\n        return net.add("));
        build(repo, "mvnw", "-q", "test", "-Darchunit.freeze.refreeze=true");

        assertRefused(check(repo), SYSTEM_OUT, storeFile(repo, SYSTEM_OUT));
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
    void aTeamsOwnFrozenTestIsVerified() {
        Path repo = seededRepo("gradle-kts-per-module");
        FixtureRepo.write(repo.resolve(TEAM_RULE_TEST), TEAM_RULE);
        build(repo, "gradlew", "--console=plain", "test");
        FixtureRepo.commit(repo);
        String file = storeFile(repo, TEAM_RULE_KEY);
        assertThat(FixtureRepo.read(repo.resolve(file))).contains("com.acme.core.Inventory");
        FixtureRepo.write(repo.resolve(file), "");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("failed: :core com.acme.core.TeamRulesTest"));
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
    }
}
