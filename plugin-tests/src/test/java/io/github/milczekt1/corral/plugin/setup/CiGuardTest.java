package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.Test;

class CiGuardTest {

    private static boolean failsOnOutput(String... commands) {
        try {
            Method method = SetupProgram.type("Ci")
                    .getDeclaredMethod("failsOnOutput", List.class, int.class, int.class);
            method.setAccessible(true);
            return (boolean) method.invoke(null, List.of(commands), 0, commands[0].indexOf("git status --porcelain"));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aTestThatTheOutputIsEmptyFails() {
        assertThat(failsOnOutput("test -z \"$(git status --porcelain)\"")).isTrue();
        assertThat(failsOnOutput("[ -z \"$(git status --porcelain -- store)\" ]")).isTrue();
    }

    @Test
    void aTestThatTheOutputIsNotEmptyFailsOnlyWithANonZeroExit() {
        assertThat(failsOnOutput("[ -n \"$(git status --porcelain)\" ] && exit 1")).isTrue();
        assertThat(failsOnOutput("if [ -n \"$(git status --porcelain)\" ]; then", "echo changed", "fi")).isFalse();
    }

    @Test
    void theVariableHoldingTheOutputIsFollowed() {
        assertThat(failsOnOutput("changed=$(git status --porcelain -- store)", "if [ -n \"$changed\" ]; then",
                "echo \"$changed\"", "exit 1", "fi")).isTrue();
        assertThat(failsOnOutput("changed=$(git status --porcelain)", "test -z \"${changed}\"")).isTrue();
        assertThat(failsOnOutput("changed=$(git status --porcelain)", "echo \"$changed\"")).isFalse();
        assertThat(failsOnOutput("changed=$(git status --porcelain)", "[ -n \"$other\" ] && exit 1")).isFalse();
    }

    @Test
    void aStatusThatOnlyPrintsDoesNotFail() {
        assertThat(failsOnOutput("git status --porcelain")).isFalse();
    }
}
