package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CatalogEntryTest {

    private static final String CLASS_NAME = "io.github.milczekt1.corral.groups.AcmeGroup";

    private static Object entry(boolean withRetired) {
        try {
            Class<?> type = SetupProgram.type("CatalogEntry");
            Class<?> kind = SetupProgram.type("Kind");
            Class<?> preselection = SetupProgram.type("Preselection");
            Class<?> canary = SetupProgram.type("Canary");
            Object group = Enum.valueOf(kind.asSubclass(Enum.class), "GROUP");
            Object never = Enum.valueOf(preselection.asSubclass(Enum.class), "NEVER");
            List<String> ids = List.of("acme.a", "acme.b");
            if (!withRetired) {
                Constructor<?> constructor = type.getDeclaredConstructor(kind, String.class, String.class,
                        preselection, List.class, List.class, List.class, canary);
                constructor.setAccessible(true);
                return constructor.newInstance(group, CLASS_NAME, null, never, List.of(), ids, List.of(), null);
            }
            Constructor<?> constructor = type.getDeclaredConstructor(kind, String.class, String.class,
                    preselection, List.class, List.class, List.class, canary, List.class);
            constructor.setAccessible(true);
            return constructor.newInstance(group, CLASS_NAME, null, never, List.of(), ids, List.of(), null,
                    List.of("acme.b"));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object call(Object target, String method) {
        try {
            Method m = target.getClass().getDeclaredMethod(method);
            m.setAccessible(true);
            return m.invoke(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object module(String name) {
        try {
            Class<?> type = SetupProgram.type("Module");
            Constructor<?> constructor = type.getDeclaredConstructor(String.class, Path.class, boolean.class,
                    boolean.class, boolean.class);
            constructor.setAccessible(true);
            return constructor.newInstance(name, Path.of(name), true, true, false);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object architectureTest(Object module, Set<String> wired) {
        try {
            Class<?> type = SetupProgram.type("ArchitectureTest");
            Constructor<?> constructor = type.getDeclaredConstructor(SetupProgram.type("Module"), Path.class,
                    String.class, boolean.class, List.class, Set.class);
            constructor.setAccessible(true);
            return constructor.newInstance(module, Path.of("T.java"), "T", false, List.of(), wired);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object liveIds(List<Object> tests, Object module, List<Object> catalog) {
        try {
            Method m = SetupProgram.type("Wiring").getDeclaredMethod("liveIds", List.class,
                    SetupProgram.type("Module"), List.class);
            m.setAccessible(true);
            return m.invoke(null, tests, module, catalog);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void lineEndsWithTheRetiredIds() {
        Object entry = entry(true);

        String[] fields = ((String) call(entry, "line")).split("\t", -1);

        assertThat(fields).hasSize(11);
        assertThat(fields[10]).isEqualTo("acme.b");
        assertThat(call(entry, "liveRuleIds")).isEqualTo(List.of("acme.a"));
    }

    @Test
    void lineMarksNoRetiredIdsWithADash() {
        String[] fields = ((String) call(entry(false), "line")).split("\t", -1);

        assertThat(fields[10]).isEqualTo("-");
    }

    @Test
    void liveIdsSkipARetiredIdOfAWiredEntry() {
        Object core = module("core");
        Object other = module("other");
        List<Object> tests = List.of(
                architectureTest(core, Set.of(CLASS_NAME)),
                architectureTest(other, Set.of(CLASS_NAME)));

        assertThat(liveIds(tests, core, List.of(entry(true)))).isEqualTo(Set.of("acme.a"));
        assertThat((Set<?>) liveIds(tests, module("third"), List.of(entry(true)))).isEmpty();
    }
}
