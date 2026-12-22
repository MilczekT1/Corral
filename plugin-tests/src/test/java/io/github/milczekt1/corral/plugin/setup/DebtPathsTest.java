package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DebtPathsTest {

    private static final String ARCHUNIT_IMPORT = "import com.tngtech.archunit.lang.ArchRule;\nclass A { }\n";

    private static Object changed(String path, String before, String after) {
        return SetupProgram.newRecord("ChangedFile", path, before, after);
    }

    @SuppressWarnings("unchecked")
    private static List<String> forbidden(Set<String> architectureTests, Object... files) {
        return (List<String>) SetupProgram.call("DebtPaths", "forbidden", new Class<?>[] {List.class, Set.class},
                List.of(files), architectureTests);
    }

    private static List<String> forbidden(Object... files) {
        return forbidden(Set.of(), files);
    }

    @Test
    void ruleAndSettingFilesAreRefusedInAnyDirectory() {
        assertThat(forbidden(
                changed("core/src/test/resources/archunit.properties", "a", "b"),
                changed("corral.properties", null, "b"),
                changed("core/src/test/resources/corral.properties", "a", "b"),
                changed("deep/er/archunit_ignore_patterns.txt", "a", null)))
                .containsExactly("core/src/test/resources/archunit.properties", "corral.properties",
                        "core/src/test/resources/corral.properties", "deep/er/archunit_ignore_patterns.txt");
    }

    @Test
    void aFileOfAnotherNameIsNotRefused() {
        assertThat(forbidden(changed("core/my-corral.properties", "a", "b"))).isEmpty();
    }

    @Test
    void aCorralArchitectureTestIsRefused() {
        assertThat(forbidden(Set.of("core/src/test/java/a/ArchTest.java"),
                changed("core/src/test/java/a/ArchTest.java", "x", "y"),
                changed("core/src/test/java/a/Other.java", "x", "y")))
                .containsExactly("core/src/test/java/a/ArchTest.java");
    }

    @Test
    void anArchUnitImportInHeadOnlyIsRefused() {
        assertThat(forbidden(changed("A.java", ARCHUNIT_IMPORT, "class A { }\n"),
                changed("A.kt", ARCHUNIT_IMPORT, null))).containsExactly("A.java", "A.kt");
    }

    @Test
    void anArchUnitImportInTheWorkingTreeOnlyIsRefused() {
        assertThat(forbidden(changed("A.java", "class A { }\n", ARCHUNIT_IMPORT),
                changed("A.kt", null, ARCHUNIT_IMPORT))).containsExactly("A.java", "A.kt");
    }

    @Test
    void aStaticCorralImportIsRefused() {
        assertThat(forbidden(changed("A.java", null,
                "  import static io.github.milczekt1.corral.scope.Foo.bar;\nclass A { }\n")))
                .containsExactly("A.java");
    }

    @Test
    void aFullyQualifiedArchUnitReferenceWithoutAnImportIsRefused() {
        assertThat(forbidden(changed("A.java", null,
                "class A { static final com.tngtech.archunit.lang.ArchRule RULE = null; }\n")))
                .containsExactly("A.java");
    }

    @Test
    void productionCodeAndBuildFilesAreNotRefused() {
        assertThat(forbidden(changed("src/main/java/Service.java", "class A { }\n", "class B { }\n"),
                changed("pom.xml", "<a/>", "<b/>"))).isEmpty();
    }
}
