package io.github.milczekt1.corral.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.junit.ArchTests;
import io.github.milczekt1.corral.DeprecatedRule;
import io.github.milczekt1.corral.doc.RuleRegistry;
import io.github.milczekt1.corral.groups.EveryPublishedGroup;
import io.github.milczekt1.corral.groups.EveryStandaloneRule;
import io.github.milczekt1.corral.reflect.PublishedRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class SetupCatalogTest {

    private static final String ALWAYS = "always";
    private static final String NEVER = "never";

    private static final Map<String, String> GROUP_PRESELECTION = Map.of(
            "TestingRulesGroup", ALWAYS,
            "LoggingRulesGroup", ALWAYS,
            "SecurityRulesGroup", ALWAYS,
            "JavaCorrectnessRulesGroup", ALWAYS,
            "ConcurrencyRulesGroup", ALWAYS,
            "SpringRulesGroup", "if:org.springframework:spring-context",
            "JakartaMigrationRulesGroup", "if:jakarta.validation:jakarta.validation-api"
                    + "|jakarta.persistence:jakarta.persistence-api"
                    + "|jakarta.servlet:jakarta.servlet-api");

    private record Row(String[] fields) {

        String kind() {
            return fields[0];
        }

        String className() {
            return fields[1];
        }

        String nestedIn() {
            return fields[2];
        }

        String experimental() {
            return fields[3];
        }

        String preselection() {
            return fields[4];
        }

        Set<String> ids() {
            return split(fields[5]);
        }

        Set<String> settings() {
            return split(fields[6]);
        }

        Set<String> retired() {
            return split(fields[10]);
        }

        String line() {
            return String.join("\t", Arrays.copyOf(fields, 7)) + "\t-\t-\t-\t" + fields[10];
        }
    }

    private static Set<String> split(String field) {
        return "-".equals(field)
                ? Set.of()
                : new LinkedHashSet<>(List.of(field.split(",")));
    }

    private static List<Row> catalog() {
        List<Row> rows = new ArrayList<>();
        for (String line : SetupScript.run("catalog").split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            String[] fields = line.split("\t", -1);
            assertEquals(11, fields.length, "catalog line must have 11 TAB-separated fields: " + line);
            rows.add(new Row(fields));
        }
        return rows;
    }

    private static List<Row> rows(String kind) {
        return catalog().stream().filter(row -> row.kind().equals(kind)).toList();
    }

    private static List<Class<?>> classesBehind(Class<?> root) {
        List<Class<?>> classes = new ArrayList<>();
        for (ArchTests member : PublishedRules.archTestsFieldsOf(root)) {
            classes.add(member.getDefinitionLocation());
        }
        return classes;
    }

    private static Map<Class<?>, Class<?>> nestedInByGroup() {
        Map<Class<?>, Class<?>> nestedIn = new LinkedHashMap<>();
        List<Class<?>> groups = classesBehind(EveryPublishedGroup.class);
        for (Class<?> group : groups) {
            for (Class<?> member : classesBehind(group)) {
                if (groups.contains(member)) {
                    nestedIn.put(member, group);
                }
            }
        }
        return nestedIn;
    }

    private static String settingsOf(Class<?> entry) {
        Set<String> settings = new LinkedHashSet<>();
        for (String id : PublishedRules.idsOf(entry)) {
            settings.addAll(RuleRegistry.find(id).orElseThrow().requiredSettings());
        }
        return settings.isEmpty() ? "-" : String.join(",", settings);
    }

    private static Set<String> retiredBy(Class<?> entry) {
        load(entry.getName());
        Set<String> retired = new LinkedHashSet<>(PublishedRules.idsOf(entry));
        retired.retainAll(DeprecatedRule.retiredIds());
        return retired;
    }

    private static String expectedLine(Class<?> entry, String kind) {
        String preselection = kind.equals("group")
                ? GROUP_PRESELECTION.getOrDefault(entry.getSimpleName(), NEVER)
                : NEVER;
        Class<?> parent = nestedInByGroup().get(entry);
        return String.join("\t",
                kind,
                entry.getName(),
                parent == null ? "-" : parent.getName(),
                entry.getName().contains(".experimental.") ? "yes" : "no",
                preselection,
                String.join(",", PublishedRules.idsOf(entry)),
                settingsOf(entry),
                "-", "-", "-",
                retiredBy(entry).isEmpty() ? "-" : String.join(",", retiredBy(entry)));
    }

    private static String paste(Class<?> entry, String kind) {
        return "\nThe catalog line should be:\n" + expectedLine(entry, kind);
    }

    private static Set<String> names(List<Class<?>> classes) {
        return classes.stream().map(Class::getName).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Class<?> load(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String expectedBlock(List<Class<?>> classes, String kind) {
        return classes.stream().map(c -> expectedLine(c, kind)).collect(Collectors.joining("\n"));
    }

    @Test
    void catalogListsEveryPublishedGroup() {
        List<Class<?>> groups = classesBehind(EveryPublishedGroup.class);

        assertEquals(new ArrayList<>(names(groups)),
                rows("group").stream().map(Row::className).toList(),
                () -> "group lines, in EveryPublishedGroup order, should be:\n"
                        + expectedBlock(groups, "group"));
    }

    @Test
    void catalogListsEveryStandaloneRule() {
        List<Class<?>> rules = classesBehind(EveryStandaloneRule.class);

        assertEquals(new ArrayList<>(names(rules)),
                rows("standalone").stream().map(Row::className).toList(),
                () -> "standalone lines, in EveryStandaloneRule order, should be:\n"
                        + expectedBlock(rules, "standalone"));
    }

    @Test
    void catalogPutsGroupsBeforeStandaloneRules() {
        List<String> kinds = catalog().stream().map(Row::kind).toList();

        int firstStandalone = kinds.indexOf("standalone");
        assertTrue(kinds.subList(0, firstStandalone).stream().allMatch("group"::equals));
        assertTrue(kinds.subList(firstStandalone, kinds.size()).stream().allMatch("standalone"::equals));
    }

    @Test
    void eachEntryListsExactlyTheIdsItPublishes() {
        for (Row row : catalog()) {
            Class<?> entry = load(row.className());

            assertEquals(PublishedRules.idsOf(entry), row.ids(),
                    () -> row.className() + " lists the wrong ids." + paste(entry, row.kind()));
        }
    }

    @Test
    void eachEntryListsTheIdsItRetires() {
        for (Row row : catalog()) {
            Class<?> entry = load(row.className());

            assertEquals(retiredBy(entry), row.retired(),
                    () -> row.className() + " lists the wrong retired ids." + paste(entry, row.kind()));
        }
    }

    @Test
    void eachEntryListsTheSettingsItsRulesRequire() {
        for (Row row : catalog()) {
            Class<?> entry = load(row.className());
            Set<String> expected = new LinkedHashSet<>();
            for (String id : PublishedRules.idsOf(entry)) {
                expected.addAll(RuleRegistry.find(id).orElseThrow().requiredSettings());
            }

            assertEquals(expected, row.settings(),
                    () -> row.className() + " lists the wrong settings." + paste(entry, row.kind()));
        }
    }

    @Test
    void nestedGroupsNameTheGroupThatIncludesThem() {
        Map<Class<?>, Class<?>> nestedIn = nestedInByGroup();

        for (Row row : rows("group")) {
            Class<?> group = load(row.className());
            Class<?> parent = nestedIn.get(group);

            assertEquals(parent == null ? "-" : parent.getName(), row.nestedIn(),
                    () -> row.className() + " has the wrong nestedIn." + paste(group, "group"));
        }
        assertTrue(nestedIn.size() >= 2, "TestingJunit and TestingMockito are nested in Testing");
    }

    @Test
    void experimentalFollowsThePackage() {
        for (Row row : catalog()) {
            Class<?> entry = load(row.className());

            assertEquals(row.className().contains(".experimental.") ? "yes" : "no", row.experimental(),
                    () -> row.className() + " has the wrong experimental flag." + paste(entry, row.kind()));
        }
        assertTrue(rows("group").stream().anyMatch(row -> row.experimental().equals("yes")));
    }

    @Test
    void standaloneAndExperimentalAreNeverPreselected() {
        for (Row row : catalog()) {
            Class<?> entry = load(row.className());
            boolean mustBeNever = row.kind().equals("standalone")
                    || row.experimental().equals("yes")
                    || !row.nestedIn().equals("-");

            if (mustBeNever) {
                assertEquals(NEVER, row.preselection(),
                        () -> row.className() + " must not be preselected." + paste(entry, row.kind()));
            }
        }
    }

    @Test
    void preselectionOfTheOtherGroupsFollowsThePlan() {
        for (Row row : rows("group")) {
            Class<?> entry = load(row.className());

            assertEquals(expectedLine(entry, "group"), row.line(),
                    () -> row.className() + " differs from its expected line." + paste(entry, "group"));
        }
    }
}
