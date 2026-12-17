package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GradleRuntimesTest {

    private static final Path ROOT = Path.of("/repo");
    private static final List<String> PROJECTS = List.of(
            "corral-setup|project|:app|/repo/app|main,test",
            "corral-setup|project|:shared|/repo/shared|main,test,testFixtures",
            "corral-setup|resources|:app|main|/repo/app/build/resources/main|/repo/app/src/main/resources",
            "corral-setup|resources|:app|test|/repo/app/build/resources/test|/repo/app/src/test/resources",
            "corral-setup|resources|:shared|main|/repo/shared/build/resources/main|/repo/shared/src/main/resources",
            "corral-setup|resources|:shared|testFixtures|/repo/shared/build/resources/testFixtures"
                    + "|/repo/shared/src/testFixtures/resources",
            "corral-setup|cwd|:app|/repo/app");

    private static Object call(Object target, String method) {
        try {
            Method accessor = target.getClass().getDeclaredMethod(method);
            accessor.setAccessible(true);
            return accessor.invoke(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Each root of {@code project}'s runtime as {@code owner own|inherited location,... [read from processed]}. */
    private static List<String> roots(List<String> lines, String project) {
        try {
            Method parse = SetupProgram.type("GradleRuntimes").getDeclaredMethod("parse", Path.class, List.class);
            parse.setAccessible(true);
            Object runtime = ((Map<?, ?>) parse.invoke(null, ROOT, lines)).get(project);
            return ((List<?>) call(runtime, "roots")).stream()
                    .map(root -> call(root, "owner") + " " + ((boolean) call(root, "own") ? "own" : "inherited") + " "
                            + ((List<?>) call(root, "locations")).stream().map(Object::toString)
                                    .reduce((left, right) -> left + "," + right).orElse("")
                            + (call(root, "processed") == null ? "" : " read from " + call(root, "processed")))
                    .toList();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> with(String... lines) {
        List<String> all = new java.util.ArrayList<>(PROJECTS);
        all.addAll(List.of(lines));
        return all;
    }

    @Test
    void ownResourcesComeFirstAndASiblingsTestFixturesAreReadFromTheirSources() {
        List<String> roots = roots(with(
                "corral-setup|cp|:app|/repo/app/build/resources/test",
                "corral-setup|cp|:app|/repo/app/build/resources/main",
                "corral-setup|cp|:app|/repo/shared/build/libs/shared-test-fixtures.jar",
                "corral-setup|cp|:app|/repo/shared/build/libs/shared.jar",
                "corral-setup|cp|:app|/cache/lib-1.0.jar",
                "corral-setup|project-artifact|:app|:shared|testFixtures|/repo/shared/build/libs/shared-test-fixtures.jar",
                "corral-setup|project-artifact|:app|:shared|main|/repo/shared/build/libs/shared.jar",
                "corral-setup|artifact|:app|com.acme:lib:1.0|/cache/lib-1.0.jar"), ":app");

        assertThat(roots).containsExactly(
                ":app own /repo/app/src/test/resources read from /repo/app/build/resources/test",
                ":app own /repo/app/src/main/resources read from /repo/app/build/resources/main",
                ":shared inherited /repo/shared/src/testFixtures/resources",
                ":shared inherited /repo/shared/src/main/resources",
                "com.acme:lib:1.0 inherited /cache/lib-1.0.jar");
    }

    @Test
    void aSiblingsJarIsReadFromItsSourcesWhereverItIsBuilt() {
        List<String> roots = roots(with(
                "corral-setup|cp|:app|/repo/build/shared/libs/shared-test-fixtures.jar",
                "corral-setup|project-artifact|:app|:shared|testFixtures|/repo/build/shared/libs/shared-test-fixtures.jar"),
                ":app");

        assertThat(roots).containsExactly(":shared inherited /repo/shared/src/testFixtures/resources");
    }

    @Test
    void aProjectOfAnotherBuildIsReadFromItsJar() {
        List<String> roots = roots(with(
                "corral-setup|cp|:app|/repo/vendor/lib/build/libs/lib.jar",
                "corral-setup|artifact|:app|project :lib|/repo/vendor/lib/build/libs/lib.jar"), ":app");

        assertThat(roots).containsExactly("project :lib inherited /repo/vendor/lib/build/libs/lib.jar");
    }
}
