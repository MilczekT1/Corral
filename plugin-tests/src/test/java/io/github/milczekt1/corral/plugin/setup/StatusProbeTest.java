package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class StatusProbeTest {

    private static final String STORE = "app/src/test/resources/archunit_store";

    private Object probe;

    @BeforeEach
    void probeOfOneStore() throws ReflectiveOperationException {
        Constructor<?> constructor = SetupProgram.type("StatusProbe").getDeclaredConstructor(Collection.class);
        constructor.setAccessible(true);
        probe = constructor.newInstance(List.of(STORE));
    }

    @AfterEach
    void close() throws ReflectiveOperationException {
        Method close = probe.getClass().getDeclaredMethod("close");
        close.setAccessible(true);
        close.invoke(probe);
    }

    private String covers(String... arguments) {
        try {
            Method covers = probe.getClass().getDeclaredMethod("covers", List.class);
            covers.setAccessible(true);
            return covers.invoke(probe, List.of(arguments)).toString();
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
