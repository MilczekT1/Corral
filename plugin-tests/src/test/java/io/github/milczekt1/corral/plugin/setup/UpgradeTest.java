package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UpgradeTest {

    private static final String POM = "<project><version>0.5.0</version></project>\n";
    private static final String BUMPED_POM = "<project><version>0.6.0</version></project>\n";
    private static final String STORE = "core/archunit_store";
    private static final String INTERRUPTED =
            ": the freeze store changed since HEAD; if an upgrade was interrupted, run: ";

    @TempDir
    Path temp;

    private Path storeRepo(String name) {
        Path repo = temp.resolve(name);
        FixtureRepo.write(repo.resolve("pom.xml"), POM);
        FixtureRepo.write(repo.resolve(STORE).resolve("stored.rules"), "corral.a=corral.a\n");
        FixtureRepo.write(repo.resolve(STORE).resolve("corral.a"), "violation\n");
        FixtureRepo.init(repo);
        return repo;
    }

    private static String quoted(Path path) throws IOException {
        return "'" + path.toRealPath().toString().replace("'", "'\\''") + "'";
    }

    private static String restoreCommand(SetupProgram.Result result) {
        String line = result.lines().stream().filter(text -> text.contains(INTERRUPTED)).findFirst()
                .orElseThrow(() -> new AssertionError("no restore command in:\n" + result.output()));
        return line.substring(line.indexOf(INTERRUPTED) + INTERRUPTED.length());
    }

    private static void shell(Path dir, String command) {
        try {
            Process process = new ProcessBuilder("sh", "-c", command).directory(dir.toFile())
                    .redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(1, TimeUnit.MINUTES) || process.exitValue() != 0 || !output.isEmpty()) {
                throw new AssertionError(command + "\n" + output);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void writeProof(Path repo, String root, String build) {
        FixtureRepo.write(repo.resolve(".git/corral-upgrade"),
                "head=" + FixtureRepo.head(repo) + "\nroot=" + root + "\nbuild=" + build + "\nfrom=0.5.0\n");
    }

    @Test
    void aStoreAnInterruptedUpgradeLeftIsNamedBeforeTheMissingProof() throws IOException {
        Path repo = storeRepo("it's interrupted");
        FixtureRepo.write(repo.resolve(STORE).resolve("corral.a"), "a re-frozen violation\n");
        FixtureRepo.write(repo.resolve(STORE).resolve("stored.rules"), "corral.a=corral.a\ncorral.new=corral.new\n");
        FixtureRepo.write(repo.resolve(STORE).resolve("corral.new"), "a seeded violation\n");
        FixtureRepo.write(repo.resolve(STORE).resolve("notes.txt"), "not part of the store\n");
        FixtureRepo.write(repo.resolve("pom.xml"), BUMPED_POM);

        SetupProgram.Result result = SetupProgram.run("upgrade", repo.toString());

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.lines()).containsExactly("error: " + STORE + INTERRUPTED + "git -C " + quoted(repo)
                + " restore --staged --worktree -- '" + STORE + "/corral.a' '" + STORE + "/stored.rules'; git -C "
                + quoted(repo) + " clean -fq -- '" + STORE + "/corral.new'");
        shell(temp, restoreCommand(result));
        assertThat(FixtureRepo.gitStatus(repo)).isEqualTo(" M pom.xml\n?? " + STORE + "/notes.txt\n");
    }

    @Test
    void upgradeCheckNamesTheRestoreCommandForAChangedStore() {
        Path repo = storeRepo("check");
        FixtureRepo.write(repo.resolve(STORE).resolve("stored.rules"), "corral.a=corral.a\ncorral.new=corral.new\n");
        FixtureRepo.write(repo.resolve(STORE).resolve("corral.new"), "a seeded violation\n");

        SetupProgram.Result result = SetupProgram.run("upgrade-check", repo.toString());

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).startsWith("error: commit or stash your changes first: " + STORE
                + "/stored.rules, " + STORE + "/corral.new; " + STORE + INTERRUPTED + "git -C ");
        shell(temp, restoreCommand(result));
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void aBuildInASubdirectoryNamesItsStoreFromTheTopLevel() throws IOException {
        Path top = temp.resolve("mono");
        Path build = top.resolve("services/shop");
        FixtureRepo.write(build.resolve("pom.xml"), POM);
        FixtureRepo.write(build.resolve(STORE).resolve("stored.rules"), "corral.a=corral.a\n");
        FixtureRepo.write(build.resolve(STORE).resolve("corral.a"), "violation\n");
        FixtureRepo.init(top);
        FixtureRepo.write(build.resolve(STORE).resolve("corral.a"), "a re-frozen violation\n");

        SetupProgram.Result result = SetupProgram.run("upgrade", build.toString());

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: services/shop/" + STORE + INTERRUPTED,
                "git -C " + quoted(top) + " restore --staged --worktree -- 'services/shop/" + STORE + "/corral.a'");
        shell(build, restoreCommand(result));
        assertThat(FixtureRepo.gitStatus(top)).isEmpty();
    }

    @Test
    void aStoreAtTheTopLevelIsPutBackByItsFilesNeverByTheWholeTree() {
        Path repo = temp.resolve("top store");
        FixtureRepo.write(repo.resolve("pom.xml"), POM);
        FixtureRepo.write(repo.resolve("stored.rules"), "corral.a=corral.a\n");
        FixtureRepo.write(repo.resolve("corral.a"), "violation\n");
        FixtureRepo.init(repo);
        FixtureRepo.write(repo.resolve("pom.xml"), BUMPED_POM);
        FixtureRepo.write(repo.resolve("corral.a"), "a re-frozen violation\n");
        FixtureRepo.write(repo.resolve("stored.rules"), "corral.a=corral.a\ncorral.b=corral.b\n");
        FixtureRepo.write(repo.resolve("corral.b"), "a seeded violation\n");

        SetupProgram.Result result = SetupProgram.run("upgrade", repo.toString());

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        String command = restoreCommand(result);
        assertThat(command).doesNotContain("pom.xml").doesNotContainPattern("(^|[ '])\\.('|;| |$)");
        shell(temp, command);
        assertThat(FixtureRepo.gitStatus(repo)).isEqualTo(" M pom.xml\n");
    }

    @Test
    void refusesAProofOfAnotherBuildTool() {
        Path repo = temp.resolve("both");
        FixtureRepo.write(repo.resolve("pom.xml"), POM);
        FixtureRepo.write(repo.resolve("settings.gradle"), "rootProject.name = 'both'\n");
        FixtureRepo.init(repo);
        writeProof(repo, ".", "gradle");

        SetupProgram.Result result = SetupProgram.run("upgrade", repo.toString(), "--build", "maven");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).startsWith("error: upgrade-check proved the gradle build in ., not the maven"
                + " build in .;");
    }

    @Test
    void refusesAProofOfAnotherBuildRoot() {
        Path top = temp.resolve("roots");
        FixtureRepo.write(top.resolve("pom.xml"), POM);
        FixtureRepo.write(top.resolve("services/app/pom.xml"), POM);
        FixtureRepo.init(top);
        writeProof(top, ".", "maven");

        SetupProgram.Result result = SetupProgram.run("upgrade", top.resolve("services/app").toString());

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).startsWith("error: upgrade-check proved the maven build in ., not the maven"
                + " build in services/app;");
    }

    @Test
    void reportsEachRuleTheReleaseChangedAndCountsTheRest() {
        List<String> lines = changeLines("core", List.of(
                change("acme.team-rule", "UNCHANGED", 2, 2),
                change("corral.gone", "UNWIRED", 1, 1),
                change("corral.java.no-optional-fields", "SEEDED", 0, 3),
                change("corral.logging.no-system-out", "UNCHANGED", 1, 1),
                change("corral.old-id", "REMOVED", 4, 4),
                change("corral.test.junit.no-disabled-without-reason", "REFROZEN", 4, 5),
                change("corral.test.no-thread-sleep", "UNWIRED", 1, 1)));

        assertThat(lines).containsExactly(
                "refrozen: core corral.test.junit.no-disabled-without-reason 4 -> 5",
                "seeded: core corral.java.no-optional-fields=3",
                "removed: core corral.old-id (retired)",
                "unwired: core corral.gone (now in no catalog entry)",
                "unwired: core corral.test.no-thread-sleep (now in TestingRulesGroup)",
                "unchanged: core 2 rules");
    }

    @Test
    void modulesReadingOneStoreShareTheirIds() {
        Path shared = temp.resolve("shared");
        Path own = temp.resolve("own");
        Map<Object, Object> stores = new LinkedHashMap<>();
        stores.put(module("core"), SetupProgram.newRecord("StoreSnapshot", shared, Map.of()));
        stores.put(module("app"), SetupProgram.newRecord("StoreSnapshot", shared, Map.of()));
        stores.put(module("web"), SetupProgram.newRecord("StoreSnapshot", own, Map.of()));
        Function<Object, Set<String>> ids = module -> Set.of(SetupProgram.component(module, "name") + ".rule");

        Map<?, ?> byStore = (Map<?, ?>) SetupProgram.call("Upgrade", "idsByStore",
                new Class<?>[] {Map.class, Function.class}, stores, ids);

        assertThat(byStore).isEqualTo(Map.of(shared, Set.of("core.rule", "app.rule"), own, Set.of("web.rule")));
    }

    private Object module(String name) {
        return SetupProgram.newRecord("Module", name, temp.resolve(name), true, true, false);
    }

    @SuppressWarnings("unchecked")
    private static List<String> changeLines(String module, List<Object> changes) {
        return (List<String>) SetupProgram.call("Upgrade", "changeLines", new Class<?>[] {String.class, List.class},
                module, changes);
    }

    private static Object change(String id, String kind, int before, int after) {
        return SetupProgram.newRecord("RuleChange", id, SetupProgram.constant("ChangeKind", kind), before, after);
    }
}
