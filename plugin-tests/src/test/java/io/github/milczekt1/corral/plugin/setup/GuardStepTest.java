package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.Test;

class GuardStepTest {

    private static final String STATUS = "git status --porcelain";

    private static Object call(String name, Class<?>[] types, Object... args) {
        try {
            Method method = SetupProgram.type("GuardStep").getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(null, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean failsOnOutput(String... step) {
        return (boolean) call("failsOnOutput", new Class<?>[] {List.class, int.class, int.class}, List.of(step), 0,
                step[0].indexOf(STATUS));
    }

    @SuppressWarnings("unchecked")
    private static List<String> arguments(String line) {
        return (List<String>) call("arguments", new Class<?>[] {String.class, int.class}, line, line.indexOf(STATUS));
    }

    @Test
    void theDocumentedStepFails() {
        assertThat(failsOnOutput("changed=$(git status --porcelain -- ':(glob)**/archunit_store/**')",
                "if [ -n \"$changed\" ]; then", "echo \"$changed\"", "exit 1", "fi")).isTrue();
        assertThat(failsOnOutput("changed=$(git status --porcelain)", "if [[ -n ${changed} ]]", "then", "exit 2",
                "fi")).isTrue();
    }

    @Test
    void aStandaloneEmptinessTestFails() {
        assertThat(failsOnOutput("test -z \"$(git status --porcelain)\"")).isTrue();
        assertThat(failsOnOutput("[ -z \"$(git status --porcelain -- store)\" ]")).isTrue();
        assertThat(failsOnOutput("changed=$(git status --porcelain)", "test -z \"$changed\"")).isTrue();
    }

    @Test
    void anIfOnTheOutputFailsOnlyWhenItsBranchExits() {
        assertThat(failsOnOutput("if [ -n \"$(git status --porcelain)\" ]; then", "exit 1", "fi")).isTrue();
        assertThat(failsOnOutput("if [ -n \"$(git status --porcelain)\" ]; then", "echo changed", "fi", "exit 1"))
                .isFalse();
        assertThat(failsOnOutput("if [ -z \"$(git status --porcelain)\" ]; then", "echo clean", "fi")).isFalse();
    }

    @Test
    void otherFormsAreNotRecognised() {
        assertThat(failsOnOutput("git status --porcelain")).isFalse();
        assertThat(failsOnOutput("git status --porcelain | grep . && exit 1")).isFalse();
        assertThat(failsOnOutput("changed=$(git status --porcelain)", "echo \"$changed\"")).isFalse();
        assertThat(failsOnOutput("changed=$(git status --porcelain)", "[ -n \"$other\" ] && exit 1")).isFalse();
    }

    @Test
    void aStepMaySitAtTheIndentationOfStepsAndSetItsWorkingDirectory() throws ReflectiveOperationException {
        Method runSteps = SetupProgram.type("Ci").getDeclaredMethod("runSteps", List.class, String.class);
        runSteps.setAccessible(true);
        List<?> steps = (List<?>) runSteps.invoke(null, List.of("  build:", "    defaults:", "      run:",
                "        working-directory: app", "    steps:", "    - run: ./mvnw verify", "    - name: Guard",
                "      working-directory: core", "      run: git status --porcelain", "    timeout-minutes: 5"), null);

        assertThat(steps).hasSize(2);
        assertThat(steps.get(0).toString()).contains("./mvnw verify").contains("directory=app");
        assertThat(steps.get(1).toString()).contains("git status --porcelain").contains("directory=core");
    }

    @Test
    void argumentsAreReadUpToTheEndOfTheCommand() {
        assertThat(arguments("changed=$(git status --porcelain -- ':(glob)**/archunit_store/**' \"core/x\")"))
                .containsExactly("--porcelain", "--", ":(glob)**/archunit_store/**", "core/x");
        assertThat(arguments("git status --porcelain -uno 2>/dev/null")).containsExactly("--porcelain", "-uno");
    }
}
