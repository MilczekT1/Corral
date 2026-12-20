package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class ChangedStoreTest {

    private static String refusal(String top, List<String> storePaths, Predicate<String> knownToGit) {
        return (String) SetupProgram.call("ChangedStore", "refusal",
                new Class<?>[] {String.class, List.class, Predicate.class}, top, storePaths, knownToGit);
    }

    @Test
    void namesEachStoreDirectoryOnceAndRestoresOnlyItsFilesFromTheTopLevel() {
        assertThat(refusal("/work/it's", List.of("core/archunit_store/stored.rules", "core/archunit_store/corral.a",
                "app/archunit_store/corral.b"), path -> true)).isEqualTo(
                "core/archunit_store, app/archunit_store: the freeze store changed since HEAD; if an upgrade was"
                        + " interrupted, run: git -C '/work/it'\\''s' restore --staged --worktree --"
                        + " 'core/archunit_store/stored.rules' 'core/archunit_store/corral.a'"
                        + " 'app/archunit_store/corral.b'");
    }

    @Test
    void aFileGitDoesNotKnowIsOnlyCleaned() {
        assertThat(refusal("/work", List.of("new_store/stored.rules"), path -> false))
                .endsWith("run: git -C '/work' clean -fq -- 'new_store/stored.rules'");
    }

    @Test
    void aTopLevelStoreIsNamedByItsIndex() {
        assertThat(refusal("/work", List.of("stored.rules", "corral.b"), path -> path.equals("stored.rules")))
                .isEqualTo("stored.rules: the freeze store changed since HEAD; if an upgrade was interrupted, run:"
                        + " git -C '/work' restore --staged --worktree -- 'stored.rules';"
                        + " git -C '/work' clean -fq -- 'corral.b'");
    }
}
