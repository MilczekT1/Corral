package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class UpgradeGateTest {

    private static final Set<String> FROM = Set.of("0.5.0");
    private static final String TO = "0.6.0";

    private static Object changed(String path, String before, String after) {
        try {
            Class<?> type = SetupProgram.type("ChangedFile");
            Constructor<?> constructor = type.getDeclaredConstructor(String.class, String.class, String.class);
            constructor.setAccessible(true);
            return constructor.newInstance(path, before, after);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> problems(Set<String> from, List<Object> files) {
        try {
            Method method = SetupProgram.type("UpgradeGate").getDeclaredMethod("problems", List.class, Set.class,
                    String.class, Predicate.class);
            method.setAccessible(true);
            Predicate<String> isStore = path -> path.contains("archunit_store/");
            return (List<String>) method.invoke(null, files, from, TO, isStore);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> problems(Object... files) {
        return problems(FROM, List.of(files));
    }

    @Test
    void aPomVersionSwapPasses() {
        assertThat(problems(changed("pom.xml", "<version>0.5.0</version>\n", "<version>0.6.0</version>\n"))).isEmpty();
    }

    @Test
    void aVersionPropertySwapPasses() {
        assertThat(problems(changed("pom.xml", "<corral.version>0.5.0</corral.version>",
                "<corral.version>0.6.0</corral.version>"))).isEmpty();
    }

    @Test
    void aGradleDependencySwapPasses() {
        assertThat(problems(changed("build.gradle.kts",
                "testImplementation(\"io.github.milczekt1:corral-rules:0.5.0\")",
                "testImplementation(\"io.github.milczekt1:corral-rules:0.6.0\")"))).isEmpty();
    }

    @Test
    void aVersionCatalogSwapPasses() {
        assertThat(problems(changed("gradle/libs.versions.toml", "corral = \"0.5.0\"", "corral = \"0.6.0\"")))
                .isEmpty();
    }

    @Test
    void aGradlePropertiesSwapPasses() {
        assertThat(problems(changed("gradle.properties", "corralVersion=0.5.0", "corralVersion=0.6.0"))).isEmpty();
    }

    @Test
    void anImportSwapPasses() {
        assertThat(problems(changed("src/test/java/A.java",
                "package a;\n\nimport io.github.milczekt1.corral.Old;\n\nclass A { }\n",
                "package a;\n\nimport io.github.milczekt1.corral.New;\n\nclass A { }\n"))).isEmpty();
    }

    @Test
    void aFreezeStoreClassSwapPasses() {
        assertThat(problems(changed("src/test/resources/archunit.properties",
                "freeze.store=io.github.milczekt1.corral.OldStore\n",
                "freeze.store=io.github.milczekt1.corral.NewStore\n"))).isEmpty();
    }

    @Test
    void anAddedCorralKeyPasses() {
        assertThat(problems(changed("src/test/resources/corral.properties", "",
                "corral.base-package=com.acme\n"))).isEmpty();
    }

    @Test
    void modulesOnDifferentOldVersionsBothSwap() {
        List<String> found = problems(Set.of("0.5.0", "0.6.1"), List.of(
                changed("a/pom.xml", "<version>0.5.0</version>", "<version>0.6.0</version>"),
                changed("b/pom.xml", "<version>0.6.1</version>", "<version>0.6.0</version>")));
        assertThat(found).isEmpty();
    }

    @Test
    void crlfAndLfLinesCompareEqual() {
        assertThat(problems(changed("pom.xml", "<a/>\r\n<version>0.5.0</version>\r\n",
                "<a/>\n<version>0.6.0</version>\n"))).isEmpty();
    }

    @Test
    void anotherDependencyVersionChangeIsRefused() {
        assertThat(problems(changed("pom.xml", "<version>1.0.0</version>", "<version>1.1.0</version>")))
                .singleElement().asString().startsWith("pom.xml: ");
    }

    @Test
    void aCodeLineChangeInJavaIsRefused() {
        assertThat(problems(changed("A.java", "int a = 1;\n", "int a = 2;\n"))).hasSize(1);
    }

    @Test
    void anAddedArchTestFieldIsRefused() {
        assertThat(problems(changed("src/test/java/W.java", "class W { }\n",
                "class W {\n    @ArchTest\n    static final ArchRule r = null;\n}\n"))).hasSize(1);
    }

    @Test
    void refreezeInArchunitPropertiesIsRefused() {
        assertThat(problems(changed("archunit.properties", "freeze.store=io.github.milczekt1.corral.A\n",
                "freeze.store=io.github.milczekt1.corral.A\nfreeze.refreeze=true\n"))).hasSize(1);
    }

    @Test
    void anExcludeKeyIsRefused() {
        assertThat(problems(changed("corral.properties", "", "corral.exclude.corral.x=y\n"))).hasSize(1);
    }

    @Test
    void aChangedKeyValueIsRefused() {
        assertThat(problems(changed("corral.properties", "corral.base-package=a\n",
                "corral.base-package=b\n"))).hasSize(1);
    }

    @Test
    void aNewJavaFileIsRefused() {
        assertThat(problems(changed("src/test/java/N.java", null, "class N { }\n"))).hasSize(1);
    }

    @Test
    void aDeletedMainFileIsRefused() {
        assertThat(problems(changed("src/main/java/M.java", "class M { }\n", null))).hasSize(1);
    }

    @Test
    void anyOtherFileIsRefused() {
        assertThat(problems(changed("README.md", "a\n", "b\n"))).hasSize(1);
    }

    @Test
    void aStoreFileNamesTheRestoreCommand() {
        assertThat(problems(changed("core/archunit_store/stored.rules", "a=b\n", "a=c\n")))
                .singleElement().asString()
                .startsWith("core/archunit_store/stored.rules: ")
                .contains("git restore --staged --worktree -- core/archunit_store"
                        + " && git clean -fdq -- core/archunit_store");
    }
}
