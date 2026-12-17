package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StatusProbeTest {

    private static final String STORE = "app/src/test/resources/archunit_store";

    private Object probe;

    @BeforeEach
    void probeOfOneStore(@TempDir Path root) throws ReflectiveOperationException, IOException {
        Files.createDirectories(root.resolve(STORE));
        Files.writeString(root.resolve(STORE).resolve("stored.rules"), "team rule=team-file\n");
        Files.writeString(root.resolve(STORE).resolve("team-file"), "a violation\n");
        Constructor<?> constructor = SetupProgram.type("StatusProbe").getDeclaredConstructor(Path.class,
                Collection.class);
        constructor.setAccessible(true);
        probe = constructor.newInstance(root, List.of(STORE));
    }

    @AfterEach
    void close() throws ReflectiveOperationException {
        Method close = probe.getClass().getDeclaredMethod("close");
        close.setAccessible(true);
        close.invoke(probe);
    }

    private String covers(String... arguments) {
        return coversFrom(null, arguments);
    }

    private String coversFrom(String directory, String... arguments) {
        try {
            Method covers = probe.getClass().getDeclaredMethod("covers", List.class, String.class);
            covers.setAccessible(true);
            return covers.invoke(probe, List.of(arguments), directory).toString();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void theDocumentedGlobListsTheChangedIndexAndTheNewViolationFile() {
        assertThat(covers("--porcelain", "--", ":(glob)**/archunit_store/**")).isEqualTo("LISTS_EVERY_FILE");
        assertThat(covers("--porcelain")).isEqualTo("LISTS_EVERY_FILE");
        assertThat(covers("--porcelain", "--", STORE)).isEqualTo("LISTS_EVERY_FILE");
    }

    @Test
    void aPathspecOrOptionThatLeavesAFileOutMisses() {
        assertThat(covers("--porcelain", "--", "*/archunit_store")).isEqualTo("MISSES_A_FILE");
        assertThat(covers("--porcelain", "--", ":(glob)**/archunit_store/stored.rules")).isEqualTo("MISSES_A_FILE");
        assertThat(covers("--porcelain", "-uno")).isEqualTo("MISSES_A_FILE");
        assertThat(covers("--porcelain", "--", ":(glob)app[/]src/**")).isEqualTo("MISSES_A_FILE");
        assertThat(covers("--porcelain", "--", ":(glob)**/archunit_store/**", ":!**/corral.*"))
                .isEqualTo("MISSES_A_FILE");
        assertThat(covers("--porcelain", "--", ":(glob)**/archunit_store/**", ":!**/team-file"))
                .isEqualTo("MISSES_A_FILE");
    }

    @Test
    void pathspecsAreReadFromTheStepsWorkingDirectory() {
        assertThat(coversFrom("app", "--porcelain", "--", "app/src/test/resources/archunit_store"))
                .isEqualTo("MISSES_A_FILE");
        assertThat(coversFrom("app", "--porcelain", "--", "src/test/resources/archunit_store"))
                .isEqualTo("LISTS_EVERY_FILE");
        assertThat(coversFrom("../outside", "--porcelain")).isEqualTo("UNKNOWN");
    }

    @Test
    void aStoreOutsideItsModuleIsCoveredByATopLiteralPathspec() {
        assertThat(coversFrom("core", "--porcelain", "--", ":(top,literal)" + STORE)).isEqualTo("LISTS_EVERY_FILE");
    }

    @Test
    void gitDecidesBracketClassesAndRanges() {
        assertThat(covers("--porcelain", "--", ":(glob)[ab]pp/**")).isEqualTo("LISTS_EVERY_FILE");
        assertThat(covers("--porcelain", "--", ":(glob)[z-a]pp/**")).isEqualTo("MISSES_A_FILE");
    }

    @Test
    void aShellVariableOrAnOptionGitRejectsIsUnknown() {
        assertThat(covers("--porcelain", "--", "$STORE")).isEqualTo("UNKNOWN");
        assertThat(covers("--porcelain", "--no-such-option")).isEqualTo("UNKNOWN");
    }
}
