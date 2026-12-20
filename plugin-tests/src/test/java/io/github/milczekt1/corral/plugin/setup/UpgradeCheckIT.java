package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class UpgradeCheckIT {

    private static final String VERSION = System.getProperty("corral.version");
    private static final String PRICE_CALCULATOR = "core/src/main/java/com/acme/core/PriceCalculator.java";

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Path seededRepo(String corralVersion) {
        Path repo = FixtureRepo.copy("maven-shared", corralVersion);
        Result seeded = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString());
        assertThat(seeded.exitCode()).as(seeded.output()).isZero();
        FixtureRepo.commit(repo);
        return repo;
    }

    private static Path seededOldRepo() {
        return seededRepo("0.5.0");
    }

    private static Result check(Path repo) {
        return SetupProgram.runProcess(repo, Map.of(), "upgrade-check", repo.toString());
    }

    private static Path proof(Path repo) {
        return repo.resolve(".git").resolve("corral-upgrade");
    }

    @Test
    void refusesAModifiedFileBeforeAnyBuild() {
        Path repo = seededOldRepo();
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source + "\n");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: commit or stash your changes first: " + PRICE_CALCULATOR);
        assertThat(result.lines()).noneMatch(line -> line.startsWith("log:"));
    }

    @Test
    void refusesAnUntrackedFile() {
        Path repo = seededOldRepo();
        FixtureRepo.write(repo.resolve("notes.txt"), "scratch\n");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("notes.txt");
        assertThat(result.lines()).noneMatch(line -> line.startsWith("log:"));
    }

    @Test
    void refusesARepositoryAlreadyOnThePluginsVersion() {
        Path repo = seededRepo(VERSION);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("already on Corral");
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
        assertThat(proof(repo)).doesNotExist();
    }

    @Test
    void refusesAStoreUpgradeCouldNotPutBack() {
        Path repo = FixtureRepo.copy("maven-shared", "0.5.0");
        FixtureRepo.edit(repo.resolve("core/src/test/resources/archunit.properties"), text -> text.replace(
                "freeze.store.default.path=archunit_store", "freeze.store.default.path=target/team-store"));
        Result seeded = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString());
        assertThat(seeded.exitCode()).as(seeded.output()).isZero();
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).anyMatch(line -> line.startsWith(
                "error: core's store core/target/team-store is in build output or outside every module directory"));
        assertThat(proof(repo)).doesNotExist();
    }

    @Test
    void provesAGreenTree() throws IOException {
        Path repo = seededOldRepo();

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("from: 0.5.0", "to: " + VERSION, "verified: core", "verified: app");
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
        assertThat(Files.readString(proof(repo))).contains("head=" + FixtureRepo.head(repo));
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void failsOnANewViolation() {
        Path repo = seededOldRepo();
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source.replace(
                "        return net.add(", "        System.out.println(\"again \" + net);\n        return net.add("));
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("failed:") && line.contains("corral.logging.no-system-out"));
        assertThat(proof(repo)).doesNotExist();
    }

    @Test
    void failsOnPaidOffDebtTheStoreStillHolds() {
        Path repo = seededOldRepo();
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR),
                source -> source.replace("        System.out.println(\"pricing \" + net);\n", ""));
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("failed:"));
        assertThat(proof(repo)).doesNotExist();
    }

    @Test
    void failsOnARuleWithNoEntry() {
        Path repo = seededOldRepo();
        FixtureRepo.edit(repo.resolve("core/archunit_store/stored.rules"),
                text -> text.lines().filter(line -> !line.startsWith("corral.logging.no-system-out="))
                        .reduce("", (all, line) -> all + line + "\n"));
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("failed:"));
        assertThat(proof(repo)).doesNotExist();
    }

    @Test
    void aBuildThatCannotCompileIsAFailureNotAnAlreadyUpgradedTeam() {
        Path repo = seededOldRepo();
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source + "\nthis does not compile\n");
        FixtureRepo.commit(repo);

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("failed:"));
        assertThat(result.output()).doesNotContain("already on");
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
        assertThat(proof(repo)).doesNotExist();
    }

    @Test
    void aFailedRunRemovesAStaleProofOfTheSameHead() {
        Path repo = seededOldRepo();
        FixtureRepo.edit(repo.resolve(PRICE_CALCULATOR), source -> source.replace(
                "        return net.add(", "        System.out.println(\"again \" + net);\n        return net.add("));
        FixtureRepo.commit(repo);
        FixtureRepo.write(proof(repo), "head=" + FixtureRepo.head(repo) + "\nfrom=0.5.0\n");

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(proof(repo)).doesNotExist();
    }
}
