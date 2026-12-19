package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class ChangedStoreTest {

    private static String refusal(String top, List<String> storePaths, Predicate<String> knownToGit) {
        try {
            Method method = SetupProgram.type("ChangedStore").getDeclaredMethod("refusal", String.class, List.class,
                    Predicate.class);
            method.setAccessible(true);
            return (String) method.invoke(null, top, storePaths, knownToGit);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void namesEachStoreDirectoryOnceAndRunsGitFromTheTopLevel() {
        assertThat(refusal("/work/it's", List.of("core/archunit_store/stored.rules", "core/archunit_store/corral.a",
                "app/archunit_store/corral.b"), path -> true)).isEqualTo(
                "core/archunit_store, app/archunit_store: the freeze store changed since HEAD; if an upgrade was"
                        + " interrupted, run: git -C '/work/it'\\''s' restore --staged --worktree --"
                        + " 'core/archunit_store' 'app/archunit_store'; git -C '/work/it'\\''s' clean -fdq --"
                        + " 'core/archunit_store' 'app/archunit_store'");
    }

    @Test
    void aStoreGitDoesNotKnowIsOnlyCleaned() {
        assertThat(refusal("/work", List.of("new_store/stored.rules"), path -> false))
                .endsWith("run: git -C '/work' clean -fdq -- 'new_store'");
    }

    @Test
    void aTopLevelStoreIsNamedByItsFiles() {
        assertThat(refusal("/work", List.of("stored.rules", "corral.b"), path -> path.equals("stored.rules")))
                .isEqualTo("stored.rules, corral.b: the freeze store changed since HEAD; if an upgrade was"
                        + " interrupted, run: git -C '/work' restore --staged --worktree -- 'stored.rules';"
                        + " git -C '/work' clean -fdq -- 'stored.rules' 'corral.b'");
    }
}
