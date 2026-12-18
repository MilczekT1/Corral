package io.github.milczekt1.corral.plugin.hooks;

import static io.github.milczekt1.corral.plugin.hooks.HookProgram.call;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.construct;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.invoke;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.type;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommitViewTest {

    @TempDir
    Path dir;

    private TempRepo repo;

    @BeforeEach
    void createRepo() {
        repo = TempRepo.create(dir);
    }

    private static Optional<?> view(Path cwd, String command) {
        List<?> commits = (List<?>) call(type("CommitCommands"), "find", command, cwd);
        Object git = construct(type("Git"), cwd);
        return (Optional<?>) call(type("CommitView"), "of", git, commits.get(0));
    }

    private Object view(String command) {
        return view(repo.root(), command).orElseThrow();
    }

    private static List<String> changed(Object view) {
        return ((Collection<?>) invoke(view, "changedPaths")).stream().map(String.class::cast).toList();
    }

    @Test
    void stagedChangeIsSeen() {
        repo.write("a.txt", "1\n").add("a.txt").commit("c1");
        repo.write("a.txt", "1\n2\n").add("a.txt");

        Object view = view("git commit -m x");

        assertThat(changed(view)).containsExactly("a.txt");
        assertThat(invoke(view, "before", "a.txt")).isEqualTo("1\n");
        assertThat(invoke(view, "after", "a.txt")).isEqualTo("1\n2\n");
    }

    @Test
    void unstagedChangeIgnoredByPlain() {
        repo.write("b.txt", "1\n").add("b.txt").commit("c1");
        repo.write("b.txt", "2\n");

        assertThat(changed(view("git commit -m x"))).isEmpty();
    }

    @Test
    void allSeesTrackedWorktreeChange() {
        repo.write("b.txt", "1\n").add("b.txt").commit("c1");
        repo.write("b.txt", "2\n").write("untracked.txt", "u\n");

        Object view = view("git commit -am x");

        assertThat(changed(view)).containsExactly("b.txt");
        assertThat(invoke(view, "after", "b.txt")).isEqualTo("2\n");
    }

    @Test
    void pathsCommitOnlyThosePaths() {
        repo.write("a.txt", "a1\n").write("b.txt", "b1\n").add("a.txt", "b.txt").commit("c1");
        repo.write("a.txt", "a2\n").write("b.txt", "b2\n").add("b.txt");

        Object view = view("git commit -m x a.txt");

        assertThat(changed(view)).containsExactly("a.txt");
        assertThat(invoke(view, "after", "a.txt")).isEqualTo("a2\n");
        assertThat(invoke(view, "after", "b.txt")).isEqualTo("b1\n");
    }

    @Test
    void includeAddsPathsToStagedChanges() {
        repo.write("a.txt", "a1\n").write("b.txt", "b1\n").add("a.txt", "b.txt").commit("c1");
        repo.write("b.txt", "b2\n").add("b.txt").write("a.txt", "a2\n");

        Object view = view("git commit -i -m x a.txt");

        assertThat(changed(view)).containsExactlyInAnyOrder("a.txt", "b.txt");
        assertThat(invoke(view, "after", "a.txt")).isEqualTo("a2\n");
        assertThat(invoke(view, "after", "b.txt")).isEqualTo("b2\n");
    }

    @Test
    void allRecordsTheWorktreeEvenWhenItMatchesTheBase() {
        repo.write("s.txt", "v1\n").write("o.txt", "o1\n").add("s.txt", "o.txt").commit("c1");
        repo.write("s.txt", "v2\n").add("s.txt").write("s.txt", "v1\n").write("o.txt", "o2\n");

        Object view = view("git commit -am x");

        assertThat(invoke(view, "after", "s.txt")).isEqualTo("v1\n");
    }

    @Test
    void commandBeforeTheCommitAddsUntrackedFiles() {
        repo.write("a.txt", "a1\n").add("a.txt").commit("c1");
        repo.write("new.txt", "n\n").write(".gitignore", "ignored.txt\n").write("ignored.txt", "i\n");

        Object view = view("git add -A && git commit -m x");

        assertThat(changed(view)).containsExactlyInAnyOrder("new.txt", ".gitignore");
        assertThat(invoke(view, "isNew", "new.txt")).isEqualTo(true);
        assertThat(invoke(view, "after", "new.txt")).isEqualTo("n\n");
    }

    @Test
    void removedFromTheIndexStaysRemovedUnderAll() {
        repo.write("a.txt", "a1\n").add("a.txt").commit("c1");
        repo.git("rm", "-q", "--cached", "a.txt");

        Object view = view("git commit -am x");

        assertThat(changed(view)).contains("a.txt");
        assertThat(invoke(view, "after", "a.txt")).isNull();
    }

    @Test
    void amendComparesWithParent() {
        repo.write("a.txt", "1\n").add("a.txt").commit("c1");
        repo.write("a.txt", "2\n").add("a.txt").commit("c2");

        Object view = view("git commit --amend --no-edit");

        assertThat(changed(view)).containsExactly("a.txt");
        assertThat(invoke(view, "before", "a.txt")).isEqualTo("1\n");
        assertThat(invoke(view, "after", "a.txt")).isEqualTo("2\n");
    }

    @Test
    void firstCommitComparesWithEmpty() {
        repo.write("a.txt", "1\n").add("a.txt");

        Object view = view("git commit -m x");

        assertThat(changed(view)).containsExactly("a.txt");
        assertThat(invoke(view, "isNew", "a.txt")).isEqualTo(true);
    }

    @Test
    void mergeDropsTheOtherParentsChanges() {
        repo.write("s.txt", "v1\n").add("s.txt").commit("base");
        repo.git("checkout", "-q", "-b", "side");
        repo.write("s.txt", "v1\nv2\n").add("s.txt").commit("side adds v2");
        repo.git("checkout", "-q", "main");
        repo.write("x.txt", "x\n").add("x.txt").commit("main moves on");
        repo.git("merge", "-q", "--no-ff", "--no-commit", "side");

        Object view = view("git commit -m merge");

        assertThat(changed(view)).doesNotContain("s.txt");
        assertThat(invoke(view, "after", "s.txt")).isEqualTo(invoke(view, "before", "s.txt"));
    }

    @Test
    void pathWithSpacesAndUnicode() {
        repo.write("my store/ż.txt", "v\n").add("my store/ż.txt");

        Object view = view("git commit -m x");

        assertThat(changed(view)).containsExactly("my store/ż.txt");
        assertThat(invoke(view, "after", "my store/ż.txt")).isEqualTo("v\n");
    }

    @Test
    void relativePathFromSubdirectory() {
        repo.write("core/src/A.java", "class A {}\n").add("core/src/A.java").commit("c1");
        repo.write("core/src/A.java", "class A { }\n");

        Object view = view(repo.root().resolve("core"), "git commit -m x src/A.java").orElseThrow();

        assertThat(changed(view)).containsExactly("core/src/A.java");
    }

    @Test
    void notARepository(@TempDir Path plain) {
        assertThat(view(plain, "git commit -m x")).isEmpty();
    }
}
