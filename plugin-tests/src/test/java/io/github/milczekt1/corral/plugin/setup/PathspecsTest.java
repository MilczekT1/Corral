package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.Test;

class PathspecsTest {

    private static final String STORE = "app/src/test/resources/archunit_store/stored.rules";

    @SuppressWarnings("unchecked")
    private static List<String> pathspecs(String... lines) {
        try {
            Method of = SetupProgram.type("Pathspecs").getDeclaredMethod("of", List.class, int.class, int.class);
            of.setAccessible(true);
            String status = "git status --porcelain";
            return (List<String>) of.invoke(null, List.of(lines), 0, lines[0].indexOf(status) + status.length());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean covers(List<String> pathspecs, String path) {
        try {
            Method covers = SetupProgram.type("Pathspecs").getDeclaredMethod("covers", List.class, String.class);
            covers.setAccessible(true);
            return (boolean) covers.invoke(null, pathspecs, path);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void quotedPathspecsAreReadUpToTheClosingParenthesis() {
        assertThat(pathspecs("changed=$(git status --porcelain -- ':(glob)**/archunit_store/**' \"core/x\")"))
                .containsExactly(":(glob)**/archunit_store/**", "core/x");
    }

    @Test
    void aContinuedLineAddsItsPathspecs() {
        assertThat(pathspecs("git status --porcelain -- core/store \\", "  app/store | grep ."))
                .containsExactly("core/store", "app/store");
    }

    @Test
    void aGlobMustMatchTheWholePath() {
        assertThat(covers(List.of(":(glob)**/archunit_store/**"), STORE)).isTrue();
        assertThat(covers(List.of(":(glob)**/archunit_store/**"), "archunit_store/stored.rules")).isTrue();
        assertThat(covers(List.of(":(glob)*/archunit_store/**"), STORE)).isFalse();
        assertThat(covers(List.of(":(glob)**/archunit_store"), STORE)).isFalse();
    }

    @Test
    void aWildcardMustMatchTheWholePathAndCrossesDirectories() {
        assertThat(covers(List.of("app/src/test/resources/archunit_*"), STORE)).isTrue();
        assertThat(covers(List.of("*/archunit_store"), STORE)).isFalse();
    }

    @Test
    void aLiteralPathCoversWhatLiesBelowIt() {
        assertThat(covers(List.of("app/src/test/resources/archunit_store"), STORE)).isTrue();
        assertThat(covers(List.of("app/src/test/resources/archunit"), STORE)).isFalse();
    }

    @Test
    void aBracketClassMatchesOneOfItsMembers() {
        assertThat(covers(List.of("[ab]pp/src/test/resources/archunit_store"), STORE)).isFalse();
        assertThat(covers(List.of("[ab]pp/src/test/resources/archunit_store/*"), STORE)).isTrue();
        assertThat(covers(List.of(":(glob)[a-c]pp/**"), STORE)).isTrue();
        assertThat(covers(List.of(":(glob)[!a]pp/**"), STORE)).isFalse();
        assertThat(covers(List.of(":(glob)\\[ab]pp/**"), STORE)).isFalse();
    }

    @Test
    void noPathspecCoversEverythingAnExclusionLeaves() {
        assertThat(covers(List.of(), STORE)).isTrue();
        assertThat(covers(List.of(":!docs"), STORE)).isTrue();
        assertThat(covers(List.of(":!app"), STORE)).isFalse();
        assertThat(covers(List.of("core"), STORE)).isFalse();
    }
}
