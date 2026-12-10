package io.github.milczekt1.corral.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.experimental.UtilityClass;

/** Runs the setup program as a real subprocess, the way the skill launches it. */
@UtilityClass
public class SetupScript {

    private static final String RELATIVE = "plugins/corral/skills/setup/scripts/CorralSetup.java";

    /** Resolved from the module directory, where Surefire runs; the reactor root is the fallback. */
    private static final List<Path> CANDIDATE_LOCATIONS = List.of(
            Path.of("..", RELATIVE),
            Path.of(RELATIVE));

    public static Path source() {
        return CANDIDATE_LOCATIONS.stream()
                .filter(Files::isRegularFile)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "CorralSetup.java not found under " + CANDIDATE_LOCATIONS));
    }

    /** Runs the program with {@code args}, asserts exit 0 and returns stdout. */
    public static String run(String... args) {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add(source().toString());
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, process.waitFor(), "exit code of " + command + "\n" + output);
            return output;
        } catch (IOException e) {
            throw new IllegalStateException("cannot run " + command, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted running " + command, e);
        }
    }
}
