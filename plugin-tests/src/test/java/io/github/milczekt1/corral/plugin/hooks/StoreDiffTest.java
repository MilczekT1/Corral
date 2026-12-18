package io.github.milczekt1.corral.plugin.hooks;

import static io.github.milczekt1.corral.plugin.hooks.HookProgram.call;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.invoke;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.type;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class StoreDiffTest {

    private static final String V1 = "Method <a.B.run()> calls method <java.io.PrintStream.println()> in (B.java:7)";
    private static final String V2 = "Method <a.C.run()> calls method <java.io.PrintStream.println()> in (C.java:9)";

    /** A store in Corral's format: each rule's file is named after its id. */
    private static Object corralStore(Map<String, List<String>> rules) {
        StringBuilder index = new StringBuilder();
        Map<String, String> files = new HashMap<>();
        rules.forEach((id, violations) -> {
            index.append(id).append('=').append(id).append('\n');
            if (!violations.isEmpty()) {
                files.put(id, String.join("\n", violations) + "\n");
            }
        });
        return store(index.toString(), files);
    }

    private static Object store(String storedRules, Map<String, String> files) {
        return call(type("Store"), "read", storedRules, (Function<String, String>) files::get);
    }

    private static Map<String, List<String>> rules(Object... idThenViolations) {
        Map<String, List<String>> rules = new LinkedHashMap<>();
        for (int i = 0; i < idThenViolations.length; i += 2) {
            @SuppressWarnings("unchecked")
            List<String> violations = (List<String>) idThenViolations[i + 1];
            rules.put((String) idThenViolations[i], violations);
        }
        return rules;
    }

    private static List<String> compare(Object before, Object after) {
        List<?> findings = (List<?>) call(type("StoreDiff"), "compare", "store", before, after);
        return findings.stream().map(finding -> (String) invoke(finding, "line")).toList();
    }

    @Test
    void violationAddedToFrozenRule() {
        assertThat(compare(corralStore(rules("a", List.of(V1))), corralStore(rules("a", List.of(V1, V2)))))
                .containsExactly("store: 1 violation added to a");
    }

    @Test
    void twoViolationsAddedAreCounted() {
        assertThat(compare(corralStore(rules("a", List.of())), corralStore(rules("a", List.of(V1, V2)))))
                .containsExactly("store: 2 violations added to a");
    }

    @Test
    void newRuleIsNotAFinding() {
        assertThat(compare(corralStore(rules()), corralStore(rules("b", List.of(V1, V2))))).isEmpty();
    }

    @Test
    void violationRemovedIsNotAFinding() {
        assertThat(compare(corralStore(rules("a", List.of(V1, V2))), corralStore(rules("a", List.of(V1))))).isEmpty();
    }

    @Test
    void movedLineNumberIsNotAFinding() {
        assertThat(compare(corralStore(rules("a", List.of(V1))),
                corralStore(rules("a", List.of(V1.replace("B.java:7", "B.java:12")))))).isEmpty();
    }

    @Test
    void movedKotlinLineNumberIsNotAFinding() {
        String kotlin = "Method <a.K.run()> calls method <java.io.PrintStream.println()> in (K.kt:7)";
        assertThat(compare(corralStore(rules("a", List.of(kotlin))),
                corralStore(rules("a", List.of(kotlin.replace("K.kt:7", "K.kt:9")))))).isEmpty();
    }

    @Test
    void lambdaIndexIsNotAFinding() {
        String lambda = "Method <a.B.lambda$run$0()> calls method <java.io.PrintStream.println()> in (B.java:7)";
        assertThat(compare(corralStore(rules("a", List.of(lambda))),
                corralStore(rules("a", List.of(lambda.replace("lambda$run$0", "lambda$run$3")))))).isEmpty();
    }

    @Test
    void keyRemovedIsAFinding() {
        assertThat(compare(corralStore(rules("a", List.of(V1), "b", List.of())), corralStore(rules("a", List.of(V1)))))
                .containsExactly("store: stored.rules entry removed for b");
    }

    @Test
    void stockStoreReseedToNewUuidIsCompared() {
        Object before = store("#Wed Dec 17 10:00:00 CET 2026\na=11111111-1111-1111-1111-111111111111\n",
                Map.of("11111111-1111-1111-1111-111111111111", V1 + "\n"));
        Object after = store("#Thu Dec 18 10:00:00 CET 2026\na=22222222-2222-2222-2222-222222222222\n",
                Map.of("22222222-2222-2222-2222-222222222222", V1 + "\n" + V2 + "\n"));

        assertThat(compare(before, after)).containsExactly("store: 1 violation added to a");
    }

    @Test
    void keyWithSpacesFromStockArchUnit() {
        String key = "classes that are annotated with @Service should reside in a package '..service..'";
        String escaped = key.replace(" ", "\\ ").replace(":", "\\:").replace("=", "\\=");
        Object before = store(escaped + "=uuid-1\n", Map.of("uuid-1", V1 + "\n"));
        Object after = store(escaped + "=uuid-1\n", Map.of("uuid-1", V1 + "\n" + V2 + "\n"));

        assertThat(compare(before, after)).containsExactly("store: 1 violation added to " + key);
    }

    @Test
    void crlfStoreIsUnchanged() {
        Object before = store("a=a\r\n", Map.of("a", V1 + "\r\n" + V2 + "\r\n"));
        Object after = store("a=a\n", Map.of("a", V1 + "\n" + V2 + "\n"));

        assertThat(compare(before, after)).isEmpty();
    }

    @Test
    void duplicateViolationLineCounts() {
        assertThat(compare(corralStore(rules("a", List.of(V1))), corralStore(rules("a", List.of(V1, V1)))))
                .containsExactly("store: 1 violation added to a");
    }

    @Test
    void lineNumbersAndIndicesNormalizeAway() {
        Class<?> diff = type("StoreDiff");

        assertThat(call(diff, "normalize", "x in (Foo.java:7)")).isEqualTo(call(diff, "normalize", "x in (Foo.java:12)"));
        assertThat(call(diff, "normalize", "<a.Foo$1.run()>")).isEqualTo(call(diff, "normalize", "<a.Foo$2.run()>"));
    }
}
