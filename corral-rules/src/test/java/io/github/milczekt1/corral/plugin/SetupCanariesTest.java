package io.github.milczekt1.corral.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import io.github.milczekt1.corral.doc.RuleDoc;
import io.github.milczekt1.corral.reflect.PublishedRules;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class SetupCanariesTest {

    private static final String NONE = "-";

    @TempDir
    static Path work;

    private static Path canaryDir;
    private static List<Entry> entries;

    record Entry(String className, Set<String> ids, String canaryId, String sourceSet, List<String> requires) {

        String simpleName() {
            return className.substring(className.lastIndexOf('.') + 1);
        }

        @Override
        public String toString() {
            return simpleName();
        }
    }

    @BeforeAll
    static void plantCanaries() throws IOException {
        canaryDir = Files.createDirectory(work.resolve("canaries"));
        entries = new ArrayList<>();
        for (String line : SetupScript.run("catalog", "--canaries", canaryDir.toString()).split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            String[] f = line.split("\t", -1);
            entries.add(new Entry(f[1], Set.copyOf(split(f[5])), f[7], f[8], split(f[9])));
        }
    }

    static Stream<Entry> entries() {
        return entries.stream();
    }

    private static List<String> split(String field) {
        return NONE.equals(field) ? List.of() : List.of(field.split(","));
    }

    @Test
    void everyEntryHasACanaryTargetingOneOfItsOwnRules() {
        assertEquals(33, entries.size());
        for (Entry e : entries) {
            assertNotEquals(NONE, e.canaryId(), () -> e + " has no canary");
            assertTrue(e.ids().contains(e.canaryId()), () -> e + " targets " + e.canaryId() + ", not one of " + e.ids());
        }
    }

    @ParameterizedTest
    @MethodSource("entries")
    void canaryIsFlaggedByTheRuleItTargets(Entry e) throws Exception {
        Path output = compile(e, "full", System.getProperty("java.class.path"), "-Xlint:all,-classfile", true);
        JavaClasses classes = new ClassFileImporter().importPath(output);

        ArchRule definition = definitionOf(e);
        EvaluationResult result = definition.evaluate(classes);

        assertTrue(result.hasViolation(), () -> e + ": " + e.canaryId() + " found nothing in " + output);
        assertTrue(result.getFailureReport().toString().contains("CorralSetupCanary"),
                () -> e + ": the report does not name the canary:\n" + result.getFailureReport());
    }

    @ParameterizedTest
    @MethodSource("entries")
    void canaryCompilesWithOnlyTheLibrariesItDeclares(Entry e) throws Exception {
        List<String> jars = new ArrayList<>();
        for (String coordinate : e.requires()) {
            String[] parts = coordinate.split(":");
            String segment = "/" + parts[0].replace('.', '/') + "/" + parts[1] + "/";
            List<String> found = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                    .filter(entry -> entry.replace('\\', '/').contains(segment))
                    .toList();
            assertFalse(found.isEmpty(), () -> coordinate + " is not on the test classpath");
            jars.addAll(found);
        }

        compile(e, "declared", String.join(File.pathSeparator, jars), "-Xlint:all,-classfile", false);
    }

    @Test
    void everyCanaryFileStartsWithTheMarker() throws IOException {
        String marker = "corral-setup:" + "temporary";
        List<Path> files;
        try (Stream<Path> walk = Files.walk(canaryDir)) {
            files = walk.filter(Files::isRegularFile).toList();
        }

        assertFalse(files.isEmpty());
        for (Path file : files) {
            String first = Files.readAllLines(file).get(0);
            assertTrue(first.contains(marker), () -> file + " starts with: " + first);
        }
    }

    private static Path compile(Entry e, String variant, String classpath, String lint, boolean strict) throws IOException {
        Path sources = canaryDir.resolve(e.simpleName());
        List<Path> files;
        try (Stream<Path> walk = Files.walk(sources)) {
            files = walk.filter(p -> p.toString().endsWith(".java")).toList();
        }
        assertFalse(files.isEmpty(), () -> "no canary files under " + sources);

        String outputDir = e.sourceSet().equals("test") ? "target/test-classes" : "target/classes";
        Path output = Files.createDirectories(work.resolve(variant).resolve(e.simpleName()).resolve(outputDir));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        List<String> options = new ArrayList<>(List.of("--release", "17", "-proc:none", lint,
                "-d", output.toString(), "-classpath", classpath));
        if (strict) {
            options.add("-Werror");
        }
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(null, null, null)) {
            boolean ok = compiler.getTask(null, manager, diagnostics, options, null,
                    manager.getJavaFileObjectsFromPaths(files)).call();
            assertTrue(ok, () -> e + " does not compile:\n" + diagnostics.getDiagnostics());
        }
        // An isolated classpath warns about annotations whose own classes are absent; any other warning
        // would fail a consumer build that compiles with -Werror.
        List<Diagnostic<? extends JavaFileObject>> unexpected = diagnostics.getDiagnostics().stream()
                .filter(d -> d.getKind() == Diagnostic.Kind.WARNING || d.getKind() == Diagnostic.Kind.MANDATORY_WARNING)
                .filter(d -> !d.getCode().contains("unknown.enum.constant")
                        && !d.getCode().contains("annotation.method.not.found")
                        && !d.getCode().contains("class.file"))
                .toList();
        assertTrue(unexpected.isEmpty(), () -> e + " compiles with warnings:\n" + unexpected);
        return output;
    }

    private static ArchRule definitionOf(Entry e) throws ReflectiveOperationException {
        Class<?> rule = ruleClass(Class.forName(e.className()), e.canaryId())
                .orElseThrow(() -> new AssertionError(e + ": no rule class with id " + e.canaryId()));
        Field definition = rule.getDeclaredField("DEFINITION");
        definition.setAccessible(true);
        return (ArchRule) definition.get(null);
    }

    private static Optional<Class<?>> ruleClass(Class<?> root, String id) throws ReflectiveOperationException {
        if (idOf(root).filter(id::equals).isPresent()) {
            return Optional.of(root);
        }
        for (ArchTests nested : PublishedRules.archTestsFieldsOf(root)) {
            Optional<Class<?>> found = ruleClass(nested.getDefinitionLocation(), id);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private static Optional<String> idOf(Class<?> type) throws ReflectiveOperationException {
        try {
            Field doc = type.getDeclaredField("DOC");
            doc.setAccessible(true);
            return Optional.of(((RuleDoc) doc.get(null)).id());
        } catch (NoSuchFieldException e) {
            return Optional.empty();
        }
    }
}
