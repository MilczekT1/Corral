package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ViolationsTest {

    @TempDir
    Path root;

    @SuppressWarnings("unchecked")
    private static List<String> split(String fileText) {
        return (List<String>) SetupProgram.call("Violations", "split", new Class<?>[] {String.class}, fileText);
    }

    @Test
    void oneViolationPerLine() {
        assertThat(split("a\nb\n")).containsExactly("a", "b");
    }

    @Test
    void anEscapedBreakJoinsOneViolation() {
        assertThat(split("cycle part one\\\n  part two\nnext\n"))
                .containsExactly("cycle part one\\\n  part two", "next");
    }

    @Test
    void aCrlfFileWithAnEscapedBreakStillJoins() {
        assertThat(split("cycle\\\r\npart\r\nnext\r\n")).containsExactly("cycle\\\npart", "next");
    }

    @Test
    void blankEntriesAreDropped() {
        assertThat(split("\n\na\n\n")).containsExactly("a");
    }

    @Test
    @SuppressWarnings("unchecked")
    void storeSnapshotCountsAMultiLineViolationOnce() throws IOException {
        Files.writeString(root.resolve("stored.rules"), "corral.x=corral.x\n", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("corral.x"), "cycle part one\\\n  part two\n", StandardCharsets.UTF_8);

        Object snapshot = SetupProgram.call("StoreSnapshot", "of", new Class<?>[] {Path.class}, root);
        Map<String, List<String>> violations = (Map<String, List<String>>) SetupProgram.component(snapshot, "violations");

        assertThat(violations.get("corral.x")).hasSize(1);
    }
}
