package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DebtComparisonTest {

    private static final String RULE = "corral.x";

    @TempDir
    Path root;

    private Path store(String name, String... keysAndContents) throws IOException {
        Path dir = Files.createDirectories(root.resolve(name));
        StringBuilder rules = new StringBuilder();
        for (int i = 0; i < keysAndContents.length; i += 2) {
            String key = keysAndContents[i];
            rules.append(key).append('=').append(key).append('\n');
            if (keysAndContents[i + 1] != null) {
                Files.writeString(dir.resolve(key), keysAndContents[i + 1], StandardCharsets.UTF_8);
            }
        }
        Files.writeString(dir.resolve("stored.rules"), rules.toString(), StandardCharsets.UTF_8);
        return dir;
    }

    private static List<String> compare(Path head, Path now, Map<String, String> renames) {
        Class<?> snapshot = SetupProgram.type("StoreSnapshot");
        Object headSnapshot = SetupProgram.call("StoreSnapshot", "of", new Class<?>[] {Path.class}, head);
        Object nowSnapshot = SetupProgram.call("StoreSnapshot", "of", new Class<?>[] {Path.class}, now);
        List<?> result = (List<?>) SetupProgram.call("DebtComparison", "of",
                new Class<?>[] {snapshot, snapshot, Map.class}, headSnapshot, nowSnapshot, renames);
        List<String> rendered = new ArrayList<>();
        for (Object change : result) {
            rendered.add(SetupProgram.component(change, "key") + " " + SetupProgram.component(change, "kind") + " "
                    + SetupProgram.component(change, "before") + " -> " + SetupProgram.component(change, "after")
                    + " moved " + SetupProgram.component(change, "moved"));
        }
        return rendered;
    }

    private static List<String> compare(Path head, Path now) {
        return compare(head, now, Map.of());
    }

    @Test
    void fewerLinesArePaid() throws IOException {
        Path head = store("head", RULE, "a\nb\nc\n");
        Path now = store("now", RULE, "b\n");

        assertThat(compare(head, now)).containsExactly("corral.x PAID 3 -> 1 moved 0");
    }

    @Test
    void anAddedLineIsGained() throws IOException {
        Path head = store("head", RULE, "a\nb\n");
        Path now = store("now", RULE, "a\nc\n");

        assertThat(compare(head, now)).containsExactly("corral.x GAINED 2 -> 2 moved 0");
    }

    @Test
    void aDuplicatedLineIsGained() throws IOException {
        Path head = store("head", RULE, "a\nb\n");
        Path now = store("now", RULE, "a\na\n");

        assertThat(compare(head, now)).containsExactly("corral.x GAINED 2 -> 2 moved 0");
    }

    @Test
    void aNewLineIsGainedEvenWhenTheTotalDrops() throws IOException {
        Path head = store("head", RULE, "a\nb\nc\n");
        Path now = store("now", RULE, "d\n");

        assertThat(compare(head, now)).containsExactly("corral.x GAINED 3 -> 1 moved 0");
    }

    @Test
    void anAddedKeyIsRefused() throws IOException {
        Path head = store("head", RULE, "a\n");
        Path now = store("now", RULE, "a\n", "corral.y", "p\nq\n");

        assertThat(compare(head, now)).containsExactly("corral.x UNCHANGED 1 -> 1 moved 0",
                "corral.y KEY_ADDED 0 -> 2 moved 0");
    }

    @Test
    void aRemovedKeyIsRefused() throws IOException {
        Path head = store("head", RULE, "a\n", "corral.y", "p\nq\n");
        Path now = store("now", RULE, "a\n");

        assertThat(compare(head, now)).containsExactly("corral.x UNCHANGED 1 -> 1 moved 0",
                "corral.y KEY_REMOVED 2 -> 0 moved 0");
    }

    @Test
    void aChangedLineNumberOrIndexIsTheSameLine() throws IOException {
        Path head = store("head", RULE, "Method <a.B.c()> calls x in (B.java:12)\nlambda$3 in (B.java:5)\n");
        Path now = store("now", RULE, "Method <a.B.c()> calls x in (B.java:40)\nlambda$7 in (B.java:9)\n");

        assertThat(compare(head, now)).containsExactly("corral.x UNCHANGED 2 -> 2 moved 0");
    }

    @Test
    void anEscapedMultiLineViolationIsPaidAsOne() throws IOException {
        Path head = store("head", RULE, "cycle part one\\\n  part two\nplain\n");
        Path now = store("now", RULE, "plain\n");

        assertThat(compare(head, now)).containsExactly("corral.x PAID 2 -> 1 moved 0");
    }

    @Test
    void aDeletedFileAndAnEmptyFileMeanZero() throws IOException {
        Path head = store("head", RULE, "a\nb\n", "corral.y", "c\n");
        Path deleted = store("deleted", RULE, null, "corral.y", "");

        assertThat(compare(head, deleted)).containsExactly("corral.x PAID 2 -> 0 moved 0",
                "corral.y PAID 1 -> 0 moved 0");
    }

    @Test
    void aStockIndexRewrittenSortedIsUnchanged() throws IOException {
        Path head = store("head", "corral.b", "b\n", "corral.a", "a\n");
        Files.writeString(head.resolve("stored.rules"), "#Mon Dec 01 10:00:00 UTC 2026\ncorral.b=corral.b\ncorral.a=corral.a\n");
        Path now = store("now", "corral.a", "a\n", "corral.b", "b\n");

        assertThat(compare(head, now)).containsExactly("corral.a UNCHANGED 1 -> 1 moved 0",
                "corral.b UNCHANGED 1 -> 1 moved 0");
    }

    @Test
    void aRenamedLineIsMoved() throws IOException {
        Path head = store("head", RULE, "Method <com.acme.Foo.bar()> calls x in (Foo.java:1)\n");
        Path now = store("now", RULE, "Method <com.acme.FooTest.bar()> calls x in (FooTest.java:1)\n");

        assertThat(compare(head, now, Map.of("com.acme.Foo", "com.acme.FooTest")))
                .containsExactly("corral.x UNCHANGED 1 -> 1 moved 1");
    }

    @Test
    void aRenameAndAPaymentInOneKey() throws IOException {
        Path head = store("head", RULE, "Method <com.acme.Foo.a()> calls x in (Foo.java:1)\n"
                + "Method <com.acme.Foo.b()> calls x in (Foo.java:2)\n");
        Path now = store("now", RULE, "Method <com.acme.FooTest.a()> calls x in (FooTest.java:1)\n");

        assertThat(compare(head, now, Map.of("com.acme.Foo", "com.acme.FooTest")))
                .containsExactly("corral.x PAID 2 -> 1 moved 1");
    }

    @Test
    void aNewLineInTheRenamedClassIsGained() throws IOException {
        Path head = store("head", RULE, "Method <com.acme.Foo.bar()> calls x in (Foo.java:1)\n");
        Path now = store("now", RULE, "Method <com.acme.FooTest.bar()> calls x in (FooTest.java:1)\n"
                + "Method <com.acme.FooTest.baz()> calls x in (FooTest.java:2)\n");

        assertThat(compare(head, now, Map.of("com.acme.Foo", "com.acme.FooTest")))
                .containsExactly("corral.x GAINED 1 -> 2 moved 1");
    }
}
