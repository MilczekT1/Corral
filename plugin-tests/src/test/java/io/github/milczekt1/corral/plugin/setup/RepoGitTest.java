package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RepoGitTest {

    @TempDir
    Path temp;

    private static void git(Path dir, String... args) {
        List<String> command = new ArrayList<>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@t",
                "-c", "commit.gpgsign=false"));
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(2, TimeUnit.MINUTES) || process.exitValue() != 0) {
                throw new IllegalStateException("git failed: " + command + "\n" + output);
            }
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
        git(repo, "init", "-q");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "first");
        return repo;
    }

    private static Object call(String type, String method, Class<?>[] types, Object... args) {
        try {
            Method m = SetupProgram.type(type).getDeclaredMethod(method, types);
            m.setAccessible(true);
            return m.invoke(null, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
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
        return files.stream().map(file -> {
            try {
                Class<?> type = file.getClass();
                return new Changed((String) component(type, file, "path"), (String) component(type, file, "before"),
                        (String) component(type, file, "after"));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }).toList();
    }

    private static Object component(Class<?> type, Object value, String name) throws ReflectiveOperationException {
        Method accessor = type.getDeclaredMethod(name);
        accessor.setAccessible(true);
        return accessor.invoke(value);
    }

    private static Object proof(String head, Set<String> from, Map<String, String> archunit) {
        try {
            Constructor<?> constructor = SetupProgram.type("UpgradeProof")
                    .getDeclaredConstructor(String.class, Set.class, Map.class);
            constructor.setAccessible(true);
            return constructor.newInstance(head, from, archunit);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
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
    void aStoreFileIsOneBesideAStoredRulesFileInHeadOrTheWorkingTree() {
        Path repo = temp.resolve("stores");
        FixtureRepo.write(repo.resolve("committed/stored.rules"), "index\n");
        FixtureRepo.write(repo.resolve("committed/abc"), "violation\n");
        git(repo, "init", "-q");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "first");
        FixtureRepo.write(repo.resolve("created/stored.rules"), "index\n");
        FixtureRepo.write(repo.resolve("created/def"), "violation\n");
        FixtureRepo.write(repo.resolve("plain/file"), "x\n");
        Path top = topLevel(repo);

        assertThat(isStoreFile(top, "committed/abc")).isTrue();
        assertThat(isStoreFile(top, "created/def")).isTrue();
        assertThat(isStoreFile(top, "plain/file")).isFalse();
    }

    private static boolean isStoreFile(Path top, String path) {
        return (boolean) call("RepoGit", "isStoreFile", new Class<?>[] {Path.class, String.class}, top, path);
    }

    @Test
    void aDirectoryOutsideAnyRepositoryIsRefused() {
        Path outside = temp.resolve("plain");
        FixtureRepo.write(outside.resolve("file.txt"), "x\n");

        assertThatThrownBy(() -> topLevel(outside)).hasMessage(outside + " is not in a git repository; upgrade needs one");
    }

    @Test
    void theProofRoundTripsAndCleanDeletesIt() throws ReflectiveOperationException, IOException {
        Path repo = repository("proof");
        Path gitDir = gitDir(topLevel(repo));
        String head = (String) call("RepoGit", "head", new Class<?>[] {Path.class}, topLevel(repo));
        Class<?> type = SetupProgram.type("UpgradeProof");
        Object written = proof(head, new TreeSet<>(Set.of("0.5.0", "0.5.1")), new TreeMap<>(Map.of("core", "1.4.0", "app", "1.3.0")));

        Method read = type.getDeclaredMethod("read", Path.class);
        read.setAccessible(true);
        assertThat((Optional<?>) read.invoke(null, gitDir)).isEmpty();
        Method write = type.getDeclaredMethod("write", Path.class);
        write.setAccessible(true);
        write.invoke(written, gitDir);

        assertThat(Files.readAllLines(gitDir.resolve("corral-upgrade"))).containsExactly("head=" + head,
                "from=0.5.0,0.5.1", "archunit.app=1.3.0", "archunit.core=1.4.0");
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
}
