package io.github.milczekt1.corral.plugin.setup;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

final class FixtureRepo {

    private static final Path AFTER = Path.of("src", "test", "resources", "fixtures", "after");
    private static final Path CASES = Path.of("evals", "cases");
    private static final String VERSION = System.getProperty("corral.version");

    private FixtureRepo() {
    }

    static Path copy(String fixture) {
        if (VERSION == null) {
            throw new IllegalStateException("system property corral.version is not set; run the tests through Maven");
        }
        try {
            Path source = Files.isDirectory(AFTER.resolve(fixture))
                    ? AFTER.resolve(fixture)
                    : CASES.resolve(fixture).resolve("repo");
            Path target = Files.createTempDirectory("corral-fixture-").resolve("corral setup " + fixture);
            copyTree(source, target);
            substituteVersion(target);
            if (Files.exists(target.resolve("pom.xml"))) {
                copyMavenWrapper(target);
            }
            git(target, "init", "-q");
            git(target, "add", "-A");
            git(target, "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false", "commit", "-q", "-m", "init");
            return target;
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

    private static void substituteVersion(Path root) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                String name = path.getFileName().toString();
                boolean buildFile = name.equals("pom.xml") || name.endsWith(".gradle") || name.endsWith(".gradle.kts")
                        || name.equals("gradle.properties");
                if (buildFile && Files.isRegularFile(path)) {
                    Files.writeString(path, Files.readString(path, StandardCharsets.UTF_8)
                            .replace("@CORRAL_VERSION@", VERSION), StandardCharsets.UTF_8);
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

    private static void git(Path dir, String... args) throws IOException {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        try {
            process.getInputStream().readAllBytes();
            if (!process.waitFor(2, TimeUnit.MINUTES) || process.exitValue() != 0) {
                throw new IOException("git failed: " + command);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }
}
