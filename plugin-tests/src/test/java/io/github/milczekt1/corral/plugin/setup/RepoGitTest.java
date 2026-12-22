package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RepoGitTest {

    @TempDir
    Path temp;

    private static String git(Path dir, String... args) {
        return git(dir, Map.of(), args);
    }

    private static String git(Path dir, Map<String, String> environment, String... args) {
        List<String> command = new ArrayList<>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@t",
                "-c", "commit.gpgsign=false"));
        command.addAll(List.of(args));
        try {
            ProcessBuilder builder = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true);
            builder.environment().putAll(environment);
            Process process = builder.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(2, TimeUnit.MINUTES) || process.exitValue() != 0) {
                throw new IllegalStateException("git failed: " + command + "\n" + output);
            }
            return output;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private Path repository(String name) {
        Path repo = temp.resolve(name);
        FixtureRepo.write(repo.resolve("tracked.txt"), "one\n");
        FixtureRepo.init(repo);
        return repo;
    }

    private static Object call(String type, String method, Class<?>[] types, Object... args) {
        return SetupProgram.call(type, method, types, args);
    }

    private static Path topLevel(Path dir) {
        return (Path) call("RepoGit", "topLevel", new Class<?>[] {Path.class}, dir);
    }

    @SuppressWarnings("unchecked")
    private static List<String> changedPaths(Path top) {
        return (List<String>) call("RepoGit", "changedPaths", new Class<?>[] {Path.class}, top);
    }

    private static Path gitDir(Path top) {
        return (Path) call("RepoGit", "gitDir", new Class<?>[] {Path.class}, top);
    }

    private record Changed(String path, String before, String after) {
    }

    private static List<Changed> changedFiles(Path top) {
        List<?> files = (List<?>) call("RepoGit", "changedFiles", new Class<?>[] {Path.class}, top);
        return files.stream().map(file -> new Changed((String) SetupProgram.component(file, "path"),
                (String) SetupProgram.component(file, "before"), (String) SetupProgram.component(file, "after")))
                .toList();
    }

    private static Object proof(String head, String root, String build, Set<String> from,
            Map<String, String> archunit) {
        return SetupProgram.newRecord("UpgradeProof", head, root, build, from, archunit);
    }

    @Test
    void changedPathsListUntrackedFilesAndPathsWithSpaces() throws IOException {
        Path repo = repository("my repo");
        FixtureRepo.write(repo.resolve("a b/ü.txt"), "new\n");
        Files.writeString(repo.resolve("tracked.txt"), "two\n");

        assertThat(changedPaths(topLevel(repo))).containsExactlyInAnyOrder("a b/ü.txt", "tracked.txt");
    }

    @Test
    void changedPathsListBothPathsOfARename() {
        Path repo = repository("renames");
        git(repo, "mv", "tracked.txt", "moved.txt");

        assertThat(changedPaths(topLevel(repo))).containsExactlyInAnyOrder("moved.txt", "tracked.txt");
    }

    @Test
    void pathsAreRelativeToTheTopLevelWhenTheBuildIsInASubdirectory() throws IOException {
        Path repo = repository("sub");
        Files.createDirectories(repo.resolve("services/app"));
        FixtureRepo.write(repo.resolve("docs/readme.md"), "hello\n");

        Path top = topLevel(repo.resolve("services/app"));

        assertThat(top).isEqualTo(repo.toRealPath());
        assertThat(changedPaths(top)).containsExactly("docs/readme.md");
    }

    @Test
    void changedFilesReadHeadAndTheWorkingTree() throws IOException {
        Path repo = repository("files");
        FixtureRepo.write(repo.resolve("gone.txt"), "bye\n");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "second");
        Files.delete(repo.resolve("gone.txt"));
        Files.writeString(repo.resolve("tracked.txt"), "two\n");
        FixtureRepo.write(repo.resolve("fresh.txt"), "new\n");

        List<Changed> files = changedFiles(topLevel(repo));

        assertThat(files).containsExactlyInAnyOrder(new Changed("gone.txt", "bye\n", null),
                new Changed("tracked.txt", "one\n", "two\n"), new Changed("fresh.txt", null, "new\n"));
    }

    @Test
    void aStoreFileIsAStoredRulesFileOrOneItNamesInHeadOrTheWorkingTree() {
        Path repo = temp.resolve("stores");
        FixtureRepo.write(repo.resolve("committed/stored.rules"), "rule=abc\n");
        FixtureRepo.write(repo.resolve("committed/abc"), "violation\n");
        FixtureRepo.write(repo.resolve("committed/pom.xml"), "<project/>\n");
        FixtureRepo.init(repo);
        FixtureRepo.write(repo.resolve("created/stored.rules"), "rule=def\n");
        FixtureRepo.write(repo.resolve("created/def"), "violation\n");
        FixtureRepo.write(repo.resolve("plain/file"), "x\n");
        Path top = topLevel(repo);

        assertThat(isStoreFile(top, "committed/stored.rules")).isTrue();
        assertThat(isStoreFile(top, "committed/abc")).isTrue();
        assertThat(isStoreFile(top, "created/def")).isTrue();
        assertThat(isStoreFile(top, "committed/pom.xml")).isFalse();
        assertThat(isStoreFile(top, "plain/file")).isFalse();
    }

    private static boolean isStoreFile(Path top, String path) {
        return !((List<?>) call("RepoGit", "storeFiles", new Class<?>[] {Path.class, List.class}, top, List.of(path)))
                .isEmpty();
    }

    @Test
    void aStoreAtTheTopLevelHoldsOnlyItsIndexAndTheFilesItNames() {
        Path repo = temp.resolve("top-store");
        FixtureRepo.write(repo.resolve("stored.rules"), "corral.a=corral.a\n");
        FixtureRepo.write(repo.resolve("corral.a"), "violation\n");
        FixtureRepo.write(repo.resolve("pom.xml"), "<project/>\n");
        FixtureRepo.init(repo);
        FixtureRepo.write(repo.resolve("stored.rules"), "corral.b=corral.b\n");
        FixtureRepo.write(repo.resolve("corral.b"), "violation\n");
        Path top = topLevel(repo);

        assertThat(isStoreFile(top, "stored.rules")).isTrue();
        assertThat(isStoreFile(top, "corral.a")).isTrue();
        assertThat(isStoreFile(top, "corral.b")).isTrue();
        assertThat(isStoreFile(top, "pom.xml")).isFalse();
    }

    @Test
    void aPathIsNamedFromTheTopLevelThroughASymbolicLink() throws IOException {
        Path repo = repository("linked");
        Path link = Files.createSymbolicLink(temp.resolve("link"), repo);

        assertThat(relative(topLevel(repo), link.resolve("core/archunit_store"))).isEqualTo("core/archunit_store");
        assertThat(relative(topLevel(repo), link)).isEqualTo(".");
    }

    private static String relative(Path top, Path path) {
        return (String) call("RepoGit", "relative", new Class<?>[] {Path.class, Path.class}, top, path);
    }

    @Test
    void theSystemGitConfigurationIsRead() throws IOException {
        Path repo = repository("autocrlf");
        Map<String, String> autocrlf = Map.of(
                "GIT_CONFIG_SYSTEM", Files.writeString(temp.resolve("system-gitconfig"), "[core]\n\tautocrlf = true\n")
                        .toString(),
                "GIT_CONFIG_GLOBAL", Files.writeString(temp.resolve("global-gitconfig"), "").toString());
        Path tracked = repo.resolve("tracked.txt");
        Files.delete(tracked);
        git(repo, autocrlf, "checkout", "--", "tracked.txt");
        Files.write(tracked, Files.readAllBytes(tracked));
        Files.setLastModifiedTime(tracked,
                FileTime.fromMillis(Files.getLastModifiedTime(tracked).toMillis() + 10_000));

        SetupProgram.Result result = SetupProgram.runProcess(repo, autocrlf, "upgrade-check", repo.toString());

        assertThat(Files.readString(tracked)).isEqualTo("one\r\n");
        assertThat(result.output()).doesNotContain("commit or stash").contains("neither pom.xml");
    }

    @Test
    void aGitDirInTheEnvironmentIsIgnored() throws IOException {
        Path repo = repository("own");
        Path other = repository("other");
        Files.writeString(repo.resolve(".git/corral-upgrade"), "head=a\n");
        Files.writeString(other.resolve(".git/corral-upgrade"), "head=b\n");

        SetupProgram.Result result = SetupProgram.runProcess(repo,
                Map.of("GIT_DIR", other.resolve(".git").toString()), "clean", repo.toString());

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(repo.resolve(".git/corral-upgrade")).doesNotExist();
        assertThat(other.resolve(".git/corral-upgrade")).exists();
    }

    @Test
    void aRepositoryWithNoCommitsNamesGitsError() {
        Path repo = temp.resolve("no-commits");
        FixtureRepo.write(repo.resolve("file.txt"), "x\n");
        git(repo, "init", "-q");
        Path top = topLevel(repo);

        assertThatThrownBy(() -> call("RepoGit", "head", new Class<?>[] {Path.class}, top))
                .hasMessageStartingWith("git rev-parse HEAD failed in " + top + ": fatal: ");
    }

    @Test
    void aGitFailureInsideARepositoryIsNotCalledNoRepository() {
        Path gitDir = repository("inside").resolve(".git");

        assertThatThrownBy(() -> topLevel(gitDir))
                .hasMessageStartingWith("git rev-parse --show-toplevel failed in " + gitDir + ": fatal: ");
    }

    @Test
    void aDirectoryOutsideAnyRepositoryIsRefused() {
        Path outside = temp.resolve("plain");
        FixtureRepo.write(outside.resolve("file.txt"), "x\n");

        assertThatThrownBy(() -> topLevel(outside))
                .hasMessage(outside + " is not in a git repository; this command needs one");
    }

    @Test
    void aFileInsteadOfADirectoryIsRefused() {
        Path file = temp.resolve("plain.txt");
        FixtureRepo.write(file, "x\n");

        assertThatThrownBy(() -> topLevel(file))
                .hasMessage(file + " is not in a git repository; this command needs one");
    }

    @Test
    void theProofRoundTripsAndCleanDeletesIt() throws ReflectiveOperationException, IOException {
        Path repo = repository("proof");
        Path gitDir = gitDir(topLevel(repo));
        String head = (String) call("RepoGit", "head", new Class<?>[] {Path.class}, topLevel(repo));
        Class<?> type = SetupProgram.type("UpgradeProof");
        Object written = proof(head, "services/shop", "maven", new TreeSet<>(Set.of("0.5.0", "0.5.1")),
                new TreeMap<>(Map.of("core", "1.4.0", "app", "1.3.0")));

        Method read = type.getDeclaredMethod("read", Path.class);
        read.setAccessible(true);
        assertThat((Optional<?>) read.invoke(null, gitDir)).isEmpty();
        Method write = type.getDeclaredMethod("write", Path.class);
        write.setAccessible(true);
        write.invoke(written, gitDir);

        assertThat(Files.readAllLines(gitDir.resolve("corral-upgrade"))).containsExactly("head=" + head,
                "root=services/shop", "build=maven", "from=0.5.0,0.5.1", "archunit.app=1.3.0", "archunit.core=1.4.0");
        assertThat(((Optional<?>) read.invoke(null, gitDir)).orElseThrow()).isEqualTo(written);

        SetupProgram.Result result = SetupProgram.run("clean", repo.toString());

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(gitDir.resolve("corral-upgrade")).doesNotExist();
    }

    @Test
    void cleanOutsideGitStillRuns() {
        Path plain = temp.resolve("not-git");
        FixtureRepo.write(plain.resolve("file.txt"), "x\n");

        SetupProgram.Result result = SetupProgram.run("clean", plain.toString());

        assertThat(result.exitCode()).as(result.output()).isZero();
    }

    @Test
    void storeDirsAtHeadAndAtHeadReadFromTheTopLevel() {
        Path repo = temp.resolve("repo");
        Path store = repo.resolve("build root/core/archunit_store");
        FixtureRepo.write(store.resolve("stored.rules"), "rule.a=rule.a\nrule.b=rule.b\n");
        FixtureRepo.write(store.resolve("rule.a"), "one\ntwo\n");
        FixtureRepo.write(store.resolve("rule.b"), "three\n");
        FixtureRepo.write(repo.resolve("build root/core/Main.java"), "class Main { }\n");
        FixtureRepo.init(repo);
        FixtureRepo.deleteTree(store);
        assertThat(store).doesNotExist();
        Path top = topLevel(repo);

        @SuppressWarnings("unchecked")
        Set<Path> dirs = (Set<Path>) call("RepoGit", "storeDirsAtHead", new Class<?>[] {Path.class}, top);
        Object snapshot = call("StoreSnapshot", "atHead", new Class<?>[] {Path.class, Path.class}, top,
                dirs.iterator().next());

        assertThat(dirs).containsExactly(top.resolve("build root/core/archunit_store"));
        assertThat(SetupProgram.component(snapshot, "index")).isEqualTo(Map.of("rule.a", "rule.a", "rule.b", "rule.b"));
        assertThat(SetupProgram.component(snapshot, "violations"))
                .isEqualTo(Map.of("rule.a", List.of("one", "two"), "rule.b", List.of("three")));
    }

    @Test
    void headWithoutAStoreThereGivesAnEmptySnapshot() {
        Path top = topLevel(repository("no store"));

        Object snapshot = call("StoreSnapshot", "atHead", new Class<?>[] {Path.class, Path.class}, top,
                top.resolve("core/archunit_store"));

        assertThat(SetupProgram.component(snapshot, "index")).isEqualTo(Map.of());
        assertThat(SetupProgram.component(snapshot, "violations")).isEqualTo(Map.of());
    }

    @Test
    void aStoreAtTheTopLevelIsAStoreDirectoryAtHead() {
        Path repo = temp.resolve("top store");
        FixtureRepo.write(repo.resolve("stored.rules"), "rule.a=rule.a\n");
        FixtureRepo.write(repo.resolve("rule.a"), "one\n");
        FixtureRepo.init(repo);
        Path top = topLevel(repo);

        assertThat(call("RepoGit", "storeDirsAtHead", new Class<?>[] {Path.class}, top)).isEqualTo(Set.of(top));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> classRenames(Path top) {
        return (Map<String, String>) call("RepoGit", "classRenames", new Class<?>[] {Path.class}, top);
    }

    private static String javaClass(String packageName, String name) {
        return """
                package %s;

                public class %s {

                    int one() {
                        return 1;
                    }

                    int two() {
                        return 2;
                    }
                }
                """.formatted(packageName, name);
    }

    private static String kotlinClass(String packageName, String name) {
        return """
                package %s

                class %s {

                    fun one(): Int {
                        return 1
                    }

                    fun two(): Int {
                        return 2
                    }
                }
                """.formatted(packageName, name);
    }

    @Test
    void classRenamesReadAnUntrackedRenameAndLeaveTheIndexAlone() throws IOException {
        Path repo = temp.resolve("class-rename");
        Path foo = repo.resolve("src/main/java/com/acme/Foo.java");
        FixtureRepo.write(foo, javaClass("com.acme", "Foo"));
        FixtureRepo.write(repo.resolve("tracked.txt"), "one\n");
        FixtureRepo.init(repo);
        Files.writeString(repo.resolve("tracked.txt"), "two\n");
        git(repo, "add", "tracked.txt");
        Path fooTest = Files.move(foo, foo.resolveSibling("FooTest.java"));
        FixtureRepo.edit(fooTest, source -> source.replace("class Foo ", "class FooTest "));
        String staged = git(repo, "diff", "--cached", "--name-only");

        Map<String, String> renames = classRenames(topLevel(repo));

        assertThat(renames).isEqualTo(Map.of("com.acme.Foo", "com.acme.FooTest"));
        assertThat(git(repo, "diff", "--cached", "--name-only")).isEqualTo(staged).isEqualTo("tracked.txt\n");
    }

    @Test
    void aCleanTreeHasNoClassRenamesAndIsNotHashed() throws IOException {
        Path repo = temp.resolve("clean");
        Path foo = repo.resolve("src/com/acme/Foo.java");
        FixtureRepo.write(foo, javaClass("com.acme", "Foo"));
        FixtureRepo.write(repo.resolve(".gitattributes"), "*.java filter=failing\n");
        // Do not drop this: git status hashes a file modified in the same second as its index was written.
        Files.setLastModifiedTime(foo, FileTime.fromMillis(Files.getLastModifiedTime(foo).toMillis() - 60_000));
        FixtureRepo.init(repo);
        // Git runs a required clean filter whenever it hashes a file, and this one always fails.
        git(repo, "config", "filter.failing.clean", "false");
        git(repo, "config", "filter.failing.required", "true");

        assertThat(classRenames(topLevel(repo))).isEmpty();
    }

    @Test
    void aModifiedSourceFileIsNoClassRename() {
        Path repo = temp.resolve("modified");
        Path foo = repo.resolve("src/com/acme/Foo.java");
        FixtureRepo.write(foo, javaClass("com.acme", "Foo"));
        FixtureRepo.init(repo);
        FixtureRepo.edit(foo, source -> source.replace("return 2;", "return 3;"));

        assertThat(classRenames(topLevel(repo))).isEmpty();
    }

    @Test
    void aPackageMoveIsOneRenamePerFile() throws IOException {
        Path repo = temp.resolve("package-move");
        Path acme = repo.resolve("src/com/acme");
        FixtureRepo.write(acme.resolve("Foo.java"), javaClass("com.acme", "Foo"));
        FixtureRepo.write(acme.resolve("Bar.kt"), kotlinClass("com.acme", "Bar"));
        FixtureRepo.write(acme.resolve("notes.txt"), "one\ntwo\nthree\n");
        FixtureRepo.init(repo);
        Path core = Files.createDirectories(acme.resolve("core"));
        for (String name : List.of("Foo.java", "Bar.kt", "notes.txt")) {
            Files.move(acme.resolve(name), core.resolve(name));
        }
        FixtureRepo.edit(core.resolve("Foo.java"), source -> source.replace("com.acme;", "com.acme.core;"));
        FixtureRepo.edit(core.resolve("Bar.kt"), source -> source.replace("com.acme\n", "com.acme.core\n"));

        Map<String, String> renames = classRenames(topLevel(repo));

        assertThat(renames)
                .isEqualTo(Map.of("com.acme.Foo", "com.acme.core.Foo", "com.acme.Bar", "com.acme.core.Bar"));
    }

    private Path renamed(String name, String from, String to) throws IOException {
        Path repo = temp.resolve(name);
        Path source = repo.resolve(from);
        FixtureRepo.write(source, javaClass("com.acme", "Foo"));
        FixtureRepo.init(repo);
        Path target = repo.resolve(to);
        Files.createDirectories(target.getParent());
        Files.move(source, target);
        return repo;
    }

    @Test
    void aClassWithoutAPackageIsNamedByItsFileAlone() throws IOException {
        Path repo = temp.resolve("default package");
        Path foo = repo.resolve("src/Foo.java");
        FixtureRepo.write(foo, javaClass("x", "Foo").replace("package x;\n\n", ""));
        FixtureRepo.init(repo);
        Path fooTest = Files.move(foo, foo.resolveSibling("FooTest.java"));
        FixtureRepo.edit(fooTest, source -> source.replace("class Foo ", "class FooTest "));

        assertThat(classRenames(topLevel(repo))).isEqualTo(Map.of("Foo", "FooTest"));
    }

    @Test
    void aMoveThatKeepsTheClassNameIsNoRename() throws IOException {
        Path repo = renamed("same name", "src/main/java/com/acme/Foo.java", "src/test/java/com/acme/Foo.java");

        assertThat(classRenames(topLevel(repo))).isEmpty();
    }

    @Test
    void oneClassNameRenamedTwoWaysIsRefused() throws IOException {
        Path repo = temp.resolve("two ways");
        Path main = repo.resolve("src/main/java/com/acme/Foo.java");
        Path fixtures = repo.resolve("src/testFixtures/java/com/acme/Foo.java");
        FixtureRepo.write(main, javaClass("com.acme", "Foo"));
        FixtureRepo.write(fixtures, javaClass("com.acme", "Foo").replace("return 2;", "return 22;"));
        FixtureRepo.init(repo);
        FixtureRepo.edit(Files.move(main, main.resolveSibling("Bar.java")),
                source -> source.replace("class Foo ", "class Bar "));
        FixtureRepo.edit(Files.move(fixtures, fixtures.resolveSibling("Baz.java")),
                source -> source.replace("class Foo ", "class Baz "));

        assertThatThrownBy(() -> classRenames(topLevel(repo)))
                .hasMessageContaining("com.acme.Foo was renamed to both com.acme.Bar and com.acme.Baz");
    }

    private static Set<String> temporaryIndexes() throws IOException {
        try (Stream<Path> files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return files.map(file -> file.getFileName().toString()).filter(name -> name.startsWith("corral-renames-"))
                    .collect(Collectors.toSet());
        }
    }

    @Test
    void theTemporaryIndexIsDeleted() throws IOException {
        Path repo = renamed("temporary index", "src/com/acme/Foo.java", "src/com/acme/core/Foo.java");
        FixtureRepo.edit(repo.resolve("src/com/acme/core/Foo.java"),
                source -> source.replace("com.acme;", "com.acme.core;"));
        Set<String> before = temporaryIndexes();

        assertThat(classRenames(topLevel(repo))).isEqualTo(Map.of("com.acme.Foo", "com.acme.core.Foo"));
        assertThat(temporaryIndexes()).isSubsetOf(before);
    }
}
