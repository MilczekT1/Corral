package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DebtReportTest {

    private static List<String> violationsIn(String packagePath, int files, int total) {
        List<String> violations = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            String file = "File" + (i % files);
            violations.add("Method <" + packagePath + "." + file + ".m()> gets field <java.lang.System.out>"
                    + " in (" + file + ".java:" + i + ")");
        }
        return violations;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> rows(Map<String, Map<String, List<String>>> byModule) {
        return (List<Object>) SetupProgram.call("DebtReport", "rows", new Class<?>[] {Map.class}, byModule);
    }

    @SuppressWarnings("unchecked")
    private static List<String> lines(List<Object> rows, int clean) {
        return (List<String>) SetupProgram.call("DebtReport", "lines", new Class<?>[] {List.class, int.class}, rows, clean);
    }

    @SuppressWarnings("unchecked")
    private static List<String> files(Map<String, Map<String, List<String>>> byModule, String key) {
        return (List<String>) SetupProgram.call("DebtReport", "files", new Class<?>[] {Map.class, String.class},
                byModule, key);
    }

    @SuppressWarnings("unchecked")
    private static List<String> split(String storeFileText) {
        return (List<String>) SetupProgram.call("Violations", "split", new Class<?>[] {String.class}, storeFileText);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, List<String>>> modules(Object... moduleAndKeys) {
        Map<String, Map<String, List<String>>> byModule = new LinkedHashMap<>();
        for (int i = 0; i < moduleAndKeys.length; i += 3) {
            byModule.computeIfAbsent((String) moduleAndKeys[i], m -> new LinkedHashMap<>())
                    .put((String) moduleAndKeys[i + 1], (List<String>) moduleAndKeys[i + 2]);
        }
        return byModule;
    }

    @Test
    void fewestFilesFirstThenFewestViolationsThenKey() {
        Map<String, Map<String, List<String>>> byModule = modules(
                "core", "corral.test.no-thread-sleep", violationsIn("com.acme.core", 1, 2),
                "core", "corral.spring.no-application-context-injection", violationsIn("com.acme.core", 4, 4),
                "core", "corral.logging.no-system-out", violationsIn("com.acme.core", 10, 30),
                "app", "corral.logging.no-system-out", violationsIn("com.acme.app", 2, 7));

        assertThat(lines(rows(byModule), 41)).containsExactly(
                "debt: corral.test.no-thread-sleep 2 in 1 file (core 2)",
                "debt: corral.spring.no-application-context-injection 4 in 4 files (core 4)",
                "debt: corral.logging.no-system-out 37 in 12 files (core 30, app 7)",
                "clean: 41 rules");
    }

    @Test
    void equalFilesOrderByViolationsThenKeyAndModulesWithEqualCountsByName() {
        Map<String, Map<String, List<String>>> byModule = modules(
                "core", "corral.b", violationsIn("com.acme.core", 1, 3),
                "core", "corral.c", violationsIn("com.acme.core", 1, 2),
                "core", "corral.a", violationsIn("com.acme.core", 1, 2),
                "zeta", "corral.d", violationsIn("com.acme.zeta", 1, 1),
                "alpha", "corral.d", violationsIn("com.acme.alpha", 1, 1));

        assertThat(lines(rows(byModule), 0)).startsWith(
                "debt: corral.a 2 in 1 file (core 2)",
                "debt: corral.c 2 in 1 file (core 2)",
                "debt: corral.b 3 in 1 file (core 3)",
                "debt: corral.d 2 in 2 files (alpha 1, zeta 1)");
    }

    @Test
    void noDebtPrintsNone() {
        Map<String, Map<String, List<String>>> byModule = modules("core", "corral.x", List.of());

        assertThat(lines(rows(byModule), 3)).containsExactly("debt: none");
    }

    @Test
    void oneCleanRuleIsSingular() {
        Map<String, Map<String, List<String>>> byModule =
                modules("core", "corral.test.no-thread-sleep", violationsIn("com.acme.core", 1, 1));

        assertThat(lines(rows(byModule), 1)).last().isEqualTo("clean: 1 rule");
    }

    @Test
    void filesOfOneKey() {
        Map<String, Map<String, List<String>>> byModule = modules(
                "core", "corral.x", List.of(
                        "Method <com.acme.core.Pricing.m()> gets field <java.lang.System.out> in (Pricing.java:1)",
                        "Method <com.acme.core.Inventory.m()> gets field <java.lang.System.out> in (Inventory.java:1)",
                        "Method <com.acme.core.Inventory.n()> gets field <java.lang.System.out> in (Inventory.java:2)"),
                "app", "corral.x", List.of(
                        "Method <com.acme.app.Main.m()> gets field <java.lang.System.out> in (Main.java:1)"),
                "app", "corral.y", List.of(
                        "Method <com.acme.app.Other.m()> gets field <java.lang.System.out> in (Other.java:1)"));

        assertThat(files(byModule, "corral.x")).containsExactly(
                "file: app com/acme/app/Main.java 1",
                "file: core com/acme/core/Inventory.java 2",
                "file: core com/acme/core/Pricing.java 1");
    }

    @Test
    void anEscapedMultiLineViolationCountsOnceInOneFile() {
        List<String> violations = split("Slice pricing calls slice ledger in a cycle:\\\n"
                + "  Method <com.acme.core.Pricing.m()> calls method <com.acme.core.Ledger.n()> in (Pricing.java:4)\\\n"
                + "  Method <com.acme.core.Ledger.n()> calls method <com.acme.core.Pricing.m()> in (Ledger.java:9)\n");
        Map<String, Map<String, List<String>>> byModule = modules("core", "corral.x", violations);

        assertThat(lines(rows(byModule), 0)).first().isEqualTo("debt: corral.x 1 in 1 file (core 1)");
        assertThat(files(byModule, "corral.x")).containsExactly("file: core com/acme/core/Pricing.java 1");
    }
}
