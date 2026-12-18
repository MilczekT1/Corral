package io.github.milczekt1.corral.plugin.hooks;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** A git repository in a temporary directory, for driving the commit check against real git. */
final class TempRepo {

    private final Path root;

    TempRepo(Path root) {
        this.root = root;
    }

    static TempRepo create(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        TempRepo repo = new TempRepo(dir);
        repo.git("init", "-q", "-b", "main");
        repo.git("config", "user.name", "t");
        repo.git("config", "user.email", "t@t");
        repo.git("config", "commit.gpgsign", "false");
        repo.git("config", "core.autocrlf", "false");
        repo.git("config", "core.hooksPath", repo.writeHooksDir().toString());
        return repo;
    }

    Path root() {
        return root;
    }

    private Path writeHooksDir() {
        try {
            return Files.createDirectories(root.resolve(".git").resolve("no-hooks"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    TempRepo write(String path, String text) {
        return writeBytes(path, text.getBytes(StandardCharsets.UTF_8));
    }

    TempRepo writeBytes(String path, byte[] bytes) {
        try {
            Path file = root.resolve(path);
            Files.createDirectories(file.getParent());
            Files.write(file, bytes);
            return this;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    TempRepo add(String... paths) {
        List<String> args = new ArrayList<>(List.of("add", "--"));
        args.addAll(List.of(paths));
        git(args.toArray(String[]::new));
        return this;
    }

    TempRepo commit(String message) {
        git("commit", "-q", "--allow-empty", "-m", message);
        return this;
    }

    String git(String... args) {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        try {
            Path output = Files.createTempFile("temp-repo-", ".out");
            try {
                Process process = new ProcessBuilder(command)
                        .directory(root.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(output.toFile())
                        .start();
                process.getOutputStream().close();
                if (!process.waitFor(60, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    throw new IllegalStateException("timed out: " + command);
                }
                String text = Files.readString(output, StandardCharsets.UTF_8);
                if (process.exitValue() != 0) {
                    throw new IllegalStateException(command + " failed:\n" + text);
                }
                return text;
            } finally {
                Files.deleteIfExists(output);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
