package io.github.milczekt1.corral.plugin.setup;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

final class FixtureRepo {

    private static final Path AFTER = Path.of("src", "test", "resources", "fixtures", "after");
    private static final Path CASES = Path.of("evals", "cases");
    private static final Path GRADLE_WRAPPER = Path.of("src", "test", "resources", "gradle-wrapper");
    private static final String VERSION = System.getProperty("corral.version");
    private static final Set<String> UNSCANNED = Set.of(".git", ".gradle");

    private FixtureRepo() {
    }

    static Path copy(String fixture) {
        return copy(fixture, VERSION);
    }

    static Path copy(String fixture, String corralVersion) {
        if (VERSION == null) {
            throw new IllegalStateException("system property corral.version is not set; run the tests through Maven");
        }
        try {
            Path source = Files.isDirectory(AFTER.resolve(fixture))
                    ? AFTER.resolve(fixture)
                    : CASES.resolve(fixture).resolve("repo");
            Path target = Files.createTempDirectory("corral-fixture-").resolve("corral setup " + fixture);
            copyTree(source, target);
            substituteVersion(target, corralVersion);
            if (Files.exists(target.resolve("pom.xml"))) {
                copyMavenWrapper(target);
            }
            if (Files.exists(target.resolve("settings.gradle")) || Files.exists(target.resolve("settings.gradle.kts"))) {
                copyGradleWrapper(target);
            }
            git(target, "init", "-q");
            commit(target);
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void assertFreshCorralInstalled() {
        String localRepository = System.getProperty("corral.local-repository");
        if (VERSION == null || localRepository == null) {
            throw new IllegalStateException(
                    "system properties corral.version and corral.local-repository are not set; run the tests through Maven");
        }
        String jar = "corral-rules-" + VERSION + ".jar";
        Path installed = Path.of(localRepository, "io", "github", "milczekt1", "corral-rules", VERSION, jar);
        Path built = Path.of("..", "corral-rules", "target", jar);
        if (!Files.isRegularFile(installed) || !Files.isRegularFile(built) || !sha256(installed).equals(sha256(built))) {
            throw new AssertionError("run ./mvnw install first: the nested builds resolve Corral from the local repository");
        }
    }

    /**
     * A copy of {@code fixture} with each {@code storedRules} entry (store directory to its stored.rules text) and
     * each {@code files} entry (path to content) written and committed.
     */
    static Path withTeamRuleStore(String fixture, Map<String, String> storedRules, Map<String, String> files) {
        Path repo = copy(fixture);
        storedRules.forEach((store, index) -> write(repo.resolve(store).resolve("stored.rules"), index));
        files.forEach((path, content) -> write(repo.resolve(path), content));
        commit(repo);
        return repo;
    }

    static void init(Path repo) {
        try {
            git(repo, "init", "-q");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        commit(repo);
    }

    static String head(Path repo) {
        try {
            return git(repo, "rev-parse", "HEAD").strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void commit(Path repo) {
        try {
            git(repo, "add", "-A");
            git(repo, "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false", "commit", "-q", "-m", "fixture");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String gitStatus(Path repo) {
        try {
            return git(repo, "status", "--porcelain");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The path, relative to {@code top}, of the file {@code store}'s stored.rules names for {@code key}. */
    static String storeFile(Path top, String store, String key) {
        Properties index = new Properties();
        try {
            index.load(new StringReader(read(top.resolve(store).resolve("stored.rules"))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String file = index.getProperty(key);
        if (file == null) {
            throw new AssertionError(key + " is not in " + store + "/stored.rules");
        }
        return store + "/" + file.strip();
    }

    /** Moves everything but {@code .git} from {@code top} into {@code build}, a directory below it, and commits. */
    static void moveInto(Path top, Path build) {
        Path first = top.relativize(build).getName(0);
        try (Stream<Path> entries = Files.list(top)) {
            List<Path> moved = entries.filter(entry -> !entry.getFileName().toString().equals(".git")
                    && !entry.getFileName().equals(first)).toList();
            Files.createDirectories(build);
            for (Path entry : moved) {
                Files.move(entry, build.resolve(entry.getFileName()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        commit(top);
    }

    static void deleteTree(Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void edit(Path file, UnaryOperator<String> change) {
        write(file, change.apply(read(file)));
    }

    static void write(Path file, String content) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Includes build output directories, which the program's own {@code Marker.find} skips. */
    static List<Path> markedFiles(Path repo) {
        String marker = "// corral-setup:" + "temporary.";
        return scanned(repo).filter(Files::isRegularFile).filter(file -> readBytes(file).contains(marker)).toList();
    }

    /** Split so no source file of these tests carries the marker line that check's line 11 looks for. */
    static String markerLine() {
        return "// corral-setup:" + "temporary. Setup deletes this file; delete it if you find it.";
    }

    /** Writes the dry-run test an interrupted {@code dry-run} leaves in {@code module} and returns its path. */
    static Path leftoverDryRunTest(Path repo, String module) {
        Path file = repo.resolve(module).resolve("src/test/java/corralsetup/dryrun/CorralSetupDryRunTest.java");
        write(file, markerLine() + "\n" + """
                package corralsetup.dryrun;

                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.junit.ArchTests;
                import io.github.milczekt1.corral.groups.LoggingRulesGroup;
                import io.github.milczekt1.corral.scope.CurrentModuleLocations;

                @AnalyzeClasses(locations = CurrentModuleLocations.class)
                class CorralSetupDryRunTest {

                    @ArchTest
                    static final ArchTests loggingRulesGroup = ArchTests.in(LoggingRulesGroup.class);
                }
                """);
        return file;
    }

    static List<Path> directoriesNamed(Path repo, String name) {
        return scanned(repo).filter(Files::isDirectory).filter(dir -> dir.getFileName().toString().equals(name)).toList();
    }

    private static Stream<Path> scanned(Path repo) {
        try (Stream<Path> paths = Files.walk(repo)) {
            return paths.filter(path -> {
                for (Path part : repo.relativize(path)) {
                    if (UNSCANNED.contains(part.toString())) {
                        return false;
                    }
                }
                return true;
            }).toList().stream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String readBytes(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void copyTree(Path source, Path target) throws IOException {
        try (Stream<Path> paths = Files.walk(source)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                Path destination = target.resolve(source.relativize(path).toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(destination);
                } else {
                    Files.createDirectories(destination.getParent());
                    Files.copy(path, destination, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void substituteVersion(Path root, String corralVersion) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                String name = path.getFileName().toString();
                boolean buildFile = name.equals("pom.xml") || name.endsWith(".gradle") || name.endsWith(".gradle.kts")
                        || name.equals("gradle.properties");
                if (buildFile && Files.isRegularFile(path)) {
                    Files.writeString(path, Files.readString(path, StandardCharsets.UTF_8)
                            .replace("@CORRAL_VERSION@", corralVersion), StandardCharsets.UTF_8);
                }
            }
        }
    }

    private static void copyMavenWrapper(Path target) throws IOException {
        Path repoRoot = Path.of("..");
        for (String name : List.of("mvnw", "mvnw.cmd")) {
            Files.copy(repoRoot.resolve(name), target.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        }
        if (!target.resolve("mvnw").toFile().setExecutable(true)) {
            throw new IOException("cannot make mvnw executable");
        }
        copyTree(repoRoot.resolve(".mvn").resolve("wrapper"), target.resolve(".mvn").resolve("wrapper"));
    }

    private static void copyGradleWrapper(Path target) throws IOException {
        copyTree(GRADLE_WRAPPER, target);
        if (!target.resolve("gradlew").toFile().setExecutable(true)) {
            throw new IOException("cannot make gradlew executable");
        }
    }

    private static String sha256(Path file) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String git(Path dir, String... args) throws IOException {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        try {
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(2, TimeUnit.MINUTES) || process.exitValue() != 0) {
                throw new IOException("git failed: " + command + "\n" + output);
            }
            return output;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }
}
