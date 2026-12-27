package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RenameRuleTest {

    private static final String CORE_STORE = "core/archunit_store";
    private static final String APP_STORE = "app/archunit_store";
    private static final String APP_SETTINGS = "app/src/test/resources/corral.properties";
    private static final String VIOLATIONS = "Class <com.acme.core.FooImpl> is named Impl in (FooImpl.java:0)\n"
            + "Class <com.acme.core.BarImpl> is named Impl in (BarImpl.java:0)\n";

    private static SetupProgram.Result rename(Path repo, String... options) {
        String[] args = new String[options.length + 2];
        args[0] = "rename-rule";
        args[1] = repo.toString();
        System.arraycopy(options, 0, args, 2, options.length);
        return SetupProgram.run(args);
    }

    private static Path coreStore() {
        return FixtureRepo.committedCopy("maven-shared",
                Map.of(CORE_STORE + "/stored.rules", "acme.a=acme.a\n", CORE_STORE + "/acme.a", VIOLATIONS));
    }

    private static void assertRefused(Path repo, SetupProgram.Result result, String text) {
        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: " + text);
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void movesTheKeyAndRenamesTheFileNamedAfterIt() {
        Path repo = coreStore();

        SetupProgram.Result result = rename(repo, "--from", "acme.a", "--to", "acme.z");

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("moved: core " + CORE_STORE + " acme.a -> acme.z (2 violations)");
        assertThat(FixtureRepo.read(repo.resolve(CORE_STORE + "/stored.rules"))).isEqualTo("acme.z=acme.z\n");
        assertThat(FixtureRepo.read(repo.resolve(CORE_STORE + "/acme.z"))).isEqualTo(VIOLATIONS);
        assertThat(repo.resolve(CORE_STORE + "/acme.a")).doesNotExist();
    }

    @Test
    void movesEveryStoreAndTheExclusion() {
        Path repo = FixtureRepo.committedCopy("maven-shared", Map.of(
                CORE_STORE + "/stored.rules", "acme.a=acme.a\n", CORE_STORE + "/acme.a", VIOLATIONS,
                APP_STORE + "/stored.rules", "acme.a=0b1c-uuid\nacme.b=acme.b\n", APP_STORE + "/0b1c-uuid", VIOLATIONS,
                APP_STORE + "/acme.b", VIOLATIONS,
                APP_SETTINGS, "corral.exclude.acme.a=We ship a CLI.\ncorral.exclude.acme.b=x\n"));

        SetupProgram.Result result = rename(repo, "--from", "acme.a", "--to", "acme.z");

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains(
                "moved: core " + CORE_STORE + " acme.a -> acme.z (2 violations)",
                "moved: app " + APP_STORE + " acme.a -> acme.z (2 violations)",
                "excluded: app " + APP_SETTINGS);
        assertThat(FixtureRepo.read(repo.resolve(APP_STORE + "/stored.rules")))
                .isEqualTo("acme.z=0b1c-uuid\nacme.b=acme.b\n");
        assertThat(FixtureRepo.read(repo.resolve(APP_STORE + "/0b1c-uuid"))).isEqualTo(VIOLATIONS);
        assertThat(FixtureRepo.read(repo.resolve(APP_SETTINGS)))
                .isEqualTo("corral.exclude.acme.z=We ship a CLI.\ncorral.exclude.acme.b=x\n");
    }

    @Test
    void requiresBothIds() {
        Path repo = coreStore();

        assertRefused(repo, rename(repo, "--from", "acme.a"), "--from <id> and --to <id> are required");
    }

    @Test
    void refusesACatalogId() {
        Path repo = coreStore();

        assertRefused(repo, rename(repo, "--from", "corral.logging.no-stdout", "--to", "acme.z"),
                "corral.logging.no-stdout is a Corral catalog id; rename-rule renames a team's own rules");
        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "corral.acme.z"),
                "corral.acme.z is a Corral catalog id; rename-rule renames a team's own rules");
    }

    @Test
    void refusesTheSameId() {
        Path repo = coreStore();

        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "acme.a"),
                "--from and --to are both acme.a; a rename needs a new id");
    }

    @Test
    void reportsAnUnreadableStoreFile() throws Exception {
        Path store = Files.createTempDirectory("corral-store-");
        Path stray = Files.writeString(store.resolve("stray"), "x\n");
        Files.setPosixFilePermissions(stray, Set.of());

        assertThatThrownBy(() -> SetupProgram.call("StoreSnapshot", "of", new Class<?>[] {Path.class}, store))
                .hasMessageContaining("cannot read the freeze store " + store + ": ");
    }

    @Test
    void namesTheRestoreCommandsWhenAWriteFails() throws Exception {
        Path repo = FixtureRepo.committedCopy("maven-shared", Map.of(
                CORE_STORE + "/stored.rules", "acme.a=acme.a\n", CORE_STORE + "/acme.a", VIOLATIONS,
                APP_STORE + "/stored.rules", "acme.a=acme.a\n", APP_STORE + "/acme.a", VIOLATIONS));
        Files.setPosixFilePermissions(repo.resolve(APP_STORE + "/stored.rules"), PosixFilePermissions.fromString("r--r--r--"));

        SetupProgram.Result result = rename(repo, "--from", "acme.a", "--to", "acme.z");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: cannot finish the rename: ", "; run: git -C ",
                "'" + CORE_STORE + "/stored.rules'", "'" + CORE_STORE + "/acme.z'")
                .doesNotContain(APP_STORE + "/acme.z");
        assertThat(repo.resolve(APP_STORE + "/acme.a")).exists();
    }

    @Test
    void namesTheRestoreCommandsAfterAnInterruptedMove() {
        Path repo = FixtureRepo.committedCopy("maven-shared", Map.of(
                CORE_STORE + "/stored.rules", "acme.a=acme.a\n", CORE_STORE + "/acme.a", VIOLATIONS,
                APP_STORE + "/stored.rules", "acme.a=acme.a\n", APP_STORE + "/acme.a", VIOLATIONS));
        FixtureRepo.write(repo.resolve(CORE_STORE + "/stored.rules"), "acme.z=acme.z\n");
        FixtureRepo.git(repo, "mv", CORE_STORE + "/acme.a", CORE_STORE + "/acme.z");
        FixtureRepo.git(repo, "reset", "-q");

        SetupProgram.Result result = rename(repo, "--from", "acme.a", "--to", "acme.z");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: " + CORE_STORE + "/acme.z changed since HEAD; commit it first, or,"
                + " if a rename-rule run stopped part-way, run: git -C ").contains("clean -fq -- '" + CORE_STORE + "/acme.z'");
    }

    @Test
    void namesAFileAnInterruptedRecoveryLeftBehind() {
        Path repo = coreStore();
        FixtureRepo.write(repo.resolve(CORE_STORE + "/acme.z"), VIOLATIONS);

        SetupProgram.Result result = rename(repo, "--from", "acme.a", "--to", "acme.z");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: " + CORE_STORE + "/acme.z changed since HEAD; commit it first, or,"
                + " if a rename-rule run stopped part-way, run: git -C ").contains("clean -fq -- '" + CORE_STORE + "/acme.z'");
    }

    @Test
    void refusesAStoreValueItCannotRewrite() {
        Path repo = FixtureRepo.committedCopy("maven-shared",
                Map.of(CORE_STORE + "/stored.rules", "acme.a=acme\\u002ea\n", CORE_STORE + "/acme.a", VIOLATIONS));

        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "acme.z"), CORE_STORE
                + "/stored.rules writes acme.a in a form rename-rule cannot rewrite; write the line as acme.a=<file>,"
                + " commit it, and run rename-rule again");
    }

    @Test
    void refusesAStoreKeyItCannotRewrite() {
        Path repo = FixtureRepo.committedCopy("maven-shared",
                Map.of(CORE_STORE + "/stored.rules", "acme\\.a=acme.a\n", CORE_STORE + "/acme.a", VIOLATIONS));

        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "acme.z"), CORE_STORE
                + "/stored.rules writes acme.a in a form rename-rule cannot rewrite; write the line as acme.a=<file>,"
                + " commit it, and run rename-rule again");
    }

    @Test
    void refusesAnExclusionKeyItCannotRewrite() {
        Path repo = FixtureRepo.committedCopy("maven-shared", Map.of(CORE_STORE + "/stored.rules", "acme.a=acme.a\n",
                CORE_STORE + "/acme.a", VIOLATIONS, APP_SETTINGS, "corral.exclude.acme\\.a=We ship a CLI.\n"));

        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "acme.z"), APP_SETTINGS
                + " writes corral.exclude.acme.a in a form rename-rule cannot rewrite; write the line as"
                + " corral.exclude.acme.a=<reason>, commit it, and run rename-rule again");
    }

    @Test
    void refusesANewFileGitIgnores() {
        Path repo = FixtureRepo.committedCopy("maven-shared", Map.of(CORE_STORE + "/stored.rules", "acme.a=acme.a\n",
                CORE_STORE + "/acme.a", VIOLATIONS, CORE_STORE + "/.gitignore", "acme.z\n"));

        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "acme.z"), CORE_STORE
                + "/acme.z is ignored by git, so the moved violations would not be committed; change the ignore rule"
                + " that matches it, commit, and run rename-rule again");
    }

    @Test
    void refusesABadShape() {
        Path repo = coreStore();

        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "Acme.Z"),
                "--to: 'Acme.Z' is not lower-case dot-separated kebab-case");
    }

    @Test
    void refusesAnUnknownFrom() {
        Path repo = coreStore();

        assertRefused(repo, rename(repo, "--from", "acme.b", "--to", "acme.z"),
                "acme.b is in no freeze store and in no corral.exclude entry");
    }

    @Test
    void refusesATakenTo() {
        Path repo = FixtureRepo.committedCopy("maven-shared", Map.of(
                CORE_STORE + "/stored.rules", "acme.a=acme.a\nacme.b=acme.b\n", CORE_STORE + "/acme.a", VIOLATIONS,
                CORE_STORE + "/acme.b", VIOLATIONS, CORE_STORE + "/acme.c", VIOLATIONS,
                APP_SETTINGS, "corral.exclude.acme.d=reason\n"));

        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "acme.b"),
                "acme.b is already in the freeze store " + CORE_STORE);
        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "acme.d"),
                "acme.d is already excluded in " + APP_SETTINGS);
        assertRefused(repo, rename(repo, "--from", "acme.a", "--to", "acme.c"),
                CORE_STORE + "/acme.c already exists");
    }

    @Test
    void refusesAChangedStore() throws Exception {
        Path repo = coreStore();
        Path index = repo.resolve(CORE_STORE + "/stored.rules");
        Files.writeString(index, "acme.a=acme.a\n#edited\n");
        String status = FixtureRepo.gitStatus(repo);

        SetupProgram.Result result = rename(repo, "--from", "acme.a", "--to", "acme.z");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: " + CORE_STORE + "/stored.rules changed since HEAD; commit it"
                + " first, or, if a rename-rule run stopped part-way, run: git -C ");
        assertThat(FixtureRepo.gitStatus(repo)).isEqualTo(status);
        assertThat(FixtureRepo.read(index)).isEqualTo("acme.a=acme.a\n#edited\n");
        assertThat(repo.resolve(CORE_STORE + "/acme.a")).exists();
    }

    @Test
    void allowsChangedSources() {
        Path repo = coreStore();
        FixtureRepo.edit(repo.resolve("core/src/main/java/com/acme/core/PriceCalculator.java"),
                text -> text + "\n// edited\n");

        SetupProgram.Result result = rename(repo, "--from", "acme.a", "--to", "acme.z");

        assertThat(result.exitCode()).as(result.output()).isZero();
    }
}
