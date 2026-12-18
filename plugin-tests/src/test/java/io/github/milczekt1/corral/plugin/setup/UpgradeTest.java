package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class UpgradeTest {

    @Test
    void reportsEachRuleTheReleaseChangedAndCountsTheRest() {
        List<String> lines = changeLines("core", List.of(
                change("acme.team-rule", "UNCHANGED", 2, 2),
                change("corral.gone", "UNWIRED", 1, 1),
                change("corral.java.no-optional-fields", "SEEDED", 0, 3),
                change("corral.logging.no-system-out", "UNCHANGED", 1, 1),
                change("corral.old-id", "REMOVED", 4, 4),
                change("corral.test.junit.no-disabled-without-reason", "REFROZEN", 4, 5),
                change("corral.test.no-thread-sleep", "UNWIRED", 1, 1)));

        assertThat(lines).containsExactly(
                "refrozen: core corral.test.junit.no-disabled-without-reason 4 -> 5",
                "seeded: core corral.java.no-optional-fields=3",
                "removed: core corral.old-id (retired)",
                "unwired: core corral.gone (now in no catalog entry)",
                "unwired: core corral.test.no-thread-sleep (now in TestingRulesGroup)",
                "unchanged: core 2 rules");
    }

    @SuppressWarnings("unchecked")
    private static List<String> changeLines(String module, List<Object> changes) {
        try {
            Method lines = SetupProgram.type("Upgrade").getDeclaredMethod("changeLines", String.class, List.class);
            lines.setAccessible(true);
            return (List<String>) lines.invoke(null, module, changes);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object change(String id, String kind, int before, int after) {
        try {
            Class<?> changeKind = SetupProgram.type("ChangeKind");
            Constructor<?> constructor = SetupProgram.type("RuleChange")
                    .getDeclaredConstructor(String.class, changeKind, int.class, int.class);
            constructor.setAccessible(true);
            Object constant = Arrays.stream(changeKind.getEnumConstants())
                    .filter(candidate -> candidate.toString().equals(kind)).findFirst().orElseThrow();
            return constructor.newInstance(id, constant, before, after);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
