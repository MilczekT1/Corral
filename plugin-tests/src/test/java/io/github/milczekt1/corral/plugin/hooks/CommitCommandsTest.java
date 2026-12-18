package io.github.milczekt1.corral.plugin.hooks;

import static io.github.milczekt1.corral.plugin.hooks.HookProgram.call;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.invoke;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.type;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CommitCommandsTest {

    private static final Path CWD = Path.of("/repo");

    /** Each commit as {@code <mode> <dir> <paths> amend=<amend>}. */
    private static List<String> commits(String command) {
        List<?> found = (List<?>) call(type("CommitCommands"), "find", command, CWD);
        return found.stream()
                .map(commit -> invoke(commit, "mode") + " " + invoke(commit, "dir") + " " + invoke(commit, "paths")
                        + " amend=" + invoke(commit, "amend"))
                .toList();
    }

    @Test
    void plainCommit() {
        assertThat(commits("git commit -m 'x'")).containsExactly("INDEX /repo [] amend=false");
    }

    @Test
    void allBundled() {
        assertThat(commits("git commit -am x")).containsExactly("ALL /repo [] amend=false");
    }

    @Test
    void allLong() {
        assertThat(commits("git commit --all -m x")).containsExactly("ALL /repo [] amend=false");
    }

    @Test
    void amend() {
        assertThat(commits("git commit --amend --no-edit")).containsExactly("INDEX /repo [] amend=true");
    }

    @Test
    void pathsAreOnly() {
        assertThat(commits("git commit -m x src/A.java")).containsExactly("ONLY /repo [src/A.java] amend=false");
    }

    @Test
    void includePaths() {
        assertThat(commits("git commit -i -m x -- a b")).containsExactly("INCLUDE /repo [a, b] amend=false");
    }

    @Test
    void longOptionWithAttachedValueTakesNoWord() {
        assertThat(commits("git commit --message=x src/A.java")).containsExactly("ONLY /repo [src/A.java] amend=false");
    }

    @Test
    void dashCDirectory() {
        assertThat(commits("git -C core commit -m x")).containsExactly("INDEX /repo/core [] amend=false");
    }

    @Test
    void dashCQuotedAbsoluteDirectory() {
        assertThat(commits("git -C '/other place' commit -m x")).containsExactly("INDEX /other place [] amend=false");
    }

    @Test
    void commitDashCIsAMessageSource() {
        assertThat(commits("git commit -C HEAD")).containsExactly("INDEX /repo [] amend=false");
    }

    @Test
    void chained() {
        assertThat(commits("./mvnw -q test && git add -A && git commit -m x")).hasSize(1);
    }

    @Test
    void two() {
        assertThat(commits("git commit -m a; git commit --amend"))
                .containsExactly("INDEX /repo [] amend=false", "INDEX /repo [] amend=true");
    }

    @Test
    void pipedAndOnSeparateLines() {
        assertThat(commits("git status\ngit commit -m x | cat")).hasSize(1);
    }

    @Test
    void messageMentionsCommit() {
        assertThat(commits("git commit -m 'git commit corral.exclude'")).containsExactly("INDEX /repo [] amend=false");
    }

    @Test
    void doubleQuotedMessageWithEscapedQuotes() {
        assertThat(commits("git commit -m \"say \\\"hi\\\" && git commit\"")).containsExactly("INDEX /repo [] amend=false");
    }

    @ParameterizedTest
    @ValueSource(strings = {"git log --grep commit", "echo git commit", "git commit-tree x", "git status"})
    void notACommit(String command) {
        assertThat(commits(command)).isEmpty();
    }

    @Test
    void envPrefix() {
        assertThat(commits("GIT_AUTHOR_NAME=x git commit -m y")).containsExactly("INDEX /repo [] amend=false");
    }

    @Test
    void unknownOptionStillChecked() {
        assertThat(commits("git commit --frobnicate -m x")).containsExactly("INDEX /repo [] amend=false");
    }
}
