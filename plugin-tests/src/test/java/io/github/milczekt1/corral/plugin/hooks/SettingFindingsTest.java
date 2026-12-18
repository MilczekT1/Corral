package io.github.milczekt1.corral.plugin.hooks;

import static io.github.milczekt1.corral.plugin.hooks.HookProgram.call;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.constant;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.invoke;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.type;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class SettingFindingsTest {

    private static List<?> findings(String path, boolean newFile, String... addedLines) {
        return change(path, newFile ? null : "", String.join("\n", addedLines) + "\n");
    }

    private static List<?> change(String path, String before, String after) {
        return (List<?>) call(type("SettingFindings"), "of", path, before, after);
    }

    private static Object policy(String name) {
        return constant(type("CommitCheck"), name);
    }

    @Test
    void refreezeInArchunitProperties() {
        List<?> found = findings("core/src/test/resources/archunit.properties", false, "freeze.refreeze=true");

        assertThat(found).hasSize(1);
        assertThat(invoke(found.get(0), "policy")).isEqualTo(policy("REFREEZE_POLICY"));
    }

    @Test
    void refreezeAsMavenArgument() {
        assertThat(findings("pom.xml", false, "<argLine>-Darchunit.freeze.refreeze=true</argLine>")).hasSize(1);
    }

    @Test
    void storeCreationInGradleKts() {
        assertThat(findings("core/build.gradle.kts", false,
                "systemProperty(\"archunit.freeze.store.default.allowStoreCreation\", \"true\")")).hasSize(1);
    }

    @Test
    void storeCreationInSurefireXml() {
        assertThat(findings("pom.xml", false, "<archunit.freeze.store.default.allowStoreCreation>true"
                + "</archunit.freeze.store.default.allowStoreCreation>")).hasSize(1);
    }

    @Test
    void storeUpdateTrueInWorkflow() {
        List<?> found = findings(".github/workflows/build.yml", false,
                "run: ./mvnw verify -Darchunit.freeze.store.default.allowStoreUpdate=true");

        assertThat(found).hasSize(1);
        assertThat(invoke(found.get(0), "policy")).isEqualTo(policy("STORE_UPDATE_NOTE"));
    }

    @Test
    void storeUpdateFalseIsFine() {
        assertThat(findings(".github/workflows/build.yml", false,
                "run: ./mvnw verify -Darchunit.freeze.store.default.allowStoreUpdate=false")).isEmpty();
    }

    @Test
    void ignorePatternsFailFalse() {
        List<?> found = findings("core/src/test/resources/corral.properties", false, "corral.ignore-patterns.fail=false");

        assertThat(found).hasSize(1);
        assertThat(invoke(found.get(0), "policy")).isEqualTo(policy("IGNORE_FAIL_POLICY"));
    }

    @Test
    void exclusionInCorralProperties() {
        List<?> found = findings("core/src/test/resources/corral.properties", false,
                "corral.exclude.corral.logging.no-system-err=We ship a CLI. ADR-021.");

        assertThat(found).hasSize(1);
        assertThat(invoke(found.get(0), "policy")).isEqualTo(policy("EXCLUDE_POLICY"));
    }

    @Test
    void exclusionTextOutsidePropertiesFile() {
        assertThat(findings("README.md", false, "corral.exclude.corral.logging.no-system-err=We ship a CLI.")).isEmpty();
    }

    @Test
    void ignorePatternsFileNew() {
        List<?> found = findings("core/src/test/resources/archunit_ignore_patterns.txt", true, "# none");

        assertThat(found).hasSize(1);
        assertThat(invoke(found.get(0), "policy")).isEqualTo(policy("IGNORE_PATTERNS_POLICY"));
    }

    @Test
    void ignorePatternsCommentOnly() {
        assertThat(findings("core/src/test/resources/archunit_ignore_patterns.txt", false, "# note", "")).isEmpty();
    }

    @Test
    void ignorePatternsPatternAdded() {
        assertThat(findings("core/src/test/resources/archunit_ignore_patterns.txt", false, ".*Foo.*")).hasSize(1);
    }

    @Test
    void trueValueCaseInsensitive() {
        assertThat(findings("archunit.properties", false, "freeze.refreeze=TRUE")).hasSize(1);
    }

    @Test
    void whitespaceSeparatorInProperties() {
        assertThat(findings("archunit.properties", false, "freeze.refreeze true")).hasSize(1);
    }

    @Test
    void exclusionWithWhitespaceSeparator() {
        assertThat(findings("corral.properties", false, "corral.exclude.r1 not here")).hasSize(1);
    }

    @Test
    void gradleSystemPropertiesIndexer() {
        assertThat(findings("build.gradle.kts", false, "systemProperties[\"archunit.freeze.refreeze\"] = \"true\""))
                .hasSize(1);
    }

    @Test
    void documentationIsNotChecked() {
        assertThat(findings("docs/configuration.md", false, "Never commit freeze.refreeze=true.")).isEmpty();
    }

    @Test
    void commentedOutPropertyIsFine() {
        assertThat(findings("archunit.properties", false, "# freeze.refreeze=true", "! corral.exclude.r1=x")).isEmpty();
    }

    @Test
    void commentedOutArgumentIsFine() {
        assertThat(findings(".github/workflows/build.yml", false, "# run: ./mvnw -Darchunit.freeze.refreeze=true",
                "// systemProperty(\"archunit.freeze.refreeze\", \"true\")")).isEmpty();
    }

    @Test
    void continuedPropertyLine() {
        assertThat(change("corral.properties", "", "corral.ignore-patterns.fail=\\\n    false\n")).hasSize(1);
    }

    @Test
    void unchangedPropertyIsSilent() {
        assertThat(change("archunit.properties", "freeze.refreeze=true\n", "# note\nfreeze.refreeze=true\n")).isEmpty();
    }

    @Test
    void xmlCommentIsSilent() {
        assertThat(change("pom.xml", "<project>\n</project>\n",
                "<project>\n<!-- <argLine>-Darchunit.freeze.refreeze=true</argLine> -->\n</project>\n")).isEmpty();
    }

    @Test
    void multilineXmlCommentIsSilent() {
        assertThat(change("pom.xml", "<project>\n</project>\n",
                "<project>\n<!--\n<argLine>-Darchunit.freeze.refreeze=true</argLine>\n-->\n</project>\n")).isEmpty();
    }

    @Test
    void activeXmlSettingAsks() {
        assertThat(change("pom.xml", "<project>\n</project>\n",
                "<project>\n<argLine>-Darchunit.freeze.refreeze=true</argLine>\n</project>\n")).hasSize(1);
    }

    @Test
    void binaryContentIsNotChecked() {
        assertThat(change("lib.properties", null, "corral.exclude.x=y\0\n")).isEmpty();
    }

    @Test
    void lineThatOnlyMovedIsSilent() {
        assertThat(change("build.yml", "a\n-Darchunit.freeze.refreeze=true\n", "-Darchunit.freeze.refreeze=true\na\n"))
                .isEmpty();
    }

    @Test
    void findingNamesTheFileAndTheSetting() {
        List<?> found = findings("archunit.properties", false, "  freeze.refreeze=true  ");

        assertThat(invoke(found.get(0), "line")).isEqualTo("archunit.properties: adds freeze.refreeze=true");
    }
}
