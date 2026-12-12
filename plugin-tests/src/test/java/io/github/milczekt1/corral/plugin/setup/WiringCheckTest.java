package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class WiringCheckTest {

    private static final String ARCHITECTURE_TEST = "src/test/java/com/acme/%s/architecture/ArchitectureTest.java";

    private static Result check(Path repo, String... extra) {
        String[] args = new String[4 + extra.length];
        args[0] = "check";
        args[1] = repo.toString();
        args[2] = "--only";
        args[3] = "1,9";
        System.arraycopy(extra, 0, args, 4, extra.length);
        return SetupProgram.run(args);
    }

    private static String detailsOf(Result result, String line) {
        StringBuilder details = new StringBuilder();
        boolean inside = false;
        for (String text : result.lines()) {
            if (text.startsWith("[")) {
                inside = text.startsWith(line);
            } else if (inside && text.startsWith("    ")) {
                details.append(text).append('\n');
            }
        }
        return details.toString();
    }

    @Test
    void afterStatePassesLines1And9() {
        Result result = check(FixtureRepo.copy("maven-shared"));

        assertThat(result.exitCode()).isZero();
        assertThat(result.lines()).hasSize(3);
        assertThat(result.lines().get(0)).startsWith("[1] PASS ");
        assertThat(result.lines().get(1)).startsWith("[9] PASS ");
        assertThat(result.lines().get(2)).isEqualTo("result: 0 failed, 0 unverified, 2 passed");
    }

    @Test
    void moduleWithoutArchitectureTestFailsLine1() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Files.delete(repo.resolve("app").resolve(ARCHITECTURE_TEST.formatted("app")));

        Result result = check(repo);

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[1] FAIL");
        assertThat(detailsOf(result, "[1]")).contains("app");
    }

    @Test
    void packagesBesideCurrentModuleLocationsFailsLine1() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHITECTURE_TEST.formatted("core")),
                text -> text.replace("CurrentModuleLocations.class)", "CurrentModuleLocations.class, packages = \"com.acme\")"));

        Result result = check(repo);

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[1] FAIL");
        assertThat(detailsOf(result, "[1]")).contains("packages");
    }

    @Test
    void importOptionsFailsLine1() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHITECTURE_TEST.formatted("core")),
                text -> text.replace("CurrentModuleLocations.class)",
                        "CurrentModuleLocations.class, importOptions = ImportOption.DoNotIncludeTests.class)"));

        Result result = check(repo);

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[1] FAIL");
        assertThat(detailsOf(result, "[1]")).contains("importOptions");
    }

    @Test
    void kotlinOnlyArchitectureTestLeavesLine1Unverified() throws IOException {
        Path repo = kotlinOnlyCore();

        Result result = check(repo);

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("[1] UNVERIFIED");
        assertThat(detailsOf(result, "[1]")).contains("core");
    }

    @Test
    void rulesModuleIsNotAModuleWithCode() {
        Result result = check(FixtureRepo.copy("maven-shared"));

        assertThat(result.output()).contains("[1] PASS");
        assertThat(detailsOf(result, "[1]")).doesNotContain("architecture-rules");
    }

    @Test
    void aRulesModuleWithSupportClassesThatDoNotUseArchUnitStaysARulesModule() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("architecture-rules/src/main/java/com/acme/architecture/Internal.java"), """
                package com.acme.architecture;

                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;

                @Retention(RetentionPolicy.CLASS)
                public @interface Internal {
                }
                """);
        FixtureRepo.write(repo.resolve("architecture-rules/src/main/java/com/acme/architecture/Names.java"), """
                package com.acme.architecture;

                public final class Names {
                    public static boolean isService(String simpleName) {
                        return simpleName.endsWith("Service");
                    }

                    private Names() {
                    }
                }
                """);

        Result result = check(repo);

        assertThat(result.output()).contains("[1] PASS");
        assertThat(detailsOf(result, "[1]")).doesNotContain("architecture-rules");
    }

    @Test
    void aModuleThatNamesCorralOnlyInACommentIsAModuleWithCode() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Files.delete(repo.resolve("core").resolve(ARCHITECTURE_TEST.formatted("core")));
        FixtureRepo.write(repo.resolve("core/src/main/java/com/acme/core/Discounts.java"), """
                package com.acme.core;

                /** Checked by io.github.milczekt1.corral.groups.TestingRulesGroup. */
                public final class Discounts {
                    // see com.tngtech.archunit.junit.ArchTest
                    private Discounts() {
                    }
                }
                """);

        Result result = check(repo);

        assertThat(detailsOf(result, "[1]")).contains("core: no architecture test wires Corral");
    }

    @Test
    void testingWithASubGroupFailsLine9() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java"),
                text -> text.replace("    private ArchitectureRules",
                        "    @ArchTest\n"
                                + "    public static final ArchTests junit = "
                                + "ArchTests.in(io.github.milczekt1.corral.groups.TestingJunitRulesGroup.class);\n\n"
                                + "    private ArchitectureRules"));

        Result result = check(repo);

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[9] FAIL");
        assertThat(detailsOf(result, "[9]")).contains("TestingJunitRulesGroup");
    }

    @Test
    void unknownLineIsAUsageError() {
        Result result = SetupProgram.run("check", FixtureRepo.copy("maven-shared").toString(), "--only", "12");

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).startsWith("error: ");
    }

    @Test
    void strictTurnsUnverifiedIntoExit1() throws IOException {
        Result result = check(kotlinOnlyCore(), "--strict");

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[1] UNVERIFIED");
    }

    @Test
    void javadocMentioningAnalyzeClassesDoesNotHideTheRealAnnotation() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHITECTURE_TEST.formatted("core")),
                text -> text.replace("@AnalyzeClasses(",
                        "/** Replaces a hand-written @AnalyzeClasses(packages = \"x\") test. */\n@AnalyzeClasses("));

        Result result = check(repo);

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("[1] PASS");
    }

    @Test
    void secondAnnotatedClassInAFileIsChecked() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHITECTURE_TEST.formatted("core")),
                text -> text + "\n@AnalyzeClasses(packages = \"com.acme\")\nclass Second {\n}\n");

        Result result = check(repo);

        assertThat(result.output()).contains("[1] FAIL");
        assertThat(detailsOf(result, "[1]")).contains("packages");
    }

    @Test
    void commentedOutWiringDoesNotCountLine9() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java"),
                text -> text.replace("    private ArchitectureRules",
                        "    // ArchTests.in(io.github.milczekt1.corral.groups.TestingJunitRulesGroup.class)\n"
                                + "    /* ArchTests.in(io.github.milczekt1.corral.groups.TestingJunitRulesGroup.class) */\n"
                                + "    private ArchitectureRules"));

        Result result = check(repo);

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("[9] PASS");
    }

    @Test
    void aliasPomInAnExistingModuleDirectoryDoesNotDuplicateTheModule() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/pom-alt.xml"), FixtureRepo.read(repo.resolve("core/pom.xml")));
        FixtureRepo.edit(repo.resolve("pom.xml"),
                text -> text.replace("<module>core</module>", "<module>core</module>\n    <module>core/pom-alt.xml</module>"));

        Result result = check(repo);

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("[9] PASS");
        assertThat(result.output()).contains("(2)");
    }

    @Test
    void testSourceThatIsNotUtf8IsReadLikeAnyOther() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Path latin1 = repo.resolve("core/src/test/java/com/acme/core/ATest.java");
        Files.write(latin1, "package com.acme.core;\n\n/** Prüfung der Preise. */\nclass ATest {\n}\n"
                .getBytes(StandardCharsets.ISO_8859_1));

        Result result = check(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.output()).contains("[1] PASS").contains("[9] PASS");
        assertThat(result.lines()).last().isEqualTo("result: 0 failed, 0 unverified, 2 passed");
    }

    @Test
    void leftoverDryRunTestIsNotTheModulesArchitectureTest() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Files.delete(repo.resolve("app").resolve(ARCHITECTURE_TEST.formatted("app")));
        FixtureRepo.leftoverDryRunTest(repo, "app");

        Result result = check(repo);

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[1] FAIL");
        assertThat(detailsOf(result, "[1]")).contains("app: no architecture test wires Corral");
    }

    private static Path kotlinOnlyCore() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Files.delete(repo.resolve("core").resolve(ARCHITECTURE_TEST.formatted("core")));
        FixtureRepo.write(repo.resolve("core/src/test/kotlin/com/acme/core/architecture/ArchitectureTest.kt"),
                """
                package com.acme.core.architecture

                import com.tngtech.archunit.junit.AnalyzeClasses
                import io.github.milczekt1.corral.scope.CurrentModuleLocations

                @AnalyzeClasses(locations = [CurrentModuleLocations::class])
                class ArchitectureTest
                """);
        return repo;
    }
}
