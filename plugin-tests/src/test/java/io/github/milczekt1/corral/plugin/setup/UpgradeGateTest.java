package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UpgradeGateTest {

    private static final Set<String> FROM = Set.of("0.5.0");
    private static final String TO = "0.6.0";

    private static Object changed(String path, String before, String after) {
        return SetupProgram.newRecord("ChangedFile", path, before, after);
    }

    @SuppressWarnings("unchecked")
    private static List<String> problems(Set<String> from, List<Object> files) {
        return (List<String>) SetupProgram.call("UpgradeGate", "problems",
                new Class<?>[] {List.class, Set.class, String.class}, files, from, TO);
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
    void anArchUnitImportAndAStaticCorralImportPass() {
        assertThat(problems(changed("src/test/java/A.java",
                "package a;\n\nimport com.tngtech.archunit.junit.ArchTest;\n\nclass A { }\n",
                "package a;\n\nimport com.tngtech.archunit.junit.ArchTests;\n"
                        + "import static io.github.milczekt1.corral.scope.Locations.current;\n\nclass A { }\n")))
                .isEmpty();
    }

    @Test
    void anImportSwapOutsideCorralAndArchUnitIsRefused() {
        assertThat(problems(changed("src/main/java/com/acme/web/Prices.java",
                "package com.acme.web;\n\nimport com.acme.web.Money;\n\nclass Prices { }\n",
                "package com.acme.web;\n\nimport com.acme.domain.Money;\n\nclass Prices { }\n"))).hasSize(1);
    }

    @Test
    void anAddedStaticImportOutsideCorralAndArchUnitIsRefused() {
        assertThat(problems(changed("src/main/kotlin/Prices.kt", "class Prices\n",
                "import static com.acme.Money.of;\nclass Prices\n"))).hasSize(1);
    }

    @Test
    void aCorralImportLineOrABlankLineInsideATextBlockIsContent() {
        String before = "class A {\n    String s = \"\"\"\n        import io.github.milczekt1.corral.Old;\n\n"
                + "        \"\"\";\n}\n";

        assertThat(problems(changed("A.java", before, before.replace("corral.Old", "corral.New")))).hasSize(1);
        assertThat(problems(changed("A.java", before, before.replace("Old;\n\n", "Old;\n")))).hasSize(1);
    }

    @Test
    void anImportSwapBeforeATextBlockPassesAndAnEscapedDelimiterDoesNotEndTheBlock() {
        String before = "import io.github.milczekt1.corral.Old;\n\nclass A {\n    String s = \"\"\"\n"
                + "        say \\\"\"\" here\n        import io.github.milczekt1.corral.Old;\n        \"\"\";\n}\n";

        assertThat(problems(changed("A.java", before, before.replaceFirst("corral.Old", "corral.New")))).isEmpty();
        String inBlock = "here\n        import io.github.milczekt1.corral.";
        assertThat(problems(changed("A.java", before, before.replace(inBlock + "Old", inBlock + "New")))).hasSize(1);
    }

    @Test
    void aVersionThatOnlyContainsTheOldOneIsRefused() {
        assertThat(problems(changed("pom.xml", "<version>10.5.0</version>\n", "<version>10.6.0</version>\n")))
                .hasSize(1);
        assertThat(problems(changed("gradle.properties", "otherVersion=0.5.0.1\n", "otherVersion=0.6.0.1\n")))
                .hasSize(1);
    }

    @Test
    void aLongBuildFileWithOneVersionLineChangedPasses() {
        String unchanged = "<!-- line -->\n".repeat(100_000);
        assertThat(problems(changed("pom.xml", unchanged + "<version>0.5.0</version>\n" + unchanged,
                unchanged + "<version>0.6.0</version>\n" + unchanged))).isEmpty();
    }

    @Test
    void versionsOnTheFirstAndLastLinesBothSwap() {
        assertThat(problems(changed("gradle.properties", "corral=0.5.0\nother=1\ncorralSdk=0.5.0\n",
                "corral=0.6.0\nother=1\ncorralSdk=0.6.0\n"))).isEmpty();
        assertThat(problems(changed("gradle.properties", "corral=0.5.0\nother=1\ncorralSdk=0.5.0\n",
                "corral=0.6.0\nother=2\ncorralSdk=0.6.0\n"))).hasSize(1);
    }

    @Test
    void aLongChangedFileOfAnotherKindIsRefusedWithoutComparingItsLines() {
        StringBuilder before = new StringBuilder();
        StringBuilder after = new StringBuilder();
        for (int i = 0; i < 100_000; i++) {
            before.append("\"a").append(i).append("\": 1\n");
            after.append("\"b").append(i).append("\": 2\n");
        }
        assertThat(problems(changed("package-lock.json", before.toString(), after.toString()))).hasSize(1);
    }

    @Test
    void aFullyRewrittenLongSourceFileIsRefused() {
        assertThat(problems(changed("src/main/java/Big.java", numbered("int a%d = 1;"), numbered("int b%d = 2;"))))
                .hasSize(1);
    }

    @Test
    void aFullyRewrittenLongBuildFileIsRefused() {
        assertThat(problems(changed("pom.xml", numbered("<a%d/>"), numbered("<b%d/>")))).hasSize(1);
    }

    private static String numbered(String line) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 100_000; i++) {
            text.append(line.formatted(i)).append('\n');
        }
        return text.toString();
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
    void anExcludeKeyWrittenWithAnEscapeIsRefused() {
        assertThat(problems(changed("corral.properties", "", "corral.e\\xclude.corral.x=y\n"))).hasSize(1);
    }

    @Test
    void aValueChangedThroughAnEscapedKeyIsRefused() {
        assertThat(problems(changed("corral.properties", "corral.base-package=a\n",
                "corral.base\\-package=b\n"))).hasSize(1);
    }

    @Test
    void aFreezeSwitchWrittenWithAnEscapeIsRefused() {
        assertThat(problems(changed("archunit.properties", "freeze.store=io.github.milczekt1.corral.A\n",
                "freeze.store=io.github.milczekt1.corral.A\nfreeze.refreez\\e=io.github.milczekt1.corral.B\n")))
                .hasSize(1);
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
}
