package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class UpgradeIT {

    private static final String VERSION = System.getProperty("corral.version");
    private static final String PRICE_CALCULATOR = "core/src/main/java/com/acme/core/PriceCalculator.java";
    private static final String RULES_POM = "architecture-rules/pom.xml";
    private static final String CORE_SETTINGS = "core/src/test/resources/corral.properties";
    private static final String APP_SETTINGS = "app/src/test/resources/corral.properties";
    private static final String CORE_STORE = "core/archunit_store";
    private static final String REWORDED_RULE = "corral.test.junit.no-disabled-without-reason";
    private static final String VERSION_CATALOG = "gradle/libs.versions.toml";
    private static final String GRADLE_CORRAL_071 = "\"io.github.milczekt1:corral-rules:0.7.1\"";

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Result run(Path repo, String command) {
        return SetupProgram.runProcess(repo, Map.of(), command, repo.toString());
    }

    private static void succeeds(Path repo, String command) {
        Result result = run(repo, command);
        assertThat(result.exitCode()).as(command + "\n" + result.output()).isZero();
    }

    /** Maven on 0.5.0 with debt in a rule 0.6.0 reworded, and core's System.out call moved since it was frozen. */
    private static Path provenMavenRepo() {
        Path repo = FixtureRepo.copy("maven-shared", "0.5.0");
        FixtureRepo.write(repo.resolve("core/src/test/java/com/acme/core/ParkedTest.java"), """
                package com.acme.core;

                import org.junit.jupiter.api.Disabled;
                import org.junit.jupiter.api.Test;

                class ParkedTest {

                    @Test
                    @Disabled
                    void parked() {
                    }
                }
                """);
        FixtureRepo.write(repo.resolve(CORE_SETTINGS), "# core's Corral settings\n");
        FixtureRepo.write(repo.resolve(APP_SETTINGS), "# app's Corral settings\n");
        succeeds(repo, "seed");
        FixtureRepo.commit(repo);
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR),
                source -> source.replace("        System.out.println(", "\n\n\n        System.out.println("));
        FixtureRepo.commit(repo);
        succeeds(repo, "upgrade-check");
        return repo;
    }

    private static Path bumpedMavenRepo() {
        Path repo = provenMavenRepo();
        FixtureRepo.edit(repo.resolve(RULES_POM),
                pom -> pom.replace("<version>0.5.0</version>", "<version>" + VERSION + "</version>"));
        return repo;
    }

    private static Path seededGradleRepo() {
        Path repo = FixtureRepo.copy("gradle-kts-per-module", "0.7.1");
        succeeds(repo, "seed");
        FixtureRepo.commit(repo);
        return repo;
    }

    private static Path proof(Path repo) {
        return repo.resolve(".git").resolve("corral-upgrade");
    }

    private static List<String> status(Path repo) {
        return FixtureRepo.gitStatus(repo).lines().toList();
    }

    @Test
    void upgradesMavenRefreezingOnlyTheRewordedRule() throws IOException {
        Path repo = bumpedMavenRepo();
        String systemOut = CORE_STORE + "/" + storeFile(repo, CORE_STORE, "corral.logging.no-system-out");

        Result result = run(repo, "upgrade");

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains(
                "from: 0.5.0",
                "to: " + VERSION,
                "changed: " + RULES_POM,
                "refrozen: core " + REWORDED_RULE + " 1 -> 1",
                "verified: core",
                "verified: app");
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
        assertThat(Files.readAllBytes(repo.resolve(systemOut))).isEqualTo(git(repo, "show", "HEAD:" + systemOut));
        assertThat(status(repo)).contains(" M " + RULES_POM)
                .allMatch(line -> line.equals(" M " + RULES_POM) || line.substring(3).startsWith(CORE_STORE + "/"));
        assertThat(proof(repo)).doesNotExist();
    }

    @Test
    void namesPathsFromTheTopLevelForABuildInASubdirectory() throws IOException {
        Path top = FixtureRepo.copy("maven-shared", "0.5.0");
        Path build = top.resolve("services/shop");
        moveInto(top, build);
        succeeds(build, "seed");
        FixtureRepo.commit(top);

        Result check = run(build, "upgrade-check");

        assertThat(check.exitCode()).as(check.output()).isZero();
        assertThat(check.lines()).contains("store: core services/shop/" + CORE_STORE);

        FixtureRepo.edit(build.resolve(RULES_POM),
                pom -> pom.replace("<version>0.5.0</version>", "<version>" + VERSION + "</version>"));
        Result result = run(build, "upgrade");

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("changed: services/shop/" + RULES_POM)
                .anyMatch(line -> line.startsWith("store: core services/shop/" + CORE_STORE + " ("));
    }

    @Test
    void upgradesAGradleVersionCatalogWithoutStoreChanges() {
        Path repo = FixtureRepo.copy("gradle-kts-per-module", "0.7.1");
        FixtureRepo.write(repo.resolve(VERSION_CATALOG), """
                [versions]
                corral = "0.7.1"

                [libraries]
                corral-rules = { module = "io.github.milczekt1:corral-rules", version.ref = "corral" }
                """);
        for (String module : List.of("core", "app")) {
            FixtureRepo.edit(repo.resolve(module).resolve("build.gradle.kts"),
                    build -> build.replace(GRADLE_CORRAL_071, "libs.corral.rules"));
        }
        succeeds(repo, "seed");
        FixtureRepo.commit(repo);
        succeeds(repo, "upgrade-check");
        FixtureRepo.edit(repo.resolve(VERSION_CATALOG),
                catalog -> catalog.replace("corral = \"0.7.1\"", "corral = \"" + VERSION + "\""));

        Result result = run(repo, "upgrade");

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("changed: " + VERSION_CATALOG, "verified: :core", "verified: :app");
        assertThat(status(repo)).containsExactly(" M " + VERSION_CATALOG);
        assertThat(proof(repo)).doesNotExist();
    }

    @Test
    void refusesWithoutAProof() {
        Path repo = FixtureRepo.copy("maven-shared", "0.5.0");
        FixtureRepo.edit(repo.resolve(RULES_POM),
                pom -> pom.replace("<version>0.5.0</version>", "<version>" + VERSION + "</version>"));

        Result result = run(repo, "upgrade");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines())
                .contains("error: run upgrade-check first; upgrade runs only on the commit it proved")
                .noneMatch(line -> line.startsWith("log:"));
    }

    @Test
    void refusesAfterANewCommit() {
        Path repo = provenMavenRepo();
        git(repo, "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false",
                "commit", "-q", "--allow-empty", "-m", "after the check");
        FixtureRepo.edit(repo.resolve(RULES_POM),
                pom -> pom.replace("<version>0.5.0</version>", "<version>" + VERSION + "</version>"));

        Result result = run(repo, "upgrade");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines())
                .contains("error: run upgrade-check first; upgrade runs only on the commit it proved")
                .noneMatch(line -> line.startsWith("log:"));
    }

    @Test
    void refusesAChangedSourceLine() {
        Path repo = bumpedMavenRepo();
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source.replace("\"pricing \"", "\"price \""));

        Result result = run(repo, "upgrade");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines())
                .anyMatch(line -> line.startsWith("error: " + PRICE_CALCULATOR + ": "))
                .noneMatch(line -> line.startsWith("log:"));
        assertThat(proof(repo)).exists();
    }

    @Test
    void refusesAModuleLeftOnTheOldVersionAndRestoresTheStore() {
        Path repo = seededGradleRepo();
        succeeds(repo, "upgrade-check");
        FixtureRepo.edit(repo.resolve("core/build.gradle.kts"),
                build -> build.replace(GRADLE_CORRAL_071, "\"io.github.milczekt1:corral-rules:" + VERSION + "\""));

        Result result = run(repo, "upgrade");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).contains("error: :app resolves Corral 0.7.1, not " + VERSION + "; bump it too");
        assertThat(status(repo)).containsExactly(" M core/build.gradle.kts");
        assertThat(proof(repo)).exists();
    }

    @Test
    void aFailingRefreezeRestoresTheStoreAndKeepsTheProof() throws IOException {
        Path repo = bumpedMavenRepo();
        String reworded = CORE_STORE + "/" + storeFile(repo, CORE_STORE, REWORDED_RULE);
        String settings = FixtureRepo.read(repo.resolve(APP_SETTINGS));
        FixtureRepo.write(repo.resolve(APP_SETTINGS), settings + "corral.no-such-key=x\n");

        Result failed = run(repo, "upgrade");

        assertThat(failed.exitCode()).as(failed.output()).isEqualTo(1);
        assertThat(failed.lines()).anyMatch(line -> line.startsWith("failed: app "));
        assertThat(Files.readAllBytes(repo.resolve(reworded))).isEqualTo(git(repo, "show", "HEAD:" + reworded));
        assertThat(status(repo)).containsExactlyInAnyOrder(" M " + RULES_POM, " M " + APP_SETTINGS);
        assertThat(proof(repo)).exists();

        FixtureRepo.write(repo.resolve(APP_SETTINGS), settings);
        Result retried = run(repo, "upgrade");

        assertThat(retried.exitCode()).as(retried.output()).isZero();
        assertThat(proof(repo)).doesNotExist();
    }

    @Test
    void aStoreLeftChangedNamesTheRestoreCommand() {
        Path repo = bumpedMavenRepo();
        Path systemOut = repo.resolve(CORE_STORE).resolve(storeFile(repo, CORE_STORE, "corral.logging.no-system-out"));
        FixtureRepo.edit(systemOut, violations -> violations + "a violation an interrupted run left\n");

        Result result = run(repo, "upgrade");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: " + CORE_STORE + ": the freeze store changed since HEAD",
                " restore --staged --worktree -- '" + CORE_STORE + "'; git -C ");
        assertThat(result.lines()).noneMatch(line -> line.startsWith("log:"));
    }

    private static void moveInto(Path top, Path build) throws IOException {
        Files.createDirectories(build);
        Path first = top.relativize(build).getName(0);
        try (Stream<Path> entries = Files.list(top)) {
            for (Path entry : entries.toList()) {
                Path name = entry.getFileName();
                if (!name.toString().equals(".git") && !name.equals(first)) {
                    Files.move(entry, build.resolve(name));
                }
            }
        }
        FixtureRepo.commit(top);
    }

    private static String storeFile(Path repo, String store, String ruleId) {
        Properties index = new Properties();
        try {
            index.load(new StringReader(FixtureRepo.read(repo.resolve(store).resolve("stored.rules"))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String file = index.getProperty(ruleId);
        assertThat(file).as(ruleId + " in " + store + "/stored.rules").isNotNull();
        return file.strip();
    }

    private static byte[] git(Path repo, String... args) {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command).directory(repo.toFile()).start();
            byte[] output = process.getInputStream().readAllBytes();
            String errors = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(2, TimeUnit.MINUTES) || process.exitValue() != 0) {
                throw new IllegalStateException("git failed: " + command + "\n" + errors);
            }
            return output;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
