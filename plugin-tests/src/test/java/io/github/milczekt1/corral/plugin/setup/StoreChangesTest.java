package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoreChangesTest {

    @TempDir
    Path root;

    private Path store(String name, String... keysAndContents) throws IOException {
        Path dir = Files.createDirectories(root.resolve(name));
        StringBuilder rules = new StringBuilder();
        for (int i = 0; i < keysAndContents.length; i += 2) {
            String key = keysAndContents[i];
            rules.append(key.replace(" ", "\\ ")).append('=').append(key).append('\n');
            String content = keysAndContents[i + 1];
            if (content != null) {
                Files.writeString(dir.resolve(key), content, StandardCharsets.UTF_8);
            }
        }
        Files.writeString(dir.resolve("stored.rules"), rules.toString(), StandardCharsets.UTF_8);
        return dir;
    }

    private static Object snapshot(Path dir) {
        try {
            Method of = SetupProgram.type("StoreSnapshot").getDeclaredMethod("of", Path.class);
            of.setAccessible(true);
            return of.invoke(null, dir);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object component(Object record, String name) {
        try {
            Method accessor = record.getClass().getDeclaredMethod(name);
            accessor.setAccessible(true);
            return accessor.invoke(record);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> changes(Path before, Path after, Set<String> retired, Set<String> wiredLive,
            Set<String> excluded) {
        try {
            Class<?> snapshot = SetupProgram.type("StoreSnapshot");
            Method of = SetupProgram.type("StoreChanges").getDeclaredMethod("of", snapshot, snapshot, Set.class,
                    Set.class, Set.class);
            of.setAccessible(true);
            List<?> result = (List<?>) of.invoke(null, snapshot(before), snapshot(after), retired, wiredLive,
                    excluded);
            List<String> rendered = new ArrayList<>();
            for (Object change : result) {
                rendered.add(component(change, "id") + " " + component(change, "kind") + " "
                        + component(change, "before") + " -> " + component(change, "after"));
            }
            return rendered;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> changes(Path before, Path after) {
        return changes(before, after, Set.of(), Set.of("corral.x"), Set.of());
    }

    @Test
    void lineNumbersAndLambdaIndicesAreNoChange() throws IOException {
        Path before = store("before", "corral.x",
                "Method <a.B.c()> calls x in (B.java:12)\nlambda$3 in (B.java:5)\n");
        Path after = store("after", "corral.x",
                "Method <a.B.c()> calls x in (B.java:40)\nlambda$7 in (B.java:9)\n");

        assertThat(changes(before, after)).containsExactly("corral.x UNCHANGED 2 -> 2");
    }

    @Test
    void aRewordedRuleIsRefrozenWithBothCounts() throws IOException {
        Path before = store("before", "corral.x", "a\nb\n");
        Path after = store("after", "corral.x", "c\nd\ne\n");

        assertThat(changes(before, after)).containsExactly("corral.x REFROZEN 2 -> 3");
    }

    @Test
    void duplicateLinesCountOnceEach() throws IOException {
        Path before = store("before", "corral.x", "x\nx\n");
        Path after = store("after", "corral.x", "x\n");

        assertThat(changes(before, after)).containsExactly("corral.x REFROZEN 2 -> 1");
    }

    @Test
    void aMissingFileAndAnEmptyFileBothMeanNoViolations() throws IOException {
        Path before = store("before", "corral.x", null);
        Path after = store("after", "corral.x", "");

        assertThat(changes(before, after)).containsExactly("corral.x UNCHANGED 0 -> 0");
    }

    @Test
    void aUuidNamedFileIsReadThroughStoredRules() throws IOException {
        String uuid = "56d55a4e-91ac-4e12-8682-030d6f3f746f";
        Path before = Files.createDirectories(root.resolve("before"));
        Files.writeString(before.resolve("stored.rules"), "corral.x=" + uuid + "\n");
        Files.writeString(before.resolve(uuid), "a\nb\n");
        Path after = store("after", "corral.x", "a\n");

        assertThat(changes(before, after)).containsExactly("corral.x REFROZEN 2 -> 1");
    }

    @Test
    void aNewKeyIsSeeded() throws IOException {
        Path before = store("before");
        Path after = store("after", "corral.x", "a\nb\nc\n");

        assertThat(changes(before, after)).containsExactly("corral.x SEEDED 0 -> 3");
    }

    @Test
    void aRetiredKeyIsRemoved() throws IOException {
        Path before = store("before", "corral.x", "a\nb\nc\nd\n");
        Path after = store("after", "corral.x", "a\nb\nc\nd\n");

        assertThat(changes(before, after, Set.of("corral.x"), Set.of("corral.x"), Set.of()))
                .containsExactly("corral.x REMOVED 4 -> 4");
    }

    @Test
    void aCorralKeyNoWiringReachesIsUnwired() throws IOException {
        Path before = store("before", "corral.x", "a\n");
        Path after = store("after", "corral.x", "a\n");

        assertThat(changes(before, after, Set.of(), Set.of(), Set.of()))
                .containsExactly("corral.x UNWIRED 1 -> 1");
    }

    @Test
    void anExcludedKeyAndATeamKeyAreNeverUnwired() throws IOException {
        Path before = store("before", "corral.y", "a\n", "acme.z", "a\n");
        Path after = store("after", "corral.y", "a\n", "acme.z", "a\n");

        assertThat(changes(before, after, Set.of(), Set.of(), Set.of("corral.y")))
                .containsExactly("acme.z UNCHANGED 1 -> 1", "corral.y UNCHANGED 1 -> 1");
    }

    @Test
    void crlfAndLfFilesCompareEqual() throws IOException {
        Path before = store("before", "corral.x", "a\r\nb\r\n");
        Path after = store("after", "corral.x", "a\nb\n");

        assertThat(changes(before, after)).containsExactly("corral.x UNCHANGED 2 -> 2");
    }
}
